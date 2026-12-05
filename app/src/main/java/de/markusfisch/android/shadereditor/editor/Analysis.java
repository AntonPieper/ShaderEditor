package de.markusfisch.android.shadereditor.editor;

import java.util.Collections;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.syntax.Style;
import de.markusfisch.android.shadereditor.syntax.Syntax;

// What needs the whole text of a document, for one revision. Immutable, so it
// can be made on any thread. It is nothing if a line is longer than
// MAX_LINE_LENGTH. It keeps what the syntax reads of the text, which the next
// analysis reads on from, and what the syntax knows of it from that reading.
public final class Analysis {
	static final int MAX_LINE_LENGTH = 1 << 16;
	private static final Pattern UNIFORM_LINE = Pattern.compile(
			"^([ \t]*uniform.+)$",
			Pattern.MULTILINE);
	private static final Pattern ENDIF = Pattern.compile("(#endif)\\b");
	interface Cancel {
		// Called before the text is read, on the thread that analyses.
		boolean cancelled();
	}

	public static final Analysis NONE = new Analysis(-1, Knowledge.NONE,
			Syntax.Names.NONE, Collections.emptyMap());

	private final int revision;
	private final Knowledge knowledge;
	private final Syntax.Names reading;
	private final Map<String, Style> names;

	private Analysis(int revision, Knowledge knowledge,
			Syntax.Names reading, Map<String, Style> names) {
		this.revision = revision;
		this.knowledge = knowledge;
		this.reading = reading;
		this.names = names;
	}

	// Shares the names of previous if they are the same.
	public static Analysis of(Syntax syntax, Text text, int revision,
			Analysis previous) {
		return of(syntax, text, revision, previous, () -> false);
	}

	// Null if cancel says so before the text is read.
	static Analysis of(Syntax syntax, Text text, int revision,
			Analysis previous, Cancel cancel) {
		if (cancel.cancelled()) {
			return null;
		}
		Syntax.Names reading = text.longestLineLength() <= MAX_LINE_LENGTH
				? syntax.names(text.toString(), previous != null
				? previous.reading : Syntax.Names.NONE)
				: Syntax.Names.NONE;
		Knowledge knowledge = syntax.knowledge(reading);
		Map<String, Style> names = reading.colours();
		boolean same = previous != null && previous.names.equals(names);
		return new Analysis(revision, knowledge, reading, same
				? previous.names
				: Collections.unmodifiableMap(names));
	}

	// The end of the last uniform line, before its line break, or -1. Add
	// uniform inserts there.
	public static int uniformLineEnd(CharSequence text) {
		return lastEnd(UNIFORM_LINE.matcher(text), 0, -1);
	}

	// Behind the last #endif, or -1. Add uniform inserts there when there is no
	// uniform line.
	public static int endifEnd(CharSequence text) {
		return lastEnd(ENDIF.matcher(text), 0, -1);
	}

	public int revision() {
		return revision;
	}

	// The names of its symbols are what completion offers.
	public Knowledge knowledge() {
		return knowledge;
	}

	// What the syntax read of the text (Syntax.names), for completion.
	public Syntax.Names reading() {
		return reading;
	}

	// The colours names have by spelling (Syntax.names); the same map as the
	// analysis before had while they stay the same.
	public Map<String, Style> names() {
		return names;
	}

	// Return offset plus the end of the last match of m, or end if there
	// is none.
	private static int lastEnd(Matcher m, int offset, int end) {
		while (m.find()) {
			end = offset + m.end();
		}
		return end;
	}
}
