package de.markusfisch.android.shadereditor.project;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.editor.Room;

/**
 * What somebody chose for the controls of a shader, as its own numbers in
 * the text of what leaves (SPEC 3.3): a copy, what is shared and what the
 * wallpaper shows. Only the characters of the author's value change, so
 * line endings, tabs and comments stay. The speed of the clock is no
 * number of the text.
 */
public final class OwnNumbers {
	/** Asked on the queue the projects work on. */
	public interface Source {
		/** What a copy of the shader entry writes, read from files. */
		OwnNumbers of(ProjectFiles files, ProjectPath entry);
	}

	/** Every file as it is. */
	public static final OwnNumbers NONE = new OwnNumbers(List.of(), Map.of(),
			Map.of(), Map.of());

	private final List<Control> controls;
	private final Map<Control.Key, double[]> values;
	// As read for controls, whose places are in these bytes and no others.
	private final Map<ProjectPath, ProjectFiles.Content> read;
	// What each shader has chosen; the text has one of them per place.
	private final Map<ProjectPath, Map<Control.Key, double[]>> shaders;

	private OwnNumbers(List<Control> controls,
			Map<Control.Key, double[]> values,
			Map<ProjectPath, ProjectFiles.Content> read,
			Map<ProjectPath, Map<Control.Key, double[]>> shaders) {
		this.controls = controls;
		this.values = values;
		this.read = read;
		this.shaders = shaders;
	}

	/**
	 * The numbers of all of entries, as {@link #of} has those of one: where
	 * two chose differently for one place, the first is written.
	 */
	static OwnNumbers ofEach(PictureStore store, ProjectFiles files,
			Collection<ProjectPath> entries, boolean writable,
			Set<ProjectPath> unsaved, Builtins builtins) {
		Map<Control.Key, Control> controls = new LinkedHashMap<>();
		Map<Control.Key, double[]> values = new HashMap<>();
		Map<ProjectPath, ProjectFiles.Content> read = new HashMap<>();
		Map<ProjectPath, Map<Control.Key, double[]>> shaders =
				new LinkedHashMap<>();
		for (ProjectPath entry : entries) {
			OwnNumbers one = of(store, files, entry, writable, unsaved,
					builtins);
			for (Control control : one.controls) {
				controls.put(control.key(), control);
			}
			for (Map.Entry<Control.Key, double[]> value :
					one.values.entrySet()) {
				if (!values.containsKey(value.getKey())) {
					values.put(value.getKey(), value.getValue());
				}
			}
			read.putAll(one.read);
			shaders.putAll(one.shaders);
		}
		return new OwnNumbers(new ArrayList<>(controls.values()), values,
				read, shaders);
	}

	/** What each shader asked for has chosen; none where nothing is. */
	Map<ProjectPath, Map<Control.Key, double[]>> shaders() {
		return shaders;
	}

	/**
	 * The values kept in store for entry, as a build of files would start
	 * with them; nothing kept is changed. Where nothing is kept for entry,
	 * no file is read.
	 */
	static OwnNumbers of(PictureStore store, ProjectFiles files,
			ProjectPath entry, boolean writable, Set<ProjectPath> unsaved,
			Builtins builtins) {
		CapturedFiles read = new CapturedFiles(files, ProjectLimits.DEFAULT);
		List<Control> controls = new ArrayList<>();
		Map<Control.Key, double[]> values = ChosenValues.take(store, entry,
				() -> {
			controls.addAll(PassGraph.discover(read, entry,
					ProjectLimits.DEFAULT, builtins).controls);
			return controls;
		}, writable, unsaved, false);
		// Not the numbers of the files there was room for.
		for (SourceAssembly.Dependency used : read.dependencies()) {
			if (!used.marks() &&
					ProjectFiles.isNoMemory(read.read(used.path()))) {
				throw new OutOfMemoryError(ProjectFiles.NO_MEMORY.english());
			}
		}
		// Not the pictures, which would be held until a copy is written.
		Map<ProjectPath, ProjectFiles.Content> texts = new HashMap<>();
		for (Control control : controls) {
			texts.put(control.file(), read.contents().get(control.file()));
		}
		return new OwnNumbers(controls, values, texts, values.isEmpty()
				? Map.of() : Map.of(entry, values));
	}

	/** As fast as the clock goes: 1 where nothing was chosen. */
	float speed() {
		return ChosenValues.speed(values);
	}

	/** Whether {@link #into} changes the file at path. */
	boolean touches(ProjectPath path) {
		for (Control control : controls) {
			if (writes(control, path)) {
				return true;
			}
		}
		return false;
	}

	private boolean writes(Control control, ProjectPath path) {
		double[] value = values.get(control.key());
		return value != null && control.value() != null &&
				control.file().equals(path) &&
				!Arrays.equals(control.safe(value), control.safe(null));
	}

	/** Return the file at path, bytes for one without, with the numbers. */
	byte[] into(ProjectPath path, byte[] bytes) {
		if (!touches(path)) {
			return bytes;
		}
		return Room.whole(8L * read.get(path).bytes().length,
				() -> written(path));
	}

	private byte[] written(ProjectPath path) {
		StringBuilder text = new StringBuilder(new String(
				read.get(path).bytes(), StandardCharsets.UTF_8));
		for (Control control : controls) {
			if (!writes(control, path)) {
				continue;
			}
			int line = lineStart(text, control.line());
			text.replace(line + control.value().start(),
					line + control.value().end(), control.literal(
							control.safe(values.get(control.key()))));
		}
		return text.toString().getBytes(StandardCharsets.UTF_8);
	}

	// Lines end as SourceText.decode reads them: "\r\n", "\r" or "\n".
	private static int lineStart(CharSequence text, int line) {
		int at = 0;
		for (int n = 1; n < line; ++at) {
			char c = text.charAt(at);
			if (c == '\n' || c == '\r' && (at + 1 == text.length() ||
					text.charAt(at + 1) != '\n')) {
				++n;
			}
		}
		return at;
	}
}
