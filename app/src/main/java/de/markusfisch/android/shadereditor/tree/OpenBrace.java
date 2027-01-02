package de.markusfisch.android.shadereditor.tree;

import java.util.ArrayList;
import java.util.List;

// The '{' that lacks its '}', as the indentation of the lines has it:
// counting alone blames the function, whatever block in it stays open.
// Only where every line between that function's '{' and the next function
// is indented as its blocks say with one '{' taken as the open one, and
// with no other (LANGUAGE.md 9.10).
final class OpenBrace {
	// Of a '{' that is open: where it is written and how its line is
	// indented.
	private record Open(int token, String indent) {
	}

	private final String text;
	// The tokens compiled, as written, from the '{' of the function to
	// the next function: what each is, where it starts and where its line
	// does; what goes on in parentheses is of the line they open in.
	private final List<Integer> symbols = new ArrayList<>();
	private final List<Integer> starts = new ArrayList<>();
	private final List<Integer> lines = new ArrayList<>();
	// Where the last one ends.
	private int end;

	private OpenBrace(String text) {
		this.text = text;
	}

	// Where the '{' is and where its '}' belongs, or null.
	static int[] of(Piece[] pieces, int[] starts, String text) {
		var all = new OpenBrace(text);
		if (!all.read(pieces, starts)) {
			return null;
		}
		int[] found = null;
		// What is open before token i. Where that is not indented as it
		// should be, no later '{' is the one.
		List<Open> opened = new ArrayList<>();
		for (int i = 0; i < all.symbols.size() &&
				(i == 0 || all.fits(i - 1, -1, opened)); ++i) {
			int close = all.symbols.get(i) != Words.LEFT_BRACE ? -1
					: all.closes(i, new ArrayList<>(opened));
			if (close >= 0 && found != null) {
				return null;
			} else if (close >= 0) {
				found = new int[]{all.starts.get(i), close};
			}
		}
		return found;
	}

	// False where no one '{' is open, or what is written is not surely
	// what is compiled.
	private boolean read(Piece[] pieces, int[] pieceStarts) {
		int level = 0;
		int parentheses = 0;
		// Where the line of the token before starts, and the one it is of.
		int before = -1;
		int line = -1;
		// The function that is open, and the next one.
		int from = -1;
		int to = Integer.MAX_VALUE;
		for (int k = 0; k < pieces.length; ++k) {
			RawTokens raw = pieces[k].raw;
			CompiledTokens tokens = pieces[k].tokens;
			for (int i = 0; i < tokens.size; ++i) {
				if (tokens.raw[i] < 0 && isBrace(tokens.symbol[i])) {
					return false;
				}
			}
			for (int r = 0; r < raw.size; ++r) {
				int start = pieceStarts[k] + raw.start[r];
				if (isBrace(raw.symbol[r]) && raw.is(r, RawTokens.UNDECIDED)) {
					return false;
				} else if (raw.is(r, RawTokens.DIRECTIVE) ||
						raw.is(r, RawTokens.OFF)) {
					continue;
				}
				if (raw.symbol[r] == Words.LEFT_BRACE && level++ == 0) {
					symbols.clear();
					starts.clear();
					lines.clear();
					from = start;
				} else if (raw.symbol[r] == Words.RIGHT_BRACE && --level < 0) {
					return false;
				}
				int at = text.lastIndexOf('\n', start - 1) + 1;
				line = at != before && parentheses == 0 ? at : line;
				before = at;
				parentheses = isBrace(raw.symbol[r]) ? 0 : Math.max(0,
						parentheses + (raw.symbol[r] == Words.LEFT_PAREN ? 1
								: raw.symbol[r] == Words.RIGHT_PAREN ? -1 : 0));
				symbols.add(raw.symbol[r]);
				starts.add(start);
				lines.add(line);
				end = pieceStarts[k] + raw.end[r];
			}
		}
		for (int k = pieces.length - 1; k >= 0 && level > 0; --k) {
			Nodes nodes = pieces[k].nodes;
			for (int n = 0; n < nodes.size; ++n) {
				int first = nodes.kind[n] != Nodes.FUNCTION ? -1
						: pieces[k].tokens.raw[nodes.first[n]];
				int start = first < 0 ? -1
						: pieceStarts[k] + pieces[k].raw.start[first];
				to = start > from ? Math.min(to, start) : to;
			}
		}
		for (int i = 0; i < starts.size(); ++i) {
			if (starts.get(i) >= to) {
				end = starts.get(i);
				symbols.subList(i, symbols.size()).clear();
				starts.subList(i, starts.size()).clear();
				lines.subList(i, lines.size()).clear();
			}
		}
		return level > 0;
	}

	private static boolean isBrace(int symbol) {
		return symbol == Words.LEFT_BRACE || symbol == Words.RIGHT_BRACE;
	}

	// Where the '}' of the '{' that is token open belongs if it is the one
	// that lacks it: before the first line that is not indented deeper.
	// -1 if a line or another '}' says otherwise. opened is what is open
	// before it.
	private int closes(int open, List<Open> opened) {
		int close = -1;
		for (int i = open; i < symbols.size(); ++i) {
			if (close < 0 && i > open && leads(i) &&
					!isInside(indent(lines.get(i)), indent(lines.get(open)))) {
				// An empty block shows nothing.
				if (i == open + 1 || last(opened) != open) {
					return -1;
				}
				opened.remove(opened.size() - 1);
				// Of two that are open in one line it may be either.
				if (!opened.isEmpty() && lines.get(last(opened))
						.equals(lines.get(open))) {
					return -1;
				}
				close = starts.get(i);
			}
			if (!fits(i, open, opened)) {
				return -1;
			}
		}
		if (close < 0 && symbols.size() > open + 1 &&
				!opened.isEmpty() && last(opened) == open) {
			opened.remove(opened.size() - 1);
			close = end;
		}
		return opened.isEmpty() ? close : -1;
	}

	// Whether token i is indented as opened says, which it changes; open is
	// the '{' that no '}' of the text closes.
	private boolean fits(int i, int open, List<Open> opened) {
		int line = lines.get(i);
		String indent = indent(line);
		if (symbols.get(i) == Words.RIGHT_BRACE) {
			if (opened.isEmpty() || last(opened) == open) {
				return false;
			}
			Open of = opened.remove(opened.size() - 1);
			return leads(i) ? indent.equals(of.indent)
					: line == lines.get(of.token);
		} else if (leads(i) && !opened.isEmpty() && !isInside(indent,
				opened.get(opened.size() - 1).indent)) {
			return false;
		}
		if (symbols.get(i) == Words.LEFT_BRACE) {
			opened.add(new Open(i, indent));
		}
		return true;
	}

	// Whether token i is the first of its line.
	private boolean leads(int i) {
		return i > 0 && !lines.get(i).equals(lines.get(i - 1));
	}

	private static int last(List<Open> opened) {
		return opened.isEmpty() ? -1 : opened.get(opened.size() - 1).token;
	}

	// The white space the line that starts at line begins with.
	private String indent(int line) {
		int at = line;
		while (at < text.length() && (text.charAt(at) == ' ' ||
				text.charAt(at) == '\t')) {
			++at;
		}
		return text.substring(line, at);
	}

	private static boolean isInside(String indent, String of) {
		return indent.length() > of.length() && indent.startsWith(of);
	}
}
