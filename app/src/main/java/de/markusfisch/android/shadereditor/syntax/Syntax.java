package de.markusfisch.android.shadereditor.syntax;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * How the editor treats the text of one language: what it colours, what
 * it knows of the whole text, what it completes and how it indents.
 * The editor holds one per open file, chosen from the file's language,
 * and asks nothing of a language but this. An implementation is
 * immutable, so the editor may call it on any thread.
 */
public interface Syntax {
	/** The state the first line of a text starts in. */
	int TEXT_START = 0;
	/** How much of the current text a reading of it is alike with. */
	int CURRENT = Integer.MAX_VALUE;

	/** Receives the words completion offers. */
	interface Offer {
		/**
		 * Called with the words to offer and how many characters of the
		 * word before the cursor each repeats.
		 */
		void offer(List<String> words, int position);
	}

	/**
	 * Tokenize one line that starts in state and return the state the
	 * next line starts in, a value from 0 to 255, or {@link #TEXT_START}
	 * if no line break follows. Two states are equal exactly when the
	 * rest of the text would be tokenized the same.
	 *
	 * @param line         a line without its line end
	 * @param breakFollows whether a line break follows the line
	 * @param state        {@link #TEXT_START} or what the previous line
	 *                     returned
	 * @param out          receives the tokens, with offsets into the line
	 */
	int lexLine(CharSequence line, boolean breakFollows, int state,
			LineTokens out);

	/**
	 * Return a builder that reads a text line by line, with the tokens
	 * {@link #lexLine} gives, for what this language knows of it, or
	 * null when it knows nothing of a text; the text is then not
	 * tokenized for it. The knowledge keeps at most maxSymbols symbols
	 * whose texts have at most maxChars characters together, the first
	 * in the text. Names come first: a quarter of the characters is
	 * theirs alone, and a symbol there is no room to say more of keeps
	 * its name.
	 */
	Knowledge.Builder knowledge(int maxSymbols, int maxChars);

	/**
	 * Offer the completions for the cursor at column of line.
	 *
	 * @param line       the cursor's line as it was tokenized
	 * @param lineStart  the offset of the line in the text
	 * @param known      what the last analysis knows of the text
	 * @param current    whether known is of the current text
	 * @param extraWords words the host offers besides the language's own
	 */
	void complete(LexedLine line, int column, int lineStart,
			Knowledge known, boolean current, List<String> extraWords,
			Offer offer);

	/**
	 * As {@link #complete}, with what {@link #names} read of the text
	 * the last analysis was of, which begins with the first alike
	 * characters of the current text ({@link #CURRENT} for all of it),
	 * and for a host that knows what is declared outside of the text for
	 * it: a language that tells types asks it what a name of another
	 * file is.
	 */
	default void complete(LexedLine line, int column, int lineStart,
			Knowledge known, Names reading, int alike,
			List<String> extraWords, Knowledge.Scope outside, Offer offer) {
		complete(line, column, lineStart, known, alike == CURRENT,
				extraWords, offer);
	}

	/**
	 * What a reading of a whole text tells of the colours of names by
	 * their spelling. The reading of the file after an edit may start
	 * from it.
	 */
	interface Names {
		/** Tells nothing. */
		Names NONE = Collections::emptyMap;

		/** Return the colours of identifiers by spelling; never changed. */
		Map<String, Style> colours();
	}

	/**
	 * Return what text tells of names, read anew or from previous, what
	 * this returned for an older text of the same file, or NONE. It reads
	 * the whole text, so not on the main thread for a long one.
	 */
	default Names names(CharSequence text, Names previous) {
		return Names.NONE;
	}

	/** Return how a new line is indented. */
	Indentation indentation();

	/** The lines of a text as they are now, tokenized when asked for. */
	interface Lines {
		LexedLine line(int n);
	}

	/**
	 * A call being written: the name called, the line it stands in and
	 * where in it, and which argument the caret is in, from 0.
	 */
	record Call(String name, int line, int start, int argument) {
	}

	/**
	 * Return the call the caret at column of line is an argument of,
	 * from the tokens before it alone, or null; a language without
	 * calls has none.
	 */
	default Call call(Lines lines, int line, int column) {
		return null;
	}

	/**
	 * Return the types of the arguments of a call that are written
	 * before the caret, in their order and as the language names types;
	 * null for one whose type cannot be told. A language without types
	 * has none.
	 *
	 * @param callAt  the offset in the text of the name called, as
	 *                {@link #call} found it
	 * @param caret   the caret's offset in the text
	 * @param reading what {@link #names} read of the text the last
	 *                analysis was of
	 * @param alike   how much of the current text that is alike with,
	 *                as for {@link #complete}
	 * @param outside what is declared outside of the text for it
	 */
	default List<String> argumentTypes(int callAt, int caret, Names reading,
			int alike, Knowledge.Scope outside) {
		return java.util.Collections.emptyList();
	}

	/**
	 * Return the names that stand for a type in the text reading is
	 * of, each with the type it stands for: a macro whose text is one
	 * word. A language without types has none.
	 */
	default java.util.Map<String, String> typeAliases(Names reading) {
		return java.util.Collections.emptyMap();
	}
}
