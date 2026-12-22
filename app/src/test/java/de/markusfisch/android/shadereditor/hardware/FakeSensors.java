package de.markusfisch.android.shadereditor.hardware;

import android.hardware.SensorEventListener;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

// A device that has only the sensor types it is given, and what was asked
// of it.
public class FakeSensors implements SensorRegistry {
	// Every try, also of a type that is missing.
	public final List<Integer> registrations = new ArrayList<>();
	// The types that were there, and the type of each unregistered listener.
	public final List<Integer> registered = new ArrayList<>();
	public final List<Integer> unregistrations = new ArrayList<>();
	// "on" for each registered listener and "off" for each unregister call.
	public final List<String> events = new ArrayList<>();
	public final Map<Integer, Integer> periods = new HashMap<>();
	public final Map<Integer, SensorEventListener> listeners = new HashMap<>();
	private final Set<Integer> present;

	public FakeSensors(int... types) {
		present = new HashSet<>();
		for (int type : types) {
			present.add(type);
		}
	}

	// Every type is there.
	public static FakeSensors all() {
		return new FakeSensors() {
			@Override
			boolean has(int type) {
				return true;
			}
		};
	}

	boolean has(int type) {
		return present.contains(type);
	}

	@Override
	public boolean register(@NonNull SensorEventListener listener, int type, int period) {
		registrations.add(type);
		periods.put(type, period);
		if (!has(type)) {
			return false;
		}
		registered.add(type);
		listeners.put(type, listener);
		events.add("on");
		return true;
	}

	@Override
	public void unregister(@NonNull SensorEventListener listener) {
		listeners.forEach((type, registered) -> {
			if (registered == listener) {
				unregistrations.add(type);
			}
		});
		events.add("off");
	}
}
