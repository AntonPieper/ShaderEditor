package de.markusfisch.android.shadereditor.project;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * What was deleted in a project and can still be had back: it was
 * renamed to a hidden name beside it, which no store lists. Each is
 * noted, as the move that did it, before storage is asked, so that
 * nothing of it stays when the process ends (FILES 5.1a, M6). Worker
 * only.
 */
final class Asides {
	private static final String PREFIX = ".shadereditor-deleted-";
	// The names Undo can still be asked for: in this process alone.
	private static final Set<String> ASKED = new HashSet<>();

	private final Following noted;

	Asides(File file) {
		noted = new Following(file);
	}

	static boolean is(String name) {
		return name.startsWith(PREFIX);
	}

	// What is set aside itself, not what is in it.
	static boolean is(ProjectPath path) {
		return path != null && is(path.getFileName());
	}

	// That or in it.
	static boolean holds(ProjectPath path) {
		return ("/" + path).contains("/" + PREFIX);
	}

	// To a name nobody has.
	static Journal.Move of(ProjectPath path) {
		return new Journal.Move(path, beside(path,
				PREFIX + UUID.randomUUID()));
	}

	// Where a file is written that shall only appear whole: what a process
	// that ended left there, the next one writes over.
	static ProjectPath unfinished(ProjectPath path) {
		return beside(path, PREFIX + "unfinished");
	}

	private static ProjectPath beside(ProjectPath path, String name) {
		String folder = path.getFolder();
		return ProjectPath.of(folder.isEmpty() ? name : folder + "/" + name);
	}

	// Returns whether it is noted.
	boolean add(Journal.Move aside) {
		ASKED.add(aside.to().getFileName());
		return noted.add(aside);
	}

	// Undo cannot be asked for anymore.
	static void letGo(ProjectPath aside) {
		ASKED.remove(aside.getFileName());
	}

	// As when the process ends, for tests.
	static void forgetAll() {
		ASKED.clear();
	}

	// Where what was set aside as this is now, or null.
	Journal.Move find(ProjectPath aside) {
		for (Journal.Move one : read()) {
			if (one.to().getFileName().equals(aside.getFileName())) {
				return one;
			}
		}
		return null;
	}

	// What nobody can ask for anymore.
	List<Journal.Move> left() {
		List<Journal.Move> left = new ArrayList<>();
		for (Journal.Move one : read()) {
			if (!ASKED.contains(one.to().getFileName())) {
				left.add(one);
			}
		}
		return left;
	}

	/**
	 * After storage made move: what is set aside is where the folder around
	 * it is now, and no more once it was itself put back or deleted. Return
	 * whether that is noted.
	 */
	boolean follow(Journal.Move move) {
		try {
			List<Journal.Move> now = new ArrayList<>();
			List<Journal.Move> before = noted.read();
			for (Journal.Move one : before) {
				ProjectPath at = one.to().equals(move.from()) ? null
						: move.moved(one.to());
				if (at != null) {
					now.add(new Journal.Move(beside(at,
							one.from().getFileName()), at));
				} else {
					letGo(one.to());
				}
			}
			return now.equals(before) || noted.set(now);
		} catch (IOException e) {
			return false;
		}
	}

	private List<Journal.Move> read() {
		try {
			return noted.read();
		} catch (IOException e) {
			// Looked at again by the next opening.
			return new ArrayList<>();
		}
	}
}
