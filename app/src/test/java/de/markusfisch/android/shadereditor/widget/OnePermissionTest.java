package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Application;
import android.content.pm.PackageManager;
import android.os.Looper;

import androidx.appcompat.app.AppCompatActivity;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;

// The microphone and what the phone plays need one permission: Android asks
// once, and its answer reaches both.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = {23, 35})
public class OnePermissionTest {
	private static final String PERMISSION = Manifest.permission.RECORD_AUDIO;

	@Rule
	public final Screens screens = new Screens();

	private final List<String> told = new ArrayList<>();

	// They are kept for a run of the app.
	@Before
	@After
	public void aNewRun() {
		for (String set : List.of("requested", "asking")) {
			ReflectionHelpers.<Set<String>>getStaticField(
					ContextEngineHost.class, set).clear();
		}
	}

	@Test
	public void bothHearThatItWasRefused() {
		answer(PackageManager.PERMISSION_DENIED);
		assertEquals(List.of("no microphone", "no playback"), told);
	}

	@Test
	public void bothHearThatItWasGranted() {
		answer(PackageManager.PERMISSION_GRANTED);
		assertEquals(List.of("microphone", "playback"), told);
	}

	private void answer(int answer) {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		var activity = controller.setup().get();
		var host = new ContextEngineHost(activity,
				new PictureCover(activity.getWindow().getDecorView()));
		assertTrue(host.onPermissionNeeded(PERMISSION,
				() -> told.add("microphone"),
				() -> told.add("no microphone")));
		assertTrue(host.onPlaybackPermissionNeeded(
				() -> told.add("playback"), () -> told.add("no playback")));
		idle();
		var asked = Shadows.shadowOf(activity).getLastRequestedPermission();
		assertEquals(List.of(PERMISSION), List.of(asked.requestedPermissions));
		assertEquals(List.of(), told);
		activity.onRequestPermissionsResult(asked.requestCode,
				asked.requestedPermissions, new int[]{answer});
		idle();
	}

	private static void idle() {
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}
}
