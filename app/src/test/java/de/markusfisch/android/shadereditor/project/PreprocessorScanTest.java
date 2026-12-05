package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Random;

import de.markusfisch.android.shadereditor.syntax.BundledShaders;

public class PreprocessorScanTest {
	private static final ProjectPath FILE =
			ProjectPath.parse("main.frag").value();

	@Test
	public void recognizesDirectivesWithWhitespaceAroundHash() {
		PreprocessorScan scan = scan(
				"#version 300 es",
				"  # extension GL_OES_EGL_image_external_essl3 : require",
				"\t#\tpragma se input \"a.png\" // trailing",
				"#include \"lib/a.glsl\"",
				"#define X 1");
		List<PreprocessorScan.Directive> directives = scan.directives();
		assertEquals(5, directives.size());
		assertEquals(PreprocessorScan.Kind.VERSION, directives.get(0).kind());
		assertEquals("300 es", directives.get(0).argument());
		assertEquals(PreprocessorScan.Kind.EXTENSION, directives.get(1).kind());
		assertEquals(PreprocessorScan.Kind.PRAGMA, directives.get(2).kind());
		assertEquals("se input \"a.png\"", directives.get(2).argument());
		assertEquals(3, directives.get(2).line());
		assertEquals(PreprocessorScan.Kind.INCLUDE, directives.get(3).kind());
		assertEquals("\"lib/a.glsl\"", directives.get(3).argument());
		assertEquals(PreprocessorScan.Kind.OTHER, directives.get(4).kind());
		assertEquals("define", directives.get(4).name());
	}

	@Test
	public void ignoresDirectivesInComments() {
		PreprocessorScan scan = scan(
				"// #include \"a.glsl\"",
				"/* #pragma se input \"a.png\"",
				"#include \"b.glsl\" */ float x;",
				"float y; /* c */ /*",
				"#version 300 es */");
		assertTrue(scan.directives().isEmpty());
		assertTrue(scan.diagnostics().isEmpty());
		assertEquals("                     float x;", scan.code().get(2));
	}

	@Test
	public void keepsCommentMarkersInsideQuotedPath() {
		PreprocessorScan scan = scan("#include \"a//b/*c.glsl\" // note");
		assertEquals("\"a//b/*c.glsl\"",
				scan.directives().get(0).argument());
		assertTrue(scan.diagnostics().isEmpty());
	}

	@Test
	public void tracksConditionalDepthAtEveryLine() {
		PreprocessorScan scan = scan(
				"float a;",
				"#if 0",
				"float b;",
				"#ifdef X",
				"float c;",
				"#elif Y",
				"#endif",
				"#else",
				"float d;",
				"#endif",
				"float e;");
		int[] expected = {0, 0, 1, 1, 2, 1, 1, 0, 1, 0, 0};
		for (int line = 1; line <= expected.length; ++line) {
			assertEquals("line " + line, expected[line - 1],
					scan.depthAt(line));
		}
		assertTrue(scan.diagnostics().isEmpty());
	}

	@Test
	public void reportsUnbalancedConditionals() {
		PreprocessorScan scan = scan("#endif", "#ifndef G", "#define G");
		assertEquals(2, scan.diagnostics().size());
		assertEquals(1, scan.diagnostics().get(0).line());
		assertEquals(2, scan.diagnostics().get(1).line());
		assertEquals(FILE, scan.diagnostics().get(1).file());
	}

	@Test
	public void reportsUnclosedBlockComment() {
		PreprocessorScan scan = scan("float a;", "/* open", "still open");
		assertEquals(1, scan.diagnostics().size());
		assertEquals(2, scan.diagnostics().get(0).line());
	}

	@Test
	public void openCommentComesBeforeTheGuardItHides() {
		PreprocessorScan scan = scan(
				"#ifndef LIB_COLOR_GLSL",
				"#define LIB_COLOR_GLSL",
				"vec3 palette(float t, vec3 a, vec3 b, vec3 c, vec3 d) {",
				"\t/* return a + b * cos(6.2831853 * (c * t + d));",
				"}",
				"#endif");
		assertEquals(2, scan.diagnostics().size());
		assertEquals("Block comment is not closed in this file",
				scan.diagnostics().get(0).message());
		assertEquals(4, scan.diagnostics().get(0).line());
		assertEquals(1, scan.diagnostics().get(1).line());
	}

	// The five readings below are the tree's lexer's (RawLine), which
	// the build follows. Each states what Mesa's glsl_compiler 26.3.1
	// makes of the text, put in a #version 300 es fragment shader.

	// Mesa: "#define X 1 /* a", "*/ + 2" defines X as 3; a "#" behind
	// "x; /* a", "*/" is a syntax error (no directive); after "/* a",
	// " b */" or "/* a */" alone a "#" starts one.
	@Test
	public void aBlockCommentOverALineEndDoesNotEndADirective() {
		assertEquals("#define|#define X 1     \n|   + 2\n",
				rows("#define X 1 /* a\n*/ + 2"));
		assertEquals("|x;     \n|   #define Y 1\n",
				rows("x; /* a\n*/ #define Y 1"));
		assertEquals("|    \n#define|      #define X 1\n|float y;\n",
				rows("/* a\n b */ #define X 1\nfloat y;"));
		assertEquals("#define|        #define X 1\n",
				rows("/* a */ #define X 1"));
	}

	// Mesa: "float a = 1.0; \\", "#define Y 1" is a syntax error at the
	// "#" (no directive).
	@Test
	public void aHashBehindAContinuedLineStartsNoDirective() {
		assertEquals("|x \\\n|#define Y 1\n", rows("x \\\n#define Y 1"));
		assertEquals("|float x; #define Y 1\n", rows("float x; #define Y 1"));
		assertEquals("#define|  #  define X 1\n#pragma|\t# pragma  \n",
				rows("  #  define X 1\n\t# pragma x"));
	}

	// Mesa 26.3.1, ES 1.00 and 3.00: a quote closed on its line is one
	// token in any line, so "#define S \"a/*b\"" opens no comment; a
	// quote not closed, or holding a "<", is a character, and the
	// comment starts. It joins "\"a\\", "b/*c\"" into one token first;
	// the tree reads a quote on one line only, and there a comment starts.
	@Test
	public void aQuoteClosedOnItsLineStartsNoComment() {
		assertEquals("#define|#define S \\\n|\"a//b\"\n",
				rows("#define S \\\n\"a//b\""));
		PreprocessorScan scan = scan("#define S \"a/*b\"", "float y;");
		assertEquals("#define S \"a/*b\"", scan.code().get(0));
		assertEquals(List.of(), scan.diagnostics());
		assertEquals("#define S \"a//b\"",
				scan("#define S \"a//b\" // note").code().get(0)
						.stripTrailing());
		for (String text : new String[]{"#define S \"a /* b",
				"#define S \"a</*b\"", "#define S \"a\\|b/*c\""}) {
			scan = scan(text.split("\\|"));
			assertEquals(text, "Block comment is not closed in this file",
					scan.diagnostics().get(0).message());
			assertEquals(text.contains("|") ? 2 : 1,
					scan.diagnostics().get(0).line());
		}
		assertEquals("\"a//b/*c\"",
				scan("#include \"a//b/*c\" // d").directives().get(0)
						.argument());
	}

	// Mesa: "#error x // y" stops with "#error x // y"; "#pragma once
	// /* a", "*/" is a syntax error at the "*" of the second line.
	@Test
	public void noCommentStartsBehindAPragmaOrAnError() {
		assertEquals("#pragma|#pragma          \n|*/\n",
				rows("#pragma once /* a\n*/"));
		PreprocessorScan scan = scan("#pragma once // guard", "#error x // y",
				"#pragma se input \"a.png\" // b");
		assertEquals("once // guard", scan.directives().get(0).argument());
		assertEquals("x // y", scan.directives().get(1).argument());
		assertEquals("se input \"a.png\"",
				scan.directives().get(2).argument());
	}

	// The rest of a pragma but se is no code for what searches GLSL
	// code: a note behind it names no extension, entry or uniform.
	@Test
	public void theRestOfAPragmaButSeIsNoCode() {
		String text = "#pragma optimize(on) // main \\\nmain\n" +
				"#pragma se input // main";
		assertEquals("#pragma|#pragma " + " ".repeat(21) + "\\\n|    \n" +
				"#pragma|#pragma se input \n", rows(text));
		assertEquals("optimize(on) // main \\", PreprocessorScan.scan(
				SourceText.lines(text), FILE).directives().get(0).argument());
	}

	// The rest of an #error is no code either.
	@Test
	public void theRestOfAnErrorIsNoCode() {
		String text = "#error needs ES // main";
		assertEquals("#error|#error" + " ".repeat(17) + "\n", rows(text));
		assertEquals("needs ES // main", PreprocessorScan.scan(
				SourceText.lines(text), FILE).directives().get(0).argument());
	}

	// Mesa reads "\\é" at a line end as an invalid token, but no engine
	// gets that: CompiledSource leaves the "é" out, and of the text left
	// Mesa says what it says of "float a = 1.0; \\", "#define Y 1".
	@Test
	public void aCharacterACompilerCannotReadBehindABackslashIsLeftOut() {
		assertEquals("|x \\\u00e9\n|#define Y 1\n",
				rows("x \\\u00e9\n#define Y 1"));
	}

	@Test
	public void aDirectiveEndsPastWhatJoinsTheNextLineToIt() {
		PreprocessorScan scan = scan(
				"#version 300 es /* a",
				"b */",
				"#define X \\",
				"1",
				"#extension E : enable // c \\",
				"d",
				"#define Y /* e */",
				"float y;");
		List<PreprocessorScan.Directive> directives = scan.directives();
		assertEquals(2, directives.get(0).end());
		assertEquals(4, directives.get(1).end());
		assertEquals(6, directives.get(2).end());
		assertEquals(7, directives.get(3).end());
	}

	// The scan skips the lexer on a line that starts in nothing and has
	// no "/", "#" or "\\": nothing can start there.
	@Test
	public void theFastPathReadsAsTheLexer() throws IOException {
		List<String> texts = new ArrayList<>(BundledShaders.read().values());
		for (File dir : new File[]{DirectiveCases.probes(), new File(
				DirectiveCases.probes(), "../../tree/probes")}) {
			for (File file : Objects.requireNonNull(dir.listFiles())) {
				texts.add(SourceText.decode(Files.readAllBytes(file.toPath())));
			}
		}
		for (int seed = 0; seed < 600; ++seed) {
			texts.add(DirectiveCases.generate(seed));
		}
		// And lines of the characters that start something, which
		// neither of those writes in every order.
		String[] pieces = {"x", " ", "/", "*", "#", "\\", "\"", "\u00e9",
				"\r", "\n", "pragma ", "error ", "include ", "se "};
		Random random = new Random(5);
		for (int i = 0; i < 10000; ++i) {
			StringBuilder text = new StringBuilder();
			for (int n = random.nextInt(16); n-- > 0; ) {
				text.append(pieces[random.nextInt(pieces.length)]);
			}
			texts.add(text.toString());
		}
		for (String text : texts) {
			List<String> lines = SourceText.lines(text);
			assertEquals(text, PreprocessorScan.scan(lines, null, false),
					PreprocessorScan.scan(lines, null, true));
		}
	}

	// The slash of "/\\" opens the comment, past a lone "\\".
	@Test
	public void aCommentSplitAtItsOpenerStartsAtItsSlash() {
		assertEquals(1, scan("/\\", "\\", "* a").diagnostics().get(0).line());
	}

	// A lexer that read a line of many tokens leaves the thread: its
	// arrays would stay that long. A minified shader's line keeps it.
	@Test
	public void aLongLineLeavesNoLexerBehind() throws Exception {
		Field field = Class.forName(PreprocessorScan.class.getName() +
				"$Lexed").getDeclaredField("RAW");
		field.setAccessible(true);
		ThreadLocal<?> raw = (ThreadLocal<?>) field.get(null);
		scan("// a");
		Object kept = raw.get();
		scan("// a");
		assertSame(kept, raw.get());
		scan(";".repeat(5000) + "//");
		assertSame(kept, raw.get());
		scan(";".repeat(10000) + "//");
		assertNotSame(kept, raw.get());
	}

	// One lexer serves every scan on a thread.
	@Test
	public void aScanLeavesNothingToTheNextOne() throws InterruptedException {
		List<String> lines = List.of("#define A \\", "#if B", "x; /* c",
				"*/ #endif");
		PreprocessorScan[] fresh = new PreprocessorScan[1];
		Thread thread = new Thread(() ->
				fresh[0] = PreprocessorScan.scan(lines, FILE));
		thread.start();
		thread.join();
		scan("/* a", "#define B \\");
		assertEquals(fresh[0], PreprocessorScan.scan(lines, FILE));
	}

	// One row per line: "#name" when a directive starts on it, "|" and
	// its code.
	private static String rows(String text) {
		PreprocessorScan scan = PreprocessorScan.scan(SourceText.lines(text),
				FILE);
		StringBuilder sb = new StringBuilder();
		int next = 0;
		for (int i = 0; i < scan.code().size(); ++i) {
			var directives = scan.directives();
			if (next < directives.size() &&
					directives.get(next).line() == i + 1) {
				sb.append('#').append(directives.get(next++).name());
			}
			sb.append('|').append(scan.code().get(i)).append('\n');
		}
		return sb.toString();
	}

	private static PreprocessorScan scan(String... lines) {
		return PreprocessorScan.scan(List.of(lines), FILE);
	}
}
