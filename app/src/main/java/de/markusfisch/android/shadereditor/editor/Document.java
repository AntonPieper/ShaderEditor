package de.markusfisch.android.shadereditor.editor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;

// One file being edited: its text, its selection and their undo history.
// Listeners hear of each change, and once more when an edit or a batch is
// complete. Used on one thread; its texts may be read on any.
public final class Document {
	// The most bytes of UTF-8 a text may grow to by editing; files are opened
	// for editing up to the same size.
	public static final long MAX_BYTES = 16L * 1024 * 1024;

	public record Change(int start, Text removed, Text inserted) {
		// An offset inside or at either end of the removed range ends up behind
		// the inserted text, so a caret stays behind what was typed.
		public int map(int offset) {
			return offset < start
					? offset
					: Math.max(offset - removed.length(), start) +
							inserted.length();
		}
	}

	public record Selection(int anchor, int head) {
		public int start() {
			return Math.min(anchor, head);
		}

		public int end() {
			return Math.max(anchor, head);
		}

		public boolean isEmpty() {
			return anchor == head;
		}
	}

	// What goes with a character typed at an offset of the text with it,
	// or null.
	public interface TypedRule {
		Change after(Text text, int at);
	}

	// Lines that something else shows in the place of, which a caret that
	// moves goes over.
	public interface Folds {
		// line, or if it is hidden the next one shown further down or up:
		// -1 or the count of lines where there is none.
		int shown(int line, boolean down);

		// The line count lines further down, without counting those of a
		// function that is folded; may be beyond an end of the text.
		default int after(int line, int count) {
			return line + count;
		}

		// Something is selected where it is to be seen, not by a move.
		void selected();

		// Shows what hides any of the lines from from to to; false if
		// nothing does.
		boolean open(int from, int to);

		// Whether erasing from from to to is not for the document to do.
		default boolean guards(Text text, int from, int to) {
			return open(text.lineOf(from), text.lineOf(to));
		}

		// Where a move to anchor and head goes in lines that are written
		// in as something else; null for elsewhere.
		default Selection inside(int anchor, int head, boolean forward) {
			return null;
		}

		// Does what Enter does there; false for elsewhere.
		default boolean enter() {
			return false;
		}

		// What text becomes that someone brings in the place of what is
		// from from to to.
		default Text incoming(int from, int to, Text text) {
			return text;
		}

		// At the end of a step, for what it needs besides, as a part of it.
		default void finish() {
		}
	}

	public interface Listener {
		// Also inside a batch; before is the text the change was made to. It
		// must not edit the document.
		default void onChange(Change change, Text before) {
		}

		// Once per edit or selection, or at the end of the outermost batch.
		default void onUpdate() {
		}

		default void onRefused(String reason) {
		}

		// Undo was asked of a step of link; see Link.
		default void onUndoLinked(Link link) {
		}
	}

	// An action beyond the text that a step belongs to, such as a rename of a
	// file: Undo of that step asks the listeners, of which the one that knows
	// the action takes back all of it through undoLinked, or nothing. It
	// holds what the action did, not who did it, since it outlives them.
	public interface Link {
	}

	// What a document keeps besides its text, for a document of the same text.
	// Which state was saved is not part of it. behind: see isBehind().
	public record History(List<Step> undo, List<Step> redo, int revision,
			int state, Selection selection, boolean behind) {
		public History {
			undo = List.copyOf(undo);
			redo = List.copyOf(redo);
		}

		public History(List<Step> undo, List<Step> redo, int revision,
				int state, Selection selection) {
			this(undo, redo, revision, state, selection, false);
		}

		// grown is the bytes the step adds to the text; parts: see part().
		public record Step(List<Change> changes, Selection selectionBefore,
				Selection selectionAfter, int stateBefore, int stateAfter,
				long grown, boolean parts) {
			public Step {
				changes = List.copyOf(changes);
			}

			public Step(List<Change> changes, Selection selectionBefore,
					Selection selectionAfter, int stateBefore, int stateAfter,
					long grown) {
				this(changes, selectionBefore, selectionAfter, stateBefore,
						stateAfter, grown, false);
			}
		}
	}

	interface Clock {
		long millis();
	}

	// A run of typing ends after a pause this long.
	private static final long TYPING_PAUSE = 1000;
	// The history keeps at most this many steps, and drops the oldest
	// while their texts add up to more characters than MAX_CHARS. The
	// newest step is always kept.
	private static final int MAX_STEPS = 1000;
	private static final int MAX_CHARS = 4_000_000;

	private final ArrayDeque<Step> undo = new ArrayDeque<>();
	private final ArrayDeque<Step> redo = new ArrayDeque<>();
	private final Clock clock;
	private final boolean readOnly;
	private Listener[] listeners = new Listener[0];
	private Text text;
	private int revision;
	// The revision that first made the text; undo and redo return to it.
	private int state;
	private int saved;
	private Selection selection = new Selection(0, 0);
	private int batches;
	// Whether the folds add to the step that ends.
	private boolean finishing;
	private boolean finishes;
	private boolean updated;
	// See take.
	private boolean taking, said;
	private boolean restoring;
	// Becomes a step of the history when the batch ends.
	private Step batchStep;
	// The step batchStep continues if it is typing.
	private Step continued;
	// The step that typing may continue.
	private Step typing;
	private TypedRule rule;
	private Folds folds;
	// Whether the selection moved since the last change of this batch.
	private boolean moved;
	private int historyChars;
	private boolean behind;
	// The bytes of UTF-8 of the text.
	private long bytes;

	public Document(Text text) {
		this(text, bytes(text));
	}

	// bytes is what bytes(Text) counts, so the text need not be counted.
	public Document(Text text, long bytes) {
		this(text, bytes, () -> System.nanoTime() / 1_000_000);
	}

	Document(Text text, Clock clock) {
		this(text, bytes(text), clock);
	}

	private Document(Text text, long bytes, Clock clock) {
		this(text, bytes, clock, false);
	}

	private Document(Text text, long bytes, Clock clock, boolean readOnly) {
		this.text = text;
		this.bytes = bytes;
		this.clock = clock;
		this.readOnly = readOnly;
	}

	// To look at text, which another document may be editing: it has a
	// selection of its own and refuses every edit, without telling the
	// listeners. It costs the same for a text of any size.
	public static Document readOnly(Text text) {
		return new Document(text, 0, () -> 0, true);
	}

	public boolean isReadOnly() {
		return readOnly;
	}

	// Lines joined by '\n'; a lone surrogate counts as two.
	public static long bytes(Text text) {
		long bytes = text.lineCount() - 1;
		for (int i = text.lineCount(); i-- > 0; ) {
			String line = text.line(i);
			for (int j = line.length(); j-- > 0; ) {
				char c = line.charAt(j);
				bytes += c < 0x80 ? 1
						: c < 0x800 || Character.isSurrogate(c) ? 2 : 3;
			}
		}
		return bytes;
	}

	// The bytes changes add to a text, for a step not taken from a document.
	public static long grown(List<Change> changes) {
		long grown = 0;
		for (Change change : changes) {
			grown += bytes(change.inserted()) - bytes(change.removed());
		}
		return grown;
	}

	// Its texts are shared, so it costs a list of the steps. The step of an
	// open batch is in it as if the batch ended now.
	public History history() {
		// A step of an action cannot be taken back without it, which is
		// not kept: the history begins behind the last such step.
		ArrayDeque<Step> kept = new ArrayDeque<>();
		for (Step step : undo) {
			if (step.link != null) {
				kept.clear();
			} else {
				kept.addLast(step);
			}
		}
		List<History.Step> undone = export(kept);
		if (batchStep != null && batchStep.link != null) {
			undone.clear();
		} else if (batchStep != null) {
			undone.add(new History.Step(batchStep.changes,
					batchStep.selectionBefore, selection,
					batchStep.stateBefore, state, batchStep.grown,
					batchStep.parts));
		}
		return new History(undone, export(redo), revision, state,
				selection, behind);
	}

	// A document that is read-only, in a batch, has a history of its own, or
	// whose text cannot hold the history's selection keeps its own and returns
	// false. Whether it is modified stays as it is; listeners are not told.
	public boolean restore(History history) {
		Selection selected = history.selection();
		int length = text.length();
		if (readOnly || batches > 0 || !undo.isEmpty() || !redo.isEmpty() ||
				selected.anchor() < 0 || selected.anchor() > length ||
				selected.head() < 0 || selected.head() > length) {
			return false;
		}
		for (History.Step step : history.undo()) {
			undo.addLast(restore(step));
		}
		for (History.Step step : history.redo()) {
			redo.addLast(restore(step));
		}
		historyChars = 0;
		for (Step step : undo) {
			historyChars += step.chars;
		}
		for (Step step : redo) {
			historyChars += step.chars;
		}
		revision = Math.max(revision, history.revision());
		saved = state == saved ? history.state() : -1;
		state = history.state();
		behind = history.behind();
		selection = selected;
		typing = null;
		return true;
	}

	// Undo and redo lead nowhere from here; the text stays, and whether it is
	// modified. Not in a batch.
	public void forgetHistory() {
		if (batches > 0 || undo.isEmpty() && redo.isEmpty()) {
			return;
		}
		beginBatch();
		undo.clear();
		redo.clear();
		typing = null;
		historyChars = 0;
		// Whether something can be undone is told.
		updated = true;
		endBatch();
	}

	/** Whether Undo, or Redo behind it, leads over a step that parts. */
	public boolean isCrossable() {
		for (Step step : behind ? redo : undo) {
			if (step.parts) {
				return true;
			}
		}
		return false;
	}

	public int historyChars() {
		return historyChars;
	}

	public Text text() {
		return text;
	}

	// The number of changes made so far.
	public int revision() {
		return revision;
	}

	// Undo and redo return to an earlier state; every other change makes a new
	// one. A save takes it with the text it saves.
	public int state() {
		return state;
	}

	public Selection selection() {
		return selection;
	}

	public void addListener(Listener listener) {
		listeners = Arrays.copyOf(listeners, listeners.length + 1);
		listeners[listeners.length - 1] = listener;
	}

	public void removeListener(Listener listener) {
		for (int i = listeners.length; i-- > 0; ) {
			if (listeners[i] == listener) {
				Listener[] rest = new Listener[listeners.length - 1];
				System.arraycopy(listeners, 0, rest, 0, i);
				System.arraycopy(listeners, i + 1, rest, i, rest.length - i);
				listeners = rest;
				return;
			}
		}
	}

	// Not after another edit, undo, redo or a selection elsewhere.
	public boolean isTyping() {
		return typing != null;
	}

	// To be seen there, also in lines that are hidden: see move for a caret
	// that is only on its way.
	public void select(int anchor, int head) {
		beginBatch();
		try {
			set(anchor, head);
			showSelected();
		} finally {
			endBatch();
		}
	}

	private void showSelected() {
		if (folds != null) {
			folds.selected();
		}
	}

	// Another place ends a run of typing.
	private void set(int anchor, int head) {
		int length = text.length();
		if (anchor < 0 || anchor > length || head < 0 || head > length) {
			throw new IndexOutOfBoundsException("Selection " + anchor +
					" to " + head + " of " + length);
		}
		if (anchor != selection.anchor() || head != selection.head()) {
			beginBatch();
			selection = new Selection(anchor, head);
			updated = true;
			if (!finishing) {
				typing = null;
				moved = true;
			}
			endBatch();
		}
	}

	// Null for none.
	public void setFolds(Folds folds) {
		this.folds = folds;
	}

	// As a key or a drag moves the caret or the head of a selection, forward
	// or back: over lines that are hidden, to the side it moves to, which may
	// be an end of the text. A selection takes such lines whole.
	public void move(int anchor, int head, boolean forward) {
		Selection inside = folds == null ? null
				: folds.inside(anchor, head, forward);
		if (inside != null) {
			anchor = inside.anchor();
			head = inside.head();
		} else if (folds != null) {
			boolean caret = anchor == head;
			head = shown(head, forward);
			anchor = caret ? head : whole(anchor, anchor > head);
		}
		set(anchor, head);
	}

	private int shown(int offset, boolean forward) {
		int line = text.lineOf(offset);
		int to = offset == 0 || offset == text.length() ? line
				: folds.shown(line, forward);
		return to == line ? offset
				: to < 0 ? 0
				: to >= text.lineCount() ? text.length()
				: forward ? text.lineStart(to) : lineEnd(to);
	}

	// The end of a selection at offset, its later one or not, around hidden
	// lines it is in.
	private int whole(int offset, boolean later) {
		int line = text.lineOf(offset);
		int to = folds.shown(line, later);
		return to == line ? offset
				: later ? to < text.lineCount() ? text.lineStart(to) - 1
						: text.length()
				: to < 0 ? 0 : lineEnd(to) + 1;
	}

	private int lineEnd(int line) {
		return text.lineStart(line) + text.line(line).length();
	}

	// The line count lines further down from the caret's, which goes over
	// hidden ones; may be beyond an end of the text.
	int lineAfter(int line, int count) {
		int to = folds != null ? folds.after(line, count) : line + count;
		return folds != null && to >= 0 && to < text.lineCount()
				? folds.shown(to, count > 0) : to;
	}

	// Whether erasing from from to to would take what is hidden, unseen: it
	// is shown instead.
	public boolean hides(int from, int to) {
		return folds != null && from < to && folds.guards(text, from, to);
	}

	// Whether Enter was for lines that are written in as something else.
	boolean entered() {
		return folds != null && !readOnly && folds.enter();
	}

	// Before text comes in at a caret that stands outside of hidden lines the
	// text starts or ends with: gives it a line of its own there, and returns
	// whether it had to.
	public boolean makeRoom(Text text) {
		int at = selection.head();
		int line = this.text.lineOf(at);
		if (folds == null || !selection.isEmpty() || text.length() == 0 ||
				folds.shown(line, true) == line ||
				folds.inside(at, at, true) != null) {
			return false;
		}
		beginBatch();
		boolean made = edit(at, at, Text.of("\n"), 1, true);
		if (at == 0) {
			set(0, 0);
		}
		endBatch();
		return made;
	}

	// What text, brought by someone in the place of what is from from to to,
	// is to be there: lines get what a comment has them begin with. An edit
	// of a tool is not asked about.
	public Text incoming(int from, int to, Text text) {
		return folds == null || readOnly || text.lineCount() == 1 ? text
				: folds.incoming(from, to, text);
	}

	// Has the folds add what they need at the end of this batch, also if it
	// changes nothing: a word is whole now.
	void finishes() {
		finishes = true;
	}

	// Has them add it now.
	public void finish() {
		beginBatch();
		finishes = true;
		endBatch();
	}

	// Replacing a range by the text it holds only moves the selection. Returns
	// false, and tells the listeners why, when the text would grow past
	// MAX_BYTES; false too when the document is read-only.
	public boolean replace(int from, int to, Text text) {
		return replace(from, to, text, bytes(text));
	}

	// Another text takes the place of all, by a reload and not by typing; said
	// where the caller tells of it.
	public boolean take(Text text, boolean said) {
		taking = true;
		this.said = said;
		boolean took = replace(0, this.text.length(), text);
		taking = false;
		return took;
	}

	// For a listener, while it hears of a change: Undo or Redo makes it.
	public boolean isRestoring() {
		return restoring;
	}

	// For a listener, while it hears of a change.
	public boolean isTaking() {
		return taking;
	}

	public boolean isSaid() {
		return said;
	}

	// bytes is what bytes(Text) counts, so the text need not be counted.
	public boolean replace(int from, int to, Text text, long bytes) {
		return put(from, to, text, bytes, false);
	}

	private boolean put(int from, int to, Text text, long bytes,
			boolean typed) {
		beginBatch();
		try {
			if (from == to && from == selection.head() && makeRoom(text)) {
				from = to = selection.head();
			}
			return edit(from, to, text, bytes, typed);
		} finally {
			endBatch();
		}
	}

	// A typed change joins the last step if that was typed less than a second
	// ago and touches what it changed. A rule may add a change to one typed
	// character, in a step of its own with it.
	public boolean type(int from, int to, Text text) {
		if (rule == null || text.length() != 1) {
			return put(from, to, text, bytes(text), true);
		}
		beginBatch();
		try {
			if (from == to && from == selection.head() && makeRoom(text)) {
				from = to = selection.head();
			}
			if (!edit(from, to, text, bytes(text), true)) {
				return false;
			}
			Change added = rule.after(this.text, from);
			if (added != null) {
				edit(added.start(), added.start() + added.removed().length(),
						added.inserted(), bytes(added.inserted()), false);
			}
			return true;
		} finally {
			endBatch();
		}
	}

	// Null for none.
	public void setTypedRule(TypedRule rule) {
		this.rule = rule;
	}

	// Changes until endBatch() are one undo step, typing only if all of them
	// are typing; listeners hear onUpdate once. Batches nest.
	public void beginBatch() {
		++batches;
	}

	public void endBatch() {
		if (batches == 0) {
			throw new IllegalStateException("No batch to end");
		}
		if (batches == 1 && folds != null &&
				(batchStep != null || finishes)) {
			finishes = false;
			finishing = true;
			try {
				folds.finish();
			} finally {
				finishing = false;
			}
		}
		if (--batches > 0) {
			return;
		}
		endStep();
		if (updated) {
			updated = false;
			for (Listener listener : listeners) {
				listener.onUpdate();
			}
		}
	}

	public boolean isInBatch() {
		return batches > 0;
	}

	public boolean canUndo() {
		return !undo.isEmpty() || batchStep != null;
	}

	public boolean canRedo() {
		return !redo.isEmpty();
	}

	// Call it inside a batch, after its edits; a batch without edits has no
	// step to link.
	public void link(Link link) {
		if (batchStep != null) {
			batchStep.link = link;
		}
	}

	// The step of the open batch parts the history: undone, and until it is
	// made again, the text is behind it. Told by the step itself, as it runs,
	// it holds within a batch and for a history that dropped its steps.
	public void part() {
		if (batchStep != null) {
			batchStep.parts = true;
			behind = false;
		}
	}

	public boolean isBehind() {
		return behind;
	}

	public boolean endsWith(Link link) {
		return endsWith(List.of(link));
	}

	// Whether the last steps are of links, the last step of the first one.
	public boolean endsWith(List<? extends Link> links) {
		endStep();
		Iterator<Step> steps = undo.descendingIterator();
		for (Link link : links) {
			if (!steps.hasNext() || steps.next().link != link) {
				return false;
			}
		}
		return true;
	}

	// Redo cannot make it again, since it would not make the rest of link.
	public void undoLinked(Link link) {
		if (!endsWith(link)) {
			return;
		}
		takeBack();
		for (Step dropped : redo) {
			historyChars -= dropped.chars;
		}
		redo.clear();
	}

	// A step that belongs to a Link asks the listeners instead.
	public void undo() {
		endStep();
		Step last = undo.peekLast();
		if (last != null && last.link != null) {
			for (Listener listener : listeners) {
				listener.onUndoLinked(last.link);
			}
			return;
		}
		takeBack();
	}

	private void takeBack() {
		Step step = undo.pollLast();
		if (step == null) {
			return;
		}
		beginBatch();
		typing = null;
		behind |= step.parts;
		redo.addLast(step);
		restoring = true;
		for (int i = step.changes.size(); i-- > 0; ) {
			Change change = step.changes.get(i);
			apply(new Change(change.start(), change.inserted(),
					change.removed()), 0);
		}
		restoring = false;
		bytes -= step.grown;
		selection = step.selectionBefore;
		state = step.stateBefore;
		showSelected();
		endBatch();
	}

	public void redo() {
		endStep();
		Step step = redo.pollLast();
		if (step == null) {
			return;
		}
		beginBatch();
		typing = null;
		behind &= !step.parts;
		undo.addLast(step);
		restoring = true;
		for (Change change : step.changes) {
			apply(change, 0);
		}
		restoring = false;
		bytes += step.grown;
		selection = step.selectionAfter;
		state = step.stateAfter;
		showSelected();
		endBatch();
	}

	// The file holds the text of state. A state the history cannot return to,
	// such as one in a run of typing that went on while the save ran, or -1,
	// leaves the document modified until the next markSaved.
	public void markSaved(int state) {
		if (state == this.state) {
			endStep();
			typing = null;
		}
		saved = state;
	}

	public boolean isModified() {
		return state != saved;
	}

	// Whether the text stays within MAX_BYTES with that many bytes more; if
	// not, the listeners are told why.
	public boolean mayGrow(long grown) {
		if (grown <= 0 || bytes + grown <= MAX_BYTES) {
			return true;
		}
		String reason = "the text would be larger than " +
				MAX_BYTES / (1024 * 1024) + " MiB";
		for (Listener listener : listeners) {
			listener.onRefused(reason);
		}
		return false;
	}

	private boolean edit(int from, int to, Text text, long textBytes,
			boolean typed) {
		if (readOnly) {
			return false;
		}
		Change change = new Change(from, this.text.slice(from, to), text);
		if (same(change.removed(), text)) {
			set(change.map(selection.anchor()),
					change.map(selection.head()));
			return true;
		}
		long grown = textBytes - removedBytes(change);
		if (!mayGrow(grown)) {
			return false;
		}
		beginBatch();
		record(change, typed, grown);
		apply(change, grown);
		state = revision;
		endBatch();
		return true;
	}

	// Return the bytes change removes, without counting the whole text.
	private long removedBytes(Change change) {
		return change.removed().length() == text.length()
				? bytes
				: bytes(change.removed());
	}

	private void apply(Change change, long grown) {
		bytes += grown;
		Text before = text;
		text = before.replace(change.start(),
				change.start() + change.removed().length(), change.inserted());
		++revision;
		selection = new Selection(change.map(selection.anchor()),
				change.map(selection.head()));
		updated = true;
		for (Listener listener : listeners) {
			listener.onChange(change, before);
		}
	}

	private void record(Change change, boolean typed, long grown) {
		long now = clock.millis();
		if (batchStep == null) {
			batchStep = new Step(selection, state);
			// What the folds add alone is for what was typed last.
			continued = finishing ? undo.peekLast()
					: typed && typing != null &&
							now - typing.time < TYPING_PAUSE ? typing : null;
			for (Step dropped : redo) {
				historyChars -= dropped.chars;
			}
			redo.clear();
		}
		batchStep.add(change, typed, finishing);
		batchStep.grown += grown;
		batchStep.time = now;
		moved = false;
	}

	// Ends the step of the current batch: one typed change that touches
	// what the run of typing changed continues it, any other is a step
	// of its own.
	private void endStep() {
		Step step = batchStep;
		if (step == null) {
			return;
		}
		batchStep = null;
		step.selectionAfter = selection;
		step.stateAfter = state;
		boolean goesOn = !step.follows || typing != null;
		if (continued != null && continued.typed && step.typed &&
				continued.goesOnWith(step)) {
			historyChars -= continued.chars;
			continued.join(step);
			step = continued;
		} else {
			undo.addLast(step);
		}
		historyChars += step.chars;
		continued = null;
		typing = step.typed && !moved && goesOn ? step : null;
		while (undo.size() > 1 && (undo.size() > MAX_STEPS ||
				historyChars > MAX_CHARS)) {
			historyChars -= undo.removeFirst().chars;
		}
	}

	private static List<History.Step> export(ArrayDeque<Step> steps) {
		List<History.Step> exported = new ArrayList<>(steps.size());
		for (Step step : steps) {
			exported.add(new History.Step(step.changes, step.selectionBefore,
					step.selectionAfter, step.stateBefore, step.stateAfter,
					step.grown, step.parts));
		}
		return exported;
	}

	private static Step restore(History.Step exported) {
		Step step = new Step(exported.selectionBefore(),
				exported.stateBefore());
		step.selectionAfter = exported.selectionAfter();
		step.stateAfter = exported.stateAfter();
		step.grown = exported.grown();
		step.parts = exported.parts();
		step.typed = false;
		for (Change change : exported.changes()) {
			step.changes.add(change);
			step.chars += Step.size(change);
		}
		return step;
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

	// Returns whether b replaces a range that touches what a inserted.
	private static boolean touches(Change a, Change b) {
		return b.start() <= a.start() + a.inserted().length() &&
				b.start() + b.removed().length() >= a.start();
	}

	// Returns the change that makes a and then b, where b touches a.
	private static Change compose(Change a, Change b) {
		int aEnd = a.start() + a.inserted().length();
		int bEnd = b.start() + b.removed().length();
		Text removed = a.removed();
		if (b.start() < a.start()) {
			removed = removed.replace(0, 0,
					b.removed().slice(0, a.start() - b.start()));
		}
		if (bEnd > aEnd) {
			int length = b.removed().length();
			removed = removed.replace(removed.length(), removed.length(),
					b.removed().slice(length - (bEnd - aEnd), length));
		}
		Text inserted = a.inserted().replace(
				Math.max(a.start(), b.start()) - a.start(),
				Math.min(aEnd, bEnd) - a.start(), b.inserted());
		return new Change(Math.min(a.start(), b.start()), removed, inserted);
	}

	private static final class Step {
		private final List<Change> changes = new ArrayList<>();
		private final Selection selectionBefore;
		private final int stateBefore;
		private Selection selectionAfter;
		private int stateAfter;
		// Whether this step is typed, so that typing may continue it. What the
		// folds added at its end is a part of that.
		private boolean typed = true;
		private boolean follows;
		private boolean parts;
		private Link link;
		private long time;
		private int chars;
		private long grown;

		private Step(Selection selectionBefore, int stateBefore) {
			this.selectionBefore = selectionBefore;
			this.stateBefore = stateBefore;
		}

		private void add(Change change, boolean typed, boolean follows) {
			if (!changes.isEmpty() && (follows || typed && this.typed &&
					changes.size() == 1 && touches(last(), change))) {
				append(change);
				return;
			}
			// One of the folds alone is a part of the typing before it.
			this.follows = follows;
			this.typed = (typed || follows) && changes.isEmpty();
			changes.add(change);
			chars += size(change);
		}

		private Change last() {
			return changes.get(changes.size() - 1);
		}

		// Also where the folds changed something elsewhere last.
		private boolean goesOnWith(Step next) {
			Change change = next.changes.get(0);
			int caret = selectionAfter.head();
			return next.follows || touches(last(), change) ||
					change.start() <= caret && caret <=
							change.start() + change.removed().length();
		}

		// One that touches the last becomes one with it.
		private void append(Change change) {
			Change last = last();
			if (touches(last, change)) {
				changes.remove(changes.size() - 1);
				chars -= size(last);
				change = compose(last, change);
			}
			changes.add(change);
			chars += size(change);
		}

		private void join(Step next) {
			for (Change change : next.changes) {
				append(change);
			}
			grown += next.grown;
			selectionAfter = next.selectionAfter;
			stateAfter = next.stateAfter;
			time = next.time;
		}

		private static int size(Change change) {
			return change.removed().length() + change.inserted().length();
		}
	}
}
