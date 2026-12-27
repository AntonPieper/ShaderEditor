package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import de.markusfisch.android.shadereditor.editor.Text;

/**
 * What an update of a library the app brings does to each file of a copy,
 * with the version the copy is of as the base (SPEC 8.1): what only one side
 * changed is taken from it, what both changed is merged line by line, and a
 * clash is the user's to decide.
 */
final class LibraryThreeWay {
	/**
	 * files: what the copy is to hold; told: the files that stay or are
	 * merged with what the user changed; lost: those whose changes go. Each
	 * by its path in the library. clashes: what both changed, which files
	 * and told have as far as it is decided.
	 */
	record Plan(Map<String, byte[]> files,
			Map<String, LibraryUpdate.State> told, Set<String> lost,
			List<HalfUpdate.Clash> clashes) {
	}

	/**
	 * What an update that was cut off had for a file: the hashes of what it
	 * was to write, of so many bytes, and of what was there before.
	 */
	record Made(String result, int length, String before) {
		/**
		 * Whether is, of that hash, was written in part: not every storage
		 * writes a file as a whole.
		 */
		boolean isPart(byte[] is, String hash) {
			return is.length < length && !hash.equals(result) &&
					!hash.equals(before);
		}
	}

	private LibraryThreeWay() {
	}

	/**
	 * mine is the copy, base the version it is of, theirs the one that comes,
	 * of the library name. made is what an update that was cut off made of
	 * the files: what it wrote is not merged again, what is not there is not
	 * one the user deleted, and what it wrote in part is not theirs. half
	 * has what was decided, in stored: a file with that is asked for again
	 * where the user changed the copy there, whatever it is now.
	 */
	static Plan of(String name, int version, Map<String, byte[]> mine,
			Map<String, byte[]> base, Map<String, byte[]> theirs,
			Map<String, Made> made, HalfUpdate half, ProjectStore stored)
			throws LibraryAdding.Refused {
		Plan plan = new Plan(new LinkedHashMap<>(), new HashMap<>(),
				new HashSet<>(), new ArrayList<>());
		Set<String> all = new TreeSet<>(mine.keySet());
		all.addAll(theirs.keySet());
		all.addAll(base.keySet());
		for (String file : all) {
			byte[] is = mine.get(file);
			byte[] was = base.get(file);
			byte[] comes = theirs.get(file);
			// A text the version has had is not the user's, nor is an empty one.
			byte[] held = is != null && was != null && (is.length == 0 ||
					LineMerge.same(is, was) ||
					BundledVersions.shipped(name, version, file, is)) ? was : is;
			byte[] result;
			Made done = made.get(file);
			String hash = done != null && is != null
					? hash(file, is) : "";
			if (done != null && hash.equals(done.result())) {
				result = is;
				if (!LineMerge.same(is, comes)) {
					plan.told.put(file, LibraryUpdate.State.KEPT);
				}
			} else if (done != null && (is == null || done.isPart(is, hash)) &&
					half.wrote(stored, file, comes, done.result(), is)
							!= null) {
				// Cut off while what was decided was written.
				result = half.wrote(stored, file, comes, done.result(), is);
				plan.told.put(file, LibraryUpdate.State.MERGED);
			} else if (done != null && is != null &&
					done.isPart(is, hash) &&
					!half.isDecided(stored, file)) {
				result = comes;
				if (comes == null || !LibraryUpdate.begins(comes, is) ||
						!done.result().equals(hash(file, comes))) {
					plan.lost.add(file);
				}
			} else if (is != null && comes != null &&
					half.isDecided(stored, file)) {
				HalfUpdate.Clash clash = half.clash(stored, file, is, comes);
				plan.clashes.add(clash);
				result = half.result(clash);
				plan.told.put(file, LineMerge.same(result, is)
						? LibraryUpdate.State.KEPT
						: LibraryUpdate.State.MERGED);
			} else if (was == null && comes == null &&
					hasTwin(file, theirs)) {
				// Not every storage has room for both names.
				result = null;
				plan.lost.add(file);
			} else if (is == null && (done != null || hasTwin(file, mine))) {
				result = comes;
			} else if (LineMerge.same(is, comes)) {
				result = is;
			} else if (Arrays.equals(held, was)) {
				result = comes;
			} else if (Arrays.equals(comes, was)) {
				result = is;
				if (is != null && was != null) {
					plan.told.put(file, LibraryUpdate.State.KEPT);
				}
			} else {
				byte[] merged = is != null && was != null && comes != null
						? LineMerge.merge(LineMerge.plain(was),
								LineMerge.plain(is), LineMerge.plain(comes))
						: null;
				if (merged != null) {
					merged = LineMerge.same(merged, is) ? is
							: LineMerge.ended(merged, comes);
				}
				if (merged == null && is != null &&
						(comes != null || !hasTwin(file, theirs))) {
					HalfUpdate.Clash clash = half.clash(stored, file, is,
							comes);
					plan.clashes.add(clash);
					merged = half.result(clash);
				} else if (merged == null && is != null) {
					plan.lost.add(file);
				}
				result = merged != null ? merged : comes;
				if (merged != null && merged != comes) {
					plan.told.put(file, Arrays.equals(merged, is)
							? LibraryUpdate.State.KEPT
							: LibraryUpdate.State.MERGED);
				}
			}
			if (result != null) {
				plan.files.put(file, result);
			}
		}
		return plan;
	}

	/** What a mark says of a file: the same whatever its line ends are. */
	static String hash(String file, byte[] content) {
		return BundledVersions.hash(file, LineMerge.plain(content));
	}

	// Whether the name of one of files is file but for its case.
	private static boolean hasTwin(String file, Map<String, byte[]> files) {
		for (String other : files.keySet()) {
			if (other.equalsIgnoreCase(file) && !other.equals(file)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Takes back from written the deletions the user made, of files that
	 * come, where a file that stays includes them: a file the user deleted
	 * stays deleted otherwise. deleted: those files, by their place, with
	 * what they hold.
	 */
	static void include(OpenProject.FolderTexts folder,
			Map<ProjectPath, byte[]> written,
			Map<ProjectPath, byte[]> deleted) {
		boolean found = !deleted.isEmpty();
		while (found) {
			found = false;
			Map<ProjectPath, Text> texts = new LinkedHashMap<>(folder.texts());
			for (Map.Entry<ProjectPath, byte[]> file : written.entrySet()) {
				String text = file.getValue() != null
						? SourceText.decode(file.getValue()) : null;
				if (text == null) {
					texts.remove(file.getKey());
				} else if (ShaderLanguage.of(file.getKey().toString()) ==
						ShaderLanguage.GLSL) {
					texts.put(file.getKey(), Text.of(text));
				}
			}
			for (Map.Entry<ProjectPath, Text> text : texts.entrySet()) {
				for (EditorLanguage.Named named : EditorLanguage.namedAt(
						ShaderLanguage.of(text.getKey().toString()),
						text.getKey(), text.getValue(), folder.files())) {
					byte[] bytes = deleted.remove(named.path());
					if (bytes != null) {
						written.put(named.path(), bytes);
						found = true;
					}
				}
			}
		}
	}
}
