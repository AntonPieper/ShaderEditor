package de.markusfisch.android.shadereditor.syntax;

import static org.junit.Assert.assertEquals;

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
			"/// " + "wort ".repeat(40) + "\n/// " + "wort ".repeat(7)};
	private static final String[] TYPED = {"a", " ", "-", "*", "/", "\\",
			"@", "#", "wort ", "\ud83d\ude00", "\u05d0", "\t", "@param "};
	private static final String[] PASTED = {"b\nc", "/// b\n///\n/// c",
			"*/ b\n*/", "b\\\n\\", "/", "\n", "- b\n- c\n", "```\nb\n```",
			"wort ".repeat(30) + "\n\n> " + "wort ".repeat(30)};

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
				DocEdit.Edit edit;
				if (what == 0) {
					edit = lines.enter(at);
				} else if (what == 1) {
					edit = lines.erase(at - 1, at, true);
					int from = at - (at > 1 && Character.isLowSurrogate(
							s.charAt(at - 1)) ? 2 : 1);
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
				for (int k = 0; k < 60; ++k) {
					lines = new DocEdit(next);
					DocEdit.Edit more = k == 0 && caret > -1
							? lines.mend(before, caret) : null;
					more = more == null && caret > -1 ? lines.guard(caret)
							: more;
					more = more == null && what > 1 ? lines.tidy(caret) : more;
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
				check(did, DocEdit.is(next));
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

	// One key or paste with all it brings; | is the caret.
	private static String after(String marked, String key) {
		int at = marked.indexOf('|');
		String s = marked.replace("|", "");
		DocEdit lines = new DocEdit(s);
		DocEdit.Edit edit = key.equals("\n") ? lines.enter(at)
				: key.isEmpty() ? lines.erase(at - 1, at, true)
				: put(lines, key, at);
		edit = edit != null ? edit : new DocEdit.Edit(at - 1, at, "", at - 1);
		for (boolean begins = true; edit != null; begins = false) {
			s = apply(s, edit);
			at = edit.caret();
			DocEdit now = new DocEdit(s);
			edit = begins ? now.mend(lines, at) : null;
			edit = edit == null ? now.guard(at) : edit;
			edit = edit == null && key.trim().length() > 0
					? now.tidy(at) : edit;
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
