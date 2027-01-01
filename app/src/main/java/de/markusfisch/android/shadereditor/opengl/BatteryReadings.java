package de.markusfisch.android.shadereditor.opengl;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.HandlerThread;

import androidx.annotation.NonNull;

// What goes into or out of the battery, once a second, for the files that
// list it (SPEC 3.2.1). Android has no event for the current, so it is
// asked for, on a thread of its own, as each asking goes to another process.
final class BatteryReadings implements ListSource {
	static final UniformSource.Key<ListSource> KEY = BatteryReadings::new;
	private static final long EVERY_MILLIS = 1000;

	private final Readings readings = new Readings(3, false);
	private final Readings.Snapshot snapshot = new Readings.Snapshot();
	private final Runnable poll = this::poll;
	private UniformSources sources;
	private EngineHost host;
	private Context context;
	private BatteryManager battery;
	private HandlerThread thread;
	private Handler handler;
	private boolean resting = true;
	// Its thread: whether the phone told a current once.
	private boolean tells;

	@Override
	public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
		this.host = host;
		this.sources = sources;
		if (host.hasBattery()) {
			context = host.context();
			battery = (BatteryManager) context.getSystemService(
					Context.BATTERY_SERVICE);
		}
		if (battery == null) {
			readings.setMissing(true);
			return;
		}
		thread = new HandlerThread("battery");
		thread.start();
		handler = new Handler(thread.getLooper());
		rest(sources.hidden || sources.stands || sources.paused);
	}

	@Override
	public void stop() {
		if (thread != null) {
			thread.quit();
		}
	}

	// Any thread. While nothing is drawn, nothing is asked. Said again, it
	// asks for no row more.
	synchronized void rest(boolean rest) {
		if (handler == null || rest == resting) {
			return;
		}
		resting = rest;
		// On its thread, so that there is never a second round of asking.
		handler.post(() -> {
			handler.removeCallbacks(poll);
			if (!rest) {
				poll();
			}
		});
	}

	private void poll() {
		// Android 6 says 0 for none where an int is asked for.
		long microamperes = battery.getLongProperty(
				BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
		boolean told = microamperes != Long.MIN_VALUE &&
				microamperes != Integer.MIN_VALUE;
		tells |= told;
		if (readings.isMissing() == tells) {
			readings.setMissing(!tells);
			sources.lacking = true;
		}
		if (!tells) {
			sources.changed();
			return;
		}
		// A phone that tells it now and then has no row for the other times.
		Intent state = !told ? null : context.registerReceiver(null,
				new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
		if (state != null) {
			readings.add(new float[]{
					microamperes / 1e6f,
					state.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) / 1e3f,
					state.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f
			}, host.nanoTime());
			sources.changed();
		}
		handler.postDelayed(poll, EVERY_MILLIS);
	}

	@Override
	public void update(long now) {
		readings.snapshot(snapshot);
	}

	@NonNull
	@Override
	public Readings readings() {
		return readings;
	}

	@NonNull
	@Override
	public Readings.Snapshot snapshot() {
		return snapshot;
	}
}
