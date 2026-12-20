package de.markusfisch.android.shadereditor.project;

import java.io.File;
import java.io.IOException;

import de.markusfisch.android.shadereditor.project.ProjectSessions.Kind;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Locator;

/**
 * Moves the library of an earlier build once, out of the folder
 * {@code Shaders} into the user files themselves; what lay beside that
 * folder goes into one folder of the library. It runs before anything
 * else of the process looks at either, and renames folders: no file is
 * read or copied.
 * <p>
 * What is there says how far it came, so a start goes on where the one
 * before died: the user files are put aside as a whole, the library takes
 * their name, the sessions follow, the mark says that it is done, and the
 * rest comes into the library. While the sessions have not followed, a
 * refusal puts everything back, and the library is used where it was.
 * <p>
 * Delete it once no installation has the folder anymore.
 */
public final class LibraryHome {
	private static final String SHADERS = "Shaders";
	private static final String BESIDE = "Beside Shaders";

	private final File home;
	private final File before;
	// The user files while they are aside, and the library in them.
	private final File aside;
	private final File out;
	private final File mark;
	private final ProjectSessions sessions;
	private final Disk disk;

	LibraryHome(File userFiles, File appFiles, ProjectSessions sessions,
			Disk disk) {
		home = userFiles;
		before = new File(home, SHADERS);
		aside = new File(appFiles, "user-files.moving");
		out = new File(aside, SHADERS);
		mark = new File(appFiles, "library-home");
		this.sessions = sessions;
		this.disk = disk;
	}

	/** Return the folder the library is in, userFiles unless refused. */
	public static File settle(File userFiles, File appFiles,
			File sessions) {
		return new LibraryHome(userFiles, appFiles,
				new ProjectSessions(sessions), Disk.REAL).settle();
	}

	File settle() {
		if (disk.exists(aside) || !disk.exists(mark)) {
			try {
				move(disk.canonical(home));
			} catch (IOException e) {
				// The next start goes on.
			}
		}
		return isFolder(out)
				? out
				: !disk.exists(aside) && !disk.exists(mark) && isFolder(before)
				? before
				: home;
	}

	private void move(String path) throws IOException {
		Locator was = new Locator(Kind.DIRECTORY, path + "/" + SHADERS);
		if (!disk.exists(aside)) {
			if (!isFolder(before)) {
				mark();
				return;
			}
			// The library has a session from here on, so that one over the
			// user files is told from the library's after it followed.
			if (sessions.open(was) == null || !disk.rename(home, aside)) {
				return;
			}
		}
		if (isFolder(out) && !disk.rename(out, home)) {
			disk.rename(aside, home);
			return;
		}
		String beside = free();
		if (!follow(was, path, beside)) {
			if (disk.rename(home, out)) {
				disk.rename(aside, home);
			}
			return;
		}
		mark();
		// As one folder, so that no two things of one name meet.
		String[] left = disk.names(aside);
		if (left != null && left.length == 0) {
			disk.delete(aside);
		} else {
			disk.rename(aside, new File(home, beside));
		}
	}

	// What was over the user files first: no two sessions name one folder.
	private boolean follow(Locator was, String path, String beside) {
		String library = sessions.find(was);
		if (library == null) {
			return true;
		}
		Locator now = new Locator(Kind.DIRECTORY, path);
		String storage = sessions.find(now);
		return (storage == null || sessions.relocate(storage, new Locator(
				Kind.DIRECTORY, path + "/" + beside))) &&
				sessions.relocate(library, now);
	}

	private String free() {
		String name = BESIDE;
		for (int i = 2; disk.exists(new File(home, name)); ++i) {
			name = BESIDE + " " + i;
		}
		return name;
	}

	// A folder the user names Shaders later is one of the library's.
	private void mark() throws IOException {
		disk.write(mark, out -> {
		}, false);
		disk.sync(mark);
	}

	private boolean isFolder(File file) {
		return disk.exists(file) && !disk.isFile(file);
	}
}
