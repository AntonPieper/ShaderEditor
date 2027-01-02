package de.markusfisch.android.shadereditor.project;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What is kept by path about the files of one folder, in app data. It
 * follows the renames and deletions its project makes (FILES 5.1a): a
 * move is noted before it is followed and taken off once every follower
 * followed it, so one that cannot follow now is never dropped and is
 * followed the next time, and while it is noted a file made under the
 * old name shows nothing kept of the file that left it.
 */
public final class PictureStore implements FileTexts.Kept {
	/** Something kept by path that follows the moves. */
	interface Follower extends FileTexts.Kept {
	}

	/** Why nothing may be written now, or null; checked before writing. */
	interface Entry {
		Said enter();
	}

	private final File folder;
	private final File following;
	private final Entry entry;
	private final List<Follower> followers;
	// The moves that could not even be noted, by the note they wait
	// for, for as long as the app runs: a store is made anew for each
	// use. Until they are noted, what is kept is answered as if they
	// were, so a file made under a name another file left never shows
	// what was kept of it.
	private static final Map<String, List<Journal.Move>> UNNOTED =
			new HashMap<>();
	private final List<Journal.Move> unnoted;
	// All since the app runs, under the same lock: see now().
	private static final Map<String, List<Journal.Move>> MADE =
			new HashMap<>();
	private final List<Journal.Move> made;
	// Held while anything follows and while what is kept is written, as
	// what a shader keeps is on a thread of its own. Before unnoted, which
	// also a reader takes.
	private static final Map<String, Object> LOCKS = new HashMap<>();
	private final Object lock;

	/**
	 * @param folder    the store's own folder, its notes in "following"
	 * @param entry     what is checked before anything is written, or
	 *                  null for following the noted moves
	 * @param followers what follows the moves, each move in this order
	 */
	PictureStore(File folder, Entry entry,
			List<Follower> followers) {
		this.folder = folder;
		this.following = new File(folder, "following");
		this.entry = entry;
		this.followers = followers;
		synchronized (UNNOTED) {
			String key = following.getAbsolutePath();
			if (!UNNOTED.containsKey(key)) {
				UNNOTED.put(key, new ArrayList<>());
				MADE.put(key, new ArrayList<>());
				LOCKS.put(key, new Object());
			}
			unnoted = UNNOTED.get(key);
			made = MADE.get(key);
			lock = LOCKS.get(key);
		}
	}

	Object lock() {
		return lock;
	}

	/**
	 * A file that somebody has open while others move it: it is asked for
	 * under its path of then, also before they are told of the move.
	 */
	static final class Open {
		// Null once it is gone.
		private ProjectPath path;
		private int moves;
	}

	Open open(ProjectPath path) {
		var open = new Open();
		open.path = path;
		synchronized (unnoted) {
			open.moves = made.size();
		}
		return open;
	}

	/** Where file is now, or null. */
	ProjectPath now(Open file) {
		synchronized (unnoted) {
			for (; file.moves < made.size(); ++file.moves) {
				Journal.Move move = made.get(file.moves);
				if (file.path == null) {
					continue;
				} else if (move.touches(file.path)) {
					file.path = move.moved(file.path);
				} else if (move.to() != null && new Journal.Move(move.to(),
						null).touches(file.path)) {
					// Another one took its place.
					file.path = null;
				}
			}
			return file.path;
		}
	}

	/** Where file is, or null once anything moved since it was opened. */
	ProjectPath still(Open file) {
		synchronized (unnoted) {
			return file.moves == made.size() ? file.path : null;
		}
	}

	File folder() {
		return folder;
	}

	/** Return why nothing may be written now, or null. */
	Said enter() {
		return entry != null
				? entry.enter()
				: follow() ? null
				: Said.of(Said.Kind.PICTURES_NOT_FOLLOWED);
	}

	/**
	 * Let everything follow the noted moves, in their order. Return
	 * whether none is left to follow.
	 */
	boolean follow() {
		synchronized (lock) {
			Following noted = following();
			List<Journal.Move> moves;
			try {
				moves = noted.read();
			} catch (IOException e) {
				return false;
			}
			for (Journal.Move move : moves) {
				for (Follower follower : followers) {
					if (!follower.follow(move)) {
						return false;
					}
				}
				if (!noted.done(move)) {
					return false;
				}
			}
			return true;
		}
	}

	/**
	 * What follows the folder's files when its project renames or
	 * deletes one: each move is noted first, then followed.
	 */
	FileTexts.Kept kept() {
		follow();
		return this;
	}

	@Override
	public boolean follow(Journal.Move move) {
		synchronized (lock) {
			synchronized (unnoted) {
				made.add(move);
				unnoted.add(move);
				Following noted = following();
				while (!unnoted.isEmpty() && noted.add(unnoted.get(0))) {
					unnoted.remove(0);
				}
				if (!unnoted.isEmpty()) {
					return false;
				}
			}
			// Noted, it is not lost when it cannot follow now.
			follow();
			return true;
		}
	}

	/** The noted moves, which what is kept is answered under. */
	Following following() {
		synchronized (unnoted) {
			return new Following(following, new ArrayList<>(unnoted));
		}
	}
}
