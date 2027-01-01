package de.markusfisch.android.shadereditor.weather;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.CancellationSignal;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.location.LocationManagerCompat;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Where the phone is, roughly, as Android tells it. Somebody allows that
 * in WeatherSheet. A wallpaper is told too while the app is closed.
 */
public final class PhonePlace implements WeatherKeeper.Phone {
	// An older one may be of before a journey.
	private static final long FRESH_NANOS = TimeUnit.HOURS.toNanos(1);
	private static final long WAIT_SECONDS = 15;
	// The likeliest first. Android leaves out what the rough place is not
	// enough for.
	private static final List<String> ASKED = List.of("fused",
			LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER);

	private final Context context;

	PhonePlace(@NonNull Context context) {
		this.context = context;
	}

	static boolean isAllowed(@NonNull Context context) {
		return ContextCompat.checkSelfPermission(context,
				Manifest.permission.ACCESS_COARSE_LOCATION) ==
				PackageManager.PERMISSION_GRANTED;
	}

	/** Whether Location is switched on, for any app. */
	public static boolean isOn(@NonNull Context context) {
		var manager = (LocationManager) context.getSystemService(
				Context.LOCATION_SERVICE);
		return manager != null &&
				LocationManagerCompat.isLocationEnabled(manager);
	}

	@Nullable
	@Override
	public Town find() {
		var manager = (LocationManager) context.getSystemService(
				Context.LOCATION_SERVICE);
		if (manager == null || !isAllowed(context)) {
			return null;
		}
		try {
			Location at = last(manager);
			if (at == null) {
				at = current(manager);
			}
			return at != null
					? Town.phone(at.getLatitude(), at.getLongitude()) : null;
		} catch (SecurityException e) {
			// Taken back meanwhile.
			return null;
		}
	}

	// The newest that is new enough.
	@Nullable
	private static Location last(LocationManager manager)
			throws SecurityException {
		Location newest = null;
		long since = SystemClock.elapsedRealtimeNanos() - FRESH_NANOS;
		for (String provider : manager.getProviders(true)) {
			Location at = manager.getLastKnownLocation(provider);
			if (at != null && at.getElapsedRealtimeNanos() > since) {
				newest = at;
				since = at.getElapsedRealtimeNanos();
			}
		}
		return newest;
	}

	@Nullable
	private static Location current(LocationManager manager)
			throws SecurityException {
		List<String> enabled = manager.getProviders(true);
		for (String provider : ASKED) {
			if (enabled.contains(provider)) {
				return current(manager, provider);
			}
		}
		return null;
	}

	@Nullable
	private static Location current(LocationManager manager, String provider)
			throws SecurityException {
		var found = new AtomicReference<Location>();
		var told = new CountDownLatch(1);
		var cancel = new CancellationSignal();
		LocationManagerCompat.getCurrentLocation(manager, provider, cancel,
				Runnable::run, at -> {
					found.set(at);
					told.countDown();
				});
		try {
			if (!told.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
				cancel.cancel();
			}
		} catch (InterruptedException e) {
			cancel.cancel();
			Thread.currentThread().interrupt();
		}
		return found.get();
	}
}
