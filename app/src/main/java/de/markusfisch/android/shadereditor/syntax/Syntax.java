package de.markusfisch.android.shadereditor.syntax;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.markdown.Traced;

/**
 * How the editor treats the text of one language. An implementation is
 * immutable, so the editor may call it on any thread.
 */
public interface Syntax {
	int TEXT_START = 0;
	/** How much of the current text a reading of it is alike with. */
	int CURRENT = Integer.MAX_VALUE;

	interface Offer {
		// position: how many characters of the word before the cursor each
		// word repeats.
		void offer(List<String> words, int position);
	}

	/**
	 * Returns the state the next line starts in, 0 to 255, or TEXT_START
	 * if no line break follows. Two states are equal exactly when the
	 * rest of the text would be tokenized and coloured the same.
	 */
	int lexLine(CharSequence line, boolean breakFollows, int state,
			LineTokens out);

	/**
	 * Fills out with the colours inside of the comment that is token index
	 * of line, a token of one colour for all else; false if it has none.
	 */
	default boolean comment(LexedLine line, int index, LineTokens out) {
		return false;
	}

	/**
	 * Whether its lines are paragraphs of prose, which wrap where the view
	 * ends.
	 */
	default boolean wraps() {
		return false;
	}

	/** Whether its texts have functions, which the editor can fold. */
	default boolean hasFunctions() {
		return false;
	}

	/**
	 * The first and last line of each comment that starts in the lines from
	 * from to to of text and may show rendered, in order. No comment may
	 * be open at from.
	 */
	default List<int[]> docs(Text text, int from, int to) {
		return Collections.emptyList();
	}

	/** Whether those lines may have one; costs a look at each. */
	default boolean mayHaveDocs(Text text, int from, int to) {
		return false;
	}

	/**
	 * The Markdown such a comment shows, where a line of words with a tab
	 * is a row of a table: what is before the tab names the rest.
	 */
	default Traced docPage(String comment) {
		return Traced.of(comment);
	}

	// What this language knows of the text reading is of.
	default Knowledge knowledge(Names reading) {
		return Knowledge.NONE;
	}

	// known is what the last analysis knows of the text, current whether
	// that is the current text; extraWords are the host's own words.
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
		Names NONE = Collections::emptyMap;

		// Never changed.
		Map<String, Style> colours();
	}

	// previous is what this returned for an older text of the same file,
	// or NONE. It reads the whole text: not on the main thread.
	default Names names(CharSequence text, Names previous) {
		return Names.NONE;
	}

	// The same, of a text that is in the language's version unless it
	// says one itself (Knowledge.Scope.version).
	default Names names(CharSequence text, Names previous, int version) {
		return names(text, previous);
	}

	Indentation indentation();

	// Tokenized when asked for.
	interface Lines {
		LexedLine line(int n);
	}

	// A call being written; argument is the caret's, from 0.
	record Call(String name, int line, int start, int argument) {
	}

	// The call the caret is an argument of, from the tokens before it
	// alone, or null.
	default Call call(Lines lines, int line, int column) {
		return null;
	}

	// The types of the arguments written before the caret, null for one
	// whose type cannot be told. callAt is where call found the name;
	// reading and alike are as for complete.
	default List<String> argumentTypes(int callAt, int caret, Names reading,
			int alike, Knowledge.Scope outside) {
		return java.util.Collections.emptyList();
	}

	// Macros whose text is one type name, each with that type.
	default java.util.Map<String, String> typeAliases(Names reading) {
		return java.util.Collections.emptyMap();
	}
}
