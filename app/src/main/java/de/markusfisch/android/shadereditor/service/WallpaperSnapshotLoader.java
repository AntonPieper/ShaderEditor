package de.markusfisch.android.shadereditor.service;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.database.DataRecords;
import de.markusfisch.android.shadereditor.opengl.Keep;
import de.markusfisch.android.shadereditor.opengl.KeptStorage;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.KeptStore;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.WallpaperSnapshots;
import de.markusfisch.android.shadereditor.widget.ShaderView;

// A wallpaper that was set from a file shows the snapshot installed for
// it; any other the shader of the database.
final class WallpaperSnapshotLoader {
	interface Host {
		// Null once the wallpaper is gone.
		@Nullable
		ShaderView view();

		// Off the main thread.
		@Nullable
		DataRecords.Shader getWallpaperShader();

		void setDatabaseShader(@Nullable DataRecords.Shader shader);

		// Before another shader is shown.
		void saveRuntime();

		// After the view was given a snapshot, or the database's shader:
		// what it is, so that the same is told apart from another.
		void onShaderSet(@NonNull String shader);
	}

	private static final String TAG = "ShaderWallpaper";
	// Reads an installed snapshot off the main thread.
	private static final Executor LOADER =
			Executors.newSingleThreadExecutor();

	private final Handler mainHandler = new Handler(Looper.getMainLooper());
	@NonNull
	private final Context context;
	@NonNull
	private final Host host;
	// The last time a snapshot was looked for.
	private boolean shown;
	private int request;
	// The snapshot the view was last given, and the engine's request for
	// it; null once it drew or was given up.
	@Nullable
	private WallpaperSnapshots.Snapshot given;
	private int givenRequest;

	WallpaperSnapshotLoader(@NonNull Context context, @NonNull Host host) {
		this.context = context;
		this.host = host;
	}

	// Its runtime is not saved.
	boolean isShown() {
		return shown;
	}

	// When the shader of the database is shown.
	void onDatabaseShader() {
		shown = false;
		given = null;
	}

	/**
	 * The engine settled a request: when it is the snapshot's and nothing
	 * drew of it, the GPU's compiler refused it, which only the engine can
	 * know. The snapshot installed before it takes its place for good, so
	 * that the picture of the home screen is never worse after the process
	 * ended than before.
	 */
	void settled(int request, boolean drew) {
		WallpaperSnapshots.Snapshot snapshot = given;
		if (snapshot == null || request != givenRequest) {
			return;
		}
		given = null;
		if (drew) {
			return;
		}
		LOADER.execute(() -> {
			if (WallpaperSnapshots.of(context.getFilesDir())
					.reject(snapshot)) {
				mainHandler.post(this::load);
			}
		});
	}

	// False when this app installs none.
	boolean load() {
		if (!context.getResources().getBoolean(R.bool.project_mode)) {
			return false;
		}
		int request = ++this.request;
		LOADER.execute(() -> {
			// Where the files are is read from the disk too.
			WallpaperSnapshots snapshots = WallpaperSnapshots.of(
					context.getFilesDir());
			WallpaperSnapshots.Snapshot first = snapshots.current();
			Preparation prepared = prepare(first);
			String old = null;
			if (first != null && prepared.plan() == null) {
				// Its files may have gone while they were read, because another was
				// installed: that one, then. Or they are older than the app,
				// and are written as they are now, once.
				first = snapshots.current();
				old = first != null ? first.update(UniformTable.builtins())
						: null;
				prepared = prepare(first);
			}
			WallpaperSnapshots.Snapshot snapshot = first;
			Preparation preparation = prepared;
			String left = old;
			// Without a snapshot, the shader of the database, read here as well.
			DataRecords.Shader shader = snapshot == null
					? host.getWallpaperShader()
					: null;
			mainHandler.post(() -> {
				ShaderView view = host.view();
				if (view == null || request != this.request) {
					return;
				} else if (snapshot == null) {
					host.setDatabaseShader(shader);
				} else if (preparation.plan() == null) {
					// What is shown stays; a build that failed is never what the wallpaper
					// is set to.
					String text = left != null
							? context.getString(R.string.wallpaper_old, left)
							: WallpaperDiagnostics.text(context,
									preparation.diagnostics());
					// The log stays English.
					Log.e(TAG, "snapshot: " + (left != null
							? left
							: preparation.diagnostics()));
					if (!text.isEmpty()) {
						Toast.makeText(context, text, Toast.LENGTH_LONG)
								.show();
					}
				} else {
					host.saveRuntime();
					shown = true;
					if (keeps(preparation)) {
						view.setPlan(preparation, snapshot.quality(),
								new Started(snapshot), null);
					} else {
						view.setPlan(preparation, snapshot.quality());
					}
					view.setFrameRateLimit(snapshot.frameRateLimit());
					view.getEngine().setSpeed(snapshot.speed());
					given = snapshot;
					givenRequest = view.getEngine().requested();
					// An install is a folder of its own, a turned value too.
					host.onShaderSet("file " + snapshot.folder().getName() +
							" " + snapshot.quality() + " " +
							snapshot.speed());
				}
			});
		});
		return true;
	}

	// A picture of a snapshot that keeps: it starts from the state copied
	// beside its files and writes none back.
	private static final class Started implements Keep.Holder {
		@NonNull
		private final Keep keep;

		private Started(@NonNull WallpaperSnapshots.Snapshot snapshot) {
			keep = new Keep(KeptStorage.readOnly(new KeptStorage.Shader() {
				@NonNull
				@Override
				public KeptStore store() {
					return snapshot.kept();
				}

				@NonNull
				@Override
				public ProjectPath path() {
					return snapshot.entry();
				}
			}));
		}

		@NonNull
		@Override
		public Keep keep() {
			return keep;
		}
	}

	private static boolean keeps(@NonNull Preparation preparation) {
		for (var pass : preparation.plan().passes()) {
			if (pass.keep() != null) {
				return true;
			}
		}
		return false;
	}

	// LOADER thread. Null when there is no snapshot.
	@Nullable
	private static Preparation prepare(
			@Nullable WallpaperSnapshots.Snapshot snapshot) {
		return snapshot != null
				? Preparation.prepare(snapshot.files(), snapshot.entry(),
						ProjectLimits.DEFAULT, UniformTable.builtins())
				: null;
	}
}
