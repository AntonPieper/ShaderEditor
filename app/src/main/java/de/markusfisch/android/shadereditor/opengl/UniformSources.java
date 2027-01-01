package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import de.markusfisch.android.shadereditor.hardware.AbstractListener;
import de.markusfisch.android.shadereditor.hardware.InputLog;
import de.markusfisch.android.shadereditor.hardware.SensorRegistry;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Said;

final class UniformSources {
	interface OnChange {
		void changed(@NonNull Change change);
	}

	private final Map<UniformSource.Key<?>, UniformSource> byKey = new HashMap<>();
	private final ArrayList<UniformSource> running = new ArrayList<>();
	// What the running sources cannot provide on this host.
	private final ArrayList<ProjectDiagnostic> warnings = new ArrayList<>();
	private boolean warned;
	// Any thread: a list came to be missing, or to be there, after the build.
	volatile boolean lacking;
	@NonNull
	private final EngineHost host;
	// The keys run() started, or null when they must start again.
	@Nullable
	private Set<UniformSource.Key<?>> roots = Set.of();
	@Nullable
	private SensorRegistry sensors;
	@Nullable
	private CameraSource.Binding cameraBinding;
	@Nullable
	private volatile OnChange onChange;
	// The motion sensors, which rest while the host draws on demand.
	private final ArrayList<AbstractListener> motion = new ArrayList<>();
	// The microphone, which rests then too, and while the picture is paused,
	// as the camera does in both.
	private final ArrayList<AbstractListener> listening = new ArrayList<>();
	// Set on the main thread when the user allowed to record.
	private volatile boolean allowed;
	// Light, pressure and proximity, which wake a picture that rests.
	private final ArrayList<AbstractListener> readings = new ArrayList<>();
	// A sensor that reports all the time is read: the picture never rests.
	private boolean moving;
	// Whether all that is read rested last.
	private boolean idle;
	// What rest() was told last, for what starts later.
	boolean stands;
	boolean paused;
	// Read in place of what is so, one answer for all of a frame.
	@NonNull
	volatile Tried tried = Tried.NONE;
	@NonNull
	volatile Tried triedNext = Tried.NONE;
	// All that listen now, here and in the other sources of an engine.
	@NonNull
	List<AbstractListener> ears = new CopyOnWriteArrayList<>();
	// The host is out of sight: all that Android asks for readings rests.
	boolean hidden;
	// A camera has its first picture or failed: a frame shows it.
	Runnable onPicture = () -> {
	};
	private int deviceRotation;
	private int renderWidth;
	private int renderHeight;

	UniformSources(@NonNull EngineHost host) {
		this.host = host;
	}

	UniformSources(@NonNull EngineHost host, @NonNull SensorRegistry sensors) {
		this.host = host;
		this.sensors = sensors;
	}

	// Runs the sources of these keys and the ones they start. When the
	// same keys run already, they keep running and keep their values;
	// otherwise all stop first.
	void run(@NonNull Set<UniformSource.Key<?>> keys) {
		if (keys.equals(roots)) {
			return;
		}
		stop();
		roots = keys;
		for (var key : keys) {
			start(key);
		}
	}

	@NonNull
	<S extends UniformSource> S start(@NonNull UniformSource.Key<S> key) {
		UniformSource source = byKey.get(key);
		if (source == null) {
			source = key.create();
			byKey.put(key, source);
			source.start(host, this);
			// After start, so the sources it started update before it.
			running.add(source);
		}
		return key.cast(source);
	}

	void warn(@NonNull Said.Kind kind) {
		warn(Said.of(kind));
	}

	void warn(@NonNull Said said) {
		warn(said, null, 0);
	}

	void warn(@NonNull Said said, @Nullable ProjectPath file, int line) {
		String message = said.english();
		for (var warning : warnings) {
			if (warning.message().equals(message)) {
				return;
			}
		}
		warnings.add(new ProjectDiagnostic(
				ProjectDiagnostic.Severity.WARNING, said, file, line));
		warned = true;
	}

	// What warn() was told does not hold any more.
	void takeBack(@NonNull Said said) {
		String message = said.english();
		for (int i = warnings.size() - 1; i >= 0; --i) {
			if (warnings.get(i).message().equals(message)) {
				warnings.remove(i);
				warned = true;
			}
		}
	}

	void takeBack(@NonNull Said.Kind kind) {
		for (int i = warnings.size() - 1; i >= 0; --i) {
			var said = warnings.get(i).said();
			if (said != null && said.kind() == kind) {
				warnings.remove(i);
				warned = true;
			}
		}
	}

	// What was said of no line is said at this one.
	void point(@NonNull Said.Kind kind, @NonNull ProjectPath file, int line) {
		var said = Said.of(kind);
		int before = warnings.size();
		takeBack(said);
		if (warnings.size() < before) {
			warn(said, file, line);
		}
	}

	// Whether the warnings changed since this was asked last.
	boolean takeWarned() {
		boolean result = warned;
		warned = false;
		return result;
	}

	@NonNull
	List<ProjectDiagnostic> withWarnings(@NonNull List<ProjectDiagnostic> built) {
		var diagnostics = new ArrayList<>(built);
		diagnostics.addAll(warnings);
		return diagnostics;
	}

	void setOnChange(@Nullable OnChange onChange) {
		this.onChange = onChange;
	}

	// A source of motion tells its listener, which then rests and wakes
	// with the host.
	void motion(@NonNull AbstractListener listener) {
		motion.add(listener);
		ears.add(listener);
	}

	// A sensor of a list that reports all the time.
	void moving(@NonNull AbstractListener listener) {
		motion(listener);
		moving = true;
	}

	boolean moves() {
		return moving;
	}

	// What the sensors said until now is told to nobody. The battery is
	// asked only while it is drawn, and what it said since it woke stays:
	// a state that is put back then must not drop that row.
	void skipLists() {
		for (var source : running) {
			if (source instanceof ListSource list &&
					!(source instanceof BatteryReadings)) {
				list.readings().skip();
			}
		}
	}

	// The microphone's listener, which Android shows the person.
	void listening(@NonNull AbstractListener listener) {
		listening.add(listener);
		ears.add(listener);
		if (stands || paused) {
			listener.unregister();
		}
	}

	// Any thread. The permission to record is there: with the next frame
	// all that wait for it start, the microphone and what the phone plays,
	// since only the last that asked is told.
	void allowed() {
		allowed = true;
	}

	// GL thread. All that listen here, before another that hears the same:
	// one alone is written down, and a sound may end before the picture.
	void writeDown(@NonNull InputLog log) {
		for (var some : List.of(motion, listening, readings)) {
			for (var listener : some) {
				listener.writeDown(log);
			}
		}
	}

	void reading(@NonNull AbstractListener listener) {
		readings.add(listener);
		ears.add(listener);
	}

	// While the GL thread is paused. Out of sight, no sensor, microphone or
	// camera is registered; the values stay, the camera's picture too.
	void hide() {
		hidden = true;
		rest(stands, paused);
	}

	// GL thread. In sight again, all wake but what rests now, and what was
	// refused is tried again; unseen, for a frame out of sight, none wakes.
	void comeBack(boolean stands, boolean paused, boolean unseen) {
		hidden = unseen;
		rest(stands, paused);
		for (int i = 0, size = running.size(); i < size; ++i) {
			running.get(i).retry();
		}
	}

	// GL thread. Where the host draws only on demand to save power, no
	// motion sensor, microphone or camera is registered; while the picture
	// is paused, no microphone and no camera. Motion goes on then, so that a
	// Step has fresh values. The values stay the last ones. Otherwise all
	// run again, off the GL thread, and the first frame has the last
	// values until the first reading comes.
	void rest(boolean stands, boolean paused) {
		this.stands = stands;
		this.paused = paused;
		if (idle && !(hidden || stands || paused)) {
			// A list does not tell what came while nothing was drawn.
			skipLists();
			if (get(BatteryReadings.KEY) != null) {
				get(BatteryReadings.KEY).readings().skip();
			}
		}
		idle = hidden || stands || paused;
		rest(motion, hidden || stands);
		rest(listening, hidden || stands || paused);
		rest(readings, hidden);
		var camera = get(CameraSource.KEY);
		if (camera != null) {
			camera.rest();
		}
		if (get(BatteryReadings.KEY) instanceof BatteryReadings battery) {
			battery.rest(hidden || stands || paused);
		}
	}

	boolean paused() {
		return paused;
	}

	// Whether a camera is read that gave nothing yet.
	boolean cameraSeen() {
		var camera = get(CameraSource.KEY);
		return camera != null && camera.seen;
	}

	boolean cameraUnseen() {
		var camera = get(CameraSource.KEY);
		return camera != null && !camera.seen;
	}

	// Whether a camera's first picture is still to come: not of one that
	// cannot be had.
	boolean cameraComing() {
		var camera = get(CameraSource.KEY);
		return camera != null && camera.coming();
	}

	// See CameraSource.awaitPicture().
	void awaitPicture() {
		var camera = get(CameraSource.KEY);
		if (camera != null) {
			camera.awaitPicture();
		}
	}

	// Whether a camera is still waited for, after it looked for its picture.
	boolean awaitsPicture(long now) {
		var camera = get(CameraSource.KEY);
		if (camera == null || !camera.awaited()) {
			return false;
		}
		camera.update(now);
		return camera.awaited();
	}

	private static void rest(@NonNull ArrayList<AbstractListener> listeners,
			boolean rest) {
		for (int i = 0, size = listeners.size(); i < size; ++i) {
			var listener = listeners.get(i);
			if (rest) {
				listener.unregister();
			} else {
				listener.resume();
			}
		}
	}

	// Any thread. A running source has a new value for the next frame,
	// which comes for it where the picture rests.
	void changed() {
		changed(Change.TOLD);
	}

	// change: TOLD, or SENSED for what a hand moves in front of.
	void changed(@NonNull Change change) {
		var told = onChange;
		if (told != null) {
			told.changed(change);
		}
	}

	@NonNull
	SensorRegistry sensors() {
		if (sensors == null) {
			sensors = host.sensors();
		}
		return sensors;
	}

	@Nullable
	<S extends UniformSource> S get(@NonNull UniformSource.Key<S> key) {
		UniformSource source = byKey.get(key);
		return source != null ? key.cast(source) : null;
	}

	// As Change.next(), of what moves on by itself while it is there.
	long next(long now, long wall) {
		var weather = get(WeatherSource.KEY);
		return weather != null && weather.placed
				? now + (60000 - wall % 60000) * 1000000L
				: Change.NEVER;
	}

	int getDeviceRotation() {
		return deviceRotation;
	}

	void setDeviceRotation(int deviceRotation) {
		this.deviceRotation = deviceRotation;
	}

	@Nullable
	CameraSource.Binding getCameraBinding() {
		return cameraBinding;
	}

	void setCameraBinding(@Nullable CameraSource.Binding cameraBinding) {
		if (cameraBinding != this.cameraBinding) {
			this.cameraBinding = cameraBinding;
			// A running camera streams into the texture of the last binding.
			roots = null;
		}
	}

	int getRenderWidth() {
		return renderWidth;
	}

	int getRenderHeight() {
		return renderHeight;
	}

	void setRenderSize(int renderWidth, int renderHeight) {
		this.renderWidth = renderWidth;
		this.renderHeight = renderHeight;
	}

	// Any thread. From the next frame on; false where it is as before.
	boolean tryOut(@NonNull Tried tried) {
		boolean other = !tried.equals(triedNext);
		triedNext = tried;
		return other;
	}

	void update(long now) {
		tried = triedNext;
		if (allowed) {
			allowed = false;
			rest(listening, hidden || stands || paused);
		}
		for (int i = 0, size = running.size(); i < size; ++i) {
			running.get(i).update(now);
		}
	}

	void stop() {
		for (int i = 0, size = running.size(); i < size; ++i) {
			running.get(i).stop();
		}
		running.clear();
		ears.removeAll(motion);
		ears.removeAll(listening);
		ears.removeAll(readings);
		motion.clear();
		moving = false;
		listening.clear();
		readings.clear();
		byKey.clear();
		warnings.clear();
		warned = false;
		roots = Set.of();
	}
}
