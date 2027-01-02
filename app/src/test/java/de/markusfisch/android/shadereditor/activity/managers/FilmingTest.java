package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.os.SystemClock;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.util.Supplier;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.film.Film;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.widget.ShaderView;

// The dot is there as long as the film it is of.
@RunWith(RobolectricTestRunner.class)
public class FilmingTest {
	@Rule
	public final Screens screens = new Screens();

	// Of each film in turn.
	private final List<Film.Listener> films = new ArrayList<>();
	private final List<File> got = new ArrayList<>();
	private boolean can = true;
	private ActivityController<MainActivity> controller;
	private Frame frame;
	private Filming filming;
	private View dot;
	private TextView hint;
	private int withheld;
	private int heldAtStart;
	private Supplier<Long> length = () -> 0L;
	private boolean slow;

	@Before
	public void start() {
		controller = screens.build(MainActivity.class).setup();
		watch();
	}

	// Again for the screen after a turn.
	private void watch() {
		var screen = controller.get();
		hint = screen.findViewById(R.id.film_hint);
		dot = screen.findViewById(R.id.film_dot);
		frame = ReflectionHelpers.getField(screen, "frame");
		filming = frame.fullScreen().filming();
		ReflectionHelpers.setField(filming, "picture", new ShaderView(screen) {
			@Override
			public boolean startFilm(@NonNull String name,
					@NonNull Film.Listener listener) {
				heldAtStart = screen.getRequestedOrientation();
				return can && films.add(listener);
			}

			@Override
			public void endFilm() {
			}

			@Override
			public long filmMillis() {
				return length.get();
			}

			@Override
			public boolean isFilmSlow() {
				return slow;
			}

			@Override
			public int withheldSound() {
				return withheld;
			}
		});
		filming.setOnFilm(got::add);
	}

	private void assertSaid(int sentence) {
		var found = new ArrayList<View>();
		until("the sentence", () -> {
			dot.getRootView().findViewsWithText(found,
					dot.getContext().getString(sentence),
					View.FIND_VIEWS_WITH_TEXT);
			return !found.isEmpty();
		});
	}

	// Share stands in the sheet, which would stay over the picture.
	@Test
	public void shareFilmsThePictureAlone() {
		Screens.awaitFirstFile(controller);
		ShaderSheet sheet = ReflectionHelpers.getField(frame, "sheet");
		sheet.open();
		LibraryShare share = ReflectionHelpers.getField(
				ReflectionHelpers.getField(controller.get(), "screen"),
				"share");
		LibraryShare.Preview preview =
				ReflectionHelpers.getField(share, "preview");
		frame.fullScreen().onDrawn();
		preview.film("a");
		assertEquals(1, films.size());
		assertTrue(frame.fullScreen().isActive());
		assertFalse(sheet.isOpen());
	}

	private void turn(int orientation) {
		var turned = new Configuration(
				controller.get().getResources().getConfiguration());
		turned.orientation = orientation;
		controller.configurationChange(turned);
		watch();
	}

	// The turn that a shader asks for would end the film.
	@Test
	public void theTurnComesBeforeTheFilm() {
		Screens.awaitFirstFile(controller);
		var before = frame.fullScreen();
		before.setOrientation(HostDirective.Orientation.LANDSCAPE);
		before.onDrawn();
		before.film("a");
		assertTrue(before.isActive());
		assertEquals(ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE,
				controller.get().getRequestedOrientation());
		assertEquals(0, films.size());
		turn(Configuration.ORIENTATION_LANDSCAPE);
		assertNotSame(before, frame.fullScreen());
		assertTrue(frame.fullScreen().isActive());
		assertEquals("before its first picture", 0, films.size());
		frame.fullScreen().onDrawn();
		assertEquals(1, films.size());
		assertEquals(ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE,
				heldAtStart);
		// Once, and not by what the screen before still waits for.
		frame.fullScreen().onDrawn();
		ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);
		assertEquals(1, films.size());
	}

	// It takes a moment to close, and the turn comes meanwhile.
	@Test
	public void theSheetStaysClosedOverTheTurn() {
		Screens.awaitFirstFile(controller);
		ShaderSheet sheet = ReflectionHelpers.getField(frame, "sheet");
		sheet.open();
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
		frame.closeTop();
		assertTrue("still goes", sheet.isOpen());
		turn(Configuration.ORIENTATION_LANDSCAPE);
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
		sheet = ReflectionHelpers.getField(frame, "sheet");
		assertFalse(sheet.isOpen());
	}

	// The text has a mistake and the picture before it runs on, as the
	// engine tells it.
	private void lastPictureRunsOn() {
		ShaderViewManager.Listener listener = ReflectionHelpers.getField(
				ReflectionHelpers.getField(controller.get(),
						"shaderViewManager"), "listener");
		listener.onLastPicture(true);
		listener.onShaderSettled(false);
	}

	@Test
	public void theLastPictureBeforeAMistakeIsFilmedAfterATurn() {
		Screens.awaitFirstFile(controller);
		turn(Configuration.ORIENTATION_LANDSCAPE);
		lastPictureRunsOn();
		frame.fullScreen().film("a");
		assertEquals(1, films.size());
	}

	@Test
	public void theLastPictureBeforeAMistakeIsFilmedWhereItTurns() {
		Screens.awaitFirstFile(controller);
		frame.fullScreen().setOrientation(
				HostDirective.Orientation.LANDSCAPE);
		frame.fullScreen().onDrawn();
		frame.fullScreen().film("a");
		turn(Configuration.ORIENTATION_LANDSCAPE);
		assertEquals(0, films.size());
		lastPictureRunsOn();
		assertEquals(1, films.size());
	}

	private void leaveAndComeBack() {
		controller.pause().stop();
		ShadowLooper.idleMainLooper(10, TimeUnit.MINUTES);
		controller.restart().start().resume();
		ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);
	}

	@Test
	public void homeWhileTheFilmWaitsForItsTurnMakesNone() {
		Screens.awaitFirstFile(controller);
		frame.fullScreen().setOrientation(
				HostDirective.Orientation.LANDSCAPE);
		frame.fullScreen().onDrawn();
		frame.fullScreen().film("a");
		leaveAndComeBack();
		assertEquals(0, films.size());
		turn(Configuration.ORIENTATION_LANDSCAPE);
		frame.fullScreen().onDrawn();
		assertEquals(0, films.size());
	}

	@Test
	public void homeAfterTheTurnBeforeItsPictureMakesNone() {
		Screens.awaitFirstFile(controller);
		frame.fullScreen().setOrientation(
				HostDirective.Orientation.LANDSCAPE);
		frame.fullScreen().onDrawn();
		frame.fullScreen().film("a");
		turn(Configuration.ORIENTATION_LANDSCAPE);
		leaveAndComeBack();
		frame.fullScreen().onDrawn();
		assertEquals(0, films.size());
	}

	// The first turn of two may be another than it asks for.
	@Test
	public void theScreenMadeAnewWhileItWaitsStillFilmsOnce() {
		Screens.awaitFirstFile(controller);
		frame.fullScreen().setOrientation(
				HostDirective.Orientation.LANDSCAPE);
		frame.fullScreen().onDrawn();
		frame.fullScreen().film("a");
		turn(Configuration.ORIENTATION_PORTRAIT);
		frame.fullScreen().onDrawn();
		assertEquals(0, films.size());
		turn(Configuration.ORIENTATION_LANDSCAPE);
		frame.fullScreen().onDrawn();
		ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);
		assertEquals(1, films.size());
	}

	// As in split screen, where Android turns nothing.
	@Test
	public void whereNoTurnComesTheFilmBeginsAllTheSame() {
		Screens.awaitFirstFile(controller);
		frame.fullScreen().setOrientation(
				HostDirective.Orientation.LANDSCAPE);
		frame.fullScreen().onDrawn();
		frame.fullScreen().film("a");
		assertEquals(0, films.size());
		ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);
		assertEquals(1, films.size());
	}

	@Test
	public void leavingBeforeTheTurnMakesNoFilm() {
		Screens.awaitFirstFile(controller);
		frame.fullScreen().setOrientation(
				HostDirective.Orientation.LANDSCAPE);
		frame.fullScreen().onDrawn();
		frame.fullScreen().film("a");
		frame.fullScreen().end();
		ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);
		frame.fullScreen().onDrawn();
		assertEquals(0, films.size());
	}

	@Test
	public void aShaderThatFailsAfterTheTurnSaysSo() {
		Screens.awaitFirstFile(controller);
		ReflectionHelpers.setField(frame.fullScreen(), "drawn", false);
		frame.fullScreen().film("a");
		frame.fullScreen().onFailed();
		assertSaid(R.string.film_failed);
		frame.fullScreen().onDrawn();
		assertEquals(0, films.size());
	}

	private void assertHint(int... sentences) {
		var says = new ArrayList<String>();
		for (int sentence : sentences) {
			says.add(controller.get().getString(sentence));
		}
		assertEquals(says.isEmpty() ? View.GONE : View.VISIBLE,
				hint.getVisibility());
		if (!says.isEmpty()) {
			assertEquals(String.join("\n", says), hint.getText().toString());
		}
	}

	@Test
	public void theFirstFilmEverSaysHowItEnds() {
		filming.start("a");
		assertHint();
		films.get(0).onBegun();
		assertHint(R.string.film_hint);
		ShadowLooper.idleMainLooper(6, TimeUnit.SECONDS);
		assertHint();
		assertDot(true);
		filming.end();
		filming.start("b");
		films.get(1).onBegun();
		assertHint();
	}

	@Test
	public void aFilmThatMustBeSilentSaysWhy() {
		withheld = ShaderEngine.HEARS_MICROPHONE;
		filming.start("a");
		films.get(0).onBegun();
		assertHint(R.string.film_hint, R.string.film_silent);
		filming.end();
		assertHint();
		filming.start("b");
		films.get(1).onBegun();
		assertHint(R.string.film_silent);
		filming.end();
		withheld = ShaderEngine.HEARS_PLAYBACK;
		filming.start("c");
		films.get(2).onBegun();
		assertHint(R.string.film_silent_playback);
		filming.end();
		withheld |= ShaderEngine.HEARS_MICROPHONE;
		filming.start("d");
		films.get(3).onBegun();
		assertHint(R.string.film_silent_both);
	}

	@Test
	public void oneUnderASecondSaysSo() {
		filming.start("a");
		films.get(0).onEnded(null, Film.Problem.SHORT);
		assertSaid(R.string.film_too_short);
		assertEquals(List.of(), got);
	}

	@Test
	public void oneThatCannotBeginSaysSo() {
		can = false;
		assertFalse(filming.start("a"));
		assertSaid(R.string.film_failed);
	}

	private void assertSeconds(String seconds) {
		assertEquals(seconds, ((TextView) dot).getText().toString());
	}

	// Slower than the clock on the wall, by as much as the film is.
	@Test
	public void theDotCountsSecondsOfFilm() {
		filming.start("a");
		films.get(0).onBegun();
		assertSeconds("0");
		length = () -> 400L;
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
		assertSeconds("0");
		length = () -> 1000L;
		ShadowLooper.idleMainLooper(600, TimeUnit.MILLISECONDS);
		assertSeconds("1");
		// It ended by itself and is written: the number stands till then.
		length = () -> -1L;
		ShadowLooper.idleMainLooper(3, TimeUnit.SECONDS);
		assertSeconds("1");
		films.get(0).onEnded(new File("a"), null);
		filming.start("b");
		length = () -> 0L;
		films.get(1).onBegun();
		// Of a picture that rests no frame would say that it is over.
		length = () -> Film.LONGEST / 1000000;
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
		assertDot(false);
	}

	// At 5 pictures a second the film stands most of the time, and after 30
	// of them it is a millionth short of a second.
	@Test
	public void theDotIsWrittenAFewTimesASecondAtMost() {
		long begun = SystemClock.uptimeMillis();
		int[] asked = new int[1];
		length = () -> {
			++asked[0];
			long real = SystemClock.uptimeMillis() - begun;
			long step = 1000000000L / 30;
			return (real / 200 * step + Math.min(real % 200 * 1000000,
					step)) / 1000000;
		};
		filming.start("a");
		films.get(0).onBegun();
		for (int i = 0; i < 31; ++i) {
			asked[0] = 0;
			ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
			assertTrue(i + ": " + asked[0], asked[0] <= 10);
		}
		assertSeconds("5");
	}

	@Test
	public void theScreenStaysOnWithTheDot() {
		assertTrue(dot.getKeepScreenOn());
		assertDot(false);
	}

	@Test
	public void thatItIsSlowIsSaidOnceEver() {
		filming.start("a");
		films.get(0).onBegun();
		slow = true;
		ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);
		assertHint(R.string.film_hint);
		ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);
		assertHint(R.string.film_slow);
		ShadowLooper.idleMainLooper(7, TimeUnit.SECONDS);
		assertHint();
		filming.end();
		filming.start("b");
		films.get(1).onBegun();
		ShadowLooper.idleMainLooper(7, TimeUnit.SECONDS);
		assertHint();
	}

	private void assertDot(boolean shown) {
		assertEquals(shown ? View.VISIBLE : View.GONE, dot.getVisibility());
	}

	@Test
	public void theDotIsThereFromTheFirstFrameToTheEnd() {
		assertTrue(filming.start("a"));
		assertDot(false);
		films.get(0).onBegun();
		assertDot(true);
		filming.end();
		assertDot(false);
		films.get(0).onEnded(new File("a"), null);
		assertEquals(List.of(new File("a")), got);
	}

	@Test
	public void aFilmThatIsOverBeginsNoDot() {
		filming.start("a");
		films.get(0).onEnded(null, Film.Problem.FAILED);
		films.get(0).onBegun();
		assertDot(false);
		filming.start("b");
		filming.end();
		films.get(1).onBegun();
		assertDot(false);
	}

	@Test
	public void oneThatIsStillWrittenLeavesTheNextItsDot() {
		filming.start("a");
		films.get(0).onBegun();
		filming.end();
		filming.start("b");
		films.get(1).onBegun();
		can = false;
		assertFalse(filming.start("c"));
		films.get(0).onEnded(new File("a"), null);
		assertDot(true);
		films.get(1).onEnded(new File("b"), null);
		assertDot(false);
		assertEquals(2, got.size());
	}
}
