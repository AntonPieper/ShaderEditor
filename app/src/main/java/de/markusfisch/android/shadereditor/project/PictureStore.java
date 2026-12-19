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
		String enter();
	}

	private final File folder;
	private final File following;
	private final StateFile.Gate gate;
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

	/**
	 * @param folder    the store's own folder, its notes in "following"
	 * @param gate      whether anything may be written now
	 * @param entry     what is checked before anything is written, or
	 *                  null for following the noted moves
	 * @param followers what follows the moves, each move in this order
	 */
	PictureStore(File folder, StateFile.Gate gate, Entry entry,
			List<Follower> followers) {
		this.folder = folder;
		this.following = new File(folder, "following");
		this.gate = gate;
		this.entry = entry;
		this.followers = followers;
		synchronized (UNNOTED) {
			String key = following.getAbsolutePath();
			List<Journal.Move> moves = UNNOTED.get(key);
			if (moves == null) {
				moves = new ArrayList<>();
				UNNOTED.put(key, moves);
			}
			unnoted = moves;
		}
	}

	File folder() {
		return folder;
	}

	StateFile.Gate gate() {
		return gate;
	}

	/** Return why nothing may be written now, or null. */
	String enter() {
		return entry != null
				? entry.enter()
				: follow() ? null : "the pictures of the folder have not " +
						"followed a rename yet; try again";
	}

	/**
	 * Let everything follow the noted moves, in their order. Return
	 * whether none is left to follow.
	 */
	boolean follow() {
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
		synchronized (unnoted) {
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

	// Nothing before all moves are followed: it may be another file's.
	@Override
	public Runnable keep(ProjectPath path) {
		List<Runnable> kept = new ArrayList<>();
		if (follow()) {
			for (Follower follower : followers) {
				kept.add(follower.keep(path));
			}
		}
		return () -> {
			for (Runnable one : enter() == null ? kept : List.<Runnable>of()) {
				one.run();
			}
		};
	}

	/** The noted moves, which what is kept is answered under. */
	Following following() {
		synchronized (unnoted) {
			return new Following(following, gate, new ArrayList<>(unnoted));
		}
	}
}
