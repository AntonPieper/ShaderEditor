package de.markusfisch.android.shadereditor.film;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCrypto;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;
import android.view.Surface;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.MediaCodecInfoBuilder;
import org.robolectric.shadows.ShadowMediaCodec;
import org.robolectric.shadows.ShadowMediaCodecList;
import org.robolectric.shadows.ShadowMediaExtractor;

import java.io.File;
import java.io.FileDescriptor;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.hardware.Mp3FramesTest;
import de.markusfisch.android.shadereditor.hardware.SongDecoder;
import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.Sharing;

// The decoder gives what the file holds; the encoder gives back its input,
// two blocks late, as AAC does. So the file made is the samples, and what
// is said of their places is exact; how AAC sounds only a phone shows.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class,
		shadows = SmallerSongTest.Extractor.class)
public class SmallerSongTest {
	private static final int RATE = 48000;
	private static final long SECOND = 1000000;

	private static String type;
	private static int rate;
	private static int channels;
	private static int encoding;
	// What its header says, and how many frames there are.
	private static long said;
	private static long frames;
	private static long furthest;
	// Where the time of the first frame is.
	private static long shift;
	private static int kept;
	private static CancellationSignal cancels;

	// A tone of 100 Hz of any length, which takes no memory.
	@Implements(MediaExtractor.class)
	public static class Extractor extends ShadowMediaExtractor {
		private static final int COUNT = 1000;
		private long at;

		@Implementation
		@Override
		protected void setDataSource(FileDescriptor file, long offset,
				long length) {
			assertTrue(length > 0);
			if (cancels != null) {
				cancels.cancel();
			}
		}

		// What was made is looked at.
		@Implementation
		@Override
		protected void setDataSource(String path) {
		}

		@Implementation
		@Override
		protected int getTrackCount() {
			return kept;
		}

		@Implementation
		@Override
		protected MediaFormat getTrackFormat(int index) {
			var format = MediaFormat.createAudioFormat(type, rate, channels);
			format.setInteger("pcm-encoding", encoding);
			if (said > 0) {
				format.setLong(MediaFormat.KEY_DURATION, said);
			}
			return format;
		}

		@Implementation
		@Override
		protected void selectTrack(int index) {
		}

		@Implementation
		protected long getSampleTime() {
			return at < frames ? shift + at * SECOND / rate : -1;
		}

		@Implementation
		@Override
		protected boolean advance() {
			at += COUNT;
			furthest = Math.max(furthest, at);
			return at < frames;
		}

		@Implementation
		@Override
		protected int readSampleData(ByteBuffer to, int offset) {
			int count = (int) Math.min(COUNT, frames - at);
			if (count <= 0) {
				return -1;
			}
			var out = to.duplicate().order(ByteOrder.nativeOrder());
			out.position(offset);
			for (long i = at; i < at + count; ++i) {
				double value = tone(i / (double) rate);
				for (int channel = 0; channel < channels; ++channel) {
					// Those behind the front are not heard.
					double here = channel < 2 ? value : 1;
					switch (encoding) {
						case AudioFormat.ENCODING_PCM_FLOAT ->
								out.putFloat((float) here);
						case 21 -> {
							int whole = (int) Math.round(here * 8388607);
							out.put((byte) whole).put((byte) (whole >> 8))
									.put((byte) (whole >> 16));
						}
						default -> out.putShort((short) Math.round(
								here * 32767));
					}
				}
			}
			return out.position() - offset;
		}
	}

	private static double tone(double seconds) {
		return .5 * Math.cos(2 * Math.PI * 100 * seconds);
	}

	private final Context app = RuntimeEnvironment.getApplication();
	private final CancellationSignal signal = new CancellationSignal();
	private final List<Integer> told = new ArrayList<>();
	private Uri uri;

	@Before
	public void aFile() throws Exception {
		var file = new File(app.getCacheDir(), "Night drive.wav");
		Files.write(file.toPath(), new byte[9]);
		uri = Uri.fromFile(file);
		furthest = 0;
		shift = 0;
		kept = 1;
		cancels = null;
		song(44100, 2, AudioFormat.ENCODING_PCM_16BIT, 44100);
		for (var decoded : new String[]{"audio/raw", "audio/mpeg"}) {
			ShadowMediaCodec.addDecoder(decoded,
					new ShadowMediaCodec.CodecConfig(16384, 16384,
							(in, out) -> out.put(in)));
		}
		encoder(false);
	}

	@After
	public void forget() {
		ShadowMediaCodec.clearCodecs();
		ShadowMediaCodecList.reset();
		ShadowMediaExtractor.reset();
	}

	// For the dialogs' tests: a phone with codecs, and a song so long.
	public static void phone(long seconds) {
		cancels = null;
		shift = 0;
		kept = 1;
		song(8000, 1, AudioFormat.ENCODING_PCM_16BIT, seconds * 8000);
		for (var decoded : new String[]{"audio/raw", "audio/mpeg"}) {
			ShadowMediaCodec.addDecoder(decoded,
					new ShadowMediaCodec.CodecConfig(16384, 16384,
							(in, out) -> out.put(in)));
		}
		encoder(false);
	}

	private static void song(int rate, int channels, int encoding,
			long frames) {
		type = "audio/raw";
		SmallerSongTest.rate = rate;
		SmallerSongTest.channels = channels;
		SmallerSongTest.encoding = encoding;
		SmallerSongTest.frames = frames;
		said = frames * SECOND / rate;
	}

	// small: frames as large as AAC's.
	private static void encoder(boolean small) {
		var late = new ArrayDeque<byte[]>(List.of(new byte[4096],
				new byte[4096]));
		ShadowMediaCodec.addEncoder("audio/mp4a-latm",
				new ShadowMediaCodec.CodecConfig(4096, 4096, (in, out) -> {
					if (!in.hasRemaining()) {
						return;
					}
					var bytes = new byte[in.remaining()];
					in.get(bytes);
					late.add(bytes);
					out.put(late.remove(), 0, small ? 342 : 4096);
				}));
	}

	private SmallerSong ask() throws SmallerSong.Failed {
		return SmallerSong.ask(app, uri, "Night drive.wav", signal);
	}

	private File make() throws SmallerSong.Failed {
		return ask().make(app, told::add, signal);
	}

	private void assertFails(Said.Kind kind) {
		assertEquals(kind, assertThrows(SmallerSong.Failed.class,
				this::make).said.kind());
		assertNothingStays();
	}

	private void assertNothingStays() {
		var left = FilmFolder.films(app.getFilesDir()).list();
		assertArrayEquals(new String[0], left == null ? new String[0] : left);
	}

	// Every sample is where it was, from the first to the last, and at most
	// a block of silence comes after it.
	private void assertIsTheSong() throws Exception {
		var file = make();
		assertEquals("song.m4a", file.getName());
		assertEquals(1, file.getParentFile().list().length);
		var pairs = ByteBuffer.wrap(Files.readAllBytes(file.toPath()))
				.order(ByteOrder.nativeOrder()).asShortBuffer();
		int count = (int) (frames * RATE / rate);
		assertEquals((count + 1023) / 1024 * 1024, pairs.limit() / 2);
		for (int i = 0; i < pairs.limit() / 2; ++i) {
			double wanted = i < count ? tone(i / (double) RATE) : 0;
			// What is before and after it is silence to the resampler.
			double loose = rate == RATE || i > 80 && i < count - 80
					? 2e-3 : i < count ? .5 : 0;
			assertEquals(rate + " at " + i, wanted,
					pairs.get(2 * i) / 32767., loose);
			assertEquals(pairs.get(2 * i), pairs.get(2 * i + 1));
		}
		assertEquals(100, (int) told.get(told.size() - 1));
		for (int i = 1; i < told.size(); ++i) {
			assertTrue(told.get(i) > told.get(i - 1));
		}
	}

	@Test
	public void anySongKeepsItsPlaces() throws Exception {
		int[][] kinds = {{8000, 1, 2}, {11025, 2, 2}, {44100, 2, 2},
				{48000, 2, 2}, {48000, 6, 2}, {96000, 2, 21}, {88200, 2, 4}};
		for (int[] kind : kinds) {
			told.clear();
			encoder(false);
			song(kind[0], kind[1], kind[2], kind[0] * 3L / 2 + 7);
			assertIsTheSong();
			// Each in a folder of its own, by the time.
			for (File folder : FilmFolder.films(app.getFilesDir())
					.listFiles()) {
				Sharing.discard(new File(folder, "song.m4a"));
			}
		}
	}

	@Test
	public void oneOfAWholeNumberOfBlocksHasNoneMore() throws Exception {
		song(48000, 2, 2, 10240);
		assertIsTheSong();
	}

	@Test
	public void ofTwoHoursOnlyTheFirstMinutesAreRead() throws Exception {
		encoder(true);
		song(8000, 1, 2, 7200 * 8000L);
		var asked = ask();
		assertEquals(7200 * SECOND, asked.micros());
		assertTrue(asked.isTooLong());
		assertEquals(0, furthest);
		var file = asked.make(app, told::add, signal);
		// The engine refuses what is a frame longer than 15 minutes.
		assertEquals(900 * 48000 / 1024 * 342, file.length());
		// What the decoder was given already comes on top.
		assertTrue(furthest < 905 * 8000);
		assertTrue(file.length() <= asked.bytes());
		assertTrue(asked.bytes() < FileKind.SOUND_MOST);
		assertEquals(100, (int) told.get(told.size() - 1));
	}

	// The guess of Android, and what the file has.
	private void mp3(double header, int seconds) throws Exception {
		song(8000, 1, 2, seconds * 8000L);
		type = "audio/mpeg";
		said = Math.round(header * SECOND);
		Files.write(new File(uri.getPath()).toPath(),
				Mp3FramesTest.frames(seconds * 1000 / 72));
	}

	// The engine asks for micros() (SongMaker.begin), the dialog here.
	private void assertLasts(int seconds, boolean tooLong) throws Exception {
		assertEquals(seconds * SECOND, ask().micros());
		assertEquals(tooLong, ask().isTooLong());
		var song = SongDecoder.open(Files.readAllBytes(
				new File(uri.getPath()).toPath()));
		assertEquals(seconds * SECOND, song.micros());
		song.close();
		// Android takes a call for each frame, two seconds for 15 MB.
		assertEquals(0, furthest);
	}

	// Android takes the first frame's bitrate for that of all.
	@Test
	public void anMp3IsAsLongAsItsFrames() throws Exception {
		mp3(1200, 252);
		assertLasts(252, false);
		assertEquals(252 * 16250 + 5000, ask().bytes());
		mp3(900.02, 900);
		assertLasts(900, false);
		mp3(600, 7200);
		assertLasts(7200, true);
	}

	@Test
	public void whatDoesNotSayItsLengthIsCounted() throws Exception {
		song(8000, 1, 2, 60 * 8000);
		said = 0;
		assertEquals(60 * SECOND, ask().micros());
	}

	// An OGG cut out of a longer one: its header has the end, and its times
	// are those of the longer one.
	@Test
	public void aSongWhoseTimesBeginLateIsWhole() throws Exception {
		song(8000, 1, 2, 20 * 8000);
		shift = 600 * SECOND;
		said = 620 * SECOND;
		assertEquals(20 * 48000 * 4, make().length(), 4096);
		// Cut off.
		said = 660 * SECOND;
		assertBreaksOff("10:19", "11:00");
	}

	// An M4A with an edit list: its header has all there is, its times begin
	// before 0, and the decoder leaves out what is before it.
	@Test
	public void aSongWhoseBeginningIsLeftOutIsWhole() throws Exception {
		song(8000, 1, 2, 60 * 8000);
		shift = -40 * SECOND;
		leavesOut(40 * 8000);
		assertEquals(20 * 48000 * 4, make().length(), 4096);
		// Cut off.
		frames = 50 * 8000;
		leavesOut(40 * 8000);
		assertBreaksOff("00:49", "01:00");
	}

	private static void leavesOut(int frames) {
		int[] left = {2 * frames};
		ShadowMediaCodec.addDecoder("audio/raw",
				new ShadowMediaCodec.CodecConfig(16384, 16384, (in, out) -> {
					int skip = Math.min(left[0], in.remaining());
					left[0] -= skip;
					in.position(in.position() + skip);
					out.put(in);
				}));
	}

	private void assertBreaksOff(String read, String whole) {
		var said = assertThrows(SmallerSong.Failed.class,
				() -> ask().make(app, told::add, signal)).said;
		assertEquals(Said.of(Said.Kind.SONG_BREAKS_OFF, "Night drive.wav",
				read, whole), said);
	}

	@Test
	public void aSourceThatBreaksOffIsNotASuccess() throws Exception {
		song(8000, 1, 2, 60 * 8000);
		frames = 20 * 8000;
		assertBreaksOff("00:20", "01:00");
		assertNothingStays();
		// What a decoder leaves out is no break.
		frames = 59 * 8000 + 4000;
		make();
	}
	@Test
	public void ratesAtTheEdges() throws Exception {
		for (int[] kind : new int[][]{{1000, 1, 2}, {192000, 2, 21},
				{384000, 2, 4}, {44100, 1, 4}}) {
			encoder(false);
			song(kind[0], kind[1], kind[2], kind[0] + 3L);
			told.clear();
			var file = make();
			int count = (int) (frames * RATE / rate);
			assertEquals((count + 1023) / 1024 * 4096L, file.length());
			Sharing.discard(file);
		}
	}
	@Test
	public void tooLongByOneFrameOfAac() throws Exception {
		for (long f : new long[]{900 * 8000L - 1, 900 * 8000L,
				900 * 8000L + 1}) {
			encoder(true);
			song(8000, 1, 2, f);
			assertEquals(f > 900 * 8000L, ask().isTooLong());
			var file = make();
			assertEquals(42187 * 342, file.length());
			Sharing.discard(file);
		}
	}
	@Test
	public void ofOneThatIsCancelledNothingStays() throws Exception {
		song(8000, 1, 2, 300 * 8000);
		var asked = ask();
		assertThrows(OperationCanceledException.class, () -> asked.make(app,
				percent -> {
					told.add(percent);
					if (percent == 10) {
						signal.cancel();
					}
				}, signal));
		assertEquals(10, (int) told.get(told.size() - 1));
		assertNothingStays();
	}

	@Test
	public void cancelledWhileItIsClosedNothingStays() throws Exception {
		song(8000, 1, 2, 30 * 8000);
		var asked = ask();
		ShadowMediaCodec.addEncoder("audio/mp4a-latm",
				new ShadowMediaCodec.CodecConfig(4096, 4096, (in, out) -> {
					if (!in.hasRemaining()) {
						signal.cancel();
					}
					out.put(in);
				}));
		assertThrows(OperationCanceledException.class, () -> asked.make(app,
				told::add, signal));
		assertNothingStays();
	}
	@Test
	public void cancelledWhileOpeningAskSaysSo() {
		cancels = signal;
		assertThrows(OperationCanceledException.class, this::ask);
	}
	@Test
	public void aFullStorageIsSaid() {
		var large = new SmallerSong(uri, "Night drive.wav", SECOND, 1L << 60);
		assertEquals(Said.Kind.NO_SPACE, assertThrows(
				SmallerSong.Failed.class, () -> large.make(app, told::add,
						signal)).said.kind());
		assertNothingStays();
	}

	@Test
	public void aFileThatDoesNotPlayDoesNotStay() throws Exception {
		var asked = ask();
		// The one it reads has a track, the one it made none.
		assertThrows(SmallerSong.Failed.class, () -> asked.make(app,
				percent -> kept = 0, signal));
		assertNothingStays();
	}

	// As Android 6 lists its own.
	@Test
	public void anEncoderThatListsNoProfilesIsUsed() throws Exception {
		var takes = MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder()
				.setMediaFormat(MediaFormat.createAudioFormat(
						"audio/mp4a-latm", RATE, 2))
				.setIsEncoder(true)
				.setProfileLevels(new MediaCodecInfo.CodecProfileLevel[0])
				.build();
		ShadowMediaCodecList.addCodec(MediaCodecInfoBuilder.newBuilder()
				.setName("OMX.google.aac.encoder").setIsEncoder(true)
				.setCapabilities(takes).build());
		assertIsTheSong();
	}

	@Test
	@Config(shadows = NoEncoder.class)
	public void aPhoneWithoutAnEncoderSaysSoOnceItIsNeeded()
			throws Exception {
		assertFalse(ask().isTooLong());
		NoEncoder.why = new IllegalArgumentException("NAME_NOT_FOUND");
		assertFails(Said.Kind.SONG_NO_ENCODER);
		// Android believes it possible to try again.
		NoEncoder.why = new IOException("no codec");
		assertFails(Said.Kind.SONG_NOT_SMALLER);
	}

	// android_media_MediaCodec.cpp, of 6 and of 16.
	@Implements(MediaCodec.class)
	public static class NoEncoder extends ShadowMediaCodec {
		public static Exception why;

		@Implementation
		protected void native_setup(String name, boolean nameIsType,
				boolean encoder, int pid, int uid) throws Exception {
			if (encoder) {
				throw why;
			}
		}
	}

	@Test
	public void anEncoderOthersHoldIsSaid() {
		ShadowMediaCodec.addEncoder("audio/mp4a-latm",
				new ShadowMediaCodec.CodecConfig(4096, 4096,
						new ShadowMediaCodec.CodecConfig.Codec() {
			@Override
			public void process(ByteBuffer in, ByteBuffer out) {
			}

			@Override
			public void onConfigured(MediaFormat format, Surface surface,
					MediaCrypto crypto, int flags) {
				throw new IllegalStateException("held");
			}
		}));
		assertFails(Said.Kind.SONG_NOT_SMALLER);
	}

	@Test
	public void anEncoderThatFailsOnTheWayIsSaid() {
		int[] left = {20};
		ShadowMediaCodec.addEncoder("audio/mp4a-latm",
				new ShadowMediaCodec.CodecConfig(4096, 4096, (in, out) -> {
					if (--left[0] == 0) {
						throw new IllegalStateException("reclaimed");
					}
				}));
		assertFails(Said.Kind.SONG_NOT_SMALLER);
	}

	@Test
	public void aFileWithoutSoundIsSaid() {
		kept = 0;
		assertFails(Said.Kind.SONG_NO_SOUND);
		kept = 1;
		song(44100, 2, 2, 0);
		assertFails(Said.Kind.SONG_NO_SOUND);
	}

	@Test
	public void aFileThatIsGoneIsSaid() throws Exception {
		Files.delete(new File(uri.getPath()).toPath());
		assertFails(Said.Kind.NOT_READ_SAYS);
	}
}
