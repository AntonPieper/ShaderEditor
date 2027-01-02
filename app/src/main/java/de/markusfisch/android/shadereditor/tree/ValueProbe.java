package de.markusfisch.android.shadereditor.tree;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A compiled shader that also writes down the value of a name,
 * behind the statement it stands in, each time it gets there. The compiler
 * picks the overload of se_probe by the type of the name, so nothing is
 * typed here; what has no overload does not compile. se_bits gets the bits
 * of the last value and se_kind what they are (see kind, size and times), 0
 * where it never got there; a fragment shader of GLSL ES 1.00 tells the same
 * in several draws (ValueBytes).
 *
 * @param text       the shader to build
 * @param expression what it writes down: the name and what it is a member of
 * @param called     whether main gets to the function the name stands in
 */
public record ValueProbe(String text, String expression, boolean called) {
	public static final int FLOAT = 0, INT = 1, UINT = 2, BOOL = 3;

	/** What a value is, of its se_kind: FLOAT to BOOL. */
	public static int kind(int code) {
		return code >> 4 & 15;
	}

	/** How many components it has, 0 for no value. */
	public static int size(int code) {
		return code & 15;
	}

	/** How often the shader got there. */
	public static int times(int code) {
		return code >>> 8;
	}

	/**
	 * The probe of the name that starts at offset of text, or null where
	 * there is none to ask: no name of a value, a place that is not
	 * compiled or comes out of a macro, one whose value the statement
	 * changes where nothing can be written behind it. after is the line,
	 * from 0, that a declaration may stand before; old a fragment shader of
	 * GLSL ES 1.00.
	 */
	public static ValueProbe of(String text, int offset, boolean vertex,
			boolean old, int after) {
		var tree = ShaderTree.read(text);
		int k = Math.max(0, tree.pieceAt(offset));
		var place = new Place(tree, tree.pieces[k], tree.starts[k],
				vertex, old);
		if (!place.find(offset - tree.starts[k])) {
			return null;
		}
		var inserts = place.inserts;
		if (!rename(tree, inserts)) {
			return null;
		}
		int at = 0;
		for (int i = 0; i < after; ++i) {
			at = text.indexOf('\n', at) + 1;
		}
		inserts.add(new Insert(at, old ? ValueBytes.declarations()
				: declarations(vertex)));
		// main as it was, so that a return in it does not matter, and a
		// name of the whole shader is not one main declares.
		// The shader's macros hold here: all that is not a name of ours is
		// worked out before the shader, and the two words main cannot do
		// without are taken back.
		inserts.add(new Insert(text.length(), "\n#undef void\n#undef main\n" +
				"void main() { se_begin(); se_main(); " +
				(place.global ? place.probe + "; " : "") +
				(old ? "se_write(); }\n" : "}\n")));
		var made = new StringBuilder(text);
		if (!vertex) {
			toOnePixel(tree, made, inserts, old);
		}
		// From the end, so the places before stay what they were.
		Collections.sort(inserts, (a, b) -> Integer.compare(b.at, a.at));
		for (var insert : inserts) {
			made.insert(insert.at, insert.text);
		}
		return new ValueProbe(made.toString(), place.expression,
				place.called);
	}

	private record Insert(int at, String text) {
	}

	private static boolean rename(ShaderTree tree, List<Insert> inserts) {
		boolean found = false;
		for (int k = 0; k < tree.pieces.length; ++k) {
			var piece = tree.pieces[k];
			for (int t = 0; t < piece.tokens.size; ++t) {
				if (piece.tokens.symbol[t] == Words.MAIN) {
					if (piece.tokens.via[t] >= 0) {
						return false;
					}
					found = true;
					inserts.add(new Insert(tree.starts[k] +
							piece.raw.start[piece.tokens.raw[t]], "se_"));
				}
			}
		}
		return found;
	}

	// The fragment shader has the value alone to write, so its own out
	// variables, or gl_FragColor and gl_FragData, become plain ones; and
	// gl_FragCoord says the pixel that is asked, also in the text of a macro.
	private static void toOnePixel(ShaderTree tree, StringBuilder made,
			List<Insert> inserts, boolean old) {
		int color = tree.symbols.of("gl_FragColor", 0, 12);
		int data = tree.symbols.of("gl_FragData", 0, 11);
		int coord = tree.symbols.of("gl_FragCoord", 0, 12);
		for (int k = 0; k < tree.pieces.length; ++k) {
			var raw = tree.pieces[k].raw;
			var tokens = tree.pieces[k].tokens;
			var nodes = tree.pieces[k].nodes;
			int start = tree.starts[k];
			for (int r = 0; r < raw.size; ++r) {
				if (raw.symbol[r] == coord) {
					inserts.add(new Insert(start + raw.start[r], "("));
					inserts.add(new Insert(start + raw.end[r],
							" + se_pixel)"));
				} else if (old && (raw.symbol[r] == color ||
						raw.symbol[r] == data)) {
					// First, so that it is what stands right at the name.
					inserts.add(0, new Insert(start + raw.start[r], "se_"));
				}
			}
			for (int j = 0; j < nodes.size; ++j) {
				if (nodes.kind[j] != Nodes.QUALIFIERS || !has(tokens,
						nodes.first[j], nodes.end[j], Words.OUT) ||
						enclosing(nodes, j, Nodes.PARAMETER) >= 0) {
					continue;
				}
				for (int t = nodes.first[j]; t < nodes.end[j]; ++t) {
					int s = tokens.symbol[t];
					if (tokens.via[t] < 0 && s != Words.LOWP &&
							s != Words.MEDIUMP && s != Words.HIGHP) {
						int r = tokens.raw[t];
						for (int i = raw.start[r]; i < raw.end[r]; ++i) {
							made.setCharAt(start + i, ' ');
						}
					}
				}
			}
		}
	}

	private static boolean has(CompiledTokens tokens, int from, int to,
			int symbol) {
		for (int t = from; t < to; ++t) {
			if (tokens.symbol[t] == symbol) {
				return true;
			}
		}
		return false;
	}

	// The innermost node of kind that holds node j, or -1.
	private static int enclosing(Nodes nodes, int j, byte kind) {
		for (int i = j + 1; i < nodes.size; ++i) {
			if (nodes.first[i] <= nodes.first[j] &&
					nodes.end[i] >= nodes.end[j] && nodes.kind[i] == kind) {
				return i;
			}
		}
		return -1;
	}

	private static String declarations(boolean vertex) {
		var made = new StringBuilder(vertex
				? "flat out highp uvec4 se_bits; flat out highp uint se_kind;"
				: "layout(location = 0) out highp uvec4 se_bits; " +
						"layout(location = 1) out highp uint se_kind; " +
						"uniform highp vec4 se_pixel;");
		made.append(" bool se_is; void se_begin() " +
				"{ se_bits = uvec4(0u); se_kind = 0u; }");
		String[][] types = {
				{"float", "vec2", "vec3", "vec4"},
				{"int", "ivec2", "ivec3", "ivec4"},
				{"uint", "uvec2", "uvec3", "uvec4"},
				{"bool", "bvec2", "bvec3", "bvec4"}};
		for (int kind = 0; kind < types.length; ++kind) {
			for (int size = 1; size <= 4; ++size) {
				String value = kind == FLOAT ? "floatBitsToUint(v)"
						: size == 1 ? "uint(v)" : "uvec" + size + "(v)";
				String bits = size == 4 ? value : "uvec4(" + value +
						", 0u, 0u, 0u".substring(0, (4 - size) * 4) + ")";
				// A bool has no precision.
				made.append(kind == BOOL ? " bool se_probe("
								: " bool se_probe(highp ")
						.append(types[kind][size - 1])
						.append(" v) { se_bits = ").append(bits)
						.append("; se_kind = (se_kind & ~255u) + ")
						.append(256 + kind * 16 + size)
						.append("u; return true; }");
			}
		}
		// One line: the lines of the text keep their numbers but one.
		return made.append('\n').toString();
	}

	// The name in its piece, which starts at base of the text, and what is
	// put in beside it.
	private static final class Place {
		final List<Insert> inserts = new ArrayList<>();
		String expression;
		String probe;
		boolean global;
		boolean called;

		private final ShaderTree tree;
		private final Piece piece;
		private final RawTokens raw;
		private final CompiledTokens tokens;
		private final Nodes nodes;
		private final int base;
		private final boolean vertex;
		private final boolean old;
		// The compiled token of the name, and the symbol of the variable.
		private int name;
		private int variable;
		// Whether the expression around may give it another value.
		private boolean changed;
		private boolean refused;

		Place(ShaderTree tree, Piece piece, int base, boolean vertex,
				boolean old) {
			this.vertex = vertex;
			this.old = old;
			this.tree = tree;
			this.piece = piece;
			this.base = base;
			raw = piece.raw;
			tokens = piece.tokens;
			nodes = piece.nodes;
		}

		boolean find(int offset) {
			int r = ShaderTree.tokenAt(raw, offset);
			if (r < 0 || !ShaderTree.isName(raw, r) ||
					raw.is(r, RawTokens.DIRECTIVE) ||
					r + 1 < raw.size && raw.symbol[r + 1] == Words.LEFT_PAREN) {
				return false;
			}
			int from = r;
			while (from > 0 && raw.symbol[from - 1] == Words.DOT) {
				// Not behind a call or an index: it would be made again.
				if (from < 2 || !ShaderTree.isName(raw, from - 2)) {
					return false;
				}
				from -= 2;
			}
			var made = new StringBuilder();
			for (int i = from; i <= r; ++i) {
				made.append(tree.symbols.name(raw.symbol[i]));
			}
			expression = made.toString();
			probe = "se_probe(" + written(expression) + ")";
			variable = raw.symbol[from];
			name = 0;
			while (name < tokens.size && tokens.raw[name] != r &&
					tokens.via[name] != r) {
				++name;
			}
			return name < tokens.size && place(tokens.raw[name] != r) &&
					!refused;
		}

		// The name as toOnePixel() leaves it in the text around.
		private String written(String name) {
			if (!vertex && name.matches("gl_FragCoord\\b.*")) {
				return "(gl_FragCoord + se_pixel)" + name.substring(12);
			}
			return old && name.startsWith("gl_FragColor") ? "se_" + name
					: name;
		}

		// From the innermost node out, to the statement.
		private boolean place(boolean macro) {
			int j = 0;
			while (j < nodes.size && !holds(j)) {
				++j;
			}
			if (j == nodes.size) {
				return false;
			}
			byte kind = nodes.kind[j];
			if (kind != Nodes.NAME && kind != Nodes.MEMBER &&
					kind != Nodes.PARAMETER &&
					(kind != Nodes.DECLARATOR || nodes.first[j] != name) &&
					(!macro || kind < Nodes.CALL || kind > Nodes.LITERAL)) {
				return false;
			}
			int function = j;
			while (function < nodes.size && !(holds(function) &&
					nodes.kind[function] == Nodes.FUNCTION)) {
				++function;
			}
			global = function == nodes.size;
			called = global || reached(nameOf(piece, function),
					new HashSet<>());
			for (; j < nodes.size; ++j) {
				if (!holds(j)) {
					continue;
				}
				switch (nodes.kind[j]) {
					case Nodes.FIELD, Nodes.PROTOTYPE, Nodes.LABEL,
							Nodes.QUALIFIERS -> {
						return false;
					}
					case Nodes.ASSIGNMENT -> changed = true;
					case Nodes.UNARY -> changed |= counts(nodes.first[j]) ||
							counts(nodes.end[j] - 1);
					case Nodes.CALL -> changed |=
							writes(tokens.symbol[nodes.first[j]]);
					case Nodes.FUNCTION -> {
						// A parameter: as the body begins with it.
						int body = nodes.first[j - 1];
						behind(body, " " + probe + ";");
						return kind == Nodes.PARAMETER &&
								nodes.kind[j - 1] == Nodes.BLOCK;
					}
					case Nodes.DECLARATION -> {
						if (!global) {
							declaration(j);
						}
						return true;
					}
					case Nodes.EXPRESSION_STATEMENT -> {
						wrap(j, "", " " + probe + ";");
						return true;
					}
					case Nodes.JUMP, Nodes.SWITCH -> {
						wrap(j, probe + "; ", "");
						return !changed;
					}
					case Nodes.IF -> {
						int open = nodes.first[j] + 1;
						condition(open, close(open));
						return true;
					}
					case Nodes.LOOP -> {
						loop(j);
						return true;
					}
					default -> {
					}
				}
			}
			return false;
		}

		private boolean holds(int j) {
			return nodes.first[j] <= name && nodes.end[j] > name;
		}

		private boolean counts(int t) {
			return tokens.symbol[t] == Words.INCREMENT ||
					tokens.symbol[t] == Words.DECREMENT;
		}

		// Where in from to to the variable is declared: the declarator,
		// or -1.
		private int declared(int from, int to) {
			for (int c = 0; c < nodes.size; ++c) {
				if (nodes.kind[c] == Nodes.DECLARATOR &&
						nodes.first[c] >= from && nodes.end[c] <= to &&
						tokens.symbol[nodes.first[c]] == variable) {
					return c;
				}
			}
			return -1;
		}

		private void declaration(int j) {
			int c = declared(nodes.first[j], nodes.end[j]);
			if (c >= 0 && holds(c) && nodes.first[c] != name) {
				// "float a = a;" reads the a from before.
				before(nodes.first[j], probe + "; ");
			} else {
				behind(nodes.end[j] - 1, " " + probe + ";");
			}
		}

		private void loop(int j) {
			int first = nodes.first[j];
			int word = tokens.symbol[first];
			if (word == Words.DO) {
				int close = nodes.end[j] - 2;
				int open = close;
				for (int level = 1; level > 0 && open > first; ) {
					int s = tokens.symbol[--open];
					level += s == Words.RIGHT_PAREN ? 1
							: s == Words.LEFT_PAREN ? -1 : 0;
				}
				condition(open, close);
				return;
			}
			int close = close(first + 1);
			if (word != Words.FOR) {
				condition(first + 1, close);
				return;
			}
			int start = first + 2;
			while (tokens.symbol[start] != Words.SEMICOLON) {
				++start;
			}
			int until = start + 1;
			while (tokens.symbol[until] != Words.SEMICOLON) {
				++until;
			}
			int c = declared(first, start);
			if (c >= 0 ? !holds(c) || nodes.first[c] == name
					: name < start && changed) {
				// What the loop counts with: as each turn begins.
				before(close + 1, "{ " + probe + "; ");
				behind(nodes.end[j] - 1, " }");
			} else if (name < start) {
				wrap(j, probe + "; ", "");
			} else if (name < until) {
				condition(start, until);
			} else {
				before(close, ", " + probe);
			}
		}

		// The value once the condition between tokens open and close was
		// worked out, each time.
		private void condition(int open, int close) {
			behind(open, "se_is = (");
			before(close, "), " + probe + ", se_is");
		}

		// Braces round the statement, so that it stays one.
		private void wrap(int j, String before, String behind) {
			before(nodes.first[j], "{ " + before);
			behind(nodes.end[j] - 1, behind + " }");
		}

		// The parenthesis that closes the one of token open.
		private int close(int open) {
			int level = 1;
			int t = open;
			while (level > 0 && ++t < tokens.size - 1) {
				level += tokens.symbol[t] == Words.LEFT_PAREN ? 1
						: tokens.symbol[t] == Words.RIGHT_PAREN ? -1 : 0;
			}
			return t;
		}

		// In front of what token t is written as, which may be a macro
		// that begins with it.
		private void before(int t, String text) {
			int via = tokens.via[t];
			if (via >= 0 && t > 0 && tokens.via[t - 1] == via) {
				refused = true;
			} else {
				put(raw.start[via >= 0 ? via : tokens.raw[t]], text);
			}
		}

		private void behind(int t, String text) {
			if (tokens.via[t] >= 0) {
				refused = true;
			} else {
				put(raw.end[tokens.raw[t]], text);
			}
		}

		private void put(int at, String text) {
			inserts.add(new Insert(base + at, text));
		}

		// The symbol a function node names.
		private static int nameOf(Piece piece, int j) {
			int t = piece.nodes.first[j];
			while (t + 1 < piece.tokens.size &&
					piece.tokens.symbol[t + 1] != Words.LEFT_PAREN) {
				++t;
			}
			return piece.tokens.symbol[t];
		}

		// Whether main calls the function, also through others.
		private boolean reached(int function, Set<Integer> seen) {
			if (function == Words.MAIN) {
				return true;
			} else if (!seen.add(function)) {
				return false;
			}
			for (var other : tree.pieces) {
				for (int c = 0; c < other.nodes.size; ++c) {
					if (other.nodes.kind[c] != Nodes.CALL || other.tokens
							.symbol[other.nodes.first[c]] != function) {
						continue;
					}
					int by = enclosing(other.nodes, c, Nodes.FUNCTION);
					if (by < 0 || reached(nameOf(other, by), seen)) {
						return true;
					}
				}
			}
			return false;
		}

		// Whether a function of that name has an out parameter: neither word
		// stands in a body.
		private boolean writes(int function) {
			for (var other : tree.pieces) {
				var nodes = other.nodes;
				for (int c = 0; c < nodes.size; ++c) {
					if ((nodes.kind[c] == Nodes.FUNCTION ||
							nodes.kind[c] == Nodes.PROTOTYPE) &&
							nameOf(other, c) == function &&
							(has(other.tokens, nodes.first[c], nodes.end[c],
									Words.OUT) || has(other.tokens,
									nodes.first[c], nodes.end[c],
									Words.INOUT))) {
						return true;
					}
				}
			}
			return false;
		}
	}
}
