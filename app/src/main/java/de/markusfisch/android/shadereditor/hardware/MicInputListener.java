package de.markusfisch.android.shadereditor.hardware;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import java.util.concurrent.CountDownLatch;

// The microphone: reads of BLOCK samples into a ring, while somebody
// wants them. It opens and ends on a thread of its own, so a frame never
// waits for it, and opens again whenever register() says it may work.
public class MicInputListener extends AbstractListener {
	public static final int BLOCK = 256;
	// A shader reads the newest of them.
	public static final int SAMPLES = 2048;
	private static final int RING = 4096;

	// One open microphone.
	public interface Recorder {
		// Blocks until count samples are in block; negative if it failed.
		int read(@NonNull short[] block, int count);

		// Stops and releases it.
		void stop();
	}

	public interface Opener {
		boolean allowed();

		// Null when another app records, or it does not open.
		@Nullable
		Recorder open();

		int rate();

		// How many of the newest samples micAmplitude is the mean of.
		int window();

		// False where the phone has no such source: nothing is asked then.
		default boolean supported() {
			return true;
		}

		// Whether read() gives count pairs of left and right.
		default boolean pairs() {
			return false;
		}
	}

	private final Opener opener;
	// The microphone that has the right of way, or null.
	@Nullable
	private final MicInputListener first;
	private final SoundRing ring;
	private final float[] amplitude = new float[1];
	// Written under this; volatile so that isRecording() may read the one
	// reference without it, and what it then reads is volatile too.
	private volatile Reading reading;
	private volatile boolean failed;
	private boolean resting;
	private boolean ended;

	// The device's microphone.
	@NonNull
	public static Opener device(@NonNull Context context) {
		return new Device(context);
	}

	public MicInputListener(@NonNull Opener opener) {
		this(opener, null);
	}

	// Beside first, it opens only while first records: which of the two
	// gets the microphone never depends on which thread was quicker.
	public MicInputListener(@NonNull Opener opener,
			@Nullable MicInputListener first) {
		// It is no sensor: nothing registers with a registry.
		super(null, 1);
		this.opener = opener;
		this.first = first;
		ring = new SoundRing(RING, opener.window());
	}

	@NonNull
	public SoundRing ring() {
		return ring;
	}

	// Samples a second.
	public int rate() {
		return opener.rate();
	}

	// Starts reading, unless it does or rests; again when a read ended
	// because the device failed. Any thread. False while it cannot: no
	// permission, or after end().
	public synchronized boolean register() {
		if (ended || !opener.allowed()) {
			return false;
		}
		if (!resting && (reading == null || !reading.on)) {
			failed = false;
			reading = new Reading(reading);
			reading.start();
		}
		return true;
	}

	// Any thread.
	public boolean isAllowed() {
		return opener.allowed();
	}

	// Rests: the microphone is released, the samples stay.
	@Override
	public synchronized void unregister() {
		resting = true;
		if (reading != null) {
			reading.on = false;
		}
	}

	@Override
	public boolean resume() {
		synchronized (this) {
			resting = false;
		}
		return register();
	}

	// For good.
	public synchronized void end() {
		ended = true;
		unregister();
	}

	// The thread of the newest read, which may have ended.
	@Nullable
	synchronized Thread reader() {
		return reading;
	}

	// Whether the newest try to open it got nothing, or its read failed.
	public boolean failedToOpen() {
		return failed;
	}

	public boolean isRecording() {
		var current = reading;
		return current != null && current.recording;
	}

	// Whether it records, once its newest try to open has ended.
	private boolean awaitRecording() throws InterruptedException {
		Reading current;
		synchronized (this) {
			current = reading;
		}
		if (current == null) {
			return false;
		}
		current.tried.await();
		return current.recording;
	}

	private final class Reading extends Thread {
		// Down once it opened or gave up.
		final CountDownLatch tried = new CountDownLatch(1);
		// Let go of once joined, or every rest would keep the thread
		// before it, and that the one before.
		private Thread before;
		volatile boolean on = true;
		volatile boolean recording;

		Reading(@Nullable Thread before) {
			super("microphone");
			setDaemon(true);
			this.before = before;
		}

		@Override
		public void run() {
			Recorder recorder;
			try {
				recorder = open();
				recording = recorder != null && on;
			} finally {
				tried.countDown();
			}
			if (recorder == null) {
				on = false;
				return;
			}
			boolean pairs = opener.pairs();
			var block = new short[pairs ? BLOCK * 2 : BLOCK];
			while (on) {
				int read = recorder.read(block, BLOCK);
				if (read < 0) {
					failed = on;
					break;
				}
				if (read > 0 && on) {
					if (pairs) {
						ring.appendPairs(block, read);
					} else {
						amplitude[0] = ring.append(block, read);
					}
					publish(amplitude);
				}
			}
			on = false;
			recording = false;
			recorder.stop();
		}

		// Null where it rests meanwhile, or nothing opens; then it failed.
		@Nullable
		private Recorder open() {
			try {
				if (before != null) {
					// One writer at a time.
					before.join();
					before = null;
				}
				if (first != null && !first.awaitRecording()) {
					failed = on;
					return null;
				}
			} catch (InterruptedException e) {
				return null;
			}
			var recorder = on ? opener.open() : null;
			failed = on && recorder == null;
			return recorder;
		}
	}

	// Whether it records now; where not, it is released.
	static boolean start(@NonNull AudioRecord audio) {
		if (audio.getState() == AudioRecord.STATE_INITIALIZED) {
			try {
				audio.startRecording();
			} catch (IllegalStateException e) {
				// Another app may record; the state below says so.
			}
		}
		if (audio.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
			audio.release();
			return false;
		}
		return true;
	}

	private static final class Device implements Opener {
		private final Context context;
		private final int rate;
		private final int bufferSize;

		Device(Context context) {
			this.context = context;
			rate = Loudspeaker.rate(context);
			bufferSize = AudioRecord.getMinBufferSize(rate,
					AudioFormat.CHANNEL_IN_MONO,
					AudioFormat.ENCODING_PCM_16BIT);
		}

		@Override
		public boolean allowed() {
			return bufferSize > 0 && granted();
		}

		private boolean granted() {
			return ContextCompat.checkSelfPermission(context,
					Manifest.permission.RECORD_AUDIO)
					== PackageManager.PERMISSION_GRANTED;
		}

		@Nullable
		@Override
		public Recorder open() {
			// Also here: the permission may have been taken since allowed().
			if (ContextCompat.checkSelfPermission(context,
					Manifest.permission.RECORD_AUDIO)
					!= PackageManager.PERMISSION_GRANTED) {
				return null;
			}
			var audio = new AudioRecord(MediaRecorder.AudioSource.MIC, rate,
					AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
					bufferSize);
			if (!start(audio)) {
				return null;
			}
			return new Recorder() {
				@Override
				public int read(@NonNull short[] block, int count) {
					return audio.read(block, 0, count);
				}

				@Override
				public void stop() {
					audio.stop();
					audio.release();
				}
			};
		}

		@Override
		public int rate() {
			return rate;
		}

		@Override
		public int window() {
			return Math.max(BLOCK, bufferSize / 2);
		}
	}
}
