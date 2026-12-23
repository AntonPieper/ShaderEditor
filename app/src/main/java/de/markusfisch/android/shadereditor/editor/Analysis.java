package de.markusfisch.android.shadereditor.editor;

import java.util.Collections;
import java.util.Map;

import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.syntax.Style;
import de.markusfisch.android.shadereditor.syntax.Syntax;

// What needs the whole text of a document, for one revision. Immutable, so it
// can be made on any thread. It keeps what the syntax reads of the text, which
// the next analysis reads on from, and what the syntax knows of it from that
// reading. How much of a text is read is the syntax's to bound.
public final class Analysis {
	interface Cancel {
		// Called before the text is read, on the thread that analyses.
		boolean cancelled();
	}

	public static final Analysis NONE = new Analysis(-1, Knowledge.NONE,
			Syntax.Names.NONE, Collections.emptyMap(), 100);

	private static final Syntax.Names GIVEN_UP = Collections::emptyMap;

	private final int revision;
	private final Knowledge knowledge;
	private final Syntax.Names reading;
	private final Map<String, Style> names;
	// What the text is in where it says none; the next reading's too.
	final int version;

	// Of a text this device has not the memory to analyse.
	static Analysis givenUp(int revision, int version) {
		return new Analysis(revision, Knowledge.NONE, GIVEN_UP, NONE.names,
				version);
	}

	private Analysis(int revision, Knowledge knowledge,
			Syntax.Names reading, Map<String, Style> names, int version) {
		this.revision = revision;
		this.knowledge = knowledge;
		this.reading = reading;
		this.names = names;
		this.version = version;
	}

	// This one, the next reading after it in another version.
	Analysis in(int version) {
		return new Analysis(revision, knowledge, reading, names, version);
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
		int version = previous != null ? previous.version : NONE.version;
		Syntax.Names reading = syntax.names(text.toString(),
				previous != null ? previous.reading : Syntax.Names.NONE,
				version);
		Knowledge knowledge = syntax.knowledge(reading);
		Map<String, Style> names = reading.colours();
		boolean same = previous != null && previous.names.equals(names);
		return new Analysis(revision, knowledge, reading, same
				? previous.names
				: Collections.unmodifiableMap(names), version);
	}

	public int revision() {
		return revision;
	}

	public boolean isGivenUp() {
		return reading == GIVEN_UP;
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
}
