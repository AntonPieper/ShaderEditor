package de.markusfisch.android.shadereditor.tuning;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.opengl.Tuning;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.FileTexts.Callback;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * The numbers of one file tuned while the tuning bar is open (EDITOR
 * 15). A number that changed and is left is written as one step of undo;
 * the builds have the tuned and the written ones as uniforms. No
 * document ever holds a uniform's name, and nothing is written where the
 * document does not have what the session saw there. Main thread.
 */
public final class TuningSession {
	public interface Host extends TunedPreparation.Project {
		void prepare(@NonNull Callback<Preparation> done);

		/** Run preparation as ShaderEngine.continuePlan() does. */
		void run(@NonNull Preparation preparation,
				@NonNull List<Tuning> tunings,
				@Nullable Tuning.Listener heard);

		void applyTuning();

		/** Run edit of the document, which the session builds itself. */
		void edit(@NonNull Runnable edit);

		/** The lexer state line starts in, as the editor keeps it, or -1. */
		int lineState(int line);
	}

	/** What the bar says of the tuned number. */
	public enum Note {
		/** Nothing: its value shows with the next frame. */
		NONE,
		/** GLSL needs a constant there: it is built when the finger rests. */
		CONSTANT,
		/** It is in an arm that is off: no program compiles it. */
		NOT_COMPILED
	}

	/** Hears on the main thread what the bar must show. */
	public interface Listener {
		void onNote(@NonNull Note note);

		void onBuilding(boolean building);

		/** Undo, Redo or {@link #putBack} changed the number, or tuned another. */
		void onTuned(@NonNull Tuned tuned);

		/** It cannot tune the file: errors say why. It ended, as Done. */
		void onFailed(@NonNull List<ProjectDiagnostic> errors);

		/**
		 * The session is about to end or move: a value typed and not yet
		 * taken is set for the tuned number now, or let go.
		 */
		void onSettle();
	}

	/**
	 * The tuned number: its place, and its text when the bar opened and
	 * now, from signStart to end.
	 */
	public record Tuned(@NonNull TunedPlace place, @NonNull String start,
			@NonNull String text, int id) {
		@NonNull
		public BigDecimal startValue() {
			return TuningSession.value(start);
		}

		@NonNull
		public BigDecimal value() {
			return TuningSession.value(text);
		}

		/** The literal of text: the style a new value is written in. */
		@NonNull
		public String style() {
			return literal(text);
		}

		@NonNull
		public String startStyle() {
			return literal(start);
		}
	}

	// [from, to) is its text in the document, moved by every change; seen
	// is what the session last saw there.
	private static final class Number {
		@NonNull
		TunedPlace place;
		@NonNull
		String start;
		final int id;
		int from;
		int to;
		@NonNull
		String seen;
		boolean written;
		@Nullable
		Tuning uniform;
		boolean drawn;
		// GLSL needs a constant here: it is built as text.
		boolean constant;
		// No program compiles it: a uniform nothing reads.
		boolean off;
		// Restored inside what the session before wrote round it and start
		// had not: parentheses, or the space after a word.
		String head = "";
		String tail = "";

		Number(@NonNull TunedPlace place, @NonNull String start, int id) {
			this.place = place;
			this.start = start;
			this.id = id;
			from = place.signStart;
			to = place.end;
			seen = start;
		}

		Note note() {
			return constant ? Note.CONSTANT : off ? Note.NOT_COMPILED
					: Note.NONE;
		}
	}

	@NonNull
	private final Host host;
	@NonNull
	private final Executor main;
	@NonNull
	private final Executor worker;
	@NonNull
	private final Document document;
	@NonNull
	private final ProjectPath path;
	@NonNull
	private final Listener listener;
	private final List<Number> numbers = new ArrayList<>();
	private int joined;
	// The numbers the document's last change replaced.
	private final List<Number> replaced = new ArrayList<>();
	// The document's states the session made, and the one it began with.
	private final Set<Integer> states = new HashSet<>();
	private final Document.Listener changes = new Document.Listener() {
		@Override
		public void onChange(@NonNull Document.Change change,
				@NonNull Text before) {
			moved(change);
		}
	};
	@Nullable
	private Number tuned;
	// The text of the tuned number while it is not written, or null.
	@Nullable
	private String pending;
	private long named;
	private final Set<String> taken = new HashSet<>();
	// The session's steps the document has, and those Undo took back.
	private int steps;
	private int undone;
	// A build was ready once; a failure before means no tuning at all.
	private boolean known;
	// The controls of the last build prepared.
	@NonNull
	private List<Control> controls = List.of();
	// Ids of the newest build asked for, answered and handed over.
	private int builds;
	private int answered;
	private int submitted;
	// A build asked for while one is prepared, and a value set that only
	// a build shows.
	private boolean wanted;
	private boolean unbuilt;
	private boolean oneAtATime;
	private boolean building;
	private boolean open = true;
	// The session itself changes the document now.
	private boolean editing;
	private boolean before;

	private TuningSession(@NonNull Host host, @NonNull Executor main,
			@NonNull Executor worker, @NonNull Document document,
			@NonNull ProjectPath path, @NonNull Listener listener) {
		this.host = host;
		this.main = main;
		this.worker = worker;
		this.document = document;
		this.path = path;
		this.listener = listener;
	}

	// main runs what the engine tells on the GL thread; worker reads the
	// whole text for a build.
	@NonNull
	static TuningSession begin(@NonNull Host host, @NonNull Executor main,
			@NonNull Executor worker, @NonNull Document document,
			@NonNull ProjectPath path, @NonNull TunedPlace place,
			@NonNull Listener listener) {
		var session = new TuningSession(host, main, worker, document, path,
				listener);
		session.states.add(document.state());
		document.addListener(session.changes);
		session.tuned = session.join(place);
		session.build();
		return session;
	}

	public boolean isOpen() {
		return open;
	}

	/**
	 * Where the tuned number's text stands and what it is, also after the
	 * end: what a screen made again looks for.
	 */
	public record Spot(int from, @NonNull String text) {
	}

	@Nullable
	public Spot spot() {
		Number n = tuned;
		return n != null ? new Spot(n.from, n.seen) : null;
	}

	/** The document's text with the value tuned, written or not. */
	@NonNull
	public Text text() {
		Number n = tuned;
		return n == null ? document.text()
				: document.text().replace(n.from, n.to, Text.of(text(n)));
	}

	@Nullable
	public Tuned tuned() {
		Number n = tuned;
		if (!open || n == null) {
			return null;
		}
		// As the text has it now, but for a negative value in parentheses:
		// the place it began at, where the number is now.
		TunedPlace now = window(n.to - 1).place(n.to - 1);
		return new Tuned(now != null && now.signStart == n.from &&
				now.end == n.to
				? now
				: n.place.movedBy(n.from - n.place.signStart),
				n.start, text(n), n.id);
	}

	/**
	 * A number that is another than when the bar opened: its text now at
	 * from, and then.
	 */
	public record Changed(int from, @NonNull String text,
			@NonNull String start) {
	}

	/** What a screen made again restores, also after the end. */
	@NonNull
	public List<Changed> changedNumbers() {
		List<Changed> changed = new ArrayList<>();
		for (Number n : numbers) {
			if (!n.head.isEmpty() || !n.start.equals(n.seen)) {
				changed.add(new Changed(n.from - n.head.length(),
						n.head + n.seen + n.tail, n.start));
			}
		}
		return changed;
	}

	/** Before and Revert take place back to start, as the bar had it. */
	public void restore(@NonNull TunedPlace place, @NonNull String text,
			@NonNull String start) {
		Number n = numberAt(place.signStart);
		if (n == null) {
			n = join(place);
		}
		n.start = start;
		if (text.startsWith("(") && !start.startsWith("(")) {
			n.head = "(";
			n.tail = ")";
		} else if (text.startsWith(" ")) {
			n.head = " ";
		}
	}

	/** value, kept in the range of the control the tuned number is in. */
	@NonNull
	public BigDecimal within(@NonNull BigDecimal value) {
		Text text = document.text();
		int line = tuned != null ? text.lineOf(tuned.from) : -1;
		// What stands before the number on its line: the declaration.
		String head = line < 0 ? ""
				: text.substring(text.lineStart(line), tuned.from);
		for (Control control : controls) {
			// By name: lines typed above move it before a build tells.
			// Speed stands on no number.
			if (control.value() != null && control.file().equals(path) &&
					head.matches("\\s*const\\s.*\\b" + control.constant() +
							"\\s*=.*")) {
				// A minus apart from its number is outside what is tuned.
				int sign = head.stripTrailing().endsWith("-") ? -1 : 1;
				BigDecimal a = BigDecimal.valueOf(sign * control.min());
				BigDecimal b = BigDecimal.valueOf(sign * control.max());
				return value.max(a.min(b)).min(a.max(b));
			}
		}
		return value;
	}

	/** Try text, from signStart to end, for the tuned number. */
	public void set(@NonNull String text) {
		if (text.contains(TunedPreparation.PREFIX)) {
			throw new IllegalArgumentException(
					"the uniform of a session is never written");
		}
		// A change is to the value now, as the tuned number has it.
		setBefore(false);
		Number n = tuned;
		// A value its type cannot hold is never written, nor shown.
		if (!open || n == null ||
				LiteralText.type(literal(text)) != n.place.type) {
			return;
		}
		// Back at its start, it is what was there, byte for byte.
		String now = value(text).compareTo(value(n.start)) == 0
				? n.start
				: text;
		// The same value in other digits, as a step's, is no change.
		pending = value(now).compareTo(value(written(n))) == 0 ? null : now;
		if (n.uniform != null) {
			show(n);
		} else {
			unbuilt = true;
		}
	}

	/** The finger rests: a value set that only a build shows is built. */
	public void rest() {
		if (open && unbuilt) {
			ask();
		}
	}

	/** Whether a number is another than when the bar opened. */
	public boolean isChanged() {
		for (Number n : numbers) {
			if (!n.head.isEmpty() || !n.start.equals(text(n))) {
				return true;
			}
		}
		return false;
	}

	/**
	 * The tuned number as it was when the bar opened: one step of undo,
	 * after the step of the value tried.
	 */
	public void putBack() {
		if (open) {
			listener.onSettle();
		}
		Number n = tuned;
		if (!open || n == null) {
			return;
		}
		setBefore(false);
		write();
		boolean around = !n.head.isEmpty();
		if (around) {
			// What the value needed round it goes with it.
			n.from -= n.head.length();
			n.to += n.tail.length();
			n.seen = n.head + n.seen + n.tail;
			n.head = n.tail = "";
		}
		if (n.start.equals(written(n))) {
			return;
		}
		pending = n.start;
		if (write() && around) {
			TunedPlace place = window(n.to - 1).place(n.to - 1);
			n.place = place != null ? place : n.place;
		}
		show(n);
		listener.onTuned(tuned());
	}

	/** Tune the number at offset, writing the one left; null if none. */
	@Nullable
	public Tuned move(int offset) {
		return move(offset, false);
	}

	/** Tune part index of the vector tuned now instead; null if none. */
	@Nullable
	public Tuned selectPart(int index) {
		Tuned now = tuned();
		TunedPlace.Vector vector = now != null ? now.place().vector() : null;
		// One constructor's parts share its context: a constant's are
		// constants, and no build needs to try them.
		return vector == null ? null
				: move(vector.parts().get(index).start, tuned.constant);
	}

	@Nullable
	private Tuned move(int offset, boolean constant) {
		if (!open) {
			return null;
		}
		listener.onSettle();
		setBefore(false);
		Number next = numberAt(offset);
		if (next == null) {
			TunedPlace place = window(offset).place(offset);
			if (place == null) {
				return null;
			}
			// Before the one left is written: the write moves it.
			next = join(place);
		}
		Number left = tuned;
		if (next != left) {
			if (left != null) {
				leave(left);
			}
			tuned = next;
			next.constant |= constant;
			listener.onNote(next.note());
			if (next.uniform == null && !constant) {
				wanted = true;
			}
		}
		if (wanted) {
			ask();
		}
		return tuned();
	}

	/**
	 * Show every number as it was when the bar opened, or as it is now;
	 * nothing is written.
	 */
	public void setBefore(boolean on) {
		if (!open || before == on) {
			return;
		}
		before = on;
		for (Number n : numbers) {
			if (!n.start.equals(text(n))) {
				show(n);
			}
		}
	}

	public boolean isBefore() {
		return before;
	}

	// As Before shows it.
	@Nullable
	public Statement statement() {
		Number n = tuned;
		if (!open || n == null) {
			return null;
		}
		Text text = document.text();
		int from = n.from;
		int to = n.to;
		if (before) {
			// From the end, so that each range is where the text has it.
			List<Number> back = new ArrayList<>(numbers);
			Collections.sort(back, (a, b) -> b.from - a.from);
			for (Number m : back) {
				String written = written(m);
				int delta = m.start.length() - written.length();
				text = text.replace(m.from, m.to, Text.of(m.start));
				from += m.to <= n.from ? delta : 0;
				to += m.to <= n.to ? delta : 0;
			}
		}
		Statement statement = Statement.of(Window.around(text, from,
				host::lineState), from, to, offset -> {
					Number other = numberAt(offset);
					return !before && other != null && other != n &&
							!text(other).equals(other.start);
				});
		return before ? inNow(statement) : statement;
	}

	// The marks of a statement of the starts with offsets of the text
	// now, where a tap moves: a number of the session by its range.
	@NonNull
	private Statement inNow(@NonNull Statement statement) {
		List<Number> ascending = new ArrayList<>(numbers);
		Collections.sort(ascending, (a, b) -> a.from - b.from);
		List<Statement.Mark> marks = new ArrayList<>();
		for (Statement.Mark mark : statement.marks()) {
			int at = mark.offset();
			int shift = 0;
			int now = -1;
			for (Number m : ascending) {
				int from = m.from + shift;
				if (at < from) {
					break;
				} else if (at < from + m.start.length()) {
					now = m.from;
					break;
				}
				shift += m.start.length() - (m.to - m.from);
			}
			marks.add(new Statement.Mark(mark.inAfter(), mark.start(),
					mark.end(), now > -1 ? now : at - shift, mark.changed()));
		}
		return new Statement(statement.before(), statement.after(), marks);
	}

	/** The text of the next or previous number, or null at an end. */
	@Nullable
	public String neighbour(boolean forward) {
		int at = neighbourAt(forward);
		TunedPlace place = at < 0 ? null : window(at).place(at);
		return place != null ? place.literalWithSign() : null;
	}

	/** {@link #move} to the next or previous number; null at an end. */
	@Nullable
	public Tuned step(boolean forward) {
		int at = neighbourAt(forward);
		return at < 0 ? null : move(at);
	}

	// Window by window, so that no step reads the whole text.
	private int neighbourAt(boolean forward) {
		Number n = tuned;
		if (!open || n == null) {
			return -1;
		}
		int length = document.text().length();
		for (int at = forward ? n.to : n.from; ; ) {
			Window lines = window(at);
			int found = lines.number(at, forward);
			if (found > -1) {
				return found;
			}
			at = forward ? lines.end() + 1 : lines.start() - 1;
			if (at < 0 || at > length) {
				return -1;
			}
		}
	}

	public boolean canUndo() {
		return open && ((steps > 0 && document.canUndo()) || pending != null);
	}

	public boolean canRedo() {
		return open && undone > 0 && document.canRedo() && pending == null;
	}

	/** The value tried is written first, so that Redo brings it back. */
	public void undo() {
		if (open) {
			listener.onSettle();
		}
		if (!canUndo()) {
			return;
		}
		setBefore(false);
		if (pending != null && !write()) {
			return;
		}
		walk(true);
	}

	public void redo() {
		if (open) {
			listener.onSettle();
		}
		if (canRedo()) {
			setBefore(false);
			walk(false);
		}
	}

	/**
	 * The tuned number is written as a step; then, unless keep, every
	 * number goes back to its start as one more, as Revert does.
	 */
	public void end(boolean keep) {
		if (!open) {
			return;
		}
		listener.onSettle();
		write();
		if (!keep) {
			revert();
		}
		// The picture has the text's values at once, not once its build
		// swaps in.
		for (Number n : numbers) {
			if (n.uniform != null) {
				n.uniform.set(value(written(n)).doubleValue());
			}
		}
		host.applyTuning();
		drop();
		// The text's build replaces the session's, also with an edit made
		// just before the bar opened, whose own run the bar held back.
		host.prepare(preparation -> {
			if (preparation != null) {
				host.run(preparation, List.of(), null);
			}
		});
	}

	/** The project changed: a build being prepared is asked for again. */
	public void projectChanged() {
		if (open && answered != builds) {
			build();
		}
	}

	/** Between these states, Undo and Redo change only tuned numbers. */
	@NonNull
	public Set<Integer> states() {
		return Collections.unmodifiableSet(states);
	}

	// Ends without writing or building, as when the screen goes.
	void drop() {
		open = false;
		document.removeListener(changes);
		setBuilding(false);
	}

	@NonNull
	private Number join(@NonNull TunedPlace place) {
		var number = new Number(place, document.text().substring(
				place.signStart, place.end), ++joined);
		numbers.add(number);
		return number;
	}

	@Nullable
	private Number numberAt(int offset) {
		for (Number n : numbers) {
			if (n.from <= offset && offset <= n.to) {
				return n;
			}
		}
		return null;
	}

	// The text the builds have for n.
	@NonNull
	private String shown(@NonNull Number n) {
		return before ? n.start : text(n);
	}

	@NonNull
	private String text(@NonNull Number n) {
		return n == tuned && pending != null ? pending : written(n);
	}

	@NonNull
	private String written(@NonNull Number n) {
		return document.text().substring(n.from, n.to);
	}

	// One never written is no uniform of the builds anymore.
	private void leave(@NonNull Number n) {
		write();
		if (!n.written) {
			n.uniform = null;
			n.drawn = false;
		}
	}

	// Only where the document still has what the session saw, and only
	// a write the document takes counts.
	private boolean write() {
		Number n = tuned;
		String text = pending;
		if (n == null || text == null) {
			return false;
		}
		boolean[] took = {false};
		if (written(n).equals(n.seen)) {
			edit(() -> took[0] = document.replace(n.from, n.to, Text.of(text)));
		}
		pending = null;
		if (!took[0]) {
			// Refused, as past the text's limit, which the document says:
			// the value goes, and no other number gets it.
			show(n);
			return false;
		}
		++steps;
		undone = 0;
		n.written = true;
		changed();
		return true;
	}

	private void edit(@NonNull Runnable change) {
		host.edit(() -> {
			editing = true;
			document.beginBatch();
			try {
				change.run();
			} finally {
				document.endBatch();
				editing = false;
			}
		});
	}

	// The project drops a build being prepared when its text changes:
	// the caller asks for another once it is done changing.
	private void changed() {
		states.add(document.state());
		if (answered != builds) {
			answered = builds;
			wanted = true;
		}
	}

	private void walk(boolean back) {
		replaced.clear();
		edit(back ? document::undo : document::redo);
		steps += back ? -1 : 1;
		undone += back ? 1 : -1;
		changed();
		if (!replaced.isEmpty()) {
			Number n = replaced.get(replaced.size() - 1);
			Number left = tuned;
			if (n != left) {
				tuned = n;
				// The one tuned before had no value to write: Undo
				// wrote it first.
				if (left != null && !left.written) {
					left.uniform = null;
					left.drawn = false;
				}
				listener.onNote(n.note());
			}
		}
		for (Number n : replaced) {
			show(n);
		}
		if (wanted) {
			ask();
		}
		Tuned now = tuned();
		if (now != null) {
			listener.onTuned(now);
		}
	}

	// Shrinking ones first, so that the text never grows on the way;
	// each only where the document has what the session saw.
	private void revert() {
		List<Number> back = new ArrayList<>();
		for (Number n : numbers) {
			if ((!n.head.isEmpty() || !n.start.equals(written(n))) &&
					written(n).equals(n.seen)) {
				back.add(n);
			}
		}
		if (back.isEmpty()) {
			return;
		}
		Collections.sort(back, (a, b) -> (a.start.length() - a.seen.length()) -
				(b.start.length() - b.seen.length()));
		edit(() -> {
			for (Number n : back) {
				// What the value needed round it goes with it.
				if (!document.replace(n.from - n.head.length(),
						n.to + n.tail.length(),
						Text.of(n.start))) {
					return;
				}
			}
		});
		changed();
	}

	// The session's own edits replace a number exactly. Any other change
	// that touches a number or its ends may have made it another token,
	// as a digit typed in front: it is dropped, its value unwritten.
	private void moved(@NonNull Document.Change change) {
		int start = change.start();
		int end = start + change.removed().length();
		int delta = change.inserted().length() - change.removed().length();
		for (int i = numbers.size(); i-- > 0; ) {
			Number n = numbers.get(i);
			if (editing && start == n.from && end == n.to) {
				n.to = n.from + change.inserted().length();
				n.seen = change.inserted().toString();
				replaced.add(n);
			} else if (editing ? end <= n.from : end < n.from) {
				n.from += delta;
				n.to += delta;
			} else if (editing ? start < n.to : start <= n.to) {
				numbers.remove(i);
				if (n == tuned) {
					tuned = null;
					pending = null;
				}
			}
		}
	}

	private void show(@NonNull Number n) {
		if (n.uniform != null) {
			n.uniform.set(value(shown(n)).doubleValue());
			host.applyTuning();
		} else {
			ask();
		}
	}

	// One build is prepared at a time.
	private void ask() {
		wanted = true;
		if (answered == builds) {
			build();
		}
	}

	// A uniform no build drew yet is tried; once several tried together
	// were refused, one at a time.
	private void build() {
		if (!open) {
			return;
		}
		wanted = false;
		unbuilt = false;
		List<Number> order = new ArrayList<>(numbers);
		if (tuned != null && order.remove(tuned)) {
			order.add(0, tuned);
		}
		List<TunedPreparation.Replacement> parts = new ArrayList<>();
		List<Tuning> uniforms = new ArrayList<>();
		List<Number> trying = new ArrayList<>();
		List<Integer> literals = new ArrayList<>();
		for (Number n : order) {
			if (n.uniform == null && !n.constant &&
					(n == tuned || n.written) &&
					!(oneAtATime && !trying.isEmpty())) {
				n.uniform = uniform(n);
			}
			if (n.uniform != null && !n.drawn && oneAtATime &&
					!trying.isEmpty()) {
				// Its turn comes; the text has its value meanwhile.
				n.uniform = null;
			}
			if (n.uniform != null) {
				parts.add(new TunedPreparation.Replacement(path, n.from, n.to,
						(n.place.joined() ? " (" : "(") + n.uniform.name() +
								")"));
				uniforms.add(n.uniform);
				// Each is read again: a text build can turn an arm.
				literals.add(literal(n));
				if (!n.drawn) {
					trying.add(n);
				}
			} else if (n.constant || n == tuned ||
					!shown(n).equals(written(n))) {
				// Also a written one waiting for its turn, under Before.
				parts.add(new TunedPreparation.Replacement(path, n.from, n.to,
						shown(n)));
			}
		}
		List<Tuning> theirs = new ArrayList<>();
		for (Number n : trying) {
			theirs.add(n.uniform);
		}
		Build build = new Build(++builds, trying, theirs, uniforms);
		int revision = document.revision();
		setBuilding(trying.isEmpty());
		TunedPreparation.prepare(host, path, parts, literals, this::work, main,
				result -> {
					// Of a build dropped or asked again meanwhile.
					if (build.id != builds || answered == build.id) {
						return;
					}
					answered = build.id;
					if (wanted) {
						build();
					} else if (revision == document.revision()) {
						built(build, result);
					}
				});
	}

	// An answer can come after the end, when the screen shut the worker
	// down: a closed session hands no work on.
	private void work(@NonNull Runnable task) {
		if (open) {
			worker.execute(task);
		}
	}

	// theirs.get(i) is the uniform trying.get(i) has in this build.
	private record Build(int id, @NonNull List<Number> trying,
			@NonNull List<Tuning> theirs, @NonNull List<Tuning> uniforms) {
		boolean has(@NonNull Number n) {
			int i = trying.indexOf(n);
			return i > -1 && n.uniform == theirs.get(i);
		}
	}

	@NonNull
	private Tuning uniform(@NonNull Number n) {
		String name;
		do {
			name = TunedPreparation.name(named++);
		} while (taken.contains(name));
		return new Tuning(name, n.place.type, value(shown(n)).doubleValue());
	}

	private static int literal(@NonNull Number n) {
		return n.from + n.place.start - n.place.signStart;
	}

	private void built(@NonNull Build build,
			@NonNull TunedPreparation.Result result) {
		if (!open || build.id != builds) {
			return;
		}
		if (result instanceof TunedPreparation.Taken names) {
			// A file has a name of ours: every uniform gets another.
			taken.addAll(names.names());
			for (Number n : numbers) {
				if (n.uniform != null) {
					n.uniform = uniform(n);
					n.drawn = false;
				}
			}
			build();
			return;
		}
		if (result instanceof TunedPreparation.Failed failed) {
			// Without a uniform there is nothing left to try.
			if (build.trying.isEmpty()) {
				end(true);
				listener.onFailed(failed.errors());
			} else if (!known) {
				// The first build: the text itself may not take a uniform, as
				// a control's declaration does not. Built as text, a shader
				// that is broken anyway fails with its errors.
				for (Number n : build.trying) {
					n.uniform = null;
					n.constant = true;
				}
				build();
			} else {
				refused(build);
			}
			return;
		}
		var ready = (TunedPreparation.Ready) result;
		if (!known && tuned != null && tuned.constant) {
			listener.onNote(Note.CONSTANT);
		}
		known = true;
		controls = ready.preparation().plan().controls();
		boolean again = false;
		for (Number n : numbers) {
			if (n.uniform == null || !build.uniforms.contains(n.uniform)) {
				continue;
			}
			boolean off = ready.notCompiled().contains(literal(n));
			if (n.off != off) {
				n.off = off;
				if (n == tuned) {
					listener.onNote(n.note());
				}
			}
			// GLSL needs these as constants: built again without them.
			if (ready.constants().contains(literal(n)) && build.has(n)) {
				constant(n);
				again = true;
			}
		}
		if (again) {
			build();
			return;
		}
		submitted = build.id;
		setBuilding(false);
		host.run(ready.preparation(), build.uniforms, build.trying.isEmpty()
				? null
				: new Tuning.Listener() {
					@Override
					public void onLive() {
						main.execute(() -> drew(build));
					}

					@Override
					public void onRefused(
							@NonNull List<ProjectDiagnostic> errors) {
						main.execute(() -> refused(build));
					}
				});
	}

	// Only the newest build handed over counts, for the uniforms it had.
	private void drew(@NonNull Build build) {
		if (!open || build.id != submitted) {
			return;
		}
		for (Number n : build.trying) {
			n.drawn |= build.has(n);
		}
		// A value set while this news was on its way would wait otherwise.
		host.applyTuning();
		if (waiting()) {
			ask();
		}
	}

	// Tried one at a time: a number waits for its turn.
	private boolean waiting() {
		for (Number n : numbers) {
			if (oneAtATime && n.uniform == null && !n.constant &&
					(n == tuned || n.written)) {
				return true;
			}
		}
		return false;
	}

	// One uniform tried alone needs a constant; of several, any may be at
	// fault. One that drew before (the context was lost) is asked again.
	private void refused(@NonNull Build build) {
		if (!open || (build.id != submitted && build.id != answered)) {
			return;
		}
		setBuilding(false);
		List<Number> tried = new ArrayList<>();
		boolean drew = false;
		for (Number n : build.trying) {
			drew |= n.drawn;
			if (build.has(n) && !n.drawn) {
				tried.add(n);
			}
		}
		if (tried.size() == 1) {
			constant(tried.get(0));
		} else if (!tried.isEmpty()) {
			oneAtATime = true;
		}
		if (drew || tried.size() > 1 || waiting() || (tried.size() == 1 &&
				!text(tried.get(0)).equals(tried.get(0).start))) {
			ask();
		}
	}

	private void constant(@NonNull Number n) {
		n.uniform = null;
		n.constant = true;
		if (n == tuned) {
			listener.onNote(Note.CONSTANT);
		}
	}

	private void setBuilding(boolean building) {
		if (this.building != building) {
			this.building = building;
			listener.onBuilding(building);
		}
	}

	@NonNull
	private Window window(int offset) {
		return Window.around(document.text(), offset, host::lineState);
	}

	@NonNull
	private static BigDecimal value(@NonNull String text) {
		BigDecimal value = LiteralText.value(literal(text));
		if (value == null) {
			return BigDecimal.ZERO;
		}
		return isNegative(text) ? value.negate() : value;
	}

	// Without the parentheses of a negative value, and its minus.
	@NonNull
	private static String literal(@NonNull String text) {
		String literal = text.replace("(", "").replace(")", "").trim();
		return literal.startsWith("-") ? literal.substring(1) : literal;
	}

	private static boolean isNegative(@NonNull String text) {
		return text.replace("(", "").trim().startsWith("-");
	}
}
