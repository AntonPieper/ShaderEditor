package de.markusfisch.android.shadereditor.project;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import de.markusfisch.android.shadereditor.project.LibraryUpdate.State;

/**
 * What a ZIP would do to the folder an earlier one was unpacked into, by the
 * rules of a library's update ({@link LibraryThreeWay}) with the earlier ZIP
 * as the base; nothing is written. What is no text is told apart by its
 * revision, read as a stream, and is taken whole from one side.
 *
 * @param files  what becomes of each file: CHANGES where only the ZIP changed
 *               it, KEPT where only the user did, also by deleting it, MERGED
 *               where both did, NEW, GOES; not one that nobody changed
 * @param merged what the folder is to hold, see {@link #isWhole}; a text of
 *               clashes is not to be written before it is decided
 * @param values what stays chosen for the controls of each shader: a number
 *               that comes with the ZIP is not one the user typed after it
 * @param controls those each of these shaders has then
 * @param seen   the revision of each file as it was reckoned with
 * @param had    the values chosen then, see ChosenValues.held
 * @param half   what is decided of what both changed
 * @param dropped the files of which what was decided goes, as the user
 *               changed or deleted them since
 */
record ZipUpdate(Map<String, State> files, LibraryThreeWay.Plan merged,
		Map<ProjectPath, Map<Control.Key, Control.Value>> values,
		Map<ProjectPath, List<Control>> controls,
		Map<String, String> seen, String had, HalfUpdate half,
		Set<String> dropped) {
	/** Of came, as it was found in files and store, with zip. */
	static ZipUpdate of(PictureStore store, ProjectStore files,
			ZipRecord came, ZipRecord zip, Builtins builtins)
			throws LibraryAdding.Refused {
		ProjectPath folder = came.folder();
		ProjectStore walk = files.walk();
		Map<String, byte[]> there = new TreeMap<>();
		Sharing.add(walk, folder, there, new ArrayList<>(),
				Integer.MAX_VALUE, null);
		Map<String, byte[]> mine = new HashMap<>();
		Map<String, byte[]> base = new HashMap<>();
		Map<String, byte[]> theirs = new HashMap<>();
		Map<String, String> seen = new HashMap<>();
		Set<String> all = new TreeSet<>(came.files().keySet());
		all.addAll(zip.files().keySet());
		// What cannot be listed stands for its files, the folder itself too.
		if (there.containsKey(folder.toString())) {
			throw unread(folder.toString());
		}
		for (String path : there.keySet()) {
			String file = path.substring(folder.toString().length() + 1);
			if (all.contains(file)) {
				continue;
			} else if (!walk.isFile(ProjectPath.of(path))) {
				throw unread(path);
			}
			for (String other : all) {
				// Else what the user changed in it would go.
				if (other.equalsIgnoreCase(file) && !there.containsKey(
						folder + "/" + other)) {
					throw new LibraryAdding.Refused(Said.of(
							Said.Kind.NAME_TAKEN_ALIKE, path));
				}
			}
			mine.put(file, whole(""));
		}
		for (String file : all) {
			ProjectPath path = LibraryUpdate.below(folder, file);
			boolean text = isText(came, file) && isText(zip, file);
			if (there.containsKey(path.toString())) {
				byte[] is = text && walk.read(path, ZipRecord.TEXTS) instanceof
						ProjectFiles.Content read ? read.bytes() : null;
				// A library's update takes an empty one for no change.
				text = is != null && is.length > 0 && LineMerge.isText(is);
				String digest = text ? "" : walk.digest(path);
				if (digest == null) {
					throw unread(path.toString());
				}
				mine.put(file, text ? is : whole(digest));
				seen.put(file, text ? ProjectFiles.revision(is) : digest);
			}
			put(base, came, file, text);
			put(theirs, zip, file, text);
		}
		HalfUpdate half = HalfUpdate.byZip(files, folder,
				ProjectFiles.revision((new TreeMap<>(came.files()) + "\n" +
						new TreeMap<>(zip.files())).getBytes(
						StandardCharsets.UTF_8)), came, zip);
		LibraryThreeWay.Plan plan = LibraryThreeWay.of("", 0, mine, base,
				theirs, half, files);
		Map<ProjectPath, List<Control>> controls = new HashMap<>();
		String had;
		try {
			had = ChosenValues.held(store, folder);
		} catch (IOException e) {
			throw new LibraryAdding.Refused(StoreProblem.said(e));
		}
		return new ZipUpdate(states(mine, base, theirs, plan), plan,
				values(store, files, folder, plan, builtins, controls),
				controls, seen, had, half,
				half.dropped(files, plan));
	}

	/** Whether content of {@link #merged} only says which side it is of. */
	static boolean isWhole(byte[] content) {
		return content.length > 0 && content[0] == 0;
	}

	/** Whether comes, one of {@link #merged}, is file as zip has it. */
	static boolean takes(byte[] comes, ZipRecord zip, String file) {
		return Arrays.equals(comes, whole(zip.files().get(file)));
	}

	private static byte[] whole(String revision) {
		return ("\0" + revision).getBytes(StandardCharsets.UTF_8);
	}

	private static boolean isText(ZipRecord zip, String file) {
		return zip.texts().containsKey(file) || !zip.files().containsKey(file);
	}

	private static void put(Map<String, byte[]> side, ZipRecord zip,
			String file, boolean text) {
		if (zip.files().containsKey(file)) {
			side.put(file, text ? zip.texts().get(file)
					: whole(zip.files().get(file)));
		}
	}

	private static LibraryAdding.Refused unread(String path) {
		return new LibraryAdding.Refused(Said.of(Said.Kind.NOT_READ, path));
	}

	private static Map<String, State> states(Map<String, byte[]> mine,
			Map<String, byte[]> base, Map<String, byte[]> theirs,
			LibraryThreeWay.Plan plan) {
		Map<String, State> states = new TreeMap<>();
		Set<String> all = new TreeSet<>(mine.keySet());
		all.addAll(theirs.keySet());
		for (String file : all) {
			byte[] is = mine.get(file);
			byte[] result = plan.files().get(file);
			if (plan.told().get(file) == State.MERGED &&
					!LineMerge.same(result, theirs.get(file))) {
				states.put(file, State.MERGED);
			} else if (!LineMerge.same(result, is)) {
				states.put(file, result == null ? State.GOES
						: is == null ? State.NEW : State.CHANGES);
			} else if (!LineMerge.same(is, theirs.get(file)) &&
					!LineMerge.same(is, base.get(file))) {
				states.put(file, State.KEPT);
			}
		}
		for (HalfUpdate.Clash clash : plan.clashes()) {
			states.put(clash.file(), clash.open() == 0 && LineMerge.same(
					plan.files().get(clash.file()), clash.yours())
					? State.KEPT : State.MERGED);
		}
		return states;
	}

	// First as the folder is, where a number typed since ends a value, then
	// those left against the numbers to come.
	private static Map<ProjectPath, Map<Control.Key, Control.Value>> values(
			PictureStore store, ProjectFiles files, ProjectPath folder,
			LibraryThreeWay.Plan plan, Builtins builtins,
			Map<ProjectPath, List<Control>> controls) {
		String top = folder + "/";
		ProjectFiles after = path -> {
			byte[] text = !path.toString().startsWith(top) ? whole("")
					: plan.files().get(path.toString().substring(
							top.length()));
			return text == null ? null : isWhole(text) ? files.read(path)
					: new ProjectFiles.Content(text,
							ProjectFiles.revision(text));
		};
		Map<ProjectPath, Map<Control.Key, Control.Value>> values = new HashMap<>();
		for (ProjectPath shader : ChosenValues.shaders(store,
				new Journal.Move(folder, null))) {
			List<Control> comes = controls(after, shader, builtins);
			controls.put(shader, comes);
			Map<Control.Key, Control.Value> held = ChosenValues.take(store, shader,
					() -> comes, false, Set.of(), false);
			held.keySet().retainAll(ChosenValues.take(store, shader,
					() -> controls(files, shader, builtins), true, Set.of(),
					false).keySet());
			values.put(shader, held);
		}
		return values;
	}

	private static List<Control> controls(ProjectFiles files,
			ProjectPath shader, Builtins builtins) {
		return PassGraph.discover(new CapturedFiles(files,
				ProjectLimits.DEFAULT), shader, ProjectLimits.DEFAULT,
				builtins).controls;
	}
}
