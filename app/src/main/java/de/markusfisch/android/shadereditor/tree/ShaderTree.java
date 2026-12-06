package de.markusfisch.android.shadereditor.tree;

import java.util.BitSet;

// What the preprocessor makes of a text. Not thread-safe; it is read once and
// asked on the thread that read it.
public final class ShaderTree {
	private final String text;
	private final RawTokens raw = new RawTokens();
	private final Preprocessor preprocessor;

	private ShaderTree(String text) {
		this.text = text;
		Symbols symbols = new Symbols();
		preprocessor = new Preprocessor(new Lexer(text, symbols, raw), raw,
				symbols);
		preprocessor.run();
	}

	public static ShaderTree read(String text) {
		return new ShaderTree(text);
	}

	// The lines, from 0, surely not compiled: in an arm that is off and in
	// no conditional that could not be decided. A line without a token goes
	// with the token after it; from a broken directive on (an #endif that
	// closes nothing) none is, as a compiler refuses the text.
	public BitSet offLines() {
		int broken = raw.size;
		Ints doubts = preprocessor.doubts;
		for (int i = 0; i < doubts.size; i += 2) {
			if (doubts.at[i + 1] == Preprocessor.BROKEN_DIRECTIVE) {
				broken = Math.min(broken, doubts.at[i]);
			}
		}
		BitSet off = new BitSet();
		int line = 0;
		// Where the first line not told yet starts.
		int next = 0;
		for (int t = 0; t < broken; ++t) {
			int start = raw.start[t];
			while (next <= start) {
				int end = next;
				for (char c; end < text.length() &&
						(c = text.charAt(end)) != '\n' && c != '\r'; ) {
					++end;
				}
				// A line the token is on, else one before it, which ends
				// the code before a directive.
				boolean on = start <= end;
				off.set(line++, on || !raw.is(t, RawTokens.DIRECTIVE)
						? raw.is(t, RawTokens.OFF) &&
								!raw.is(t, RawTokens.UNDECIDED)
						: raw.is(t, RawTokens.OFF_BEFORE));
				next = lineStart(end);
			}
		}
		return off;
	}

	// Behind the line end at end; "\r\n" and "\n\r" are one, as for Lexer.
	private int lineStart(int end) {
		if (end + 1 < text.length() &&
				text.charAt(end + 1) == (text.charAt(end) == '\r' ? '\n' : '\r')) {
			return end + 2;
		}
		return end + 1;
	}
}
