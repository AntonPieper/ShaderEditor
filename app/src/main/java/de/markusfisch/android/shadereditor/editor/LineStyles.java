package de.markusfisch.android.shadereditor.editor;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

import de.markusfisch.android.shadereditor.syntax.LexedLine;
import de.markusfisch.android.shadereditor.syntax.LineTokens;
import de.markusfisch.android.shadereditor.syntax.Style;
import de.markusfisch.android.shadereditor.syntax.Syntax;

// The colours of a document's lines, kept current as it changes. A line's
// colours follow from its text and the lexer state it starts in, which is kept
// for every line in one byte. An edit tokenizes the changed lines and the lines
// below whose end state changed, up to budget characters, or as far as the
// shown lines and budget more; the lines below that are stale until a
// continuation, which may run on any thread, delivers their states.
public final class LineStyles {
	// The characters a key may tokenize beyond the shown lines, a line break
	// being one. On a laptop one takes 12 ns in code and at most 50, as the
	// break of an empty line, so this is at most 0.25 ms there and, ten
	// times slower, 2.5 ms of the 4 ms a key may take on a slow phone.
	public static final int BUDGET = 5_000;
	// The characters of the lines whose colours or layout are kept besides
	// those of the last frames. Colours take some 10 bytes a character.
	public static final int CACHE_CHARS = 1 << 18;
	// How many changes a continuation may lag behind and still be used.
	private static final int HISTORY = 64;
	// How many states apply stores per call.
	private static final int ADOPT = 4096;
	private static final int CACHE = 256;
	private static final int BREAK_FOLLOWS = 0x100;
	private static final int DIMMED = 0x200;
	private static final Style[] STYLES = Style.values();

	private final LineTokens tokens = new LineTokens();
	// The runs of the line being read: start, end and style of each.
	private int[] runs;
	private int size;
	private final int[] changedLines = new int[HISTORY];
	private final Runs[] cache = new Runs[CACHE];
	private long cachedChars;
	private int frame;
	private final Document document;
	private final Syntax syntax;
	private final int budget;
	private final Document.Listener listener = new Document.Listener() {
		@Override
		public void onChange(Document.Change change, Text before) {
			update(change, before);
		}

		@Override
		public void onUpdate() {
			if (walkPending) {
				walkPending = false;
				walk();
			}
		}
	};
	private Map<String, Style> names = Collections.emptyMap();
	private DimmedLines dimmed;
	private GreyNames grey;
	// The state every line ends in, with a gap at the last edit.
	private byte[] states;
	private int gapStart;
	private int gapEnd;
	private int lines;
	// Every line above staleFrom has its current state, and every line
	// from consistentFrom on has the state its text gives the state
	// stored above it. When staleFrom is the line count, all are current.
	private int staleFrom;
	private int consistentFrom;
	private boolean walkPending;
	private int shownFrom;
	private int shownTo;

	// The lines of the first budget characters are tokenized now, the rest by
	// show and by continuations.
	public LineStyles(Document document, Syntax syntax, int budget) {
		this.document = document;
		this.syntax = syntax;
		this.budget = budget;
		lines = document.text().lineCount();
		states = new byte[lines + 64];
		gapStart = lines;
		gapEnd = states.length;
		consistentFrom = lines;
		walk();
		document.addListener(listener);
	}

	public Syntax syntax() {
		return syntax;
	}

	public void close() {
		document.removeListener(listener);
	}

	// Before the view draws [from, to): stale lines among them are tokenized
	// now. Returns whether a state changed.
	public boolean show(int from, int to) {
		shownFrom = from;
		shownTo = to;
		if (cachedChars > CACHE_CHARS) {
			// Such as the line a key changed, as it was before each key.
			for (int i = 0; i < CACHE; ++i) {
				if (cache[i] != null && cache[i].frame != frame) {
					put(i, null);
				}
			}
		}
		++frame;
		return Math.min(to, lines) > staleFrom && walk();
	}

	// A stale line has the colours of its old start state; a dimmed line is one
	// run in the colour of comments, which the names nothing uses have too.
	public Runs runs(int n) {
		String line = document.text().line(n);
		int key = startState(n) | (n < lines - 1 ? BREAK_FOLLOWS : 0) |
				(dimmed != null && dimmed.isOff(n) ? DIMMED : 0);
		int slot = (System.identityHashCode(line) * 31 + key) & (CACHE - 1);
		Runs runs = cache[slot];
		int[] greys = grey != null ? grey.columns(n) : null;
		if (runs == null || runs.line.text() != line || runs.key != key ||
				!Arrays.equals(runs.greys, greys)) {
			runs = lex(line, key, greys);
			put(slot, runs);
		}
		runs.frame = frame;
		return runs;
	}

	private void put(int slot, Runs runs) {
		Runs old = cache[slot];
		cachedChars += (runs != null ? runs.line.text().length() : 0) -
				(old != null ? old.line.text().length() : 0);
		cache[slot] = runs;
	}

	// The lines drawn as comments are, or none for null.
	public void setDimmed(DimmedLines dimmed) {
		this.dimmed = dimmed;
	}

	// The names drawn as comments are, or none for null.
	public void setGrey(GreyNames grey) {
		this.grey = grey;
	}

	// The colours of identifiers by spelling. names must not change
	// afterwards; another map, even an equal one, is a change, so pass
	// Analysis.names. Returns whether runs may have changed.
	public boolean setNames(Map<String, Style> names) {
		if (names == this.names) {
			return false;
		}
		this.names = names;
		Arrays.fill(cache, null);
		cachedChars = 0;
		return true;
	}

	// To be run on any thread and handed to apply; null if no line is stale.
	public Continuation continuation() {
		return staleFrom < lines
				? new Continuation(syntax, document.text(),
						document.revision(), staleFrom, startState(staleFrom))
				: null;
	}

	// Stores the states that still hold for the current text, at most ADOPT per
	// call; a result more than HISTORY changes old, or from a line that became
	// stale again, is dropped. Returns whether more of result remains.
	public boolean apply(Result result) {
		int revision = document.revision();
		if (revision - result.revision > HISTORY ||
				result.from > staleFrom ||
				startState(result.from) != result.state) {
			return false;
		}
		int end = result.from + result.states.length;
		for (int r = result.revision; r < revision; ) {
			end = Math.min(end, changedLines[++r % HISTORY]);
		}
		for (int stop = Math.min(end, staleFrom + ADOPT); staleFrom < stop; ) {
			settle(result.states[staleFrom - result.from] & 0xff);
		}
		return staleFrom < end;
	}

	// The first line whose state may not be current, or the line count.
	int staleFrom() {
		return staleFrom;
	}

	// The characters of the lines whose runs are kept.
	long cachedChars() {
		return cachedChars;
	}

	// The state line starts in, or -1 while it is stale.
	public int state(int line) {
		return line <= staleFrom ? startState(line) : -1;
	}

	int startState(int line) {
		return line == 0 ? Syntax.TEXT_START : get(line - 1);
	}

	private void update(Document.Change change, Text before) {
		int first = before.lineOf(change.start());
		int removed = change.removed().lineCount() - 1;
		int inserted = change.inserted().lineCount() - 1;
		int last = first + inserted;
		int oldEnd = get(first + removed);
		changedLines[document.revision() % HISTORY] = first;
		replace(first, removed + 1, inserted + 1);
		// Until they are tokenized, the new lines pass on what the old
		// ones did, so the lines below them keep their colours.
		Arrays.fill(states, gapStart - inserted - 1, gapStart, (byte) oldEnd);
		boolean current = staleFrom == lines;
		lines += inserted - removed;
		consistentFrom = !current && consistentFrom > first + removed
				? consistentFrom + inserted - removed
				: last + 1;
		if (first <= staleFrom) {
			staleFrom = first;
			walkPending = true;
		} else if (Math.min(shownTo, lines) > staleFrom) {
			walkPending = true;
		}
	}

	// Tokenizes the lines of budget characters from staleFrom on, or of as
	// many more as reach the end of the shown lines, but no more than budget
	// and the shown lines have. Returns whether a state was stored.
	private boolean walk() {
		Text text = document.text();
		int left = budget;
		int to = Math.min(shownTo, lines);
		if (to > staleFrom) {
			left = (int) Math.max(left, Math.min(chars(text, staleFrom, to),
					(long) budget + chars(text, Math.min(shownFrom, to), to)));
		}
		int from = staleFrom;
		int state = startState(staleFrom);
		while (staleFrom < lines) {
			String line = text.line(staleFrom);
			left -= line.length() + 1;
			if (left < 0) {
				break;
			}
			state = syntax.lexLine(line, staleFrom < lines - 1, state, tokens);
			settle(state);
		}
		return staleFrom != from;
	}

	// The characters of the lines [from, to), each with a line break.
	private static int chars(Text text, int from, int to) {
		return from < to ? text.lineStart(to - 1) +
				text.line(to - 1).length() + 1 - text.lineStart(from) : 0;
	}

	// Stores the state of line staleFrom, whose start state is current.
	private void settle(int state) {
		int line = staleFrom;
		int old = get(line);
		set(line, state);
		if (state == old && line + 1 >= consistentFrom) {
			staleFrom = lines;
		} else {
			staleFrom = line + 1;
			consistentFrom = Math.max(consistentFrom, line + 2);
		}
	}

	private Runs lex(String line, int key, int[] greys) {
		LexedLine lexed = LexedLine.of(syntax, line,
				(key & BREAK_FOLLOWS) != 0, key & 0xff, tokens);
		runs = new int[lexed.size() * 3];
		size = 0;
		boolean dimmed = (key & DIMMED) != 0;
		for (int i = 0, n = lexed.size(); i < n; ++i) {
			Style style = lexed.style(i);
			if (style == Style.COMMENT && !dimmed &&
					syntax.comment(lexed, i, tokens)) {
				for (int j = 0; j < tokens.size(); ++j) {
					addRun(line, tokens.start(j), tokens.end(j),
							tokens.style(j));
				}
			} else {
				addRun(line, lexed.start(i), lexed.end(i),
						isGrey(greys, lexed.start(i)) ? Style.COMMENT : style);
			}
		}
		if (dimmed && size > 0) {
			runs[1] = runs[size - 2];
			runs[2] = Style.COMMENT.ordinal();
			size = 3;
		}
		Runs result = new Runs(lexed, key, Arrays.copyOf(runs, size), greys);
		runs = null;
		return result;
	}

	private static boolean isGrey(int[] greys, int start) {
		for (int i = 0; greys != null && i < greys.length; i += 2) {
			if (greys[i] == start) {
				return true;
			}
		}
		return false;
	}

	private void addRun(String line, int start, int end, Style style) {
		if (start == end) {
			return;
		}
		Style named = style == Style.IDENTIFIER && !names.isEmpty()
				? names.get(line.substring(start, end)) : null;
		if (named != null) {
			style = named;
		}
		// Blanks between two tokens of one style join their run; text
		// between them, as in Markdown, stays plain.
		if (size > 0 && runs[size - 1] == style.ordinal() &&
				isBlank(line, runs[size - 2], start)) {
			runs[size - 2] = end;
			return;
		}
		if (size == runs.length) {
			runs = Arrays.copyOf(runs, size * 2 + 6);
		}
		runs[size++] = start;
		runs[size++] = end;
		runs[size++] = style.ordinal();
	}

	private static boolean isBlank(String line, int from, int to) {
		while (from < to && line.charAt(from) <= ' ') {
			++from;
		}
		return from >= to;
	}

	private int get(int line) {
		return states[line < gapStart ? line : line + gapEnd - gapStart] &
				0xff;
	}

	private void set(int line, int state) {
		states[line < gapStart ? line : line + gapEnd - gapStart] =
				(byte) state;
	}

	// Replaces the states of remove lines at line by insert states; the
	// inserted ones end right before the gap.
	private void replace(int line, int remove, int insert) {
		moveGap(line);
		gapEnd += remove;
		if (gapEnd - gapStart < insert) {
			int tail = states.length - gapEnd;
			byte[] grown = new byte[(gapStart + tail + insert) * 2 + 64];
			System.arraycopy(states, 0, grown, 0, gapStart);
			System.arraycopy(states, gapEnd, grown, grown.length - tail, tail);
			gapEnd = grown.length - tail;
			states = grown;
		}
		gapStart += insert;
	}

	private void moveGap(int to) {
		if (to < gapStart) {
			int n = gapStart - to;
			System.arraycopy(states, to, states, gapEnd - n, n);
			gapStart -= n;
			gapEnd -= n;
		} else if (to > gapStart) {
			int n = to - gapStart;
			System.arraycopy(states, gapEnd, states, gapStart, n);
			gapStart += n;
			gapEnd += n;
		}
	}

	// What lies between two runs has no colour of its own.
	public static final class Runs {
		private final LexedLine line;
		private final int key;
		private final int[] runs;
		private final int[] greys;
		private int frame;

		private Runs(LexedLine line, int key, int[] runs, int[] greys) {
			this.greys = greys;
			this.line = line;
			this.key = key;
			this.runs = runs;
		}

		public LexedLine line() {
			return line;
		}

		public int size() {
			return runs.length / 3;
		}

		public int start(int index) {
			return runs[index * 3];
		}

		public int end(int index) {
			return runs[index * 3 + 1];
		}

		public Style style(int index) {
			return STYLES[runs[index * 3 + 2]];
		}
	}

	// Holds only immutable values, so it may run on any thread.
	public static final class Continuation {
		private final Syntax syntax;
		private final Text text;
		private final int revision;
		private final int from;
		private final int state;

		private Continuation(Syntax syntax, Text text, int revision,
				int from, int state) {
			this.syntax = syntax;
			this.text = text;
			this.revision = revision;
			this.from = from;
			this.state = state;
		}

		// Tokenizes the lines of at most maxChars characters, but at least
		// one. The thread that applies the result works in proportion to its
		// lines.
		public Result run(int maxChars) {
			int lines = text.lineCount();
			long stop = (long) text.lineStart(from) + maxChars;
			int end = stop > text.length() ? lines
					: Math.max(from + 1, text.lineOf((int) stop));
			byte[] states = new byte[end - from];
			LineTokens tokens = new LineTokens();
			for (int line = from, s = state; line < end; ++line) {
				s = syntax.lexLine(text.line(line), line < lines - 1, s,
						tokens);
				states[line - from] = (byte) s;
			}
			return new Result(revision, from, state, states);
		}
	}

	public static final class Result {
		private final int revision;
		private final int from;
		private final int state;
		private final byte[] states;

		private Result(int revision, int from, int state, byte[] states) {
			this.revision = revision;
			this.from = from;
			this.state = state;
			this.states = states;
		}
	}
}
