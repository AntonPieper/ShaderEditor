package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.media.AudioManager;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.CompoundButton;
import android.widget.Switch;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.preference.PreferenceManager;

import com.google.android.material.snackbar.Snackbar;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowAudioManager;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.hardware.SoundPlayer.Loss;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.ShaderView;

// The speaker in the bar on the real screen. The test is the engine: it says
// what sounds and what silences it, and asks what the screen lets out.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "w360dp-h808dp-port-xhdpi",
		shadows = {SoundSwitchTest.Keyboard.class,
				SoundSwitchTest.Volume.class})
public class SoundSwitchTest {
	// Robolectric has none to be open.
	@Implements(SoftKeyboard.class)
	public static class Keyboard {
		static boolean open;

		@Implementation
		protected static boolean isOpen(View view) {
			return open;
		}
	}

	// Robolectric shows no slider.
	@Implements(AudioManager.class)
	public static class Volume extends ShadowAudioManager {
		static final List<String> asked = new ArrayList<>();

		@Implementation
		protected void adjustStreamVolume(int stream, int direction,
				int flags) {
			asked.add(stream + " " + direction + " " + flags);
		}
	}

	private static final String SLIDER = AudioManager.STREAM_MUSIC + " " +
			AudioManager.ADJUST_SAME + " " + AudioManager.FLAG_SHOW_UI;

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;

	@Before
	public void start() throws IOException {
		File folder = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
		new File(folder, "Harp").mkdirs();
		write(new File(folder, "Harp/main.frag"),
				"#pragma se sound \"strings.frag\"\nvoid main() {}\n");
		write(new File(folder, "Harp/strings.frag"), "void main() {}\n");
		write(new File(folder, "other.frag"), "void main() {}\n");
		// Its one control is in the file of its sound.
		new File(folder, "Knob").mkdirs();
		write(new File(folder, "Knob/main.frag"),
				"#pragma se sound \"knob.frag\"\nvoid main() {}\n");
		write(new File(folder, "Knob/knob.frag"), """
				#pragma se control min=0 max=1
				const float SIZE = 0.5;
				void main() {
					gl_FragColor = vec4(SIZE);
				}
				""");
		write(new File(folder, "notes.md"), "# Notes\n");
		volume(5);
		letOut(true);
		// As the manifest of androidx.core gives it before Android 13.
		var app = RuntimeEnvironment.getApplication();
		Shadows.shadowOf(app).grantPermissions(app.getPackageName() +
				".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION");
		screen = screens.build(MainActivity.class).setup();
		screen.windowFocusChanged(true);
		Screens.awaitFirstFile(screen);
		open("Harp/main.frag");
	}

	@After
	public void end() {
		Keyboard.open = false;
		Volume.asked.clear();
	}

	@Test
	public void onlyAShaderWithASoundHasItAndItStartsSilent() {
		assertFalse(shows(R.id.bar_sound));
		sounds(true);
		assertTrue(shows(R.id.bar_sound));
		assertSilent();
		assertNull(message());
		assertEquals(AudioManager.STREAM_MUSIC,
				screen.get().getVolumeControlStream());
		// The line is taken out while it is heard, and comes back.
		tap();
		sounds(false);
		assertFalse(shows(R.id.bar_sound));
		sounds(true);
		assertTrue(shows(R.id.bar_sound));
		assertSilent();
	}

	@Test
	public void withControlsTheBarHasAdjustAloneAndThePanelTheSwitchFirst() {
		open("Knob/main.frag");
		sounds(true);
		Screens.until("Adjust", () -> shows(R.id.bar_adjust));
		assertFalse(shows(R.id.bar_sound));
		assertEquals(sound(R.string.state_off), heardSaid());
		view(R.id.bar_adjust).performClick();
		settle();
		CompoundButton sound = screen.get().findViewById(R.id.control_sound);
		assertTrue(sound.isShown());
		assertFalse(sound.isChecked());
		ViewGroup list = screen.get().findViewById(R.id.control_list);
		assertEquals(view(R.id.control_sound_row), list.getChildAt(0));
		assertEquals(2, list.getChildCount());
		sound.performClick();
		settle();
		assertTrue(audible());
		// Reset all is for the controls.
		view(R.id.control_reset).performClick();
		settle();
		assertTrue(audible());
		assertTrue(sound.isChecked());
		view(R.id.control_done).performClick();
		settle();
		assertFalse(shows(R.id.bar_sound));
		assertEquals(sound(R.string.state_on), heardSaid());
		// What takes the sound shows in the panel and on the sign.
		view(R.id.bar_adjust).performClick();
		listener().onSilenced(Loss.APP);
		settle();
		assertFalse(sound.isChecked());
		assertEquals(sound(R.string.state_off), heardSaid());
		assertEquals(text(R.string.sound_off_app), words(message()));
		sounds(false);
		assertNull(heardSaid());
	}

	@Test
	public void untilOneWasLetOutEachOpenedShaderSaysOnceThatItHasASound() {
		letOut(false);
		for (String name : new String[]{"Harp/main.frag", "Knob/main.frag"}) {
			open("other.frag");
			assertNull(message());
			open(name);
			assertNull(message());
			sounds(true);
			assertEquals(text(R.string.sound_there), words(message()));
			assertFalse(audible());
			message().dismiss();
			settle();
			// An edit is the same shader.
			sounds(true);
			assertNull(message());
		}
		open("Harp/main.frag");
		sounds(true);
		message().getView().findViewById(com.google.android.material.R.id
				.snackbar_action).performClick();
		settle();
		assertHeard();
		assertNull(message());
		open("Knob/main.frag");
		sounds(true);
		assertNull(message());
		assertFalse(audible());
	}

	@Test
	public void theSwitchItselfTakesThatMessageAwayForGood() {
		letOut(false);
		reopen();
		sounds(true);
		tap();
		assertHeard();
		assertNull(message());
		reopen();
		sounds(true);
		assertNull(message());
	}

	@Test
	public void thatItHasASoundWaitsForWhatIsOverTheShader() {
		letOut(false);
		reopen();
		BarFrame frame = ReflectionHelpers.getField(screen.get(), "frame");
		frame.openShaders();
		settle();
		sounds(true);
		assertNull(message());
		screen.get().getOnBackPressedDispatcher().onBackPressed();
		settle();
		assertEquals(text(R.string.sound_there), words(message()));
		// What comes over it takes it away, and it does not come again.
		frame.openShaders();
		settle();
		assertNull(message());
		screen.get().getOnBackPressedDispatcher().onBackPressed();
		settle();
		assertNull(message());
	}

	@Test
	public void thatItHasASoundIsNotSaidOverAnErrorOrTheControls() {
		letOut(false);
		reopen();
		listener().onDiagnostics(List.of(new ProjectDiagnostic(
				ProjectDiagnostic.Severity.ERROR, "Wrong", null, 2)));
		settle();
		sounds(true);
		assertNull(message());
		open("Knob/main.frag");
		Screens.until("Adjust", () -> shows(R.id.bar_adjust));
		view(R.id.bar_adjust).performClick();
		sounds(true);
		assertNull(message());
		view(R.id.control_sound).performClick();
		settle();
		view(R.id.control_done).performClick();
		settle();
		assertNull(message());
	}

	@Test
	public void afterATurnOrOutOfSightItIsNotSaidThatItHasASound() {
		letOut(false);
		reopen();
		sounds(true);
		assertEquals(text(R.string.sound_there), words(message()));
		screen.recreate();
		awaitOpen("Harp/main.frag");
		sounds(true);
		assertNull(message());
		screen.pause().stop();
		screen.start().resume();
		settle();
		sounds(true);
		assertNull(message());
	}

	private void reopen() {
		open("other.frag");
		open("Harp/main.frag");
	}

	private static void letOut(boolean ever) {
		var app = RuntimeEnvironment.getApplication();
		PreferenceManager.getDefaultSharedPreferences(app).edit()
				.putBoolean("sound_let_out", ever).commit();
	}

	private String sound(int state) {
		return text(R.string.passes_sound) + " " + text(state);
	}

	// In Full screen the panel lies over the screen the messages are in.
	@Test
	public void aMessageStandsOverTheControlsAndNotUnderThem() {
		open("Knob/main.frag");
		sounds(true);
		Screens.until("Adjust", () -> shows(R.id.bar_adjust));
		view(R.id.bar_code).performClick();
		settle();
		view(R.id.bar_adjust).performClick();
		settle();
		volume(0);
		view(R.id.control_sound).performClick();
		settle();
		assertEquals(text(R.string.sound_volume_zero), words(message()));
		assertEquals(view(R.id.control_panel), message().getAnchorView());
		view(R.id.control_done).performClick();
		settle();
		assertEquals(view(R.id.bar_room), message().getAnchorView());
	}

	// Sideways the panel is as high as the screen: beside it, then.
	@Test
	@Config(qualifiers = "w780dp-h360dp-land-xhdpi")
	public void sidewaysAMessageStandsBesideTheControls() {
		open("Knob/main.frag");
		sounds(true);
		Screens.until("Adjust", () -> shows(R.id.bar_adjust));
		view(R.id.bar_code).performClick();
		settle();
		view(R.id.bar_adjust).performClick();
		settle();
		volume(0);
		view(R.id.control_sound).performClick();
		settle();
		int[] panel = new int[2];
		view(R.id.control_panel).getLocationOnScreen(panel);
		View bar = message().getView();
		int[] at = new int[2];
		bar.getLocationOnScreen(at);
		assertTrue(bar.getWidth() > 0);
		assertTrue(at[0] + bar.getWidth() <= panel[0]);
	}

	@Nullable
	private String heardSaid() {
		CharSequence said = AccessibilityNodeInfoCompat.wrap(
				view(R.id.bar_adjust).createAccessibilityNodeInfo())
				.getStateDescription();
		return said == null ? null : said.toString();
	}

	@Test
	public void aTapLetsItOutAndTheNextSilencesIt() {
		sounds(true);
		tap();
		assertHeard();
		tap();
		assertSilent();
		// Two before anything else is done.
		view(R.id.bar_sound).performClick();
		view(R.id.bar_sound).performClick();
		settle();
		assertSilent();
		assertNull(message());
	}

	@Test
	public void itStandsBesideTheKeysWhileItIsHeard() {
		sounds(true);
		type();
		assertFalse(shows(R.id.tool_sound));
		screen.get().findViewById(R.id.bar_sound).performClick();
		settle();
		assertTrue(shows(R.id.tool_sound));
		view(R.id.tool_sound).performClick();
		settle();
		assertFalse(shows(R.id.tool_sound));
		assertSilent();
	}

	@Test
	public void anotherShaderStartsSilentAndAnotherFileOfItGoesOn() {
		sounds(true);
		tap();
		files().switchTo(ProjectPath.of("Harp/strings.frag"));
		awaitOpen("Harp/strings.frag");
		sounds(true);
		assertHeard();
		open("other.frag");
		assertFalse(audible());
		assertFalse(shows(R.id.bar_sound));
		open("Harp/main.frag");
		sounds(true);
		assertSilent();
		tap();
		pictures().showNothing();
		assertFalse(audible());
		assertFalse(shows(R.id.bar_sound));
	}

	// A note hides the shader, which rests there.
	@Test
	public void underANoteItIsSilentAndStaysSo() {
		sounds(true);
		tap();
		assertTrue(plays());
		open("notes.md");
		assertTrue(pictures().showsPicture());
		assertFalse(audible());
		assertFalse(shows(R.id.bar_sound));
		open("Harp/main.frag");
		assertTrue(shows(R.id.bar_sound));
		assertSilent();
		assertNull(message());
	}

	@Test
	public void underTheListItIsSilentAndStaysSo() {
		sounds(true);
		tap();
		listener().onSilenced(Loss.APP);
		settle();
		BarFrame frame = ReflectionHelpers.getField(screen.get(), "frame");
		for (int i = 0; i < 2; ++i) {
			frame.openShaders();
			settle();
			assertFalse(audible());
			assertFalse(shows(R.id.bar_sound));
			// Its way back would let out what is not seen.
			assertNull(message());
			screen.get().getOnBackPressedDispatcher().onBackPressed();
			settle();
			assertTrue(shows(R.id.bar_sound));
			assertSilent();
			tap();
			assertTrue(plays());
		}
	}

	// There the shader runs on, and the page pushes what ends the bar.
	@Test
	@Config(qualifiers = "w780dp-h360dp-land-xhdpi")
	public void besideTheListItIsHeardAndGoesAlongWithTheBarsEnd() {
		sounds(true);
		tap();
		BarFrame frame = ReflectionHelpers.getField(screen.get(), "frame");
		frame.openShaders();
		settle();
		assertTrue(plays());
		assertHeard();
		assertTrue(shows(R.id.bar_sound));
		SheetPath path = ReflectionHelpers.getField(
				ReflectionHelpers.getField(frame, "sheet"), "path");
		path.lay(.5f);
		assertTrue(view(R.id.bar_shaders).getTranslationX() > 0);
		assertEquals(view(R.id.bar_shaders).getTranslationX(),
				view(R.id.bar_sound).getTranslationX(), 0);
		path.lay(1);
		assertEquals(0, view(R.id.bar_sound).getTranslationX(), 0);
	}

	// Every opening and closing of the list cut it for half a second.
	@Test
	public void aSlowPictureThatStandsWhileTheSheetMovesIsHeardOn() {
		sounds(true);
		tap();
		ReflectionHelpers.setField(pictures(), "rate", 10);
		pictures().yieldTo(true);
		assertTrue(ReflectionHelpers.<Boolean>getField(engine(), "paused"));
		assertTrue(plays());
		// A pause is still one, before and after the sheet stands.
		pictures().setPaused(true);
		assertFalse(plays());
		pictures().yieldTo(false);
		assertFalse(plays());
		pictures().yieldTo(true);
		assertFalse(plays());
		pictures().setPaused(false);
		assertTrue(plays());
		pictures().yieldTo(false);
		assertTrue(plays());
	}

	// The bar beside the list has no width for a state, it and the name.
	@Test
	@Config(qualifiers = "w640dp-h360dp-land-xhdpi")
	public void besideTheListItGivesWayToAnError() {
		sounds(true);
		tap();
		listener().onDiagnostics(List.of(new ProjectDiagnostic(
				ProjectDiagnostic.Severity.ERROR, "Wrong", null, 2)));
		settle();
		assertTrue(shows(R.id.bar_state));
		assertTrue(shows(R.id.bar_sound));
		BarFrame frame = ReflectionHelpers.getField(screen.get(), "frame");
		frame.openShaders();
		settle();
		assertTrue(shows(R.id.bar_state));
		assertFalse(shows(R.id.bar_sound));
		assertTrue(plays());
		screen.get().getOnBackPressedDispatcher().onBackPressed();
		settle();
		assertTrue(shows(R.id.bar_sound));
		assertHeard();
	}

	@Test
	public void aBrokenBuildPauseAndRestartLeaveItOn() {
		sounds(true);
		tap();
		listener().onLastPicture(true);
		listener().onDiagnostics(List.of(new ProjectDiagnostic(
				ProjectDiagnostic.Severity.ERROR, "Wrong", null, 2)));
		settle();
		assertHeard();
		pictures().setPaused(true);
		assertHeard();
		pictures().restart();
		pictures().setPaused(false);
		assertHeard();
	}

	@Test
	public void outOfSightItFallsSilentAndSaysNothing() {
		sounds(true);
		tap();
		screen.pause().stop();
		assertFalse(audible());
		screen.start().resume();
		settle();
		sounds(true);
		assertSilent();
		assertNull(message());
	}

	@Test
	public void aTurnKeepsWhatIsHeardAndWhatIsNot() {
		sounds(true);
		for (boolean heard : new boolean[]{true, false}) {
			tap();
			ShaderEngine before = engine();
			screen.recreate();
			assertNotSame(before, engine());
			awaitOpen("Harp/main.frag");
			assertEquals(heard, audible());
			sounds(true);
			assertEquals(heard, audible());
			assertEquals(heard, isChecked());
			assertNull(message());
		}
	}

	@Test
	public void whatTakesTheSoundIsSaidWithTheWayBack() {
		sounds(true);
		for (Loss why : new Loss[]{Loss.APP, Loss.FAILED}) {
			tap();
			listener().onSilenced(why);
			settle();
			assertSilent();
			Snackbar said = message();
			assertEquals(text(why == Loss.APP ? R.string.sound_off_app
					: R.string.sound_off_failed), words(said));
			// Once, at once, whatever the screen reader reads.
			assertEquals(View.ACCESSIBILITY_LIVE_REGION_ASSERTIVE,
					said.getView().getAccessibilityLiveRegion());
			TextView back = said.getView().findViewById(
					com.google.android.material.R.id.snackbar_action);
			assertEquals(text(R.string.turn_on), back.getText().toString());
			back.performClick();
			settle();
			assertHeard();
			assertNull(message());
			tap();
		}
	}

	// Its way back would let out another shader.
	@Test
	public void aReasonGoesWithItsShader() {
		sounds(true);
		tap();
		listener().onSilenced(Loss.APP);
		settle();
		open("other.frag");
		assertNull(message());
	}

	@Test
	public void aReasonThatComesAfterATapIsNotSaid() {
		sounds(true);
		tap();
		listener().onSilenced(Loss.APP);
		view(R.id.bar_sound).performClick();
		settle();
		assertSilent();
		assertNull(message());
	}

	// Pulled out while the screen turns.
	@Test
	public void aReasonIsSaidOnTheScreenMadeAgain() {
		sounds(true);
		tap();
		ReflectionHelpers.setField(sound(), "turned", true);
		unplug();
		screen.recreate();
		awaitOpen("Harp/main.frag");
		assertEquals(text(R.string.sound_off_headphones), words(message()));
		assertFalse(audible());
	}

	// Paused, no loudspeaker is open; Play must not open the phone's own.
	@Test
	public void headphonesPulledOutWhileItIsPausedSilenceIt() {
		sounds(true);
		tap();
		pictures().setPaused(true);
		screen.recreate();
		awaitOpen("Harp/main.frag");
		sounds(true);
		assertTrue(audible());
		unplug();
		settle();
		assertSilent();
		assertEquals(text(R.string.sound_off_headphones), words(message()));
		pictures().setPaused(false);
		settle();
		assertSilent();
	}

	@Test
	public void headphonesMatterOnlyWhileItIsOn() {
		sounds(true);
		unplug();
		settle();
		assertNull(message());
		assertEquals(0, listening());
		tap();
		assertEquals(1, listening());
		tap();
		assertEquals(0, listening());
		tap();
		screen.pause().stop().destroy();
		assertEquals(0, listening());
	}

	@Test
	public void atVolumeZeroAndroidsSliderComesWithTheReason() {
		sounds(true);
		volume(0);
		tap();
		assertHeard();
		assertEquals(List.of(SLIDER), Volume.asked);
		assertEquals(text(R.string.sound_volume_zero), words(message()));
		// The keys raise it: nothing else to do.
		volume(3);
		settle();
		assertHeard();
		tap();
		assertNull(message());
		tap();
		assertEquals(List.of(SLIDER), Volume.asked);
	}

	@Test
	public void aScreenReaderHearsASwitch() {
		sounds(true);
		View sign = view(R.id.bar_sound);
		for (int turnsTo : new int[]{R.string.sound_turn_on,
				R.string.sound_turn_off}) {
			AccessibilityNodeInfo info = sign.createAccessibilityNodeInfo();
			assertEquals(Switch.class.getName(),
					String.valueOf(info.getClassName()));
			assertEquals(text(R.string.passes_sound),
					String.valueOf(info.getContentDescription()));
			assertTrue(info.isCheckable());
			assertEquals(turnsTo == R.string.sound_turn_off,
					info.isChecked());
			assertEquals(text(turnsTo), click(info));
			assertEquals(text(turnsTo == R.string.sound_turn_off
					? R.string.state_on : R.string.state_off), state(sign));
			tap();
		}
	}

	// A screen reader speaks the new state of what it stands on only where
	// the change is told as one of the state. Before Android 11 the parent
	// tells it, out of this test's sight.
	@Test
	@Config(sdk = 35)
	public void aScreenReaderIsToldTheNewStateAfterEachTap() {
		Shadows.shadowOf(RuntimeEnvironment.getApplication()
				.getSystemService(AccessibilityManager.class))
				.setEnabled(true);
		sounds(true);
		View sign = view(R.id.bar_sound);
		var told = new ArrayList<String>();
		((ViewGroup) sign.getParent()).setAccessibilityDelegate(
				new View.AccessibilityDelegate() {
			@Override
			public boolean onRequestSendAccessibilityEvent(
					@NonNull ViewGroup host, @NonNull View child,
					@NonNull AccessibilityEvent event) {
				if (child == sign && (event.getContentChangeTypes() &
						AccessibilityEvent
								.CONTENT_CHANGE_TYPE_STATE_DESCRIPTION) != 0) {
					told.add(state(sign));
				}
				return true;
			}
		});
		assertEquals(text(R.string.state_off), state(sign));
		tap();
		tap();
		assertEquals(List.of(text(R.string.state_on),
				text(R.string.state_off)), told);
	}

	private static String state(View view) {
		return String.valueOf(AccessibilityNodeInfoCompat.wrap(
				view.createAccessibilityNodeInfo()).getStateDescription());
	}

	@Test
	public void thePictureAloneHasItAsAnAction() {
		sounds(true);
		assertEquals(List.of(), acts());
		((Frame) ReflectionHelpers.getField(screen.get(), "frame"))
				.fullScreen().start();
		settle();
		assertTrue(shows(R.id.bar_sound));
		assertEquals(List.of(text(R.string.sound_turn_on)), acts());
		act(R.string.sound_turn_on);
		assertHeard();
		assertEquals(List.of(text(R.string.sound_turn_off)), acts());
		act(R.string.sound_turn_off);
		assertSilent();
		((Frame) ReflectionHelpers.getField(screen.get(), "frame"))
				.fullScreen().end();
		settle();
		assertEquals(List.of(), acts());
	}

	private List<String> acts() {
		var acts = new ArrayList<String>();
		for (var action : view(R.id.preview).createAccessibilityNodeInfo()
				.getActionList()) {
			String says = String.valueOf(action.getLabel());
			if (says.equals(text(R.string.sound_turn_on)) ||
					says.equals(text(R.string.sound_turn_off))) {
				acts.add(says);
			}
		}
		return acts;
	}

	private void act(int label) {
		for (var action : view(R.id.preview).createAccessibilityNodeInfo()
				.getActionList()) {
			if (text(label).contentEquals(
					String.valueOf(action.getLabel()))) {
				view(R.id.preview).performAccessibilityAction(
						action.getId(), null);
				settle();
				return;
			}
		}
		throw new AssertionError(text(label));
	}

	private static String click(AccessibilityNodeInfo info) {
		for (var action : info.getActionList()) {
			if (action.getId() == AccessibilityNodeInfo.ACTION_CLICK) {
				return String.valueOf(action.getLabel());
			}
		}
		return "";
	}

	private void assertSilent() {
		assertFalse(audible());
		assertFalse(isChecked());
	}

	private void assertHeard() {
		assertTrue(audible());
		assertTrue(isChecked());
	}

	// Whether a sound the engine has is heard: not where it rests.
	private boolean plays() {
		return audible() && !(boolean) ReflectionHelpers.getField(
				ReflectionHelpers.getField(engine(), "sound"), "paused");
	}

	private static void unplug() {
		RuntimeEnvironment.getApplication().sendBroadcast(new Intent(
				AudioManager.ACTION_AUDIO_BECOMING_NOISY));
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	private static long listening() {
		return Shadows.shadowOf(RuntimeEnvironment.getApplication())
				.getRegisteredReceivers().stream()
				.filter(r -> r.intentFilter.hasAction(
						AudioManager.ACTION_AUDIO_BECOMING_NOISY))
				.count();
	}

	private boolean isChecked() {
		return view(R.id.bar_sound).createAccessibilityNodeInfo().isChecked();
	}

	private boolean audible() {
		return ReflectionHelpers.getField(ReflectionHelpers.getField(
				engine(), "sound"), "audible");
	}

	private ShaderEngine engine() {
		return ((ShaderView) view(R.id.preview)).getEngine();
	}

	private ShaderEngine.Listener listener() {
		return ReflectionHelpers.getField(engine(), "listener");
	}

	// As the engine says it of each build that draws.
	private void sounds(boolean has) {
		listener().onSound(has);
		settle();
	}

	private void tap() {
		view(R.id.bar_sound).performClick();
		settle();
	}

	private Snackbar message() {
		Object kept = screen.get().getWindow().getDecorView().getTag(
				R.id.message_kept);
		return kept instanceof Snackbar bar && bar.isShownOrQueued()
				? bar : null;
	}

	private static String words(Snackbar bar) {
		return ((TextView) bar.getView().findViewById(com.google.android
				.material.R.id.snackbar_text)).getText().toString();
	}

	private static void volume(int level) {
		RuntimeEnvironment.getApplication().getSystemService(
				AudioManager.class).setStreamVolume(
				AudioManager.STREAM_MUSIC, level, 0);
	}

	private void type() {
		EditorFragment editor = ReflectionHelpers.getField(screen.get(),
				"editorFragment");
		editor.findableCode().requestFocus();
		Keyboard.open = true;
		view(R.id.main_layout).requestLayout();
		settle();
		assertTrue(shows(R.id.extra_keys));
	}

	private void open(String name) {
		files().open(files().key(), ProjectPath.of(name), false);
		awaitOpen(name);
	}

	private void awaitOpen(String name) {
		ProjectPath path = ProjectPath.of(name);
		Screens.until(name + " is open", () -> files().file() != null &&
				path.equals(files().file().getPath()));
		settle();
		if (name.endsWith(".frag")) {
			// Its shader, by name: until that is built, the switch and the
			// files both still hold the one before, or none, and its late
			// plan would silence what the test has turned on since.
			ProjectPath shader = name.startsWith("Harp/")
					? ProjectPath.of("Harp/main.frag") : path;
			Screens.until(name + " runs", () -> {
				Object picture = files().picture();
				return picture != null && shader.equals(
						ReflectionHelpers.getField(picture, "path")) &&
						ReflectionHelpers.getField(ReflectionHelpers.getField(
								sound(), "state"), "picture") == picture;
			});
		}
		Snackbar bar = message();
		if (bar != null && !words(bar).startsWith("Sound")) {
			bar.dismiss();
			settle();
		}
	}

	private void settle() {
		Shadows.shadowOf(Looper.getMainLooper())
				.idleFor(Duration.ofMillis(500));
		View root = screen.get().getWindow().getDecorView();
		var metrics = root.getResources().getDisplayMetrics();
		for (int i = 0; i < 2; ++i) {
			root.measure(View.MeasureSpec.makeMeasureSpec(
							metrics.widthPixels, View.MeasureSpec.EXACTLY),
					View.MeasureSpec.makeMeasureSpec(metrics.heightPixels,
							View.MeasureSpec.EXACTLY));
			root.layout(0, 0, root.getMeasuredWidth(),
					root.getMeasuredHeight());
			Shadows.shadowOf(Looper.getMainLooper()).idle();
		}
	}

	private boolean shows(int id) {
		return view(id).isShown();
	}

	private View view(int id) {
		return screen.get().findViewById(id);
	}

	private String text(int id) {
		return screen.get().getString(id);
	}

	private Object sound() {
		return ReflectionHelpers.getField(ReflectionHelpers.getField(
				screen.get(), "frame"), "sound");
	}

	private Object library() {
		return ReflectionHelpers.getField(screen.get(), "screen");
	}

	private ShaderViewManager pictures() {
		return ReflectionHelpers.getField(screen.get(), "shaderViewManager");
	}

	private ProjectFileManager files() {
		return ReflectionHelpers.getField(library(), "files");
	}

	private static void write(File file, String text) throws IOException {
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}
}
