package de.markusfisch.android.shadereditor.tree;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

// The names a program declares and never names again. A name the compiler
// sees counts for the declaration it means (Meanings); any other, in an
// arm that is off, a macro's text, a directive or an argument a macro drops,
// and every call, counts for all declarations spelled like it.
final class UnusedNames {
	private UnusedNames() {
	}

	// starts: where each piece starts in the text.
	static List<ShaderTree.Unused> of(Piece[] pieces, int[] starts,
			Meanings means) {
		Set<Meanings.Declared> used = Collections.newSetFromMap(
				new IdentityHashMap<>());
		// By symbol: used whatever it means, and named at all.
		var spelled = new BitSet();
		var named = new BitSet();
		for (int k = 0; k < pieces.length; ++k) {
			Piece piece = pieces[k];
			CompiledTokens tokens = piece.tokens;
			RawTokens raw = piece.raw;
			var compiled = new BitSet();
			for (int i = 0; i < tokens.size; ++i) {
				if (tokens.raw[i] >= 0) {
					compiled.set(tokens.raw[i]);
				}
				var meant = means.declared[k][i];
				if (meant != null && (meant.piece == piece && meant.token == i ||
						// As ".x" of a vector.
						meant == Meanings.LANGUAGE && i > 0 &&
								tokens.symbol[i - 1] == Words.DOT)) {
					continue;
				}
				named.set(tokens.symbol[i]);
				if (meant == null || meant.piece == null ||
						meant.kind == Meanings.Declared.FUNCTION ||
						means.guess[k] != null && means.guess[k][i]) {
					spelled.set(tokens.symbol[i]);
				} else {
					used.add(meant);
				}
			}
			for (Macro macro : piece.definitions) {
				if (macro.bodyAt() >= 0) {
					compiled.set(macro.nameAt());
				}
			}
			for (int r = 0; r < raw.size; ++r) {
				if (ShaderTree.isName(raw, r) && (!compiled.get(r) ||
						raw.is(r, RawTokens.UNDECIDED))) {
					spelled.set(raw.symbol[r]);
				}
			}
			// "struct S { ... } s;" uses S.
			Names names = piece.names;
			for (int s = 0; s < names.size; ++s) {
				int type = names.step[s] == Names.VARIABLE ||
						names.step[s] == Names.FUNCTION ? names.b[s] : -1;
				if (type >= 0 && names.step[type] == Names.STRUCT &&
						names.a[type] >= 0) {
					used.add(means.declared[k][names.a[type]]);
				}
			}
		}
		named.or(spelled);
		var unused = new ArrayList<ShaderTree.Unused>();
		for (int k = 0; k < pieces.length; ++k) {
			Piece piece = pieces[k];
			for (Macro macro : piece.definitions) {
				if (macro.bodyAt() >= 0 && !spelled.get(macro.name()) &&
						macro.name() != Words.FTIME_PERIOD) {
					add(piece, macro.nameAt(), ShaderTree.Unused.Kind.DEFINE,
							named, starts[k], unused);
				}
			}
			Names names = piece.names;
			int[] items = null;
			for (int s = 0; s < names.size; ++s) {
				int token = names.a[s];
				if (names.step[s] != Names.VARIABLE &&
						names.step[s] != Names.FUNCTION &&
						names.step[s] != Names.STRUCT || token < 0 ||
						// Out of a macro's text, or handed to one.
						piece.tokens.via[token] >= 0 ||
						spelled.get(piece.tokens.symbol[token]) ||
						used.contains(means.declared[k][token])) {
					continue;
				}
				items = items != null ? items : items(piece);
				var kind = kind(piece, means.declared[k][token], items[token]);
				if (kind != null) {
					add(piece, piece.tokens.raw[token], kind, named, starts[k],
							unused);
				}
			}
		}
		return unused;
	}

	private static void add(Piece piece, int raw, ShaderTree.Unused.Kind kind,
			BitSet named, int start, List<ShaderTree.Unused> unused) {
		int symbol = piece.raw.symbol[raw];
		unused.add(new ShaderTree.Unused(piece.symbols.name(symbol), kind,
				named.get(symbol), start + piece.raw.start[raw],
				start + piece.raw.end[raw]));
	}

	// For each token of piece the innermost node of those that declare, or
	// -1. A parent comes behind its children, and few lie in each other.
	private static int[] items(Piece piece) {
		Nodes nodes = piece.nodes;
		var items = new int[piece.tokens.size];
		Arrays.fill(items, -1);
		for (int n = nodes.size; n-- > 0; ) {
			switch (nodes.kind[n]) {
				case Nodes.FUNCTION, Nodes.PROTOTYPE, Nodes.DECLARATION,
						Nodes.PARAMETER ->
						Arrays.fill(items, nodes.first[n], nodes.end[n], n);
				case Nodes.STRUCT -> {
					// A block; the struct of a declaration is part of that.
					if (items[nodes.first[n]] < 0) {
						Arrays.fill(items, nodes.first[n], nodes.end[n], n);
					}
				}
				default -> {
				}
			}
		}
		return items;
	}

	// Null for what is never told: what the engine calls or reads (main, an
	// out), and what is only the form others call a function in (a
	// prototype, a parameter). item is the node that declares it, or -1.
	private static ShaderTree.Unused.Kind kind(Piece piece,
			Meanings.Declared declared, int item) {
		int token = declared.token;
		Nodes nodes = piece.nodes;
		if (item >= 0 && (nodes.kind[item] == Nodes.PROTOTYPE ||
				nodes.kind[item] == Nodes.PARAMETER)) {
			return null;
		}
		if (declared.kind == Meanings.Declared.STRUCT) {
			return ShaderTree.Unused.Kind.STRUCT;
		} else if (declared.kind == Meanings.Declared.FUNCTION) {
			int symbol = piece.tokens.symbol[token];
			return symbol == Words.MAIN || symbol == Words.MAIN_IMAGE ? null
					: ShaderTree.Unused.Kind.FUNCTION;
		} else if (!declared.global) {
			return ShaderTree.Unused.Kind.LOCAL;
		}
		for (int i = item >= 0 ? nodes.first[item] : token; i < token; ++i) {
			switch (piece.spelling(i)) {
				case "uniform":
					return ShaderTree.Unused.Kind.UNIFORM;
				case "in":
				case "varying":
					return ShaderTree.Unused.Kind.INPUT;
				case "out":
					return null;
				default:
					break;
			}
		}
		return ShaderTree.Unused.Kind.GLOBAL;
	}
}
