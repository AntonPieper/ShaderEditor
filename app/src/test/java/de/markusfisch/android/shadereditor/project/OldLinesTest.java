package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.HostDirective.Format;

// What the button of an old line writes, for every file of a folder.
public class OldLinesTest {
	private static final String END = "void main() { }";

	@Test
	public void withoutAnOutVariableItGoesWhereItWas() {
		assertUpdated("#pragma se output format=rgba16f // why\n" + END,
				"#pragma se target format=rgba16f // why\n" + END);
		assertUpdated("#pragma se pass scale=0.5 fps=60 // why\n" +
						"#pragma se output format=r8 initial=\"a b.frag\"\n" +
						END,
				"#pragma se target scale=0.5 format=r8 " +
						"initial=\"a b.frag\" fps=60 // why\n" + END);
	}

	@Test
	public void aLineThatSaysTextStaysAsItIs() {
		String line = "#pragma se input \"main.frag\" as=text\n" + END;
		assertUpdated(line, line);
		assertFalse(OldLines.has(ProjectPath.parse("main.frag").value(),
				"#pragma se input \"main.frag\" as=text"));
	}

	@Test
	public void theTargetIsThePass() {
		assertUpdated("  #pragma  se pass\tscale=1 // se target\r\n" + END,
				"  #pragma  se target\tscale=1 // se target\r\n" + END);
		// Two were one too many, and still are.
		assertUpdated("#pragma se pass fps=1\n#pragma se pass fps=2\n",
				"#pragma se target fps=1\n#pragma se target fps=2\n");
	}

	@Test
	public void theFormatGoesAboveEveryOutputOfFloats() {
		String head = "#version 300 es\r\n";
		assertUpdated(head + "#pragma se pass size=2x2\r\n" +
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
		String last = "\nuniform sampler2D last;\n";
		String a = "layout(location = 0) out vec4 a;\n";
		String b = "layout(location = 1) out vec4 b;\n";
		String line = "#pragma se output initial=\"s.png\"\n";
		String old = "#pragma se target initial=\"s.png\"\n";
		assertUpdated(a + line + b + read + " output=b" + last,
				old + a + b + read + " output=b" + last);
		assertUpdated(line + a + b + read + last, old + a + b + read + last);
		assertUpdated(line + a + b, old + a + b);
	}

	private static final String HEAD = "#version 300 es\n";
	private static final String OLD = "#pragma se target format=rgba16f\n";
	private static final String NEW = "#pragma se output format=rgba16f\n";
	private static final String A = "layout(location = 0) out vec4 a;\n";
	private static final String B = "layout(location = 1) out vec4 b;\n";
	private static final String READ = "#pragma se input \"main.frag\" " +
			"frame=previous output=b\nuniform sampler2D last;\n";

	@Test
	public void anOutputInAConditionGetsItsLineThere() {
		String now = HEAD + NEW + A + "#ifndef LOW\n" + NEW + B + "#else\n" +
				NEW + B.replace("b;", "c;") + "#endif\n" + END;
		assertUpdated(now, HEAD + OLD + A + "#ifndef LOW\n" + B + "#else\n" +
				B.replace("b;", "c;") + "#endif\n" + END);
		RenderPlan plan = plan("main.frag", now);
		assertEquals(Format.RGBA16F, plan.format(0, 0));
		assertEquals(Format.RGBA16F, plan.format(0, 1));
	}

	@Test
	public void aSecondOutputOnALineGetsALineOfItsOwn() {
		assertUpdated(HEAD + NEW + A + NEW + B + END,
				HEAD + OLD + A.trim() + " " + B + END);
	}

	@Test
	public void aCommentThatEndsBeforeAnOutputEndsBeforeItsLine() {
		assertUpdated(HEAD + NEW + A + "/* how\nfar */\n" + NEW + B + END,
				HEAD + OLD + A + "/* how\nfar */ " + B + END);
	}

	@Test
	public void aNoteBeforeAWindowsLineEndLeavesNoEmptyLine() {
		String two = HEAD + A + B + END;
		String now = HEAD + "// why\n" + NEW + A + NEW + B + END;
		assertUpdated(now.replace("\n", "\r\n"), two.replace(HEAD, HEAD +
				OLD.trim() + " // why\n").replace("\n", "\r\n"));
	}

	// Files as people may have written them: each output has the format,
	// and the one read of the frame before the start, that the old line
	// said, and a second time there is nothing to write.
	@Test
	public void anyFileDrawsIntoWhatItDid() {
		for (int seed = 0; seed < 2000; ++seed) {
			Random random = new Random(seed);
			int count = 2 + random.nextInt(2);
			int read = random.nextInt(count);
			List<String> parts = new ArrayList<>(List.of(
					"#pragma se target format=rgba16f initial=\"s.png\"" +
							(random.nextBoolean() ? " scale=0.5" : "") +
							(random.nextBoolean() ? " // why" : "") + "\n",
					"#pragma se input \"main.frag\" frame=previous output=o" +
							read + "\nuniform sampler2D last;\n"));
			boolean bare = random.nextInt(4) == 0;
			if (bare) {
				parts.add("uniform sampler2D backbuffer;\n");
			}
			for (int i = 0; i < count; ++i) {
				String out = "layout(location = " + i + ") out vec4 o" + i +
						";";
				parts.add(new String[]{out + "\n",
						"float f" + i + "; " + out + " // n\n",
						"/* a\nb */ " + out + "\n",
						"#ifdef X\n" + out + "\n#else\n" + out + "\n#endif\n",
						"#ifdef X\n#ifndef Y\n" + out + "\n#endif\n#endif\n",
						"layout(location = " + (i + 4) + ") out vec4 p" + i +
								"; " + out + "\n"}[random.nextInt(6)]);
			}
			Collections.shuffle(parts, random);
			String old = (HEAD + String.join("", parts) + END).replace("\n",
					random.nextBoolean() ? "\r\n" : "\n");
			String now = update(old).text();
			assertUpdated(now, old);
			ProjectFiles files = path -> path.toString().equals("s.png")
					? new ProjectFiles.Content(Pictures.png(), "s")
					: files("main.frag", now).read(path);
			Preparation made = Preparation.prepare(files,
					ProjectPath.of("main.frag"), ProjectLimits.DEFAULT,
					BuiltinNames.ALL);
			assertNotNull(seed + now + made.diagnostics(), made.plan());
			for (int i = 0; i < count; ++i) {
				assertEquals(seed + now, Format.RGBA16F,
						made.plan().format(0, i));
			}
			var starts = made.plan().passes().get(0).starts();
			assertEquals(seed + now, 1, starts.size());
			assertEquals(seed + now, bare ? 0 : read,
					starts.get(0).location());
		}
	}

	// Its line would be in a file that others include too.
	@Test
	public void anOutputInAnIncludeIsNamedAndNothingWritten() {
		assertLeft("main.frag: output b is declared in o.glsl, write " +
						"#pragma se output format=rgba16f right above it there",
				"main.frag", HEAD + OLD + A + "#include \"o.glsl\"\n" + END,
				"o.glsl", B);
		// Once it is written there, the rest is.
		String started = "#pragma se target format=rgba16f " +
				"initial=\"s.png\"\n";
		assertUpdated(HEAD + NEW + B + "#include \"o.glsl\"\n" + END,
				HEAD + started + B + "#include \"o.glsl\"\n" + END,
				"o.glsl", "#pragma se output format=rgba16f " +
						"initial=\"s.png\"\n" + A);
		// The only one is the file's own wherever it is declared.
		assertUpdated(HEAD + NEW + "#include \"o.glsl\"\n" + END,
				HEAD + OLD + "#include \"o.glsl\"\n" + END, "o.glsl", A);
	}

	// backbuffer, whatever is said of it, was the output at location 0.
	@Test
	public void aBackbufferStartsTheOutputAtLocation0() {
		String line = "#pragma se output initial=\"s.png\"\n";
		String old = "#pragma se target initial=\"s.png\"\n";
		for (String said : new String[]{"",
				"#pragma se input filter=nearest\n"}) {
			String rest = said + "uniform sampler2D backbuffer;\n" + END;
			assertUpdated(HEAD + line + A + B + READ.replace(
							"\"main.frag\"", "self") + rest,
					HEAD + old + A + B + READ + rest);
		}
	}

	@Test
	public void aStartThatWouldBeAnotherPictureIsNamedAndNothingWritten() {
		String old = HEAD + "#pragma se target initial=\"s.frag\"\n";
		assertLeft("main.frag: output b starts as the output at location 0 " +
						"of s.frag, give both the same name",
				"main.frag", old + A + B + READ + END,
				"s.frag", HEAD + A + B + END);
		assertLeft("main.frag: output gl_FragColor starts as the output at " +
						"location 0 of s.frag, give both the same name",
				"main.frag", old.substring(HEAD.length()) + END,
				"s.frag", HEAD + A + B + END);
		assertUpdated(HEAD + "#pragma se output initial=\"s.frag\"\n" + A +
						B + END, old + A + B + END,
				"s.frag", HEAD + A + B + END);
	}

	// Every old line of a file at once; what no line of now may be, a
	// block comment in it or a backslash behind it, is not offered.
	@Test
	public void eachOldLineIsWrittenOnce() {
		assertUpdated(NEW + NEW + END, OLD + OLD + END);
		assertUpdated("#pragma se output format=r8 /* why */\n" + END,
				"#pragma se target format=r8 /* why */\n" + END);
		for (String line : new String[]{
				"#pragma se /* half */ target format=r8",
				"#pragma se /* half */ target scale=0.5",
				"#pragma se target \\",
				"#pragma se target format=r8 \\"}) {
			assertFalse(OldLines.has(ProjectPath.of("main.frag"), line));
			assertUpdated(line + "\nscale=1\n", line + "\nscale=1\n");
		}
	}

	@Test
	public void thePassItselfIsSelf() {
		String end = "\nuniform sampler2D s;\n";
		assertUpdated("#pragma se input self frame=previous // why" + end,
				"#pragma se input \"main.frag\" frame=previous // why" + end);
		assertUpdatedIn("x/main.frag", "  # pragma se input self" + end,
				"  # pragma se input \"../x/main.frag\"" + end);
		assertUpdatedIn("main.vert", "#pragma se input self filter=linear" + end,
				"#pragma se input \"main.frag\" filter=linear" + end);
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

	// It read the one at location 0, as the vertex shader of a pass did.
	@Test
	public void aReadOfOneOfSeveralNamesIt() {
		String input = "#pragma se input \"p.frag\" filter=nearest";
		String end = " // why\nuniform sampler2D p;\n" + END;
		String two = HEAD + B + A;
		assertUpdated(input + " output=a" + end, input + end, "p.frag", two);
		assertUpdated(input + " output=b" + end, input + " output=b" + end,
				"p.frag", two);
		assertUpdated(input + end, input + end, "p.frag", HEAD + A);
		assertUpdated(input + end, input + end);
		String itself = "#pragma se input \"main.frag\"\n";
		assertEquals("#pragma se input self output=a\n", OldLines.update(
				ProjectPath.of("main.vert"), itself,
				files("main.frag", two), BuiltinNames.ALL).text());
	}

	@Test
	public void whatIsWrittenAsNowStays() {
		for (String text : new String[]{"", "#pragma se pass scale=0.5\n",
				"// #pragma se target format=r8\n",
				"#pragma se output format=r8\n" + END}) {
			assertUpdated(text, text);
		}
		assertTrue(OldLines.has(ProjectPath.of("main.frag"),
				"#pragma se target format=r8"));
		assertFalse(OldLines.has(ProjectPath.of("main.frag"),
				"#pragma se pass scale=1 // se target"));
	}

	private static void assertUpdated(String now, String old,
			String... others) {
		assertEquals(new OldLines.Updated(now, null), update(old, others));
		assertEquals(new OldLines.Updated(now, null), update(now, others));
	}

	private static void assertUpdatedIn(String name, String now,
			String old) {
		for (String text : new String[]{old, now}) {
			assertEquals(now, OldLines.update(ProjectPath.of(name), text,
					files(), BuiltinNames.ALL).text());
		}
	}

	private static void assertLeft(String problem, String... files) {
		assertEquals(new OldLines.Updated(files[1], problem),
				update(files[1], files));
	}

	private static OldLines.Updated update(String text, String... files) {
		return OldLines.update(ProjectPath.of("main.frag"), text,
				files(files), BuiltinNames.ALL);
	}

	private static ProjectFiles files(String... pathsAndTexts) {
		Map<ProjectPath, ProjectFiles.Content> files = new HashMap<>();
		for (int i = 0; i < pathsAndTexts.length; i += 2) {
			files.put(ProjectPath.of(pathsAndTexts[i]),
					ProjectFiles.content(Text.of(pathsAndTexts[i + 1])));
		}
		return files::get;
	}

	private static RenderPlan plan(String... pathsAndTexts) {
		return Preparation.prepare(files(pathsAndTexts),
				ProjectPath.of("main.frag"), ProjectLimits.DEFAULT,
				BuiltinNames.ALL).plan();
	}
}
