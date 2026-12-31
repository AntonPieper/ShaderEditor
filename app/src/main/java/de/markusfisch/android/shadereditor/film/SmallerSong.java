package de.markusfisch.android.shadereditor.film;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.CancellationSignal;
import android.text.format.DateUtils;

import androidx.annotation.NonNull;
import androidx.annotation.WorkerThread;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

import de.markusfisch.android.shadereditor.hardware.Resampler;
import de.markusfisch.android.shadereditor.hardware.Song;
import de.markusfisch.android.shadereditor.hardware.SongDecoder;
import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.Said;

/**
 * A song that is too large or too long for a shader, and what is made of it:
 * an M4A of at most its first 15 minutes. What is cancelled throws an
 * OperationCanceledException.
 *
 * @param name   of the song, for what is said
 * @param micros how long the song is
 * @param bytes  about how large the M4A becomes, rather more than less
 */
public record SmallerSong(@NonNull Uri uri, @NonNull String name, long micros,
		long bytes) {
	/** Told on the thread that makes it, each percent once. */
	public interface Progress {
		void onProgress(int percent);
	}

	/** Why there is none. */
	public static final class Failed extends IOException {
		@NonNull
		public final Said said;

		private Failed(@NonNull Said said, Throwable cause) {
			super(said.english(), cause);
			this.said = said;
		}
	}

	private static final String AAC = MediaFormat.MIMETYPE_AUDIO_AAC;
	private static final int RATE = 48000;
	private static final int BITS = 128000;
	// Of a second, with the four bytes the file's table has for each frame.
	private static final int BYTES = BITS / 8 + 250;
	// Of the file without a sound.
	private static final int FRAME_BYTES = 5000;
	// Pairs in a frame of AAC.
	private static final int FRAME = 1024;
	private static final long MOST_MICROS = Song.MOST_MINUTES * 60000000L;
	// In whole frames, as a file has no others.
	private static final long MOST_PAIRS =
			Song.MOST_MINUTES * 60L * RATE / FRAME * FRAME;
	// What a decoder may leave out at both ends, and more.
	private static final long LOOSE_MICROS = 1000000;
	private static final long WAIT_MICROS = 10000;
	// Ten seconds in which the encoder does nothing at all.
	private static final int MOST_WAITS = 1000;

	/** Whether only its beginning fits. */
	public boolean isTooLong() {
		return micros > MOST_MICROS;
	}

	/** What would be made of the song at uri; decodes nothing. */
	@NonNull
	@WorkerThread
	public static SmallerSong ask(@NonNull Context context, @NonNull Uri uri,
			@NonNull String name, @NonNull CancellationSignal signal)
			throws Failed {
		var song = open(context, uri, name, signal);
		try {
			long micros = song.count(signal);
			return new SmallerSong(uri, name, micros, FRAME_BYTES +
					Math.min(micros, MOST_MICROS) * BYTES / 1000000);
		} catch (IOException e) {
			throw notRead(name, e);
		} finally {
			song.close();
		}
	}

	@NonNull
	private static SongDecoder open(@NonNull Context context, @NonNull Uri uri,
			@NonNull String name, @NonNull CancellationSignal signal)
			throws Failed {
		try {
			return SongDecoder.open(context, uri, signal);
		} catch (Song.Unplayable e) {
			throw new Failed(e.codec == null
					? Said.of(Said.Kind.SONG_NO_SOUND, name)
					: Said.of(Said.Kind.SONG_NO_CODEC, name, e.codec), e);
		} catch (IOException | SecurityException |
				IllegalArgumentException e) {
			throw notRead(name, e);
		} catch (IllegalStateException e) {
			// Others hold the decoder.
			throw new Failed(Said.of(Said.Kind.SONG_NOT_SMALLER), e);
		}
	}

	@NonNull
	private static Failed notRead(@NonNull String name, @NonNull Exception e) {
		return new Failed(Said.of(Said.Kind.NOT_READ_SAYS, name,
				Said.caught(e)), e);
	}

	@NonNull
	private static MediaFormat format() {
		var format = MediaFormat.createAudioFormat(AAC, RATE, 2);
		format.setInteger(MediaFormat.KEY_BIT_RATE, BITS);
		format.setInteger(MediaFormat.KEY_AAC_PROFILE,
				MediaCodecInfo.CodecProfileLevel.AACObjectLC);
		return format;
	}

	/**
	 * Make it. The file, song.m4a, is alone in its folder: once it is
	 * copied, Sharing.discard removes both; else they go after a day.
	 */
	@NonNull
	@WorkerThread
	public File make(@NonNull Context context, @NonNull Progress progress,
			@NonNull CancellationSignal signal) throws Failed {
		var folder = FilmFolder.in(context.getFilesDir(), "song.m4a",
				System.currentTimeMillis());
		var parent = folder.making().getParentFile();
		parent.mkdirs();
		boolean kept = false;
		try {
			if (parent.getUsableSpace() < bytes + Film.SPACE) {
				throw new Failed(Said.of(Said.Kind.NO_SPACE), null);
			}
			var song = open(context, uri, name, signal);
			try (var made = new Encoder(folder.making(), signal)) {
				encode(song, made, progress);
				made.finish();
			} finally {
				song.close();
			}
			signal.throwIfCanceled();
			try (var file = new RandomAccessFile(folder.making(), "rw")) {
				forgetTimes(file, file.length());
			}
			kept = folder.keep();
			if (!kept) {
				throw new IOException("not renamed");
			}
			progress.onProgress(100);
			return folder.film();
		} catch (Failed e) {
			throw e;
		} catch (IOException | IllegalArgumentException |
				IllegalStateException e) {
			// What MediaCodec and MediaMuxer throw.
			throw new Failed(Said.of(parent.getUsableSpace() < Film.SPACE
					? Said.Kind.NO_SPACE : Said.Kind.SONG_NOT_SMALLER), e);
		} finally {
			if (!kept) {
				folder.remove();
			}
		}
	}

	// The muxer writes the second of the making into the file's boxes;
	// without it the same song is the same file, and is not copied twice.
	private static void forgetTimes(@NonNull RandomAccessFile file, long end)
			throws IOException {
		long at;
		while ((at = file.getFilePointer()) + 8 <= end) {
			long size = file.readInt() & 0xffffffffL;
			int name = file.readInt();
			if (size == 1) {
				size = file.readLong();
			}
			if (size < 8 || size > end - at) {
				return;
			}
			switch (name) {
				// moov, trak, mdia
				case 0x6d6f6f76, 0x7472616b, 0x6d646961 ->
						forgetTimes(file, at + size);
				// mvhd, tkhd, mdhd: made and changed after version and flags
				case 0x6d766864, 0x746b6864, 0x6d646864 -> {
					int version = file.read();
					file.seek(at + 12);
					file.write(new byte[version == 1 ? 16 : 8]);
				}
				default -> {
				}
			}
			file.seek(at + size);
		}
	}

	private void encode(@NonNull SongDecoder song, @NonNull Encoder made,
			@NonNull Progress progress) throws Failed {
		long whole = Math.max(1, Math.min(micros, MOST_MICROS));
		int told = -1;
		Resampler resampler = null;
		// Since the rate is what it is: the pairs made before, and those
		// decoded.
		long before = 0;
		long decoded = 0;
		while (made.pairs < MOST_PAIRS) {
			made.signal.throwIfCanceled();
			var piece = read(song);
			if (piece == null) {
				continue;
			}
			boolean ends = piece.pairs().length == 0;
			if (resampler != null &&
					(ends || resampler.from() != piece.rate())) {
				// The last pairs wait for some after them.
				resampler.add(new float[2 * FRAME], 0);
				made.put(resampler, before + decoded * RATE /
						resampler.from());
				resampler = null;
			}
			if (ends) {
				break;
			}
			if (resampler == null) {
				resampler = new Resampler(piece.rate(), RATE);
				before = made.pairs;
				decoded = 0;
			}
			resampler.add(piece.pairs(), 0);
			decoded += piece.pairs().length / 2;
			made.put(resampler, before + decoded * RATE / piece.rate());
			int percent = (int) Math.min(99,
					made.pairs * 1000000 / RATE * 100 / whole);
			if (percent > told) {
				told = percent;
				progress.onProgress(percent);
			}
		}
		// A storage that is gone, and a file that was cut off, end like a
		// song that is over. One whose times begin late, or whose beginning
		// the decoder leaves out, gives less than it was read.
		long read = Math.max(song.reached(), made.pairs * 1000000 / RATE);
		if (made.pairs < MOST_PAIRS && read < whole - LOOSE_MICROS) {
			throw new Failed(Said.of(Said.Kind.SONG_BREAKS_OFF, name,
					time(read / 1000000), time(micros / 1000000)), null);
		}
		if (made.pairs == 0) {
			throw new Failed(Said.of(Said.Kind.SONG_NO_SOUND, name), null);
		}
	}

	@NonNull
	private static String time(long seconds) {
		return DateUtils.formatElapsedTime(seconds);
	}

	private static Song.Piece read(@NonNull SongDecoder song) throws Failed {
		try {
			return song.read();
		} catch (IllegalArgumentException | IllegalStateException e) {
			throw new Failed(Said.of(Said.Kind.SOUND_STOPPED,
					String.valueOf(e.getMessage())), e);
		}
	}

	private static final class Encoder implements AutoCloseable {
		private final File file;
		private final CancellationSignal signal;
		private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
		private final float[] block = new float[2 * FRAME];
		private int filled;
		private final MediaMuxer muxer;
		private MediaCodec codec;
		private int track = -1;
		private boolean done;
		private int waits;
		// Of the song, and with the silence after it.
		private long pairs;
		private long fed;
		private long written;

		private Encoder(@NonNull File file, @NonNull CancellationSignal signal)
				throws IOException {
			this.file = file;
			this.signal = signal;
			muxer = new MediaMuxer(file.getPath(),
					MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
			boolean started = false;
			try {
				codec = encoder();
				codec.configure(format(), null, null,
						MediaCodec.CONFIGURE_FLAG_ENCODE);
				codec.start();
				started = true;
			} finally {
				if (!started) {
					close();
				}
			}
		}

		// Only the encoder itself says whether there is one: Android 6 does
		// not find its own by a format with a profile, as it lists none.
		@NonNull
		private static MediaCodec encoder() throws IOException {
			try {
				return MediaCodec.createEncoderByType(AAC);
			} catch (IllegalArgumentException e) {
				throw new Failed(Said.of(Said.Kind.SONG_NO_ENCODER), e);
			}
		}

		// What from has, until there are due pairs of the song.
		private void put(@NonNull Resampler from, long due) {
			int count;
			while ((count = from.take(block, filled, (int) Math.min(
					FRAME - filled, Math.min(due, MOST_PAIRS) - pairs))) > 0) {
				pairs += count;
				filled += count;
				if (filled == FRAME) {
					feed(FRAME);
					filled = 0;
				}
			}
		}

		// The first count pairs of the block; none is the end.
		private void feed(int count) {
			int from = 0;
			do {
				int index;
				while ((index = codec.dequeueInputBuffer(WAIT_MICROS)) < 0) {
					await();
					drain(0);
				}
				waits = 0;
				var shorts = codec.getInputBuffer(index)
						.order(ByteOrder.nativeOrder()).asShortBuffer();
				int to = Math.min(2 * count, from + shorts.remaining());
				int size = 2 * (to - from);
				for (; from < to; ++from) {
					shorts.put((short) Math.round(block[from] * 32767));
				}
				codec.queueInputBuffer(index, 0, size, micros(fed),
						count == 0 ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
				fed += size / 4;
				drain(0);
			} while (from < 2 * count);
		}

		private void await() {
			signal.throwIfCanceled();
			if (++waits > MOST_WAITS) {
				throw new IllegalStateException("the encoder does not answer");
			}
		}

		private static long micros(long pairs) {
			return Math.round(pairs * 1e6 / RATE);
		}

		private void drain(long wait) {
			int index;
			while (!done && (index = codec.dequeueOutputBuffer(info, wait)) !=
					MediaCodec.INFO_TRY_AGAIN_LATER) {
				waits = 0;
				if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED &&
						track < 0) {
					track = muxer.addTrack(codec.getOutputFormat());
					muxer.start();
				}
				if (index >= 0) {
					write(codec.getOutputBuffer(index));
					codec.releaseOutputBuffer(index, false);
					done = (info.flags &
							MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
				}
			}
		}

		// Without the lead, as in a film, and what is after the song.
		private void write(@NonNull ByteBuffer bytes) {
			long at = Math.round(info.presentationTimeUs / 1e6 * RATE /
					FRAME) * FRAME - Film.AAC_LEAD;
			if (info.size > 0 && at >= 0 && at < pairs && (info.flags &
					MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
				info.presentationTimeUs = micros(at);
				muxer.writeSampleData(track, bytes, info);
				written += info.size;
			}
		}

		private void finish() throws IOException {
			// So that what the encoder holds back comes out.
			for (int i = 0; i <= Film.AAC_LEAD / FRAME + 1; ++i) {
				Arrays.fill(block, 2 * filled, block.length, 0f);
				feed(FRAME);
				filled = 0;
			}
			feed(0);
			while (!done) {
				await();
				drain(WAIT_MICROS);
			}
			muxer.stop();
			// Android 6 does not say that the storage was full.
			if (file.length() < written || !Film.plays(file)) {
				throw new IOException("not whole");
			}
			if (file.length() > FileKind.SOUND_MOST) {
				throw new IOException("too large");
			}
		}

		@Override
		public void close() {
			if (codec != null) {
				codec.release();
			}
			try {
				muxer.release();
			} catch (IllegalStateException e) {
				// It has no frame: the file goes.
			}
		}
	}
}
