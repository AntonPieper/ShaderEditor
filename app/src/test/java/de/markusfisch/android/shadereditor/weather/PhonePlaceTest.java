package de.markusfisch.android.shadereditor.weather;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.content.Context;
import android.location.Location;
import android.location.LocationManager;
import android.os.SystemClock;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLocationManager;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

import de.markusfisch.android.shadereditor.Screens;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class PhonePlaceTest {
	private static final String NETWORK = LocationManager.NETWORK_PROVIDER;

	private final Application app = RuntimeEnvironment.getApplication();
	private final ShadowLocationManager android = shadowOf((LocationManager)
			app.getSystemService(Context.LOCATION_SERVICE));
	private final PhonePlace phone = new PhonePlace(app);

	@Before
	public void allow() {
		SystemClock.setCurrentTimeMillis(Duration.ofHours(9).toMillis());
		shadowOf(app).grantPermissions(
				Manifest.permission.ACCESS_COARSE_LOCATION);
		android.setProviderEnabled(NETWORK, true);
		// Before Android 9 the first only sets Robolectric's location mode,
		// and the provider says that it is off.
		android.setProviderEnabled(NETWORK, true);
	}

	private static Location at(double latitude, double longitude,
			Duration ago) {
		var at = new Location(NETWORK);
		at.setLatitude(latitude);
		at.setLongitude(longitude);
		at.setAccuracy(2000);
		at.setTime(System.currentTimeMillis() - ago.toMillis());
		at.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos() -
				ago.toNanos());
		return at;
	}

	@Test
	public void whatAndroidKnowsIsTakenWhileItIsNew() {
		android.setLastKnownLocation(NETWORK,
				at(52.52, 13.41, Duration.ofMinutes(59)));
		assertEquals(Town.phone(52.5, 13.4), phone.find());
	}

	// As after a flight.
	@Test
	public void forAnOldOneTheCurrentIsAsked() {
		android.setLastKnownLocation(NETWORK,
				at(52.52, 13.41, Duration.ofHours(5)));
		var found = new AtomicReference<Town>();
		var done = new CountDownLatch(1);
		new Thread(() -> {
			found.set(phone.find());
			done.countDown();
		}).start();
		while (android.getLegacyLocationRequests(NETWORK).isEmpty() &&
				done.getCount() > 0) {
			Thread.yield();
		}
		android.simulateLocation(NETWORK, at(-18.14, 178.44, Duration.ZERO));
		Screens.until("it is found", done);
		assertEquals(Town.phone(-18.1, 178.4), found.get());
	}

	@Test
	public void withoutThePermissionOrLocationNobodySaysIt() {
		android.setLastKnownLocation(NETWORK,
				at(52.52, 13.41, Duration.ZERO));
		shadowOf(app).denyPermissions(
				Manifest.permission.ACCESS_COARSE_LOCATION);
		assertNull(phone.find());
		shadowOf(app).grantPermissions(
				Manifest.permission.ACCESS_COARSE_LOCATION);
		android.setLocationEnabled(false);
		assertNull(phone.find());
	}
}
