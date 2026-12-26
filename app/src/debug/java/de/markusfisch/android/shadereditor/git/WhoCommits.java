package de.markusfisch.android.shadereditor.git;

import android.os.Bundle;

import androidx.annotation.RequiresApi;
import androidx.core.util.Consumer;
import androidx.core.util.Supplier;

/**
 * What a sheet commits with: the repository, and the name and e-mail of its
 * fields. Typed, they are kept over the end of the process, with the screen's
 * state only.
 */
@RequiresApi(26)
abstract class WhoCommits {
	private static final String PATH = "path";
	private static final String NAME = "name";
	private static final String MAIL = "mail";

	final String path;
	String name = "";
	String mail = "";
	boolean asksWho;
	// The sheet was closed meanwhile.
	boolean closed;
	// Who Git knows; null until it is read.
	private Changes.Author known;

	WhoCommits(String path) {
		this.path = path;
	}

	/** Git was asked who commits; what was typed already stays. */
	void found(Changes.Author author) {
		known = author;
		if (name.isEmpty() && mail.isEmpty()) {
			name = author.name();
			mail = author.mail();
		}
		asksWho = !author.known() || differs(author);
	}

	private boolean differs(Changes.Author author) {
		return !name.equals(author.name()) || !mail.equals(author.mail());
	}

	/** More of the sheet than this to keep. */
	void save(Bundle into) {
	}

	/** What an ended process kept of the fields. */
	void typed(Bundle kept) {
		name = kept.getString(NAME);
		mail = kept.getString(MAIL);
	}

	/**
	 * Keep under state what is typed into the sheet that is open; ended is
	 * given it by the first screen of the next process, with the path.
	 */
	static void keep(DrawerGit git, String state,
			Supplier<WhoCommits> open, Consumer<Bundle> ended) {
		git.keep(state, kept -> {
			String path = kept.getString(PATH);
			if (path != null && git.has(path)) {
				ended.accept(kept);
			}
		}, () -> {
			Bundle kept = new Bundle();
			WhoCommits who = open.get();
			if (who != null && !who.closed && (who.known == null
					? !who.name.isEmpty() || !who.mail.isEmpty()
					: who.asksWho && who.differs(who.known))) {
				kept.putString(PATH, who.path);
				kept.putString(NAME, who.name);
				kept.putString(MAIL, who.mail);
				who.save(kept);
			}
			return kept;
		});
	}

	/** The repository that was kept. */
	static String path(Bundle kept) {
		return kept.getString(PATH);
	}
}
