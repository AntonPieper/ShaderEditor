package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.editor.WordPlaces;
import de.markusfisch.android.shadereditor.syntax.GlslWords;
import de.markusfisch.android.shadereditor.syntax.Style;

/**
 * What Rename ticks in a text, read as the one file of a project, for
 * MeaningOracle to judge with Mesa: of every name, asked at each of its
 * places in code in turn, the places a rename changes together, as
 * Uses ticks them ({@link BuiltTrees#together}).
 */
public final class RenameClasses {
	private static final Pattern NAME = Pattern.compile(
			"[A-Za-z_][A-Za-z_0-9]*");

	private RenameClasses() {
	}

	/**
	 * Return every class a rename changes together, as the offsets
	 * where its names start and end, in pairs. totals count the places
	 * of each class, and the places where a rename changes none, by why.
	 */
	public static List<int[]> of(String text, Map<String, Integer> totals) {
		MemoryProjectFiles files = new MemoryProjectFiles();
		files.put("main.frag", text);
		ProjectPath main = ProjectPath.parse("main.frag").value();
		RenderPlan plan = Preparation.prepare(files, main,
				ProjectLimits.DEFAULT, BuiltinNames.ALL).plan();
		List<int[]> classes = new ArrayList<>();
		if (plan == null) {
			totals.merge("rename: no build", 1, Integer::sum);
			return classes;
		}
		BuiltTrees trees = BuiltTrees.of(plan, null);
		Set<String> words = new LinkedHashSet<>();
		for (Matcher m = NAME.matcher(text); m.find(); ) {
			words.add(m.group());
		}
		for (String word : words) {
			// main is the program's: renamed, there is none.
			if (word.equals("main") || GlslWords.style(word, 0,
					word.length()) != Style.IDENTIFIER) {
				continue;
			}
			List<WordPlaces.Place> code = new ArrayList<>();
			List<BuiltTrees.Place> places = new ArrayList<>();
			List<BuiltTrees.Definition> meanings = new ArrayList<>();
			for (WordPlaces.Place place : WordPlaces.in("main.frag",
					Text.of(text), word)) {
				if (!place.comment()) {
					code.add(place);
					places.add(new BuiltTrees.Place(main, place.line(),
							place.column(), place.column() + word.length(),
							place.code()));
					meanings.add(trees.definition(places.get(places.size() - 1)));
				}
			}
			boolean[] asked = new boolean[code.size()];
			for (int i = 0; i < code.size(); ++i) {
				if (asked[i]) {
					continue;
				}
				asked[i] = true;
				BuiltTrees.Together together = BuiltTrees.together(places,
						meanings, i);
				if (together.places().isEmpty()) {
					BuiltTrees.Definition d = meanings.get(together.doubt());
					totals.merge("rename none at a place: " + (d.guess()
							? "guess" : d.orLanguage() ||
							d.why() == BuiltTrees.Why.LANGUAGE ? "built-in"
							: d.why() == BuiltTrees.Why.NOT_COMPILED
							? "not compiled" : "cannot tell"), 1, Integer::sum);
					continue;
				}
				int[] one = new int[together.places().size() * 2];
				int k = 0;
				for (int j : together.places()) {
					asked[j] = true;
					one[k++] = code.get(j).start();
					one[k++] = code.get(j).start() + word.length();
				}
				classes.add(one);
			}
		}
		return classes;
	}
}
