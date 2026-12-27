package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;

/**
 * What the project knows of one file, on the main thread: its document
 * while it is in memory, the stored revision its text was last equal
 * to, the one operation on storage in flight for it, and what its
 * journal is. It does no I/O: an operation starts as a {@link Request},
 * a write of the journal as a {@link Flush} the worker completes by
 * itself, and what storage gave is adopted only for the request still
 * current, so text and base change together, before the listeners of
 * the document hear. Nobody else writes what it knows of the journal:
 * each change of it is a method here.
 */
final class FileRecord {
	enum Kind {
		OPEN, RELOAD, SAVE, CHECK, MOVE
	}

	// ticket tells requests apart; document is null when not in memory,
	// with its revision and state then; base is what it expects, of the text
	// over level merges.
	record Request(Kind kind, int ticket, Document document, int revision,
			int state, String base, int level) {
	}

	// One worker task: hold text at revision to, by appending changes when
	// the journal is at from, else by a snapshot with header; with a null
	// header, go. to also tells the writes apart.
	record Flush(Journal.Header header, Text text, int from, int to,
			List<Document.Change> changes) {
		boolean removes() {
			return header == null;
		}
	}

	// As the last write sent leaves it; settled tells whether the worker
	// said so too.
	enum Journaled {
		NONE,
		TEXT,
		// One is there that could not be read. It stays until the user gives it
		// up; when they type, the journal puts it aside first.
		UNREADABLE,
		// Text storage holds too, of a file not in memory; it goes by the next
		// write.
		SAVED
	}

	/**
	 * A step of the history that merged the text with the one stored at
	 * revision: the state it made, and the base of the text before. made is
	 * the text it gave, null where that is not known anymore.
	 */
	record Merge(int state, String before, String revision, Text made) {
	}

	// state: the document state that was this text; it is kept while undo
	// or redo lead there. merge is null where the stored text took its place.
	record Replaced(int number, int state, Merge merge) {
	}

	// A rename gives it another path.
	ProjectPath path;
	// The tickets of the timers that flush the document.
	Document.Listener listener;
	int timer;
	int limit;
	// What storage was last seen to hold, compared with the base, and its
	// revision then. An observation: only taking the stored text, a save or
	// the user's consent make it the base.
	FileTexts.Found found = FileTexts.Found.SAME;
	String seen;
	// Whether Git has a merge of it open, as last seen.
	boolean merging;
	// Callers about to be told that the document is there.
	int awaited;
	OpenProject.Runs runs = OpenProject.Runs.UNKNOWN;
	int runsRevision = -1;
	// Read on the worker too.
	volatile int runsAsked = -1;
	// Where its history was kept.
	int historyAt;
	Document.Selection historySelection;

	private final List<Runnable> waiting = new ArrayList<>();
	private Document document;
	// The merges Undo and Redo lead over, oldest first, and how many of them
	// are in the text as it is. A text is based on what it was merged with,
	// so there is one base more: that of the text over so many merges. What
	// is saved or kept holds for the text and those that come from it by
	// Redo, never for what Undo leads to under a merge: that is in conflict
	// by its own base.
	private final List<Merge> merges = new ArrayList<>();
	private final List<String> bases = new ArrayList<>();
	private int applied;
	// What ends the marks of a merge that is open in the text, or null; it
	// holds once looked.
	private String marks;
	private boolean looked;
	// While what is written is about to be put aside by a merge.
	private String mergedInto;
	private Request op;
	private int tickets;
	// Over how many merges the text was that the user chose to keep over its
	// base; -1 for none.
	private int keptAt = -1;
	// Why the last save of it failed, other than for a conflict; null once
	// it is saved or has no unsaved text.
	private Said refused;
	// While UNREADABLE: why, and whether reading again finds the same.
	private Journaled journal = Journaled.NONE;
	private Said unreadable;
	private boolean damaged;
	// The identity of the journal that holds the unsaved text, see
	// Journal.Header. An identity belongs to one continuous text, so that
	// what a rename or a deletion was noted for is never taken for what came
	// afterwards. A record continues the identity of the journal it finds
	// only when no note names that journal. One that a note names is the
	// text of the file renamed away or deleted, whatever is under its name
	// now: a new file, or the same text listed again because the note could
	// not be finished. While the user only looks at it, nothing is written.
	// What they do with it, typing or keeping it, is another text with
	// another identity, written whole, and the journal puts the noted one
	// aside instead of writing over it. So replaying a note can only take
	// what it was made for. The note of a deletion is dropped the moment
	// storage has a file at its path again (FileTexts), so that what is
	// under the name then is that file's alone.
	private long lineage;
	// A note names the journal that is there: the next text written is
	// another one's.
	private boolean another;
	private Said failure;
	// The write the journal continues from, -1 when it starts again with a
	// snapshot; the last write sent and acknowledged; the document revision
	// as last sent, and its changes since.
	private int at = -1;
	private int writes;
	private int acked;
	private int flushed;
	private List<Document.Change> changes = new ArrayList<>();
	// While the file is being deleted, the revision whose text goes with it,
	// -1 without a document; else KEPT.
	private static final int KEPT = Integer.MIN_VALUE;
	private int discarding = KEPT;
	// How the journal was before that.
	private long lineageBefore;
	private int atBefore;
	private int writesBefore;
	// The replaced texts undo or redo still lead to, oldest first; the
	// revision the document was opened at.
	private final List<Replaced> replaced = new ArrayList<>();
	private int opened;

	FileRecord(ProjectPath path) {
		this.path = path;
		bases.add(null);
	}

	Document document() {
		return document;
	}

	// Null when unknown or there was no file.
	String base() {
		return bases.get(applied);
	}

	private void base(int level, String revision) {
		for (int i = level; i < bases.size(); ++i) {
			bases.set(i, revision);
		}
	}

	private void forgetMerges(String base) {
		merges.clear();
		bases.clear();
		bases.add(base);
		applied = 0;
		keptAt = -1;
		looked = false;
	}

	private boolean kept() {
		return keptAt >= 0 && applied >= keptAt;
	}

	/** The last merge in the text, or null. */
	Merge merge() {
		return applied > 0 ? merges.get(applied - 1) : null;
	}

	// Names the text the file has now for a deletion.
	int stamp() {
		return document != null ? document.revision() : -1;
	}

	// Until the deletion is over, this text is not written to the journal
	// again, whoever asks; text typed from now on is.
	void discard(boolean deleting) {
		discarding = deleting ? stamp() : KEPT;
		if (deleting) {
			// The journal as it is goes with the file. What is typed from now on is
			// another text, written whole.
			lineageBefore = lineage;
			atBefore = at;
			writesBefore = writes;
			lineage = Journal.identity();
			at = -1;
		}
	}

	// Nothing was asked of storage: the journal is still the one of this
	// text, unless what was typed since was written for itself.
	void stays() {
		discarding = KEPT;
		if (writes == writesBefore) {
			lineage = lineageBefore;
			at = atBefore;
		}
	}

	boolean discarded() {
		return discarding != KEPT && discarding == stamp();
	}

	// The stored file and the journal are gone, and text was typed since the
	// deletion was asked for: unsaved text of no file, for a new journal.
	void orphan() {
		discarding = KEPT;
		journal = Journaled.NONE;
		unreadable = null;
		at = -1;
		lineage = Journal.identity();
		replaced.clear();
		// Deleted here, not elsewhere: the text is of no file.
		base(0, null);
		keptAt = -1;
		see(FileTexts.Found.MISSING, null);
	}

	// Gone with the text the deletion was for: nothing is left to keep.
	void deleted() {
		discarding = KEPT;
		journal = Journaled.NONE;
		unreadable = null;
		replaced.clear();
	}

	Request pending() {
		return op;
	}

	// Its document is modified, or, when not in memory, it has a journal.
	boolean edited() {
		return document != null
				? document.isModified()
				: journal == Journaled.TEXT;
	}

	// Also one that cannot be read: what is built reads it there.
	boolean journaled() {
		return document == null && (journal == Journaled.TEXT ||
				journal == Journaled.UNREADABLE);
	}

	Said unreadable() {
		return journal == Journaled.UNREADABLE ? unreadable : null;
	}

	// Else the device had no memory for it, and it may be whole.
	boolean damaged() {
		return journal == Journaled.UNREADABLE && damaged;
	}

	Said failure() {
		return failure;
	}

	// Also when unsaved text could not be read.
	boolean unsaved() {
		return journal == Journaled.UNREADABLE || edited();
	}

	// Whether no save takes the unsaved text by itself, as far as is known.
	boolean stuck() {
		return unsaved() && (refused != null || unreadable() != null ||
				conflict() != null || found == FileTexts.Found.UNAVAILABLE);
	}

	// Why a save failed, null when it did not; returns whether that is new.
	boolean refuse(Said reason) {
		boolean told = reason != null && reason.equals(refused);
		refused = reason;
		return !told;
	}

	boolean needed() {
		return document != null || op != null ||
				journal != Journaled.NONE || acked != writes;
	}

	// As last seen; null when it does, cannot be read or nothing is unsaved.
	Said conflict() {
		if (!edited()) {
			return null;
		}
		Said.Kind why = switch (found) {
			case SAME, UNAVAILABLE -> null;
			// Also text of a file deleted here, until the user keeps it.
			case MISSING -> kept() && base() == null
					? null
					: Said.Kind.FILE_DELETED;
			case NOT_TEXT -> Said.Kind.NOT_TEXT_NOW;
			case TOO_LARGE -> Said.Kind.TOO_LARGE_NOW;
			default -> base() == null
					? Said.Kind.FILE_EXISTS
					: Said.Kind.FILE_CHANGED;
		};
		return why != null ? Said.of(why) : null;
	}

	/**
	 * Whether the user can decide the conflict: storage holds a text to
	 * reload, at a revision keeping can consent to, or no file. A picture or
	 * a file too large is in conflict too, so no save writes over it, but
	 * nothing of it can be reloaded and nothing consents to writing over it.
	 */
	boolean decides() {
		return conflict() != null && (found == FileTexts.Found.CHANGED ||
				found == FileTexts.Found.MISSING);
	}

	// The journal acknowledged everything sent and holds the document as it
	// is: its text when modified, nothing when not.
	boolean settled() {
		if (acked != writes || failure != null || document == null) {
			return acked == writes && failure == null;
		}
		return document.isModified()
				? at >= 0 && document.revision() == flushed
				: journal == Journaled.NONE ||
						journal == Journaled.UNREADABLE;
	}

	// For a file not in memory: its base, the user's consent, and what
	// storage was found to hold at revision.
	void recover(Journal.Header header, FileTexts.Found found,
			String revision) {
		recover(header, found, revision, false, false);
	}

	// noted: a note names the journal, so its identity is not continued.
	void recover(Journal.Header header, FileTexts.Found found,
			String revision, boolean noted, boolean merging) {
		forgetMerges(header.base());
		keptAt = header.kept() ? 0 : -1;
		this.merging = merging;
		journal = Journaled.TEXT;
		lineage = header.id();
		another = noted;
		see(found, revision);
	}

	// Where a note names the journal that is there, it is another text from
	// here: written whole, with an identity of its own.
	private void goOn() {
		if (another) {
			lineage = Journal.identity();
			another = false;
			at = -1;
		}
	}

	// Or is to have with its next write.
	long lineage() {
		return lineage;
	}

	// It is left as it is.
	void unread(Said reason, boolean damaged) {
		journal = Journaled.UNREADABLE;
		unreadable = reason;
		this.damaged = damaged;
		at = -1;
	}

	void dismissed() {
		if (journal == Journaled.UNREADABLE) {
			journal = Journaled.NONE;
			unreadable = null;
		}
	}

	// Whether the journal of a file not in memory kept the header with the
	// base and the consent as they are now.
	void headerKept(boolean kept) {
		failure = kept ? null : Said.of(Said.Kind.NO_JOURNAL);
	}

	// start is expected to start one.
	void whenIdle(Runnable start) {
		if (op == null) {
			start.run();
		} else {
			waiting.add(start);
		}
	}

	// None may be in flight.
	Request start(Kind kind) {
		if (op != null) {
			throw new IllegalStateException(op.kind() + " in flight");
		}
		op = new Request(kind, ++tickets, document,
				document != null ? document.revision() : -1,
				document != null ? document.state() : -1, base(),
				applied);
		return op;
	}

	// Returns whether it was current.
	boolean end(Request request) {
		if (request != op) {
			return false;
		}
		op = null;
		while (op == null && !waiting.isEmpty()) {
			waiting.remove(0).run();
		}
		return true;
	}

	/**
	 * Take document, opened from storage at revision, or from the journal
	 * at write journal based on it, -1 for none; replaced are the replaced
	 * texts its history leads to. Opened from storage, the file has no
	 * journal, unless {@link #unread} tells of one.
	 */
	boolean adoptOpened(Request request, Document document,
			String revision, int journal, List<Replaced> replaced) {
		return adoptOpened(request, document, revision, journal, 0,
				replaced);
	}

	boolean adoptOpened(Request request, Document document,
			String revision, int journal, long id,
			List<Replaced> replaced) {
		return adoptOpened(request, document, revision, journal, id, false,
				null, replaced);
	}

	// noted: a note names the journal, so its identity is not continued;
	// merged: the revision its journal says the text was merged with, or null.
	boolean adoptOpened(Request request, Document document,
			String revision, int journal, long id, boolean noted,
			String merged, List<Replaced> replaced) {
		if (request != op || this.document != null) {
			return false;
		}
		lineage = id;
		another = journal >= 0 && noted;
		this.document = document;
		boolean consent = kept();
		openMerges(revision, merged, replaced);
		keptAt = consent && journal >= 0 ? applied : -1;
		if (journal < 0) {
			see(FileTexts.Found.SAME, revision);
		}
		this.journal = journal >= 0 ? Journaled.TEXT : Journaled.NONE;
		unreadable = null;
		at = journal;
		writes = acked = Math.max(journal, 0);
		flushed = opened = document.revision();
		changes = new ArrayList<>();
		this.replaced.clear();
		this.replaced.addAll(replaced);
		return true;
	}

	// As the texts put aside tell of the merges, the text on revision.
	private void openMerges(String revision, String merged,
			List<Replaced> replaced) {
		forgetMerges(revision);
		List<Replaced> sorted = new ArrayList<>(replaced);
		Collections.sort(sorted, (a, b) -> a.number() - b.number());
		for (Replaced one : sorted) {
			Merge merge = one.merge();
			if (merge == null) {
				continue;
			}
			int last = merges.size() - 1;
			if (last >= 0 && merges.get(last).state() == merge.state()) {
				// Undone and made again: the text before was put aside twice.
				merges.remove(last);
				bases.remove(last + 1);
				applied = Math.min(applied, last);
			}
			merges.add(merge);
			bases.add(merge.revision());
			if (!document.redoes(merge.state())) {
				applied = merges.size();
			}
		}
		if (merged != null && (merge() == null ||
				!merged.equals(merge().revision()))) {
			// Of that merge no step is left.
			merges.add(applied, new Merge(-1, null, merged, null));
			bases.add(applied, null);
			++applied;
		}
		for (int i = 0; i < applied; ++i) {
			bases.set(i, merges.get(i).before());
		}
		bases.set(applied, revision);
	}

	// As sent, else -1.
	int holding() {
		return document != null && document.isModified() &&
				flushed == document.revision()
				? at
				: -1;
	}

	// Before anyone was told of it.
	int opened() {
		return opened;
	}

	/**
	 * Give the document text, stored at revision, as one change that can be
	 * undone, keeping the selection where it can; only while the document
	 * is still asked at revision at: as when the user asked for the stored
	 * text, or when a check started. Unsaved text goes from the screen only
	 * when its journal, as write held left it, was put aside under number
	 * aside; -1 for a document without unsaved text. changes, or null, are
	 * those that merge its text with text: it is unsaved, on revision.
	 */
	boolean adoptStored(Request request, Document asked, int at, Text text,
			List<Document.Change> merged, String revision, int aside,
			int held) {
		if (request != op || document == null || document != asked ||
				document.revision() != at ||
				document.isModified() != aside >= 0) {
			return false;
		}
		Document.Selection selection = document.selection();
		int was = document.state();
		if (aside >= 0) {
			// No journal now, unless one was sent since, as a fence does: that one
			// goes by the next write.
			if (this.at == held) {
				journal = Journaled.NONE;
			}
			this.at = -1;
		}
		Text before = document.text();
		document.beginBatch();
		if (merged != null) {
			for (Document.Change change : merged) {
				document.replace(change.start(), change.start() +
						change.removed().length(), change.inserted());
			}
			document.markSaved(-1);
		} else {
			document.replace(0, before.length(), text);
			document.select(sameLine(before, selection.anchor(), text),
					sameLine(before, selection.head(), text));
			document.markSaved(document.state());
		}
		// Without a change both were the same.
		boolean step = merged != null && document.state() != was;
		String under = base();
		if (step) {
			merges.add(new Merge(document.state(), under, revision, null));
			bases.add(revision);
			++applied;
		} else {
			base(applied, revision);
		}
		keptAt = -1;
		looked = false;
		see(FileTexts.Found.SAME, revision);
		document.endBatch();
		Merge merge = null;
		if (step) {
			// Folded lines may have added to it.
			merge = new Merge(document.state(), under, revision,
					document.text());
			merges.set(applied - 1, merge);
		}
		if (aside >= 0) {
			replaced.add(new Replaced(aside, was, merge));
		}
		return true;
	}

	// Past the last line of to, its end.
	private static int sameLine(Text from, int offset, Text to) {
		int line = from.lineOf(offset);
		if (line >= to.lineCount()) {
			return to.length();
		}
		return to.offsetOf(line, offset - from.lineStart(line));
	}

	// Seen, not taken: the base stays, and unsaved text on another base is
	// in conflict. Returns whether request was current.
	boolean observe(Request request, FileTexts.Found found,
			String revision) {
		if (request != op) {
			return false;
		}
		see(found, revision);
		return true;
	}

	private void see(FileTexts.Found found, String revision) {
		boolean text = found == FileTexts.Found.SAME ||
				found == FileTexts.Found.CHANGED;
		this.found = !text ? found : Objects.equals(revision, base())
				? FileTexts.Found.SAME
				: FileTexts.Found.CHANGED;
		seen = revision;
	}

	// The user consented to overwrite revision, null for none, at the next
	// save.
	void consent(String revision) {
		goOn();
		base(applied, revision);
		keptAt = applied;
		// No text the document had is what storage holds there.
		if (document != null) {
			document.markSaved(-1);
		}
		see(revision != null
				? FileTexts.Found.SAME
				: FileTexts.Found.MISSING, revision);
		at = -1;
	}

	// A save wrote it, or a check found exactly it there. Returns whether
	// request was current.
	boolean adoptSaved(Request request, String revision) {
		if (request != op || document != request.document()) {
			return false;
		}
		// Not of a text that a merge was undone to while it was written.
		base(request.level(), revision);
		keptAt = -1;
		see(FileTexts.Found.CHANGED, revision);
		// The journal header names the new base.
		at = -1;
		if (document != null) {
			document.markSaved(request.state());
		} else if (journal == Journaled.TEXT) {
			// Its journal is the text stored, and goes by the next flush.
			journal = Journaled.SAVED;
		}
		return true;
	}

	/**
	 * Which merges are in the text now. At each change, not once a step is
	 * told: a keyboard undoes several in one batch.
	 */
	private void followMerges() {
		int was = applied;
		while (applied > 0 &&
				document.redoes(merges.get(applied - 1).state())) {
			--applied;
		}
		while (applied < merges.size()) {
			int next = merges.get(applied).state();
			if (document.lastState() == next) {
				++applied;
			} else if (document.redoes(next)) {
				break;
			} else {
				// Typed where it was undone: nothing leads to it anymore.
				merges.subList(applied, merges.size()).clear();
				bases.subList(applied + 1, bases.size()).clear();
			}
		}
		if (applied != was) {
			// What was found is all the same, but not what the text is of, which
			// the journal header names.
			see(found, seen);
			at = -1;
			looked = false;
		}
	}

	void collect(Document.Change change) {
		changes.add(change);
		followMerges();
		if (looked && marks == null && applied > 0) {
			// Only the lines it touches can have become a mark.
			Text text = document.text();
			marks = StoredMerge.open(text, StoredMerge.name(
					merge().revision()), text.lineOf(change.start()),
					text.lineOf(change.start() +
							change.inserted().length()));
		} else {
			looked = false;
		}
	}

	/** What ends the marks of its last merge while there are any, or null. */
	String marks() {
		if (document == null || applied < 1) {
			return null;
		} else if (!looked) {
			marks = StoredMerge.open(document.text(),
					StoredMerge.name(merge().revision()));
			looked = true;
		}
		return marks;
	}

	/**
	 * What the journal is to hold before a merge with what was seen puts it
	 * aside: whole, and it says so, which tells it from text a reload
	 * replaced.
	 */
	Flush flushToMerge() {
		at = -1;
		mergedInto = seen;
		Flush flush = flush();
		mergedInto = null;
		return flush;
	}

	// What the journal is to write, or null when it is as it should be; it
	// counts as sent.
	Flush flush() {
		return flush(false);
	}

	/**
	 * At a fence also when the last write sent is not acknowledged: it may
	 * have failed unheard, so what the journal is to be is sent again, the
	 * text whole.
	 */
	Flush flush(boolean fence) {
		if (discarded()) {
			return null;
		}
		boolean unsure = fence && acked != writes;
		if (document == null) {
			// The last write of a file not in memory is the removal of a journal
			// whose text storage holds.
			if (journal != Journaled.SAVED &&
					!(unsure && journal == Journaled.NONE)) {
				return null;
			}
			journal = Journaled.NONE;
			return new Flush(null, null, -1, ++writes, List.of());
		}
		int revision = document.revision();
		List<Document.Change> changed = changes;
		// Undone to the text saved before while a save of another text is on
		// its way, the document has what storage is about to lose: it is
		// unsaved until main hears of that save.
		boolean saving = op != null && op.kind() == Kind.SAVE &&
				op.state() != document.state();
		if (!document.isModified() && !saving) {
			changes = new ArrayList<>();
			flushed = revision;
			// One that cannot be read is not this record's to remove.
			if (journal == Journaled.UNREADABLE ||
					journal == Journaled.NONE && !unsure) {
				return null;
			}
			journal = Journaled.NONE;
			at = -1;
			return new Flush(null, null, -1, ++writes, List.of());
		} else if (at >= 0 && revision == flushed && !unsure) {
			return null;
		}
		changes = new ArrayList<>();
		flushed = revision;
		if (journal != Journaled.TEXT) {
			// Unsaved text that starts anew: no journal there is its earlier state,
			// one that could not be read least of all.
			lineage = Journal.identity();
		}
		journal = Journaled.TEXT;
		unreadable = null;
		goOn();
		int from = unsure ? -1 : at;
		at = ++writes;
		Merge merge = merge();
		return new Flush(new Journal.Header(path, base(), kept(),
				kept() ? base() : null, false, lineage,
				merge != null ? merge.revision() : null, mergedInto),
				document.text(), from, writes, changed);
	}

	/**
	 * Only the answer to the last write sent tells how the journal is: the
	 * text counts as held once that write is acknowledged. An earlier write
	 * that failed counts as a failure until then.
	 */
	void acknowledge(Flush flush, boolean done) {
		if (flush.to() != writes) {
			// Nobody is told the text is held meanwhile.
			if (!done) {
				failure = Said.of(Said.Kind.NO_JOURNAL);
			}
			return;
		} else if (done) {
			acked = writes;
			failure = null;
			return;
		}
		at = -1;
		atBefore = -1;
		if (flush.removes() && journal == Journaled.NONE) {
			// It is still there, with the text it had.
			journal = Journaled.TEXT;
		}
		failure = Said.of(Said.Kind.NO_JOURNAL);
	}

	// The reload did not take the stored text after all: the journal holds
	// what was sent before, so whatever was typed since is written whole.
	void putBack() {
		at = -1;
	}

	// And forget them: neither undo nor redo lead to them anymore.
	List<Integer> unreachable() {
		if (replaced.isEmpty() || document == null) {
			return List.of();
		}
		Document.History history = document.history();
		List<Integer> gone = new ArrayList<>();
		for (int i = replaced.size(); i-- > 0; ) {
			int state = replaced.get(i).state();
			boolean reached = document.state() == state;
			for (Document.History.Step step : history.undo()) {
				reached |= step.stateBefore() == state;
			}
			for (Document.History.Step step : history.redo()) {
				reached |= step.stateAfter() == state;
			}
			if (!reached) {
				gone.add(replaced.remove(i).number());
			}
		}
		return gone;
	}

	// What reloads replaced stays, for the history the file opens with next.
	Document drop() {
		Document dropped = document;
		boolean consent = kept();
		document = null;
		forgetMerges(base());
		keptAt = consent ? 0 : -1;
		replaced.clear();
		return dropped;
	}
}
