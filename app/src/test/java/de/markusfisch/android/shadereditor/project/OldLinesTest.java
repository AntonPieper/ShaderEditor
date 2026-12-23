package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

// What the button of an old line writes, for every file of a folder.
public class OldLinesTest {
	private static final String END = "void main() { }";

	@Test
	public void withoutAnOutVariableItGoesWhereItWas() {
		assertUpdated("#pragma se output format=rgba16f // why\n" + END,
				"#pragma se target format=rgba16f // why\n" + END);
		assertUpdated("#pragma se target scale=0.5 fps=60 // why\n" +
						"#pragma se output format=r8 initial=\"a b.frag\"\n" +
						END,
				"#pragma se target scale=0.5 format=r8 " +
						"initial=\"a b.frag\" fps=60 // why\n" + END);
	}

	@Test
	public void theFormatGoesAboveEveryOutputOfFloats() {
		String head = "#version 300 es\r\n";
		assertUpdated(head + "#pragma se target size=2x2\r\n" +
						"#pragma se output format=rg16f\r\n" +
						"layout(location = 0) out vec4 a;\r\n" +
						"layout(location = 1) out uvec2 b;\r\n" +
						"#pragma se output format=rg16f\r\n" +
						"layout(location = 2) out vec4 c;\r\n" + END,
				head + "#pragma se target format=rg16f size=2x2\r\n" +
						"layout(location = 0) out vec4 a;\r\n" +
						"layout(location = 1) out uvec2 b;\r\n" +
						"layout(location = 2) out vec4 c;\r\n" + END);
	}

	@Test
	public void aWholeNumbersTypeSaysItsFormat() {
		assertUpdated("#version 300 es\nout uvec4 c;\n" + END,
				"#version 300 es\n#pragma se target format=rgba32ui\n" +
						"out uvec4 c;\n" + END);
	}

	// The one the pass reads of the frame before, as it was filled.
	@Test
	public void theStartGoesAboveTheOutputItFilled() {
		String read = "#pragma se input self frame=previous";
		String a = "layout(location = 0) out vec4 a;\n";
		String b = "layout(location = 1) out vec4 b;\n";
		String line = "#pragma se output initial=\"s.png\"\n";
		String old = "#pragma se target initial=\"s.png\"\n";
		assertUpdated(a + line + b + read + " output=b\n",
				old + a + b + read + " output=b\n");
		assertUpdated(line + a + b + read + "\n", old + a + b + read + "\n");
		assertUpdated(line + a + b, old + a + b);
	}

	@Test
	public void thePassItselfIsSelf() {
		String end = "\nuniform sampler2D s;\n";
		assertUpdated("#pragma se input self frame=previous // why" + end,
				"#pragma se input \"main.frag\" frame=previous // why" + end);
		assertUpdated("  # pragma se input self" + end,
				"  # pragma se input \"../x/main.frag\"" + end,
				"x/main.frag");
		assertUpdated("#pragma se input self filter=linear" + end,
				"#pragma se input \"main.frag\" filter=linear" + end,
				"main.vert");
		String two = "layout(location = 1) out vec4 b;\n" +
				"layout(location = 0) out vec4 a;\n";
		assertUpdated(two + "#pragma se input self frame=previous " +
						"output=a\r" + end,
				two + "#pragma se input \"main.frag\" frame=previous\r" +
						end);
		// All of a file at once, and what is another's stays.
		assertUpdated("#pragma se output format=r8\n" +
						"#pragma se input self" + end +
						"#pragma se input \"a/main.frag\"" + end,
				"#pragma se target format=r8\n" +
						"#pragma se input \"main.frag\"" + end +
						"#pragma se input \"a/main.frag\"" + end);
	}

	@Test
	public void whatIsWrittenAsNowStays() {
		for (String text : new String[]{"", "#pragma se target scale=0.5\n",
				"// #pragma se target format=r8\n",
				"#pragma se output format=r8\n" + END}) {
			assertEquals(text, OldLines.update(ProjectPath.of("main.frag"),
					text));
		}
		assertTrue(OldLines.has(ProjectPath.of("main.frag"),
				"#pragma se target format=r8"));
		assertFalse(OldLines.has(ProjectPath.of("main.frag"),
				"#pragma se target scale=1 // format=r8"));
	}

	private static void assertUpdated(String now, String old) {
		assertUpdated(now, old, "main.frag");
	}

	private static void assertUpdated(String now, String old, String name) {
		ProjectPath file = ProjectPath.of(name);
		assertEquals(now, OldLines.update(file, old));
		assertEquals(now, OldLines.update(file, now));
	}
}
