package de.markusfisch.android.shadereditor.hardware;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.audiofx.Visualizer;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

// What the phone plays, as the samples of a microphone: Android's
// Visualizer on the output mix, all apps together and this one too, mono,
// 8 bits, at the level it is played. Nothing of it is kept or sent.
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
		var tap = tap(Visualizer.SCALING_MODE_AS_PLAYED);
		return tap == null ? null : recorder(tap, System::nanoTime);
	}

	@Override
	public int rate() {
		return rate;
	}

	@Override
	public int window() {
		return MicInputListener.BLOCK;
	}

	// scaling only holds where no other capture of this app is open.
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
				visualizer.setScalingMode(scaling);
				visualizer.setEnabled(true);
			}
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

				@Override
				public boolean capture(@NonNull byte[] window) {
					try {
						return visualizer.getWaveForm(window)
								== Visualizer.SUCCESS;
					} catch (IllegalStateException e) {
						return false;
					}
				}

				// Not disabled first: another capture of this app may
				// hold the same effect.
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

	// Gives the samples each window adds, at most count at a time.
	@NonNull
	static MicInputListener.Recorder recorder(@NonNull Tap tap,
			@NonNull Clock clock) {
		var window = new byte[tap.size()];
		var join = new CaptureJoin(window.length);
		return new MicInputListener.Recorder() {
			private long last = clock.nanoTime();
			// Where the samples not given out yet begin.
			private int next = window.length;

			@Override
			public int read(@NonNull short[] block, int count) {
				if (next == window.length) {
					try {
						Thread.sleep(POLL_MILLIS);
					} catch (InterruptedException e) {
						return -1;
					}
					if (!tap.capture(window)) {
						return -1;
					}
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

			@Override
			public void stop() {
				tap.release();
			}
		};
	}
}
