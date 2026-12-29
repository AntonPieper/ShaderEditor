package de.markusfisch.android.shadereditor.project;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.OpenProject.Outcome;
import de.markusfisch.android.shadereditor.project.ProjectFiles.Content;
import de.markusfisch.android.shadereditor.project.ProjectFiles.Read;

/**
 * Files of a project opened as {@link Text} for the editor, saved from
 * it, and their unsaved text kept in a {@link Journal}. Everything that
 * costs time in proportion to a file, reading, decoding, splitting into
 * lines, encoding and writing, runs on the worker; main only hands over
 * and receives immutable values. The worker runs one task at a time, in
 * order; results are posted to main. A file holds a text when opening it
 * gives exactly that text, character for character: that is what saved
 * means here, so a text a file cannot hold is never saved.
 */
public final class FileTexts {
	public interface Callback<T> {
		void done(T result);
	}

	// Either tells why the journal could not be read, else null, and
	// whether it is damaged, so that reading it again finds the same.
	public interface Opening {
		Said unreadable();

		boolean damaged();
	}

	/**
	 * A document nobody else has yet, of its journal's text when unsaved,
	 * else of the stored text, with the undo history kept for that text.
	 * revision: the stored revision it is based on, null for none; journal:
	 * the journal write it came from, -1 for none, with its identity id;
	 * noted: a note of a rename or a deletion names that journal, so it is
	 * the text of the file that left the name. A document of unsaved text
	 * starts modified, whatever its history; replaced are the texts reloads
	 * replaced, each with the state undo or redo find it at; side: what it
	 * and its history were merged with, other: see {@link FileRecord.Side}.
	 * Made on the worker, so a device without the memory for it is told there.
	 */
	public record Opened(Document document, boolean unsaved,
			String revision, int journal, long id, boolean noted,
			Said unreadable, boolean damaged, FileRecord.Side side,
			FileRecord.Side other, List<FileRecord.Replaced> replaced)
			implements Opening {
		// Without its history.
		Opened(Document document, boolean unsaved, String revision,
				int journal, long id, boolean noted, Said unreadable,
				boolean damaged, String merged, String read) {
			this(document, unsaved, revision, journal, id, noted, unreadable,
					damaged, new FileRecord.Side(revision, merged, false, read,
							unsaved ? null : document.text(), 0, false), null,
					List.of());
		}

		public Text text() {
			return document.text();
		}
	}

	// reason tells the user why; found, never SAME or CHANGED, is what
	// storage holds in its place.
	public record Unopened(Said reason, Said unreadable,
			boolean damaged, Found found, String revision)
			implements Opening {
	}

	// state: where the document took the text, which a Saved outcome marks
	// saved; found: what storage holds after a Conflict, else null.
	public record Save(int state, Outcome outcome, Checked found) {
	}

	public enum Found {
		SAME, CHANGED, MISSING, UNAVAILABLE, TOO_LARGE, NOT_TEXT
	}

	// revision is null when none is known; text only when it changed and
	// was asked for; equal: storage holds exactly the unsaved text.
	// merging: Git has a merge of it open.
	public record Checked(Found found, Text text, String revision,
			boolean equal, boolean merging) {
		Checked(Found found, Text text, String revision, boolean equal) {
			this(found, text, revision, equal, false);
		}
	}

	private final ProjectStore store;
	private final Journal journal;
	private final Histories histories;
	private final Asides asides;
	private final Executor worker;
	private final Executor main;

	/**
	 * What the app keeps by path about the files of a project besides
	 * their journals and histories, such as the library's settings. It
	 * follows a rename and goes with a deletion in the same task, also when
	 * a project opens after the process died in one.
	 */
	interface Kept {
		// Whether nothing is left behind under the old path.
		boolean follow(Journal.Move move);
	}

	// aside: what it was set aside as, or null where there is no Undo.
	// change: null where nothing was done, as there would be none.
	record Deletion(ProjectStore.Change change, ProjectPath aside) {
	}

	// path: elsewhere than it was when the folder around it was renamed
	// since; journals: those there are now.
	record PutBack(ProjectStore.Change change, ProjectPath path,
			Journals journals) {
	}

	// Set before anything is asked of this; null for none.
	Kept kept;
	// The rename storage made last, noted with its files, until main says
	// it knows of it; and a move the journals could not follow yet. Worker
	// only.
	private Journal.Note noted;
	private Journal.Note unfollowed;
	// Storage said it can rename, and did not when it was to set aside.
	private boolean cannotSetAside;

	FileTexts(ProjectStore store, Journal journal, Histories histories,
			Executor worker, Executor main) {
		this.store = store;
		this.journal = journal;
		this.histories = histories;
		asides = journal.asides();
		this.worker = worker;
		this.main = main;
	}

	// From its journal when it has one that can be read. A file larger than
	// Document.MAX_BYTES is refused before it is read when size is known,
	// after otherwise.
	public void open(ProjectPath path, long size, Callback<Opening> done) {
		run(() -> {
			Journal.Recovered recovered = journal.read(path);
			Unread unread = recovered != null && recovered.text() == null
					? new Unread(recovered.problem(), recovered.damaged())
					: astray(path) ? new Unread(ASTRAY, false) : null;
			Opening opening;
			try {
				boolean behind = recovered != null &&
						recovered.header() != null &&
						recovered.header().behind();
				opening = withHistory(path, unread == null &&
						recovered != null
						? recovered(path, recovered, noted(path,
								recovered.header().id()))
						: read(path, size, unread), behind);
			} catch (OutOfMemoryError e) {
				opening = tooLargeHere(path, unread);
			}
			Opening opened = opening;
			main.execute(() -> done.done(opened));
		});
	}

	// aside: the number the journal was put aside under, else -1; merged:
	// what merges the text with the one stored, null where nothing does.
	public record Reloaded(Opening opening, int aside,
			StoredMerge.Merged merged) {
	}

	/**
	 * Open path as storage has it; when expect, only if storage is at seen.
	 * With held at 0 or more, the stored text is to replace unsaved text
	 * the journal holds at that write: before main is told, that journal is
	 * put aside, durable, and only if it holds exactly that write. From then
	 * on the file has no journal, whatever happens to main. mine, or null,
	 * is that text where the stored one is to be merged with it: its journal
	 * stays, as main has the merged text written in its place. of tells what
	 * it was made of and merged with already, or is null.
	 */
	void reload(ProjectPath path, int held, boolean expect,
			String seen, Text mine, FileRecord.Side of,
			Callback<Reloaded> done) {
		run(() -> {
			Opening opening;
			StoredMerge.Merged merged = null;
			try {
				opening = read(path, ProjectStore.UNKNOWN, null);
			} catch (OutOfMemoryError e) {
				opening = tooLargeHere(path, null);
			}
			try {
				if (mine != null && opening instanceof Opened opened &&
						!store.isMerging(path)) {
					merged = StoredMerge.merge(mine, of.merged(),
							Objects.equals(of.merged(), of.read()),
							of.text() != null ? of.text() : base(path, of.read()),
							opened.text(), opened.revision());
				}
			} catch (OutOfMemoryError e) {
				// The file itself could be read: the other ways stay.
				merged = null;
			}
			Reloaded reloaded = new Reloaded(opening, held >= 0 &&
					mine == null &&
					opening instanceof Opened opened && (!expect ||
					Objects.equals(seen, opened.revision()))
					? journal.putAside(path, held)
					: -1, merged);
			main.execute(() -> done.done(reloaded));
		});
	}

	// The reload did not take the stored text after all.
	void putBack(ProjectPath path, int number) {
		run(() -> journal.putBack(path, number));
	}

	// Neither undo nor redo lead to it anymore.
	void forget(ProjectPath path, int number) {
		run(() -> journal.forget(path, number));
	}

	/**
	 * Save text, taken from the document at state, expecting base. With
	 * null, the text the journal holds, which stays until main has it
	 * removed; the outcome is null when there is none, failed when it cannot
	 * be read. The text is immutable, so editing on changes nothing of what
	 * is written.
	 */
	public void save(ProjectPath path, Text text, int state, String base,
			Callback<Save> done) {
		save(path, text, null, state, base, done);
	}

	/**
	 * The same of text that was merged with the one stored at merged, null
	 * for none: while a mark of that is in it, it is not written. The journal
	 * tells it of its text.
	 */
	void save(ProjectPath path, Text text, String merged, int state,
			String base, Callback<Save> done) {
		run(() -> {
			Save save = save(path, text, merged != null
					? StoredMerge.name(merged)
					: null, base, state);
			main.execute(() -> done.done(save));
		});
	}

	// done gets whether the journal holds what flush names now.
	void journal(ProjectPath path, FileRecord.Flush flush,
			Callback<Boolean> done) {
		run(() -> {
			boolean written;
			try {
				// Not while the journal may be under the name the file had:
				// then nothing of it is where this would write.
				written = !astray(path) && write(path, flush);
			} catch (OutOfMemoryError e) {
				written = false;
			}
			boolean holds = written;
			main.execute(() -> done.done(holds));
		});
	}

	// Nothing but undo depends on it being written.
	void keepHistory(ProjectPath path, Text text, Histories.Kept kept) {
		run(() -> {
			try {
				String hash = Histories.hash(text);
				if (hash != null) {
					histories.write(path, hash, kept);
				}
			} catch (OutOfMemoryError e) {
				// The text is kept elsewhere.
			}
		});
	}

	// Nor on these: see Histories.keep.
	void keep(ProjectPath path, List<Histories.Read> texts) {
		run(() -> {
			try {
				histories.keep(path, texts);
			} catch (OutOfMemoryError e) {
				// The next merge asks more.
			}
		});
	}

	// Null too without the memory for it, on any thread.
	Text base(ProjectPath path, String revision) {
		try {
			return histories.base(path, revision);
		} catch (OutOfMemoryError e) {
			return null;
		}
	}

	void forgetHistory(ProjectPath path) {
		run(() -> histories.remove(path));
	}

	// Its history, and the texts reloads replaced that undo would lead to.
	void forgetAll(ProjectPath path) {
		run(() -> {
			histories.remove(path);
			for (Journal.Replaced replaced : journal.replaced(path)) {
				journal.forget(path, replaced.number());
			}
		});
	}

	// Only if it still cannot be read.
	void dismiss(ProjectPath path, Callback<Boolean> done) {
		run(() -> {
			boolean removed = journal.dismiss(path);
			main.execute(() -> done.done(removed));
		});
	}

	/**
	 * Rename or delete in storage as one task: note in the journal's folder
	 * that it is under way, then change storage. A deletion takes the
	 * journals and histories at and under the path with it at once. After a
	 * rename they stay until {@link #follow}, so what main writes before it
	 * knows still lands with them; to or from a name of {@link Asides} they
	 * follow at once, as main holds nothing there.
	 */
	void move(Journal.Move move, Callback<ProjectStore.Change> done) {
		run(() -> {
			ProjectStore.Change change = move(move);
			main.execute(() -> done.done(change));
		});
	}

	private ProjectStore.Change move(Journal.Move move) {
		return move(move, false);
	}

	// gone: what is deleted is not there anymore, and storage is not asked.
	private ProjectStore.Change move(Journal.Move move, boolean gone) {
		if (half()) {
			if (move.equals(recover())) {
				return new ProjectStore.Done(null);
			} else if (journal.moving()) {
				return new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
						Said.of(Said.Kind.NO_ANSWER));
			}
		}
		boolean toAside = Asides.is(move.to());
		boolean aside = toAside || Asides.is(move.from());
		// One move is noted at a time: not while the journals have yet to
		// follow the one before, nor while the files it is for cannot be read.
		Journal.Note note = unfollowed != null || noted != null
				? null
				: journal.noted(move);
		ProjectStore.Change change;
		if (note == null || toAside && !asides.add(move) ||
				!journal.setNote(note)) {
			change = new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
					Said.of(Said.Kind.NO_JOURNAL));
		} else {
			change = gone ? new ProjectStore.Done(null)
					: move.to() != null
					? store.rename(move.from(), move.to())
					: store.delete(move.from());
			ProjectStore.Refusal refusal = change instanceof
					ProjectStore.Refused refused ? refused.refusal() : null;
			cannotSetAside |= toAside && refusal != null &&
					Boolean.TRUE.equals(exists(move.from()));
			if (move.to() == null
					? refusal == ProjectStore.Refusal.ABSENT
					: aside && refusal == ProjectStore.Refusal.PARTIAL &&
							Boolean.FALSE.equals(exists(move.from())) &&
							Boolean.TRUE.equals(exists(move.to()))) {
				// Gone already: what is left to delete is the project's part. Or it
				// has the name, whatever failed after that.
				change = new ProjectStore.Done(null);
			}
			if (change instanceof ProjectStore.Done) {
				if (move.to() == null || aside) {
					unfollowed = follow(note);
				} else {
					noted = note;
					// Not only once main knows: Undo may be asked before.
					asides.follow(move);
				}
			} else if (move.to() == null ||
					refusal != ProjectStore.Refusal.PARTIAL) {
				// Nothing happened, or part of a deletion, which nothing follows;
				// half a rename is looked at when the project opens again.
				journal.setNote(null);
			}
		}
		if (toAside && change instanceof ProjectStore.Refused) {
			// What is not aside is not deleted by the next opening.
			asides.follow(new Journal.Move(move.to(), null));
		}
		return change;
	}

	// Whether something is half set aside or put back: only its note knows.
	private boolean half() {
		Journal.Note half = unfollowed != null || noted != null
				? null
				: journal.note();
		return half != null && (Asides.is(half.move().from()) ||
				Asides.is(half.move().to()));
	}

	// Whether delete keeps path for Undo. Worker only.
	boolean undoable(ProjectPath path) {
		return !cannotSetAside && store.offers(path).rename();
	}

	/**
	 * Delete path by setting it aside with its journals and histories.
	 * Where storage cannot rename it, it goes for good if forGood. Else
	 * storage is never told to delete: a listing may lack the file once.
	 */
	void delete(ProjectPath path, boolean forGood, Callback<Deletion> done) {
		run(() -> {
			if (half()) {
				// It may be path, which goes back before it is looked for.
				recover();
			}
			Deletion deletion = null;
			if (undoable(path)) {
				Journal.Move aside = Asides.of(path);
				deletion = new Deletion(move(aside), aside.to());
			}
			if (deletion == null || deletion.change() instanceof
					ProjectStore.Refused refused && refused.refusal() ==
					ProjectStore.Refusal.ABSENT) {
				// Gone already, the project's part of it is left to delete.
				boolean gone = !forGood &&
						Boolean.FALSE.equals(exists(path));
				deletion = new Deletion(forGood || gone
						? move(new Journal.Move(path, null), gone)
						: null, null);
			}
			Deletion made = deletion;
			main.execute(() -> done.done(made));
		});
	}

	// known: the files main has records of, see journals.
	void putBack(ProjectPath aside, Set<ProjectPath> known,
			Callback<PutBack> done) {
		run(() -> {
			Journal.Move was = asides.find(aside);
			PutBack back = was == null
					? new PutBack(new ProjectStore.Refused(
							ProjectStore.Refusal.ABSENT,
							Said.of(Said.Kind.IS_GONE)),
							null, null)
					: new PutBack(move(new Journal.Move(was.to(), was.from())),
							was.from(), journals(known));
			main.execute(() -> done.done(back));
		});
	}

	// Undo is not asked for anymore: storage deletes it.
	void letGo(ProjectPath aside) {
		run(() -> {
			Asides.letGo(aside);
			deleteAsides();
		});
	}

	// Also what a process that ended left. One that cannot be deleted now
	// stays for the next time.
	private void deleteAsides() {
		for (Journal.Move left : asides.left()) {
			if (!journal.moving()) {
				move(new Journal.Move(left.to(), null));
			}
		}
	}

	// As the project opens, behind that: it may take long.
	void deleteLeft() {
		if (!asides.left().isEmpty()) {
			run(this::deleteAsides);
		}
	}

	// Once main knows of the rename.
	void follow(Journal.Move move) {
		run(() -> {
			Journal.Note before = noted;
			noted = null;
			// Main knew the files by their old names until now: a first journal it
			// wrote there since the move was noted is theirs and follows too.
			Journal.Note now = journal.noted(move);
			if (now != null && !now.equals(before)) {
				journal.setNote(now);
			}
			Journal.Note note = now != null ? now : before;
			unfollowed = note != null ? follow(note) : null;
			// What was let go meanwhile had to wait for this.
			deleteAsides();
		});
	}

	// First lets the journals follow a rename they could not follow when
	// it was made: until they did, the task would look in the wrong place.
	private void run(Runnable task) {
		worker.execute(() -> {
			if (unfollowed != null) {
				unfollowed = follow(unfollowed);
			}
			task.run();
		});
	}

	private static final Said ASTRAY =
			Said.of(Said.Kind.NOT_RECOVERED_NOW);

	// The journal of path may still be under its old name, after a rename
	// the journals could not follow yet.
	private boolean astray(ProjectPath path) {
		Journal.Move move = unfollowed != null ? unfollowed.move() : null;
		if (move == null || move.to() == null ||
				!new Journal.Move(move.to(), null).touches(path)) {
			return false;
		}
		for (Journal.Noted noted : unfollowed.files()) {
			if (!noted.followed()) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Finish or drop a move the process died in: when storage made it, the
	 * journals and histories follow; when it did not, or has neither name
	 * anymore, what is under the old name stays, but Undo is made now;
	 * while storage cannot tell, the note stays. Returns the move finished
	 * now, a deletion where it set something aside, else null. On the
	 * worker, before the journals are looked at or another move is noted.
	 */
	Journal.Move recover() {
		Journal.Note note = journal.note();
		if (note == null) {
			return null;
		}
		Journal.Move move = note.move();
		Boolean from = exists(move.from());
		Boolean to = move.to() != null ? exists(move.to()) : Boolean.TRUE;
		if (Asides.is(move.from()) && Boolean.TRUE.equals(from) &&
				Boolean.FALSE.equals(to)) {
			// Undo was tapped: it is finished, or stays noted.
			to = store.rename(move.from(), move.to())
					instanceof ProjectStore.Done;
			if (!to) {
				return null;
			}
			from = false;
		}
		if (Boolean.FALSE.equals(from) && Boolean.TRUE.equals(to)) {
			if (Asides.is(move.to()) && asides.find(move.to()) == null) {
				// Half set aside, and told as not deleted: it goes back.
				if (store.rename(move.to(), move.from())
						instanceof ProjectStore.Done) {
					journal.setNote(null);
				}
				return null;
			}
			// Once more where a file could not be read or written just then; else
			// it stays noted for the next opening.
			Journal.Note left = follow(note);
			return left != null && follow(left) != null ? null
					: Asides.is(move.to())
							? new Journal.Move(move.from(), null) : move;
		} else if (Boolean.TRUE.equals(from) ||
				Boolean.FALSE.equals(from) && Boolean.FALSE.equals(to)) {
			journal.setNote(null);
		}
		return null;
	}

	// A note that could not be followed yet in this process, or one a
	// project before left. One that cannot be read now may name it.
	private boolean noted(ProjectPath path, long id) {
		if (unfollowed != null) {
			return journal.names(unfollowed, path, id);
		} else if (!journal.moving()) {
			return false;
		}
		Journal.Note note = journal.note();
		return note == null || journal.names(note, path, id);
	}

	// Returns what is left to follow, which stays noted so the next task,
	// or the next opening, tries again; null when nothing is.
	private Journal.Note follow(Journal.Note note) {
		if (note.move().to() == null &&
				Boolean.TRUE.equals(exists(note.move().from()))) {
			// Storage has a file there again: the deletion is over, and what is
			// under the name now is that file's.
			journal.setNote(null);
			return null;
		}
		Journal.Note left = journal.follow(note);
		histories.follow(note.move());
		if (left.files().isEmpty() && Asides.is(note.move().from())) {
			// Text typed since the deletion has the name: what was to come back
			// under it is an earlier state of that text.
			Journal.Note rest = journal.noted(
					new Journal.Move(note.move().from(), null));
			if (rest != null) {
				journal.follow(rest);
			}
		}
		boolean followed = left.files().isEmpty() &&
				asides.follow(note.move()) &&
				(kept == null || kept.follow(note.move()));
		if (followed && journal.setNote(null)) {
			return null;
		} else if (!left.equals(note)) {
			// What is done is noted as done.
			journal.setNote(left);
		}
		return left;
	}

	// noted: a note of a rename or a deletion names its journal.
	record Unsaved(Journal.Header header, Found found, String revision,
			boolean noted, boolean merging) {
	}

	// damaged: journals without a readable header; complete: the folder and
	// every journal could be read, so none is missing for that alone.
	record Journals(List<Unsaved> unsaved, int damaged, boolean complete) {
	}

	/**
	 * Look at the journals of the session, but for the files main has
	 * records of. One whose text storage holds exactly goes; text a reload
	 * replaced of a file that is gone and has no journal becomes its
	 * journal. On the worker.
	 */
	Journals journals(Set<ProjectPath> known) {
		List<Unsaved> unsaved = new ArrayList<>();
		Journal.Scan scan = journal.scan();
		Journal.Move pending = unfollowed != null ? unfollowed.move() : null;
		for (Journal.Header header : scan.headers().values()) {
			ProjectPath path = header.path();
			// Not one that is yet to follow its file to another name.
			if (known.contains(path) ||
					pending != null && pending.touches(path)) {
				continue;
			}
			Checked checked = check(path, header.base(), null, true);
			boolean stored = checked.found() == Found.SAME ||
					checked.found() == Found.CHANGED;
			if (checked.equal()) {
				// Storage holds the text: saved before the process died, or written
				// elsewhere.
				journal.remove(path);
			} else if (header.replaced() && stored &&
					journal.putAside(path, -1) >= 0) {
				// A journal of the older form that held text a reload replaced: the
				// file opens as stored, as the user asked, and undo leads to the text.
			} else {
				unsaved.add(new Unsaved(header, checked.found(),
						checked.revision(), noted(path, header.id()),
						checked.merging()));
			}
		}
		// Text a reload replaced, of a file that is gone and has no journal:
		// there is no stored text for undo to lead back from, so the newest is
		// the unsaved text of a file that is not there. Not while a move is
		// noted that it may have yet to follow: then it belongs to the file
		// under its new name.
		Journal.Note noted = unfollowed != null ? unfollowed : journal.note();
		boolean moving = noted == null && journal.moving();
		Journal.Kept kept = journal.kept();
		for (ProjectPath path : kept.paths()) {
			if (!moving && (noted == null ||
					!noted.move().touches(path)) &&
					!known.contains(path) && !Asides.holds(path) &&
					!scan.headers().containsKey(path) &&
					check(path, null, null, false).found() ==
							Found.MISSING && journal.promote(path)) {
				Journal.Header header = journal.header(path);
				if (header != null) {
					unsaved.add(new Unsaved(header, Found.MISSING, null,
							false, false));
				}
			}
		}
		return new Journals(unsaved, scan.damaged(), scan.complete() &&
				kept.complete());
	}

	void journals(Set<ProjectPath> known, Callback<Journals> done) {
		run(() -> {
			Journals journals = journals(known);
			main.execute(() -> done.done(journals));
		});
	}

	// Null when it cannot tell.
	private Boolean exists(ProjectPath path) {
		Read read = store.read(path, 0);
		if (read instanceof Content ||
				read instanceof ProjectFiles.Failed failed &&
						ProjectFiles.TOO_LARGE.equals(failed.said())) {
			return true;
		}
		ProjectStore.Listing listing = store.list(path);
		return listing instanceof ProjectStore.Entries
				? Boolean.TRUE
				: read == null ? Boolean.FALSE : null;
	}

	// Once everything given before is written: what is asked later changes
	// nothing.
	void release() {
		worker.execute(journal::release);
	}

	// For a file not in memory.
	void header(Journal.Header header, Callback<Boolean> done) {
		run(() -> {
			boolean kept = journal.setHeader(header);
			main.execute(() -> done.done(kept));
		});
	}

	// Once everything given before is written.
	void sync(Callback<Boolean> done) {
		run(() -> {
			boolean synced = journal.sync();
			main.execute(() -> done.done(synced));
		});
	}

	// For a document without unsaved text; the stored text only when it
	// changed.
	public void reread(ProjectPath path, String base,
			Callback<Checked> done) {
		run(() -> {
			Checked checked = check(path, base, null, false);
			main.execute(() -> done.done(checked));
		});
	}

	// For the unsaved text mine, or its journal's when null.
	public void compare(ProjectPath path, String base, Text mine,
			Callback<Checked> done) {
		run(() -> {
			Checked checked = check(path, base, mine, true);
			main.execute(() -> done.done(checked));
		});
	}

	// On the worker. For unsaved text, mine or the journal's when null,
	// whether storage holds exactly it; else the stored text when changed.
	Checked check(ProjectPath path, String base, Text mine,
			boolean unsaved) {
		try {
			return compare(path, base, mine, unsaved);
		} catch (OutOfMemoryError e) {
			// Not that the stored file is too large, which is a conflict: it
			// was not compared, and is again later.
			return new Checked(Found.UNAVAILABLE, null, null, false);
		}
	}

	private Checked compare(ProjectPath path, String base, Text mine,
			boolean unsaved) {
		Read read = store.read(path, Document.MAX_BYTES);
		if (read == null) {
			return new Checked(Found.MISSING, null, null, false);
		}
		if (read instanceof ProjectFiles.Failed failed &&
				ProjectFiles.TOO_LARGE.equals(failed.said())) {
			return new Checked(Found.TOO_LARGE, null, null, false);
		}
		if (!(read instanceof Content content)) {
			return new Checked(Found.UNAVAILABLE, null, null, false);
		}
		String revision = content.revision();
		if (revision.equals(base)) {
			// Text typed back to what is stored is saved too.
			return new Checked(Found.SAME, null, base, unsaved &&
					holds(content.bytes(), path, mine),
					store.isMerging(path));
		} else if (content.bytes().length > Document.MAX_BYTES) {
			return new Checked(Found.TOO_LARGE, null, revision, false);
		} else if (unsaved) {
			// What is there now may be no text at all: then nothing of it can be
			// reloaded.
			return decode(content.bytes()) == null
					? new Checked(Found.NOT_TEXT, null, revision, false)
					: new Checked(Found.CHANGED, null, revision,
							holds(content.bytes(), path, mine),
							store.isMerging(path));
		}
		Text text = decode(content.bytes());
		return text != null
				? new Checked(Found.CHANGED, text, revision, false,
						store.isMerging(path))
				: new Checked(Found.NOT_TEXT, null, revision, false);
	}

	// mine, or the journal's when null.
	private boolean holds(byte[] bytes, ProjectPath path, Text mine) {
		Text text = mine;
		if (text == null) {
			Journal.Recovered recovered = journal.read(path);
			text = recovered != null ? recovered.text() : null;
		}
		return text != null && holds(bytes, text);
	}

	// Opening it gives exactly text. Not whether writing text gives bytes:
	// a lone surrogate is written as '?', which is another text.
	static boolean holds(byte[] bytes, Text text) {
		Text stored = decode(bytes);
		return stored != null && same(stored, text);
	}

	/**
	 * Why no file can hold text, so that opening it gives text again, or
	 * null: a surrogate without its pair is written as '?', a NUL makes the
	 * file no text, and a byte order mark at the start is not part of the
	 * text when it is read.
	 */
	static Said unstorable(Text text) {
		for (int n = 0, lines = text.lineCount(); n < lines; ++n) {
			String line = text.line(n);
			for (int i = 0, length = line.length(); i < length; ++i) {
				char c = line.charAt(i);
				boolean pair = Character.isHighSurrogate(c)
						? i + 1 < length &&
								Character.isLowSurrogate(line.charAt(i + 1))
						: !Character.isLowSurrogate(c) || i > 0 &&
								Character.isHighSurrogate(line.charAt(i - 1));
				if (!pair || c == 0 || c == 0xfeff && n == 0 && i == 0) {
					return Said.of(Said.Kind.UNSTORABLE,
							String.valueOf(n + 1), String.valueOf(i + 1));
				}
			}
		}
		return null;
	}

	// open: what ends the marks of a merge that may be open in text, or null.
	private Save save(ProjectPath path, Text text, String open, String base,
			int state) {
		Text written = text;
		if (written == null) {
			Journal.Recovered recovered = journal.read(path);
			if (recovered != null && recovered.text() == null) {
				return new Save(state, new OpenProject.Unreadable(
						recovered.problem(), recovered.damaged()), null);
			} else if (recovered == null && astray(path)) {
				return new Save(state, new OpenProject.Unreadable(ASTRAY,
						false), null);
			}
			written = recovered != null ? recovered.text() : null;
			if (recovered != null && recovered.header().merged() != null) {
				open = StoredMerge.name(recovered.header().merged());
			}
		}
		if (written == null) {
			return new Save(state, null, null);
		}
		if (open != null && StoredMerge.open(written, open) != null) {
			return new Save(state, new OpenProject.Conflict(
					Said.of(Said.Kind.CONFLICTS_OPEN)), null);
		}
		// Not written as another text and then called saved.
		Said problem = unstorable(written);
		if (problem != null) {
			return new Save(state, new OpenProject.Failed(problem), null);
		}
		Text bytes = written;
		// As the file has them, or Git would show every line as changed.
		String end;
		try {
			end = base != null && store.endsWithCr(path) ? "\r\n" : "\n";
		} catch (IOException e) {
			return new Save(state, new OpenProject.Failed(
					e instanceof StoreProblem stored ? stored.said()
							: Said.reason(e.getMessage())), null);
		}
		ProjectStore.Change change = store.write(path,
				out -> TextBytes.write(bytes, end, out), base);
		if (change instanceof ProjectStore.Done done) {
			return new Save(state, new OpenProject.Saved(done.revision()),
					null);
		}
		ProjectStore.Refused refused = (ProjectStore.Refused) change;
		if (refused.refusal() != ProjectStore.Refusal.CONFLICT) {
			return new Save(state, new OpenProject.Failed(refused.said()),
					null);
		}
		return new Save(state, new OpenProject.Conflict(refused.said()),
				check(path, base, null, false));
	}

	// Append when the journal continues where flush says, else write the
	// whole text, so the answer is final and nothing waits for main.
	private boolean write(ProjectPath path, FileRecord.Flush flush) {
		if (flush.removes()) {
			return journal.remove(path);
		}
		// Any other journal there is put aside by the snapshot.
		if (flush.from() >= 0) {
			List<Journal.Change> changes = new ArrayList<>();
			for (Document.Change change : flush.changes()) {
				changes.add(new Journal.Change(change.start(),
						change.removed().length(),
						change.inserted().toString()));
			}
			if (journal.append(path, flush.from(), flush.to(), changes) ==
					Journal.Appended.DONE) {
				return true;
			}
		}
		return journal.snapshot(flush.header(), flush.to(), flush.text());
	}

	// Only where the text came from tells whether it is saved. What reloads
	// replaced stays within reach of undo: by the kept history when it leads
	// to each, else by one step for each, the newest first. All of it is of
	// the last merge: no Undo leads further than over that, so what tells of
	// no merge or another one is not taken.
	private Opening withHistory(ProjectPath path, Opening opening,
			boolean behind) {
		if (!(opening instanceof Opened opened)) {
			return opening;
		}
		Document document = opened.document();
		String hash = histories.has(path)
				? Histories.hash(document.text())
				: null;
		Histories.Kept kept = hash != null
				? histories.find(path, hash)
				: null;
		// What storage holds of the base of unsaved text, read once.
		Text stored = hash != null && opened.unsaved()
				? stored(path, opened.revision())
				: null;
		// Unsaved text typed after the history was kept for the stored text, as
		// after a Reload, is one step more on that history.
		if (kept == null && stored != null) {
			kept = typedOnStored(path, stored, document.text());
		}
		if (kept != null && opened.unsaved() &&
				(!Objects.equals(kept.merged(), opened.side().merged()) ||
						kept.history().behind() != behind)) {
			kept = null;
		}
		if (kept == null && hash != null) {
			histories.remove(path);
		}
		Document.History history = kept != null ? kept.history() : null;
		List<Journal.Replaced> all;
		try {
			all = journal.replaced(path);
		} catch (OutOfMemoryError e) {
			all = List.of();
		}
		String merged = opened.unsaved() ? opened.side().merged()
				: kept != null ? kept.merged()
				: all.isEmpty() ? null : all.get(all.size() - 1).merged();
		List<Journal.Replaced> replaced = new ArrayList<>();
		for (Journal.Replaced one : all) {
			if (Objects.equals(one.merged(), merged)) {
				replaced.add(one);
			}
		}
		List<FileRecord.Replaced> reached = history != null
				? reached(document.text(), history, replaced)
				: null;
		if (reached == null && !replaced.isEmpty()) {
			reached = new ArrayList<>();
			history = leadingTo(document.text(), replaced, reached);
		}
		if (opened.unsaved() && behind &&
				(history == null || !history.behind())) {
			// It stays so, also where nothing can be undone.
			history = history != null ? history : new Document.History(
					List.of(), List.of(), 0, 0, new Document.Selection(0, 0));
			history = new Document.History(history.undo(), history.redo(),
					history.revision(), history.state(), history.selection(),
					true);
		}
		if (history != null && opened.unsaved() && stored == null) {
			stored = stored(path, opened.revision());
		}
		if (history != null) {
			document.restore(history);
		}
		// Unsaved text is saved again where undo or redo find the base.
		document.markSaved(!opened.unsaved()
				? document.state()
				: history != null && stored != null
						? savedAt(document.text(), history, stored)
						: -1);
		FileRecord.Side now = kept != null ? kept.now() : null;
		return new Opened(document, opened.unsaved(), opened.revision(),
				opened.journal(), opened.id(), opened.noted(),
				opened.unreadable(), opened.damaged(), new FileRecord.Side(
				opened.revision(), merged, false, opened.side().read(),
				opened.side().text(), now != null ? now.taken() : 0,
				now != null && now.again()),
				kept != null ? kept.other() : null,
				reached != null ? reached : List.of());
	}

	// Null unless storage is at revision.
	private Text stored(ProjectPath path, String revision) {
		if (revision == null) {
			return null;
		}
		Read read = store.read(path, Document.MAX_BYTES);
		return read instanceof Content content &&
				revision.equals(content.revision())
				? decode(content.bytes())
				: null;
	}

	// The oldest state at which undo or redo find exactly stored, on the side
	// of the merge the text is on, as only that is of its base; -1 when none
	// does. Texts of another length are told apart without reading.
	private static int savedAt(Text text, Document.History history,
			Text stored) {
		Document walked = new Document(text);
		if (!walked.restore(history)) {
			return -1;
		}
		while (walked.canUndo()) {
			walked.undo();
		}
		for (; walked.isBehind() != history.behind() ||
				!same(walked.text(), stored); walked.redo()) {
			if (!walked.canRedo()) {
				return -1;
			}
		}
		return walked.state();
	}

	// The history kept for stored with typed as one more step; else null.
	private Histories.Kept typedOnStored(ProjectPath path, Text stored,
			Text typed) {
		Histories.Kept kept = histories.find(path,
				Histories.hash(stored));
		if (kept == null) {
			return null;
		}
		Document document = new Document(stored, Document.bytes(stored));
		return document.restore(kept.history()) &&
				document.replace(0, stored.length(), typed)
				? new Histories.Kept(document.history(), kept.merged(),
						kept.now(), kept.other())
				: null;
	}

	// Null when one of them is not found.
	private static List<FileRecord.Replaced> reached(Text text,
			Document.History history, List<Journal.Replaced> replaced) {
		List<FileRecord.Replaced> reached = new ArrayList<>();
		if (replaced.isEmpty()) {
			return reached;
		}
		Document walked = new Document(text);
		if (!walked.restore(history)) {
			return null;
		}
		List<Journal.Replaced> sought = new ArrayList<>(replaced);
		int undone = 0;
		for (find(walked, sought, reached); walked.canUndo(); ++undone) {
			walked.undo();
			find(walked, sought, reached);
		}
		while (undone-- > 0) {
			walked.redo();
		}
		while (walked.canRedo()) {
			walked.redo();
			find(walked, sought, reached);
		}
		return sought.isEmpty() ? reached : null;
	}

	private static void find(Document walked, List<Journal.Replaced> sought,
			List<FileRecord.Replaced> reached) {
		for (int i = sought.size(); i-- > 0; ) {
			if (same(walked.text(), sought.get(i).text())) {
				reached.add(new FileRecord.Replaced(
						sought.remove(i).number(), walked.state()));
			}
		}
	}

	// Undo leads to each of replaced, the newest first.
	private static Document.History leadingTo(Text text,
			List<Journal.Replaced> replaced,
			List<FileRecord.Replaced> reached) {
		List<Document.History.Step> steps = new ArrayList<>();
		Document.Selection start = new Document.Selection(0, 0);
		int state = 0;
		for (int i = 0, n = replaced.size(); i < n; ++i) {
			Text from = replaced.get(i).text();
			Text to = i + 1 < n ? replaced.get(i + 1).text() : text;
			reached.add(new FileRecord.Replaced(replaced.get(i).number(),
					++state));
			List<Document.Change> changes = List.of(
					new Document.Change(0, from, to));
			steps.add(new Document.History.Step(changes, start, start, state,
					state + 1, Document.grown(changes)));
		}
		return new Document.History(steps, List.of(), state + 1, state + 1,
				start);
	}

	private static boolean same(Text a, Text b) {
		if (a.length() != b.length() || a.lineCount() != b.lineCount()) {
			return false;
		}
		for (int i = a.lineCount(); i-- > 0; ) {
			if (!a.line(i).equals(b.line(i))) {
				return false;
			}
		}
		return true;
	}

	private static Opening recovered(ProjectPath path,
			Journal.Recovered recovered, boolean noted) {
		if (recovered.tooLarge()) {
			return tooLarge(path, null, null);
		}
		Text text = recovered.text();
		return new Opened(new Document(text, Document.bytes(text)), true,
				recovered.header().base(), recovered.revision(),
				recovered.header().id(), noted, null, false,
				recovered.header().merged(), recovered.header().read());
	}

	private record Unread(Said reason, boolean damaged) {
	}

	private static Unopened unopened(Said reason, Unread unread,
			Found found, String revision) {
		return new Unopened(reason, unread != null ? unread.reason() : null,
				unread != null && unread.damaged(), found, revision);
	}

	// unread: why its journal could not be read, or null.
	private Opening read(ProjectPath path, long size, Unread unread) {
		if (size > Document.MAX_BYTES) {
			// Its first bytes tell a picture without reading it.
			byte[] head = store.head(path, FileKind.HEAD);
			return head != null && FileKind.picture(head) != null
					? picture(path, unread, null)
					: tooLarge(path, unread, null);
		}
		Read read = store.read(path, Document.MAX_BYTES);
		if (read instanceof ProjectFiles.Failed failed &&
				ProjectFiles.TOO_LARGE.equals(failed.said())) {
			return tooLarge(path, unread, null);
		} else if (ProjectFiles.isNoMemory(read)) {
			return tooLargeHere(path, unread);
		}
		if (!(read instanceof Content content)) {
			return unopened(CapturedFiles.said(path, read), unread,
					read == null ? Found.MISSING : Found.UNAVAILABLE, null);
		}
		byte[] bytes = content.bytes();
		// What the file is, by its bytes; its name says nothing.
		if (FileKind.picture(bytes) != null) {
			return picture(path, unread, content.revision());
		}
		if (bytes.length > Document.MAX_BYTES) {
			return tooLarge(path, unread, content.revision());
		}
		Text text = decode(bytes);
		if (text == null) {
			return unopened(Said.of(Said.Kind.NOT_A_TEXT_FILE,
					path.toString()), unread, Found.NOT_TEXT,
					content.revision());
		}
		return new Opened(new Document(text, Document.bytes(text)), false,
				content.revision(), -1, 0, false,
				unread != null ? unread.reason() : null,
				unread != null && unread.damaged(), null,
				content.revision());
	}

	// Null when they are not text the editor opens.
	private static Text decode(byte[] bytes) {
		List<String> lines = bytes.length <= Document.MAX_BYTES
				? SourceText.split(bytes)
				: null;
		if (lines == null) {
			return null;
		}
		for (int i = 0; i < lines.size(); ++i) {
			String line = lines.get(i);
			if (line.indexOf('\0') >= 0) {
				return null;
			}
			lines.set(i, line.replace('\u00a0', ' '));
		}
		return Text.ofLines(lines);
	}

	private static Unopened picture(ProjectPath path, Unread unread,
			String revision) {
		return unopened(Said.of(Said.Kind.A_PICTURE, path.toString()), unread,
				Found.NOT_TEXT, revision);
	}

	// A file within the limit that this device has no memory for.
	private static Unopened tooLargeHere(ProjectPath path, Unread unread) {
		return unopened(Said.of(Said.Kind.TOO_LARGE_HERE, path.toString()),
				unread, Found.TOO_LARGE, null);
	}

	private static Unopened tooLarge(ProjectPath path, Unread unread,
			String revision) {
		return unopened(Said.of(Said.Kind.LARGER_THAN, path.toString(),
				String.valueOf(Document.MAX_BYTES / (1024 * 1024))), unread,
				Found.TOO_LARGE, revision);
	}
}
