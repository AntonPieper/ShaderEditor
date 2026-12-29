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
	 * was to write, of that {@link LineMerge#length}, and of what was there
	 * before.
	 */
	record Made(String result, int length, String before) {
		/**
		 * Whether is, of that hash, was written in part: not every storage
		 * writes a file as a whole.
		 */
		boolean isPart(byte[] is, String hash) {
			return LineMerge.length(is) < length && !hash.equals(result) &&
					!hash.equals(before);
		}
	}

	private LibraryThreeWay() {
	}

	/**
	 * mine is the copy, base the version it is of, theirs the one that comes,
	 * of the library name. made is what an update that was cut off made of the
	 * files: what it wrote is not merged again, what was not there before is
	 * not one the user deleted, and what it wrote in part is not theirs: of a
	 * file with something decided mine has the whole one already. half has what
	 * was decided, in stored: a file with that is asked for again where the
	 * user changed the copy there, whatever it is now. Of a library of one's
	 * own nothing is known of before both, and base is empty: each stays that
	 * only one has, and what differs is the user's to decide.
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
			boolean own = half.isOwn();
			if (own && (is == null || comes == null) &&
					isInTheWay(file, is == null ? mine : theirs)) {
				// Not every storage has room for both, and none may go.
				throw new LibraryAdding.Refused(Said.of(
						Said.Kind.NAME_TAKEN_ALIKE, file));
			}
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
					done.isPart(is, hash) &&
					!half.isDecided(stored, file)) {
				result = comes;
				if (comes == null || !LibraryUpdate.begins(comes, is) ||
						!done.result().equals(hash(file, comes))) {
					plan.lost.add(file);
				} else {
					plan.told.put(file, LibraryUpdate.State.PART);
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
			} else if (is == null && (done != null && was == null &&
					done.before().equals("-") || hasTwin(file, mine))) {
				result = comes;
			} else if (LineMerge.same(is, comes)) {
				result = is;
			} else if (Arrays.equals(held, was)) {
				result = comes;
			} else if (LineMerge.same(comes, was)) {
				result = is;
				if (is != null && (was != null || own)) {
					plan.told.put(file, own ? LibraryUpdate.State.ONLY
							: LibraryUpdate.State.KEPT);
				}
			} else {
				byte[] merged = is != null && was != null && comes != null
						? LineMerge.merge(LineMerge.plain(was),
								LineMerge.plain(is), LineMerge.plain(comes))
						: own && is != null && comes != null
						? LineMerge.apart(LineMerge.plain(is),
								LineMerge.plain(comes), null)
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

	// Whether one of files has a folder that file has in other case, or is
	// one of its folders, or the other way round: one cannot be beside it.
	private static boolean isInTheWay(String file, Map<String, byte[]> files) {
		String path = file + "/";
		for (String one : files.keySet()) {
			String other = one + "/";
			int same = 0;
			while (same < path.length() && same < other.length() &&
					path.charAt(same) == other.charAt(same)) {
				++same;
			}
			if (same == path.length() || same == other.length()) {
				if (!one.equals(file)) {
					return true;
				}
				continue;
			}
			// The first name that is another.
			int from = path.lastIndexOf('/', same - 1) + 1;
			if (path.substring(from, path.indexOf('/', same))
					.equalsIgnoreCase(other.substring(from,
							other.indexOf('/', same)))) {
				return true;
			}
		}
		return false;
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
