package de.markusfisch.android.shadereditor.project;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.editor.Room;
import de.markusfisch.android.shadereditor.editor.Text;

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
			Map.of());

	private final List<Control> controls;
	private final Map<Control.Key, double[]> values;
	// As read for controls, whose places are in these bytes and no others.
	private final Map<ProjectPath, ProjectFiles.Content> read;

	private OwnNumbers(List<Control> controls,
			Map<Control.Key, double[]> values,
			Map<ProjectPath, ProjectFiles.Content> read) {
		this.controls = controls;
		this.values = values;
		this.read = read;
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
		return new OwnNumbers(controls, values, texts);
	}

	/**
	 * The numbers of what leaves with the files going (SPEC 3.3 rule 7).
	 * A number is written where every shader that reads its file shows it;
	 * where shared ones read it, those alone count. A file another shader
	 * draws as a pass is no reader of its own, unless it is shared or has
	 * something chosen. A shader reads what its build reads, so nothing
	 * more is walked, and nothing at all where only the one shared shader
	 * has a value. None at all without the memory to know every reader, or
	 * once that is not wanted.
	 */
	static OwnNumbers among(Source source, ProjectFiles files,
			Set<ProjectPath> shared, Collection<String> going,
			Builtins builtins, ShareList.Wanted wanted) {
		Map<ProjectPath, OwnNumbers> numbers = new LinkedHashMap<>();
		List<ProjectPath> tuned = new ArrayList<>();
		for (String name : going) {
			if (Naming.namesShader(name) &&
					ProjectPath.parse(name).isSuccess()) {
				ProjectPath path = ProjectPath.of(name);
				numbers.put(path, source.of(files, path));
				if (!numbers.get(path).values.isEmpty()) {
					tuned.add(path);
				}
			}
		}
		if (tuned.isEmpty()) {
			return NONE;
		} else if (shared.size() == 1 && tuned.size() == 1 &&
				shared.contains(tuned.get(0))) {
			return numbers.get(tuned.get(0));
		}
		ProjectFiles walk = files.walk();
		Map<ProjectPath, Set<ProjectPath>> reads = new LinkedHashMap<>();
		for (ProjectPath shader : numbers.keySet()) {
			if (!wanted.still()) {
				return NONE;
			}
			// One shader's files are held at a time.
			CapturedFiles read = Sharing.read(walk, shader, builtins);
			Set<ProjectPath> used = new HashSet<>();
			for (SourceAssembly.Dependency one : read.dependencies()) {
				if (ProjectFiles.isNoMemory(read.read(one.path()))) {
					return NONE;
				}
				if (!one.marks()) {
					used.add(one.path());
				}
			}
			ProjectFiles.Content content = read.contents().get(shader);
			String text = content != null
					? SourceText.decode(content.bytes()) : null;
			if (text != null && (EditorLanguage.runnable(
					ShaderLanguage.of(shader.toString()), Text.of(text)) ||
					shared.contains(shader) && tuned.contains(shader))) {
				reads.put(shader, used);
			}
		}
		Set<ProjectPath> drawn = new HashSet<>();
		for (Map.Entry<ProjectPath, Set<ProjectPath>> one : reads.entrySet()) {
			for (ProjectPath used : one.getValue()) {
				if (!used.equals(one.getKey()) && reads.containsKey(used)) {
					drawn.add(used);
				}
			}
		}
		Map<ProjectPath, List<ProjectPath>> readers = new HashMap<>();
		for (Map.Entry<ProjectPath, Set<ProjectPath>> one : reads.entrySet()) {
			ProjectPath shader = one.getKey();
			if (drawn.contains(shader) && !shared.contains(shader) &&
					!tuned.contains(shader)) {
				continue;
			}
			for (ProjectPath used : one.getValue()) {
				List<ProjectPath> of = readers.get(used);
				if (of == null) {
					readers.put(used, of = new ArrayList<>());
				}
				of.add(shader);
			}
		}
		List<Control> controls = new ArrayList<>();
		Map<Control.Key, double[]> values = new HashMap<>();
		Map<ProjectPath, ProjectFiles.Content> texts = new HashMap<>();
		for (ProjectPath shader : tuned) {
			OwnNumbers own = numbers.get(shader);
			for (Control control : own.controls) {
				double[] value = own.values.get(control.key());
				if (value != null && !values.containsKey(control.key()) &&
						agree(readers.get(control.file()), shared, numbers,
								control, value)) {
					controls.add(control);
					values.put(control.key(), value);
					texts.put(control.file(), own.read.get(control.file()));
				}
			}
		}
		return new OwnNumbers(controls, values, texts);
	}

	// Whether every reader that counts shows value: one without has the
	// author's.
	private static boolean agree(List<ProjectPath> readers,
			Set<ProjectPath> shared, Map<ProjectPath, OwnNumbers> numbers,
			Control control, double[] value) {
		if (readers == null) {
			return false;
		}
		boolean byShared = !Collections.disjoint(readers, shared);
		for (ProjectPath reader : readers) {
			if ((!byShared || shared.contains(reader)) && !Arrays.equals(
					control.safe(numbers.get(reader).values
							.get(control.key())), control.safe(value))) {
				return false;
			}
		}
		return true;
	}

	/** What was chosen, for a copy to keep where no text says it. */
	Map<Control.Key, double[]> values() {
		return values;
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
