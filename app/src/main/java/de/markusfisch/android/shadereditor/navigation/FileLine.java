package de.markusfisch.android.shadereditor.navigation;

/**
 * The toolbar's second line for a file of a folder: the file that runs
 * when that is another one, which says where the file sits in the
 * running shader; otherwise its folder, which tells two files of one
 * name apart.
 */
public final class FileLine {
	private FileLine() {
	}

	// folder: the name of the folder opened, or what stands for a single
	// file; shown: the path of the file in the editor; running may be null.
	public static String of(String folder, String shown, String running) {
		int slash = shown.lastIndexOf('/');
		String in = slash < 0
				? folder
				: folder + " / " + shown.substring(0, slash)
						.replace("/", " / ");
		return running == null || running.equals(shown)
				? in
				: "▶ " + running;
	}
}
