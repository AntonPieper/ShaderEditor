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

import java.util.Arrays;

// The microphone: reads of BLOCK samples into a ring, while somebody
// wants them. It opens and ends on a thread of its own, so a frame never
// waits for it, and opens again whenever register() says it may work.
public class MicInputListener extends AbstractListener {
	public static final int BLOCK = 256;
	// A shader reads the newest of them.
	public static final int SAMPLES = 2048;
	private static final int RING = 4096;
	private static final long GAP = 250000000L;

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
	}

	private final Opener opener;
	private final SoundRing ring;
	private final float[] amplitude = new float[1];
	// Written under this; volatile so that isRecording() may read the one
	// reference without it, and what it then reads is volatile too.
	private volatile Reading reading;
	private volatile boolean failed;
	private boolean resting;
	private boolean ended;
	// It hears again what another heard, and opens nothing.
	private volatile boolean fed;
	@Nullable
	private volatile InputLog log;
	// Samples in the ring that are not in the log.
	private long skipped;
	// Of one that is fed: the most it has, and whether it has them by now.
	private volatile long most = Long.MAX_VALUE;
	private volatile boolean all;
	// When the last of the samples was heard.
	private long heardUntil;

	// The device's microphone.
	@NonNull
	public static Opener device(@NonNull Context context) {
		return new Device(context);
	}

	public MicInputListener(@NonNull Opener opener) {
		// It is no sensor: nothing registers with a registry.
		super(null, 1);
		this.opener = opener;
		ring = new SoundRing(RING, opener.window());
	}

	@NonNull
	public SoundRing ring() {
		return ring;
	}

	// As SoundRing.newest(), of those it may have.
	public long newest(@NonNull float[] target) {
		return ring.newest(target, most);
	}

	// How many one that is fed has where this one had total.
	public long fed(long total) {
		return total - skipped;
	}

	// Of one that is fed, before it hears more: most at most, and with all
	// so many, though some of them came late.
	public void hearUntil(long most, boolean all) {
		this.most = most;
		this.all = all;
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
		if (!fed && !resting && (reading == null || !reading.on)) {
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
		return fed || current != null && current.recording;
	}

	private void hear(@NonNull short[] block, int count) {
		amplitude[0] = ring.append(block, count);
		publish(amplitude);
	}

	// Each sample comes 1 / rate after the one before, though many arrive at
	// once; not so after a gap, as when another app had the microphone.
	private void writeDown(@NonNull short[] block, int count) {
		var log = this.log;
		if (log != null) {
			long now = log.now();
			heardUntil += count * 1000000000L / rate();
			heardUntil = now - heardUntil > GAP ? now
					: Math.min(now, heardUntil);
			log.add(key(0, 0), this, heardUntil, Arrays.copyOf(block, count));
		}
	}

	// The samples, of which the amplitude is made again.
	@Override
	public void writeDown(@Nullable InputLog log) {
		synchronized (ring) {
			if (log != null && log != this.log) {
				var newest = new float[SAMPLES];
				skipped = ring.newest(newest) - SAMPLES;
				var samples = new short[SAMPLES];
				for (int i = 0; i < SAMPLES; ++i) {
					samples[i] = (short) (newest[i] * 32768);
				}
				log.begin(key(0, 0), this, samples);
			}
			this.log = log;
		}
	}

	@Override
	boolean hearAgain(@NonNull Object said, boolean came) {
		fed = true;
		boolean hears = (came || all) && ring.written() < most;
		if (hears) {
			hear((short[]) said, ((short[]) said).length);
		}
		return hears;
	}

	// The microphone, or what the phone plays.
	@NonNull
	@Override
	public Object key(int type, int period) {
		return opener.getClass();
	}

	private final class Reading extends Thread {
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
			try {
				if (before != null) {
					// One writer at a time.
					before.join();
					before = null;
				}
			} catch (InterruptedException e) {
				return;
			}
			var recorder = on ? opener.open() : null;
			failed = on && recorder == null;
			if (recorder == null) {
				on = false;
				return;
			}
			var block = new short[BLOCK];
			recording = on;
			while (on) {
				int read = recorder.read(block, BLOCK);
				if (read < 0) {
					failed = on;
					break;
				}
				if (read > 0 && on) {
					// Each is in the ring and the log, or in neither.
					synchronized (ring) {
						hear(block, read);
						writeDown(block, read);
					}
				}
			}
			on = false;
			recording = false;
			recorder.stop();
		}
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
			if (audio.getState() == AudioRecord.STATE_INITIALIZED) {
				try {
					audio.startRecording();
				} catch (IllegalStateException e) {
					// Another app may record; the state below says so.
				}
			}
			if (audio.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
				audio.release();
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
