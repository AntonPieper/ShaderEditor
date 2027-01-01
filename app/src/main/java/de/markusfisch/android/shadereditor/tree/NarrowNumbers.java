package de.markusfisch.android.shadereditor.tree;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

// Where a fragment shader, in code main comes to, needs more than 16 bits
// of a whole number that is not highp, and so may have no more: a shift by
// 16 or more, a literal over 65535, the bits of a float. Only what is sure:
// every name of an operand is such a variable, since one that is highp has
// the whole operation highp; a function's value and a const are not looked at,
// nor what a macro says of a precision or a type.
final class NarrowNumbers {
	private static final Set<String> WHOLE = Set.of("int", "uint", "ivec2",
			"ivec3", "ivec4", "uvec2", "uvec3", "uvec4");

	private final Piece[] pieces;
	private final Meanings means;
	// The variables that may have 16 bits, and whether the text itself says
	// so, with mediump or lowp.
	private final Map<Meanings.Declared, Boolean> narrow =
			new IdentityHashMap<>();

	private NarrowNumbers(Piece[] pieces, Meanings means) {
		this.pieces = pieces;
		this.means = means;
	}

	// starts: where each piece starts in the text.
	static List<ShaderTree.Narrow> of(Piece[] pieces, int[] starts,
			Meanings means) {
		var numbers = new NarrowNumbers(pieces, means);
		var found = new ArrayList<ShaderTree.Narrow>();
		numbers.declarations();
		if (numbers.narrow.isEmpty()) {
			return found;
		}
		var never = UnsetGlobals.neverRun(pieces, means, null);
		for (int k = 0; k < pieces.length; ++k) {
			Nodes nodes = pieces[k].nodes;
			for (int n = 1; n < nodes.size; ++n) {
				var cut = never[k].get(nodes.first[n]) ? null : numbers.cut(k, n);
				if (cut != null) {
					found.add(new ShaderTree.Narrow(cut.piece.spelling(cut.token),
							numbers.narrow.get(cut), starts[k] + pieces[k].raw
							.start[raw(pieces[k], nodes.first[n])]));
				}
			}
		}
		return found;
	}

	private void declarations() {
		boolean highp = false;
		boolean byHand = false;
		for (int k = 0; k < pieces.length; ++k) {
			Piece piece = pieces[k];
			Nodes nodes = piece.nodes;
			int[] symbol = piece.tokens.symbol;
			int highpAt = highp ? -1 : defaultAt(piece, true);
			byHand |= defaultAt(piece, false) < piece.raw.size;
			for (int n = 0; n < nodes.size; ++n) {
				boolean parameter = nodes.kind[n] == Nodes.PARAMETER;
				if (!parameter && nodes.kind[n] != Nodes.DECLARATION) {
					continue;
				}
				int own = highpAt < raw(piece, nodes.first[n]) ? Words.HIGHP : -1;
				boolean counts = true;
				int i = nodes.first[n];
				for (; (Words.cls(symbol[i], 300) & Words.QUALIFIER) != 0; ++i) {
					counts &= piece.tokens.via[i] < 0;
					own = symbol[i] == Words.LOWP || symbol[i] == Words.MEDIUMP ||
							symbol[i] == Words.HIGHP ? symbol[i] : own;
					counts &= symbol[i] != Words.CONST || parameter;
					if (symbol[i] == Words.LAYOUT) {
						while (symbol[i] != Words.RIGHT_PAREN) {
							++i;
						}
					}
				}
				counts &= own != Words.HIGHP && piece.tokens.via[i] < 0 &&
						WHOLE.contains(piece.spelling(i));
				for (; counts && i < nodes.end[n]; ++i) {
					var declared = means.declared[k][i];
					if (declared != null && declared.piece == piece &&
							declared.token == i) {
						narrow.put(declared, own >= 0 || byHand);
					}
				}
			}
			highp |= highpAt < piece.raw.size;
		}
	}

	// Whether a macro may give int a precision: a statement, also one in a
	// macro's text, that is not in plain words, but for those of another type.
	static boolean byMacro(Piece[] pieces) {
		for (Piece piece : pieces) {
			RawTokens raw = piece.raw;
			for (int r = 0; r < raw.size; ++r) {
				if (raw.symbol[r] != Words.PRECISION ||
						raw.is(r, RawTokens.OFF) && !raw.is(r, RawTokens.UNDECIDED)) {
					continue;
				}
				int how = r + 2 < raw.size ? raw.symbol[r + 1] : -1;
				if (how < 0 ||
						(Words.cls(raw.symbol[r + 2], 310) & Words.TYPE) == 0 ||
						how != Words.LOWP && how != Words.MEDIUMP && how != Words.HIGHP &&
								"int".equals(piece.symbols.name(raw.symbol[r + 2]))) {
					return true;
				}
			}
		}
		return false;
	}

	// The raw token where int is given highp, or another precision, by a
	// statement that is compiled or that the driver chooses; else the size.
	private static int defaultAt(Piece piece, boolean highp) {
		RawTokens raw = piece.raw;
		for (int r = 0; r + 2 < raw.size; ++r) {
			if (raw.symbol[r] == Words.PRECISION &&
					(!raw.is(r, RawTokens.OFF) || raw.is(r, RawTokens.UNDECIDED)) &&
					raw.symbol[r + 1] == Words.HIGHP == highp &&
					"int".equals(piece.symbols.name(raw.symbol[r + 2]))) {
				return r;
			}
		}
		return raw.size;
	}

	// The variable node n of piece k needs more bits of, or null.
	private Meanings.Declared cut(int k, int n) {
		Nodes nodes = pieces[k].nodes;
		int first = nodes.first[n];
		// The node of the last operand stands before n.
		int operator = nodes.first[n - 1] - 1;
		if (nodes.kind[n] != Nodes.BINARY && nodes.kind[n] != Nodes.ASSIGNMENT &&
				nodes.kind[n] != Nodes.DECLARATOR ||
				nodes.end[n - 1] != nodes.end[n] || operator <= first) {
			return null;
		}
		// Of a declaration the name, without the brackets of an array.
		var left = variable(k, first, nodes.kind[n] == Nodes.DECLARATOR
				? first + 1 : operator);
		long by = literal(k, operator + 1, nodes.end[n]);
		return switch (pieces[k].spelling(operator)) {
			case "," -> null;
			case "<<", ">>", "<<=", ">>=" -> by > 15 ? left : null;
			case "=", "+=", "-=", "*=", "^=", "|=" ->
					by > 0xffff || isBits(k, n - 1) ? left : null;
			default -> by > 0xffff ? left
					: literal(k, first, operator) > 0xffff
					? variable(k, operator + 1, nodes.end[n]) : null;
		};
	}

	// Whether node n, or the value a CONSTANT is around, is the bits of a
	// float.
	private boolean isBits(int k, int n) {
		Nodes nodes = pieces[k].nodes;
		int call = nodes.first[n];
		return nodes.kind[nodes.kind[n] == Nodes.CONSTANT ? n - 1 : n] ==
				Nodes.CALL && means.declared[k][call] == Meanings.LANGUAGE &&
				pieces[k].spelling(call).startsWith("floatBitsTo");
	}

	// The first variable in the operand from first to end, or null where
	// anything in it may be highp.
	private Meanings.Declared variable(int k, int first, int end) {
		CompiledTokens tokens = pieces[k].tokens;
		Meanings.Declared found = null;
		for (int i = first; i < end; ++i) {
			var declared = means.declared[k][i];
			if (tokens.kind[i] == RawTokens.NUMBER ||
					tokens.kind[i] == RawTokens.PUNCTUATOR ||
					WHOLE.contains(pieces[k].spelling(i)) ||
					// As ".x" of a vector.
					i > first && tokens.symbol[i - 1] == Words.DOT &&
							(declared == null || declared == Meanings.LANGUAGE)) {
				continue;
			} else if (!narrow.containsKey(declared)) {
				return null;
			}
			found = found != null ? found : declared;
		}
		return found;
	}

	// The whole number the tokens from first to end are, or -1.
	private long literal(int k, int first, int end) {
		try {
			return end != first + 1 ? -1 : Long.decode(pieces[k].spelling(first)
					.replaceAll("[uU]$", ""));
		} catch (NumberFormatException e) {
			return -1;
		}
	}

	private static int raw(Piece piece, int token) {
		int via = piece.tokens.via[token];
		return via >= 0 ? via : piece.tokens.raw[token];
	}
}
