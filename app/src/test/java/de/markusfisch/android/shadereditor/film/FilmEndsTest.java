package de.markusfisch.android.shadereditor.film;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.media.MediaFormat;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.ShadowMediaCodec;

import java.io.File;
import java.util.concurrent.CountDownLatch;

import de.markusfisch.android.shadereditor.Screens;

// How a film ends that has no luck. The encoders are Robolectric's.
@RunWith(RobolectricTestRunner.class)
public class FilmEndsTest {
	private static final long FRAME = 16_666_667;

	private int ends;
	private File made;
	private Film.Problem problem;
	private Film film;

	@Before
	public void anEncoderThatFails() {
		ShadowMediaCodec.addEncoder(MediaFormat.MIMETYPE_AUDIO_AAC,
				new ShadowMediaCodec.CodecConfig(4096, 4096, (in, out) -> {
					throw new IllegalStateException("failed");
				}));
	}

	@After
	public void forget() {
		ShadowMediaCodec.clearCodecs();
	}

	private void open(int rate) throws InterruptedException {
		film = new Film(new FilmSize(160, 160, 0, 0, 160, 160), "fake", rate,
				RuntimeEnvironment.getApplication(), "film", () -> {
		}, new Film.Listener() {
			@Override
			public void onBegun() {
			}

			@Override
			public void onEnded(File film, Film.Problem problem) {
				++ends;
				made = film;
				FilmEndsTest.this.problem = problem;
			}
		});
		var opened = new CountDownLatch(1);
		film.open(opened::countDown);
		Screens.until("the encoders are open", opened);
	}

	private void assertEnds(Film.Problem expected) {
		Screens.until("it ended", () -> ends > 0);
		assertEquals(1, ends);
		assertNull(made);
		assertEquals(expected, problem);
	}

	// Back while the encoders open.
	@Test
	public void oneThatEndedDoesNotBegin() throws Exception {
		open(0);
		film.end(0);
		assertFalse(film.begin());
		assertEnds(Film.Problem.SHORT);
	}

	// So that it comes again if it is to stand.
	@Test
	public void aPictureThatIsLeftOutIsSaid() throws Exception {
		open(0);
		assertTrue(film.begin());
		assertTrue(film.frame(0, 0));
		assertFalse(film.frame(FRAME / 2, 0));
		assertTrue(film.frame(FRAME, 0));
		film.end(FRAME);
		// Nobody waits for one any more.
		assertTrue(film.frame(FRAME * 3 / 2, 0));
		assertEnds(Film.Problem.SHORT);
	}

	// The context of the screen went.
	@Test
	public void oneThatIsLostEndsOnce() throws Exception {
		open(0);
		assertTrue(film.begin());
		film.frame(0, 0);
		film.lost();
		film.frame(FRAME, 0);
		film.end(FRAME);
		assertEnds(Film.Problem.SHORT);
	}

	// Else the exception ends the app.
	@Test
	public void anEncoderThatFailsIsAProblemThatIsSaid() throws Exception {
		open(48000);
		assertTrue(film.begin());
		for (int i = 0; i < 90 && ends == 0; ++i) {
			film.frame(i * FRAME, 0);
		}
		assertEnds(Film.Problem.FAILED);
	}
}
