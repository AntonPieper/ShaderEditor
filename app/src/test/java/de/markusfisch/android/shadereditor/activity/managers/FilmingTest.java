package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.View;

import androidx.annotation.NonNull;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.film.Film;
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

	@Before
	public void start() {
		controller = screens.build(MainActivity.class).setup();
		var screen = controller.get();
		dot = screen.findViewById(R.id.film_dot);
		frame = ReflectionHelpers.getField(screen, "frame");
		filming = frame.fullScreen().filming();
		ReflectionHelpers.setField(filming, "picture", new ShaderView(screen, 0) {
			@Override
			public boolean startFilm(@NonNull String name,
					@NonNull Film.Listener listener) {
				return can && films.add(listener);
			}

			@Override
			public void endFilm() {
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
		preview.film("a");
		assertEquals(1, films.size());
		assertTrue(frame.fullScreen().isActive());
		assertFalse(sheet.isOpen());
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
