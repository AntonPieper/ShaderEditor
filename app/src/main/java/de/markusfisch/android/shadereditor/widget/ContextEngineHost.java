package de.markusfisch.android.shadereditor.widget;

import android.Manifest;
import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.ContextWrapper;
import android.service.wallpaper.WallpaperService;
import android.content.pm.PackageManager;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.WindowManager;

import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import androidx.lifecycle.LifecycleOwner;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.EngineHost;
import de.markusfisch.android.shadereditor.opengl.ThumbnailCut;
import de.markusfisch.android.shadereditor.opengl.Weather;
import de.markusfisch.android.shadereditor.service.NotificationService;
import de.markusfisch.android.shadereditor.weather.WeatherKeeper;

final class ContextEngineHost implements EngineHost {
	private static final String PLAYBACK = "playback";
	// Main thread only. Asked once a run, so a denial does not bring the
	// dialog back each time a shader starts; the next run asks again if
	// the platform still lets it show the dialog.
	private static final HashSet<String> requested = new HashSet<>();
	// Main thread only. Whether this run said why it asks to read what
	// the phone plays.
	private static boolean explained;
	// Main thread only. Whose dialog is up: when the activity is made
	// again, its registry keeps the answer under the permission's key.
	private static final HashSet<String> asking = new HashSet<>();

	// One for all engines, so that pictures arrive as they were taken.
	private static final ExecutorService encoder =
			Executors.newSingleThreadExecutor();

	private final Handler mainHandler = new Handler(Looper.getMainLooper());
	// The screen's, or the app's between two screens (LastingEngine).
	@NonNull
	private volatile Context context;
	@NonNull
	private volatile PictureCover cover;
	// Main thread only. What was asked and not granted, by who asks, as the
	// microphone and the playback need one permission: its answer goes to
	// all of them, and the next screen asks again, as the answer would come
	// to the one before.
	private final LinkedHashMap<String, Asker> asked = new LinkedHashMap<>();

	private record Asker(String permission, Runnable granted, Runnable denied,
			Runnable again) {
	}

	ContextEngineHost(@NonNull Context context, @NonNull PictureCover cover) {
		this.context = context;
		this.cover = cover;
	}

	// Main thread. The screen ends and the engine does not.
	void leaveScreen() {
		context = context.getApplicationContext();
	}

	// Main thread. The engine draws on in another screen.
	void moveTo(@NonNull Context context, @NonNull PictureCover cover) {
		this.context = context;
		cover.goOnFrom(this.cover);
		this.cover = cover;
		var again = new ArrayList<>(asked.values());
		asked.clear();
		for (var ask : again) {
			ask.again().run();
		}
	}

	@NonNull
	@Override
	public int[] covered() {
		return cover.covered();
	}

	@NonNull
	@Override
	public Runnable watchCovered(@NonNull Runnable changed) {
		cover.watch(changed);
		// Whichever cover it is by then.
		return () -> cover.unwatch(changed);
	}

	@NonNull
	@Override
	public Context context() {
		return context.getApplicationContext();
	}

	@Override
	public int thumbnailWidth() {
		return context.getResources().getBoolean(R.bool.project_mode)
				? ThumbnailCut.SHARP_WIDTH
				: ThumbnailCut.WIDTH;
	}

	@NonNull
	@Override
	public Executor thumbnailEncoder() {
		return encoder;
	}

	// Before Android's question for the microphone, which this is not
	// about, the person reads why. Once a run, as the question itself.
	@Override
	public boolean onPlaybackPermissionNeeded(@NonNull Runnable granted,
			@NonNull Runnable denied) {
		var permission = Manifest.permission.RECORD_AUDIO;
		if (isGranted(permission)) {
			return true;
		}
		if (!(context instanceof ComponentActivity activity)) {
			return false;
		}
		Runnable ask = () -> {
			if (isGranted(permission)) {
				granted.run();
			} else {
				needs(PLAYBACK, permission, granted, denied);
			}
		};
		mainHandler.post(() -> {
			if (activity.isFinishing()) {
				return;
			}
			asked.put(PLAYBACK, new Asker(permission, granted, denied, () ->
					onPlaybackPermissionNeeded(granted, denied)));
			if (requested.contains(permission)) {
				ask.run();
			} else if (!explained) {
				explained = true;
				explain(activity, ask, () ->
						refused(activity, permission, granted, denied));
			} else {
				refused(activity, permission, granted, denied);
			}
		});
		return true;
	}

	private static void explain(@NonNull ComponentActivity activity,
			@NonNull Runnable ask, @NonNull Runnable denied) {
		var dialog = new MaterialAlertDialogBuilder(activity)
				.setMessage(R.string.playback_why)
				.setPositiveButton(android.R.string.ok, (d, which) -> ask.run())
				.setNegativeButton(android.R.string.cancel,
						(d, which) -> denied.run())
				.setOnCancelListener(d -> denied.run())
				.show();
		// A screen that ends asks again from the next one.
		activity.getLifecycle().addObserver(
				(LifecycleEventObserver) (owner, event) -> {
			if (event == Lifecycle.Event.ON_DESTROY && dialog.isShowing()) {
				explained = false;
				dialog.dismiss();
			}
		});
	}

	@Override
	public boolean onPermissionNeeded(@NonNull String permission,
			@NonNull Runnable granted, @NonNull Runnable denied) {
		return needs(permission, permission, granted, denied);
	}

	private boolean needs(@NonNull String who, @NonNull String permission,
			@NonNull Runnable granted, @NonNull Runnable denied) {
		if (isGranted(permission)) {
			return true;
		}
		if (!(context instanceof ComponentActivity activity)) {
			return false;
		}
		mainHandler.post(() -> {
			if (activity.isFinishing()) {
				return;
			}
			if (isGranted(permission)) {
				granted.run();
				return;
			}
			asked.put(who, new Asker(permission, granted, denied, () ->
					needs(who, permission, granted, denied)));
			if (asking.contains(permission)) {
				// Asked by the activity before this one, as before a
				// rotation: its answer comes here.
				listen(activity, permission);
				return;
			}
			if (!requested.add(permission)) {
				refused(activity, permission, granted, denied);
				return;
			}
			asking.add(permission);
			listen(activity, permission).launch(permission);
		});
		return true;
	}

	// Main thread only.
	@NonNull
	private ActivityResultLauncher<String> listen(
			@NonNull ComponentActivity activity, @NonNull String permission) {
		var launcher = new AtomicReference<ActivityResultLauncher<String>>();
		Handler main = new Handler(Looper.getMainLooper());
		launcher.set(activity.getActivityResultRegistry().register(
				"engine_permission_" + permission,
				new ActivityResultContracts.RequestPermission(),
				allowed -> {
					// A result kept for a screen made again is delivered
					// within register, before launcher is set.
					main.post(() -> launcher.get().unregister());
					asking.remove(permission);
					for (var ask : new ArrayList<>(asked.values())) {
						if (!permission.equals(ask.permission())) {
							continue;
						}
						if (allowed) {
							ask.granted().run();
						} else {
							refused(activity, permission, ask.granted(),
									ask.denied());
						}
					}
				}));
		return launcher.get();
	}

	// Main thread only. Runs denied, and the latest granted once the
	// window has the focus again with the permission granted, as after
	// the user allowed it in the settings: no other event says so, and a
	// screen only paused, or sharing the display, does not start again.
	private static void refused(@NonNull ComponentActivity activity,
			@NonNull String permission, @NonNull Runnable granted,
			@NonNull Runnable denied) {
		denied.run();
		// An ended screen takes no result: the next one asks again.
		if (activity.isDestroyed()) {
			return;
		}
		View decor = activity.getWindow().getDecorView();
		@SuppressWarnings("unchecked")
		var pending = (HashMap<String, Runnable>) decor.getTag(
				R.id.engine_permission_pending);
		if (pending == null) {
			var waiting = new HashMap<String, Runnable>();
			pending = waiting;
			decor.setTag(R.id.engine_permission_pending, waiting);
			ViewTreeObserver.OnWindowFocusChangeListener watch = hasFocus -> {
				if (!hasFocus) {
					return;
				}
				for (var p : new ArrayList<>(waiting.keySet())) {
					if (ContextCompat.checkSelfPermission(activity, p) ==
							PackageManager.PERMISSION_GRANTED) {
						waiting.remove(p).run();
					}
				}
			};
			decor.getViewTreeObserver().addOnWindowFocusChangeListener(watch);
			// A screen made again keeps the window, and with it what
			// listens here.
			activity.getLifecycle().addObserver(
					(LifecycleEventObserver) (owner, event) -> {
				if (event == Lifecycle.Event.ON_DESTROY) {
					decor.getViewTreeObserver()
							.removeOnWindowFocusChangeListener(watch);
					decor.setTag(R.id.engine_permission_pending, null);
				}
			});
		}
		pending.put(permission, granted);
	}

	@Override
	public boolean onNotificationAccessNeeded() {
		if (!(context instanceof Activity)) {
			return false;
		}
		NotificationService.requirePermissions(context);
		return true;
	}

	@NonNull
	@Override
	public Weather weather() {
		return WeatherKeeper.of(context());
	}

	@Nullable
	@Override
	public LifecycleOwner cameraOwner() {
		return context instanceof LifecycleOwner owner ? owner : null;
	}

	@Override
	public int screenTurn() {
		var windowManager = (WindowManager) context.getSystemService(
				Context.WINDOW_SERVICE);
		return windowManager != null
				? windowManager.getDefaultDisplay().getRotation()
				: 0;
	}

	@Override
	public boolean isLocked() {
		var keyguard = (KeyguardManager) context.getSystemService(
				Context.KEYGUARD_SERVICE);
		return keyguard != null && keyguard.isKeyguardLocked();
	}

	@Override
	public boolean isWallpaper() {
		return context instanceof ShaderView.AsWallpaper ||
				context instanceof ContextWrapper wrapper &&
				wrapper.getBaseContext() instanceof WallpaperService;
	}

	@Override
	public boolean hasMicrophone() {
		return !(context instanceof ShaderView.AsScreensaver);
	}

	@Override
	public float refreshRate() {
		float refreshRate = 0f;
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
			Display display = getDisplay(context);
			if (display != null && display.getMode() != null) {
				refreshRate = display.getMode().getRefreshRate();
			}
		} else {
			var windowManager = (WindowManager) context.getSystemService(
					Context.WINDOW_SERVICE);
			if (windowManager != null) {
				refreshRate = windowManager.getDefaultDisplay()
						.getRefreshRate();
			}
		}
		return refreshRate > 0f ? refreshRate : EngineHost.super.refreshRate();
	}

	@SuppressLint("UseRequiresApi")
	@TargetApi(Build.VERSION_CODES.R)
	private static Display getDisplay(Context context) {
		try {
			return context.getDisplay();
		} catch (UnsupportedOperationException e) {
			// Thrown when the context is not associated with a display.
		}
		DisplayManager displayManager = context.getSystemService(
				DisplayManager.class);
		if (displayManager == null) {
			return null;
		}
		return displayManager.getDisplay(Display.DEFAULT_DISPLAY);
	}

	private boolean isGranted(@NonNull String permission) {
		return ContextCompat.checkSelfPermission(context, permission) ==
				PackageManager.PERMISSION_GRANTED;
	}
}
