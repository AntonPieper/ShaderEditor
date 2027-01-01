package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;
import de.markusfisch.android.shadereditor.syntax.Knowledge;

public class GoToSheetTest {
	private static final String MAIN = "uniform vec2 resolution;\n" +
			"#define SAT(x) clamp(x, 0.0, 1.0)\n" +
			"struct Ray { vec3 origin; };\n" +
			"float disc(vec2 p, float radius) { return radius; }\n" +
			"void main(void) {\n" +
			"\tvec3 origin;\n" +
			"}\n";
	private static final String[] HEADINGS = {"Functions", "Values", "Types"};
	private static final String SDF = "#define SDF_GLSL\n" +
			"float sdRoundBox(vec2 p, vec2 b, float r) { return 0.; }\n" +
			"float sdCircle(vec2 p, float r) { return length(p) - r; }\n";

	@Test
	public void functionsComeFirstThenEachIncludedFileUnderItsPath() {
		assertEquals(List.of("# Functions", "SAT(x) 2", "disc(p, radius) 4",
				"main() 5", "# Values", "resolution 1", "# Types", "Ray 3",
				"# lib/sdf.glsl",
				"sdRoundBox(p, b, r) 2 shaders/lib/sdf.glsl",
				"sdCircle(p, r) 3 shaders/lib/sdf.glsl"), shown(outline()));
	}

	@Test
	public void aNameNarrowsOverAllTheBestMatchFirst() {
		assertEquals(List.of("sdCircle(p, r) 3 shaders/lib/sdf.glsl"),
				shown(narrow(" Ci")));
		// Those that start with it, an include's too, before those that
		// hold it.
		assertEquals(List.of("SAT(x) 2",
				"sdRoundBox(p, b, r) 2 shaders/lib/sdf.glsl",
				"sdCircle(p, r) 3 shaders/lib/sdf.glsl",
				"disc(p, radius) 4", "resolution 1"), shown(narrow("s")));
		// The name itself before one that goes on.
		String text = "float mainland;\nvoid remain() {}\nvoid main() {}\n";
		assertEquals(List.of("main() 3", "mainland 1", "remain() 2"),
				shown(GoToSheet.narrow(GoToSheet.outline(
						GlslKnowledge.of(text), Text.of(text),
						Knowledge.Scope.NONE, "", HEADINGS), "main",
						Text.of(text))));
		assertEquals(List.of(), shown(narrow("zzz")));
	}

	@Test
	public void aNumberIsThatLineAndTheLastForMore() {
		assertEquals(List.of("line 6: vec3 origin;"), shown(narrow("6")));
		assertEquals(List.of("line 8: "), shown(narrow("400")));
		assertEquals(List.of("line 1: uniform vec2 resolution;"),
				shown(narrow("0")));
	}

	@Test
	public void aTextWithoutAFolderListsItsOwnDeclarations() {
		List<GoToSheet.Row> outline = GoToSheet.outline(
				GlslKnowledge.of(MAIN), Text.of(MAIN), Knowledge.Scope.NONE,
				"", HEADINGS);
		assertEquals(List.of("# Functions", "SAT(x) 2", "disc(p, radius) 4",
				"main() 5", "# Values", "resolution 1", "# Types", "Ray 3"),
				shown(outline));
		assertEquals(List.of("disc(p, radius) 4"), shown(GoToSheet.narrow(
				outline, "di", Text.of(MAIN))));
		assertEquals(List.of("line 6: vec3 origin;"), shown(GoToSheet.narrow(
				outline, "6", Text.of(MAIN))));
	}

	private static List<GoToSheet.Row> narrow(String typed) {
		return GoToSheet.narrow(outline(), typed, Text.of(MAIN));
	}

	private static List<GoToSheet.Row> outline() {
		GlslKnowledge sdf = GlslKnowledge.of(SDF);
		Text sdfText = Text.of(SDF);
		Knowledge.Scope scope = new Knowledge.Scope() {
			@Override
			public List<String> names() {
				return List.of("SDF_GLSL", "sdCircle", "sdRoundBox");
			}

			@Override
			public List<Knowledge.Symbol> find(CharSequence word) {
				List<Knowledge.Symbol> found = new ArrayList<>();
				for (Knowledge.Symbol symbol : sdf.symbols()) {
					if (symbol.name().contentEquals(word)) {
						found.add(symbol.in("shaders/lib/sdf.glsl"));
					}
				}
				return found;
			}

			@Override
			public int line(Knowledge.Symbol symbol) {
				return sdfText.lineOf(symbol.start());
			}

			@Override
			public List<Knowledge.Symbol> declarations() {
				List<Knowledge.Symbol> all = new ArrayList<>();
				for (Knowledge.Symbol symbol : sdf.symbols()) {
					all.add(symbol.in("shaders/lib/sdf.glsl"));
				}
				return all;
			}
		};
		return GoToSheet.outline(GlslKnowledge.of(MAIN), Text.of(MAIN),
				scope, "shaders/", HEADINGS);
	}

	private static List<String> shown(List<GoToSheet.Row> rows) {
		List<String> shown = new ArrayList<>();
		for (GoToSheet.Row row : rows) {
			switch (row.kind()) {
				case HEADING -> shown.add("# " + row.name());
				case LINE -> shown.add("line " + (row.line() + 1) + ": " +
						row.name());
				default -> shown.add(row.name() + row.parameters() + " " +
						(row.line() + 1) + (row.file() != null
						? " " + row.file()
						: ""));
			}
		}
		return shown;
	}
}
