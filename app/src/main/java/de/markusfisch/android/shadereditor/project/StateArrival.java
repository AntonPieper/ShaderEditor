package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Where a shared state goes: to the shader of the same files, of the library
 * first, else of the examples, else the files are added to the library as a
 * shader of their own, as Import library adds them. The same files are those
 * the ZIP has at the same places, byte for byte, also where the shader got a
 * number behind its name because another had it: somebody who is sent the
 * same again has it there. Of a manifest what is sent of it is compared. Use
 * it on the queue the projects work on.
 */
final class StateArrival {
	/**
	 * @param examples whether it is a file of the examples, else of the
	 *                 library
	 * @param entry    the file that runs
	 * @param values   what the state keeps, under the names it has there
	 * @param added    whether the shader is new
	 */
	record Place(boolean examples, ProjectPath entry,
			Map<String, KeptStore.Value> values, boolean added,
			Said problem) {
		private static Place refused(Said problem) {
			return new Place(false, null, null, false, problem);
		}
	}

	private StateArrival() {
	}

	/** examples may be null. */
	static Place place(LibraryImport.Archive archive, Library library,
			ProjectFiles examples) {
		Said barrier = library.enter();
		if (barrier != null) {
			return Place.refused(barrier);
		}
		SharedState state = archive.state();
		String entry = state.entry().toString();
		Map<ProjectPath, byte[]> files = new LinkedHashMap<>();
		try {
			for (LibraryImport.Staged staged : archive.files()) {
				files.put(staged.path(), bytes(staged));
			}
		} catch (java.io.IOException e) {
			return Place.refused(Said.of(Said.Kind.NO_ROOM_TO_UNPACK));
		} catch (OutOfMemoryError e) {
			return Place.refused(Said.of(Said.Kind.OUT_OF_MEMORY));
		}
		String unit = unit(files, entry);
		ProjectStore own = library.files();
		for (String there : candidates(own, unit)) {
			if (matches(own, files, unit, there)) {
				return placed(false, state, unit, there, false);
			}
		}
		if (examples != null && matches(examples, files, unit, unit)) {
			return placed(true, state, unit, unit, false);
		}
		Library.Imported imported = library.add(archive);
		if (imported.problem() != null) {
			return Place.refused(imported.problem());
		}
		Map<ProjectPath, ProjectPath> renamed = imported.renamed();
		ProjectPath there = renamed.get(ProjectPath.of(unit));
		return placed(false, state, unit,
				there != null ? there.toString() : unit, imported.shaders() > 0);
	}

	private static Place placed(boolean examples, SharedState state,
			String unit, String there, boolean added) {
		Map<String, KeptStore.Value> values = new LinkedHashMap<>();
		for (Map.Entry<String, KeptStore.Value> value :
				state.values().entrySet()) {
			String name = value.getKey();
			int end = name.indexOf('\n');
			values.put(moved(name.substring(0, end), unit, there) +
					name.substring(end), value.getValue());
		}
		return new Place(examples, ProjectPath.of(
				moved(state.entry().toString(), unit, there)), values, added,
				null);
	}

	private static byte[] bytes(LibraryImport.Staged staged)
			throws java.io.IOException {
		var out = new java.io.ByteArrayOutputStream();
		staged.writeTo(out);
		return out.toByteArray();
	}

	// What gets another name when the shader is taken: the outermost folder
	// that holds main.frag or a manifest, else the file itself.
	private static String unit(Map<ProjectPath, byte[]> files, String entry) {
		for (int slash = entry.indexOf('/'); slash > -1;
				slash = entry.indexOf('/', slash + 1)) {
			String folder = entry.substring(0, slash + 1);
			if (files.containsKey(ProjectPath.of(folder +
					ProjectManifest.MAIN)) || files.containsKey(
					ProjectPath.of(folder + ProjectManifest.FILE))) {
				return entry.substring(0, slash);
			}
		}
		return entry;
	}

	private static String moved(String path, String unit, String there) {
		return path.equals(unit) ? there
				: path.startsWith(unit + "/")
				? there + path.substring(unit.length()) : path;
	}

	// unit itself first, then those with a number.
	private static List<String> candidates(ProjectStore files, String unit) {
		List<String> candidates = new ArrayList<>(Arrays.asList(unit));
		int slash = unit.lastIndexOf('/');
		String folder = slash > -1 ? unit.substring(0, slash) : null;
		String name = unit.substring(slash + 1);
		int dot = name.lastIndexOf('.');
		var numbered = Pattern.compile(Pattern.quote(dot > 0
				? name.substring(0, dot) : name) + " [0-9]{1,6}" +
				Pattern.quote(dot > 0 ? name.substring(dot) : ""));
		if (files.list(folder != null ? ProjectPath.of(folder) : null)
				instanceof ProjectStore.Entries entries) {
			for (ProjectStore.Entry entry : entries.entries()) {
				if (numbered.matcher(entry.name()).matches()) {
					candidates.add(folder != null
							? folder + "/" + entry.name() : entry.name());
				}
			}
		}
		return candidates;
	}

	private static boolean matches(ProjectFiles in,
			Map<ProjectPath, byte[]> files, String unit, String there) {
		for (Map.Entry<ProjectPath, byte[]> file : files.entrySet()) {
			String path = file.getKey().toString();
			var found = in.read(ProjectPath.of(moved(path, unit, there)),
					file.getValue().length + (1L << 16));
			if (!(found instanceof ProjectFiles.Content content) ||
					!Arrays.equals(Sharing.isManifest(path)
							? Sharing.sent(content.bytes()) : content.bytes(),
							file.getValue())) {
				return false;
			}
		}
		return true;
	}
}
