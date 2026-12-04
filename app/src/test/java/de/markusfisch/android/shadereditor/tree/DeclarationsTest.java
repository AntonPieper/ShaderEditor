package de.markusfisch.android.shadereditor.tree;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

/**
 * {@link ShaderTree#declarations} answers what the compiler sees at a
 * place as a walk of the steps the parser wrote, up to the step of
 * the name at that place, does: the scopes it has opened and not
 * closed, and the macros the #define and #undef lines before it left.
 */
public class DeclarationsTest {
	@Test
	public void answersWhatTheWalkOfTheStepsAnswers() {
		Random random = new Random(4);
		List<String> texts = TreeTexts.own();
		int places = 0;
		for (int round = 0; round < 400; ++round) {
			String text = round < texts.size() ? texts.get(round)
					: texts.get(random.nextInt(texts.size()));
			for (int i = round < texts.size() ? 0 : random.nextInt(4); i-- > 0; ) {
				text = TreeTexts.damaged(text, random);
			}
			if (round % 5 == 4) {
				text = TreeTexts.soup(random, 60);
			}
			ShaderTree tree = ShaderTree.read(text);
			List<Integer> names = new ArrayList<>();
			for (int k = 0; k < tree.pieces.length; ++k) {
				RawTokens raw = tree.pieces[k].raw;
				for (int r = 0; r < raw.size; ++r) {
					if (raw.kind[r] == RawTokens.NAME) {
						names.add(tree.starts[k] + raw.start[r]);
					}
				}
			}
			int step = Math.max(1, names.size() / 60);
			for (int i = 0; i < names.size(); i += step, ++places) {
				int at = names.get(i);
				assertEquals("at " + at + " of:\n" + text, walk(tree, at),
						CompletionOracle.visible(tree, "", at));
			}
		}
		assertTrue("places: " + places, places > 10000);
	}

	// The names a walk of the steps of tree sees before the name at.
	private static Set<String> walk(ShaderTree tree, int at) {
		List<List<String>> scopes = new ArrayList<>();
		scopes.add(new ArrayList<>());
		List<Integer> fields = new ArrayList<>();
		Map<String, Boolean> macros = new HashMap<>();
		walk:
		for (int k = 0; k < tree.pieces.length; ++k) {
			Piece p = tree.pieces[k];
			int base = tree.starts[k];
			for (Macro d : p.definitions) {
				if (base + p.raw.start[d.nameAt] < at &&
						(d.isDefined() || !d.guess)) {
					macros.put(p.symbols.name(d.name), d.isDefined());
				}
			}
			if (base > at) {
				break;
			}
			// The first compiled token at or behind the place.
			int caret = Integer.MAX_VALUE;
			for (int i = 0; i < p.tokens.size; ++i) {
				int r = p.tokens.raw[i] >= 0 ? p.tokens.raw[i] : p.tokens.via[i];
				if (r >= 0 && base + p.raw.start[r] >= at) {
					caret = i;
					break;
				}
			}
			for (int i = 0; i < p.names.size; ++i) {
				byte step = p.names.step[i];
				int a = p.names.a[i];
				int b = p.names.b[i];
				if (step == Names.OPEN || step == Names.CLOSE) {
					if (step == Names.OPEN ? b > caret : b >= caret) {
						break walk;
					}
				} else if (step != Names.END && step != Names.EITHER &&
						step != Names.PARAMETERS && a >= caret) {
					break walk;
				}
				List<String> scope = scopes.get(scopes.size() - 1);
				switch (step) {
					case Names.OPEN -> scopes.add(new ArrayList<>());
					case Names.CLOSE -> scopes.remove(scopes.size() - 1);
					case Names.VARIABLE -> scope.add(p.spelling(a));
					case Names.FUNCTION -> scopes.get(0).add(p.spelling(a));
					case Names.STRUCT, Names.BLOCK -> {
						fields.clear();
						if (step == Names.STRUCT && a >= 0) {
							scope.add(p.spelling(a));
						}
					}
					case Names.FIELD -> fields.add(a);
					case Names.END -> {
						for (int f : b == 1 ? fields : List.<Integer>of()) {
							scope.add(p.spelling(f));
						}
					}
					default -> {
					}
				}
			}
		}
		Set<String> seen = new TreeSet<>();
		for (List<String> scope : scopes) {
			seen.addAll(scope);
		}
		for (Map.Entry<String, Boolean> macro : macros.entrySet()) {
			if (macro.getValue()) {
				seen.add(macro.getKey());
			}
		}
		return seen;
	}
}
