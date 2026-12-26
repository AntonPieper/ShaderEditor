package de.markusfisch.android.shadereditor.probe;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.audiofx.Visualizer;
import android.os.Bundle;
import android.util.Log;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Arrays;
import java.util.Locale;

import de.markusfisch.android.shadereditor.hardware.CaptureJoin;
import de.markusfisch.android.shadereditor.hardware.PlaybackCapture;

// Writes what the Visualizer gives on this device, to the screen and to
// the log tag PlaybackProbe:
//   adb shell am start -n <package>/.probe.PlaybackProbeActivity
// --ei seconds 10 measures for longer; --ez tone true plays a tone of its
// own after one second and says how long until it is captured, which
// means something only while nothing else plays.
public class PlaybackProbeActivity extends Activity {
	private static final String TAG = "PlaybackProbe";

	private TextView text;
	private boolean started;

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		text = new TextView(this);
		text.setTextIsSelectable(true);
		text.setPadding(32, 96, 32, 32);
		var scroll = new ScrollView(this);
		scroll.addView(text);
		setContentView(scroll);
		if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
				== PackageManager.PERMISSION_GRANTED) {
			start();
		} else {
			requestPermissions(
					new String[]{Manifest.permission.RECORD_AUDIO}, 0);
		}
	}

	@Override
	public void onRequestPermissionsResult(int code, String[] permissions,
			int[] results) {
		if (results.length > 0 &&
				results[0] == PackageManager.PERMISSION_GRANTED) {
			start();
		} else {
			say("No permission");
		}
	}

	private void start() {
		if (started) {
			return;
		}
		started = true;
		int seconds = getIntent().getIntExtra("seconds", 5);
		boolean tone = getIntent().getBooleanExtra("tone", false);
		new Thread(() -> {
			var audio = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
			say("output rate " + audio.getProperty(
					AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE) +
					", buffer " + audio.getProperty(
					AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER) +
					", music volume " + audio.getStreamVolume(
					AudioManager.STREAM_MUSIC) + " of " +
					audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) +
					", size range " + Arrays.toString(
					Visualizer.getCaptureSizeRange()));
			measure("as played", Visualizer.SCALING_MODE_AS_PLAYED, seconds,
					tone);
			measure("normalized", Visualizer.SCALING_MODE_NORMALIZED, seconds,
					tone);
			say("done");
		}, "playback probe").start();
	}

	private void measure(String name, int scaling, int seconds,
			boolean tone) {
		var tap = PlaybackCapture.tap(scaling);
		if (tap == null) {
			say(name + ": no capture");
			return;
		}
		var window = new byte[tap.size()];
		var join = new CaptureJoin(window.length);
		long start = System.nanoTime();
		long last = start;
		long longest = 0;
		long calls = 0;
		long spent = 0;
		long added = 0;
		int gaps = 0;
		int empty = 0;
		int silent = 0;
		int peak = 0;
		double squares = 0;
		AudioTrack played = null;
		long playedAt = 0;
		long heard = 0;
		try {
			while (last - start < seconds * 1_000_000_000L) {
				Thread.sleep(10);
				if (tone && played == null &&
						last - start > 1_000_000_000L) {
					played = tone();
					playedAt = System.nanoTime();
					played.play();
				}
				long before = System.nanoTime();
				if (!tap.capture(window)) {
					say(name + ": capture failed");
					break;
				}
				long now = System.nanoTime();
				spent += now - before;
				longest = Math.max(longest, now - last);
				int expected = (int) Math.min(window.length,
						(now - last) * tap.rate() / 1_000_000_000L);
				last = now;
				++calls;
				int n = join.add(window, expected);
				added += n;
				if (n == window.length) {
					++gaps;
				} else if (n == 0) {
					++empty;
				}
				int loudest = 0;
				for (byte b : window) {
					int v = (b & 0xff) - 128;
					loudest = Math.max(loudest, Math.abs(v));
					squares += (double) v * v;
				}
				peak = Math.max(peak, loudest);
				if (loudest <= 1) {
					++silent;
				} else if (played != null && heard == 0 && loudest > 8) {
					heard = now;
				}
			}
		} catch (InterruptedException e) {
			return;
		} finally {
			tap.release();
			if (played != null) {
				played.release();
			}
		}
		double took = (last - start) / 1e9;
		say(String.format(Locale.ROOT,
				"%s: size %d, mix rate %d, %d calls, %.2f ms each, " +
						"longest interval %.0f ms, new samples %.0f a " +
						"second, gaps %d, nothing new %d, silent windows %d, " +
						"peak %d of 127, rms %.2f%s",
				name, window.length, tap.rate(), calls,
				spent / 1e6 / Math.max(1, calls), longest / 1e6,
				added / took, gaps, empty, silent, peak,
				Math.sqrt(squares / Math.max(1, calls) / window.length),
				!tone ? "" : heard == 0 ? ", tone not captured"
						: String.format(Locale.ROOT, ", tone after %.0f ms",
								(heard - playedAt) / 1e6)));
	}

	// Two seconds of 440 Hz at half of full scale.
	private static AudioTrack tone() {
		int rate = 48000;
		var samples = new short[rate * 2];
		for (int i = 0; i < samples.length; ++i) {
			samples[i] = (short) (16000 * Math.sin(
					i * 2 * Math.PI * 440 / rate));
		}
		var track = new AudioTrack.Builder()
				.setAudioAttributes(new AudioAttributes.Builder()
						.setUsage(AudioAttributes.USAGE_MEDIA)
						.build())
				.setAudioFormat(new AudioFormat.Builder()
						.setSampleRate(rate)
						.setEncoding(AudioFormat.ENCODING_PCM_16BIT)
						.setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
						.build())
				.setTransferMode(AudioTrack.MODE_STATIC)
				.setBufferSizeInBytes(samples.length * 2)
				.build();
		track.write(samples, 0, samples.length);
		return track;
	}

	private void say(String line) {
		Log.i(TAG, line);
		runOnUiThread(() -> text.append(line + "\n\n"));
	}
}
