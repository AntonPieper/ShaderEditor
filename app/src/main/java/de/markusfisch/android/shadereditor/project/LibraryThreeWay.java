package de.markusfisch.android.shadereditor.project;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import de.markusfisch.android.shadereditor.editor.Text;

/**
 * What an update of a library the app brings does to each file of a copy,
 * with the version the copy is of as the base (SPEC 8.1): what only one side
 * changed is taken from it, what both changed is merged line by line, and a
 * clash goes to the new version.
 */
final class LibraryThreeWay {
	/**
	 * files: what the copy is to hold; told: the files that stay or are
	 * merged with what the user changed; lost: those whose changes go. Each
	 * by its path in the library.
	 */
	record Plan(Map<String, byte[]> files,
			Map<String, LibraryUpdate.State> told, Set<String> lost) {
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
	 * one the user deleted, and what it wrote in part is not theirs.
	 */
	static Plan of(String name, int version, Map<String, byte[]> mine,
			Map<String, byte[]> base, Map<String, byte[]> theirs,
			Map<String, Made> made) {
		Plan plan = new Plan(new LinkedHashMap<>(), new HashMap<>(),
				new HashSet<>());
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
			} else if (done != null && is != null &&
					done.isPart(is, hash)) {
				result = comes;
				if (comes == null || !LibraryUpdate.begins(comes, is) ||
						!done.result().equals(hash(file, comes))) {
					plan.lost.add(file);
				}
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
				result = merged != null ? merged : comes;
				if (merged != null) {
					plan.told.put(file, Arrays.equals(merged, is)
							? LibraryUpdate.State.KEPT
							: LibraryUpdate.State.MERGED);
				} else if (is != null) {
					plan.lost.add(file);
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
