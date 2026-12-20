package de.markusfisch.android.shadereditor.navigation;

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
}
