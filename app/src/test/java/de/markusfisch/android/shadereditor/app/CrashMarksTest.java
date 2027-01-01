package de.markusfisch.android.shadereditor.app;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

import android.app.ActivityManager;
import android.app.Application;
import android.app.ApplicationExitInfo;
import android.content.Context;

import androidx.preference.PreferenceManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivityManager.ApplicationExitInfoBuilder;
import org.robolectric.shadows.ShadowProcess;

import de.markusfisch.android.shadereditor.preference.Preferences;

// Which end of a process that was loading a shader is taken for a crash.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class CrashMarksTest {
	private static final int DIED = 4242;

	private final Context context = RuntimeEnvironment.getApplication();
	private final Preferences preferences = new Preferences();
	private long marked;

	@Before
	public void setUp() {
		ShadowProcess.setPid(99);
		mark(1000);
	}

	// A marker set by the build installed at the given time.
	private void mark(long installed) {
		updated(installed);
		preferences.init(context);
		preferences.setPendingCrashShaderId(0);
		preferences.setPendingCrashFile("");
		preferences.setPendingCrashShaderId(7);
		preferences.setPendingCrashFile("lib\nA.frag");
		marked = preferences.getPendingCrashSince();
		PreferenceManager.getDefaultSharedPreferences(context).edit()
				.putInt(Preferences.PENDING_CRASH_PID, DIED)
				.commit();
	}

	@Test
	public void whatTheShaderCanHaveCausedIsACrash() {
		for (int reason : new int[]{
				ApplicationExitInfo.REASON_CRASH,
				ApplicationExitInfo.REASON_CRASH_NATIVE,
				ApplicationExitInfo.REASON_ANR,
				ApplicationExitInfo.REASON_SIGNALED,
				ApplicationExitInfo.REASON_LOW_MEMORY,
				ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
				ApplicationExitInfo.REASON_EXIT_SELF,
				ApplicationExitInfo.REASON_UNKNOWN}) {
			setUp();
			ended(reason, 100);
			judge();
			kept("reason " + reason);
		}
	}

	@Test
	public void whatItCannotHaveCausedIsNone() {
		for (int reason : new int[]{
				ApplicationExitInfo.REASON_USER_STOPPED,
				ApplicationExitInfo.REASON_PERMISSION_CHANGE,
				ApplicationExitInfo.REASON_DEPENDENCY_DIED,
				ApplicationExitInfo.REASON_OTHER,
				// Swiped away, or force stopped.
				ApplicationExitInfo.REASON_USER_REQUESTED}) {
			setUp();
			ended(reason, 100);
			judge();
			dropped("reason " + reason);
		}
	}

	// Android 17 ends an app over its memory limit: told as other with this
	// description, from 37.2 on as its reason 17.
	@Test
	public void anEndOverTheMemoryLimitIsACrash() {
		ended(ApplicationExitInfo.REASON_OTHER, 100, "MemoryLimiter:AnonSwap");
		judge();
		kept("described");
		setUp();
		ended(17, 100);
		judge();
		kept("reason 17");
	}

	@Test
	public void aForceStopOfAnAppTheShaderHeldUpIsACrash() {
		ended(ApplicationExitInfo.REASON_USER_REQUESTED, CrashMarks.STUCK_MS);
		judge();
		kept("stuck");
	}

	// As adb install -r and a store do, also while a slow shader loads.
	@Test
	public void anUpdateIsNone() {
		ended(ApplicationExitInfo.REASON_USER_REQUESTED, 60_000);
		updated(2000);
		judge();
		dropped("updated");
	}

	@Test
	public void anUpdateAfterACrashKeepsTheCrash() {
		ended(ApplicationExitInfo.REASON_CRASH_NATIVE, 100);
		updated(2000);
		judge();
		kept("crashed, then updated");
	}

	@Test
	public void anEndNothingIsSaidOfIsACrash() {
		judge();
		kept("no record");
	}

	// The marker of a build that noted neither process nor time.
	@Test
	public void theMarkerAnEarlierBuildLeftAtItsUpdateIsNone() {
		PreferenceManager.getDefaultSharedPreferences(context).edit()
				.remove(Preferences.PENDING_CRASH_PID)
				.remove(Preferences.PENDING_CRASH_SINCE)
				.remove(Preferences.PENDING_CRASH_BUILD)
				.commit();
		ended(ApplicationExitInfo.REASON_USER_REQUESTED, 100);
		judge();
		dropped("legacy");
	}

	@Test
	public void theProcessThatSetItHasNotEnded() {
		preferences.setPendingCrashShaderId(8);
		judge();
		assertEquals(8, preferences.getPendingCrashShaderId());
	}

	@Test
	@Config(sdk = 23)
	public void beforeAndroid11OnlyAnUpdateIsToldApart() {
		judge();
		kept("not updated");
		updated(2000);
		judge();
		dropped("updated");
	}

	// Android 6: the app was installed while the clock was ahead, which
	// was then set right; the shader crashes it at every start.
	@Test
	@Config(sdk = 23)
	public void aCrashAfterTheClockWasSetBackIsKept() {
		mark(System.currentTimeMillis() + 86_400_000);
		judge();
		kept("clock set back");
	}

	// No record of the death (lost with a reboot), but an older one of a
	// process that had the same pid.
	@Test
	public void anOlderRecordOfTheSamePidSaysNothing() {
		ended(ApplicationExitInfo.REASON_USER_REQUESTED, -86_400_000);
		judge();
		kept("stale record");
	}

	private void ended(int reason, long after) {
		ended(reason, after, null);
	}

	private void ended(int reason, long after, String description) {
		shadowOf(context.getSystemService(ActivityManager.class))
				.addApplicationExitInfo(ApplicationExitInfoBuilder.newBuilder()
						.setProcessName(context.getPackageName())
						.setPid(DIED)
						.setReason(reason)
						.setTimestamp(marked + after)
						.setDescription(description)
						.build());
	}

	private void updated(long at) {
		shadowOf(context.getPackageManager()).getInternalMutablePackageInfo(
				context.getPackageName()).lastUpdateTime = at;
	}

	private void judge() {
		CrashMarks.judge(context, preferences);
	}

	private void kept(String why) {
		assertEquals(why, 7, preferences.getPendingCrashShaderId());
		assertEquals(why, "lib\nA.frag", preferences.getPendingCrashFile());
	}

	private void dropped(String why) {
		assertEquals(why, 0, preferences.getPendingCrashShaderId());
		assertEquals(why, "", preferences.getPendingCrashFile());
	}
}
