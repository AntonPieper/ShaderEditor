package de.markusfisch.android.shadereditor.service;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.BuildConfig;
import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.database.DataRecords;
import de.markusfisch.android.shadereditor.opengl.Keep;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.Ran;
import de.markusfisch.android.shadereditor.project.WallpaperSnapshots;
import de.markusfisch.android.shadereditor.widget.ShaderView;

// A wallpaper that was set from a file shows the snapshot installed for
// it; any other the shader of the database.
final class WallpaperSnapshotLoader {
	interface Host {
		// Null once the wallpaper is gone. Asked only to be given a snapshot.
		@Nullable
		ShaderView view();

		// Off the main thread.
		@Nullable
		DataRecords.Shader getWallpaperShader();

		void setDatabaseShader(@Nullable DataRecords.Shader shader);

		// Off the main thread: where what is to be shown was installed.
		default WallpaperSnapshots snapshots(@NonNull File filesDir) {
			return WallpaperSnapshots.of(filesDir);
		}

		// Off the main thread: what the runtime of snapshot starts at.
		default long runtimeNanos(@NonNull File filesDir,
				@NonNull WallpaperSnapshots.Snapshot snapshot) {
			return snapshots(filesDir).runtimeNanos(snapshot);
		}

		// Off the main thread: the GPU refused snapshot. True where what is
		// to be shown is another now.
		default boolean refuse(@NonNull File filesDir,
				@NonNull WallpaperSnapshots.Snapshot snapshot) {
			return snapshots(filesDir).reject(snapshot);
		}

		// Any thread, asked anew each time. Whether what the shader keeps is
		// written back to the snapshot.
		default boolean keeps() {
			return false;
		}

		// Before another shader is shown.
		default void saveRuntime() {
		}

		// After the view was given a snapshot, or the database's shader:
		// what it is, so that the same is told apart from another.
		void onShaderSet(@NonNull String shader);

		// The snapshot set cannot be shown. True when the host shows
		// something else then, so that nobody has to be told.
		default boolean showInstead() {
			return false;
		}
	}

	private static final String TAG = "ShaderWallpaper";
	// Reads an installed snapshot off the main thread.
	static final Executor LOADER =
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
	// The snapshot the view was last given, also once it drew, and what it
	// is a picture of; null while a shader of the database is shown.
	@Nullable
	private WallpaperSnapshots.Snapshot last;
	private Object picture;

	WallpaperSnapshotLoader(@NonNull Context context, @NonNull Host host) {
		this.context = context;
		this.host = host;
	}

	boolean isShown() {
		return shown;
	}

	// Saves the runtime of the snapshot that view shows, if it does, and what
	// it counted.
	void saveRuntime(@Nullable ShaderView view) {
		WallpaperSnapshots.Snapshot of = last;
		long nanos = view != null ? view.getRuntimeNanos() : -1;
		long[] counts = view != null ? view.getEngine().takeCounts() : null;
		if (of != null && nanos >= 0) {
			if (BuildConfig.DEBUG && counts != null) {
				Log.d(TAG, "ran " + new Ran(of.origin(),
						of.entry().toString(), 0, counts));
			}
			LOADER.execute(() -> {
				host.snapshots(context.getFilesDir())
						.saveRuntime(of, nanos, counts);
				if (counts != null) {
					mainHandler.post(() -> LiveWallpaper.RAN.setValue(of));
				}
			});
		}
	}

	// When the shader of the database is shown.
	void onDatabaseShader() {
		shown = false;
		given = null;
		last = null;
	}

	/**
	 * The engine settled a request: when it is the snapshot's and nothing
	 * drew of it, the GPU's compiler refused it, which only the engine can
	 * know. The snapshot installed before it takes its place for good, or
	 * what the host says, so that the picture is never worse after the
	 * process ended than before.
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
			if (host.refuse(context.getFilesDir(), snapshot)) {
				mainHandler.post(this::load);
			}
		});
	}

	// False when this app installs none.
	boolean load() {
		if (!context.getResources().getBoolean(R.bool.project_mode)) {
			return false;
		}
		// Before it is read below: the same file set again goes on.
		host.saveRuntime();
		int request = ++this.request;
		LOADER.execute(() -> {
			// Where the files are is read from the disk too.
			WallpaperSnapshots snapshots = host.snapshots(
					context.getFilesDir());
			WallpaperSnapshots.Snapshot first = snapshots.current();
			Preparation prepared = prepare(first);
			if (first != null && prepared.plan() == null) {
				// Its files may have gone while they were read, because another was
				// installed: that one, then.
				first = snapshots.current();
				prepared = prepare(first);
			}
			WallpaperSnapshots.Snapshot snapshot = first;
			Preparation preparation = prepared;
			long runtimeNanos = snapshot != null
					? host.runtimeNanos(context.getFilesDir(), snapshot) : 0;
			float rate = snapshot != null ? snapshots.perSecond(snapshot) : 0;
			// Without a snapshot, the shader of the database, read here as well.
			DataRecords.Shader shader = snapshot == null
					? host.getWallpaperShader()
					: null;
			mainHandler.post(() -> {
				if (request != this.request) {
					return;
				} else if (snapshot == null) {
					host.setDatabaseShader(shader);
					return;
				}
				ShaderView view = host.view();
				if (view == null) {
					return;
				} else if (preparation.plan() == null) {
					// What is shown stays; a build that failed is never what the wallpaper
					// is set to.
					String text = WallpaperDiagnostics.text(context,
							preparation.diagnostics());
					// The log stays English.
					Log.e(TAG, "snapshot: " + preparation.diagnostics());
					if (!host.showInstead() && !text.isEmpty()) {
						Toast.makeText(context, text, Toast.LENGTH_LONG)
								.show();
					}
				} else {
					host.saveRuntime();
					shown = true;
					give(view, snapshot, preparation, runtimeNanos, rate);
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

	// One turned in the panel over the wallpaper goes on from what runs, as
	// in the editor.
	private void give(@NonNull ShaderView view,
			@NonNull WallpaperSnapshots.Snapshot snapshot,
			@NonNull Preparation preparation, long runtimeNanos, float rate) {
		boolean goesOn = last != null && last.setAs().equals(
				snapshot.setAs());
		last = snapshot;
		if (goesOn) {
			if (picture instanceof StartedSnapshot started) {
				started.goOn(snapshot);
			}
			view.continuePlan(preparation, snapshot.quality(), picture,
					List.of(), null);
			return;
		}
		Keep.Holder started = StartedSnapshot.of(snapshot, preparation,
				host);
		picture = started != null ? started : ShaderView.ONE_PICTURE;
		view.setReached(rate);
		view.setPlan(preparation, snapshot.quality(), picture, runtimeNanos);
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
