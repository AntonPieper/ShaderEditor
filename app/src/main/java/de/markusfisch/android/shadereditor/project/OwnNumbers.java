package de.markusfisch.android.shadereditor.project;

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
import java.util.Set;

import de.markusfisch.android.shadereditor.editor.Room;
import de.markusfisch.android.shadereditor.editor.Text;

/**
 * What somebody chose for the controls of a shader, as its own numbers in
 * the text of what leaves (SPEC 3.3): a copy, what is shared and what the
 * wallpaper shows. Only the characters of the author's value change, so
 * line endings, tabs and comments stay. The speed of the clock is no
 * number of the text. A photo goes along as a file of its own, which the
 * text names.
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
	private final Map<Control.Key, Control.Value> values;
	// As read for controls, whose places are in these bytes and no others.
	private final Map<ProjectPath, ProjectFiles.Content> read;

	private OwnNumbers(List<Control> controls,
			Map<Control.Key, Control.Value> values,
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
		Map<Control.Key, Control.Value> values = ChosenValues.take(store, entry,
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
	 * values, chosen for the controls of preparation, for a copy of the very
	 * files it read; speed: of the clock, where values has none.
	 */
	static OwnNumbers turned(Preparation preparation,
			Map<Control.Key, Control.Value> values, float speed) {
		List<Control> controls = preparation.plan() != null
				? preparation.plan().controls()
				: List.of();
		Map<Control.Key, Control.Value> all = new HashMap<>(values);
		Map<ProjectPath, ProjectFiles.Content> texts = new HashMap<>();
		for (Control control : controls) {
			texts.put(control.file(), preparation.files().get(control.file()));
			if (control.kind() == Control.Kind.SPEED &&
					!values.containsKey(control.key())) {
				all.put(control.key(), Control.Value.of(speed));
			}
		}
		return new OwnNumbers(controls, all, texts);
	}

	/**
	 * The numbers of what leaves with the files going (SPEC 3.3 rule 7):
	 * those of the shared shaders, to which those of others are added for
	 * the files no shared one reads. Whatever goes wrong with the others,
	 * also being no longer wanted, leaves the shared ones' as they are.
	 */
	static OwnNumbers among(Source source, ProjectFiles files,
			Set<ProjectPath> shared, Collection<String> going,
			Builtins builtins, ShareList.Wanted wanted) {
		OwnNumbers mine = ofShared(source, files, shared, builtins);
		try {
			return withOthers(mine, source, files, shared, going, builtins,
					wanted);
		} catch (RuntimeException | OutOfMemoryError e) {
			return mine;
		}
	}

	// One shared shader has its numbers, and nothing more is read. Several
	// have those that every one that reads the file shows.
	private static OwnNumbers ofShared(Source source, ProjectFiles files,
			Set<ProjectPath> shared, Builtins builtins) {
		Map<ProjectPath, OwnNumbers> numbers = new LinkedHashMap<>();
		for (ProjectPath shader : shared) {
			numbers.put(shader, source.of(files, shader));
		}
		if (numbers.size() < 2) {
			return numbers.isEmpty() ? NONE
					: numbers.values().iterator().next();
		}
		Set<ProjectPath> runs = new HashSet<>();
		Map<ProjectPath, Set<ProjectPath>> reads = reads(files.walk(), shared,
				builtins, runs, () -> true, false);
		// Not a number that one of them may not show.
		return reads == null ? NONE : NONE.plus(numbers,
				readers(reads, runs, numbers), Set.of());
	}

	private static OwnNumbers withOthers(OwnNumbers mine, Source source,
			ProjectFiles files, Set<ProjectPath> shared,
			Collection<String> going, Builtins builtins,
			ShareList.Wanted wanted) {
		Map<ProjectPath, OwnNumbers> numbers = new LinkedHashMap<>();
		boolean any = false;
		for (String name : going) {
			if (Naming.namesShader(name) &&
					ProjectPath.parse(name).isSuccess() &&
					!shared.contains(ProjectPath.of(name))) {
				ProjectPath path = ProjectPath.of(name);
				numbers.put(path, source.of(files, path));
				any |= numbers.get(path).tuned();
			}
		}
		if (!any) {
			return mine;
		}
		ProjectFiles walk = files.walk();
		Set<ProjectPath> runs = new HashSet<>();
		Map<ProjectPath, Set<ProjectPath>> own = reads(walk, shared, builtins,
				runs, wanted, true);
		Map<ProjectPath, Set<ProjectPath>> reads = reads(walk,
				numbers.keySet(), builtins, runs, wanted, true);
		if (own == null || reads == null) {
			return mine;
		}
		Set<ProjectPath> taken = new HashSet<>();
		for (Set<ProjectPath> used : own.values()) {
			taken.addAll(used);
		}
		return mine.plus(numbers, readers(reads, runs, numbers), taken);
	}

	// What the build of each of shaders reads, those somebody can run also
	// into runs. Null without the memory to know it, where strict also with
	// a file that cannot be read, or once it is not wanted. A picture that
	// is not read hides no reader: it includes nothing.
	private static Map<ProjectPath, Set<ProjectPath>> reads(ProjectFiles walk,
			Collection<ProjectPath> shaders, Builtins builtins,
			Set<ProjectPath> runs, ShareList.Wanted wanted, boolean strict) {
		Map<ProjectPath, Set<ProjectPath>> reads = new LinkedHashMap<>();
		for (ProjectPath shader : shaders) {
			if (!wanted.still()) {
				return null;
			}
			// One shader's files are held at a time.
			CapturedFiles read = Sharing.read(walk, shader, builtins);
			Set<ProjectPath> used = new HashSet<>();
			for (SourceAssembly.Dependency one : read.dependencies()) {
				ProjectFiles.Read file = read.read(one.path());
				if (FileKind.hint(one.path().getFileName(), null) !=
						FileKind.PICTURE && (ProjectFiles.isNoMemory(file) ||
						strict && file instanceof ProjectFiles.Failed)) {
					return null;
				}
				if (!one.marks()) {
					used.add(one.path());
				}
			}
			reads.put(shader, used);
			ProjectFiles.Content content = read.contents().get(shader);
			String text = content != null
					? SourceText.decode(content.bytes()) : null;
			if (text != null && EditorLanguage.runnable(
					ShaderLanguage.of(shader.toString()), Text.of(text))) {
				runs.add(shader);
			}
		}
		return reads;
	}

	// Who reads each file, of the shaders somebody runs: not a file that
	// another of them draws as a pass and that has nothing chosen.
	private static Map<ProjectPath, List<OwnNumbers>> readers(
			Map<ProjectPath, Set<ProjectPath>> reads, Set<ProjectPath> runs,
			Map<ProjectPath, OwnNumbers> numbers) {
		Set<ProjectPath> drawn = new HashSet<>();
		for (Map.Entry<ProjectPath, Set<ProjectPath>> one : reads.entrySet()) {
			for (ProjectPath used : one.getValue()) {
				if (runs.contains(one.getKey()) &&
						!used.equals(one.getKey())) {
					drawn.add(used);
				}
			}
		}
		Map<ProjectPath, List<OwnNumbers>> readers = new HashMap<>();
		for (Map.Entry<ProjectPath, Set<ProjectPath>> one : reads.entrySet()) {
			OwnNumbers own = numbers.get(one.getKey());
			if (!own.tuned() && (!runs.contains(one.getKey()) ||
					drawn.contains(one.getKey()))) {
				continue;
			}
			for (ProjectPath used : one.getValue()) {
				List<OwnNumbers> of = readers.get(used);
				if (of == null) {
					readers.put(used, of = new ArrayList<>());
				}
				of.add(own);
			}
		}
		return readers;
	}

	// The speed is no number of a text.
	private boolean tuned() {
		for (Control.Key key : values.keySet()) {
			if (!key.constant().equals(Control.TIME)) {
				return true;
			}
		}
		return false;
	}

	// These with every number of others that all readers of its file show,
	// none in a file of taken.
	private OwnNumbers plus(Map<ProjectPath, OwnNumbers> others,
			Map<ProjectPath, List<OwnNumbers>> readers,
			Set<ProjectPath> taken) {
		List<Control> all = new ArrayList<>(controls);
		Map<Control.Key, Control.Value> chosen = new HashMap<>(values);
		Map<ProjectPath, ProjectFiles.Content> texts = new HashMap<>(read);
		for (OwnNumbers other : others.values()) {
			for (Control control : other.controls) {
				Control.Value value = other.values.get(control.key());
				if (value != null && !chosen.containsKey(control.key()) &&
						!taken.contains(control.file()) &&
						agree(readers.get(control.file()), control, value)) {
					all.add(control);
					chosen.put(control.key(), value);
					texts.put(control.file(), other.read.get(control.file()));
				}
			}
		}
		return new OwnNumbers(all, chosen, texts);
	}

	// Whether every reader shows value: one without has the author's.
	private static boolean agree(List<OwnNumbers> readers, Control control,
			Control.Value value) {
		if (readers == null) {
			return false;
		}
		for (OwnNumbers reader : readers) {
			if (!control.safe(reader.values.get(control.key()))
					.equals(control.safe(value))) {
				return false;
			}
		}
		return true;
	}

	/** What was chosen, for a copy to keep where no text says it. */
	Map<Control.Key, Control.Value> values() {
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

	/**
	 * The photos that go along, each where the text names it then: those of
	 * the file or folder in, or all for null.
	 */
	Map<ProjectPath, File> photos(ProjectPath in) {
		Journal.Move of = in != null ? new Journal.Move(in, null) : null;
		Map<ProjectPath, File> photos = new LinkedHashMap<>();
		for (Control control : controls) {
			Control.Value value = control.safe(values.get(control.key()));
			if (value.photo() != null && writes(control, control.file()) &&
					(of == null || of.touches(control.file()))) {
				photos.put(control.at(value), value.photo());
			}
		}
		return photos;
	}

	/** The bytes of photo, which goes to at. */
	static byte[] photo(ProjectPath at, File photo) throws IOException {
		byte[] bytes = StateFile.read(photo);
		if (bytes == null) {
			throw new StoreProblem(ProjectStore.Refusal.ABSENT,
					Said.Kind.NOT_READ, at.toString());
		}
		return bytes;
	}

	private boolean writes(Control control, ProjectPath path) {
		Control.Value value = values.get(control.key());
		return value != null && control.value() != null &&
				control.file().equals(path) &&
				!control.safe(value).equals(control.safe(null));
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
