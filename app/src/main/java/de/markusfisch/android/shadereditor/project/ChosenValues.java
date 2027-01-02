package de.markusfisch.android.shadereditor.project;

import androidx.core.util.Supplier;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * What somebody chose for the controls of the shaders of one folder
 * (SPEC 3.3): one small file beside its pictures, in app data, replaced
 * whole, and none while nothing is chosen. A value belongs to the shader
 * that runs and is named by the file that declares the constant and by
 * the constant, so two shaders that read one include have each their own.
 * <p>
 * With each value stands the author's it was chosen against: another one
 * in the text was typed after it, and the value goes, unless it can only
 * be the author's update (FILES 5.1e). Only the queue the projects work
 * on uses it. A file that cannot be read shows the author's values and is
 * never written over.
 */
public final class ChosenValues implements PictureStore.Follower {
	static final String FILE = "controls";

	private record Place(ProjectPath shader, ProjectPath file,
			String constant) {
	}

	private record Value(String kind, String chosen, String author) {
	}

	private final File file;

	/** @param folder the one of the store it follows in */
	ChosenValues(File folder) {
		file = new File(folder, FILE);
	}

	/**
	 * Return what is kept for controls, those of the build of shader, each
	 * as its control can take it now. A value the author's has changed
	 * under goes where that was typed: in a folder that can be changed
	 * (writable), or in a file with unsaved text.
	 */
	static Map<Control.Key, double[]> take(PictureStore store,
			ProjectPath shader, List<Control> controls, boolean writable,
			Set<ProjectPath> unsaved) {
		return take(store, shader, () -> controls, writable, unsaved, true);
	}

	// The controls are asked for only where something is kept for shader.
	// Unless keep, what is kept stays as it is.
	static Map<Control.Key, double[]> take(PictureStore store,
			ProjectPath shader, Supplier<List<Control>> controls,
			boolean writable, Set<ProjectPath> unsaved, boolean keep) {
		Map<Control.Key, double[]> values = new HashMap<>();
		boolean followed = store.enter() == null;
		ChosenValues kept = new ChosenValues(store.folder());
		Map<Place, Value> state;
		try {
			state = kept.read();
		} catch (IOException e) {
			return values;
		}
		// Where it is kept while a rename has not been followed.
		Following following = store.following();
		ProjectPath stored = following.stored(shader);
		boolean any = false;
		for (Place place : state.keySet()) {
			any |= place.shader().equals(stored);
		}
		if (!any) {
			return values;
		}
		boolean changed = false;
		for (Control control : controls.get()) {
			Place place = new Place(stored, following.stored(control.file()),
					control.constant());
			Value value = state.get(place);
			if (value == null) {
				continue;
			}
			String author = text(control, control.safe(null));
			if (!author.equals(value.author()) &&
					(writable || unsaved.contains(control.file()))) {
				state.remove(place);
				changed = true;
				continue;
			}
			double[] chosen = chosen(control, value);
			if (chosen == null) {
				continue;
			}
			values.put(control.key(), chosen);
			if (!author.equals(value.author())) {
				// From now on against this one.
				state.put(place, new Value(value.kind(), value.chosen(),
						author));
				changed = true;
			}
		}
		if (changed && followed && keep) {
			// Else the next build does the same again.
			kept.write(state);
		}
		return values;
	}

	/**
	 * The shaders at or under copied, null for anywhere, that have something
	 * kept, in order.
	 */
	static List<ProjectPath> shaders(PictureStore store,
			Journal.Move copied) {
		Set<ProjectPath> shaders = new TreeSet<>(
				(a, b) -> a.toString().compareTo(b.toString()));
		if (store.enter() == null) {
			try {
				for (Place place : new ChosenValues(store.folder()).read()
						.keySet()) {
					if (copied == null || copied.touches(place.shader())) {
						shaders.add(place.shader());
					}
				}
			} catch (IOException e) {
				// Shows the author's values, as a build does.
			}
		}
		return new ArrayList<>(shaders);
	}

	/** As fast as the clock goes with values: 1 where none says. */
	public static float speed(Map<Control.Key, double[]> values) {
		for (Map.Entry<Control.Key, double[]> value : values.entrySet()) {
			if (value.getKey().constant().equals(Control.TIME)) {
				return (float) value.getValue()[0];
			}
		}
		return 1f;
	}

	/**
	 * Keep the values chosen for controls of shader: one left out, or with
	 * the author's value, is kept no more. What is kept for any other stays,
	 * also where the text has it no more. Return why they are not kept, or
	 * null.
	 */
	static Said keep(PictureStore store, ProjectPath shader,
			List<Control> controls, Map<Control.Key, double[]> values) {
		return change(store, state -> keep(state, shader, controls, values));
	}

	private static void keep(Map<Place, Value> state, ProjectPath shader,
			List<Control> controls, Map<Control.Key, double[]> values) {
		for (Control control : controls) {
			Place place = new Place(shader, control.file(),
					control.constant());
			String author = text(control, control.safe(null));
			String chosen = text(control, control.safe(
					values.get(control.key())));
			if (chosen.equals(author)) {
				state.remove(place);
			} else {
				state.put(place, new Value(control.kind().name(), chosen,
						author));
			}
		}
	}

	/** What is kept for the shaders in folder, as the file has it. */
	static String held(PictureStore store, ProjectPath folder)
			throws IOException {
		Journal.Move in = new Journal.Move(folder, null);
		Map<Place, Value> held = new ChosenValues(store.folder()).read();
		remove(held, place -> !in.touches(place.shader()));
		return format(held);
	}

	/** As held is once values are kept for controls of shader. */
	static String kept(String held, ProjectPath shader,
			List<Control> controls, Map<Control.Key, double[]> values) {
		Map<Place, Value> state = parse(held);
		keep(state, shader, controls, values);
		return format(state);
	}

	/** As held is once move was made. */
	static String moved(String held, Journal.Move move) {
		Map<Place, Value> state = new LinkedHashMap<>();
		for (Map.Entry<Place, Value> value : parse(held).entrySet()) {
			Place place = value.getKey();
			state.put(new Place(move.moved(place.shader()),
					move.moved(place.file()), place.constant()),
					value.getValue());
		}
		return format(state);
	}

	/**
	 * What is as was has it is as now has it; what was chosen since stays,
	 * against the author's number of now. Return why not, or null.
	 */
	static Said swap(PictureStore store, String was, String now) {
		Map<Place, Value> before = parse(was);
		Map<Place, Value> after = parse(now);
		return change(store, state -> {
			Set<Place> places = new HashSet<>(before.keySet());
			places.addAll(after.keySet());
			for (Place place : places) {
				Value is = state.get(place);
				Value old = before.get(place);
				Value next = after.get(place);
				if (!Objects.equals(is, old)) {
					if (is != null && old != null && next != null &&
							is.author().equals(old.author())) {
						state.put(place, new Value(is.kind(), is.chosen(),
								next.author()));
					}
					continue;
				}
				state.remove(place);
				if (next != null) {
					state.put(place, next);
				}
			}
		});
	}

	/**
	 * The constant from of files is called to now: every shader that has a
	 * value of it keeps it, and what was left under to goes. Return why not,
	 * or null.
	 */
	static Said renamed(PictureStore store, Collection<ProjectPath> files,
			String from, String to) {
		return change(store, state -> {
			remove(state, place -> place.constant().equals(to) &&
					files.contains(place.file()));
			for (Place place : new ArrayList<>(state.keySet())) {
				if (place.constant().equals(from) &&
						files.contains(place.file())) {
					state.put(new Place(place.shader(), place.file(), to),
							state.remove(place));
				}
			}
		});
	}

	/**
	 * The text that declares constants stands in the file to now, where it
	 * stood in from: every shader has for them there what it has here.
	 * Return why not, or null.
	 */
	static Said copied(PictureStore store, ProjectPath from, ProjectPath to,
			Collection<String> constants) {
		return change(store, state -> {
			remove(state, place -> place.file().equals(to) &&
					constants.contains(place.constant()));
			for (Place place : new ArrayList<>(state.keySet())) {
				if (place.file().equals(from) &&
						constants.contains(place.constant())) {
					state.put(new Place(place.shader(), to, place.constant()),
							state.get(place));
				}
			}
		});
	}

	/**
	 * Session to, of the shader now, starts with what is kept in session
	 * from, where it was the shader was; with nothing where that cannot
	 * be read.
	 */
	public static void carry(ProjectSessions sessions, String from,
			ProjectPath was, String to, ProjectPath now) {
		Map<Place, Value> kept;
		try {
			kept = new ChosenValues(sessions.folder(from)).read();
		} catch (IOException e) {
			return;
		}
		Journal.Move move = new Journal.Move(was, now);
		new ChosenValues(sessions.folder(to)).change(state -> {
			for (Map.Entry<Place, Value> value : kept.entrySet()) {
				Place place = value.getKey();
				state.put(new Place(move.moved(place.shader()),
						move.moved(place.file()), place.constant()),
						value.getValue());
			}
		});
	}

	/** Whether text declares constant as a control can be declared. */
	public static boolean declares(String text, String constant) {
		for (String line : PreprocessorScan.code(text).split("\n")) {
			if (line.contains(constant) &&
					ControlDeclaration.declares(line, constant)) {
				return true;
			}
		}
		return false;
	}

	private interface Change {
		void make(Map<Place, Value> state);
	}

	private static Said change(PictureStore store, Change change) {
		Said refused = store.enter();
		return refused != null ? refused
				: new ChosenValues(store.folder()).change(change) ? null
				: Said.of(Said.Kind.CHOSEN_NOT_KEPT);
	}

	// Returns whether it is kept.
	private boolean change(Change change) {
		try {
			Map<Place, Value> state = read();
			Map<Place, Value> before = new LinkedHashMap<>(state);
			change.make(state);
			return state.equals(before) || write(state);
		} catch (IOException e) {
			return false;
		}
	}

	@Override
	public boolean follow(Journal.Move move) {
		return change(state -> {
			Map<Place, Value> followed = new LinkedHashMap<>();
			for (Place place : new ArrayList<>(state.keySet())) {
				if (move.touches(place.shader()) ||
						move.touches(place.file())) {
					Value value = state.remove(place);
					ProjectPath shader = move.moved(place.shader());
					ProjectPath file = move.moved(place.file());
					if (shader != null && file != null) {
						followed.put(new Place(shader, file,
								place.constant()), value);
					}
				}
			}
			if (!followed.isEmpty()) {
				// Left there by a file that went without the app knowing.
				Journal.Move there = new Journal.Move(move.to(), null);
				remove(state, place -> there.touches(place.shader()) ||
						there.touches(place.file()));
				state.putAll(followed);
			}
		});
	}

	private interface Which {
		boolean is(Place place);
	}

	private static void remove(Map<Place, Value> state, Which which) {
		for (Place place : new ArrayList<>(state.keySet())) {
			if (which.is(place)) {
				state.remove(place);
			}
		}
	}

	// One fact a line, its fields apart by tabs: a path, a name and a number
	// hold none. Nothing when there is no file; throws when it is there and
	// cannot be read. A line nothing here wrote is left out.
	private Map<Place, Value> read() throws IOException {
		byte[] bytes = StateFile.read(file);
		return parse(bytes == null ? ""
				: new String(bytes, StandardCharsets.UTF_8));
	}

	private static Map<Place, Value> parse(String lines) {
		Map<Place, Value> state = new LinkedHashMap<>();
		for (String line : lines.split("\n")) {
			String[] fields = line.split("\t", -1);
			if (fields.length != 6) {
				continue;
			}
			ProjectParseResult<ProjectPath> shader =
					ProjectPath.parse(fields[0]);
			ProjectParseResult<ProjectPath> declares =
					ProjectPath.parse(fields[1]);
			if (shader.isSuccess() && declares.isSuccess()) {
				state.put(new Place(shader.value(), declares.value(),
						fields[2]), new Value(fields[3], fields[4],
						fields[5]));
			}
		}
		return state;
	}

	private boolean write(Map<Place, Value> state) {
		if (state.isEmpty()) {
			return StateFile.remove(file);
		}
		return StateFile.replace(file,
				format(state).getBytes(StandardCharsets.UTF_8));
	}

	private static String format(Map<Place, Value> state) {
		StringBuilder sb = new StringBuilder();
		for (Map.Entry<Place, Value> entry : state.entrySet()) {
			Place place = entry.getKey();
			Value value = entry.getValue();
			sb.append(String.join("\t", place.shader().toString(),
					place.file().toString(), place.constant(), value.kind(),
					value.chosen(), value.author())).append('\n');
		}
		return sb.toString();
	}

	// A choice by its word, anything else by its numbers.
	private static String text(Control control, double[] value) {
		if (control.kind() == Control.Kind.CHOICE) {
			return control.choices().get((int) value[0]).replace('\t', ' ');
		}
		StringBuilder sb = new StringBuilder();
		for (double part : value) {
			sb.append(sb.length() > 0 ? " " : "").append(part);
		}
		return sb.toString();
	}

	// Null for a value of another kind, a word that is no choice anymore,
	// and what is no number.
	private static double[] chosen(Control control, Value value) {
		if (!control.kind().name().equals(value.kind())) {
			return null;
		} else if (control.kind() == Control.Kind.CHOICE) {
			for (int i = 0; i < control.choices().size(); ++i) {
				if (text(control, new double[]{i}).equals(value.chosen())) {
					return new double[]{i};
				}
			}
			return null;
		}
		String[] parts = value.chosen().split(" ");
		double[] chosen = new double[parts.length];
		try {
			for (int i = 0; i < parts.length; ++i) {
				chosen[i] = Double.parseDouble(parts[i]);
			}
		} catch (NumberFormatException e) {
			return null;
		}
		return control.safe(chosen);
	}
}
