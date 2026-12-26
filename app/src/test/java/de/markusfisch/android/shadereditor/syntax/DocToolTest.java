package de.markusfisch.android.shadereditor.syntax;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.MarkdownTool;

public class DocToolTest {
	private static String apply(String s, DocTool tool) {
		for (Document.Change change : tool.changes()) {
			int to = change.start() + change.removed().length();
			assertEquals(change.removed().toString(),
					s.substring(change.start(), to));
			s = s.substring(0, change.start()) + change.inserted() +
					s.substring(to);
		}
		return s;
	}

	// Of before, with | as the caret or a selection between two; null where
	// the tool does nothing.
	private static String used(MarkdownTool tool, String before) {
		int from = before.indexOf('|');
		int to = before.lastIndexOf('|');
		String s = before.replace("|", "");
		DocTool used = DocTool.of(tool, s, new Document.Selection(from,
				to > from ? to - 1 : from));
		return used == null ? null : apply(s, used);
	}

	@Test
	public void whatWouldLeaveNoWholeCommentIsNotDone() {
		// To the compiler the line below is one of the comment.
		String code = "\\\nfloat f(float a) {}";
		assertNull(used(MarkdownTool.LIST, "/// - a\n/// - b|" + code));
		assertNull(used(MarkdownTool.HEADING, "/// a|\n/// b" + code));
		assertNull(used(MarkdownTool.LIST, "/// - a\n/// - b|\\\n"));
		String full = "/// - " + "wort ".repeat(797) + "\n/// - b|";
		assertTrue(full.length() <= DocComment.LONGEST);
		assertNull(used(MarkdownTool.LIST, full));
	}

	@Test
	public void aStarIsNoneOfTheBlocks() {
		assertEquals("/** **text** */", used(MarkdownTool.BOLD,
				"/**|text|*/"));
		assertEquals("/** **text** */", used(MarkdownTool.BOLD,
				"/** |text|*/"));
		assertEquals("/** **text** */", used(MarkdownTool.BOLD,
				"/** te|xt */"));
		assertEquals("/**\n * eins\n * **zwei** */", used(MarkdownTool.BOLD,
				"/**\n * eins\n * zw|ei*/"));
		assertEquals("/** **a** /b */", used(MarkdownTool.BOLD,
				"/** |a|/b */"));
		assertEquals("///**a**", used(MarkdownTool.BOLD, "///|a|"));
	}

	@Test
	public void itemsAndHeadingsStayApart() {
		assertEquals("///\n/// a\n///\n/// b\n///\n/// - c",
				used(MarkdownTool.LIST, "///|\n/// - a\n/// - b|\n/// - c"));
		assertEquals("/**\n  a\n\n  b\n*/", used(MarkdownTool.LIST,
				"/**\n  |- a\n  - b|\n*/"));
		assertNull(used(MarkdownTool.LIST, "/// # Ti|tel\n/// Text"));
		assertNull(used(MarkdownTool.LIST, "/// > a|"));
		assertEquals("/// # Titel\n/// - Text", used(MarkdownTool.LIST,
				"/// # Titel\n/// Te|xt"));
	}

	@Test
	public void aHeadingTakesThePlaceOfAnItem() {
		assertEquals("/// - a\n/// ## b c\n/// - d", used(
				MarkdownTool.HEADING, "/// - a\n/// - b|\n///   c\n/// - d"));
	}

	@Test
	public void theMarkOfALineStaysOne() {
		assertEquals("/// text mehr", used(MarkdownTool.LIST,
				"/// -\n///   te|xt mehr"));
		assertEquals("/// a\n///\n/// b", used(MarkdownTool.LIST,
				"/// 1.\n/// |a\n/// 2.\n/// b|"));
		assertEquals("/**\n * text\n */", used(MarkdownTool.LIST,
				"/**\n * -\n *   te|xt\n */"));
		for (String mark : new String[]{"- ", "> ", "# ", "- # "}) {
			assertEquals("/// " + mark + "**eins** zwei", used(
					MarkdownTool.BOLD, "/// |" + mark + "eins zwei"));
		}
	}

	private static String caretIn(MarkdownTool tool, String before) {
		int at = before.indexOf('|');
		DocTool used = DocTool.of(tool, before.replace("|", ""),
				new Document.Selection(at, at));
		int now = used.selection().head();
		String s = apply(before.replace("|", ""), used);
		return s.substring(0, now) + "|" + s.substring(now);
	}

	@Test
	public void wordsGoBehindTheMarkThatWasPut() {
		assertEquals("/** Eins\n *\n * - | */", caretIn(MarkdownTool.LIST,
				"/** Eins\n *\n * |*/"));
		assertEquals("/** Eins\n *\n * ## | */", caretIn(
				MarkdownTool.HEADING, "/** Eins\n *\n * |*/"));
		assertEquals("/** Eins\n *\n * - | */", caretIn(MarkdownTool.LIST,
				"/** Eins\n *\n * | */"));
		assertEquals("/// |", caretIn(MarkdownTool.BOLD, "/// **|**"));
		assertEquals("/// - **|**", caretIn(MarkdownTool.LIST,
				"/// **|**"));
		assertNull(used(MarkdownTool.BOLD, "/// ```\n/// **|**\n/// ```"));
	}

	private static String letters(String s) {
		return s.replaceAll("[^\\p{L}]", "");
	}

	// Any tool at any place: the comment stays a whole one of the same words.
	@Test
	public void anyToolAnywhereLeavesAComment() {
		String[] begins = {"/// ", "///", "//! ", "/// - ", "/// # ",
				"/// > ", "/// 1. ", "///   ", "/// @param p "};
		String[] inside = {" * ", " *", "  ", " * - ", " * # ", " * > ",
				"\t", " * @return "};
		String[] words = {"", "", "eins", "**zwei** drei", "vier `f` g",
				"[a](b) c", "a*b/c", "*", "x\\", "```", "ö ü /", "| a |"};
		int used = 0;
		for (int seed = 0; seed < 40_000; ++seed) {
			Random random = new Random(seed);
			boolean block = random.nextBoolean();
			String[] marks = block ? inside : begins;
			StringBuilder sb = new StringBuilder(!block ? ""
					: random.nextBoolean() ? "/**" : "/** eins");
			for (int n = random.nextInt(5); n >= 0; --n) {
				sb.append(sb.length() > 0 ? "\n" : "")
						.append(marks[random.nextInt(marks.length)])
						.append(words[random.nextInt(words.length)]);
			}
			sb.append(!block ? "" : random.nextBoolean() ? "\n */" : "*/");
			String s = sb.toString();
			if (!new DocEdit(s).isWhole()) {
				continue;
			}
			for (int step = 0; step < 4; ++step) {
				DocEdit lines = new DocEdit(s);
				int from = lines.near(random.nextInt(s.length() + 1));
				int to = random.nextBoolean() ? from
						: lines.near(random.nextInt(s.length() + 1));
				MarkdownTool tool = MarkdownTool.values()[random.nextInt(5)];
				DocTool did = DocTool.of(tool, s,
						new Document.Selection(from, to));
				if (did == null) {
					continue;
				}
				String now = apply(s, did);
				String what = seed + " " + tool + " " + from + " " + to +
						"\n" + s + "\n->\n" + now;
				DocEdit after = new DocEdit(now);
				assertTrue(what, after.isWhole());
				if (tool != MarkdownTool.LINK) {
					assertEquals(what, letters(s), letters(now));
				}
				// The caret is where one can be, or with no word between.
				int head = did.selection().head();
				int near = after.near(head);
				assertEquals(what + " at " + head, "", letters(
						now.substring(Math.min(head, near),
								Math.max(head, near))));
				++used;
				s = now;
			}
		}
		assertTrue("" + used, used > 10_000);
	}
}
