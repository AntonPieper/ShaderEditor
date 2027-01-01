package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Looper;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.CompoundButton;
import android.widget.Switch;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;

import com.google.android.material.slider.Slider;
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
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowAudioManager;
import org.robolectric.shadows.ShadowPopupMenu;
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
import de.markusfisch.android.shadereditor.activity.PreviewActivity;
import de.markusfisch.android.shadereditor.editor.NewSound;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.hardware.SoundPlayer.Loss;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.opengl.SongPlace;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.ShaderView;

// The speaker in the bar on the real screen. The test is the engine: it says
// what sounds and what silences it, and asks what the screen lets out.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "w360dp-h808dp-port-xhdpi",
		shadows = {SoundSwitchTest.Keyboard.class,
				SoundSwitchTest.Volume.class, SoundSwitchTest.Engine.class})
@GraphicsMode(GraphicsMode.Mode.NATIVE)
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

	// Without GL none has a song.
	@Implements(ShaderEngine.class)
	public static class Engine {
		static SongPlace song;
		static double from;

		@Implementation
		protected SongPlace song() {
			return song;
		}

		@Implementation
		protected void playSongFrom(double micros) {
			from = micros;
		}
	}

	private static final String SLIDER = AudioManager.STREAM_MUSIC + " " +
			AudioManager.ADJUST_SAME + " " + AudioManager.FLAG_SHOW_UI;

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;

	@Before
	public void start() throws IOException {
		File folder = folder("");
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
		// As the manifest of androidx.core gives it before Android 13.
		var app = RuntimeEnvironment.getApplication();
		Shadows.shadowOf(app).grantPermissions(app.getPackageName() +
				".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION");
		screen = screens.build(MainActivity.class).setup();
		screen.windowFocusChanged(true);
		Screens.awaitFirstFile(screen);
		open("Harp/main.frag");
	}

	private static File folder(String name) {
		return new File((File) ReflectionHelpers.callInstanceMethod(
				new Projects(RuntimeEnvironment.getApplication()).library(),
				"folder"), name);
	}

	@After
	public void end() {
		Keyboard.open = false;
		Volume.asked.clear();
		Engine.song = null;
	}

	private void openSong() throws IOException {
		add("Song/main.frag", SONG);
		add("Song/Night drive.mp3", "\0\1");
		open("Song/main.frag");
		Engine.song = new SongPlace(ProjectPath.of("Song/Night drive.mp3"),
				222e6, 72e6, true);
		sounds(true);
		view(R.id.bar_adjust).performClick();
		settle();
	}

	private static final String SONG =
			"#pragma se sound \"Night drive.mp3\"\nvoid main() {}\n";

	// The shader has no control: the panel is there for the song.
	@Test
	public void aSongHasItsNameAndItsPlaceUnderAdjust() throws IOException {
		openSong();
		assertEquals("Night drive", chip(R.id.control_song));
		assertEquals(text(R.string.menu_btn), click(view(R.id.control_song)
				.createAccessibilityNodeInfo()));
		assertEquals("1:12", chip(R.id.control_song_at));
		assertEquals("3:42", chip(R.id.control_song_length));
		assertEquals(72, ((Slider) view(R.id.control_song_slider))
				.getValue(), 1e-6);
		Engine.song = null;
		sounds(false);
		assertFalse(shows(R.id.control_panel));
		assertFalse(shows(R.id.bar_adjust));
	}

	@Test
	public void aFilmBeginsAtThePlaceChosenLastElseAtTheBeginning()
			throws IOException {
		openSong();
		assertEquals("silent: the sound is off", frame().filmSays());
		view(R.id.control_sound).performClick();
		settle();
		assertEquals("from 0:00, with Night drive", frame().filmSays());
		frame().fullScreen().filming().start("a");
		assertEquals(0, Engine.from, 0);
		var to = new Bundle();
		to.putFloat(AccessibilityNodeInfoCompat
				.ACTION_ARGUMENT_PROGRESS_VALUE, 111);
		assertTrue(view(R.id.control_song_slider)
				.getAccessibilityNodeProvider().performAction(0,
						android.R.id.accessibilityActionSetProgress, to));
		assertEquals(111e6, Engine.from, 1);
		assertEquals("from 1:51, with Night drive", frame().filmSays());
		Engine.from = -1;
		frame().fullScreen().filming().start("a");
		assertEquals(111e6, Engine.from, 1);
		// The microphone could be heard: the film says itself that it is
		// silent.
		Engine.song = new SongPlace(Engine.song.file(), 222e6, 0, false);
		assertNull(frame().filmSays());
	}

	// Its length is one that a float of seconds rounds down.
	@Test
	public void theEndOfASongIsItsBeginningForAFilm() throws IOException {
		openSong();
		double micros = 222000007;
		Engine.song = new SongPlace(Engine.song.file(), micros, 72e6, true);
		sounds(true);
		view(R.id.control_sound).performClick();
		settle();
		var slider = (Slider) view(R.id.control_song_slider);
		assertTrue(slider.getValueTo() * 1e6 < micros);
		var to = new Bundle();
		to.putFloat(AccessibilityNodeInfoCompat
				.ACTION_ARGUMENT_PROGRESS_VALUE, slider.getValueTo());
		assertTrue(slider.getAccessibilityNodeProvider().performAction(0,
				android.R.id.accessibilityActionSetProgress, to));
		assertEquals(micros, Engine.from, 0);
		assertEquals("from 0:00, with Night drive", frame().filmSays());
		frame().fullScreen().filming().start("a");
		assertEquals(0, Engine.from, 0);
	}

	@Test
	public void aSongIsRemovedByItsMenuAndUndoBringsItsLineBack()
			throws IOException {
		openSong();
		removeSong("Song").performClick();
		settle();
		assertEquals(SONG, code());
		assertTrue(new File(folder("Song"), "Night drive.mp3").isFile());
	}

	// Returns Undo.
	private View removeSong(String shader) {
		view(R.id.control_song).performClick();
		var menu = ShadowPopupMenu.getLatestPopupMenu().getMenu();
		assertEquals(text(R.string.song_another),
				menu.getItem(0).getTitle().toString());
		assertEquals("Remove from " + shader, menu.getItem(1).getTitle()
				.toString());
		ReflectionHelpers.callInstanceMethod(menu.getItem(1), "invoke");
		settle();
		assertEquals("void main() {}\n", code());
		assertEquals("Night drive.mp3 removed", words(message()));
		return message().getView().findViewById(
				com.google.android.material.R.id.snackbar_action);
	}

	private String code() {
		return ReflectionHelpers.<EditorFragment>getField(
				ReflectionHelpers.getField(screen.get(), "screen"),
				"editorFragment").getText();
	}

	@Test
	public void undoOfARemovedSongGoesBackToItsShaderFromAnotherFile()
			throws IOException {
		openSong();
		View undo = removeSong("Song");
		open("other.frag");
		undo.performClick();
		awaitOpen("Song/main.frag");
		assertEquals(SONG, code());
	}

	@Test
	public void undoOfARemovedSongGoesBackToItsShaderFromAnotherFolder()
			throws Exception {
		add("Song/main.frag", SONG);
		add("Song/Night drive.mp3", "\0\1");
		add("Two/main.frag", "// two\n");
		String song = opened("Song");
		String two = opened("Two");
		files().open(song, ProjectPath.of("main.frag"), false);
		awaitOpen("main.frag");
		Engine.song = new SongPlace(ProjectPath.of("Night drive.mp3"),
				222e6, 72e6, true);
		sounds(true);
		view(R.id.bar_adjust).performClick();
		settle();
		View undo = removeSong("main");
		files().open(two, ProjectPath.of("main.frag"), false);
		Screens.until("the other folder", () -> two.equals(files().key()));
		awaitOpen("main.frag");
		undo.performClick();
		Screens.until("the song's folder", () -> song.equals(files().key()));
		awaitOpen("main.frag");
		assertEquals(SONG, code());
		files().open(two, ProjectPath.of("main.frag"), false);
		Screens.until("the other folder", () -> two.equals(files().key()));
		awaitOpen("main.frag");
		assertEquals("// two\n", code());
	}

	// The key of a folder of the library opened on its own.
	private static String opened(String name) throws Exception {
		Object at = ReflectionHelpers.callStaticMethod(Projects.class,
				"directory", ReflectionHelpers.ClassParameter.from(
						File.class, folder(name)));
		return ReflectionHelpers.callInstanceMethod(
				ReflectionHelpers.getField(new Projects(
						RuntimeEnvironment.getApplication()), "sessions"),
				"open", ReflectionHelpers.ClassParameter.from(Class.forName(
						Projects.class.getPackageName() +
								".ProjectSessions$Locator"), at));
	}

	@Test
	public void anotherSongChosenSinceStaysWhereTheOldOneIsUndone()
			throws IOException {
		openSong();
		View undo = removeSong("Song");
		ReflectionHelpers.<EditorFragment>getField(
				ReflectionHelpers.getField(screen.get(), "screen"),
				"editorFragment").edit(NewSound.name(code(),
				ProjectPath.of("Song/main.frag"), "b.mp3"));
		String with = code();
		undo.performClick();
		settle();
		assertEquals(with, code());
	}

	@Test
	public void aKeyMovesThePlaceASecondAndAScreenReaderATwentieth()
			throws IOException {
		openSong();
		var slider = (Slider) view(R.id.control_song_slider);
		assertTrue(slider.getAccessibilityNodeProvider().performAction(0,
				AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null));
		assertEquals(72e6 + 222e6 / 20, Engine.from, 1e6);
		slider.setValue(72);
		slider.requestFocus();
		for (int key : new int[]{KeyEvent.KEYCODE_DPAD_CENTER,
				KeyEvent.KEYCODE_DPAD_RIGHT}) {
			slider.onKeyDown(key, new KeyEvent(KeyEvent.ACTION_DOWN, key));
		}
		assertEquals(73e6, Engine.from, 1);
	}

	@Test
	public void aShorterSongInItsPlaceIsShownToItsEnd() throws IOException {
		openSong();
		Engine.song = new SongPlace(ProjectPath.of("Song/b.mp3"), 60e6,
				30e6, true);
		sounds(true);
		var slider = (Slider) view(R.id.control_song_slider);
		assertEquals(60, slider.getValueTo(), 0);
		assertEquals(30, slider.getValue(), 0);
	}

	@Test
	public void thePanelOfASongIsOpenAgainAfterATurn() throws IOException {
		openSong();
		screen.recreate();
		Screens.awaitFirstFile(screen);
		awaitOpen("Song/main.frag");
		sounds(true);
		assertTrue(shows(R.id.control_panel));
		assertEquals("Night drive", chip(R.id.control_song));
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

	// The bar goes for the panel: its first row is the same switch.
	@Test
	public void theBarHasTheSwitchBesideAdjustAndThePanelTheSameFirst() {
		open("Knob/main.frag");
		sounds(true);
		Screens.until("Adjust", () -> shows(R.id.bar_adjust));
		assertTrue(shows(R.id.bar_sound));
		assertEquals(text(R.string.sound_off), chip(R.id.bar_sound));
		view(R.id.bar_adjust).performClick();
		settle();
		CompoundButton sound = screen.get().findViewById(R.id.control_sound);
		assertTrue(sound.isShown());
		assertFalse(sound.isChecked());
		assertEquals(text(R.string.sound_off), chip(R.id.control_sound));
		ViewGroup list = screen.get().findViewById(R.id.control_list);
		assertEquals(view(R.id.control_sound_row), list.getChildAt(0));
		assertEquals(View.GONE, view(R.id.control_song_row).getVisibility());
		assertEquals(View.GONE, view(R.id.control_song).getVisibility());
		assertEquals(View.GONE, view(R.id.control_weather).getVisibility());
		// Those of the sound, the weather and one control.
		assertEquals(4, list.getChildCount());
		sound.performClick();
		settle();
		assertTrue(audible());
		assertEquals(text(R.string.sound_on), chip(R.id.control_sound));
		// Reset all is for the controls.
		view(R.id.control_reset).performClick();
		settle();
		assertTrue(audible());
		assertTrue(sound.isChecked());
		view(R.id.control_done).performClick();
		settle();
		assertEquals(text(R.string.sound_on), chip(R.id.bar_sound));
		tap();
		assertFalse(audible());
		tap();
		// What takes the sound shows in the panel, too.
		view(R.id.bar_adjust).performClick();
		listener().onSilenced(Loss.APP);
		settle();
		assertFalse(sound.isChecked());
		assertEquals(text(R.string.sound_off_app), words(message()));
	}

	@Test
	public void theButtonStandsUntilSomebodyDecided() {
		for (String name : new String[]{"Harp/main.frag", "Knob/main.frag"}) {
			open("other.frag");
			assertFalse(offered());
			open(name);
			assertFalse(offered());
			sounds(true);
			assertTrue(offered());
			assertFalse(audible());
		}
		strip(R.id.sound_offer_on).performClick();
		settle();
		assertHeard();
		assertFalse(offered());
		// The switch beside it says it already.
		assertNull(message());
		tap();
		assertFalse(offered());
		open("Harp/main.frag");
		sounds(true);
		assertFalse(offered());
	}

	@Test
	public void theSwitchTakesTheButtonAwayForGoodAsWell() {
		sounds(true);
		assertTrue(offered());
		tap();
		tap();
		assertSilent();
		assertFalse(offered());
		open("Knob/main.frag");
		sounds(true);
		assertFalse(offered());
	}

	@Test
	public void itsCrossHidesItAndNoMore() {
		sounds(true);
		View hide = strip(R.id.sound_offer_hide);
		assertEquals(text(R.string.sound_offer_hide),
				hide.getContentDescription().toString());
		hide.performClick();
		settle();
		assertFalse(offered());
		assertSilent();
		assertNull(message());
		open("Knob/main.frag");
		sounds(true);
		assertFalse(offered());
	}

	@Test
	public void theButtonGivesWayToWhatIsWrongAPauseAndTheControls() {
		open("Knob/main.frag");
		sounds(true);
		Screens.until("Adjust", () -> shows(R.id.bar_adjust));
		assertTrue(offered());
		fails(true);
		assertFalse(offered());
		fails(false);
		assertTrue(offered());
		frame().setPicture(false, 1, true);
		assertFalse(offered());
		frame().setPicture(false, 1, false);
		assertTrue(offered());
		view(R.id.bar_adjust).performClick();
		settle();
		assertFalse(offered());
		view(R.id.control_done).performClick();
		settle();
		assertTrue(offered());
		type();
		assertFalse(offered());
	}

	@Test
	public void theButtonHidesNeitherTheCodeNorItsFilesNorAMessage() {
		open("Knob/main.frag");
		sounds(true);
		View strip = view(R.id.sound_strip);
		assertEquals(screen.get().findViewById(R.id.content_frame)
				.getBottom(), strip.getTop());
		assertTrue(view(R.id.file_row).isShown());
		assertEquals(strip.getBottom(), view(R.id.file_row).getTop());
		Snackbar bar = Message.make(screen.get(), "Told", 1000);
		assertEquals(strip, bar.getAnchorView());
	}

	@Test
	public void aMessageHidesNoneOfTheFiles() {
		open("Knob/main.frag");
		View files = view(R.id.file_row);
		assertTrue(files.isShown());
		Snackbar bar = Message.make(screen.get(), "Told",
				Snackbar.LENGTH_INDEFINITE);
		bar.show();
		settle();
		assertEquals(files, bar.getAnchorView());
		assertTrue(bottomOf(bar.getView()) <= topOf(files));
	}

	// The row of the keys takes the place of the files, and the message
	// moves there with it.
	@Test
	public void aMessageMovesToTheKeysWhenTheyTakeThePlaceOfTheFiles() {
		open("Knob/main.frag");
		Snackbar bar = Message.make(screen.get(), "Told",
				Snackbar.LENGTH_INDEFINITE);
		bar.show();
		settle();
		type();
		assertFalse(view(R.id.file_row).isShown());
		assertEquals(view(R.id.extra_keys), bar.getAnchorView());
		assertTrue(bottomOf(bar.getView()) <= topOf(view(R.id.extra_keys)));
	}

	@Test
	public void theMessageOfAnErrorHidesNoneOfTheFiles() {
		open("Knob/main.frag");
		Snackbar bar = Snackbar.make(view(R.id.main_coordinator), "Wrong",
				Snackbar.LENGTH_INDEFINITE);
		assertTrue(((Frame) frame()).place(bar));
		bar.show();
		settle();
		assertEquals(view(R.id.file_row), bar.getAnchorView());
		type();
		assertEquals(view(R.id.extra_keys), bar.getAnchorView());
	}

	private static int topOf(View view) {
		int[] at = new int[2];
		view.getLocationInWindow(at);
		return at[1];
	}

	private static int bottomOf(View view) {
		return topOf(view) + view.getHeight();
	}

	@Test
	public void aTurnAndOutOfSightLeaveTheButton() {
		sounds(true);
		screen.recreate();
		awaitOpen("Harp/main.frag");
		sounds(true);
		assertTrue(offered());
		screen.pause().stop();
		screen.start().resume();
		settle();
		sounds(true);
		assertTrue(offered());
	}

	@Test
	public void inFullScreenWithoutTheBarTheTapIsSaidWithTheWayBack() {
		sounds(true);
		frame().fullScreen().start();
		foot().show(false, false);
		settle();
		over().performClick();
		settle();
		assertTrue(audible());
		assertFalse(over().isShown());
		assertEquals(text(R.string.sound_on), words(message()));
		message().getView().findViewById(com.google.android.material.R.id
				.snackbar_action).performClick();
		settle();
		assertSilent();
		assertNull(message());
	}

	@Test
	public void inFullScreenTheBarsSwitchTurnsItBothWays() {
		sounds(true);
		frame().fullScreen().start();
		foot().show(true, false);
		settle();
		int[] bar = new int[2];
		view(R.id.shader_bar).getLocationInWindow(bar);
		int[] button = new int[2];
		over().getLocationInWindow(button);
		assertTrue(button[1] + over().getHeight() <= bar[1]);
		over().performClick();
		settle();
		assertHeard();
		assertNull(message());
		assertTrue(shows(R.id.bar_sound));
		tap();
		assertSilent();
		assertFalse(over().isShown());
	}

	// It takes 48 dp each way, and nothing of what stands beside it.
	@Test
	@Config(qualifiers = "ru-w320dp-h640dp-port-xhdpi", fontScale = 2f)
	public void itsTouchIsItsOwnInTheNarrowestBar() {
		open("Knob/main.frag");
		sounds(true);
		Screens.until("Adjust", () -> shows(R.id.bar_adjust));
		settle();
		View chip = view(R.id.bar_sound);
		float dp = chip.getResources().getDisplayMetrics().density;
		assertTrue(chip.isShown());
		assertTrue(chip.getHeight() >= 48 * dp);
		assertTrue(chip.getWidth() >= 48 * dp);
		assertTrue(view(R.id.bar_names).getWidth() >= 72 * dp);
		assertTrue(view(R.id.bar_names).getRight() <= chip.getLeft());
		assertTrue(chip.getRight() <= view(R.id.bar_adjust).getLeft());
		// Before the name does, it gives way to what the shader needs.
		fails(true);
		assertTrue(view(R.id.bar_state).isShown());
		assertFalse(chip.isShown());
		fails(false);
		assertTrue(chip.isShown());
	}

	// The way to a note's page gives way before its name is cut. Text
	// widths are real from Android 8 on only.
	@Test
	@Config(sdk = 35, qualifiers = "de-w360dp-h780dp-port-xhdpi")
	public void theButtonOfANoteGivesWayBeforeItsName() {
		open("notes.md");
		settle();
		var name = (TextView) view(R.id.bar_name);
		var button = (TextView) view(R.id.bar_state);
		assertTrue(button.isShown());
		assertEquals("notes.md", name.getText().toString());
		assertEquals("", button.getText().toString());
		assertFalse(button.getContentDescription().toString().isEmpty());
	}

	// Play must not keep its word for the room of a switch that goes.
	@Test
	@Config(qualifiers = "de-w360dp-h780dp-port-xhdpi", fontScale = 2f)
	public void pausedTheNameKeepsItsRoom() {
		open("Knob/main.frag");
		sounds(true);
		Screens.until("Adjust", () -> shows(R.id.bar_adjust));
		frame().setPicture(false, 1, true);
		settle();
		assertTrue(view(R.id.bar_state).isShown());
		assertTrue(view(R.id.bar_adjust).isShown());
		assertTrue(view(R.id.bar_names).getWidth() >= 72 *
				view(R.id.bar_names).getResources().getDisplayMetrics()
						.density);
	}

	// The words of the switch go before a short name is cut. Text widths
	// are real from Android 8 on only.
	@Test
	@Config(sdk = 35, qualifiers = "de-w400dp-h731dp-port-xhdpi",
			fontScale = 2f)
	public void aShortNameStaysWholeBesideTheSwitch() throws IOException {
		assertShortNameWhole();
	}

	@Test
	@Config(sdk = 35, qualifiers = "de-w360dp-h780dp-port-xhdpi",
			fontScale = 2f)
	public void aShortNameStaysWholeInANarrowBar() throws IOException {
		assertShortNameWhole();
	}

	private void assertShortNameWhole() throws IOException {
		write(new File(folder("Harp"), "strings.frag"), """
				#pragma se control min=0 max=1
				const float SIZE = 0.5;
				void main() {
					gl_FragColor = vec4(SIZE);
				}
				""");
		open("other.frag");
		open("Harp/main.frag");
		sounds(true);
		Screens.until("Adjust", () -> shows(R.id.bar_adjust));
		settle();
		assertEquals("Harp", ((TextView) view(R.id.bar_name)).getText()
				.toString());
		assertTrue(view(R.id.bar_sound).isShown());
	}

	@Test
	public void aTapOnTheNameOpensTheSheetAndTurnsNothing() {
		sounds(true);
		view(R.id.bar_names).performClick();
		settle();
		assertTrue(frame().isSheetOpen());
		assertFalse(audible());
	}

	private View over() {
		return view(R.id.sound_over).findViewById(R.id.sound_offer_on);
	}

	private BarFoot foot() {
		return ReflectionHelpers.getField(frame(), "foot");
	}

	private String chip(int id) {
		return ((TextView) view(id)).getText().toString();
	}

	@Test
	public void theButtonStaysInFullScreenWhenTheBarGoes() {
		sounds(true);
		frame().fullScreen().start();
		foot().show(false, false);
		settle();
		assertTrue(view(R.id.sound_over).findViewById(R.id.sound_offer)
				.isShown());
	}

	@Test
	public void theSheetHasItsSwitch() {
		CompoundButton row = inSheet();
		assertEquals(View.GONE, row.getVisibility());
		open("Knob/main.frag");
		sounds(true);
		assertEquals(View.VISIBLE, row.getVisibility());
		assertFalse(row.isChecked());
		row.performClick();
		settle();
		assertTrue(audible());
		assertTrue(row.isChecked());
		row.performClick();
		settle();
		assertFalse(audible());
	}

	// No false yes: neither a sign, a word nor a button.

	@Test
	public void aShaderWithoutASoundShowsNothingOfOneBesideAdjust()
			throws IOException {
		add("Turned/main.frag", """
				#pragma se control min=0 max=1
				const float SIZE = 0.5;
				void main() {
					gl_FragColor = vec4(SIZE);
				}
				""");
		open("Turned/main.frag");
		Screens.until("Adjust", () -> shows(R.id.bar_adjust));
		sounds(false);
		assertNoSound();
		view(R.id.bar_adjust).performClick();
		settle();
		assertNoSound();
	}

	@Test
	public void aShaderThatOnlyListensShowsNothingOfASound()
			throws IOException {
		add("Listens/main.frag", """
				#pragma se input microphoneSamples
				uniform sampler2D mic;
				uniform float micAmplitude;
				void main() {
					gl_FragColor = texture2D(mic, vec2(micAmplitude));
				}
				""");
		add("Plays/main.frag", """
				#pragma se input playbackSamples
				uniform sampler2D played;
				void main() {
					gl_FragColor = texture2D(played, vec2(0.0));
				}
				""");
		for (String name : new String[]{"Listens", "Plays"}) {
			open(name + "/main.frag");
			sounds(false);
			assertNoSound();
		}
	}

	@Test
	public void aSoundTakenOutOrThatDoesNotBuildLeavesNothing() {
		sounds(true);
		tap();
		sounds(false);
		assertNoSound();
		assertFalse(audible());
	}

	@Test
	public void aFileOfAnotherShaderShowsNothingOfTheOneBefore() {
		sounds(true);
		tap();
		open("other.frag");
		assertNoSound();
		open("notes.md");
		assertNoSound();
	}

	@Test
	public void theListAndItsTilesShowNothingOfASound() {
		sounds(true);
		frame().openShaders();
		settle();
		assertNoSound();
	}

	@Test
	public void thePreviewOnItsOwnShowsNothingOfASound() {
		var preview = screens.build(PreviewActivity.class).setup().get();
		for (int id : new int[]{R.id.bar_sound, R.id.sound_strip,
				R.id.sound_over, R.id.sheet_sound}) {
			assertNull(preview.findViewById(id));
		}
	}

	private void assertNoSound() {
		frame().setFrameRate("60 fps");
		settle();
		assertFalse(offered());
		for (int id : new int[]{R.id.bar_sound, R.id.tool_sound,
				R.id.control_sound_row}) {
			assertFalse(shows(id));
		}
		assertEquals(View.GONE, inSheet().getVisibility());
		assertNull(message());
	}

	private static void add(String name, String text) throws IOException {
		File file = new File((File) ReflectionHelpers.callInstanceMethod(
				new Projects(RuntimeEnvironment.getApplication()).library(),
				"folder"), name);
		file.getParentFile().mkdirs();
		write(file, text);
	}

	private boolean offered() {
		return view(R.id.sound_strip).isShown();
	}

	private View strip(int id) {
		return view(R.id.sound_strip).findViewById(id);
	}

	private CompoundButton inSheet() {
		return ReflectionHelpers.getField(sound(), "inSheet");
	}

	private BarFrame frame() {
		return ReflectionHelpers.getField(screen.get(), "frame");
	}

	private void fails(boolean fails) {
		listener().onDiagnostics(fails ? List.of(new ProjectDiagnostic(
				ProjectDiagnostic.Severity.ERROR, "Wrong", null, 2))
				: List.of());
		settle();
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
		assertEquals(view(R.id.file_row), message().getAnchorView());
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
			assertSame(before, engine());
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
		// Nothing says that one hears it.
		assertTrue(audible());
		assertFalse(isChecked());
		assertFalse(inSheet().isChecked());
		assertEquals(text(R.string.sound_no_volume), chip(R.id.bar_sound));
		assertEquals(List.of(SLIDER), Volume.asked);
		assertEquals(text(R.string.sound_volume_zero), words(message()));
		// The keys raise it: nothing else to do.
		volume(3);
		volumeTold();
		assertHeard();
		assertTrue(inSheet().isChecked());
		volume(0);
		volumeTold();
		assertFalse(isChecked());
		volume(3);
		volumeTold();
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

	// As Android's settings keep it.
	private void volumeTold() {
		screen.get().getContentResolver().notifyChange(
				Settings.System.CONTENT_URI, null);
		settle();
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
		// The row of its files is read late.
		Screens.settle(screen.get());
		settle();
		if (name.endsWith(".frag")) {
			// Its shader, by name: until that is built, the switch and the
			// files both still hold the one before, or none, and its late
			// plan would silence what the test has turned on since.
			ProjectPath shader = name.startsWith("Harp/")
					? ProjectPath.of("Harp/main.frag") : path;
			// And this screen was told of it: the switch keeps the picture
			// over a turn, so after one it holds it before the new screen.
			Screens.until(name + " runs", () -> {
				Object picture = files().picture();
				return picture != null && (boolean) ReflectionHelpers
						.getField(sound(), "ran") && shader.equals(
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
