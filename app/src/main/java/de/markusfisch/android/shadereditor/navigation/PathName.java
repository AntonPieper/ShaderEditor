package de.markusfisch.android.shadereditor.navigation;

import de.markusfisch.android.shadereditor.project.ProjectManifest;

/**
 * The name of a row listed from deeper down, its path from the folder
 * shown, "Ink/main.frag" or "lib/noise.glsl", and which part of it
 * says what the file is: the file's own name, but for a main.frag the
 * folder it is the main file of, as that is what the folder is called.
 * The rest of the path is shown dim.
 */
public final class PathName {
	private PathName() {
	}

	/** Whether name is a path, the name of a row from deeper down. */
	public static boolean is(String name) {
		return name != null && name.indexOf('/') > 0 &&
				!name.endsWith("/");
	}

	/**
	 * The start of the telling part of path in it, which ends at
	 * {@link #end}; the whole of a name that is no path.
	 */
	public static int start(String path) {
		if (!is(path)) {
			return 0;
		}
		int file = path.lastIndexOf('/') + 1;
		if (path.substring(file).equals(ProjectManifest.MAIN.toString())) {
			return path.lastIndexOf('/', file - 2) + 1;
		}
		return file;
	}

	/** The end of the telling part of path. */
	public static int end(String path) {
		if (!is(path)) {
			return path.length();
		}
		int file = path.lastIndexOf('/') + 1;
		return path.substring(file).equals(ProjectManifest.MAIN.toString())
				? file - 1
				: path.length();
	}

	/**
	 * What the file at path is called alone: its telling part. A main.frag
	 * that lies in no folder is that of project, null for none that has a
	 * name of its own, as the library.
	 */
	public static String called(String path, String project) {
		String name = path.substring(start(path), end(path));
		return project != null &&
				path.equals(ProjectManifest.MAIN.toString()) ? project : name;
	}
}
