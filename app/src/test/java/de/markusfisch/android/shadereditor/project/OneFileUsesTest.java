package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.editor.WordPlaces;
import de.markusfisch.android.shadereditor.tree.OneText;

// Go to definition, Uses and Rename of a build of a text that includes no
// file, in the file's places; what they tell is tree/OneTextTest's.
public class OneFileUsesTest {
	@Test
	public void aNameInAMacrosTextMeansWhatItMeansWhereItIsInvoked() {
		String main = "#version 300 es\nprecision highp float;\nout vec4 color;\n" +
				"#define SCALED (x * scale)\nconst float scale = 2.0;\n" +
				"float a(float x) { return SCALED; }\n" +
				"float b() { float x = 1.0; return SCALED; }\n" +
				"void main() { color = vec4(a(1.0) + b()); }\n";
		BuiltTrees trees = build(main);
		// One meaning for all uses, and two.
		assertEquals("main.frag:4:12-17", at(trees, "main.frag", main, "scale)"));
		BuiltTrees.Definition x = trees.definition(path("main.frag"), 3, 16);
		assertEquals(List.of(new BuiltTrees.Place(path("main.frag"), 5, 14, 15,
						"float a(float x) { return SCALED; }"),
				new BuiltTrees.Place(path("main.frag"), 6, 18, 19,
						"float b() { float x = 1.0; return SCALED; }")),
				x.places());
		assertNull(x.why());
	}

	// A name a line continuation splits is placed in its first line,
	// where the word is not written whole: a rename refuses it.
	@Test
	public void aNameSplitByAContinuationIsNotRenamed() {
		String old = "precision mediump float;\n" +
				"float mix(float a) { return a; }\n" +
				"float rad\\\nius = 1.0;\n" +
				"float size = 1.0;\n" +
				"void main() { gl_FragColor = vec4(mix(radius) + si\\\nze); }\n";
		BuiltTrees es1 = build(old);
		assertEquals("UNWRITTEN 2", renamed(es1, "radius", "radius)",
				"main.frag", old));
		assertEquals("UNWRITTEN 5", renamed(es1, "size", "size",
				"main.frag", old));
	}

	// What a rename of word changes, asked at the place of find in the
	// first of files, paths and texts by turns: line:column of each
	// place, after its path outside main.frag, or why none and the
	// line that says it.
	static String renamed(BuiltTrees trees, String word, String find,
			String... files) {
		List<WordPlaces.Place> rows = new ArrayList<>();
		List<BuiltTrees.Place> places = new ArrayList<>();
		int asked = -1;
		for (int f = 0; f < files.length; f += 2) {
			for (WordPlaces.Place place : WordPlaces.in(files[f],
					Text.of(files[f + 1]), word)) {
				asked = f == 0 && place.start() == files[1].indexOf(find)
						? rows.size() : asked;
				rows.add(place);
				places.add(new BuiltTrees.Place(path(files[f]), place.line(),
						place.column(), place.column() + word.length(),
						place.code()));
			}
		}
		BuiltTrees.Uses uses = BuiltTrees.uses(List.of(trees), places, asked,
				BuiltinNames.ALL.names());
		BuiltTrees.Refusal refused = uses.refused();
		if (refused != null) {
			return refused.why() + " " + (refused.file().equals(
					path("main.frag")) ? "" : refused.file() + ":") +
					refused.line();
		}
		StringBuilder sb = new StringBuilder();
		for (int i : uses.renamed()) {
			WordPlaces.Place place = rows.get(i);
			sb.append(' ').append(place.file().equals("main.frag") ? ""
					: place.file() + ":").append(place.line()).append(':')
					.append(place.column());
		}
		return sb.toString().trim();
	}

	// What each place of word in text means, as Uses asks it, but in
	// comments where nothing is compiled: line:column and what at says.
	static String uses(BuiltTrees trees, String file, String text,
			String word) {
		List<BuiltTrees.Place> places = new ArrayList<>();
		for (WordPlaces.Place place : WordPlaces.in(file, Text.of(text), word)) {
			places.add(new BuiltTrees.Place(path(file), place.line(),
					place.column(), place.column() + word.length(),
					place.code()));
		}
		List<BuiltTrees.Definition> meanings = BuiltTrees.uses(
				List.of(trees), places, -1, Set.of()).meanings();
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < places.size(); ++i) {
			BuiltTrees.Definition d = meanings.get(i);
			if (d == null || d.why() != OneText.Why.NO_NAME ||
					!WordPlaces.in(file, Text.of(text), word).get(i).comment()) {
				sb.append(places.get(i).line()).append(':')
						.append(places.get(i).start()).append(' ')
						.append(d == null ? "null" : said(d)).append('\n');
			}
		}
		return sb.toString();
	}

	private static BuiltTrees.Definition definition(BuiltTrees trees,
			String text, String find) {
		int offset = text.indexOf(find);
		int line = text.substring(0, offset).split("\n", -1).length - 1;
		return trees.definition(path("main.frag"), line,
				offset - text.lastIndexOf('\n', offset) - 1);
	}

	// What the name at the first place of find in text means: its
	// place as file:line:start-end, places joined by a space, or why
	// it has none.
	static String at(BuiltTrees trees, String file, String text,
			String find) {
		int offset = text.indexOf(find);
		int line = 0;
		int lineStart = 0;
		for (int i = 0; i < offset; ++i) {
			if (text.charAt(i) == '\n') {
				++line;
				lineStart = i + 1;
			}
		}
		return said(trees.definition(path(file), line, offset - lineStart));
	}

	static String said(BuiltTrees.Definition definition) {
		StringBuilder sb = new StringBuilder();
		for (BuiltTrees.Place place : definition.places()) {
			sb.append(sb.length() > 0 ? " " : "").append(place.file()).append(':')
					.append(place.line()).append(':').append(place.start())
					.append('-').append(place.end());
		}
		return sb.length() > 0 ? sb.toString() : String.valueOf(definition.why());
	}

	static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}

	private static BuiltTrees build(String main) {
		MemoryProjectFiles files = new MemoryProjectFiles();
		files.put("main.frag", main);
		return BuiltTrees.of(Preparation.prepare(files, path("main.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL).plan(), null);
	}
}
