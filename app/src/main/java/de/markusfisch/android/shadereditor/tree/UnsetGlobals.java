package de.markusfisch.android.shadereditor.tree;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;

// The globals a program reads, in code main comes to, that nothing gives a
// value: GLSL ES leaves open what they hold. Only of numbers and booleans
// and their vectors and matrices, without a qualifier but a precision, an
// initializer or brackets, that no place assigns or hands to an out or inout
// parameter. Macros are expanded and locals resolved already (Meanings).
final class UnsetGlobals {
	private static final Set<String> NUMBERS = new HashSet<>(Arrays.asList(
			("float int uint bool vec2 vec3 vec4 ivec2 ivec3 ivec4 uvec2 " +
			"uvec3 uvec4 bvec2 bvec3 bvec4 mat2 mat3 mat4 mat2x2 mat2x3 " +
			"mat2x4 mat3x2 mat3x3 mat3x4 mat4x2 mat4x3 mat4x4").split(" ")));
	// The language's functions that write an argument.
	private static final Set<String> WRITERS = new HashSet<>(Arrays.asList(
			"modf frexp uaddCarry usubBorrow umulExtended imulExtended"
					.split(" ")));

	private static final class Global {
		final ShaderTree.Unset unset;
		boolean read;
		boolean written;

		Global(ShaderTree.Unset unset) {
			this.unset = unset;
		}
	}

	private UnsetGlobals() {
	}

	// starts: where each piece starts in the text.
	static List<ShaderTree.Unset> of(Piece[] pieces, int[] starts) {
		var globals = new LinkedHashMap<Meanings.Declared, Global>();
		Meanings means = null;
		for (int k = 0; k < pieces.length; ++k) {
			Piece piece = pieces[k];
			int[] items = piece.items;
			for (int i = 0; i < items.length; i += 3) {
				int type = items[i + 1];
				while (type < items[i + 2] && isPrecision(piece.tokens.symbol[type])) {
					++type;
				}
				if (items[i] != Nodes.DECLARATION || type >= items[i + 2] ||
						!NUMBERS.contains(piece.spelling(type)) ||
						// An array, as in "float[2] a".
						symbol(piece.tokens, type + 1) == Words.LEFT_BRACKET) {
					continue;
				}
				Nodes nodes = piece.nodes;
				for (int n = 0; n < nodes.size; ++n) {
					int name = nodes.first[n];
					if (nodes.kind[n] != Nodes.DECLARATOR || name <= type ||
							name + 1 >= items[i + 2] || nodes.end[n] != name + 1) {
						continue;
					}
					int next = piece.tokens.symbol[name + 1];
					if (next != Words.COMMA && next != Words.SEMICOLON) {
						continue;
					}
					means = means != null ? means : Meanings.of(Arrays.asList(pieces));
					var declared = means.declared[k][name];
					if (declared != null && declared.global) {
						int via = piece.tokens.via[name];
						int raw = via >= 0 ? via : piece.tokens.raw[name];
						globals.put(declared, new Global(new ShaderTree.Unset(
								piece.spelling(name), zero(piece.spelling(type)),
								starts[k] + piece.raw.start[raw])));
					}
				}
			}
		}
		if (means == null) {
			return List.of();
		}
		var outs = outParameters(pieces);
		BitSet[] never = neverRun(pieces, means, null);
		for (int k = 0; k < pieces.length; ++k) {
			Piece piece = pieces[k];
			for (int i = 0; i < piece.tokens.size; ++i) {
				var declared = means.declared[k][i];
				var global = declared != null ? globals.get(declared) : null;
				// Its own declaration is no use of it.
				if (global == null || declared.piece == piece && declared.token == i) {
					continue;
				}
				if (writes(piece, i, outs)) {
					global.written = true;
				} else if (!never[k].get(i)) {
					global.read = true;
				}
			}
		}
		var unset = new ArrayList<ShaderTree.Unset>();
		for (var global : globals.values()) {
			if (global.read && !global.written) {
				unset.add(global.unset);
			}
		}
		return unset;
	}

	// The locals and globals of those types without a value, also in the
	// first part of a for, not in its others nor in a parameter list. One
	// out of a macro is left: its text may stand for more than that.
	static List<ShaderTree.Unset> plain(Piece[] pieces, int[] starts) {
		var plain = new ArrayList<ShaderTree.Unset>();
		for (int k = 0; k < pieces.length; ++k) {
			Piece piece = pieces[k];
			CompiledTokens tokens = piece.tokens;
			Names names = piece.names;
			for (int s = 0, q = 0, depth = 0; s < names.size; ++s) {
				int type = -2 - names.b[s];
				int name = names.a[s];
				if (names.step[s] != Names.VARIABLE || type < 0) {
					continue;
				}
				for (; q < type; ++q) {
					depth += tokens.symbol[q] == Words.LEFT_PAREN ? 1
							: tokens.symbol[q] == Words.RIGHT_PAREN ? -1 : 0;
				}
				int to = type - 1;
				while (isPrecision(symbol(tokens, to))) {
					--to;
				}
				int before = Math.max(0, symbol(tokens, to));
				int next = symbol(tokens, name + 1);
				if (NUMBERS.contains(piece.spelling(type)) && tokens.via[name] < 0 &&
						symbol(tokens, type + 1) != Words.LEFT_BRACKET &&
						(next == Words.COMMA || next == Words.SEMICOLON) &&
						(Words.cls(before, 300) & Words.QUALIFIER) == 0 &&
						(depth == 0 || depth == 1 && before == Words.LEFT_PAREN &&
								symbol(tokens, to - 1) == Words.FOR)) {
					plain.add(new ShaderTree.Unset(piece.spelling(name),
							zero(piece.spelling(type)), starts[k] +
							piece.raw.end[tokens.raw[name]]));
				}
			}
		}
		return plain;
	}

	// For each piece, its tokens in functions that main never calls, as
	// those of a library that is included but not used, or of an overload
	// no call is sure to mean. off: for each piece, those a caller knows no
	// run comes to, or null.
	static BitSet[] neverRun(Piece[] pieces, Meanings means, BitSet[] off) {
		var never = new BitSet[pieces.length];
		// By head: piece, first and end token of its body.
		var bodies = new HashMap<Meanings.Declared, int[]>();
		var called = new ArrayList<int[]>();
		for (int k = 0; k < pieces.length; ++k) {
			Piece piece = pieces[k];
			never[k] = new BitSet();
			Names names = piece.names;
			Nodes nodes = piece.nodes;
			// Functions do not nest: their nodes and the steps of their
			// names follow each other.
			for (int n = 0, s = 0; n < nodes.size; ++n) {
				if (nodes.kind[n] != Nodes.FUNCTION) {
					continue;
				}
				while (s < names.size && (names.step[s] != Names.FUNCTION ||
						names.a[s] < nodes.first[n])) {
					++s;
				}
				if (s == names.size) {
					break;
				}
				int name = names.a[s];
				int[] body = {k, nodes.first[n], nodes.end[n]};
				if ("main".equals(piece.spelling(name))) {
					called.add(body);
				} else {
					bodies.put(means.declared[k][name], body);
				}
				never[k].set(nodes.first[n], nodes.end[n]);
			}
		}
		while (!called.isEmpty()) {
			int[] body = called.remove(called.size() - 1);
			never[body[0]].clear(body[1], body[2]);
			if (off != null) {
				never[body[0]].or(off[body[0]]);
			}
			for (int q = body[1]; q < body[2]; ++q) {
				var meant = means.declared[body[0]][q];
				// Several heads where the count does not tell which is
				// meant, which is doubt: none is come to.
				if (never[body[0]].get(q) || meant == null ||
						meant.kind != Meanings.Declared.FUNCTION || meant.heads != null) {
					continue;
				}
				int[] next = bodies.remove(meant.definition != null
						? meant.definition : meant);
				if (next != null) {
					called.add(next);
				}
			}
		}
		return never;
	}

	// Words a value in parentheses may follow.
	private static boolean isBeforeValue(int symbol) {
		return symbol == Words.ELSE || symbol == Words.DO ||
				symbol == Words.RETURN;
	}

	private static boolean isPrecision(int symbol) {
		return symbol == Words.LOWP || symbol == Words.MEDIUMP ||
				symbol == Words.HIGHP;
	}

	private static String zero(String type) {
		switch (type) {
			case "float":
				return "0.0";
			case "int":
				return "0";
			case "uint":
				return "0u";
			case "bool":
				return "false";
			default:
				return type + (type.startsWith("b") ? "(false)" : "(0)");
		}
	}

	// "name:index" of every parameter that any head of name writes.
	static Set<String> outParameters(Piece[] pieces) {
		var outs = new HashSet<String>();
		for (Piece piece : pieces) {
			Names names = piece.names;
			for (int s = 0; s < names.size; ++s) {
				if (names.step[s] != Names.FUNCTION) {
					continue;
				}
				int depth = 0;
				int index = 0;
				for (int q = names.a[s] + 1; q < piece.tokens.size; ++q) {
					int symbol = piece.tokens.symbol[q];
					if (symbol == Words.LEFT_PAREN) {
						++depth;
					} else if (symbol == Words.RIGHT_PAREN) {
						if (--depth == 0) {
							break;
						}
					} else if (symbol == Words.COMMA && depth == 1) {
						++index;
					} else if ("out".equals(piece.spelling(q)) ||
							"inout".equals(piece.spelling(q))) {
						outs.add(piece.spelling(names.a[s]) + ":" + index);
					}
				}
			}
		}
		return outs;
	}

	// Whether the use at token i may give the variable a value.
	static boolean writes(Piece piece, int i, Set<String> outs) {
		CompiledTokens tokens = piece.tokens;
		// From the name to all of the place: fields, elements, parentheses.
		int from = i;
		int end = i + 1;
		while (true) {
			if (symbol(tokens, end) == Words.DOT) {
				end += 2;
			} else if (symbol(tokens, end) == Words.LEFT_BRACKET) {
				for (int depth = 0; end < tokens.size; ) {
					int symbol = tokens.symbol[end++];
					depth += symbol == Words.LEFT_BRACKET ? 1
							: symbol == Words.RIGHT_BRACKET ? -1 : 0;
					if (depth == 0) {
						break;
					}
				}
			} else if (symbol(tokens, end) == Words.RIGHT_PAREN &&
					symbol(tokens, from - 1) == Words.LEFT_PAREN &&
					// Not those of a call, of "if" and the like.
					(from < 2 || tokens.kind[from - 2] != RawTokens.NAME ||
							isBeforeValue(tokens.symbol[from - 2]))) {
				--from;
				++end;
			} else {
				break;
			}
		}
		int before = symbol(tokens, from - 1);
		int after = symbol(tokens, end);
		if (Words.assigns(after) || after == Words.INCREMENT ||
				after == Words.DECREMENT || before == Words.INCREMENT ||
				before == Words.DECREMENT) {
			return true;
		}
		if (before != Words.LEFT_PAREN && before != Words.COMMA ||
				after != Words.RIGHT_PAREN && after != Words.COMMA) {
			return false;
		}
		// A whole argument: of which function, and which one.
		int index = 0;
		int depth = 0;
		for (int q = from - 1; q > 0; --q) {
			int symbol = tokens.symbol[q];
			if (symbol == Words.RIGHT_PAREN || symbol == Words.RIGHT_BRACKET) {
				++depth;
			} else if (symbol == Words.LEFT_PAREN ||
					symbol == Words.LEFT_BRACKET) {
				if (depth-- == 0) {
					String called = piece.spelling(q - 1);
					return outs.contains(called + ":" + index) ||
							WRITERS.contains(called) || called.startsWith("atomic");
				}
			} else if (symbol == Words.COMMA && depth == 0) {
				++index;
			}
		}
		return false;
	}

	static int symbol(CompiledTokens tokens, int i) {
		return i >= 0 && i < tokens.size ? tokens.symbol[i] : -1;
	}
}
