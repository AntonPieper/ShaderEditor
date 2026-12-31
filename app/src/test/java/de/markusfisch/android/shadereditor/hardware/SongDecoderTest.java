package de.markusfisch.android.shadereditor.hardware;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import android.app.Application;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaDataSource;
import android.media.MediaExtractor;
import android.media.MediaFormat;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowMediaCodec;
import org.robolectric.shadows.ShadowMediaExtractor;
import org.robolectric.shadows.util.DataSource;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// With Robolectric's codec, which gives back what it is given: the pieces
// come whole and in order, whatever Android's own decoders do.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class SongDecoderTest {
	private static void track(String type, int channels, int encoding,
			byte[] samples) {
		var format = new MediaFormat();
		format.setString(MediaFormat.KEY_MIME, type);
		if (type.startsWith("audio/")) {
			format.setInteger(MediaFormat.KEY_SAMPLE_RATE, 44100);
			format.setInteger(MediaFormat.KEY_CHANNEL_COUNT, channels);
			format.setInteger("pcm-encoding", encoding);
			format.setLong(MediaFormat.KEY_DURATION, 1234567);
		}
		ShadowMediaExtractor.addTrack(DataSource.toDataSource(
				(android.media.MediaDataSource) null), format, samples);
	}

	private static List<Float> decode() throws Exception {
		var song = SongDecoder.open(new byte[1]);
		assertEquals(1234567, song.micros());
		// As the first block does.
		song.seek(0);
		var all = new ArrayList<Float>();
		Song.Piece piece;
		while ((piece = song.read()) != Song.Piece.END) {
			if (piece != null) {
				assertEquals(44100, piece.rate());
				for (float sample : piece.pairs()) {
					all.add(sample);
				}
			}
		}
		song.close();
		return all;
	}

	private static ByteBuffer bytes(int count) {
		return ByteBuffer.allocate(count).order(ByteOrder.nativeOrder());
	}

	@Test
	public void theSoundIsDecodedAndNotThePictureBesideIt() throws Exception {
		track("video/avc", 0, 0, new byte[]{1, 2, 3, 4});
		int count = 40000;
		var samples = bytes(4 * count);
		for (int i = 0; i < 2 * count; ++i) {
			samples.putShort((short) (i % 60000 - 30000));
		}
		track("audio/raw", 2, AudioFormat.ENCODING_PCM_16BIT,
				samples.array());
		var all = decode();
		assertEquals(2 * count, all.size());
		for (int i = 0; i < 2 * count; ++i) {
			assertEquals((i % 60000 - 30000) / 32768f, all.get(i), 0f);
		}
	}

	@Test
	public void oneChannelIsBothSides() throws Exception {
		track("audio/raw", 1, AudioFormat.ENCODING_PCM_16BIT, bytes(4)
				.putShort((short) 16384).putShort((short) -8192).array());
		assertEquals(List.of(.5f, .5f, -.25f, -.25f), decode());
	}

	@Test
	public void otherSamplesAreReadAsTheyAre() throws Exception {
		track("audio/raw", 2, AudioFormat.ENCODING_PCM_FLOAT, bytes(8)
				.putFloat(.5f).putFloat(-.25f).array());
		assertEquals(List.of(.5f, -.25f), decode());
		ShadowMediaExtractor.reset();
		track("audio/raw", 2, 21, new byte[]{0, 0, 0x40, 0, 0, (byte) 0xe0});
		assertEquals(List.of(.5f, -.25f), decode());
	}

	// Every number everything after it trusts.
	@Test
	public void aHeaderThatCannotBeIsRefused() {
		for (int[] header : new int[][]{{-2, 2}, {0, 2}, {999, 2},
				{0x7fffffff, 2}, {44100, 0}, {44100, -1}, {44100, 33},
				{-1, 2}, {44100, -100}}) {
			ShadowMediaExtractor.reset();
			var format = new MediaFormat();
			format.setString(MediaFormat.KEY_MIME, "audio/raw");
			// A track that does not say it has neither.
			if (header[0] != -1) {
				format.setInteger(MediaFormat.KEY_SAMPLE_RATE, header[0]);
			}
			if (header[1] != -100) {
				format.setInteger(MediaFormat.KEY_CHANNEL_COUNT, header[1]);
			}
			ShadowMediaExtractor.addTrack(DataSource.toDataSource(
					(android.media.MediaDataSource) null), format,
					new byte[4000]);
			assertNull(assertThrows(Song.Unplayable.class,
					() -> SongDecoder.open(new byte[1])).codec);
		}
	}

	// Others hold what a decoder needs: that passes, and is no fault of the
	// file.
	@Test
	public void aDecoderOthersHoldIsNotTheFilesFault() {
		assertThrows(MediaCodec.CodecException.class,
				() -> openWhere(MediaCodec.CodecException
						.ERROR_INSUFFICIENT_RESOURCE));
		assertEquals("audio/mpeg", assertThrows(Song.Unplayable.class,
				() -> openWhere(-1)).codec);
	}

	private static void openWhere(int error) throws Exception {
		ShadowMediaExtractor.reset();
		ShadowMediaCodec.addDecoder("audio/mpeg",
				new ShadowMediaCodec.CodecConfig(8192, 8192,
						new ShadowMediaCodec.CodecConfig.Codec() {
			@Override
			public void process(ByteBuffer in, ByteBuffer out) {
			}

			@Override
			public void onConfigured(MediaFormat format,
					android.view.Surface surface,
					android.media.MediaCrypto crypto, int flags) {
				throw ReflectionHelpers.callConstructor(
						MediaCodec.CodecException.class,
						ReflectionHelpers.ClassParameter.from(int.class, error),
						ReflectionHelpers.ClassParameter.from(int.class, 0),
						ReflectionHelpers.ClassParameter.from(String.class,
								"refused"));
			}
		}));
		track("audio/mpeg", 2, AudioFormat.ENCODING_PCM_16BIT, new byte[8]);
		SongDecoder.open(new byte[1]);
	}

	@Test
	@Config(shadows = Silent.class)
	public void aDecoderThatNeverAnswersIsAnError() throws Exception {
		track("audio/raw", 2, AudioFormat.ENCODING_PCM_16BIT, new byte[8]);
		var song = SongDecoder.open(new byte[1]);
		song.seek(0);
		// Ten seconds, each time it is begun.
		for (int i = 0; i < 1000; ++i) {
			assertNull(song.read());
		}
		song.seek(0);
		for (int i = 0; i < 1000; ++i) {
			assertNull(song.read());
		}
		assertThrows(IllegalStateException.class, song::read);
		song.close();
	}

	@Implements(MediaCodec.class)
	public static class Silent extends ShadowMediaCodec {
		@Implementation
		@Override
		protected int native_dequeueOutputBuffer(MediaCodec.BufferInfo info,
				long micros) {
			return MediaCodec.INFO_TRY_AGAIN_LATER;
		}
	}

	// As there its FLAC and OGG extractors ask for the length again.
	@Test
	@Config(sdk = 23, shadows = Android6.class)
	public void onAndroid6ItIsReadFromAFile() throws Exception {
		track("audio/raw", 1, AudioFormat.ENCODING_PCM_16BIT, bytes(2)
				.putShort((short) 16384).array());
		File[] before = temporary();
		var song = SongDecoder.open(new byte[]{7, 8, 9});
		assertArrayEquals(new byte[]{7, 8, 9}, Android6.read);
		assertArrayEquals(before, temporary());
		song.seek(0);
		Song.Piece piece;
		do {
			piece = song.read();
		} while (piece == null);
		assertArrayEquals(new float[]{.5f, .5f}, piece.pairs(), 0f);
		song.close();
	}

	private static File[] temporary() {
		var files = new File(System.getProperty("java.io.tmpdir")).listFiles(
				(folder, name) -> name.startsWith("song"));
		Arrays.sort(files);
		return files;
	}

	@Implements(MediaExtractor.class)
	public static class Android6 extends ShadowMediaExtractor {
		static byte[] read;

		@Implementation
		@Override
		protected void setDataSource(MediaDataSource source) {
			throw new AssertionError("its length is lost");
		}

		@Implementation
		@Override
		protected void setDataSource(FileDescriptor file, long offset,
				long length) {
			assertEquals(0, offset);
			assertEquals(3, length);
			read = new byte[3];
			try {
				assertEquals(3, new FileInputStream(file).read(read));
			} catch (IOException e) {
				throw new AssertionError(e);
			}
			super.setDataSource((MediaDataSource) null);
		}
	}

	@After
	public void reset() {
		ShadowMediaCodec.clearCodecs();
		ShadowMediaExtractor.reset();
	}

	@Test
	public void aFileWithoutSoundIsRefused() {
		assertNull(assertThrows(Song.Unplayable.class,
				() -> SongDecoder.open(new byte[1])).codec);
		track("video/avc", 0, 0, new byte[1]);
		assertNull(assertThrows(Song.Unplayable.class,
				() -> SongDecoder.open(new byte[1])).codec);
	}
}
