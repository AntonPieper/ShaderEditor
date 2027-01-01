package de.markusfisch.android.shadereditor.opengl;

import android.annotation.SuppressLint;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Size;
import android.view.Surface;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.camera.camera2.interop.Camera2Interop;
import androidx.camera.camera2.interop.ExperimentalCamera2Interop;
import androidx.camera.core.Preview;
import androidx.camera.core.SurfaceRequest;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * A second surface of the camera, an encoder's, and what came out of it: in
 * memory alone, as it shows a room. Once.
 */
@SuppressLint("RestrictedApi")
final class CameraTrack {
	static final String AVC = MediaFormat.MIMETYPE_VIDEO_AVC;

	record Sample(long micros, boolean key, byte[] data) {
	}

	interface Taker {
		// The texture has the picture of micros, and says it is of nanos.
		// False to end.
		boolean take(long micros, long nanos);
	}

	final Preview preview;
	// Guarded by this.
	private final List<Sample> samples = new ArrayList<>();
	private final List<Long> captured = new ArrayList<>();
	private int lost;
	private Throwable failure;

	volatile Size size;
	// Camera for a stream of its own; else CameraX copies one stream.
	volatile String by;
	volatile MediaFormat format;
	volatile String name;
	private final HandlerThread thread = new HandlerThread("CameraTrack");
	private final CountDownLatch first = new CountDownLatch(1);
	private final CountDownLatch ended = new CountDownLatch(1);
	private final CountDownLatch let = new CountDownLatch(1);
	private volatile MediaCodec codec;

	@OptIn(markerClass = ExperimentalCamera2Interop.class)
	CameraTrack(@NonNull Size wanted) {
		thread.start();
		var builder = new Preview.Builder().setTargetResolution(wanted);
		new Camera2Interop.Extender<>(builder).setSessionCaptureCallback(
				new CameraCaptureSession.CaptureCallback() {
			@Override
			public void onCaptureCompleted(
					@NonNull CameraCaptureSession session,
					@NonNull CaptureRequest request,
					@NonNull TotalCaptureResult result) {
				Long at = result.get(CaptureResult.SENSOR_TIMESTAMP);
				synchronized (CameraTrack.this) {
					if (at != null) {
						captured.add(at);
					}
				}
			}

			@Override
			public void onCaptureBufferLost(
					@NonNull CameraCaptureSession session,
					@NonNull CaptureRequest request, @NonNull Surface target,
					long frameNumber) {
				synchronized (CameraTrack.this) {
					++lost;
				}
			}
		});
		preview = builder.build();
	}

	// Main thread, as CameraX asks for.
	void listen() {
		preview.setSurfaceProvider(Runnable::run, this::provide);
	}

	private void provide(@NonNull SurfaceRequest request) {
		if (codec != null) {
			// The session was made anew: what came until then is enough.
			fail(new IllegalStateException("a second surface was asked for"));
			request.willNotProvideSurface();
			return;
		}
		size = request.getResolution();
		by = request.getCamera().getClass().getSimpleName();
		Surface surface;
		try {
			codec = MediaCodec.createEncoderByType(AVC);
			surface = open(codec, size);
		} catch (IOException | RuntimeException e) {
			fail(e);
			let.countDown();
			request.willNotProvideSurface();
			return;
		}
		request.provideSurface(surface, Runnable::run, result -> {
			surface.release();
			let.countDown();
		});
	}

	private Surface open(@NonNull MediaCodec codec, @NonNull Size size) {
		name = codec.getName();
		var wanted = MediaFormat.createVideoFormat(AVC, size.getWidth(),
				size.getHeight());
		wanted.setInteger(MediaFormat.KEY_COLOR_FORMAT,
				MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
		// A third of a bit a pixel: 20 Mbit a second at 1080p.
		wanted.setInteger(MediaFormat.KEY_BIT_RATE,
				size.getWidth() * size.getHeight() * 10);
		wanted.setInteger(MediaFormat.KEY_FRAME_RATE, 30);
		wanted.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
		codec.setCallback(new MediaCodec.Callback() {
			@Override
			public void onInputBufferAvailable(@NonNull MediaCodec codec,
					int index) {
			}

			@Override
			public void onOutputBufferAvailable(@NonNull MediaCodec codec,
					int index, @NonNull MediaCodec.BufferInfo info) {
				var bytes = codec.getOutputBuffer(index);
				if (info.size > 0 && bytes != null && (info.flags &
						MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
					var data = new byte[info.size];
					bytes.position(info.offset);
					bytes.get(data);
					synchronized (CameraTrack.this) {
						samples.add(new Sample(info.presentationTimeUs,
								(info.flags & MediaCodec
										.BUFFER_FLAG_KEY_FRAME) != 0, data));
					}
					first.countDown();
				}
				codec.releaseOutputBuffer(index, false);
				if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
					ended.countDown();
				}
			}

			@Override
			public void onError(@NonNull MediaCodec codec,
					@NonNull MediaCodec.CodecException e) {
				fail(e);
			}

			@Override
			public void onOutputFormatChanged(@NonNull MediaCodec codec,
					@NonNull MediaFormat its) {
				format = its;
			}
		}, new Handler(thread.getLooper()));
		codec.configure(wanted, null, null,
				MediaCodec.CONFIGURE_FLAG_ENCODE);
		var surface = codec.createInputSurface();
		codec.start();
		return surface;
	}

	private synchronized void fail(@NonNull Throwable e) {
		failure = failure == null ? e : failure;
		first.countDown();
		ended.countDown();
	}

	synchronized List<Sample> samples() {
		return new ArrayList<>(samples);
	}

	synchronized List<Long> captured() {
		return new ArrayList<>(captured);
	}

	synchronized int lost() {
		return lost;
	}

	synchronized void check() {
		if (failure != null) {
			throw new IllegalStateException("second stream", failure);
		}
	}

	void awaitFirst() throws InterruptedException {
		if (!first.await(8, TimeUnit.SECONDS)) {
			throw new IllegalStateException(
					"no encoded picture within 8 s, size " + size);
		}
		check();
	}

	// Once its use case is unbound.
	void close() throws InterruptedException {
		if (codec != null) {
			// Until the camera has let go of the surface.
			let.await(4, TimeUnit.SECONDS);
			try {
				codec.signalEndOfInputStream();
				ended.await(3, TimeUnit.SECONDS);
			} catch (IllegalStateException e) {
				// It failed before.
			}
			codec.release();
		}
		thread.quitSafely();
	}

	// How many captured pictures between the first and last encoded are not
	// among those, by time.
	static int missing(@NonNull List<Long> captured, @NonNull long[] encoded) {
		long offset = offset(captured, encoded);
		int missing = 0;
		for (long at : captured) {
			long its = at + offset;
			if (its > encoded[0] + 8000000 &&
					its < encoded[encoded.length - 1] - 8000000 && Math.abs(
					encoded[nearest(encoded, its)] - its) > 8000000) {
				++missing;
			}
		}
		return missing;
	}

	static long[] nanos(@NonNull List<Sample> samples) {
		return samples.stream().mapToLong(s -> s.micros * 1000).sorted()
				.toArray();
	}

	static int nearest(@NonNull long[] sorted, long value) {
		int at = Arrays.binarySearch(sorted, value);
		if (at >= 0) {
			return at;
		}
		int after = Math.min(-at - 1, sorted.length - 1);
		int before = Math.max(0, after - 1);
		return value - sorted[before] <= sorted[after] - value ? before
				: after;
	}

	// What to add to times of the camera for those of the encoder: nothing,
	// or what the phone slept since its start, as the one counts that and
	// the other may not.
	static long offset(@NonNull List<Long> from, @NonNull long[] to) {
		long slept = SystemClock.elapsedRealtimeNanos() - System.nanoTime();
		long best = 0;
		double least = Double.MAX_VALUE;
		for (long offset : new long[]{0, slept, -slept}) {
			double away = away(from, to, offset)[0];
			if (away < least) {
				least = away;
				best = offset;
			}
		}
		return best;
	}

	// Median and most, in ms, from each to the nearest.
	static double[] away(@NonNull List<Long> from, @NonNull long[] to,
			long offset) {
		var all = from.stream().mapToDouble(at -> Math.abs(
				to[nearest(to, at + offset)] - at - offset) / 1e6).sorted()
				.toArray();
		return new double[]{all[all.length / 2], all[all.length - 1]};
	}

	/**
	 * Decodes samples to an external texture, one picture after another. On
	 * a thread with a context.
	 */
	static final class Decoder implements AutoCloseable {
		private final HandlerThread thread = new HandlerThread("Decoded");
		private final Semaphore came = new Semaphore(0);
		private final SurfaceTexture texture;
		private final Surface surface;
		private final MediaCodec codec;
		private final List<Sample> samples;
		private boolean used;

		Decoder(@NonNull MediaFormat its, @NonNull Size size, int id,
				@NonNull List<Sample> samples) throws IOException {
			this.samples = samples;
			thread.start();
			texture = new SurfaceTexture(id);
			texture.setOnFrameAvailableListener(t -> came.release(),
					new Handler(thread.getLooper()));
			surface = new Surface(texture);
			codec = MediaCodec.createDecoderByType(AVC);
			// As an extractor gives it: size, parameter sets, colours.
			var format = MediaFormat.createVideoFormat(AVC, size.getWidth(),
					size.getHeight());
			for (var key : List.of("csd-0", "csd-1")) {
				format.setByteBuffer(key, its.getByteBuffer(key).duplicate());
			}
			for (var key : List.of(MediaFormat.KEY_COLOR_STANDARD,
					MediaFormat.KEY_COLOR_RANGE,
					MediaFormat.KEY_COLOR_TRANSFER)) {
				if (its.containsKey(key)) {
					format.setInteger(key, its.getInteger(key));
				}
			}
			codec.configure(format, surface, null, 0);
			codec.start();
		}

		// From sample number from on, a key frame; shows those from micros
		// on. Returns how many were given out.
		int run(int from, long micros, @NonNull Taker taker)
				throws InterruptedException {
			if (used) {
				codec.flush();
			}
			used = true;
			var info = new MediaCodec.BufferInfo();
			int next = from;
			int out = 0;
			boolean goes = true;
			long until = System.nanoTime() + 20000000000L;
			while (goes) {
				if (System.nanoTime() > until) {
					throw new IllegalStateException("decoder hangs after " +
							out);
				}
				int in = next <= samples.size() ? codec.dequeueInputBuffer(0)
						: -1;
				if (in >= 0) {
					if (next == samples.size()) {
						codec.queueInputBuffer(in, 0, 0, 0,
								MediaCodec.BUFFER_FLAG_END_OF_STREAM);
					} else {
						var sample = samples.get(next);
						codec.getInputBuffer(in).put(sample.data);
						codec.queueInputBuffer(in, 0, sample.data.length,
								sample.micros, 0);
					}
					++next;
				}
				int index = codec.dequeueOutputBuffer(info, 5000);
				if (index < 0) {
					continue;
				}
				long at = info.presentationTimeUs;
				boolean shows = info.size > 0 && at >= micros;
				boolean last = (info.flags &
						MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
				codec.releaseOutputBuffer(index, shows);
				if (shows) {
					if (!came.tryAcquire(2, TimeUnit.SECONDS)) {
						throw new IllegalStateException(
								"decoded picture did not come, after " + out);
					}
					texture.updateTexImage();
					++out;
					goes = taker.take(at, texture.getTimestamp());
				}
				goes &= !last;
			}
			return out;
		}

		@Override
		public void close() {
			codec.release();
			surface.release();
			texture.release();
			thread.quitSafely();
		}
	}
}
