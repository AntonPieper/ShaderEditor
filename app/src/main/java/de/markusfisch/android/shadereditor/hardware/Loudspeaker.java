package de.markusfisch.android.shadereditor.hardware;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTimestamp;
import android.media.AudioTrack;
import android.os.Build;
import android.os.Process;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;

// The phone's loudspeaker or headphones, at the rate the phone mixes at
// and with the shortest way its Android has. While one is open, the app
// has the audio focus: other music stops.
public final class Loudspeaker implements SoundPlayer.Opener {
	private final AudioManager manager;
	private final int rate;
	private final boolean patient;

	public Loudspeaker(@NonNull Context context) {
		manager = (AudioManager) context.getSystemService(
				Context.AUDIO_SERVICE);
		rate = rate(context);
		patient = false;
	}

	private Loudspeaker(@NonNull Loudspeaker other) {
		manager = other.manager;
		rate = other.rate;
		patient = true;
	}

	@NonNull
	@Override
	public SoundPlayer.Opener patient() {
		return new Loudspeaker(this);
	}

	// The samples a second of all sound: the phone's own, if its
	// microphone gives as many, else what every microphone does.
	public static int rate(@NonNull Context context) {
		int rate = property((AudioManager) context.getSystemService(
						Context.AUDIO_SERVICE),
				AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE, 48000);
		return AudioRecord.getMinBufferSize(rate,
				AudioFormat.CHANNEL_IN_MONO,
				AudioFormat.ENCODING_PCM_16BIT) > 0 ? rate : 44100;
	}

	@Override
	public int rate() {
		return rate;
	}

	// On the thread that writes.
	@Nullable
	@Override
	public SoundPlayer.Speaker open(
			@NonNull Consumer<SoundPlayer.Loss> lost) {
		Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
		AudioTrack track;
		try {
			track = track();
		} catch (IllegalArgumentException | UnsupportedOperationException e) {
			return null;
		}
		var speaker = new Track(track, lost);
		if (track.getState() != AudioTrack.STATE_INITIALIZED ||
				!speaker.start()) {
			speaker.close();
			return null;
		}
		return speaker;
	}

	@NonNull
	private AudioTrack track() {
		var attributes = new AudioAttributes.Builder()
				.setUsage(AudioAttributes.USAGE_MEDIA)
				.setContentType(AudioAttributes.CONTENT_TYPE_MUSIC);
		var builder = new AudioTrack.Builder()
				.setAudioFormat(new AudioFormat.Builder()
						.setEncoding(AudioFormat.ENCODING_PCM_16BIT)
						.setSampleRate(rate)
						.setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
						.build())
				.setBufferSizeInBytes(bytes());
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
			builder.setPerformanceMode(
					AudioTrack.PERFORMANCE_MODE_LOW_LATENCY);
		} else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
			attributes.setFlags(AudioAttributes.FLAG_LOW_LATENCY);
		}
		return builder.setAudioAttributes(attributes.build()).build();
	}

	// The least there is, or for a patient one four times that, but no more
	// than a quarter of a second (of 4 bytes a pair) unless the least is:
	// Bluetooth's is long already, and SoundPlayer knows only the last half
	// second it wrote. From Android 7 on this is the room, of which only as
	// much is filled as gaps ask for.
	private int bytes() {
		int least = AudioTrack.getMinBufferSize(rate,
				AudioFormat.CHANNEL_OUT_STEREO,
				AudioFormat.ENCODING_PCM_16BIT);
		return patient ? Math.max(least, Math.min(4 * least, rate)) : least;
	}

	private static int property(@NonNull AudioManager manager,
			@NonNull String name, int otherwise) {
		try {
			int value = Integer.parseInt(manager.getProperty(name));
			return value > 0 ? value : otherwise;
		} catch (NumberFormatException e) {
			// Also where the phone does not say: null is no number.
			return otherwise;
		}
	}

	private final class Track implements SoundPlayer.Speaker,
			AudioManager.OnAudioFocusChangeListener {
		private static final long STAMP_NANOS = 100000000L;
		private final AudioTrack track;
		private final Consumer<SoundPlayer.Loss> lost;
		private final AudioTimestamp stamp = new AudioTimestamp();
		// What the phone takes at once.
		private final int burst = property(manager,
				AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER, 256);
		private boolean stamped;
		private long asked;
		private long played;
		private int gaps;
		private boolean closed;

		Track(AudioTrack track, Consumer<SoundPlayer.Loss> lost) {
			this.track = track;
			this.lost = lost;
		}

		@SuppressWarnings("deprecation") // The one way all versions have.
		boolean start() {
			if (manager.requestAudioFocus(this, AudioManager.STREAM_MUSIC,
					AudioManager.AUDIOFOCUS_GAIN) !=
					AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
				lost.accept(SoundPlayer.Loss.APP);
				return false;
			}
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
				track.setBufferSizeInFrames(2 * burst);
			}
			track.play();
			return true;
		}

		@Override
		public int buffer() {
			return track.getBufferSizeInFrames();
		}

		@Override
		public boolean write(@NonNull short[] pairs) {
			if (track.write(pairs, 0, pairs.length) != pairs.length) {
				return false;
			}
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
					track.getUnderrunCount() > gaps) {
				gaps = track.getUnderrunCount();
				track.setBufferSizeInFrames(buffer() + burst);
			}
			return true;
		}

		// Until the phone says when a pair was heard, what it took.
		@Override
		public synchronized long played() {
			if (closed) {
				return played;
			}
			long now = System.nanoTime();
			if (!stamped || now - asked > STAMP_NANOS) {
				asked = now;
				stamped = track.getTimestamp(stamp);
			}
			return played = stamped
					? stamp.framePosition + (long) ((now - stamp.nanoTime) *
							(rate / 1e9))
					: track.getPlaybackHeadPosition() & 0xffffffffL;
		}

		@SuppressWarnings("deprecation")
		@Override
		public synchronized void close() {
			closed = true;
			track.release();
			manager.abandonAudioFocus(this);
		}

		// At once: what the track holds would play on over the other app.
		// The track is given up; the next one is loud again.
		private synchronized void mute() {
			if (!closed) {
				track.setVolume(0f);
			}
		}

		@Override
		public void onAudioFocusChange(int change) {
			// Where others may play over it, Android 8 and later make it
			// quieter; before, both are as loud.
			if (change == AudioManager.AUDIOFOCUS_LOSS ||
					change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
				mute();
				lost.accept(SoundPlayer.Loss.APP);
			}
		}
	}
}
