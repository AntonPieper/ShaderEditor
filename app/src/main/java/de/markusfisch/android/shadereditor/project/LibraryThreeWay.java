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

	private LibraryThreeWay() {
	}

	/**
	 * mine is the copy, base the version it is of, theirs the one that comes,
	 * of the library name.
	 */
	static Plan of(String name, Map<String, byte[]> mine,
			Map<String, byte[]> base, Map<String, byte[]> theirs) {
		Plan plan = new Plan(new LinkedHashMap<>(), new HashMap<>(),
				new HashSet<>());
		Set<String> all = new TreeSet<>(mine.keySet());
		all.addAll(theirs.keySet());
		all.addAll(base.keySet());
		for (String file : all) {
			byte[] is = mine.get(file);
			byte[] was = base.get(file);
			byte[] comes = theirs.get(file);
			// A text the app has had is not the user's.
			byte[] held = is != null && was != null &&
					BundledVersions.shipped(name, is) ? was : is;
			byte[] result;
			if (was == null && comes == null && twin(file, theirs) != null) {
				// Not every storage has room for both names.
				result = null;
				if (!BundledVersions.shipped(name, is)) {
					plan.lost.add(file);
				}
			} else if (is == null && twin(file, mine) != null) {
				result = comes;
			} else if (Arrays.equals(is, comes) || Arrays.equals(held, was)) {
				result = comes;
			} else if (Arrays.equals(comes, was)) {
				result = is;
				if (is != null && was != null) {
					plan.told.put(file, LibraryUpdate.State.KEPT);
				}
			} else {
				byte[] merged = is != null && was != null && comes != null
						? merge(was, is, comes) : null;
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

	// The other of files whose name is file but for its case, or null.
	private static String twin(String file, Map<String, byte[]> files) {
		for (String other : files.keySet()) {
			if (other.equalsIgnoreCase(file) && !other.equals(file)) {
				return other;
			}
		}
		return null;
	}

	// An update that was cut off runs again, on what it has merged: that is
	// the merge of comes with what is left of it without comes, and stays.
	private static byte[] merge(byte[] was, byte[] is, byte[] comes) {
		byte[] own = LineMerge.merge(comes, is, was);
		return own != null &&
				Arrays.equals(LineMerge.merge(was, own, comes), is)
				? is : LineMerge.merge(was, is, comes);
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
