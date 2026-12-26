package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Where a shared state goes: to the shader of the same files, of the library
 * first, else of the examples, else the files are added to the library as a
 * shader of their own. The same files are all those the ZIP has, byte for
 * byte, at the same places, also where the shader got a number behind its
 * name because another had it, or a folder of its own: somebody who is sent
 * the same again has it there. Of a manifest what is sent of it is compared.
 * The files are added as Import library adds them; where one of them beside
 * the shader is there with other bytes, the shader would read that one, so
 * all of them go into a new folder instead. One file at a time is in memory.
 * Use it on the queue the projects work on.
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
		String unit = unit(archive, entry);
		boolean folder = !unit.equals(entry);
		ProjectStore own = library.files();
		String stem = unit.substring(unit.lastIndexOf('/') + 1);
		if (!folder && stem.lastIndexOf('.') > 0) {
			stem = stem.substring(0, stem.lastIndexOf('.'));
		}
		try {
			for (String there : candidates(own, unit, folder)) {
				if (matches(own, archive, "", unit, there)) {
					return placed(false, state, "", unit, there, false);
				}
			}
			for (String under : candidates(own, stem, true)) {
				if (matches(own, archive, under + "/", unit, unit)) {
					return placed(false, state, under + "/", unit, unit,
							false);
				}
			}
			if (examples != null &&
					matches(examples, archive, "", unit, unit)) {
				return placed(true, state, "", unit, unit, false);
			}
			String under = clashes(own, archive, unit)
					? unused(own, stem) + "/" : "";
			Library.Imported imported = library.add(under.isEmpty()
					? archive : below(archive, under));
			if (imported.problem() != null) {
				return Place.refused(imported.problem());
			}
			ProjectPath renamed = imported.renamed().get(
					ProjectPath.of(under + unit));
			String there = renamed != null
					? renamed.toString().substring(under.length()) : unit;
			return placed(false, state, under, unit, there,
					imported.shaders() > 0);
		} catch (IOException e) {
			return Place.refused(Said.of(Said.Kind.NO_ROOM_TO_UNPACK));
		} catch (OutOfMemoryError e) {
			return Place.refused(Said.of(Said.Kind.OUT_OF_MEMORY));
		}
	}

	private static Place placed(boolean examples, SharedState state,
			String under, String unit, String there, boolean added) {
		Map<String, KeptStore.Value> values = new LinkedHashMap<>();
		for (Map.Entry<String, KeptStore.Value> value :
				state.values().entrySet()) {
			String name = value.getKey();
			int end = name.indexOf('\n');
			values.put(under + moved(name.substring(0, end), unit, there) +
					name.substring(end), value.getValue());
		}
		return new Place(examples, ProjectPath.of(
				under + moved(state.entry().toString(), unit, there)), values,
				added, null);
	}

	// What gets another name when the shader is taken: the outermost folder
	// that holds main.frag or a manifest, else the file itself.
	private static String unit(LibraryImport.Archive archive, String entry) {
		Set<String> files = new HashSet<>();
		for (LibraryImport.Staged staged : archive.files()) {
			files.add(staged.path().toString());
		}
		for (int slash = entry.indexOf('/'); slash > -1;
				slash = entry.indexOf('/', slash + 1)) {
			String folder = entry.substring(0, slash + 1);
			if (files.contains(folder + ProjectManifest.MAIN) ||
					files.contains(folder + ProjectManifest.FILE)) {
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

	// unit itself first, then those with a number, which a folder has at its
	// end and a file before its ending.
	private static List<String> candidates(ProjectStore files, String unit,
			boolean folder) {
		List<String> candidates = new ArrayList<>(Arrays.asList(unit));
		int slash = unit.lastIndexOf('/');
		String in = slash > -1 ? unit.substring(0, slash) : null;
		String name = unit.substring(slash + 1);
		int dot = folder ? -1 : name.lastIndexOf('.');
		var numbered = Pattern.compile(Pattern.quote(dot > 0
				? name.substring(0, dot) : name) + " [0-9]{1,6}" +
				Pattern.quote(dot > 0 ? name.substring(dot) : ""));
		for (String there : names(files, in)) {
			if (numbered.matcher(there).matches()) {
				candidates.add(in != null ? in + "/" + there : there);
			}
		}
		return candidates;
	}

	private static List<String> names(ProjectStore files, String folder) {
		List<String> names = new ArrayList<>();
		if (files.list(folder != null ? ProjectPath.of(folder) : null)
				instanceof ProjectStore.Entries entries) {
			for (ProjectStore.Entry entry : entries.entries()) {
				names.add(entry.name());
			}
		}
		return names;
	}

	private static String unused(ProjectStore files, String stem) {
		return new Naming(names(files, null)).unused(stem, "");
	}

	// Whether something beside unit is there with other bytes.
	private static boolean clashes(ProjectStore files,
			LibraryImport.Archive archive, String unit) throws IOException {
		for (LibraryImport.Staged staged : archive.files()) {
			String path = staged.path().toString();
			if (!path.equals(unit) && !path.startsWith(unit + "/") &&
					files.exists(staged.path()) &&
					!same(files, path, staged)) {
				return true;
			}
		}
		return false;
	}

	private static LibraryImport.Archive below(LibraryImport.Archive archive,
			String under) {
		List<LibraryImport.Staged> files = new ArrayList<>();
		for (LibraryImport.Staged staged : archive.files()) {
			files.add(new LibraryImport.Staged(
					ProjectPath.of(under + staged.path()), staged.file(),
					staged.modified()));
		}
		List<ProjectPath> folders = new ArrayList<>();
		for (ProjectPath folder : archive.folders()) {
			folders.add(ProjectPath.of(under + folder));
		}
		return new LibraryImport.Archive(files, folders,
				LibraryArchive.Facts.NONE, archive.hidden(), archive.state());
	}

	private static boolean matches(ProjectFiles in,
			LibraryImport.Archive archive, String under, String unit,
			String there) throws IOException {
		for (LibraryImport.Staged staged : archive.files()) {
			if (!same(in, under + moved(staged.path().toString(), unit, there),
					staged)) {
				return false;
			}
		}
		return true;
	}

	private static boolean same(ProjectFiles in, String path,
			LibraryImport.Staged staged) throws IOException {
		var found = in.read(ProjectPath.of(path),
				staged.file().length() + (1L << 16));
		if (!(found instanceof ProjectFiles.Content content)) {
			return false;
		}
		var bytes = new ByteArrayOutputStream();
		staged.writeTo(bytes);
		return Arrays.equals(Sharing.isManifest(path)
				? Sharing.sent(content.bytes()) : content.bytes(),
				bytes.toByteArray());
	}
}
