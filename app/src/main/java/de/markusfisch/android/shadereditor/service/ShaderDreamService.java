package de.markusfisch.android.shadereditor.service;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.service.dreams.DreamService;
import android.util.Log;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.database.DataRecords;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.project.FirstSteps;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.WallpaperSnapshots;
import de.markusfisch.android.shadereditor.receiver.LowPower;
import de.markusfisch.android.shadereditor.widget.ShaderView;

/**
 * The screensaver: the shader chosen for it in the settings, else the one
 * set as the wallpaper, or the first steps where none is or it cannot be
 * drawn. It only reads: what is set, a kept state and a runtime stay as
 * they are. Any touch ends it.
 */
public class ShaderDreamService extends DreamService
		implements ShaderView.AsScreensaver, WallpaperSnapshotLoader.Host,
		SharedPreferences.OnSharedPreferenceChangeListener {
	// It runs for hours, often at night: smooth enough, and cool.
	static final int MOST_FRAMES = 30;

	private static final String TAG = "ShaderDream";
	// A picture that stands still would burn in: it goes round by a few
	// pixels, a step a minute. The view is that much larger than the window,
	// so that moving it asks for no new frame.
	static final int SHIFT = 8;
	static final long STEP = 60_000L;
	private static final int[][] ROUND = {{-1, -1}, {0, -1}, {1, -1},
			{1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}};

	// Main thread. Android shows one at a time.
	@Nullable
	private static ShaderDreamService shown;

	private final Handler mainHandler = new Handler(Looper.getMainLooper());
	private final WallpaperSnapshotLoader snapshots =
			new WallpaperSnapshotLoader(this, this);
	@Nullable
	private ShaderView view;
	// Whether anything drew: a shader that fails after that leaves it.
	private boolean drew;
	// Whether the first steps were asked for since the last load(): once, as
	// they may fail too.
	private boolean instead;
	// The request shown when another shader was asked for: that takes the
	// place of one refused after it.
	private int replaced;
	private int step;
	private final Runnable shift = this::shift;

	public static void updateFrameRate() {
		if (shown != null && shown.view != null) {
			shown.view.setMostFrames(mostFrames());
		}
	}

	private static int mostFrames() {
		return LowPower.mostFrames(
				ShaderEditorApp.preferences.isLowPowerMode(), MOST_FRAMES);
	}

	@Override
	public void onAttachedToWindow() {
		super.onAttachedToWindow();
		setInteractive(false);
		setFullscreen(true);
		setScreenBright(false);
		view = new ShaderView(this);
		// Android 6 keeps the navigation bar else, and without STICKY takes
		// the first touch to bring it back instead of ending the dream.
		view.setSystemUiVisibility(View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
				View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
		view.setMostFrames(mostFrames());
		view.getEngine().setListener(new ShaderEngine.Listener() {
			@Override
			public void onDiagnostics(
					@NonNull List<ProjectDiagnostic> diagnostics) {
				for (var diagnostic : diagnostics) {
					Log.w(TAG, diagnostic.location() + ": " +
							diagnostic.message());
				}
			}

			@Override
			public void onFramesPerSecond(int fps) {
			}

			// GL thread.
			@Override
			public void onSettled(int request, boolean drew) {
				mainHandler.post(() -> settled(request, drew));
			}
		});
		var larger = new FrameLayout(this);
		larger.addView(view, placed(0, 0));
		// A turn of the phone: what covers the picture is looked at anew.
		larger.addOnLayoutChangeListener((window, left, top, right, bottom,
				wasLeft, wasTop, wasRight, wasBottom) -> {
			if (view != null && (right - left != wasRight - wasLeft ||
					bottom - top != wasBottom - wasTop)) {
				view.holdCover(false);
			}
		});
		setContentView(larger);
		mainHandler.postDelayed(shift, STEP);
		shown = this;
		ShaderEditorApp.preferences.getSharedPreferences()
				.registerOnSharedPreferenceChangeListener(this);
		load();
	}

	@Override
	public void onDreamingStopped() {
		mainHandler.removeCallbacks(shift);
		if (view != null) {
			view.onPause();
		}
		super.onDreamingStopped();
	}

	@Override
	public void onDetachedFromWindow() {
		end();
		super.onDetachedFromWindow();
	}

	// Android need not tell that the window went.
	@Override
	public void onDestroy() {
		super.onDestroy();
		end();
	}

	private void end() {
		ShaderEditorApp.preferences.getSharedPreferences()
				.unregisterOnSharedPreferenceChangeListener(this);
		mainHandler.removeCallbacks(shift);
		view = null;
		if (shown == this) {
			shown = null;
		}
	}

	private void shift() {
		if (view != null) {
			int[] to = ROUND[step++ % ROUND.length];
			// Moved, not covered otherwise: a still picture stays still.
			view.holdCover(true);
			view.setLayoutParams(placed(to[0] * SHIFT, to[1] * SHIFT));
			mainHandler.postDelayed(shift, STEP);
		}
	}

	private static FrameLayout.LayoutParams placed(int x, int y) {
		var params = new FrameLayout.LayoutParams(
				FrameLayout.LayoutParams.MATCH_PARENT,
				FrameLayout.LayoutParams.MATCH_PARENT);
		params.setMargins(x - SHIFT, y - SHIFT, -x - SHIFT, -y - SHIFT);
		return params;
	}

	@Override
	public void onSharedPreferenceChanged(SharedPreferences preferences,
			String key) {
		if (Preferences.WALLPAPER_SHADER.equals(key)) {
			load();
		}
	}

	private void load() {
		// A setting written off the main thread is told later, also to
		// who stopped listening meanwhile.
		if (view == null) {
			return;
		}
		instead = false;
		replaced = view.getEngine().requested();
		if (!snapshots.load()) {
			showOfDatabase(false);
		}
	}

	private void showOfDatabase(boolean firstSteps) {
		WallpaperSnapshotLoader.LOADER.execute(() -> {
			var shader = firstSteps ? firstSteps() : getWallpaperShader();
			mainHandler.post(() -> setDatabaseShader(shader));
		});
	}

	// The loader is not told: what the wallpaper falls back to for good is
	// for the wallpaper to find out, which has the GPU to itself.
	void settled(int request, boolean drew) {
		if (view == null || request != view.getEngine().requested()) {
			return;
		}
		if (drew) {
			this.drew = true;
		} else if (request != replaced) {
			showInstead();
		}
	}

	@Override
	public boolean showInstead() {
		if (!drew && !instead) {
			instead = true;
			showOfDatabase(true);
		}
		return true;
	}

	@Nullable
	@Override
	public ShaderView view() {
		return view;
	}

	@Override
	public WallpaperSnapshots snapshots(@NonNull File filesDir) {
		var own = WallpaperSnapshots.screensaver(filesDir);
		return own.current() != null ? own : WallpaperSnapshots.of(filesDir);
	}

	// The wallpaper's of the same file, also for a copy of its own.
	@Override
	public long runtimeNanos(@NonNull File filesDir,
			@NonNull WallpaperSnapshots.Snapshot snapshot) {
		return WallpaperSnapshots.of(filesDir).runtimeNanos(snapshot);
	}

	/**
	 * Whether a wallpaper of this app was set. One picked in Android's own
	 * list stores no choice and shows the shader of the id there is without
	 * one.
	 */
	public static boolean wallpaperIsSet(@NonNull Context context) {
		return ShaderEditorApp.preferences.getSharedPreferences().contains(
				Preferences.WALLPAPER_SHADER) ||
				ShaderWallpaperService.isActive(context);
	}

	// The shader of the database that is to be shown; the settings name it.
	@Nullable
	@Override
	public DataRecords.Shader getWallpaperShader() {
		var preferences = ShaderEditorApp.preferences;
		// Only the release chooses it: where the shaders are files, the
		// screensaver's own is a copy, and no row says this one.
		long own = getResources().getBoolean(R.bool.project_mode) ? 0
				: preferences.getScreensaverShader();
		var shader = own > 0 || wallpaperIsSet(this)
				? Database.getInstance(this).getDataSource().shader.getShader(
						own > 0 ? own : preferences.getWallpaperShader())
				: null;
		return shader != null ? shader : firstSteps();
	}

	@Nullable
	private DataRecords.Shader firstSteps() {
		try {
			return new DataRecords.Shader(0, FirstSteps.text(this), null,
					null, 1f);
		} catch (IOException e) {
			Log.e(TAG, "first steps", e);
			return null;
		}
	}

	@Override
	public void setDatabaseShader(@Nullable DataRecords.Shader shader) {
		if (view != null && shader != null) {
			view.setFrameRateLimit(0);
			view.getEngine().setSpeed(1f);
			view.setShader(shader.fragmentShader(), shader.quality(),
					ShaderEditorApp.preferences.getWallpaperRuntimeNanos(
							shader.id()));
		}
	}

	// The phone's colours are the wallpaper's.
	@Override
	public void onShaderSet(@NonNull String shader) {
	}
}
