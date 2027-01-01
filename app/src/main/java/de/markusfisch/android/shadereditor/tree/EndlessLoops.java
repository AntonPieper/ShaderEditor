package de.markusfisch.android.shadereditor.tree;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// The loops main comes to that surely never end: nothing leaves them, and
// their condition is true at the start and stays so, or nothing changes the
// counter a "for" starts. One whose condition may be false from the start is
// none, as "while (DEBUG == 1)": such a shader runs.
final class EndlessLoops {
	// Variables that start as variables are followed so far.
	private static final int FAR = 50;
	// A step that only counts up, $ being the counter; "-" for "+" is down.
	private static final String UP =
			"\\$\\+\\+|\\+\\+\\$|(\\$\\+=|\\$=\\$\\+)[0-9.]*";

	private final Piece[] pieces;
	private final Meanings means;
	// Where each variable is written, as piece and token, but for its
	// declaration and "i = i".
	private final Map<Meanings.Declared, List<int[]>> writes = new HashMap<>();
	// What variables hold that nothing writes, NaN if unknown.
	private final Map<Meanings.Declared, Double> values = new HashMap<>();
	// What the "for" that is read starts its counters with, NaN if unknown.
	private final Map<Meanings.Declared, Double> starts = new HashMap<>();
	private boolean discards;
	// The piece that is read.
	private int k;

	EndlessLoops(Piece[] pieces) {
		this.pieces = pieces;
		means = Meanings.of(Arrays.asList(pieces));
	}

	// Where they stand in the text, each piece at its of pieceStarts.
	List<Integer> find(int[] pieceStarts) {
		var outs = UnsetGlobals.outParameters(pieces);
		for (k = 0; k < pieces.length; ++k) {
			for (int i = 0; i < pieces[k].tokens.size; ++i) {
				discards |= symbol(i) == Words.DISCARD;
				var d = variable(i);
				if (d == null || d.piece == pieces[k] && d.token == i ||
						symbol(i + 1) == Words.ASSIGN && variable(i + 2) == d &&
								spelling(i + 3).matches("[;,)]") ||
						!UnsetGlobals.writes(pieces[k], i, outs)) {
					continue;
				}
				if (!writes.containsKey(d)) {
					writes.put(d, new ArrayList<>());
				}
				writes.get(d).add(new int[]{k, i});
			}
		}
		var off = new BitSet[pieces.length];
		for (k = 0; k < pieces.length; ++k) {
			off[k] = off(pieces[k].nodes);
		}
		BitSet[] never = UnsetGlobals.neverRun(pieces, means, off);
		var endless = new ArrayList<Integer>();
		for (k = 0; k < pieces.length; ++k) {
			Nodes nodes = pieces[k].nodes;
			CompiledTokens tokens = pieces[k].tokens;
			for (int n = 0; n < nodes.size; ++n) {
				int first = nodes.first[n];
				if (nodes.kind[n] == Nodes.LOOP && !never[k].get(first) &&
						!isLeft(nodes, n) && isEndless(first, nodes.end[n])) {
					int via = tokens.via[first];
					endless.add(pieceStarts[k] + pieces[k].raw.start[
							via >= 0 ? via : tokens.raw[first]]);
				}
			}
		}
		return endless;
	}

	// The tokens no run comes to: an arm its condition rules out, and what
	// stands behind a jump in its block.
	private BitSet off(Nodes nodes) {
		var off = new BitSet();
		for (int n = 0; n < nodes.size; ++n) {
			int first = nodes.first[n];
			if (nodes.kind[n] == Nodes.JUMP &&
					spelling(first - 1).matches("[;{}]")) {
				off.set(first, end(first, -1));
			} else if (nodes.kind[n] == Nodes.IF) {
				int arm = end(first + 2, -1) + 1;
				if (value(first + 2, arm - 1, 0) == 0) {
					off.set(arm, endOfStatement(arm));
				}
			}
		}
		return off;
	}

	// Whether anything may leave loop n.
	private boolean isLeft(Nodes nodes, int n) {
		for (int i = nodes.first[n]; i < nodes.end[n]; ++i) {
			int s = symbol(i);
			var d = means.declared[k][i];
			if (s == Words.RETURN || s == Words.DISCARD || discards &&
					d != null && d.kind == Meanings.Declared.FUNCTION) {
				return true;
			}
			// The first node round a "break" is the innermost.
			int m = s == Words.BREAK ? 0 : n + 1;
			while (m < n && (i < nodes.first[m] || i >= nodes.end[m] ||
					nodes.kind[m] != Nodes.LOOP && nodes.kind[m] != Nodes.SWITCH)) {
				++m;
			}
			if (m == n) {
				return true;
			}
		}
		return false;
	}

	private boolean isEndless(int first, int last) {
		starts.clear();
		int from = first + 2;
		int body = first;
		if (symbol(first) == Words.FOR) {
			body = end(from, Words.SEMICOLON);
			for (int i = from; i < body; ++i) {
				if (variable(i) != null && symbol(i + 1) == Words.ASSIGN) {
					starts.put(variable(i), value(i + 2, endOfValue(i + 2), 0));
				}
			}
			from = body + 1;
		} else if (symbol(first) == Words.DO) {
			from = endOfStatement(first + 1) + 2;
		}
		int to = end(from, Words.SEMICOLON);
		if (symbol(first) == Words.DO && to != last - 2) {
			return false;
		}
		// "for (;;)" has none.
		double value = from == to && body > first ? 1 : value(from, to, 0);
		boolean counts = false;
		int changes = 0;
		for (int i = from; i < to; ++i) {
			var d = means.declared[k][i];
			if (spelling(i).startsWith("gl_") || (d == null ||
					d == Meanings.LANGUAGE ? pieces[k].tokens.kind[i] ==
					RawTokens.NAME && symbol(i + 1) == Words.LEFT_PAREN
					: variable(i) == null)) {
				// The language's variable, a call, or a name in doubt.
				return false;
			} else if (variable(i) != null) {
				counts |= starts.containsKey(d);
				changes += writesIn(d, first, last, body);
			}
		}
		if (changes == 0) {
			return value == 1 || value != 0 && counts;
		}
		// "i < limit" or the like, and only the step changes the counter.
		String compare = spelling(from + 1);
		if (value != 1 || changes != 1 || !starts.containsKey(variable(from)) ||
				!compare.matches("[<>]=?") ||
				Double.isNaN(operand(from + 2, to, 0))) {
			return false;
		}
		var step = new StringBuilder();
		for (int i = to + 1; i < end(to + 1, -1); ++i) {
			step.append(variable(i) == variable(from) ? "$" : spelling(i));
		}
		return step.toString().matches(compare.startsWith("<")
				? UP.replace('+', '-') : UP);
	}

	// How often the loop changes d, but for what it starts with. Of a global
	// every place counts: a function the loop calls may be the one.
	private int writesIn(Meanings.Declared d, int first, int last, int body) {
		int count = 0;
		for (int[] at : writes.containsKey(d) ? writes.get(d) : List.<int[]>of()) {
			boolean inside = at[0] == k && first <= at[1] && at[1] < last;
			count += inside ? at[1] >= body ? 1 : 0 : d.global ? 1 : 0;
		}
		return count;
	}

	private int endOfStatement(int i) {
		int end = end(i, Words.SEMICOLON);
		int block = end(i, Words.LEFT_BRACE);
		return block < end ? end(block + 1, -1) + 1 : end + 1;
	}

	// Where the bracket token i is in closes, or the stop before it.
	private int end(int i, int stop) {
		for (int level = 0; i < pieces[k].tokens.size; ++i) {
			if (level == 0 && symbol(i) == stop || (level += nests(i)) < 0) {
				break;
			}
		}
		return i;
	}

	private int endOfValue(int i) {
		return Math.min(end(i, Words.SEMICOLON), end(i, Words.COMMA));
	}

	private int nests(int i) {
		int s = symbol(i);
		return s == Words.LEFT_PAREN || s == Words.LEFT_BRACE ? 1
				: s == Words.RIGHT_PAREN || s == Words.RIGHT_BRACE ? -1 : 0;
	}

	private Meanings.Declared variable(int i) {
		var d = i < pieces[k].tokens.size ? means.declared[k][i] : null;
		return d != null && d.kind == Meanings.Declared.VARIABLE ? d : null;
	}

	private int symbol(int i) {
		return UnsetGlobals.symbol(pieces[k].tokens, i);
	}

	private String spelling(int i) {
		return symbol(i) < 0 ? "" : pieces[k].spelling(i);
	}

	// What an operand or a comparison of two comes to, 1 for true; NaN for
	// anything else and where it is not known.
	private double value(int from, int to, int far) {
		for (int i = from; i < to; ++i) {
			if (nests(i) > 0) {
				i = end(i + 1, -1);
				continue;
			}
			String compare = spelling(i);
			if (compare.matches("[<>]=?|[=!]=")) {
				double a = operand(from, i, far);
				double b = operand(i + 1, to, far);
				boolean is = compare.equals("!=") ? a != b
						: compare.endsWith("=") && a == b ||
								compare.startsWith("<") && a < b ||
								compare.startsWith(">") && a > b;
				return Double.isNaN(a - b) ? Double.NaN : is ? 1 : 0;
			}
		}
		return operand(from, to, far);
	}

	private double operand(int from, int to, int far) {
		int s = symbol(from);
		if (from >= to || far > FAR) {
			return Double.NaN;
		} else if (s == Words.MINUS || s == Words.NOT) {
			double value = operand(from + 1, to, far);
			return s == Words.NOT ? 1 - value : -value;
		} else if (s == Words.LEFT_PAREN && end(from + 1, -1) == to - 1) {
			return value(from + 1, to - 1, far);
		} else if (to - from > 1) {
			return Double.NaN;
		}
		var d = variable(from);
		if (d != null && far == 0 && starts.containsKey(d)) {
			return starts.get(d);
		} else if (d != null) {
			if (!values.containsKey(d)) {
				int was = k;
				k = d.at;
				int value = d.token + 2;
				values.put(d, writes.containsKey(d) ||
						symbol(value - 1) != Words.ASSIGN ? Double.NaN
						: value(value, endOfValue(value), far + 1));
				k = was;
			}
			return values.get(d);
		}
		String word = spelling(from);
		// Not octal, nor hexadecimal, nor a uint, which wraps.
		return s == Words.TRUE ? 1 : s == Words.FALSE ? 0
				: word.matches("(0|[1-9][0-9]*)(\\.[0-9]*f?)?|\\.[0-9]+f?")
				? Double.parseDouble(word) : Double.NaN;
	}
}
