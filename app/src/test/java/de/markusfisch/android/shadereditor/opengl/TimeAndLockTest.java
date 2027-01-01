package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.lifecycle.LifecycleOwner;
import org.robolectric.RuntimeEnvironment;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.TimeZone;

// utcOffset and locked.
@RunWith(RobolectricTestRunner.class)
public class TimeAndLockTest {
	private static final class Host implements EngineHost {
		@NonNull
		@Override
		public Context context() {
			return RuntimeEnvironment.getApplication();
		}

		@Override
		public boolean onPermissionNeeded(@NonNull String permission,
				@NonNull Runnable granted, @NonNull Runnable denied) {
			return false;
		}

		@Override
		public boolean onNotificationAccessNeeded() {
			return false;
		}

		@Override
		public LifecycleOwner cameraOwner() {
			return null;
		}
	}

	private final TimeZone before = TimeZone.getDefault();

	@After
	public void restoreTheZone() {
		TimeZone.setDefault(before);
	}

	// 2026-07-01 12:00:00 UTC.
	private long millis = 1782907200000L;

	@Test
	public void dateLessUtcOffsetIsUtcAlsoAfterTheZoneOrSummerTimeChanged() {
		var clock = new SystemSources.Clock(() -> millis);
		TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kathmandu"));
		assertUtc(clock, 20700);
		TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"));
		millis += 1000;
		assertUtc(clock, 7200);
		// The hour summer time ends.
		millis = 1792889999000L;
		assertUtc(clock, 7200);
		millis += 1000;
		assertUtc(clock, 3600);
		TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Marquesas"));
		millis += 1000;
		assertUtc(clock, -34200);
	}

	private void assertUtc(SystemSources.Clock clock, int offset) {
		clock.update(0);
		assertEquals(offset, clock.utcOffset);
		assertEquals(millis / 1000 % 86400,
				Math.floorMod((long) clock.secondOfDay - clock.utcOffset, 86400L));
	}

	@Test
	public void lockedIsToldOnUnlockAndAskedWhenInSight() {
		var sources = new UniformSources(new Host());
		var changes = new int[1];
		sources.setOnChange(change -> ++changes[0]);
		keyguard(true);
		var lock = sources.start(SystemSources.LockScreen.KEY);
		assertEquals(true, lock.locked());

		// The keyguard may still say locked while it goes.
		send(Intent.ACTION_USER_PRESENT);
		assertEquals(false, lock.locked());
		assertEquals(1, changes[0]);

		send(Intent.ACTION_SCREEN_OFF);
		assertEquals(true, lock.locked());
		keyguard(false);
		send(Intent.ACTION_SCREEN_ON);
		assertEquals(false, lock.locked());

		keyguard(true);
		sources.comeBack(false, false, false);
		assertEquals(true, lock.locked());
		assertEquals(4, changes[0]);

		sources.stop();
		send(Intent.ACTION_USER_PRESENT);
		assertEquals(true, lock.locked());
	}

	private static void keyguard(boolean locked) {
		shadowOf(RuntimeEnvironment.getApplication().getSystemService(
				KeyguardManager.class)).setKeyguardLocked(locked);
	}

	private static void send(String action) {
		RuntimeEnvironment.getApplication().sendBroadcast(new Intent(action));
		shadowOf(Looper.getMainLooper()).idle();
	}
}
