package de.markusfisch.android.shadereditor.service;

import android.app.WallpaperColors;
import android.app.WallpaperInfo;
import android.app.WallpaperManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.opengl.GLSurfaceView;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.service.wallpaper.WallpaperService;
import android.util.Log;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.WindowInsets;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.core.graphics.Insets;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LifecycleRegistry;

import java.io.File;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.database.DataRecords;
import de.markusfisch.android.shadereditor.database.DataSource;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.receiver.BatteryLevelReceiver;
import de.markusfisch.android.shadereditor.widget.ShaderView;

public class ShaderWallpaperService extends WallpaperService {
	private static final String TAG = "ShaderWallpaper";

	private static final Set<ShaderWallpaperEngine> engines = new HashSet<>();

	// Registered at run time: the broadcast reaches no manifest receiver.
	private final BroadcastReceiver powerSaveReceiver = new BroadcastReceiver() {
		@Override
		public void onReceive(Context context, Intent intent) {
			updateBatterySaver();
		}
	};

	/**
	 * Whether this app's live wallpaper is the one the system shows: what
	 * a mark or "Update wallpaper" may say of a shader. The id or file the
	 * app stored says only what it would show.
	 */
	public static boolean isActive(Context context) {
		WallpaperInfo info = WallpaperManager.getInstance(context)
				.getWallpaperInfo();
		return info != null && context.getPackageName().equals(
				info.getPackageName()) && ShaderWallpaperService.class
				.getName().equals(info.getServiceName());
	}

	public static void setRenderMode(int renderMode) {
		for (ShaderWallpaperEngine engine : engines) {
			engine.setRenderMode(renderMode);
		}
	}

	@Override
	public void onCreate() {
		super.onCreate();
		updateBatterySaver();
		registerReceiver(powerSaveReceiver, new IntentFilter(
				PowerManager.ACTION_POWER_SAVE_MODE_CHANGED));
	}

	private void updateBatterySaver() {
		PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
		ShaderEditorApp.preferences.setBatterySaver(
				pm != null && pm.isPowerSaveMode());
		BatteryLevelReceiver.updateRenderMode();
	}

	@Override
	public void onDestroy() {
		super.onDestroy();
		unregisterReceiver(powerSaveReceiver);
		ShaderEditorApp.preferences.setBatterySaver(false);
		engines.clear();
		if (!isActive(this)) {
			colorsFile(this).delete();
		}
	}

	// The last picture the phone's colours were taken of, in no backup.
	private static File colorsFile(Context context) {
		return new File(context.getNoBackupFilesDir(), "wallpaper-colors");
	}

	@Override
	public Engine onCreateEngine() {
		ShaderWallpaperEngine engine = new ShaderWallpaperEngine();
		engines.add(engine);
		return engine;
	}

	private class ShaderWallpaperEngine
			extends Engine
			implements SharedPreferences.OnSharedPreferenceChangeListener, LifecycleOwner,
			WallpaperSnapshotLoader.Host {
		private final LifecycleRegistry lifecycle = new LifecycleRegistry(this);
		private final Handler mainHandler = new Handler(Looper.getMainLooper());
		private final WallpaperSnapshotLoader snapshots =
				new WallpaperSnapshotLoader(ShaderWallpaperService.this, this);
		private ShaderWallpaperView view;
		private Insets covered = Insets.NONE;
		private long runtimeShaderId;
		// Null before Android 8.1, which asks a wallpaper for no colours.
		@Nullable
		private final ShaderColors colors =
				Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1
						? new ShaderColors(
								colorsFile(ShaderWallpaperService.this),
								this::notifyColorsChanged)
						: null;
		// GL thread only.
		private String shownDiagnostics = "";

		@Override
		public void onSharedPreferenceChanged(
				SharedPreferences preferences,
				String key) {
			if (Preferences.WALLPAPER_SHADER.equals(key)) {
				setShader();
			}
		}

		@Override
		public void onCreate(SurfaceHolder holder) {
			super.onCreate(holder);
			lifecycle.setCurrentState(Lifecycle.State.CREATED);
			view = new ShaderWallpaperView();
			tellCovered();
			view.getEngine().setListener(new ShaderEngine.Listener() {
				@Override
				public void onDiagnostics(
						@NonNull List<ProjectDiagnostic> diagnostics) {
					showDiagnostics(diagnostics);
				}

				@Override
				public void onFramesPerSecond(int fps) {
				}

				// GL thread.
				@Override
				public void onSettled(int request, boolean drew) {
					mainHandler.post(() -> snapshots.settled(request, drew));
				}
			});
			// Draws once onVisibilityChanged() resumes it.
			view.onPause();
			setShader();
		}

		@Override
		public void onDestroy() {
			engines.remove(this);
			super.onDestroy();
			// Unregister listener to prevent memory leaks.
			ShaderEditorApp.preferences.getSharedPreferences()
					.unregisterOnSharedPreferenceChangeListener(this);
			if (view != null) {
				view.onPause();
				saveRuntime();
				view.destroy();
				view = null;
			}
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 &&
					colors != null) {
				colors.end();
			}
			lifecycle.setCurrentState(Lifecycle.State.DESTROYED);
		}

		@NonNull
		@Override
		public Lifecycle getLifecycle() {
			return lifecycle;
		}

		// The phone's palette follows the shader's picture.
		@Nullable
		@Override
		@RequiresApi(Build.VERSION_CODES.O_MR1)
		public WallpaperColors onComputeColors() {
			return colors != null ? colors.get() : null;
		}

		@Override
		public void onShaderSet(@NonNull String shader) {
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 &&
					colors != null && view != null) {
				colors.take(view.getEngine(), shader);
			}
		}

		@Override
		public void onVisibilityChanged(boolean visible) {
			super.onVisibilityChanged(visible);
			if (view == null) {
				return;
			}
			if (visible) {
				lifecycle.setCurrentState(Lifecycle.State.STARTED);
				view.onResume();
			} else {
				view.onPause();
				saveRuntime();
				lifecycle.setCurrentState(Lifecycle.State.CREATED);
			}
		}

		@Override
		public void onTouchEvent(MotionEvent e) {
			super.onTouchEvent(e);
			if (view != null) {
				view.pointer(e);
			}
		}

		// What Android says covers a wallpaper: the bars it keeps room for
		// and a camera cutout.
		@Override
		public void onApplyWindowInsets(WindowInsets insets) {
			super.onApplyWindowInsets(insets);
			covered = WindowInsetsCompat.toWindowInsetsCompat(insets)
					.getInsets(WindowInsetsCompat.Type.systemBars() |
							WindowInsetsCompat.Type.displayCutout());
			tellCovered();
		}

		private void tellCovered() {
			if (view != null) {
				view.setCovered(covered.left, covered.bottom,
						covered.right, covered.top);
			}
		}

		@Override
		public void onOffsetsChanged(
				float xOffset,
				float yOffset,
				float xStep,
				float yStep,
				int xPixels,
				int yPixels) {
			if (view != null) {
				view.getEngine().offset(xOffset, yOffset);
			}
		}

		private ShaderWallpaperEngine() {
			super();
			ShaderEditorApp.preferences.getSharedPreferences()
					.registerOnSharedPreferenceChangeListener(this);
			setTouchEventsEnabled(true);
		}

		private void setRenderMode(int renderMode) {
			if (view != null) {
				view.setRenderMode(renderMode);
			}
		}

		@Nullable
		@Override
		public ShaderView view() {
			return view;
		}

		// Saves the runtime of the shader set last while it is shown.
		@Override
		public void saveRuntime() {
			if (view == null || isPreview() || snapshots.isShown()) {
				return;
			}
			long nanos = view.getRuntimeNanos();
			if (nanos >= 0) {
				ShaderEditorApp.preferences.setWallpaperRuntimeNanos(
						runtimeShaderId, nanos);
			}
		}

		private void setShader() {
			if (view != null && snapshots.load()) {
				return;
			}
			setDatabaseShader(getWallpaperShader());
		}

		@Override
		public void setDatabaseShader(@Nullable DataRecords.Shader shader) {
			if (view != null && shader != null) {
				saveRuntime();
				snapshots.onDatabaseShader();
				runtimeShaderId = ShaderEditorApp.preferences.getWallpaperShader();
				// Only a file of the library keeps a limit.
				view.setFrameRateLimit(0);
				view.getEngine().setSpeed(1f);
				view.setShader(shader.fragmentShader(), shader.quality(),
						isPreview()
						? 0
						: ShaderEditorApp.preferences.getWallpaperRuntimeNanos(
								runtimeShaderId));
				onShaderSet("database " + runtimeShaderId + " " +
						shader.quality() + " " +
						shader.fragmentShader().length() + " " +
						shader.fragmentShader().hashCode());
			}
		}

		// A wallpaper has no place to list diagnostics, so it shows its
		// errors in a toast, once until they change. On an error the engine
		// keeps drawing the last shader that worked, or draws nothing. All
		// diagnostics are logged.
		private void showDiagnostics(
				@NonNull List<ProjectDiagnostic> diagnostics) {
			String text = WallpaperDiagnostics.text(
					ShaderWallpaperService.this, diagnostics);
			if (text.equals(shownDiagnostics)) {
				return;
			}
			shownDiagnostics = text;
			for (var diagnostic : diagnostics) {
				String line = diagnostic.location() + ": " +
						diagnostic.message();
				if (diagnostic.severity() == ProjectDiagnostic.Severity.ERROR) {
					Log.e(TAG, line);
				} else {
					Log.w(TAG, line);
				}
			}
			if (!text.isEmpty()) {
				mainHandler.post(() -> Toast.makeText(ShaderWallpaperService.this,
						text, Toast.LENGTH_LONG).show());
			}
		}

		@Nullable
		@Override
		public DataRecords.Shader getWallpaperShader() {
			DataSource dataSource = Database.getInstance(
					ShaderWallpaperService.this).getDataSource();

			long shaderId = ShaderEditorApp.preferences.getWallpaperShader();
			DataRecords.Shader shader = dataSource.shader.getShader(shaderId);

			// If the saved shader doesn't exist, pick a random one.
			if (shader == null) {
				shader = dataSource.shader.getRandomShader();

				// If there are no shaders at all, we can't do anything.
				if (shader == null) {
					return null;
				}

				// Update the preferences to store the new random shader ID.
				ShaderEditorApp.preferences.setWallpaperShader(shader.id());
			}

			return shader;
		}

		private class ShaderWallpaperView extends ShaderView {
			public ShaderWallpaperView() {
				super(new WallpaperContext(),
						ShaderEditorApp.preferences.isLowPowerMode()
								? GLSurfaceView.RENDERMODE_WHEN_DIRTY
								: GLSurfaceView.RENDERMODE_CONTINUOUSLY);
			}

			@Override
			public final SurfaceHolder getHolder() {
				return ShaderWallpaperEngine.this.getSurfaceHolder();
			}

			public void destroy() {
				super.onDetachedFromWindow();
			}
		}

		private class WallpaperContext extends ContextWrapper implements LifecycleOwner {
			WallpaperContext() {
				super(ShaderWallpaperService.this);
			}

			@NonNull
			@Override
			public Lifecycle getLifecycle() {
				return lifecycle;
			}
		}
	}
}
