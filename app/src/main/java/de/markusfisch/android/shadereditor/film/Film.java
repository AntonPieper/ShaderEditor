package de.markusfisch.android.shadereditor.film;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.Surface;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CountDownLatch;

import de.markusfisch.android.shadereditor.hardware.SoundPlayer;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.project.Sharing;

/**
 * Records what a view shows and what its sound gives the loudspeaker as an
 * MP4 file, while both go on. A frame is copied from the screen to the
 * encoder's surface, and the next waits where the encoder does not follow.
 * Encoders and file belong to a thread of its own.
 */
public class Film implements ShaderEngine.FrameTaker, SoundPlayer.Tap {
	/** Told on the main thread. */
	public interface Listener {
		/** The first frame is in it. */
		void onBegun();

		/**
		 * It is over: the film, or null and why there is none.
		 */
		void onEnded(@Nullable File film, @Nullable Problem problem);
	}

	/** Why there is no film. */
	public enum Problem {
		FAILED,
		/** The storage is full. */
		SPACE,
		/** It was under a second. */
		SHORT,
		// Of an ExactFilm: it reads the camera, the context was lost, or
		// the shader or its sound does not run.
		CAMERA,
		CONTEXT,
		SHADER
	}

	public static final long LONGEST = FilmTimes.LONGEST;
	private static final String AVC = MediaFormat.MIMETYPE_VIDEO_AVC;
	private static final String AAC = MediaFormat.MIMETYPE_AUDIO_AAC;
	private static final int SOUND_BITS = 192000;
	// The pairs before the first that AAC gives back first: one block that
	// the first overlaps with, and one the encoder looks ahead.
	static final int AAC_LEAD = 2 * 1024;
	private static final int TAIL_MILLIS = 100;
	// An encoder counts frames until its next key frame, and a slow shader
	// has few: after so many microseconds one is asked for.
	private static final long KEYS = 1100000;
	// What is left for the end of the file, and for everybody else.
	static final long SPACE = 32L << 20;

	// From open() until the file is written. The view lets go of a film that
	// ends, and Android's codecs know their callback only weakly: without
	// this a garbage collection takes encoders and file from under who
	// still writes, which ends the process (seen on Android 16).
	private static final Set<Film> MAKING =
			Collections.synchronizedSet(new HashSet<>());

	private final FilmSize size;
	private final String encoder;
	private final Context context;
	private final String name;
	// Of the sound, 0 for a film without.
	private final int rate;
	private final int fps;
	// How long one is that is drawn picture by picture; 0 for the screen's.
	private final long whole;
	private final Runnable end;
	private final Listener listener;
	// Before open(): the film of the screen whose sound this has too, as it is
	// there, and what of its picture is without gaps; else that is drawn.
	@Nullable
	File recorded;
	@Nullable
	Recording.Gaps gaps;
	private final Handler main = new Handler(Looper.getMainLooper());
	private final HandlerThread thread = new HandlerThread("Film");
	private final Handler handler;

	// GL thread.
	private final FilmTimes times = new FilmTimes();
	@Nullable
	private FilmSurface surface;
	private boolean ending;
	private volatile long begun;

	// The film's thread, as below.
	private FilmFolder folder;
	private Track video;
	@Nullable
	private Track audio;
	@Nullable
	private FilmSound sound;
	private MediaMuxer muxer;
	private Surface input;
	private boolean muxing;
	private volatile boolean over;
	// What of the recorded one is taken as it is. Each stretch that is drawn
	// between has an encoder of its own, so that it begins with a key frame;
	// the one before all only says what its parameters are.
	@Nullable
	private volatile Recording recording;
	private boolean probes;
	private boolean parts;
	// What the GL thread waits for.
	private volatile CountDownLatch turn = new CountDownLatch(0);
	// The time of the last key frame, in microseconds.
	private long key;
	// Given up, for the reason in why, or as somebody ended it.
	private boolean givenUp;
	@Nullable
	private Problem why;
	private long lasts;
	// The time of the last frame in the file, in microseconds.
	private long written;
	private final ArrayDeque<short[]> pairs = new ArrayDeque<>();
	private int pairsFrom;
	private long pairsGiven;
	private boolean soundEnds;
	private final ArrayDeque<Integer> free = new ArrayDeque<>();

	private record Sample(@NonNull ByteBuffer bytes,
			@NonNull MediaCodec.BufferInfo info) {
	}

	private static final class Track {
		private final MediaCodec codec;
		private int index = -1;
		private boolean done;
		// Until the file knows of both tracks.
		private final ArrayDeque<Sample> early = new ArrayDeque<>();

		private Track(MediaCodec codec) {
			this.codec = codec;
		}
	}

	@VisibleForTesting
	Film(@NonNull FilmSize size, @NonNull String encoder, int rate, int fps,
			long whole, @NonNull Context context, @NonNull String name,
			@NonNull Runnable end, @NonNull Listener listener) {
		this.fps = fps;
		this.whole = whole;
		this.size = size;
		this.encoder = encoder;
		this.rate = rate;
		this.context = context.getApplicationContext();
		this.name = name;
		this.end = end;
		this.listener = listener;
		thread.start();
		// Here, as the sound comes as soon as anybody has the film.
		handler = new Handler(thread.getLooper());
	}

	/** Whether the device has an encoder for a picture of this size. */
	public static boolean isPossible(int width, int height) {
		return encoder(width, height) != null;
	}

	/**
	 * A film of a picture of width x height, called name; null where the device has no encoder for it.
	 *
	 * @param rate of its sound, 0 for none
	 * @param end  run on any thread when it is to end by itself
	 */
	@Nullable
	public static Film of(int width, int height, int rate,
			@NonNull Context context, @NonNull String name,
			@NonNull Runnable end, @NonNull Listener listener) {
		return of(width, height, rate, FilmTimes.FPS, 0, context, name, end,
				listener);
	}

	// Of pictures that picture() is given, fps a second, whole nanoseconds
	// long.
	@Nullable
	static Film of(int width, int height, int rate, int fps, long whole,
			@NonNull Context context, @NonNull String name,
			@NonNull Runnable end, @NonNull Listener listener) {
		var encoder = encoder(width, height);
		return encoder != null
				? new Film(encoder.size, encoder.name, rate, fps, whole,
						context, name, end, listener)
				: null;
	}

	private record Encoder(@NonNull String name, @NonNull FilmSize size) {
	}

	@Nullable
	private static Encoder encoder(int width, int height) {
		for (var info : new MediaCodecList(MediaCodecList.REGULAR_CODECS)
				.getCodecInfos()) {
			FilmSize size = info.isEncoder() ? sizeFor(info, width, height)
					: null;
			if (size != null) {
				return new Encoder(info.getName(), size);
			}
		}
		return null;
	}

	@Nullable
	private static FilmSize sizeFor(@NonNull MediaCodecInfo info, int width,
			int height) {
		for (var type : info.getSupportedTypes()) {
			if (!type.equalsIgnoreCase(AVC)) {
				continue;
			}
			var takes = info.getCapabilitiesForType(type)
					.getVideoCapabilities();
			return FilmSize.of(width, height, new FilmSize.Encoder() {
				@Override
				public int stepX() {
					return Math.max(2, takes.getWidthAlignment());
				}

				@Override
				public int stepY() {
					return Math.max(2, takes.getHeightAlignment());
				}

				@Override
				public boolean takes(int width, int height) {
					return takes.isSizeSupported(width, height);
				}
			});
		}
		return null;
	}

	/** Main thread. Opens the encoders, then runs opened on any thread. */
	public void open(@NonNull Runnable opened) {
		MAKING.add(this);
		handler.post(() -> {
			try {
				openEncoders();
			} catch (IOException | RuntimeException e) {
				finish(true);
				return;
			}
			opened.run();
		});
	}

	// The film's thread, for all that touches encoders and file: any call
	// throws once an encoder failed, also before it said so.
	private void guarded(@NonNull Runnable step) {
		if (over) {
			return;
		}
		try {
			step.run();
		} catch (RuntimeException e) {
			finish(true);
		}
	}

	private void post(@NonNull Runnable step) {
		handler.post(() -> guarded(step));
	}

	private void openEncoders() throws IOException {
		long time = System.currentTimeMillis();
		Sharing.sweep(FilmFolder.films(context.getFilesDir()), time);
		folder = FilmFolder.in(context.getFilesDir(), name + ".mp4",
				time);
		folder.making().getParentFile().mkdirs();
		if (space() < 2 * SPACE) {
			throw new IOException("no space");
		}
		muxer = new MediaMuxer(folder.making().getPath(),
				MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
		if (rate > 0) {
			audio = new Track(MediaCodec.createEncoderByType(AAC));
			sound = new FilmSound(rate, given -> {
				pairs.add(given);
				feed();
			});
			var format = MediaFormat.createAudioFormat(AAC, rate, 2);
			format.setInteger(MediaFormat.KEY_BIT_RATE, SOUND_BITS);
			format.setInteger(MediaFormat.KEY_AAC_PROFILE,
					MediaCodecInfo.CodecProfileLevel.AACObjectLC);
			start(audio, format);
		}
		if (recorded != null && gaps != null) {
			recording = Recording.of(recorded, gaps);
		}
		probes = recording != null;
		openVideo();
	}

	private void openVideo() throws IOException {
		// As the one of the screen, where they are joined.
		int fps = recording != null ? FilmTimes.FPS : this.fps;
		int index = video != null ? video.index : -1;
		video = new Track(MediaCodec.createByCodecName(encoder));
		var format = MediaFormat.createVideoFormat(AVC, size.width(),
				size.height());
		format.setInteger(MediaFormat.KEY_COLOR_FORMAT,
				MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
		// A tenth of a bit a pixel.
		format.setInteger(MediaFormat.KEY_BIT_RATE,
				size.width() * size.height() / 10 * fps);
		format.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
		format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
			// Else a player guesses which RGB it was.
			format.setInteger(MediaFormat.KEY_COLOR_STANDARD,
					MediaFormat.COLOR_STANDARD_BT709);
			format.setInteger(MediaFormat.KEY_COLOR_RANGE,
					MediaFormat.COLOR_RANGE_LIMITED);
			format.setInteger(MediaFormat.KEY_COLOR_TRANSFER,
					MediaFormat.COLOR_TRANSFER_SDR_VIDEO);
		}
		video.index = index;
		start(video, format);
	}

	private void start(@NonNull Track track, @NonNull MediaFormat format) {
		track.codec.setCallback(new Callback(track), handler);
		track.codec.configure(format, null, null,
				MediaCodec.CONFIGURE_FLAG_ENCODE);
		if (track == video) {
			input = track.codec.createInputSurface();
		}
		track.codec.start();
	}

	/**
	 * GL thread, once open. Whether frames can be copied: not after its end,
	 * which may come while the encoders open.
	 */
	public boolean begin() {
		if (ending) {
			return false;
		}
		surface = FilmSurface.open(input, size);
		if (surface == null) {
			post(() -> finish(true));
		}
		return surface != null;
	}

	@Override
	public boolean frame(long nanos, long soundPlace) {
		if (surface == null || ending) {
			return true;
		}
		if (times.isOver(nanos)) {
			end.run();
			return true;
		}
		boolean first = !times.hasBegun();
		long at = times.frame(nanos);
		if (at == FilmTimes.SKIPPED) {
			return false;
		}
		if (!copy(at)) {
			giveUp();
			return true;
		}
		post(() -> place(at, soundPlace));
		if (first) {
			begun = times.start();
			main.post(listener::onBegun);
		}
		return true;
	}

	private boolean copy(long at) {
		try {
			return surface.copy(at);
		} catch (InterruptedException e) {
			// The thread is to end, and the film with it.
			Thread.currentThread().interrupt();
			return false;
		}
	}

	// The encoder takes nothing and did not say that it failed. What it gave
	// is the film. Its release frees the thread that waits for it.
	private void giveUp() {
		ending = true;
		surface.close(true, () -> {
		});
		surface = null;
		post(() -> finish(true));
	}

	/**
	 * Any thread, once begun. How far the film is at a time as frame() is
	 * told: one whose picture rests gets no frame, and is to be ended by who
	 * shows this once it is LONGEST.
	 */
	public long lengthAt(long nanos) {
		return nanos - begun;
	}

	// GL thread. What was drawn is what is shown nanos into the film; waits
	// for the encoder. False where it is over.
	boolean picture(long nanos) throws InterruptedException {
		if (ending || over) {
			return false;
		}
		if (nanos == 0) {
			main.post(listener::onBegun);
			if (recording != null) {
				copyAll(0);
				part();
			}
		}
		if (has(nanos)) {
			if (surface != null) {
				part();
			}
			return !over;
		}
		if (surface == null && !goOn(nanos)) {
			return false;
		}
		return copyAll(nanos);
	}

	// However long the encoder takes; false where it is over.
	private boolean copyAll(long nanos) throws InterruptedException {
		while (!over) {
			if (surface.copy(nanos)) {
				return true;
			}
		}
		return false;
	}

	// GL thread, after picture(0). Whether the picture at nanos is taken from
	// the recorded film.
	boolean has(long nanos) {
		var recording = this.recording;
		return !probes && recording != null && recording.holds(nanos);
	}

	// GL thread. Ends the encoder, and waits until all it has is written.
	private void part() throws InterruptedException {
		turn = new CountDownLatch(1);
		surface.close(true, () -> post(() -> {
			parts = true;
			video.codec.signalEndOfInputStream();
		}));
		surface = null;
		await();
	}

	// GL thread. What was recorded until nanos, then an encoder for what is
	// drawn from there on.
	private boolean goOn(long nanos) throws InterruptedException {
		turn = new CountDownLatch(1);
		post(() -> {
			takeUntil(nanos);
			try {
				openVideo();
			} catch (IOException e) {
				throw new IllegalStateException(e);
			}
			turn.countDown();
		});
		await();
		return !over && begin();
	}

	private void await() throws InterruptedException {
		// It may have ended before there was a turn to end.
		if (!over) {
			turn.await();
		}
	}

	private void takeUntil(long nanos) {
		if (recording != null) {
			recording.write(nanos, (bytes, info) -> {
				if (!over) {
					write(video, bytes, info);
				}
			});
		}
	}

	// The encoder of part() gave all it had.
	private void parted() {
		parts = false;
		probes = false;
		video.codec.release();
		input.release();
		turn.countDown();
	}

	// The thread of picture(), for good, its context gone. Whole, or nothing
	// of it is left, for the reason in why, or null where it was to end.
	void close(boolean all, @Nullable Problem why) {
		ending = true;
		// What ends it was recorded.
		boolean taken = surface == null;
		Runnable then = () -> post(() -> {
			if (all && taken) {
				lasts = whole;
				takeUntil(Long.MAX_VALUE);
				finish(false);
			} else if (all) {
				endStreams(whole);
			} else {
				givenUp = true;
				this.why = why;
				finish(true);
			}
		});
		if (surface == null) {
			then.run();
			return;
		}
		surface.close(false, then);
		surface = null;
	}

	private void place(long at, long soundPlace) {
		if (sound != null) {
			sound.frame(at, soundPlace);
		}
		// Once asked, Android 6's own encoder makes each a key frame.
		if (at / 1000 - key >= KEYS &&
				Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
			var now = new Bundle();
			now.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
			video.codec.setParameters(now);
			key = at / 1000;
		}
	}

	@Override
	public boolean wantsLast(long nanos) {
		return surface != null && !ending && times.wantsLast(nanos);
	}

	/**
	 * GL thread, for good. A picture that rests is in the film until now.
	 */
	public void end(long nanos) {
		if (ending) {
			return;
		}
		ending = true;
		if (surface == null) {
			post(() -> finish(false));
			return;
		}
		if (times.wantsLast(nanos)) {
			long last = times.end(nanos);
			// Twice: the file says of its last frame that it is shown as
			// long as the one before.
			if (!copy(last - FilmTimes.FRAME) || !copy(last)) {
				giveUp();
				return;
			}
		}
		close(true);
	}

	@Override
	public void lost() {
		if (surface != null && !ending) {
			ending = true;
			close(false);
			// The view lets go of it.
			end.run();
		}
	}

	private void close(boolean sameContext) {
		long lasts = times.last();
		surface.close(sameContext, () -> post(() -> endStreams(lasts)));
		surface = null;
	}

	private void endStreams(long lasts) {
		this.lasts = lasts;
		if (lasts < FilmTimes.SHORTEST) {
			finish(false);
			return;
		}
		video.codec.signalEndOfInputStream();
		if (sound != null) {
			// So that what the encoder holds back comes out.
			sound.end(lasts + TAIL_MILLIS * 1000000L);
			soundEnds = true;
			feed();
		}
	}

	@Override
	public void written(long place, @NonNull short[] pairs) {
		var block = new FilmSound.Block(place, pairs.clone());
		post(() -> {
			if (sound != null && !soundEnds && whole > 0) {
				// Each follows the one before.
				sound.put(block.pairs(), 0, block.pairs().length / 2);
			} else if (sound != null && !soundEnds) {
				sound.add(block);
			}
		});
	}

	// Gives the encoder of the sound what is there.
	private void feed() {
		while (audio != null && !free.isEmpty() &&
				(!pairs.isEmpty() || soundEnds)) {
			int index = free.poll();
			var buffer = audio.codec.getInputBuffer(index);
			if (buffer == null) {
				return;
			}
			long micros = pairsGiven * 1000000L / rate;
			var shorts = buffer.asShortBuffer();
			while (!pairs.isEmpty() && shorts.hasRemaining()) {
				var next = pairs.peek();
				int count = Math.min(shorts.remaining(),
						next.length - pairsFrom);
				shorts.put(next, pairsFrom, count);
				pairsFrom += count;
				if (pairsFrom == next.length) {
					pairs.poll();
					pairsFrom = 0;
				}
			}
			boolean last = soundEnds && pairs.isEmpty();
			pairsGiven += shorts.position() / 2;
			audio.codec.queueInputBuffer(index, 0, shorts.position() * 2,
					micros, last ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
			if (last) {
				free.clear();
				return;
			}
		}
	}

	private final class Callback extends MediaCodec.Callback {
		private final Track track;

		private Callback(Track track) {
			this.track = track;
		}

		@Override
		public void onInputBufferAvailable(@NonNull MediaCodec codec,
				int index) {
			guarded(() -> {
				if (track == audio) {
					free.add(index);
					feed();
				}
			});
		}

		@Override
		public void onOutputBufferAvailable(@NonNull MediaCodec codec,
				int index, @NonNull MediaCodec.BufferInfo info) {
			guarded(() -> {
				boolean config = (info.flags &
						MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0;
				var bytes = codec.getOutputBuffer(index);
				if (info.size > 0 && !config && bytes != null) {
					write(track, bytes, info);
				}
				codec.releaseOutputBuffer(index, false);
				if ((info.flags &
						MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
					track.done = true;
					if (parts) {
						parted();
					} else if (video.done && (audio == null || audio.done)) {
						finish(false);
					}
				}
			});
		}

		@Override
		public void onOutputFormatChanged(@NonNull MediaCodec codec,
				@NonNull MediaFormat format) {
			guarded(() -> begin(format));
		}

		// The file begins once it knows of both tracks.
		private void begin(@NonNull MediaFormat format) {
			if (recording != null && track == video &&
					!recording.fits(format)) {
				if (!probes) {
					throw new IllegalStateException("other parameters");
				}
				// Nothing is joined then: all is drawn.
				recording.release();
				recording = null;
			}
			if (track.index >= 0 || probes && recording == null) {
				return;
			}
			track.index = muxer.addTrack(format);
			if (video.index >= 0 && (audio == null || audio.index >= 0)) {
				startMuxer();
				muxing = true;
				drain(video);
				if (audio != null) {
					drain(audio);
				}
			}
		}

		@Override
		public void onError(@NonNull MediaCodec codec,
				@NonNull MediaCodec.CodecException e) {
			finish(true);
		}
	}

	private void startMuxer() {
		var from = new MediaExtractor();
		try {
			if (recorded != null) {
				from.setDataSource(recorded.getPath());
			}
			int to = -1;
			for (int i = 0; recorded != null && i < from.getTrackCount(); ++i) {
				var format = from.getTrackFormat(i);
				if (AAC.equals(format.getString(MediaFormat.KEY_MIME))) {
					from.selectTrack(i);
					to = muxer.addTrack(format);
				}
			}
			muxer.start();
			var bytes = ByteBuffer.allocate(1 << 16);
			var info = new MediaCodec.BufferInfo();
			for (int size; to >= 0 &&
					(size = from.readSampleData(bytes, 0)) >= 0; ) {
				info.set(0, size, from.getSampleTime(),
						MediaCodec.BUFFER_FLAG_KEY_FRAME);
				muxer.writeSampleData(to, bytes, info);
				from.advance();
			}
		} catch (IOException e) {
			throw new IllegalStateException(e);
		} finally {
			from.release();
		}
	}

	private void write(@NonNull Track track, @NonNull ByteBuffer bytes,
			@NonNull MediaCodec.BufferInfo info) {
		if (track == video && probes) {
			return;
		}
		if (track == audio) {
			// As the file has no word for the lead, that is not in it; nor
			// what is longer than the picture.
			info.presentationTimeUs -= AAC_LEAD * 1000000L / rate;
			if (info.presentationTimeUs < 0 ||
					soundEnds && info.presentationTimeUs > lasts / 1000) {
				return;
			}
		}
		if (muxing) {
			put(track, bytes, info);
			if (track == video && space() < SPACE) {
				// What ends by itself is whole; one drawn to be is not.
				if (whole > 0) {
					finish(true);
				} else {
					end.run();
				}
			}
			return;
		}
		var copy = ByteBuffer.allocate(info.size);
		copy.put(bytes);
		copy.flip();
		var its = new MediaCodec.BufferInfo();
		its.set(0, info.size, info.presentationTimeUs, info.flags);
		track.early.add(new Sample(copy, its));
	}

	private void put(@NonNull Track track, @NonNull ByteBuffer bytes,
			@NonNull MediaCodec.BufferInfo info) {
		muxer.writeSampleData(track.index, bytes, info);
		if (track == video) {
			written = info.presentationTimeUs;
			if ((info.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0) {
				key = Math.max(key, written);
			}
		}
	}

	private void drain(@NonNull Track track) {
		while (!track.early.isEmpty()) {
			var sample = track.early.poll();
			put(track, sample.bytes, sample.info);
		}
	}

	@VisibleForTesting
	long space() {
		return folder.making().getParentFile().getUsableSpace();
	}

	// Once. What an encoder that failed had given is a film too, but of one
	// that was to be whole.
	private void finish(boolean failed) {
		if (over) {
			return;
		}
		over = true;
		release(video);
		release(audio);
		if (recording != null) {
			recording.release();
		}
		if (input != null) {
			input.release();
		}
		boolean tooShort = !failed && lasts < FilmTimes.SHORTEST;
		boolean kept = endFile() && (whole > 0 ? !failed
				: !tooShort && written >= FilmTimes.SHORTEST / 1000) &&
				folder.keep();
		// Asked before what was written goes.
		var problem = kept ? null : givenUp ? why : tooShort ? Problem.SHORT
				: space() < 2 * SPACE ? Problem.SPACE : Problem.FAILED;
		if (!kept) {
			folder.remove();
		}
		main.post(() -> listener.onEnded(kept ? folder.film() : null,
				problem));
		// The view lets go of it.
		end.run();
		turn.countDown();
		thread.quitSafely();
		MAKING.remove(this);
	}

	// Whether that made a file that plays. Android 6 does not say that the
	// storage was full as it wrote the end, without which nothing plays it.
	private boolean endFile() {
		if (muxer == null) {
			return false;
		}
		try {
			// Ends it too.
			muxer.release();
		} catch (RuntimeException e) {
			return false;
		}
		return plays(folder.making());
	}

	static boolean plays(@NonNull File file) {
		var extractor = new MediaExtractor();
		try {
			extractor.setDataSource(file.getPath());
			return extractor.getTrackCount() > 0;
		} catch (IOException e) {
			return false;
		} finally {
			extractor.release();
		}
	}

	private static void release(@Nullable Track track) {
		if (track != null) {
			track.codec.release();
		}
	}
}
