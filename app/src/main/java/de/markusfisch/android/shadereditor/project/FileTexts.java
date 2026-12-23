package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
		String unreadable();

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
	 * replaced, each with the state undo or redo find it at. Made on the
	 * worker, so a device without the memory for it is told there.
	 */
	public record Opened(Document document, boolean unsaved,
			String revision, int journal, long id, boolean noted,
			String unreadable, boolean damaged,
			List<FileRecord.Replaced> replaced)
			implements Opening {
		public Text text() {
			return document.text();
		}
	}

	// reason tells the user why; found, never SAME or CHANGED, is what
	// storage holds in its place.
	public record Unopened(String reason, String unreadable,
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
	public record Checked(Found found, Text text, String revision,
			boolean equal) {
	}

	private final ProjectStore store;
	private final Journal journal;
	private final Histories histories;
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

		// What keeps the same for path again, once its deletion is undone.
		default Runnable keep(ProjectPath path) {
			return () -> {
			};
		}
	}

	// What was at a path before its deletion, in memory alone: the folders,
	// outer first, and the files.
	record Stored(List<ProjectPath> folders, Map<ProjectPath, Copy> files) {
	}

	record Copy(byte[] bytes, byte[] history, Runnable kept) {
	}

	// What a deletion answers; stored: null where there is no Undo.
	record Deletion(ProjectStore.Change change, Stored stored) {
	}

	// Set before anything is asked of this; null for none.
	Kept kept;
	// The rename storage made last, noted with its files, until main says
	// it knows of it; and a move the journals could not follow yet. Worker
	// only.
	private Journal.Note noted;
	private Journal.Note unfollowed;

	FileTexts(ProjectStore store, Journal journal, Histories histories,
			Executor worker, Executor main) {
		this.store = store;
		this.journal = journal;
		this.histories = histories;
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
				opening = withHistory(path, unread == null &&
						recovered != null
						? recovered(path, recovered, noted(path,
								recovered.header().id()))
						: read(path, size, unread));
			} catch (OutOfMemoryError e) {
				opening = tooLargeHere(path, unread);
			}
			Opening opened = opening;
			main.execute(() -> done.done(opened));
		});
	}

	// aside: the number the journal was put aside under, else -1.
	public record Reloaded(Opening opening, int aside) {
	}

	/**
	 * Open path as storage has it; when expect, only if storage is at seen.
	 * With held at 0 or more, the stored text is to replace unsaved text
	 * the journal holds at that write: before main is told, that journal is
	 * put aside, durable, and only if it holds exactly that write. From then
	 * on the file has no journal, whatever happens to main.
	 */
	public void reload(ProjectPath path, int held, boolean expect,
			String seen, Callback<Reloaded> done) {
		run(() -> {
			Opening opening;
			try {
				opening = read(path, ProjectStore.UNKNOWN, null);
			} catch (OutOfMemoryError e) {
				opening = tooLargeHere(path, null);
			}
			Reloaded reloaded = new Reloaded(opening, held >= 0 &&
					opening instanceof Opened opened && (!expect ||
					Objects.equals(seen, opened.revision()))
					? journal.putAside(path, held)
					: -1);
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
		run(() -> {
			Save save = save(path, text, base, state);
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
	void keepHistory(ProjectPath path, Text text,
			Document.History history) {
		run(() -> {
			try {
				String hash = Histories.hash(text);
				if (hash != null) {
					histories.write(path, hash, history);
				}
			} catch (OutOfMemoryError e) {
				// The text is kept elsewhere.
			}
		});
	}

	void forgetHistory(ProjectPath path) {
		run(() -> histories.remove(path));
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
	 * knows still lands with them.
	 */
	void move(Journal.Move move, Callback<ProjectStore.Change> done) {
		run(() -> {
			ProjectStore.Change made = change(move);
			main.execute(() -> done.done(made));
		});
	}

	/**
	 * Delete as move does, keeping in the same task what {@link #putBack}
	 * needs, unless that is more than {@link Document#MAX_BYTES}; what a
	 * refused deletion took is written back. history: the undo histories are
	 * of the stored texts.
	 */
	void delete(Journal.Move move, boolean history, Callback<Deletion> done) {
		run(() -> {
			Stored stored = keep(move.from(), history);
			ProjectStore.Change made = change(move);
			if (made instanceof ProjectStore.Refused && stored != null) {
				write(stored);
			}
			Deletion deletion = new Deletion(made, stored);
			main.execute(() -> done.done(deletion));
		});
	}

	// Whether what is at path now can be kept for Undo.
	void fits(ProjectPath path, Callback<Boolean> done) {
		run(() -> {
			Map<ProjectPath, ProjectStore.Entry> all = walk(path);
			long size = 0;
			if (all != null) {
				for (ProjectStore.Entry entry : all.values()) {
					size += entry.folder() ? 0 : Math.max(0, entry.size());
				}
			}
			boolean fits = size <= Document.MAX_BYTES;
			main.execute(() -> done.done(fits));
		});
	}

	private ProjectStore.Change change(Journal.Move move) {
		ProjectStore.Change change;
		// One move is noted at a time: not while the journals have yet to
		// follow the one before, nor while the files it is for cannot be read.
		Journal.Note note = unfollowed != null || noted != null
				? null
				: journal.noted(move);
		if (note == null || !journal.setNote(note)) {
			change = new ProjectStore.Refused(
					ProjectStore.Refusal.FAILED,
					"the journal cannot be written");
		} else {
			change = move.to() != null
					? store.rename(move.from(), move.to())
					: store.delete(move.from());
			if (move.to() == null && change instanceof
					ProjectStore.Refused refused && refused.refusal() ==
					ProjectStore.Refusal.ABSENT) {
				// Gone already: what is left to delete is the project's part.
				change = new ProjectStore.Done(null);
			}
			if (change instanceof ProjectStore.Done) {
				if (move.to() != null) {
					noted = note;
				} else {
					unfollowed = follow(note);
				}
			} else if (((ProjectStore.Refused) change).refusal() !=
					ProjectStore.Refusal.PARTIAL) {
				// Nothing happened; half of it is looked at when the project opens
				// again.
				journal.setNote(null);
			}
		}
		return change;
	}

	// What is at path and under it, a folder before what it holds; null
	// where a folder cannot be listed or a name is none of a project.
	private Map<ProjectPath, ProjectStore.Entry> walk(ProjectPath path) {
		Map<ProjectPath, ProjectStore.Entry> all = new LinkedHashMap<>();
		String in = path.getFolder();
		List<ProjectPath> folders = new ArrayList<>();
		folders.add(in.isEmpty() ? null : ProjectPath.of(in));
		for (int i = 0; i < folders.size(); ++i) {
			ProjectPath folder = folders.get(i);
			if (!(store.list(folder)
					instanceof ProjectStore.Entries entries)) {
				return null;
			}
			for (ProjectStore.Entry entry : entries.entries()) {
				// The first listing is for path itself.
				if (i == 0 && !entry.name().equals(path.getFileName())) {
					continue;
				}
				var at = ProjectPath.parse(folder == null
						? entry.name()
						: folder + "/" + entry.name());
				if (!at.isSuccess()) {
					return null;
				}
				all.put(at.value(), entry);
				if (entry.folder()) {
					folders.add(at.value());
				}
			}
		}
		return all;
	}

	// Null when it cannot all be read or is too large, which holds up no
	// deletion.
	private Stored keep(ProjectPath path, boolean history) {
		try {
			Map<ProjectPath, ProjectStore.Entry> all = walk(path);
			if (all == null || all.isEmpty()) {
				return null;
			}
			List<ProjectPath> folders = new ArrayList<>();
			Map<ProjectPath, Copy> files = new LinkedHashMap<>();
			long left = Document.MAX_BYTES;
			for (Map.Entry<ProjectPath, ProjectStore.Entry> at :
					all.entrySet()) {
				ProjectPath file = at.getKey();
				if (at.getValue().folder()) {
					folders.add(file);
				} else if (store.read(file, left) instanceof Content content) {
					left -= content.bytes().length;
					files.put(file, new Copy(content.bytes(),
							history ? histories.keep(file) : null,
							kept != null ? kept.keep(file) : () -> {
							}));
				} else {
					return null;
				}
			}
			return new Stored(folders, files);
		} catch (OutOfMemoryError e) {
			return null;
		}
	}

	// Write what of stored is not there, a file before what is kept of it;
	// the first refusal, else Done.
	private ProjectStore.Change write(Stored stored) {
		for (ProjectPath folder : stored.folders()) {
			ProjectStore.Change change = store.createFolder(folder);
			if (change instanceof ProjectStore.Refused refused &&
					refused.refusal() != ProjectStore.Refusal.EXISTS) {
				return change;
			}
		}
		for (Map.Entry<ProjectPath, Copy> file : stored.files().entrySet()) {
			if (store.exists(file.getKey())) {
				continue;
			}
			Copy copy = file.getValue();
			ProjectStore.Change change = store.write(file.getKey(),
					copy.bytes(), null);
			if (change instanceof ProjectStore.Refused) {
				return change;
			}
			histories.putBack(file.getKey(), copy.history());
			copy.kept().run();
		}
		return new ProjectStore.Done(null);
	}

	// Where there is nothing at path now, in a folder that is there; all of
	// it or nothing.
	void putBack(ProjectPath path, Stored stored,
			Callback<ProjectStore.Change> done) {
		run(() -> {
			String in = path.getFolder();
			ProjectStore.Change change;
			if (store.exists(path)) {
				change = new ProjectStore.Refused(
						ProjectStore.Refusal.EXISTS, path + " exists");
			} else if (!in.isEmpty() && !(store.list(ProjectPath.of(in))
					instanceof ProjectStore.Entries)) {
				change = new ProjectStore.Refused(
						ProjectStore.Refusal.ABSENT, "there is no " + in);
			} else {
				change = write(stored);
				// What another made there meanwhile is left alone.
				if (change instanceof ProjectStore.Refused refused &&
						refused.refusal() != ProjectStore.Refusal.EXISTS &&
						refused.refusal() !=
								ProjectStore.Refusal.CONFLICT) {
					store.delete(path);
				}
			}
			ProjectStore.Change made = change;
			main.execute(() -> done.done(made));
		});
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

	private static final String ASTRAY = "the unsaved text cannot be " +
			"recovered: it cannot be read now";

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
	 * anymore, what is under the old name stays; while storage cannot tell,
	 * the note stays. Returns the move finished now, else null. On the
	 * worker, before the journals are looked at.
	 */
	Journal.Move recover() {
		Journal.Note note = journal.note();
		if (note == null) {
			return null;
		}
		Journal.Move move = note.move();
		Boolean from = exists(move.from());
		Boolean to = move.to() != null ? exists(move.to()) : Boolean.TRUE;
		if (Boolean.FALSE.equals(from) && Boolean.TRUE.equals(to)) {
			// Once more where a file could not be read or written just then; else
			// it stays noted for the next opening.
			Journal.Note left = follow(note);
			return left == null || follow(left) == null ? move : null;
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
		boolean followed = left.files().isEmpty() &&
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
			boolean noted) {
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
						checked.revision(), noted(path, header.id())));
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
					!known.contains(path) &&
					!scan.headers().containsKey(path) &&
					check(path, null, null, false).found() ==
							Found.MISSING && journal.promote(path)) {
				Journal.Header header = journal.header(path);
				if (header != null) {
					unsaved.add(new Unsaved(header, Found.MISSING, null,
							false));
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
						ProjectFiles.TOO_LARGE.equals(failed.reason())) {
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
				ProjectFiles.TOO_LARGE.equals(failed.reason())) {
			return new Checked(Found.TOO_LARGE, null, null, false);
		}
		if (!(read instanceof Content content)) {
			return new Checked(Found.UNAVAILABLE, null, null, false);
		}
		String revision = content.revision();
		if (revision.equals(base)) {
			// Text typed back to what is stored is saved too.
			return new Checked(Found.SAME, null, base, unsaved &&
					holds(content.bytes(), path, mine));
		} else if (content.bytes().length > Document.MAX_BYTES) {
			return new Checked(Found.TOO_LARGE, null, revision, false);
		} else if (unsaved) {
			// What is there now may be no text at all: then nothing of it can be
			// reloaded.
			return decode(content.bytes()) == null
					? new Checked(Found.NOT_TEXT, null, revision, false)
					: new Checked(Found.CHANGED, null, revision,
							holds(content.bytes(), path, mine));
		}
		Text text = decode(content.bytes());
		return text != null
				? new Checked(Found.CHANGED, text, revision, false)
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
	static String unstorable(Text text) {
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
					return "line " + (n + 1) + " has a character at " +
							(i + 1) + " that a file cannot hold";
				}
			}
		}
		return null;
	}

	private Save save(ProjectPath path, Text text, String base, int state) {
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
		}
		if (written == null) {
			return new Save(state, null, null);
		}
		// Not written as another text and then called saved.
		String problem = unstorable(written);
		if (problem != null) {
			return new Save(state, new OpenProject.Failed(problem), null);
		}
		Text bytes = written;
		ProjectStore.Change change = store.write(path,
				out -> TextBytes.write(bytes, out), base);
		if (change instanceof ProjectStore.Done done) {
			return new Save(state, new OpenProject.Saved(done.revision()),
					null);
		}
		ProjectStore.Refused refused = (ProjectStore.Refused) change;
		if (refused.refusal() != ProjectStore.Refusal.CONFLICT) {
			return new Save(state, new OpenProject.Failed(refused.reason()),
					null);
		}
		return new Save(state, new OpenProject.Conflict(refused.reason()),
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
	// to each, else by one step for each, the newest first.
	private Opening withHistory(ProjectPath path, Opening opening) {
		if (!(opening instanceof Opened opened)) {
			return opening;
		}
		Document document = opened.document();
		String hash = histories.has(path)
				? Histories.hash(document.text())
				: null;
		Document.History kept = hash != null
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
		if (kept == null && hash != null) {
			histories.remove(path);
		}
		List<Journal.Replaced> replaced;
		try {
			replaced = journal.replaced(path);
		} catch (OutOfMemoryError e) {
			replaced = List.of();
		}
		List<FileRecord.Replaced> reached = kept != null
				? reached(document.text(), kept, replaced)
				: null;
		if (reached == null && !replaced.isEmpty()) {
			reached = new ArrayList<>();
			kept = leadingTo(document.text(), replaced, reached);
		}
		if (kept != null && opened.unsaved() && stored == null) {
			stored = stored(path, opened.revision());
		}
		if (kept != null) {
			document.restore(kept);
		}
		// Unsaved text is saved again where undo or redo find the base.
		document.markSaved(!opened.unsaved()
				? document.state()
				: kept != null && stored != null
						? savedAt(document.text(), kept, stored)
						: -1);
		return reached == null || reached.isEmpty() ? opened : new Opened(
				document, opened.unsaved(), opened.revision(),
				opened.journal(), opened.id(), opened.noted(),
				opened.unreadable(), opened.damaged(), reached);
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

	// The oldest state at which undo or redo find exactly stored; -1 when
	// none does. Texts of another length are told apart without reading.
	private static int savedAt(Text text, Document.History history,
			Text stored) {
		Document walked = new Document(text);
		if (!walked.restore(history)) {
			return -1;
		}
		while (walked.canUndo()) {
			walked.undo();
		}
		for (; !same(walked.text(), stored); walked.redo()) {
			if (!walked.canRedo()) {
				return -1;
			}
		}
		return walked.state();
	}

	// The history kept for stored with typed as one more step; else null.
	private Document.History typedOnStored(ProjectPath path, Text stored,
			Text typed) {
		Document.History history = histories.find(path,
				Histories.hash(stored));
		if (history == null) {
			return null;
		}
		Document document = new Document(stored, Document.bytes(stored));
		return document.restore(history) &&
				document.replace(0, stored.length(), typed)
				? document.history()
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
				recovered.header().id(), noted, null, false, List.of());
	}

	private record Unread(String reason, boolean damaged) {
	}

	private static Unopened unopened(String reason, Unread unread,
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
				ProjectFiles.TOO_LARGE.equals(failed.reason())) {
			return tooLarge(path, unread, null);
		} else if (ProjectFiles.isNoMemory(read)) {
			return tooLargeHere(path, unread);
		}
		if (!(read instanceof Content content)) {
			return unopened(CapturedFiles.problem(path, read), unread,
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
			return unopened(path + " is not a text file", unread,
					Found.NOT_TEXT, content.revision());
		}
		return new Opened(new Document(text, Document.bytes(text)), false,
				content.revision(), -1, 0, false,
				unread != null ? unread.reason() : null,
				unread != null && unread.damaged(), List.of());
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
		return unopened(path + " is a picture, not text", unread,
				Found.NOT_TEXT, revision);
	}

	// A file within the limit that this device has no memory for.
	private static Unopened tooLargeHere(ProjectPath path, Unread unread) {
		return unopened(path + " is too large for this device", unread,
				Found.TOO_LARGE, null);
	}

	private static Unopened tooLarge(ProjectPath path, Unread unread,
			String revision) {
		return unopened(path + " is larger than " +
				Document.MAX_BYTES / (1024 * 1024) + " MiB", unread,
				Found.TOO_LARGE, revision);
	}
}
