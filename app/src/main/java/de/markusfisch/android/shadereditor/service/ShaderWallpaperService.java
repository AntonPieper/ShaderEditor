package de.markusfisch.android.shadereditor.service;

import android.app.WallpaperColors;
import android.app.WallpaperInfo;
import android.app.WallpaperManager;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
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
import androidx.core.util.Consumer;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LifecycleRegistry;

import java.io.File;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.database.DataRecords;
import de.markusfisch.android.shadereditor.database.DataSource;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.WallpaperSnapshots;
import de.markusfisch.android.shadereditor.receiver.BatteryLevelReceiver;
import de.markusfisch.android.shadereditor.widget.ShaderView;

public class ShaderWallpaperService extends WallpaperService {
	private static final String TAG = "ShaderWallpaper";

	// Changed on the main thread only, each from its onCreate() on.
	private static final Set<ShaderWallpaperEngine> engines =
			new CopyOnWriteArraySet<>();

	/**
	 * Whether this app's live wallpaper is the one the system shows, at
	 * home or on the lock screen: what a mark or "Update wallpaper" may say
	 * of a shader. The id or file the app stored says only what it would
	 * show.
	 */
	public static boolean isActive(Context context) {
		// Before Android 14 a live wallpaper of the lock screen is the home
		// screen's.
		return isAtHome(context) ||
				Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
				isOnLock(context);
	}

	/** As isActive(), of the home screen alone. */
	public static boolean isAtHome(Context context) {
		return isOurs(context, WallpaperManager.getInstance(context)
				.getWallpaperInfo()) || runsOn(WallpaperManager.FLAG_SYSTEM);
	}

	/** As isActive(), of a live wallpaper the lock screen has of its own. */
	@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
	static boolean isOnLock(Context context) {
		return isOurs(context, WallpaperManager.getInstance(context)
				.getWallpaperInfo(WallpaperManager.FLAG_LOCK)) ||
				runsOn(WallpaperManager.FLAG_LOCK);
	}

	// Where ours was set at home in place of one for both screens, and then
	// for the lock screen too, and this process ended, Android 16 binds both
	// again and shows both, but tells of none at home. The engine is there
	// until another wallpaper is set.
	private static boolean runsOn(int screen) {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
			return false;
		}
		for (ShaderWallpaperEngine engine : engines) {
			if (!engine.isPreview() &&
					(engine.getWallpaperFlags() & screen) != 0) {
				return true;
			}
		}
		return false;
	}

	private static boolean isOurs(Context context,
			@Nullable WallpaperInfo info) {
		return info != null && context.getPackageName().equals(
				info.getPackageName()) && ShaderWallpaperService.class
				.getName().equals(info.getServiceName());
	}

	public static void setRenderMode(int renderMode) {
		for (ShaderWallpaperEngine engine : engines) {
			engine.setRenderMode(renderMode);
		}
	}

	/**
	 * Main thread, after another copy was installed for the lock screen, or
	 * none is any more; see Projects.lockScreen().
	 */
	public static void lockScreenChanged() {
		for (ShaderWallpaperEngine engine : engines) {
			engine.lock.load();
		}
	}

	@Override
	public void onDestroy() {
		super.onDestroy();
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
		return new ShaderWallpaperEngine();
	}

	private class ShaderWallpaperEngine
			extends Engine
			implements SharedPreferences.OnSharedPreferenceChangeListener, LifecycleOwner,
			WallpaperSnapshotLoader.Host {
		private final LifecycleRegistry lifecycle = new LifecycleRegistry(this);
		private final Handler mainHandler = new Handler(Looper.getMainLooper());
		private final WallpaperSnapshotLoader snapshots =
				new WallpaperSnapshotLoader(ShaderWallpaperService.this, this);
		// The home screen's picture, and the lock screen's too where that
		// has none of its own.
		private ShaderWallpaperView view;
		private final LockScreen lock = new LockScreen();
		// The one of the two on the surface; the other is paused.
		private ShaderWallpaperView front;
		private boolean visible;
		// Whether the picture on the surface is of a locked phone.
		private boolean shownLocked;
		private final LockWatch watch = ShaderEditorApp.lockWatch;
		private final Runnable follows = this::follow;
		private float offsetX;
		private float offsetY;
		private Insets covered = Insets.NONE;
		private long runtimeShaderId;
		private final boolean ofLock = LiveWallpaper.picksLock();
		// Null before Android 8.1, which asks a wallpaper for no colours.
		@Nullable
		private final ShaderColors colors =
				Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1
						? new ShaderColors(
								colorsFile(ShaderWallpaperService.this),
								this::notifyColorsChanged)
						: null;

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
			engines.add(this);
			lifecycle.setCurrentState(Lifecycle.State.CREATED);
			view = new ShaderWallpaperView();
			view.begin(snapshots);
			front = view;
			watch.add(follows);
			lock.load();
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
				visible = false;
				pauseFront();
				watch.remove(follows);
				lock.drop();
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
			lock.warmUp();
		}

		@Override
		public void onVisibilityChanged(boolean visible) {
			super.onVisibilityChanged(visible);
			if (view == null) {
				return;
			}
			if (visible) {
				lifecycle.setCurrentState(Lifecycle.State.STARTED);
				this.visible = true;
				watch.look();
				front.onResume();
				// What stands already may have been drawn out of sight.
				lock.warmUp();
			} else {
				this.visible = false;
				pauseFront();
				each(ShaderView::endWarmUp);
				lifecycle.setCurrentState(Lifecycle.State.CREATED);
				watch.look();
			}
		}

		private void pauseFront() {
			front.onPause();
			if (front == view) {
				saveRuntime();
			} else {
				lock.saveRuntime();
			}
		}

		// Whatever may have locked or unlocked the phone. Out of sight
		// nothing is drawn by itself, and Android shows what is on the
		// surface: on the always-on display, and as the screen comes on.
		private void follow() {
			if (view == null || visible && watch.isDark()) {
				// Out of sight in a moment, where this is asked again.
				return;
			}
			boolean locked = watch.isLocked();
			boolean changed = shownLocked != locked;
			shownLocked = locked;
			if (!choose() && changed && !visible &&
					front.getEngine().readsLock()) {
				drawStill();
			}
		}

		private void drawStill() {
			if (getSurfaceHolder().getSurface().isValid()) {
				front.drawStill();
			}
		}

		// Shows the picture of the screen that is in front; false where it
		// did already. The surface is let go of before the other takes it, as
		// one GL thread at a time can have it; each keeps its context, so
		// nothing is compiled.
		private boolean choose() {
			ShaderWallpaperView next = lock.isInFront() ? lock.view : view;
			if (next == front) {
				return false;
			}
			if (visible || front.isStill()) {
				pauseFront();
			}
			front = next;
			if (visible) {
				front.onResume();
			} else {
				drawStill();
			}
			return true;
		}

		@Override
		@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
		public void onWallpaperFlagsChanged(int which) {
			super.onWallpaperFlagsChanged(which);
			if (view != null) {
				choose();
			}
		}

		@Override
		public Bundle onCommand(String action, int x, int y, int z,
				Bundle extras, boolean resultRequested) {
			watch.told(action);
			return super.onCommand(action, x, y, z, extras, resultRequested);
		}

		@Override
		public void onTouchEvent(MotionEvent e) {
			super.onTouchEvent(e);
			if (view != null) {
				front.pointer(e);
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
			each(ShaderWallpaperView::tellCovered);
		}

		private void each(Consumer<ShaderWallpaperView> change) {
			if (view != null) {
				change.accept(view);
			}
			if (lock.view != null) {
				change.accept(lock.view);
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
			offsetX = xOffset;
			offsetY = yOffset;
			each(view -> view.getEngine().offset(xOffset, yOffset));
		}

		private ShaderWallpaperEngine() {
			super();
			ShaderEditorApp.preferences.getSharedPreferences()
					.registerOnSharedPreferenceChangeListener(this);
			setTouchEventsEnabled(true);
		}

		private void setRenderMode(int renderMode) {
			each(view -> view.setRenderMode(renderMode));
			if (renderMode == ShaderView.RENDERMODE_WHEN_DIRTY) {
				each(ShaderView::endWarmUp);
			}
			lock.warmUp();
		}

		@Nullable
		@Override
		public ShaderView view() {
			return view;
		}

		// Where the lock screen has an engine beside the home screen's, one
		// of the two writes their copy.
		@Override
		public boolean keeps() {
			return !isPreview() &&
					(lock.screens() != WallpaperManager.FLAG_LOCK ||
							!runsOn(WallpaperManager.FLAG_SYSTEM));
		}

		// Saves the runtime of the shader set last while it is shown.
		@Override
		public void saveRuntime() {
			if (view == null || isPreview()) {
				return;
			}
			if (snapshots.isShown()) {
				snapshots.saveRuntime(view);
				return;
			}
			long nanos = view.getRuntimeNanos();
			if (nanos >= 0) {
				ShaderEditorApp.preferences.setWallpaperRuntimeNanos(
						runtimeShaderId, nanos);
			}
		}

		@Override
		public long runtimeNanos(@NonNull File filesDir,
				@NonNull WallpaperSnapshots.Snapshot snapshot) {
			return isPreview() ? 0 : WallpaperSnapshotLoader.Host.super
					.runtimeNanos(filesDir, snapshot);
		}

		// Of the screen that Android's preview was opened for.
		@Override
		public WallpaperSnapshots snapshots(@NonNull File filesDir) {
			WallpaperSnapshots lockScreen =
					WallpaperSnapshots.lockScreen(filesDir);
			return isPreview() && ofLock && lockScreen.current() != null
					? lockScreen
					: WallpaperSnapshotLoader.Host.super.snapshots(filesDir);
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

		/**
		 * What the lock screen shows where a copy is installed for it: a view
		 * of its own on the wallpaper's one surface, there only as long as
		 * the copy. It saves the runtime of its own; the phone's colours are
		 * the home screen's.
		 */
		private final class LockScreen implements WallpaperSnapshotLoader.Host {
			private final WallpaperSnapshotLoader loader =
					new WallpaperSnapshotLoader(ShaderWallpaperService.this,
							this);
			@Nullable
			private ShaderWallpaperView view;

			// Android's preview has one view, of either screen.
			void load() {
				if (!isPreview()) {
					loader.load();
				} else if (ofLock) {
					setShader();
				}
			}

			// From Android 14 on an engine is told which screens it is for;
			// one for both, and any before, goes by the keyguard.
			boolean isInFront() {
				if (view == null) {
					return false;
				}
				int screens = screens();
				return screens == WallpaperManager.FLAG_LOCK ||
						screens != WallpaperManager.FLAG_SYSTEM &&
								watch.isLocked();
			}

			private int screens() {
				return Build.VERSION.SDK_INT >=
						Build.VERSION_CODES.UPSIDE_DOWN_CAKE
						? getWallpaperFlags() : 0;
			}

			// Once the picture in front stands, the other is made ready beside
			// it, so that the first change compiles nothing either. Not to
			// save power, nor where this engine never changes.
			void warmUp() {
				if (view == null || !visible || front.getEngine().isCold() ||
						BatteryLevelReceiver.renderMode() ==
								ShaderView.RENDERMODE_WHEN_DIRTY) {
					return;
				}
				int screens = screens();
				if (screens != WallpaperManager.FLAG_LOCK &&
						screens != WallpaperManager.FLAG_SYSTEM) {
					(front == view ? ShaderWallpaperEngine.this.view : view)
							.warmUp();
				}
			}

			void drop() {
				var gone = view;
				if (gone == null) {
					return;
				}
				view = null;
				choose();
				getSurfaceHolder().removeCallback(gone);
				gone.destroy();
			}

			// Made for the first snapshot it is to show.
			@Nullable
			@Override
			public ShaderView view() {
				if (view == null && ShaderWallpaperEngine.this.view != null) {
					view = new ShaderWallpaperView();
					view.begin(loader);
					view.getEngine().offset(offsetX, offsetY);
					// A surface that is there already is told to nobody new.
					var holder = getSurfaceHolder();
					if (holder.getSurface().isValid()) {
						var frame = holder.getSurfaceFrame();
						view.surfaceCreated(holder);
						view.surfaceChanged(holder, PixelFormat.RGBA_8888,
								frame.width(), frame.height());
					}
				}
				return view;
			}

			@NonNull
			@Override
			public WallpaperSnapshots snapshots(@NonNull File filesDir) {
				return WallpaperSnapshots.lockScreen(filesDir);
			}

			// Android's preview has none of these.
			@Override
			public boolean keeps() {
				return true;
			}

			@Override
			public void saveRuntime() {
				loader.saveRuntime(view);
			}

			// The home screen's shader, for good.
			@Override
			public boolean refuse(@NonNull File filesDir,
					@NonNull WallpaperSnapshots.Snapshot snapshot) {
				var copies = snapshots(filesDir);
				copies.uninstall(snapshot);
				var now = copies.current();
				return now == null || !now.folder().equals(snapshot.folder());
			}

			@Override
			public void onShaderSet(@NonNull String shader) {
				choose();
				warmUp();
			}

			@Override
			public boolean showInstead() {
				setDatabaseShader(null);
				return true;
			}

			// No copy is installed.
			@Override
			public void setDatabaseShader(@Nullable DataRecords.Shader shader) {
				loader.onDatabaseShader();
				drop();
			}

			@Nullable
			@Override
			public DataRecords.Shader getWallpaperShader() {
				return null;
			}
		}

		private class ShaderWallpaperView extends ShaderView {
			// GL thread only.
			private String shownDiagnostics = "";

			public ShaderWallpaperView() {
				super(new WallpaperContext(),
						BatteryLevelReceiver.renderMode());
			}

			// Main thread, once. Draws after onResume() only.
			void begin(@NonNull WallpaperSnapshotLoader loader) {
				tellCovered();
				// Nobody saves those of the database's shaders.
				if (!isPreview() && getResources().getBoolean(
						R.bool.project_mode)) {
					getEngine().startCounts();
				}
				getEngine().setListener(new ShaderEngine.Listener() {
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
						mainHandler.post(() -> {
							loader.settled(request, drew);
							lock.warmUp();
						});
					}
				});
				onPause();
			}

			void tellCovered() {
				setCovered(covered.left, covered.bottom, covered.right,
						covered.top);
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
