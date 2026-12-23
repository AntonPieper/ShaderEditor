package de.markusfisch.android.shadereditor.tree;

import java.util.List;

/** A whole text read as one piece, with what its names mean, for tests. */
final class Whole {
	final String text;
	final Compiled compiled;
	final Parser parser;
	final Piece piece;
	/** What each compiled token means; of the heads a call means, the first. */
	final Meanings.Declared[] means;
	/** Which tokens are calls that may mean a function of the language. */
	final boolean[] orLanguage;

	Whole(String text) {
		this(text, 100);
	}

	// Of a text that is in version unless it says one itself.
	Whole(String text, int version) {
		this.text = text;
		compiled = new Compiled(text, version);
		Nodes nodes = new Nodes();
		Names names = new Names();
		parser = new Parser(compiled.tokens, compiled.env.version, nodes, names);
		parser.parse(compiled.tokens.size);
		piece = new Piece(compiled.symbols, compiled.raw, compiled.tokens, nodes,
				names, parser, compiled.preprocessor, text.length(),
				text.length() + 1, true, version, new byte[0], compiled.env);
		means = Meanings.of(List.of(piece)).declared[0];
		orLanguage = new boolean[means.length];
		for (int i = 0; i < means.length; ++i) {
			if (means[i] != null && means[i].heads != null) {
				orLanguage[i] = means[i].orLanguage;
				means[i] = means[i].heads.get(0);
			}
		}
	}

	/** Where compiled token i is written in the text. */
	int at(int i) {
		return piece.raw.start[ShaderTree.written(new Piece[]{piece}, 0, i)[1]];
	}

	/** Where the writing of compiled token i ends. */
	int end(int i) {
		return piece.raw.end[ShaderTree.written(new Piece[]{piece}, 0, i)[1]];
	}

	/** Where compiled token i counts as standing: where its outermost macro is invoked. */
	int place(int i) {
		int via = piece.tokens.via[i];
		return via >= 0 ? piece.raw.start[via] : at(i);
	}

	/** The line of an offset, from 1. */
	int line(int offset) {
		int line = 1;
		for (int i = 0; i < offset; ++i) {
			line += text.charAt(i) == '\n' ? 1 : 0;
		}
		return line;
	}

	/**
	 * What every name means, one per line: "name line -> line of its
	 * declaration", or what stands in place of one.
	 */
	String meanings() {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < means.length; ++i) {
			Meanings.Declared d = means[i];
			if (d == null) {
				continue;
			}
			sb.append(piece.spelling(i)).append(' ').append(line(at(i)))
					.append(" -> ").append(d == Meanings.LANGUAGE ? "language"
							: d == Meanings.UNDECLARED ? "undeclared"
							: d == Meanings.UNKNOWN ? "unknown"
							: d == Meanings.UNREAD ? "unread"
							: d == Meanings.REDECLARED ? "redeclared"
							: d.piece == null ? "unnamed"
							: line(at(d.token)) + (orLanguage[i] ? " or language" : ""))
					.append('\n');
		}
		return sb.toString();
	}
}
