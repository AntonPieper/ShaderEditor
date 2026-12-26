package de.markusfisch.android.shadereditor.hardware;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.audiofx.Visualizer;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.util.Supplier;

import java.util.Arrays;

// What the phone plays, as the samples of a microphone: Android's
// Visualizer on the output mix, all apps together and this one too, mono,
// 8 bits, at the level it is played. Nothing of it is kept or sent.
//
// Not SCALING_MODE_NORMALIZED, which keeps 8 bits at every volume: it scales
// each buffer of the mixer by a factor nobody is told, and
// MEASUREMENT_MODE_PEAK_RMS measures the last 25 buffers together, about
// half a second, so the level cannot be put back.
//
// It gives only its newest window of at most 1024 samples, about 20 ms,
// so it is asked twice as often and the windows are joined. Attaching it
// makes Android play music it had offloaded through its mixer instead,
// unless the phone's effect can follow it there, so it is released as soon
// as no shader reads it.
public final class PlaybackCapture implements MicInputListener.Opener {
	static final long POLL_MILLIS = 10;

	// An open capture of the output.
	public interface Tap {
		// Samples in a window, and samples a second of the mix.
		int size();

		int rate();

		// False if it failed. Unsigned 8 bit, silence is 128.
		boolean capture(@NonNull byte[] window);

		void release();
	}

	private final Context context;
	private final int rate;

	public PlaybackCapture(@NonNull Context context) {
		this.context = context;
		rate = Loudspeaker.rate(context);
	}

	@Override
	public boolean allowed() {
		return ContextCompat.checkSelfPermission(context,
				Manifest.permission.RECORD_AUDIO)
				== PackageManager.PERMISSION_GRANTED;
	}

	// Null on a device that has no such effect, or gives it to nobody.
	@Nullable
	@Override
	public MicInputListener.Recorder open() {
		return recorder(() -> tap(Visualizer.SCALING_MODE_AS_PLAYED),
				System::nanoTime);
	}

	@Override
	public int rate() {
		return rate;
	}

	@Override
	public int window() {
		return MicInputListener.BLOCK;
	}

	// All apps share the one effect of the output mix: its newest holder
	// controls it, scaling included, and is the only one that can read it.
	@Nullable
	public static Tap tap(int scaling) {
		Visualizer visualizer;
		try {
			visualizer = new Visualizer(0);
		} catch (RuntimeException e) {
			return null;
		}
		try {
			if (!visualizer.getEnabled()) {
				visualizer.setCaptureSize(Visualizer.getCaptureSizeRange()[1]);
				visualizer.setEnabled(true);
			}
			visualizer.setScalingMode(scaling);
			if (!visualizer.getEnabled()) {
				visualizer.release();
				return null;
			}
			int size = visualizer.getCaptureSize();
			// In millihertz.
			int mix = visualizer.getSamplingRate() / 1000;
			return new Tap() {
				@Override
				public int size() {
					return size;
				}

				@Override
				public int rate() {
					return mix;
				}

				// Silence while a newer holder has the effect.
				@Override
				public boolean capture(@NonNull byte[] window) {
					try {
						if (!visualizer.getEnabled()) {
							// The newer holder turned it off, which this
							// object does not know: on alone does nothing.
							visualizer.setEnabled(false);
							visualizer.setEnabled(true);
						}
						int status = visualizer.getWaveForm(window);
						if (status == Visualizer.ERROR_INVALID_OPERATION) {
							Arrays.fill(window, (byte) 128);
							return true;
						}
						return status == Visualizer.SUCCESS;
					} catch (IllegalStateException e) {
						return false;
					}
				}

				// Not disabled first: another holder may read it next.
				@Override
				public void release() {
					visualizer.release();
				}
			};
		} catch (RuntimeException e) {
			visualizer.release();
			return null;
		}
	}

	interface Clock {
		long nanoTime();
	}

	// Gives the samples each window adds, at most count at a time. A tap
	// that fails after it gave something, as when Android's audio service
	// starts again, is replaced. Null if there is none.
	@Nullable
	static MicInputListener.Recorder recorder(@NonNull Supplier<Tap> taps,
			@NonNull Clock clock) {
		var first = taps.get();
		return first == null ? null : new Joined(taps, first, clock);
	}

	private static final class Joined implements MicInputListener.Recorder {
		private final Supplier<Tap> taps;
		private final Clock clock;
		private Tap tap;
		private byte[] window;
		private CaptureJoin join;
		// Where the samples not given out yet begin.
		private int next;
		private long last;
		private boolean gave;

		Joined(Supplier<Tap> taps, Tap first, Clock clock) {
			this.taps = taps;
			this.clock = clock;
			use(first);
		}

		private void use(Tap tap) {
			this.tap = tap;
			window = new byte[tap.size()];
			join = new CaptureJoin(window.length);
			next = window.length;
			last = clock.nanoTime();
			gave = false;
		}

		@Override
		public int read(@NonNull short[] block, int count) {
			if (next == window.length) {
				try {
					Thread.sleep(POLL_MILLIS);
				} catch (InterruptedException e) {
					return -1;
				}
				if (!tap.capture(window)) {
					return replace() ? 0 : -1;
				}
				gave = true;
				long now = clock.nanoTime();
				int expected = (int) Math.min(window.length,
						(now - last) * tap.rate() / 1_000_000_000L);
				last = now;
				next = window.length - join.add(window, expected);
			}
			int n = Math.min(count, window.length - next);
			for (int i = 0; i < n; ++i) {
				block[i] = (short) (((window[next + i] & 0xff) - 128) << 8);
			}
			next += n;
			return n;
		}

		private boolean replace() {
			if (!gave) {
				return false;
			}
			tap.release();
			var other = taps.get();
			if (other == null) {
				return false;
			}
			use(other);
			return true;
		}

		@Override
		public void stop() {
			tap.release();
		}
	}
}
