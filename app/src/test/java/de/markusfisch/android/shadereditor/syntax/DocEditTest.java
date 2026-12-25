package de.markusfisch.android.shadereditor.syntax;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

public class DocEditTest {
	private static final String[] COMMENTS = {
			"/// **a**, b\n/// c `d` e\n///\n/// f",
			"/// a\n///\n/// - b\n///   c\n/// - d\n///\n/// 1. e\n/// 2. f",
			"/// # a\n/// b\n/// @param p c\n/// d\n/// @return e",
			"/**\n * a **b**\n *\n * - c\n * d\n */", "/** a */",
			"\t//! a\n\t//! b", "/// ```\n/// a b\n/// ```\n/// c",
			"/// a\n///\n///\n///\n/// b", "/// > a\n/// > b", "/// a\\",
			"/// \u05e9\u05dc\u05d5\u05dd a \ud83d\ude00 b\n///\n/// c\td",
			"/*! a\n    b\n\n    @param p c\n    @param q d */",
			"/// " + "wort ".repeat(40) + "\n/// " + "wort ".repeat(7),
			"/// | a | b |\n/// |---|---|\n/// | c | d |\n/// | e | f |\n" +
					"/// g\n///\n///     - h",
			"/**\n * a\n * ```\n * b\n *\n * c\n * ```\n * ```d``` e\n */"};
	private static final String[] TYPED = {"a", " ", "-", "*", "/", "\\",
			"@", "#", "wort ", "\ud83d\ude00", "\u05d0", "\t", "@param "};
	private static final String[] PASTED = {"b\nc", "/// b\n///\n/// c",
			"*/ b\n*/", "b\\\n\\", "/", "\n", "- b\n- c\n", "```\nb\n```",
			"wort ".repeat(30) + "\n\n> " + "wort ".repeat(30),
			"```\n```", "b\n```\nc",
			"* b\n* c", "    ```\n    b\n    ```\n"};

	private static String apply(String s, DocEdit.Edit edit) {
		int to = Math.min(s.length(), edit.to());
		return s.substring(0, Math.min(edit.from(), to)) + edit.text() +
				s.substring(to);
	}

	private static DocEdit.Edit put(DocEdit lines, String text, int at) {
		String put = text.contains("\n") ? lines.inserted(text, at) : text;
		return new DocEdit.Edit(at, at, put, at + put.length());
	}

	// Any key or paste at any place: a comment stays one or goes as a whole,
	// no word is lost, and the caret is where one can be.
	@Test
	public void whateverIsPressedACommentStaysOne() {
		for (int seed = 0; seed < 20_000; ++seed) {
			Random random = new Random(seed);
			String s = COMMENTS[seed % COMMENTS.length];
			StringBuilder did = new StringBuilder("seed " + seed);
			for (int i = 0; i < 25; ++i) {
				DocEdit lines = new DocEdit(s);
				int to = random.nextInt(s.length() + 1);
				// No place is inside of a character.
				to -= to > 0 && Character.isHighSurrogate(s.charAt(to - 1))
						? 1 : 0;
				int at = lines.near(to);
				did.append("\n").append(s).append(" at ").append(at);
				check(did, at == lines.stop(at, true) &&
						at == lines.stop(at, false));
				int what = random.nextInt(9) == 0 ? 4 : random.nextInt(4);
				boolean backward = random.nextInt(3) > 0;
				DocEdit.Edit edit;
				if (what == 0) {
					edit = lines.enter(at);
				} else if (what == 1) {
					int from = at - (!backward ? 0 : at > 1 &&
							Character.isLowSurrogate(s.charAt(at - 1))
							? 2 : 1);
					at = backward ? at : Math.min(s.length(),
							s.offsetByCodePoints(at, at < s.length() ? 1 : 0));
					edit = lines.erase(from, at, backward);
					edit = edit != null ? edit
							: new DocEdit.Edit(from, at, "", from);
				} else {
					String[] all = what == 4 ? PASTED : TYPED;
					edit = put(lines, all[random.nextInt(all.length)], at);
				}
				if (edit.to() > s.length()) {
					break;
				}
				String next = apply(s, edit);
				if (what < 2) {
					int erased = what == 1 && edit.to() - edit.from() == 1 &&
							at > 0 && Character.isLetter(s.charAt(at - 1))
							? 1 : 0;
					check(did, letters(s) - erased == letters(next));
				}
				int caret = edit.caret();
				DocEdit before = lines;
				DocEdit was = before;
				int wide = lines.widest();
				for (int k = 0; k < 60; ++k) {
					lines = new DocEdit(next);
					DocEdit.Edit more = k == 0 && caret > -1
							? lines.mend(before, caret) : null;
					more = more == null && caret > -1 ? lines.guard(caret)
							: more;
					if (more == null && caret > -1) {
						more = what > 1 ? lines.tidy(caret, wide, was)
								: was == null ? null
								: lines.fill(caret, wide, was);
						was = null;
					}
					if (more == null) {
						break;
					}
					check(did, k < 59);
					next = apply(next, more);
					caret = more.caret();
				}
				if (next.trim().matches("///+ ?/+.*|/\\*[*!]*/?")) {
					// A line of slashes, which the view shows as it is.
					break;
				}
				did.append(" key ").append(what).append(" -> ").append(next);
				check(did, DocEdit.is(next) && (next.isEmpty() ||
						next.charAt(next.length() - 1) != '\\'));
				if (caret > -1 && what < 4) {
					// Blanks left at the start of a line are its indent.
					int near = new DocEdit(next).near(caret);
					check(did, near >= caret &&
							next.substring(caret, near).trim().isEmpty());
				}
				s = next;
			}
		}
	}

	private static final String DELETE = "\u007f";

	// One key or paste with all it brings; | is the caret.
	private static String after(String marked, String key) {
		int at = marked.indexOf('|');
		String s = marked.replace("|", "");
		DocEdit lines = new DocEdit(s);
		DocEdit.Edit edit = key.equals("\n") ? lines.enter(at)
				: key.isEmpty() ? lines.erase(at - 1, at, true)
				: key.equals(DELETE) ? lines.erase(at, at + 1, false)
				: put(lines, key, at);
		int erased = key.equals(DELETE) ? at : at - 1;
		edit = edit != null ? edit : new DocEdit.Edit(erased, erased + 1, "",
				erased);
		int wide = lines.widest();
		DocEdit was = lines;
		for (boolean begins = true; edit != null; begins = false) {
			s = apply(s, edit);
			at = edit.caret();
			DocEdit now = new DocEdit(s);
			edit = begins ? now.mend(lines, at) : null;
			edit = edit == null ? now.guard(at) : edit;
			if (edit == null && at > -1) {
				edit = key.trim().length() > 0 && !key.equals(DELETE)
						? now.tidy(at, wide, was)
						: was == null ? null : now.fill(at, wide, was);
				was = null;
			}
		}
		return at < 0 ? s + "|" : s.substring(0, at) + "|" + s.substring(at);
	}

	@Test
	public void enterInAParameterBeginsAParagraph() {
		String tags = "/// @param p the| place\n/// @param q r";
		assertEquals("/// @param p the\n///\n/// |place\n/// @param q r",
				after(tags, "\n"));
		String last = "/// @param p a|\n/// @param q r";
		String entered = "/// @param p a\n///\n/// |\n///\n/// @param q r";
		assertEquals(entered, after(last, "\n"));
		assertEquals("and back", last, after(entered, ""));
		assertEquals("a whole word", entered.replace("|", "new|"),
				after(entered, "new"));
		assertEquals("the next one stands with the others",
				"/// @param p a\n/// @param |\n/// @param q r",
				after(entered, "@param "));
	}

	@Test
	public void leavingWithEnterTakesInNoCode() {
		assertEquals("/// a\\ |", after("/// a\\\n///\n/// |", "\n"));
	}

	@Test
	public void erasingAnEmptyParagraphJoinsNothing() {
		String empty = "/// a\n///\n/// |\n///\n/// b";
		String gone = "/// a\n///\n/// |b";
		assertEquals(gone, after(empty, DELETE));
		assertEquals(gone, after("/// a\n///\n///\n///\n/// |b", ""));
		String tags = "/// @param p a\n/// |@param q b";
		assertEquals(tags, after("/// @param p a\n///\n/// |\n///\n" +
				"/// @param q b", DELETE));
		assertEquals(tags, after("/// @param p a\n///\n///\n///\n" +
				"/// |@param q b", ""));
	}

	@Test
	public void nothingIsJoinedToAFenceOrARow() {
		String code = "/// a\n/// ```\n/// b\n///\n/// c\n/// ```|\n/// d";
		assertEquals(code, after(code, DELETE));
		assertEquals(code, after(code.replace("|", "").replace("d", "|d"),
				""));
		String above = "/// a|\n/// ```\n/// b\n/// ```";
		assertEquals(above, after(above, DELETE));
		assertEquals("/// ```\n/// a|b\n/// ```",
				after("/// ```\n/// a\n/// |b\n/// ```", ""));
		assertEquals("/// ```|\n/// b\n/// ```",
				after("/// ```\n/// |\n/// b\n/// ```", ""));
		String table = "/// | a |\n/// | b |\n///\n/// c";
		int c = table.indexOf('c');
		assertEquals("only the caret goes up", new DocEdit.Edit(c - 9, c - 9,
				"", c - 9), new DocEdit(table).erase(c - 1, c, true));
	}

	@Test
	public void enterInATableMakesARow() {
		String table = "/// <a>\n/// <->\n/// <b>";
		assertEquals("/// <a>\n/// <->\n/// < |\n/// <b>",
				row(table.replace("a>", "a>#")));
		assertEquals("/// <a>\n/// <->\n/// < |\n/// <b>",
				row(table.replace("/// <b", "/// #<b")));
		assertEquals("/// <a>\n/// <->\n/// <b>\n///\n/// |",
				row(table + "#"));
	}

	// Enter at #, with < and > for the bars of a table.
	private static String row(String s) {
		int at = s.indexOf('#');
		s = s.replace("#", "").replace('<', '|').replace('>', '|');
		DocEdit.Edit edit = new DocEdit(s).enter(at);
		s = apply(s, edit);
		String bars = s.substring(0, edit.caret()) + "#" +
				s.substring(edit.caret());
		StringBuilder sb = new StringBuilder();
		for (String line : bars.split("\n")) {
			line = line.replaceFirst("\\|", "<").replace('|', '>');
			sb.append(sb.length() > 0 ? "\n" : "").append(line);
		}
		return sb.toString().replace('#', '|');
	}

	@Test
	public void onlyALineThatGrewWiderIsBroken() {
		String line = "/// Returns the distance to a sphere of radius r at " +
				"the origi";
		assertEquals(line + "n|", new StringBuilder(after(
				line + "n|", "")).insert(line.length(), "n").toString());
		DocEdit before = new DocEdit(line + "n");
		assertEquals(null, before.tidy(line.length() + 1, before.widest(),
				before));
		assertEquals(line.replace(" the origi", "\n/// the originx|"),
				after(line + "n|", "x"));
	}

	// The examples of EDITOR.md, 4.3.
	@Test
	public void aWordTooManyGoesOnToTheNextLine() {
		assertEquals("the last line takes it",
				"/// A circle with a very soft| edge that\n" +
						"/// fades out to all sides.\n///\n/// More.",
				after("/// A circle with a very| edge that fades\n" +
						"/// out to all sides.\n///\n/// More.", " soft"));
		assertEquals("as far down as there is no room, and no further",
				"/// one two three four| five six seven eight\n" +
						"/// nine ten eleven twelve thirteen fourteen\n" +
						"/// fifteen sixteen\n/// end of it",
				after("/// one two three| five six seven eight nine\n" +
						"/// ten eleven twelve thirteen fourteen\n" +
						"/// fifteen sixteen\n/// end of it", " four"));
		assertEquals("a new last line has two words",
				"/// one two three four five six seven\n" +
						"/// eight nine|",
				after("/// one two three four five six seven eight|",
						" nine"));
		assertEquals("in the marks of an item",
				"/// - one two three four| five six seven\n" +
						"///   eight nine ten\n/// - b",
				after("/// - one two three| five six seven eight\n" +
						"///   nine ten\n/// - b", " four"));
		assertEquals("in the indent of a parameter's text",
				"/// @param p one two three four| five six\n" +
						"///   sevens eight",
				after("/// @param p one two three| five six sevens\n" +
						"///   eight", " four"));
		assertEquals("a backslash stays at the end of its line",
				"/// one two three four| five six seven\n" +
						"/// eight nine\\\n/// ten",
				after("/// one two three| five six seven eight nine\\\n" +
						"/// ten", " four"));
		assertEquals("a line left with one word is filled",
				"/// one two three\n/// four| six seven\n/// eight nine",
				after("/// one two three\n/// four 5|\n/// six seven\n" +
						"/// eight nine", "").replace("four |", "four|"));
	}

	@Test
	public void aLineLeftWithOneWordIsFilledFromBesideIt() {
		assertEquals("the last goes on the one above",
				"/// one two three |four", after(
						"/// one two three\n/// x| four", "").replace(
						"| four", "|four"));
		assertEquals("behind Enter", "/// a\n///\n/// |b c d",
				after("/// a| b\n/// c d", "\n"));
		assertEquals("one that was there stays",
				"/// Title:|\n/// the text of it",
				after("/// Title|\n/// the text of it", ":"));
		assertEquals("one too long has no other way",
				"/// one two\n/// " + "x".repeat(50) + "|", after(
						"/// one two\n/// " + "x".repeat(49) + "|", "x"));
	}

	// Words typed, taken and parted anywhere in a paragraph, against a list
	// of them: none is lost or joined, no line is too wide and none has one
	// word, and what is above the line written in stays.
	@Test
	public void aParagraphStaysFilled() {
		String[][] marks = {{"/// ", "/// "}, {"/**\n * ", " * "},
				{"\t//! ", "\t//! "}, {"/// - ", "///   "},
				{"/// @param p ", "/// "}, {"/// > ", "/// > "}};
		for (int seed = 0; seed < 3_000; ++seed) {
			Random random = new Random(seed);
			String[] mark = marks[seed % marks.length];
			StringBuilder sb = new StringBuilder(mark[0]);
			for (int i = 0, n = 8 + random.nextInt(40), width = 0; i < n;
					++i) {
				String word = "abcdefghij".substring(random.nextInt(9));
				boolean breaks = width > 0 && width + word.length() > 36 &&
						i < n - 1;
				sb.append(i == 0 ? "" : breaks ? "\n" + mark[1] : " ")
						.append(word);
				width = (breaks ? 0 : width + 1) + word.length();
			}
			String s = sb + (mark[0].startsWith("/**") ? "\n */" : "");
			int widest = new DocEdit(s).widest();
			for (int i = 0; i < 30; ++i) {
				DocEdit lines = new DocEdit(s);
				int at = lines.near(random.nextInt(s.length() + 1));
				if (lines.itemAt(at) > at || at < mark[0].length()) {
					continue;
				}
				boolean types = random.nextInt(3) > 0;
				String key = types ? new String[]{" new ", "x", " an other"}
						[random.nextInt(3)] : "";
				String marked = s.substring(0, at) + "|" + s.substring(at);
				if (!types && s.charAt(at - 1) <= ' ') {
					continue;
				}
				String next = after(marked, key);
				String did = "seed " + seed + "\n" + marked + "\n[" + key +
						"] ->\n" + next;
				String plain = types ? marked.replace("|", key + "|")
						: s.substring(0, at - 1) + "|" + s.substring(at);
				assertEquals(did, read(plain), read(next));
				int line = s.substring(0, at).split("\n", -1).length - 1;
				String[] before = s.split("\n");
				s = next.replace("|", "");
				String[] all = s.split("\n");
				for (int n = 0; n < Math.min(line - 1, all.length); ++n) {
					assertEquals(did, before[n], all[n]);
				}
				DocEdit now = new DocEdit(s);
				for (String one : all) {
					String words = one.replaceFirst(
							"^\\s*(//[/!]|/\\*\\*|\\*/?)\\s*[->]?", "").trim();
					assertTrue(did, one.length() < 60 && (words.isEmpty() ||
							words.contains(" ") || read(s).length() < 24));
				}
				assertTrue(did, now.widest() <=
						Math.max(40, widest));
			}
		}
	}

	// Its words, with the caret between them where it is.
	private static String read(String s) {
		return s.replaceAll("(?m)^[\\t ]*(//[/!]|/\\*\\*|\\*/|\\*)[ \\t]*>?",
				" ").replaceAll("\\s+", " ").replace(" |", "|")
				.replace("| ", "|").trim();
	}

	@Test
	public void whatIsNoFenceIsText() {
		assertEquals("/// ```a``` b\n///\n/// |c",
				after("/// ```a``` b| c", "\n"));
		assertEquals("/// - a\n///\n///     - b\n///     - |",
				after("/// - a\n///\n///     - b|", "\n"));
		String four = "/// ````\n/// ```\n/// a|\n/// ````";
		assertEquals(four.replace("|", "\n/// |"), after(four, "\n"));
	}

	@Test
	public void aPastedFenceHasItsOwnLines() {
		assertEquals("/// a \n/// ```\n/// b\n/// ```\n/// |c",
				after("/// a |c", "```\nb\n```"));
		assertEquals("/**\n * a\n * - b|\n */", after("/**\n * |\n */",
				"/**\n * a\n * - b\n */"));
	}

	@Test
	public void aQuoteGoesOnInItsMarks() {
		assertEquals("/// > a\n///\n/// > |b", after("/// > a| b", "\n"));
	}

	@Test
	public void noCaretIsInsideACharacter() {
		DocEdit lines = new DocEdit("/// \ud83d\ude00a");
		assertEquals(4, lines.near(5));
		assertEquals(6, lines.stop(5, true));
		assertEquals(4, lines.stop(5, false));
	}

	@Test
	public void aCopiedParagraphIsOneLine() {
		String s = "/// a **b**\n/// c\n///\n/// - d\n///   e\n/// - f\n" +
				"/// > g\n/// > h\n/// ```\n/// i\n///  j\n/// ```";
		assertEquals("a **b** c\n\n- d e\n- f\n> g h\n```\ni\n j\n```",
				new DocEdit(s).copied(4, s.length()));
		assertEquals("b** c", new DocEdit(s).copied(s.indexOf('b'),
				s.indexOf('c') + 1));
		String block = "/**\n * a\n * b\n */";
		assertEquals("a b", new DocEdit(block).copied(0, block.length()));
	}

	@Test
	public void aLongPastedLineIsBrokenButNoCode() {
		String words = "wort ".repeat(20).trim();
		String line = "/// " + "wort ".repeat(8).trim();
		assertEquals("/// a\n" + line + "\n" + line + "\n" +
						"/// wort wort wort wort\n/// ```\n/// " + words +
						"\n/// ```|",
				after("/// a|", "\n" + words + "\n```\n" + words + "\n```"));
		assertEquals("/// - wort wort wort wort wort wort wort\n" +
						"///   wort wort wort wort wort\n/// b|",
				after("/// |", "- " + "wort ".repeat(12).trim() + "\nb"));
	}

	@Test
	public void nothingPastedEndsTheComment() {
		assertEquals("/** a* /b* /\n * c| */", after("/** a|*/",
				"*/b*/\nc").replace("|*/", "| */"));
		assertEquals("/** a* /|b */", after("/** a*|b */", "/"));
		assertEquals("/// a\n/// b|", after("/// |", "a\\\nb\\"));
	}

	@Test
	public void joiningLinesOfABlockMakesNoItem() {
		String two = "/**\n * a\n * b\n */";
		assertEquals("/**\n * a|b\n */",
				after(two.replace("b", "|b"), ""));
		assertEquals("/**\n * a|b\n */",
				after(two.replace("a", "a|"), DELETE));
		assertEquals("/**\n * a|\n */",
				after("/**\n * a\n *\n * |\n */", ""));
		assertEquals("/**\n * |b\n */",
				after("/**\n * |\n *\n * b\n */", DELETE));
		// But a star that was a word does not become the mark.
		assertEquals("/*! a\n   * |* b */",
				after("/*! a\n   x|* b */", ""));
	}

	@Test
	public void aFencePastedBesideCodeIsClosed() {
		String fence = "```\ny\n```";
		assertEquals("/// ```\n/// y\n/// ```\n/// |<b>h</b>\n///\n/// z",
				after("/// |<b>h</b>\n///\n/// z", fence));
		// At the bar that ends a row.
		String row = "/// | q |";
		assertEquals("\n/// ```\n/// y\n/// ```\n/// ",
				new DocEdit(row).inserted(fence, row.length() - 1));
		assertEquals("/// ```\n/// x\n/// ```\n/// ```\n/// y\n/// ```|",
				after("/// ```\n/// x\n/// ```|", fence));
	}

	@Test
	public void aFencePastedInAFenceIsItsCode() {
		String fence = "```glsl\ny\n```";
		String code = "/// ```\n/// a\n/// ```\n///\n/// z";
		assertEquals(code.replace("a", "a\n/// y|"),
				after(code.replace("a", "a|"), fence));
		assertEquals(code.replace("a", "y\n/// |a"),
				after(code.replace("a", "|a"), fence));
		assertEquals(code.replaceFirst("```", "```\n/// y|"),
				after(code.replaceFirst("```", "```|"), fence));
		// Also ticks that open nothing by themselves, and with a line's end.
		String z = "/// ```\n/// a\n/// |\n/// ```\n///\n/// z";
		assertEquals(z.replace("|",
				"- x\n///\n///     ```glsl\n///     y|"),
				after(z, "- x\n\n    ```glsl\n    y\n    ```"));
		assertEquals(code.replace("a", "y\n/// |a"),
				after(code.replace("a", "|a"), fence + "\n"));
		assertEquals(code.replace("a\n/// ", "a\n/// b\n/// c\n/// |"),
				after(code.replace("a\n/// ", "a\n/// |"), "b\nc"));
		String four = "/// ````\n/// a\n/// |\n/// ````";
		assertEquals("one that closes nothing stays", four.replace("|",
				"```glsl\n/// y\n/// ```|"), after(four, fence));
	}

	@Test
	public void ticksKeepTheirLine() {
		String code = "/// ```\n/// a\n/// ```\n///\n/// z";
		assertEquals("/// b\n/// c\n/// |" + code.substring(4),
				after("/// |" + code.substring(4), "b\nc"));
		assertEquals(code.replace("a\n/// ```",
				"a\n/// ```\n/// b\n/// c|"),
				after(code.replace("a\n/// ```", "a\n/// ```|"), "b\nc"));
	}

	@Test
	public void aBlockWithoutStarsGetsNone() {
		assertEquals("/**\n  a\n\n  - b\n  - c|\n*/",
				after("/**\n  a\n\n  |\n*/", "- b\n- c"));
		assertEquals("/**\n  a\n\n  * * b\n  * * c|\n*/",
				after("/**\n  a\n\n  |\n*/", "* b\n* c"));
	}

	@Test
	public void aBlankTypedAtTheEndMarkIsOfTheWords() {
		assertEquals("/** a | */", after("/** a|*/", " "));
		assertEquals("/**\n * a b | */",
				after("/**\n * a\n * |*/", "b "));
	}

	@Test
	public void aQuoteHasOneMark() {
		assertEquals("/// >> aaaaaaa bbbbbbbbb\n/// >ccccccccccccc ddddddd|",
				after("/// >> aaaaaaa bbbbbbbbb ccccccccccccc dddddd|", "d"));
		assertEquals(">> a > b", new DocEdit("/// >> a\n/// >> b")
				.copied(0, 20));
	}

	@Test
	public void aRuleHasItsLineForItself() {
		String rule = "/// a|\n/// ---\n/// b";
		assertEquals(rule, after(rule, DELETE));
		assertEquals(rule.replace("|", "").replace("---", "---|"),
				after(rule.replace("|", "").replace("b", "|b"), ""));
	}

	@Test
	public void noLineEndsWithABackslash() {
		assertEquals("/// aaaaaaaaaaaaa bbbbbbbbbbbbbbb\n/// ccc\\ dddddd|",
				after("/// aaaaaaaaaaaaa bbbbbbbbbbbbbbb ccc\\ ddddd|",
						"d"));
	}

	@Test
	public void whatPartsTwoParagraphsEndsWithNoBlank() {
		assertEquals("/** - d e\n * - \n *\n * |\n *\n * <b> */",
				after("/** - d e\n * - \n * |<b> */", "\n"));
	}

	private static void check(StringBuilder did, boolean holds) {
		if (!holds) {
			throw new AssertionError(did);
		}
	}

	private static int letters(String s) {
		int count = 0;
		for (int i = 0; i < s.length(); ++i) {
			count += Character.isLetter(s.charAt(i)) ? 1 : 0;
		}
		return count;
	}
}
