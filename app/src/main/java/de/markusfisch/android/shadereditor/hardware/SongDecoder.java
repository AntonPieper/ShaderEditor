package de.markusfisch.android.shadereditor.hardware;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaDataSource;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Build;
import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

// A song decoded by Android, out of the bytes of its file.
public final class SongDecoder implements Song {
	// Its bytes from the beginning, beside what the extractor reads.
	private interface Opened {
		@NonNull
		InputStream open() throws IOException;
	}

	private static final long WAIT_MICROS = 10000;
	// Since Android 7 in MediaFormat, and since Android 12 in AudioFormat.
	private static final String PCM_ENCODING = "pcm-encoding";
	private static final int PCM_24 = 21;
	private static final int PCM_32 = 22;
	// What a header may say: past it, it is not to be believed.
	private static final int LEAST_RATE = 1000;
	private static final int MOST_RATE = 384000;
	private static final int MOST_CHANNELS = 32;
	// Ten seconds in which it gives nothing at all.
	private static final int MOST_WAITS = 1000;

	private final MediaExtractor extractor = new MediaExtractor();
	private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
	private MediaCodec codec;
	private MediaFormat track;
	private long micros;
	private Opened file;
	// The times of the first sample the codec got, and of the last.
	private long first = Long.MAX_VALUE;
	private long last;
	private int rate;
	private int channels;
	private int encoding;
	// Whether the codec has any of the song, and all of it.
	private boolean begun;
	private boolean fed;
	// Whether it has given all of it: the last samples may come with that
	// news.
	private boolean over;
	private int waits;
	// Whether it has told its format: before that a flush may lose what it
	// was configured with.
	private boolean flushes;

	private SongDecoder() {
	}

	@NonNull
	public static Song open(@NonNull byte[] file) throws Unplayable {
		var song = open(file, null);
		song.file = () -> new ByteArrayInputStream(file);
		return song;
	}

	/**
	 * Of any size, as it is read where it lies. Throws as
	 * {@link Song.Opener} does, and another IOException where the file cannot
	 * be read, or only from its beginning on.
	 */
	@NonNull
	public static SongDecoder open(@NonNull Context context, @NonNull Uri uri,
			@NonNull CancellationSignal signal) throws IOException {
		try (var file = context.getContentResolver()
				.openAssetFileDescriptor(uri, "r", signal)) {
			if (file == null || file.getLength() < 0) {
				throw new IOException("no file");
			}
			var song = open(null, file);
			song.file = () -> {
				var in = context.getContentResolver().openInputStream(uri);
				if (in == null) {
					throw new FileNotFoundException();
				}
				return in;
			};
			return song;
		}
	}

	// Of one of the two.
	@NonNull
	private static SongDecoder open(@Nullable byte[] bytes,
			@Nullable AssetFileDescriptor file) throws Unplayable {
		var song = new SongDecoder();
		boolean opened = false;
		try {
			song.begin(bytes, file);
			opened = true;
			return song;
		} finally {
			if (!opened) {
				song.close();
			}
		}
	}

	private void begin(@Nullable byte[] bytes,
			@Nullable AssetFileDescriptor file) throws Unplayable {
		// Android 6 takes the length of a MediaDataSource for an error from
		// the second time on it asks (JMediaDataSource::getSize, cured in 7),
		// and cannot seek in a FLAC or OGG without it. Of a descriptor alone
		// it takes no length either.
		var copy = bytes != null &&
				Build.VERSION.SDK_INT < Build.VERSION_CODES.N
				? copy(bytes) : null;
		String type;
		try {
			if (file != null) {
				extractor.setDataSource(file.getFileDescriptor(),
						file.getStartOffset(), file.getLength());
			} else if (copy != null) {
				extractor.setDataSource(copy.getFD(), 0, bytes.length);
			} else {
				extractor.setDataSource(new Bytes(bytes));
			}
			type = select();
		} catch (IOException | IllegalArgumentException |
				IllegalStateException e) {
			throw new Unplayable(null, e);
		} finally {
			close(copy);
		}
		if (type == null) {
			throw new Unplayable(null, null);
		}
		try {
			codec = MediaCodec.createDecoderByType(type);
			start();
		} catch (MediaCodec.CodecException e) {
			int code = e.getErrorCode();
			// Others hold what it needs: no fault of the file.
			if (code == MediaCodec.CodecException.ERROR_INSUFFICIENT_RESOURCE ||
					code == MediaCodec.CodecException.ERROR_RECLAIMED) {
				throw e;
			}
			throw new Unplayable(type, e);
		} catch (IOException | IllegalArgumentException |
				IllegalStateException e) {
			throw new Unplayable(type, e);
		}
	}

	// In a file that has no name any more, and goes with the last who has it
	// open.
	@NonNull
	private static RandomAccessFile copy(@NonNull byte[] file) {
		RandomAccessFile copy = null;
		try {
			var name = File.createTempFile("song", null);
			try {
				copy = new RandomAccessFile(name, "rw");
			} finally {
				// Before it is written: an app that dies leaves nothing.
				name.delete();
			}
			copy.write(file);
			copy.seek(0);
			return copy;
		} catch (IOException e) {
			close(copy);
			// No room: no fault of the song.
			throw new IllegalStateException(e.getMessage(), e);
		}
	}

	private static void close(@Nullable RandomAccessFile copy) {
		try {
			if (copy != null) {
				copy.close();
			}
		} catch (IOException e) {
			// Nobody reads it any more.
		}
	}

	// The type of its first sound, or null.
	@Nullable
	private String select() {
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
			track = format;
			return type;
		}
		return null;
	}

	private void start() {
		codec.configure(track, null, null, 0);
		codec.start();
	}

	// What the decoder gives may differ from what the file says. Everything
	// after this trusts these numbers.
	private void readFormat(@NonNull MediaFormat format) {
		rate = format.containsKey(MediaFormat.KEY_SAMPLE_RATE)
				? format.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 0;
		channels = format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
				? format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 0;
		if (rate < LEAST_RATE || rate > MOST_RATE ||
				channels < 1 || channels > MOST_CHANNELS) {
			throw new IllegalStateException(rate + " Hz, " + channels +
					" channels");
		}
		encoding = format.containsKey(PCM_ENCODING)
				? format.getInteger(PCM_ENCODING)
				: AudioFormat.ENCODING_PCM_16BIT;
	}

	@Override
	public long micros() {
		try {
			return known(new CancellationSignal());
		} catch (IOException e) {
			throw new IllegalStateException(e.getMessage(), e);
		}
	}

	/**
	 * As micros(), until signal: where the storage is slow, this takes long.
	 * What does not say its length is counted through by Android here, a call
	 * for each frame. Decodes nothing.
	 */
	public long count(@NonNull CancellationSignal signal) throws IOException {
		signal.throwIfCanceled();
		long known = known(signal);
		long before = 0;
		long at;
		long last = 0;
		while (known == 0 && (at = extractor.getSampleTime()) >= 0) {
			signal.throwIfCanceled();
			before = last;
			last = at;
			extractor.advance();
		}
		// The last frame is as long as the one before it.
		return known + 2 * last - before;
	}

	private long known(@NonNull CancellationSignal signal)
			throws IOException {
		// Among other tracks, as in a video, its frames do not lie together.
		if (extractor.getTrackCount() == 1 &&
				MediaFormat.MIMETYPE_AUDIO_MPEG.equals(
						track.getString(MediaFormat.KEY_MIME))) {
			try (var in = new BufferedInputStream(file.open(), 1 << 16)) {
				long counted = Mp3Frames.micros(in, signal);
				if (counted > 0) {
					return counted;
				}
			}
		}
		return micros;
	}

	/**
	 * How far into the file it was read, as its times are: they may begin
	 * late, or before 0 with what the decoder leaves out.
	 */
	public long reached() {
		return last - Math.min(0, first);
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
		begun = fed = over = false;
		waits = 0;
	}

	@Nullable
	@Override
	public Piece read() {
		if (over) {
			return Piece.END;
		}
		feed();
		int index = codec.dequeueOutputBuffer(info, WAIT_MICROS);
		if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
			readFormat(codec.getOutputFormat());
			flushes = true;
		}
		if (index < 0) {
			if (++waits > MOST_WAITS) {
				throw new IllegalStateException("the decoder does not answer");
			}
			return null;
		}
		waits = 0;
		var pairs = pairs(codec.getOutputBuffer(index));
		codec.releaseOutputBuffer(index, false);
		over = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
		return pairs.length > 0
				? new Piece(pairs, rate, info.presentationTimeUs)
				: over ? Piece.END : null;
	}

	private void feed() {
		int index;
		while (!fed && (index = codec.dequeueInputBuffer(0)) >= 0) {
			int size = extractor.readSampleData(codec.getInputBuffer(index), 0);
			begun = true;
			fed = size < 0;
			if (!fed) {
				last = extractor.getSampleTime();
				first = Math.min(first, last);
			}
			codec.queueInputBuffer(index, 0, Math.max(0, size),
					fed ? 0 : last,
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
