package de.markusfisch.android.shadereditor.service;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.service.dreams.DreamService;
import android.util.Log;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.IOException;
import java.util.List;

import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.database.DataRecords;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.project.FirstSteps;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.receiver.BatteryLevelReceiver;
import de.markusfisch.android.shadereditor.widget.ShaderView;

/**
 * The screensaver: the shader set as the wallpaper, or the first steps
 * where none is or it cannot be drawn. It only reads: what is set, a kept
 * state and a runtime stay the wallpaper's. Any touch ends it.
 */
public class ShaderDreamService extends DreamService
		implements ShaderView.AsScreensaver, WallpaperSnapshotLoader.Host,
		SharedPreferences.OnSharedPreferenceChangeListener {
	// It runs for hours, often at night: smooth enough, and cool.
	static final int MOST_FRAMES = 30;

	private static final String TAG = "ShaderDream";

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

	public static void updateRenderMode() {
		if (shown != null && shown.view != null) {
			shown.view.setRenderMode(BatteryLevelReceiver.renderMode());
		}
	}

	@Override
	public void onAttachedToWindow() {
		super.onAttachedToWindow();
		setInteractive(false);
		setFullscreen(true);
		setScreenBright(false);
		view = new ShaderView(this, BatteryLevelReceiver.renderMode());
		// Android 6 keeps the navigation bar else, and without STICKY takes
		// the first touch to bring it back instead of ending the dream.
		view.setSystemUiVisibility(View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
				View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
		view.setMostFrames(MOST_FRAMES);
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
		setContentView(view);
		shown = this;
		ShaderEditorApp.preferences.getSharedPreferences()
				.registerOnSharedPreferenceChangeListener(this);
		load();
	}

	@Override
	public void onDreamingStopped() {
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
		view = null;
		if (shown == this) {
			shown = null;
		}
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

	@Nullable
	@Override
	public DataRecords.Shader getWallpaperShader() {
		var preferences = ShaderEditorApp.preferences;
		// A wallpaper picked in Android's own list stores no choice and
		// shows the shader of the id there is without one.
		var shader = preferences.getSharedPreferences().contains(
				Preferences.WALLPAPER_SHADER) ||
				ShaderWallpaperService.isActive(this)
				? Database.getInstance(this).getDataSource().shader
						.getShader(preferences.getWallpaperShader())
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

	// The runtime is the wallpaper's.
	@Override
	public void saveRuntime() {
	}
}
