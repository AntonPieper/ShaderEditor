package de.markusfisch.android.shadereditor.hardware;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import android.app.Application;
import android.media.AudioFormat;
import android.media.MediaFormat;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowMediaExtractor;
import org.robolectric.shadows.util.DataSource;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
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

	@Test
	public void aFileWithoutSoundIsRefused() {
		assertNull(assertThrows(Song.Unplayable.class,
				() -> SongDecoder.open(new byte[1])).codec);
		track("video/avc", 0, 0, new byte[1]);
		assertNull(assertThrows(Song.Unplayable.class,
				() -> SongDecoder.open(new byte[1])).codec);
	}
}
