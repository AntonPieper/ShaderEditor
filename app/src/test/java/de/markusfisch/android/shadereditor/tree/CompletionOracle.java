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

	public static void main(String[] args) throws Exception {
		CompletionOracle oracle = new CompletionOracle();
		oracle.run(ConstantOracle.texts(args), true);
		for (Map.Entry<String, Integer> total : oracle.totals.entrySet()) {
			System.out.println(total.getValue() + "\t" + total.getKey());
			for (String sample : oracle.samples.get(total.getKey())) {
				System.out.println("\t\t" + sample);
			}
		}
	}

	/** With today, also what the reader before the tree offers. */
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
		whole.declarations((name, from, to, function) -> anywhere.add(name));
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
		tree.declarations((name, from, to, function) -> {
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
