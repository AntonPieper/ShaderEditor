package de.markusfisch.android.shadereditor.syntax;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import de.markusfisch.android.shadereditor.project.ExamplesTest;
import de.markusfisch.android.shadereditor.tree.ShaderTree;

// Markdown of one comment out of a file and back into it.
public class DocWriterTest {
	private static final String MAIN = "void main() {}\n";
	private static final String LONG =
			"one two three four five six seven eight nine ten eleven";

	@Test
	public void aParagraphReadsAsOneLine() {
		reads("/// a\n/// b\n///\n/// c", "a b\n\nc");
		reads("/** a\n * b\n *\n * c\n */", "a b\n\nc");
		reads("/**\n * a\n */", "a");
		reads("/**\n  a\n  b\n*/", "a b");
		reads("/*! a b */", "a b");
		reads("//! # T\n//! - x\n//!   y\n//! - z\n//!   - w",
				"# T\n- x y\n- z\n  - w");
		reads("/// > a\n/// > b\n/// | c |\n/// <p>\n/// d",
				"> a b\n| c |\n<p>\nd");
		reads("/// ```\n///   a\n///\n///   b\n/// ```", "```\n  a\n\n  b\n```");
		reads("/// @param a the\n/// one\n/// @return it",
				"@param a the one\n@return it");
	}

	@Test
	public void unchangedIsByteForByte() {
		for (String comment : new String[]{"/// a\n/// b", "///a\n///\tb  ",
				"/** a */", "/**a*/", "/** a\n * b **/", "/**\n a\n*/",
				"\t/**\r\n\t * a\r\n\t *\r\n\t */", "/// a \\\n/// b",
				"/*!\n** a\n**/", "/**\n *\n * a\n *\n */",
				"/// ```\n///    a\n/// ```", "/** a\n\tb\n  c */"}) {
			String text = comment + "\n\n" + MAIN;
			int[] range = only(text);
			assertNull(comment, DocWriter.write(text, range[0], range[1],
					DocWriter.read(text, range[0], range[1])));
		}
	}

	@Test
	public void onlyAChangedParagraphIsBrokenAnew() {
		writes("/// a\n/// b\n///\n/// c\n\n", "a b\n\n" + LONG,
				"/// a\n/// b\n///\n/// one two three four five six seven\n" +
						"/// eight nine ten eleven\n\n");
		writes("/// a\n/// b\n///\n/// c\n///\n/// d\n///   e\n",
				"a b\n\nx\n\nd e",
				"/// a\n/// b\n///\n/// x\n///\n/// d\n///   e\n");
		writes("/// - a\n/// - b\n", "- a\n- " + LONG,
				"/// - a\n/// - one two three four five six seven\n" +
						"///   eight nine ten eleven\n");
		writes("/// > a\n", "> " + LONG,
				"/// > one two three four five six seven\n" +
						"/// > eight nine ten eleven\n");
	}

	// A broken line must not start what a line of Markdown can start.
	@Test
	public void noLineStartsSomethingElse() {
		for (String mark : new String[]{"-", "*", "+", "1.", "#", ">", "|x",
				"---", "```", "@param", "<b>"}) {
			String words = "aaaa bbbb cccc dddd eeee ffff gggggg " + mark +
					" hhhh";
			String text = "/** a */\n";
			DocWriter.Edit edit = DocWriter.write(text, 0, 8, words);
			String written = apply(text, edit);
			assertEquals(written, words, read(written));
		}
	}

	@Test
	public void marksAndIndentationAreKept() {
		writes("/** a */", "b", "/** b */");
		writes("/**a*/", "b", "/**b*/");
		writes("/*! a */", "one\n\ntwo",
				"/*! one\n *\n * two\n */");
		writes("\t/**\n\t * a\n\t */\n", "a\n\nb",
				"\t/**\n\t * a\n\t *\n\t * b\n\t */\n");
		writes("  //! a\n", "a\n\nb", "  //! a\n  //!\n  //! b\n");
		writes("///a\n", "b", "///b\n");
		writes("/**\n    a\n*/", "a\n\nb", "/**\n    a\n\n    b\n*/");
		writes("/**\n ** a\n **/", "b", "/**\n ** b\n **/");
		writes("/** a\n * b */", "new\n\na b", "/** new\n *\n * a\n * b */");
		writes("/// a\n  /// \n  /// c\n", "c", "/// c\n");
		writes("\t/// a\n\t///\n\t/// c\n", "a\n\nc\n\nd",
				"\t/// a\n\t///\n\t/// c\n\t///\n\t/// d\n");
	}

	@Test
	public void theSecondLineOfANewBlockHasTheFirstOnesIndentation() {
		writes("\t/** a */\n", "a\n\nb", "\t/** a\n\t *\n\t * b\n\t */\n");
		writes("\t/// a\n", "a\n\nb", "\t/// a\n\t///\n\t/// b\n");
	}

	@Test
	public void whatWouldBreakTheCodeIsTakenOut() {
		writes("/** a */", "x */ y", "/** x * / y */");
		writes("/// a\nx", "b \\", "/// b\nx");
		writes("/// a\nx", "b \\\\\n\nc", "/// b\n///\n/// c\nx");
		writes("/**\n a\n */", "/ b", "/**\n / b\n */");
		writes("/**\n* a\n*/", "/b", "/**\n* /b\n*/");
		writes("/**\n a\n */", "* b", "/**\n - b\n */");
		writes("///a\n", "/b", "/// /b\n");
	}

	// A line that a backslash continues has no slashes of its own.
	@Test
	public void noLineOfACommentBecomesCode() {
		writes("/// # H \\\nmore\n", "# X\nmore", "/// # X\n/// more\n");
		writes("/// # H \\\nmore\n", "# H\nx", "/// # H \\\n/// x\n");
		writes("/// # H \\\n/// x\n", "# H", "/// # H \n");
	}

	@Test
	public void keptLinesStayByteForByte() {
		for (String comment : new String[]{"/// a\n/// \n/// b",
				"/**\n * a\n * \n * b\n */", "///*bold* a\n///\n/// b",
				"/// # H \\\nmore\n///\n/// b"}) {
			String text = comment + "\n\n" + MAIN;
			String markdown = read(text);
			int[] range = only(text);
			assertNull(comment,
					DocWriter.write(text, range[0], range[1], markdown));
			writes(text, markdown.substring(0, markdown.length() - 1) + "c",
					text.replaceFirst("b(?=\n(?: \\*/\n)?\n)", "c"));
		}
	}

	@Test
	public void aNewOneGoesBehindACommentOfTheVersionLine() {
		creates("#version 300 es /* a\n b */\nx;\n", "d */ e",
				"#version 300 es /* a\n b */\n/// d */ e\n\nx;\n");
		creates("#version 300 es // a \\\n b\nx;\n", "d",
				"#version 300 es // a \\\n b\n/// d\n\nx;\n");
		assertNull(DocWriter.create("#version 300 es /* a\nx;\n", "d"));
		// A rule has no words: no description would be found.
		assertNull(DocWriter.create("x;\n", "---"));
	}

	@Test
	public void removingOneJoinsNoCodeLines() {
		writes("#define B 1 \\\n/// a\n#ifdef X\n", "",
				"#define B 1 \\\n\n#ifdef X\n");
		writes("#define B 1 \\\r\n/// a\r\n\r\nx;", "",
				"#define B 1 \\\r\n\r\nx;");
	}

	// Timed with much room: each took seconds, or ran out of memory.
	@Test(timeout = 5_000)
	public void largeCommentsTakeNoSquareOfTheirSize() {
		for (String text : new String[]{
				"/** a" + " ".repeat(1 << 18) + "b */\n\n",
				"/** a " + "*".repeat(1 << 16) + " b */\n\n",
				"/// w a b\n///\n".repeat(20_000) + "\n",
				"/// > w a b\n".repeat(20_000) + "\n"}) {
			int[] range = only(text);
			String markdown = DocWriter.read(text, range[0], range[1]);
			DocWriter.write(text, range[0], range[1],
					"new\n\n" + markdown + "\n\nnew");
		}
		for (String comment : new String[]{"/** a */\n", "/** a */\n// b\n"}) {
			for (String end : new String[]{"x;\n", "\nx;\n"}) {
				String text = comment.repeat(20_000) + end;
				GlslKnowledge.descriptions(ShaderTree.read(text), text);
			}
		}
	}

	@Test
	public void umlautsAndCrlfAndTabsAndNoNewlineAtTheEnd() {
		writes("/// Über 😀\r\n\r\n" + MAIN, "Über 😀\n\nÄ",
				"/// Über 😀\r\n///\r\n/// Ä\r\n\r\n" + MAIN);
		writes("\t\t/// a", "a\n\nb", "\t\t/// a\n\t\t///\n\t\t/// b");
		writes("x\r\n/** a */", "a\n\nb", "x\r\n/** a\r\n *\r\n * b\r\n */");
	}

	@Test
	public void emptiedItGoes() {
		writes("/// a\n/// b\n\n" + MAIN, " \n\n", MAIN);
		writes("x;\n\n\t/** a */\n\ny;\n", "", "x;\n\ny;\n");
		writes("x;\n/// a\ny;\n", "", "x;\ny;\n");
		writes("x;\n/// a", "", "x;\n");
		writes("/// a\r\n\r\ny;", "", "y;");
	}

	@Test
	public void aNewOneStandsOnTheFirstLineOrBelowVersion() {
		creates("", "a", "/// a\n");
		creates(MAIN, "a", "/// a\n\n" + MAIN);
		creates("\nx", "a", "/// a\n\nx");
		creates("#version 300 es\nout vec4 c;\n", "a\n\nb",
				"#version 300 es\n/// a\n///\n/// b\n\nout vec4 c;\n");
		creates("#version 300 es", "a", "#version 300 es\n/// a\n");
		creates("// (c)\n\n  #  version 300 es\r\nx\r\n", "a",
				"// (c)\n\n  #  version 300 es\r\n/// a\r\n\r\nx\r\n");
		creates("/* #version */\nx", "a", "/// a\n\n/* #version */\nx");
		creates("\uFEFFx", "a", "\uFEFF/// a\n\nx");
		creates("uniform float x;", "a", "/// a\n\nuniform float x;");
		assertNull(DocWriter.create(MAIN, " \n"));
	}

	@Test
	public void aFileOfTwentyThousandLines() {
		StringBuilder sb = new StringBuilder("/// a\n\n");
		for (int i = 0; i < 20000; ++i) {
			sb.append("uniform float u").append(i).append(";\n");
		}
		String text = sb.append("\n/// z\n").toString();
		List<int[]> ranges = GlslKnowledge.descriptions(
				ShaderTree.read(text), text);
		assertEquals(2, ranges.size());
		int[] last = ranges.get(1);
		assertEquals(text.replace("/// z", "/// y"), apply(text,
				DocWriter.write(text, last[0], last[1], "y")));
	}

	// Random text in every style: what is written is one comment that reads
	// as written, with the code as it was.
	@Test
	public void whatIsWrittenReadsBack() {
		String[] words = {"a", "bb", "Über", "*/", "/*", "-", "*", "#", "1.",
				">", "`x`", "@param", "\\", "|", "```", "longerword", "/",
				"**b**"};
		String[] starts = {"", "", "- ", "# ", "> ", "@return "};
		String[] comments = {"/// a", "//! a", "/** a */", "/**\n * a\n */",
				"/**\n a\n*/", "\t/*!\n\t * a\n\t */"};
		Random random = new Random(3);
		for (int round = 0; round < 3000; ++round) {
			StringBuilder markdown = new StringBuilder();
			for (int i = 0, n = 1 + random.nextInt(4); i < n; ++i) {
				markdown.append(i > 0 ? "\n\n" : "")
						.append(starts[random.nextInt(starts.length)])
						.append("w");
				for (int k = random.nextInt(16); k > 0; --k) {
					markdown.append(' ')
							.append(words[random.nextInt(words.length)]);
				}
			}
			String comment = comments[random.nextInt(comments.length)];
			String text = comment + "\n\n" + MAIN;
			int[] range = only(text);
			String written = apply(text, DocWriter.write(text, range[0],
					range[1], markdown.toString()));
			assertTrue(written, written.endsWith("\n\n" + MAIN));
			String once = read(written);
			// What was taken out stays out: from then on nothing changes.
			int[] again = only(written);
			assertNull(written, DocWriter.write(written, again[0], again[1],
					once));
			if (!markdown.toString().matches("(?s).*([\\\\/*]).*")) {
				assertEquals(written, markdown.toString(), once);
			}
		}
	}

	// Every comment of every example, plain ones too, is read and written
	// without a byte changed, and a paragraph added to it leaves the lines
	// it had.
	@Test
	public void theCommentsOfTheExamples() throws IOException {
		int comments = 0;
		int files = 0;
		for (File file : sources(ExamplesTest.folder())) {
			String text = new String(Files.readAllBytes(file.toPath()),
					StandardCharsets.UTF_8);
			++files;
			for (CommentScan.Comment comment : new CommentScan(text).comments) {
				int start = comment.start;
				int end = comment.end;
				String markdown = DocWriter.read(text, start, end);
				assertNull(file + " " + start,
						DocWriter.write(text, start, end, markdown));
				if (markdown.isEmpty() || markdown.contains("```")) {
					continue;
				}
				++comments;
				String longer = apply(text, DocWriter.write(text, start, end,
						markdown + "\n\nz"));
				int grown = end + longer.length() - text.length();
				String back = apply(longer, DocWriter.write(longer, start,
						grown, markdown));
				if (!text.substring(start, end).matches("(?s)/\\*[^\n]*\\*/")) {
					assertEquals(file + " " + start, text, back);
				}
			}
			// A new description comes and goes without a trace.
			String created = apply(text, DocWriter.create(text, "a\n\nb"));
			List<int[]> found = GlslKnowledge.descriptions(
					ShaderTree.read(created), created);
			assertTrue(file.toString(), !found.isEmpty());
			int[] range = found.get(0);
			assertEquals("a\n\nb", DocWriter.read(created, range[0], range[1]));
			String removed = apply(created,
					DocWriter.write(created, range[0], range[1], ""));
			// Right under "#version" the new empty line stays.
			assertEquals(file.toString(), text, removed.equals(text) ? removed
					: removed.replaceFirst("(#version 300 es\n)\n", "$1"));
		}
		assertTrue(files + " " + comments, files > 30 && comments > 100);
	}

	private static List<File> sources(File folder) {
		List<File> sources = new ArrayList<>();
		File[] files = folder.listFiles();
		for (File file : files == null ? new File[0] : files) {
			if (file.isDirectory()) {
				sources.addAll(sources(file));
			} else if (file.getName().endsWith(".frag") ||
					file.getName().endsWith(".glsl")) {
				sources.add(file);
			}
		}
		return sources;
	}

	// The range of the only comment in text.
	private static int[] only(String text) {
		List<CommentScan.Comment> all = new CommentScan(text).comments;
		int start = all.get(0).start;
		CommentScan.Comment last = all.get(all.size() - 1);
		return new int[]{start, last.end};
	}

	private static String read(String text) {
		int[] range = only(text);
		return DocWriter.read(text, range[0], range[1]);
	}

	private static void reads(String comment, String markdown) {
		assertEquals(comment, markdown, read(comment));
	}

	private static void writes(String text, String markdown, String expected) {
		int[] range = only(text);
		assertEquals(expected, apply(text,
				DocWriter.write(text, range[0], range[1], markdown)));
	}

	private static void creates(String text, String markdown,
			String expected) {
		assertEquals(expected, apply(text, DocWriter.create(text, markdown)));
	}

	private static String apply(String text, DocWriter.Edit edit) {
		return edit == null ? text : text.substring(0, edit.from()) +
				edit.text() + text.substring(edit.to());
	}
}
