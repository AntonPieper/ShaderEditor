package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.media.AudioManager;
import android.os.Looper;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Switch;
import android.widget.TextView;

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
		write(new File(folder, "notes.md"), "# Notes\n");
		volume(5);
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
		open("notes.md");
		// Its picture runs on beside a note, and so does the sound.
		assertTrue(pictures().showsPicture());
		assertHeard();
		pictures().showNothing();
		assertFalse(audible());
		assertFalse(shows(R.id.bar_sound));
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
		// The engine tells it before the screen knows.
		listener().onSilenced(Loss.GONE);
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
		for (Loss why : new Loss[]{Loss.APP, Loss.HEADPHONES, Loss.FAILED}) {
			tap();
			listener().onSilenced(why);
			settle();
			assertSilent();
			Snackbar said = message();
			assertEquals(text(why == Loss.APP ? R.string.sound_off_app
					: why == Loss.HEADPHONES ? R.string.sound_off_headphones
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
		listener().onSilenced(Loss.HEADPHONES);
		screen.recreate();
		awaitOpen("Harp/main.frag");
		assertEquals(text(R.string.sound_off_headphones), words(message()));
		assertFalse(audible());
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
			tap();
		}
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
			Screens.until(name + " runs", () -> ReflectionHelpers.getField(
					ReflectionHelpers.getField(sound(), "state"),
					"picture") == files().picture());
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
