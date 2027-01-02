package de.markusfisch.android.shadereditor.film;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.os.Handler;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowMediaCodec;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.stream.Collectors;

import de.markusfisch.android.shadereditor.Screens;

// How a film ends that has no luck. The encoders are Robolectric's.
@RunWith(RobolectricTestRunner.class)
public class FilmEndsTest {
	private static final long FRAME = 16_666_667;

	private int ends;
	private File made;
	private Film.Problem problem;
	private Film film;
	private volatile long space = Long.MAX_VALUE;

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
		open(rate, 0);
	}

	private void open(int rate, long whole) throws InterruptedException {
		open(rate, whole, null);
	}

	private void open(int rate, long whole, File soundOf)
			throws InterruptedException {
		film = new Film(new FilmSize(160, 160, 0, 0, 160, 160), "fake", rate,
				60, whole, RuntimeEnvironment.getApplication(), "film", () -> {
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
		}) {
			@Override
			long space() {
				return space;
			}
		};
		film.recorded = soundOf;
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

	// It takes nothing and reports nothing. The thread that draws must come
	// free, as the main thread waits for it when the app is left.
	private CountDownLatch holdFrames() {
		FilmSurface surface = ReflectionHelpers.getField(film, "surface");
		surface.patienceMillis = 1;
		Handler frames = ReflectionHelpers.getField(surface, "handler");
		var encoder = new CountDownLatch(1);
		frames.post(() -> {
			try {
				encoder.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		return encoder;
	}

	@Test(timeout = 60000)
	public void anEncoderThatSaysNothingIsGivenUpOnce() throws Exception {
		open(0);
		assertTrue(film.begin());
		var encoder = holdFrames();
		for (int i = 0; i < 20; ++i) {
			film.frame(i * FRAME, 0);
			assertEquals("" + i, i >= 3, ReflectionHelpers.getField(film,
					"ending"));
		}
		film.end(20 * FRAME);
		assertEnds(Film.Problem.FAILED);
		encoder.countDown();
	}

	// The last picture is given to it twice.
	@Test(timeout = 60000)
	public void norDoesItHoldTheEnd() throws Exception {
		open(0);
		assertTrue(film.begin());
		var encoder = holdFrames();
		film.frame(0, 0);
		film.frame(FRAME, 0);
		film.end(3000000000L);
		assertEnds(Film.Problem.FAILED);
		encoder.countDown();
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

	// Drawn to be whole: what there is when the storage is full is none.
	@Test
	public void aWholeOneIsNotKeptInPartWhereTheStorageIsFull()
			throws Exception {
		open(0, 5000000000L);
		assertTrue(film.begin());
		Handler handler = ReflectionHelpers.getField(film, "handler");
		handler.post(() -> {
			Object video = ReflectionHelpers.getField(film, "video");
			MediaCodec codec = ReflectionHelpers.getField(video, "codec");
			MediaCodec.Callback encoder = (MediaCodec.Callback)
					ReflectionHelpers.callConstructor(
							ReflectionHelpers.loadClass(
									getClass().getClassLoader(),
									Film.class.getName() + "$Callback"),
							ClassParameter.from(Film.class, film),
							ClassParameter.from(video.getClass(), video));
			encoder.onOutputFormatChanged(codec, MediaFormat
					.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, 160,
							160));
			for (int i = 0; i < 120; ++i) {
				space = i < 100 ? Long.MAX_VALUE : 0;
				var info = new MediaCodec.BufferInfo();
				info.set(0, 4, i * FRAME / 1000, 0);
				ReflectionHelpers.callInstanceMethod(film, "write",
						ClassParameter.from(video.getClass(), video),
						ClassParameter.from(ByteBuffer.class,
								ByteBuffer.allocateDirect(4)),
						ClassParameter.from(MediaCodec.BufferInfo.class,
								info));
				if (i == 100) {
					break;
				}
			}
		});
		assertEnds(Film.Problem.SPACE);
		assertNothingIsLeft();
	}

	// As Android's for a file that is none; Robolectric's has no tracks then.
	@Implements(MediaExtractor.class)
	public static class NoFile {
		@Implementation
		protected void setDataSource(String path) throws IOException {
			throw new IOException(path);
		}
	}

	// The one it was to have its sound of cannot be read.
	@Test
	@Config(shadows = NoFile.class)
	public void withoutTheSoundItWasToHaveItIsNone() throws Exception {
		open(0, 5000000000L, new File("none.mp4"));
		assertTrue(film.begin());
		Handler handler = ReflectionHelpers.getField(film, "handler");
		handler.post(() -> {
			Object video = ReflectionHelpers.getField(film, "video");
			((MediaCodec.Callback) ReflectionHelpers.callConstructor(
					ReflectionHelpers.loadClass(getClass().getClassLoader(),
							Film.class.getName() + "$Callback"),
					ClassParameter.from(Film.class, film),
					ClassParameter.from(video.getClass(), video)))
					.onOutputFormatChanged(ReflectionHelpers.getField(video,
							"codec"), MediaFormat.createVideoFormat(
							MediaFormat.MIMETYPE_VIDEO_AVC, 160, 160));
		});
		assertEnds(Film.Problem.FAILED);
		assertNothingIsLeft();
	}

	@Test
	public void whyAWholeOneIsGivenUpIsSaid() throws Exception {
		for (var why : new Film.Problem[]{null, Film.Problem.CONTEXT}) {
			ends = 0;
			open(0, 5000000000L);
			assertTrue(film.begin());
			film.close(false, why);
			assertEnds(why);
			assertNothingIsLeft();
		}
	}

	private static void assertNothingIsLeft() throws IOException {
		try (var all = Files.walk(FilmFolder.films(RuntimeEnvironment
				.getApplication().getFilesDir()).toPath())) {
			assertEquals(List.of(), all.filter(Files::isRegularFile)
					.collect(Collectors.toList()));
		}
	}
}
