package de.markusfisch.android.shadereditor.tuning;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * What the open panel of a shader's controls does with a value (SPEC 3.3,
 * ENGINE 2.6): while it is open the controls are uniforms, so a value that
 * moves builds nothing; one GLSL needs as a constant is built when the
 * finger rests. A value is kept when a finger lifts or a choice is made,
 * never in between. It is of one build of one shader: the next build has
 * its own, see {@link #runs}. Main thread.
 */
public final class Adjusting {
	/** The one that runs, by the folder it is in and its file. */
	public record Shader(@NonNull String folder, @NonNull ProjectPath path) {
	}

	public interface Host {
		/**
		 * Build the shader with values, the controls as uniforms while
		 * open, else in its text, and the picture goes on meanwhile.
		 */
		void build(@NonNull Map<Control.Key, double[]> values, boolean open);

		/** Write value with no build; false where it is no uniform now. */
		boolean set(@NonNull Control.Key key, @NonNull double[] value);

		void setSpeed(float speed);

		/**
		 * Keep beside shader what values has for controls, the changed;
		 * run refused where it is not kept.
		 */
		void keep(@NonNull Shader shader, @NonNull List<Control> controls,
				@NonNull Map<Control.Key, double[]> values,
				@NonNull Runnable refused);
	}

	@NonNull
	private final Host host;
	@Nullable
	private final Shader shader;
	@NonNull
	private final List<Control> controls;
	@NonNull
	private final Map<Control.Key, double[]> values;
	// What was changed here: a build of the text may have been made before
	// it was kept.
	private final Set<Control.Key> changed = new HashSet<>();
	// What moved and is not yet kept, or was refused; something moved needs a build.
	private final Set<Control> moved = new LinkedHashSet<>();
	private boolean unbuilt;
	// What Reset all took away, until another change.
	@Nullable
	private Map<Control.Key, double[]> beforeReset;
	// Whether the panel has something besides controls: a song.
	private boolean bare;
	private boolean open;
	private boolean changedWhileOpen;

	/** Of nothing that runs. */
	public Adjusting(@NonNull Host host) {
		this(host, null, List.of(), Map.of());
	}

	private Adjusting(@NonNull Host host, @Nullable Shader shader,
			@NonNull List<Control> controls,
			@NonNull Map<Control.Key, double[]> values) {
		this.host = host;
		this.shader = shader;
		this.controls = List.copyOf(controls);
		this.values = new HashMap<>();
		for (Control control : controls) {
			double[] value = values.get(control.key());
			if (value != null) {
				this.values.put(control.key(), control.safe(value));
			}
		}
	}

	/**
	 * A build of the text of shader runs now, with controls and with
	 * values as the store handed them: return the panel of it, open where
	 * this is open for the same shader. The store may have been read before
	 * what was changed here was kept, so that is taken over and kept again,
	 * but where the text says otherwise since. Unless it is this one, this one is over,
	 * and builds and keeps nothing.
	 */
	@NonNull
	public Adjusting runs(@Nullable Shader shader,
			@NonNull List<Control> controls,
			@NonNull Map<Control.Key, double[]> values) {
		boolean same = shader != null && shader.equals(this.shader);
		boolean goesOn = open && same && (bare || !controls.isEmpty());
		Adjusting next = goesOn && controls.equals(this.controls)
				? this
				: new Adjusting(host, shader, controls, values);
		next.bare = bare;
		open = false;
		if (!same) {
			return next;
		}
		// Of the text it was moved in, which is all that is known of a
		// control whose line is half typed now.
		keepMoved();
		Set<Control> early = new LinkedHashSet<>();
		for (Control now : next.controls) {
			for (Control was : this.controls) {
				double[] value = was.key().equals(now.key()) &&
						changed.contains(was.key())
						? now.from(was, value(was))
						: null;
				if (value != null && !Arrays.equals(now.safe(value),
						now.safe(values.get(now.key())))) {
					next.show(now, now.safe(value));
					early.add(now);
				}
			}
		}
		// The store lacks these, and may have dropped them.
		next.moved.addAll(early);
		next.keepMoved();
		if (goesOn) {
			next.changedWhileOpen = changedWhileOpen;
			next.open();
		} else if (!early.isEmpty()) {
			host.build(Map.copyOf(next.values), false);
		}
		return next;
	}

	/** Another control is made under this name: nothing goes over to it. */
	public void forget(@NonNull Control.Key key) {
		changed.remove(key);
	}

	public boolean isOf(@NonNull Shader shader) {
		return shader.equals(this.shader);
	}

	@NonNull
	public List<Control> controls() {
		return controls;
	}

	public boolean isOpen() {
		return open;
	}

	/** Take whether it opens without a control, too. */
	public void setBare(boolean bare) {
		this.bare = bare;
	}

	/** One build with every control a uniform. */
	public void open() {
		if (open || controls.isEmpty() && !bare) {
			return;
		}
		open = true;
		unbuilt = false;
		host.build(Map.copyOf(values), true);
	}

	/**
	 * One build with the values in the text. Return whether something
	 * was changed while it was open.
	 */
	public boolean close() {
		if (!open) {
			return false;
		}
		keepMoved();
		open = false;
		beforeReset = null;
		host.build(Map.copyOf(values), false);
		boolean changed = changedWhileOpen;
		changedWhileOpen = false;
		return changed;
	}

	/** The value control has now: what was chosen, else the author's. */
	@NonNull
	public double[] value(@NonNull Control control) {
		return control.safe(values.get(control.key()));
	}

	/** Whether control shows another value than the author's. */
	public boolean isChanged(@NonNull Control control) {
		return !Arrays.equals(value(control), control.safe(null));
	}

	/** Whether any control shows another value than the author's. */
	public boolean anyChanged() {
		for (Control control : controls) {
			if (isChanged(control)) {
				return true;
			}
		}
		return false;
	}

	/** A finger moves it: shown with the next frame, nothing kept yet. */
	public void move(@NonNull Control control, @NonNull double[] value) {
		if (!open) {
			return;
		}
		double[] safe = control.safe(value);
		if (Arrays.equals(safe, value(control))) {
			return;
		}
		beforeReset = null;
		put(control, safe);
	}

	/** The finger lifted, or a choice was made: kept, built if needed. */
	public void rest() {
		if (!open) {
			return;
		}
		if (unbuilt) {
			unbuilt = false;
			host.build(Map.copyOf(values), true);
		}
		keepMoved();
	}

	/** A choice, or a key: moved and at rest at once. */
	public void choose(@NonNull Control control, @NonNull double[] value) {
		move(control, value);
		rest();
	}

	/** The author's value again, for one control. */
	public void reset(@NonNull Control control) {
		choose(control, control.safe(null));
	}

	/** Every control to the author's value; {@link #undoReset} undoes it. */
	public void resetAll() {
		if (!open || !anyChanged()) {
			return;
		}
		Map<Control.Key, double[]> before = new HashMap<>(values);
		for (Control control : controls) {
			if (isChanged(control)) {
				put(control, control.safe(null));
			}
		}
		rest();
		beforeReset = before;
	}

	/** Whether {@link #undoReset} has a reset to undo. */
	public boolean canUndoReset() {
		return beforeReset != null;
	}

	/** Something else was changed since, which it would not take back. */
	public void forgetReset() {
		beforeReset = null;
	}

	public void undoReset() {
		Map<Control.Key, double[]> before = beforeReset;
		if (!open || before == null) {
			return;
		}
		beforeReset = null;
		for (Control control : controls) {
			double[] value = control.safe(before.get(control.key()));
			if (!Arrays.equals(value, value(control))) {
				put(control, value);
			}
		}
		rest();
	}

	private void put(Control control, double[] value) {
		show(control, value);
		moved.add(control);
		changedWhileOpen = true;
		if (control.kind() != Control.Kind.SPEED &&
				!host.set(control.key(), value)) {
			unbuilt = true;
		}
	}

	// The value it has from now on; the clock takes a speed at once.
	private void show(Control control, double[] value) {
		Control.Key key = control.key();
		if (Arrays.equals(value, control.safe(null))) {
			values.remove(key);
		} else {
			values.put(key, value);
		}
		changed.add(key);
		if (control.kind() == Control.Kind.SPEED) {
			host.setSpeed((float) value[0]);
		}
	}

	private void keepMoved() {
		if (!moved.isEmpty()) {
			List<Control> sent = List.copyOf(moved);
			moved.clear();
			// Refused goes along with what is kept next.
			host.keep(shader, sent, Map.copyOf(values),
					() -> moved.addAll(sent));
		}
	}
}
