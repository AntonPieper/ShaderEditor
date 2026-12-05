package de.markusfisch.android.shadereditor.tree;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import de.markusfisch.android.shadereditor.syntax.GlslCompletion;
import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.syntax.LineCompletionTest;
import de.markusfisch.android.shadereditor.syntax.Syntax;

/**
 * Word completion against the text: at a place where a name is used,
 * cut to its first two letters, the name that stood there is what
 * the compiler takes there, so completion must offer it. A place is
 * a value, a call, a type or a macro expanded there, written as one
 * name in a text the tree reads without error, that the text itself
 * declares; at most 40 places per text, spread evenly. What is
 * offered is what the strip of each editor offers there: the old
 * editor's ({@link GlslCompletion#atOffset}), and the new editor's
 * from the line ({@link GlslCompletion#atColumn}), which offers at
 * most {@link GlslCompletion#MAX_WORDS} words.
 *
 * {@link CompletionOracleTest} runs it over the cases of
 * {@link MeaningOracle}; tools/tree/complete.sh over the files given
 * too, and prints the totals, with the names the reader before the
 * tree offered there that the tree does not (the owner's answer 4a).
 */
public final class CompletionOracle {
	/** Counts by what, and up to five places of each. */
	final Map<String, Integer> totals = new TreeMap<>();
	final Map<String, List<String>> samples = new TreeMap<>();
	/** The places where the name is not offered. */
	final List<String> missed = new ArrayList<>();
	/** Every member place, offered or missed. */
	final List<String> places = new ArrayList<>();

	public static void main(String[] args) throws Exception {
		CompletionOracle oracle = new CompletionOracle();
		List<MeaningOracle.Case> texts = ConstantOracle.texts(args);
		oracle.run(texts, true);
		oracle.members(texts);
		for (Map.Entry<String, Integer> total : oracle.totals.entrySet()) {
			System.out.println(total.getValue() + "\t" + total.getKey());
			for (String sample : oracle.samples.get(total.getKey())) {
				System.out.println("\t\t" + sample);
			}
		}
		if (System.getProperty("places") != null) {
			oracle.places.forEach(System.out::println);
		}
	}

	/**
	 * Members and argument types (stage 4, PR 3), over cases the tree
	 * reads without error:
	 * - at every place where a member is written as a name, cut to its
	 *   first two letters (to none of one letter), the new editor's
	 *   strip offers it ({@link GlslCompletion#atColumn}), counted by
	 *   what the value before the "." is of;
	 * - at every call of a function the text declares, the types the
	 *   strip's argument types give ({@link GlslCompletion#argumentTypes})
	 *   for the arguments, with the caret before its ")", against the
	 *   parameters' types of the outline (GlslKnowledge), of the form
	 *   with as many parameters.
	 */
	void members(List<MeaningOracle.Case> cases) {
		for (MeaningOracle.Case c : cases) {
			ShaderTree tree = ShaderTree.read(c.text());
			if (tree.isBroken()) {
				continue;
			}
			count("member texts", null);
			Meanings meanings = Meanings.of(Arrays.asList(tree.pieces));
			for (int k = 0; k < tree.pieces.length; ++k) {
				Piece piece = tree.pieces[k];
				for (int j = 0; j < piece.nodes.size; ++j) {
					byte kind = piece.nodes.kind[j];
					int last = piece.nodes.end[j] - 1;
					if (kind == Nodes.MEMBER && last >= 0) {
						member(c, tree, k, last, meanings.declared[k][last]);
					} else if (kind == Nodes.CALL) {
						call(c, tree, k, j, meanings.declared[k][piece.nodes.first[j]]);
					}
				}
			}
		}
	}

	private void member(MeaningOracle.Case c, ShaderTree tree, int k, int t,
			Meanings.Declared d) {
		Piece piece = tree.pieces[k];
		int r = piece.tokens.raw[t];
		// The "." written right before it: one in a macro's text has
		// the strip behind no "." where the member is written.
		int dot = t > 0 ? piece.tokens.raw[t - 1] : -1;
		if (r < 0 || piece.raw.kind[r] != RawTokens.NAME ||
				piece.raw.is(r, RawTokens.DIRECTIVE) || dot < 0 ||
				piece.raw.symbol[dot] != Words.DOT) {
			return;
		}
		String text = c.text();
		int start = tree.starts[k] + piece.raw.start[r];
		int end = tree.starts[k] + piece.raw.end[r];
		String word = text.substring(start, end);
		if (word.length() != end - start || word.equals("length")) {
			return;
		}
		int caret = start + Math.min(2, word.length() - 1);
		String cut = text.substring(0, caret) + text.substring(end);
		String what = d == null || d == Meanings.LANGUAGE ? "of a type of the language"
				: d.piece != null ? "a field of a struct"
				: "of a type the text does not say";
		String where = c.name().replaceAll(".*/", "") + ":" +
				text.substring(0, start).split("\n", -1).length + "@" + word;
		List<String> words = LineCompletionTest.strip(cut, caret,
				GlslSyntax.INSTANCE.names(cut, Syntax.Names.NONE),
				Syntax.CURRENT, List.of(), Knowledge.Scope.NONE);
		places.add((words.contains(word) ? "offered\t" : "missed\t") + where);
		if (words.contains(word)) {
			count("members: offered, " + what, null);
		} else {
			count("members: missed, " + what, where);
			missed.add("member " + c.name() + ":" + where);
		}
	}

	private void call(MeaningOracle.Case c, ShaderTree tree, int k, int j,
			Meanings.Declared d) {
		Piece piece = tree.pieces[k];
		int callee = piece.nodes.first[j];
		int close = piece.nodes.end[j] - 1;
		int r = piece.tokens.raw[callee];
		// A call the text's function may not take means the language's
		// function of the name (GLSL ES 1.00): not one to judge here.
		if (d == null || d.kind != Meanings.Declared.FUNCTION && d.heads == null ||
				d.orLanguage ||
				r < 0 || piece.tokens.via[callee] >= 0 || close <= callee ||
				piece.tokens.raw[close] < 0 ||
				piece.tokens.symbol[close] != Words.RIGHT_PAREN) {
			return;
		}
		String text = c.text();
		String name = piece.spelling(callee);
		int callAt = tree.starts[k] + piece.raw.start[r];
		int caret = tree.starts[k] + piece.raw.start[piece.tokens.raw[close]];
		List<String> types = GlslCompletion.argumentTypes(callAt, caret,
				GlslSyntax.INSTANCE.names(text, Syntax.Names.NONE),
				Syntax.CURRENT, Knowledge.Scope.NONE);
		String where = c.name().replaceAll(".*/", "") + ":" +
				text.substring(0, callAt).split("\n", -1).length + "@" + name;
		List<List<String>> forms = new ArrayList<>();
		// That reader spells a type a macro writes as the macro.
		Map<String, String> macros = tree.oneWordMacros();
		for (Knowledge.Symbol symbol : GlslKnowledge.of(text).symbols()) {
			if (symbol.kind() == Knowledge.Kind.FUNCTION &&
					symbol.name().equals(name) &&
					symbol.parts().size() == types.size()) {
				List<String> parameters = new ArrayList<>();
				for (Knowledge.Symbol part : symbol.parts()) {
					String type = part.type() == null ? null
							: part.type().replaceAll("\\[[^\\]]*\\]", "[]");
					for (int i = 0; i < 4 && type != null; ++i) {
						String word = type.replace("[]", "");
						type = macros.containsKey(word) ? type.replace(word,
								macros.get(word)) : type;
					}
					parameters.add(type);
				}
				forms.add(parameters);
			}
		}
		if (forms.isEmpty()) {
			count("calls: no form with as many parameters", where + " " + types);
			return;
		}
		count("calls", null);
		for (int i = 0; i < types.size(); ++i) {
			boolean same = false;
			boolean told = false;
			for (List<String> form : forms) {
				same |= types.get(i) != null && types.get(i).equals(form.get(i));
				told |= form.get(i) != null;
			}
			if (!told) {
				count("arguments: the outline tells no type (a parameter without a name)",
						where + " " + i);
			} else if (same) {
				count("arguments: the parameter's type", null);
			} else if (types.get(i) == null) {
				count("arguments: not told", where + " " + i + " " + forms);
				missed.add("argument not told " + c.name() + ":" + where + " " + i);
			} else {
				count("arguments: another type", where + " " + i + " " +
						types.get(i) + " " + forms);
				missed.add("argument " + c.name() + ":" + where + " " + i);
			}
		}
	}

	/** With today, also what the outline declares that is not offered. */
	void run(List<MeaningOracle.Case> cases, boolean today) {
		for (MeaningOracle.Case c : cases) {
			ShaderTree tree = ShaderTree.read(c.text());
			if (tree.isBroken()) {
				continue;
			}
			count("texts", null);
			List<int[]> places = places(tree);
			int step = Math.max(1, places.size() / 40);
			for (int i = 0; i < places.size(); i += step) {
				judge(c, places.get(i), today);
			}
		}
	}

	private void judge(MeaningOracle.Case c, int[] place, boolean today) {
		String text = c.text();
		int start = place[0];
		String word = text.substring(start, place[1]);
		String prefix = word.substring(0, Math.min(2, word.length() - 1));
		String cut = text.substring(0, start + prefix.length()) +
				text.substring(place[1]);
		int caret = start + prefix.length();
		Syntax.Names reading = GlslSyntax.INSTANCE.names(cut,
				Syntax.Names.NONE);
		String where = c.name().replaceAll(".*/", "") + ":" +
				text.substring(0, start).split("\n", -1).length + "@" + word;
		count("places", null);
		judge("old editor", GlslCompletion.atOffset(GlslSyntax.lex(cut), cut,
				caret, reading, List.of()).words(), word, place, where, c);
		judge("new editor", LineCompletionTest.strip(cut, caret, reading,
				Syntax.CURRENT, List.of()), word, place, where,
				c);
		if (!today) {
			return;
		}
		Set<String> offered = visible(ShaderTree.read(cut), prefix, start);
		Set<String> off = new HashSet<>();
		Set<String> anywhere = new HashSet<>();
		ShaderTree whole = ShaderTree.read(cut);
		whole.declarations((name, at, from, to, function, type) -> anywhere.add(name));
		for (Piece piece : whole.pieces) {
			for (int r = 0; r < piece.raw.size; ++r) {
				if (piece.raw.is(r, RawTokens.OFF)) {
					off.add(piece.symbols.name(piece.raw.symbol[r]));
				}
			}
		}
		for (Knowledge.Symbol symbol : GlslKnowledge.of(cut).symbols()) {
			String name = symbol.name();
			if (name.startsWith(prefix) && !offered.contains(name) &&
					symbol.start() != start) {
				count(anywhere.contains(name)
						? "dropped (4a): declared below the caret or out of scope"
						: off.contains(name)
						? "dropped (4a): declared only in an arm that is off"
						: "dropped: other", where + " " + name);
			}
		}
	}

	private void judge(String editor, List<String> words, String word,
			int[] place, String where, MeaningOracle.Case c) {
		if (words.contains(word)) {
			count(editor + ": offered, " + (place[2] == 1
					? "a local or a parameter" : "declared at the top"), null);
		} else {
			count(editor + ": missed", where + " " + words.size() + " words");
			missed.add(editor + " " + c.name() + ":" + where);
		}
	}

	/** The names that start with prefix the compiler sees at offset. */
	static Set<String> visible(ShaderTree tree, String prefix, int offset) {
		Set<String> names = new HashSet<>();
		tree.declarations((name, at, from, to, function, type) -> {
			if (name.startsWith(prefix) && from <= offset && offset < to) {
				names.add(name);
			}
		});
		return names;
	}

	// Where a name the text declares is used: start, end, and 1 for a
	// local or a parameter.
	private static List<int[]> places(ShaderTree tree) {
		List<int[]> places = new ArrayList<>();
		Meanings meanings = Meanings.of(Arrays.asList(tree.pieces));
		Set<String> macros = new HashSet<>();
		for (Piece piece : tree.pieces) {
			for (Macro macro : piece.definitions) {
				if (macro.isDefined()) {
					macros.add(piece.symbols.name(macro.name()));
				}
			}
		}
		for (int k = 0; k < tree.pieces.length; ++k) {
			Piece piece = tree.pieces[k];
			int base = tree.starts[k];
			boolean[] compiled = new boolean[piece.raw.size];
			for (int i = 0; i < piece.tokens.size; ++i) {
				if (piece.tokens.raw[i] >= 0) {
					compiled[piece.tokens.raw[i]] = true;
				}
			}
			for (int i = 0; i < piece.names.size; ++i) {
				byte step = piece.names.step[i];
				int a = piece.names.a[i];
				if (step != Names.VALUE && step != Names.CALL &&
						step != Names.TYPE) {
					continue;
				}
				int r = piece.tokens.raw[a];
				Meanings.Declared d = meanings.declared[k][a];
				if (r < 0 || piece.tokens.via[a] >= 0 || d == null ||
						d == Meanings.LANGUAGE ||
						piece.raw.is(r, RawTokens.DIRECTIVE)) {
					continue;
				}
				d = d.heads != null && !d.heads.isEmpty() ? d.heads.get(0) : d;
				if (d.piece != null) {
					add(places, base, piece, r, d.kind ==
							Meanings.Declared.VARIABLE && !d.global ? 1 : 0);
				}
			}
			// Macros expanded where they are written.
			for (int r = 0; r < piece.raw.size; ++r) {
				if (piece.raw.kind[r] == RawTokens.NAME && !compiled[r] &&
						!piece.raw.is(r, RawTokens.DIRECTIVE) &&
						!piece.raw.is(r, RawTokens.OFF) &&
						macros.contains(piece.symbols.name(piece.raw.symbol[r]))) {
					add(places, base, piece, r, 0);
				}
			}
		}
		places.sort((x, y) -> Integer.compare(x[0], y[0]));
		return places;
	}

	// Of a name of two letters or more, written as one name.
	private static void add(List<int[]> places, int base, Piece piece, int r,
			int local) {
		String name = piece.symbols.name(piece.raw.symbol[r]);
		int start = base + piece.raw.start[r];
		int end = base + piece.raw.end[r];
		if (name.length() >= 2 && end - start == name.length() &&
				piece.raw.kind[r] == RawTokens.NAME) {
			places.add(new int[]{start, end, local});
		}
	}

	private void count(String what, String sample) {
		totals.merge(what, 1, Integer::sum);
		List<String> list = samples.computeIfAbsent(what, w -> new ArrayList<>());
		if (sample != null && list.size() < 5) {
			list.add(sample);
		}
	}
}
