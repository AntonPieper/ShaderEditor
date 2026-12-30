package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.File;
import java.io.IOException;

import de.markusfisch.android.shadereditor.film.FilmFolder;

// A film lies where what is shared is swept.
@RunWith(RobolectricTestRunner.class)
public class FilmLeftoversTest {
	@Rule
	public final TemporaryFolder cache = new TemporaryFolder();

	private FilmFolder film;

	private void sweep(File made) throws IOException {
		assertTrue(made.getParentFile().mkdirs() && made.createNewFile());
		Sharing.sweep(new File(cache.getRoot(), "share"),
				System.currentTimeMillis());
	}

	private void begin() {
		film = FilmFolder.in(cache.getRoot(), "Waves", 1);
	}

	@Test
	public void oneThatIsBeingMadeStays() throws IOException {
		begin();
		sweep(film.making());
		assertTrue(film.making().exists());
	}

	@Test
	public void oneThatIsWholeStays() throws IOException {
		begin();
		sweep(film.film());
		assertTrue(film.film().exists());
	}

	@Test
	public void halfAFilmOfAProcessThatEndedGoes() throws IOException {
		begin();
		var half = new File(film.making().getParentFile(), "1.part");
		sweep(half);
		assertFalse(half.getParentFile().exists());
	}
}
