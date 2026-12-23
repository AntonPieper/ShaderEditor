package de.markusfisch.android.shadereditor.navigation;

import java.util.List;

/**
 * The toolbar's second line for a file of a folder: the file that runs
 * when that is another one, which says where the file sits in the
 * running shader; otherwise its folder, which tells two files of one
 * name apart. A file of the library says the folder it lies in, alone:
 * the whole path stands on top of the drawer.
 */
public final class FileLine {
	private FileLine() {
	}

	// folder: the name of the folder opened, or what stands for a single
	// file; shown: the path of the file in the editor; running may be null;
	// library: the file is one of the library.
	public static String of(String folder, String shown, String running,
			boolean library) {
		int slash = shown.lastIndexOf('/');
		String in = slash < 0
				? folder
				: library
				? shown.substring(shown.lastIndexOf('/', slash - 1) + 1, slash)
				: PathText.join((folder + "/" + shown.substring(0, slash))
						.split("/"));
		return running == null || running.equals(shown)
				? in
				: "▶ " + running;
	}

	/**
	 * The line for a file of a shader of Explore: where it lies, with the
	 * name one reads there, and who made it; after it what is left where
	 * there is no room for all. Who made it goes first, as its tile says
	 * that; then that it is in Explore; the name stays.
	 *
	 * @param explore what Explore is called
	 * @param path    the path of the file
	 * @param name    what somebody else's shader is called, or null for an
	 *                example, which is called by its folder
	 * @param by      who made somebody else's, as its tile says it
	 */
	public static List<String> inExplore(String explore, String place,
			String path, String name, String by) {
		String called = name != null ? name : example(path);
		if (called == null) {
			return List.of(PathText.join(explore, place));
		}
		String whole = PathText.join(explore, place, called);
		return name != null
				? List.of(whole + " \u00b7 " + by, whole,
						PathText.join(called))
				: List.of(whole, PathText.join(called));
	}

	// An example lies in the folder of its subject; another file, such as
	// one they share, is called by the folder it lies in.
	private static String example(String path) {
		String[] names = path.split("/");
		return names.length < 2
				? null
				: names.length > 2 && Explore.SUBJECTS.contains(names[0])
				? names[1]
				: names[names.length - 2];
	}
}
