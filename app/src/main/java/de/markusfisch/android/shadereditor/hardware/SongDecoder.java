package de.markusfisch.android.shadereditor.hardware;

import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaDataSource;
import android.media.MediaExtractor;
import android.media.MediaFormat;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

// A song decoded by Android, out of the bytes of its file.
public final class SongDecoder implements Song {
	private static final long WAIT_MICROS = 10000;
	// Since Android 7 in MediaFormat, and since Android 12 in AudioFormat.
	private static final String PCM_ENCODING = "pcm-encoding";
	private static final int PCM_24 = 21;
	private static final int PCM_32 = 22;

	private final MediaExtractor extractor = new MediaExtractor();
	private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
	private MediaCodec codec;
	private MediaFormat track;
	private long micros;
	private int rate;
	private int channels;
	private int encoding;
	// Whether the codec has any of the song, and all of it.
	private boolean begun;
	private boolean fed;
	// Whether it has told its format: before that a flush may lose what it
	// was configured with.
	private boolean flushes;

	private SongDecoder() {
	}

	@NonNull
	public static Song open(@NonNull byte[] file) throws Unplayable {
		var song = new SongDecoder();
		boolean opened = false;
		try {
			song.begin(file);
			opened = true;
			return song;
		} finally {
			if (!opened) {
				song.close();
			}
		}
	}

	private void begin(@NonNull byte[] file) throws Unplayable {
		try {
			extractor.setDataSource(new Bytes(file));
		} catch (IOException e) {
			throw new Unplayable(null, e);
		}
		for (int i = 0; i < extractor.getTrackCount(); ++i) {
			var format = extractor.getTrackFormat(i);
			var type = format.getString(MediaFormat.KEY_MIME);
			if (type == null || !type.startsWith("audio/")) {
				continue;
			}
			// Mixed by the decoder of AAC, as only that knows how.
			format.setInteger(MediaFormat.KEY_AAC_MAX_OUTPUT_CHANNEL_COUNT, 2);
			micros = format.containsKey(MediaFormat.KEY_DURATION)
					? format.getLong(MediaFormat.KEY_DURATION) : 0;
			readFormat(format);
			extractor.selectTrack(i);
			try {
				track = format;
				codec = MediaCodec.createDecoderByType(type);
				start();
			} catch (IOException | IllegalArgumentException |
					IllegalStateException e) {
				throw new Unplayable(type, e);
			}
			return;
		}
		throw new Unplayable(null, null);
	}

	private void start() {
		codec.configure(track, null, null, 0);
		codec.start();
	}

	// What the decoder gives may differ from what the file says.
	private void readFormat(@NonNull MediaFormat format) {
		rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
		channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
		encoding = format.containsKey(PCM_ENCODING)
				? format.getInteger(PCM_ENCODING)
				: AudioFormat.ENCODING_PCM_16BIT;
	}

	@Override
	public long micros() {
		return micros;
	}

	@Override
	public void seek(long micros) {
		extractor.seekTo(micros, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
		if (flushes) {
			codec.flush();
		} else if (begun) {
			codec.stop();
			start();
		}
		begun = fed = false;
	}

	@Nullable
	@Override
	public Piece read() {
		feed();
		int index = codec.dequeueOutputBuffer(info, WAIT_MICROS);
		if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
			readFormat(codec.getOutputFormat());
			flushes = true;
		}
		if (index < 0) {
			return null;
		}
		var pairs = pairs(codec.getOutputBuffer(index));
		codec.releaseOutputBuffer(index, false);
		return pairs.length > 0
				? new Piece(pairs, rate, info.presentationTimeUs)
				: (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
				? Piece.END : null;
	}

	private void feed() {
		int index;
		while (!fed && (index = codec.dequeueInputBuffer(0)) >= 0) {
			int size = extractor.readSampleData(codec.getInputBuffer(index), 0);
			begun = true;
			fed = size < 0;
			codec.queueInputBuffer(index, 0, Math.max(0, size),
					fed ? 0 : extractor.getSampleTime(),
					fed ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
			extractor.advance();
		}
	}

	// One channel is both sides; of more than two the first are the front.
	@NonNull
	private float[] pairs(@Nullable ByteBuffer from) {
		int bytes = switch (encoding) {
			case AudioFormat.ENCODING_PCM_8BIT -> 1;
			case PCM_24 -> 3;
			case AudioFormat.ENCODING_PCM_FLOAT, PCM_32 -> 4;
			default -> 2;
		};
		int frame = bytes * channels;
		if (from == null || info.size < frame) {
			return new float[0];
		}
		from.order(ByteOrder.nativeOrder());
		var pairs = new float[info.size / frame * 2];
		for (int i = 0; i < pairs.length; ++i) {
			pairs[i] = sample(from, info.offset + i / 2 * frame +
					(channels > 1 ? (i & 1) * bytes : 0));
		}
		return pairs;
	}

	private float sample(@NonNull ByteBuffer from, int at) {
		return switch (encoding) {
			case AudioFormat.ENCODING_PCM_8BIT ->
					((from.get(at) & 0xff) - 128) / 128f;
			case PCM_24 -> ((from.get(at) & 0xff) << 8 |
					(from.get(at + 1) & 0xff) << 16 |
					from.get(at + 2) << 24) / 2147483648f;
			case PCM_32 -> from.getInt(at) / 2147483648f;
			case AudioFormat.ENCODING_PCM_FLOAT -> from.getFloat(at);
			default -> from.getShort(at) / 32768f;
		};
	}

	@Override
	public void close() {
		if (codec != null) {
			codec.release();
		}
		extractor.release();
	}

	private static final class Bytes extends MediaDataSource {
		private final byte[] bytes;

		private Bytes(@NonNull byte[] bytes) {
			this.bytes = bytes;
		}

		@Override
		public int readAt(long position, byte[] buffer, int offset,
				int size) {
			int count = (int) Math.min(size, bytes.length - position);
			if (count <= 0) {
				return size == 0 ? 0 : -1;
			}
			System.arraycopy(bytes, (int) position, buffer, offset, count);
			return count;
		}

		@Override
		public long getSize() {
			return bytes.length;
		}

		@Override
		public void close() {
		}
	}
}
