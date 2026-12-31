package de.markusfisch.android.shadereditor.hardware;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.core.content.ContextCompat;

// The microphones as they are: Android's UNPROCESSED source, where the
// phone says it has one, in stereo where that opens, else in mono given as
// two equal channels. Never the processed microphone instead.
public final class UnprocessedMicrophone implements MicInputListener.Opener {
	private final Context context;
	private final int rate;

	public UnprocessedMicrophone(@NonNull Context context) {
		this.context = context;
		rate = Loudspeaker.rate(context);
	}

	@Override
	public boolean supported() {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
			return false;
		}
		var audio = (AudioManager) context.getSystemService(
				Context.AUDIO_SERVICE);
		return audio != null && "true".equals(audio.getProperty(
				AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED));
	}

	@Override
	public boolean allowed() {
		return ContextCompat.checkSelfPermission(context,
				Manifest.permission.RECORD_AUDIO)
				== PackageManager.PERMISSION_GRANTED;
	}

	@Nullable
	@Override
	public MicInputListener.Recorder open() {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || !supported() ||
				!allowed()) {
			return null;
		}
		var stereo = open(AudioFormat.CHANNEL_IN_STEREO);
		return stereo != null ? stereo : open(AudioFormat.CHANNEL_IN_MONO);
	}

	@RequiresApi(Build.VERSION_CODES.N)
	@Nullable
	private MicInputListener.Recorder open(int channels) {
		int size = AudioRecord.getMinBufferSize(rate, channels,
				AudioFormat.ENCODING_PCM_16BIT);
		if (size <= 0) {
			return null;
		}
		AudioRecord audio;
		try {
			audio = new AudioRecord(MediaRecorder.AudioSource.UNPROCESSED,
					rate, channels, AudioFormat.ENCODING_PCM_16BIT, size);
		} catch (IllegalArgumentException | SecurityException e) {
			return null;
		}
		if (!MicInputListener.start(audio)) {
			return null;
		}
		boolean mono = channels == AudioFormat.CHANNEL_IN_MONO;
		return new MicInputListener.Recorder() {
			@Override
			public int read(@NonNull short[] block, int count) {
				if (!mono) {
					int read = audio.read(block, 0, count * 2);
					return read < 0 ? read : read / 2;
				}
				int read = audio.read(block, 0, count);
				for (int i = read - 1; i >= 0; --i) {
					block[i * 2] = block[i * 2 + 1] = block[i];
				}
				return read;
			}

			@Override
			public void stop() {
				audio.stop();
				audio.release();
			}
		};
	}

	@Override
	public boolean pairs() {
		return true;
	}

	@Override
	public int rate() {
		return rate;
	}

	// There is no amplitude of these.
	@Override
	public int window() {
		return MicInputListener.BLOCK;
	}
}
