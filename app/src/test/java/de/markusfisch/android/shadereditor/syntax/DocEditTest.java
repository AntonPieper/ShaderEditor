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
			"/// a\n///\n///\n///\n/// b", "/// > a\n/// > b", "/// a\\"};

	private static String apply(String s, DocEdit.Edit edit) {
		int to = Math.min(s.length(), edit.to());
		return s.substring(0, Math.min(edit.from(), to)) + edit.text() +
				s.substring(to);
	}

	// Any key at any place: a comment stays one or goes as a whole, no word
	// is lost, and the caret is where one can be.
	@Test
	public void whateverIsPressedACommentStaysOne() {
		String[] typed = {"a", " ", "-", "*", "/", "\\", "@", "#", "wort "};
		for (int seed = 0; seed < 20_000; ++seed) {
			Random random = new Random(seed);
			String s = COMMENTS[seed % COMMENTS.length];
			StringBuilder did = new StringBuilder("seed " + seed);
			for (int i = 0; i < 25; ++i) {
				DocEdit lines = new DocEdit(s);
				int at = lines.near(random.nextInt(s.length() + 1));
				String said = did.append("\n").append(s.replace("\n", "|"))
						.append(" at ").append(at).toString();
				assertEquals(said, at, lines.stop(at, true));
				assertEquals(said, at, lines.stop(at, false));
				int what = random.nextInt(4);
				DocEdit.Edit edit;
				if (what == 0) {
					edit = lines.enter(at);
				} else if (what == 1) {
					edit = lines.erase(at - 1, at, true);
					edit = edit != null ? edit
							: new DocEdit.Edit(at - 1, at, "", at - 1);
				} else {
					String key = typed[random.nextInt(typed.length)];
					edit = new DocEdit.Edit(at, at, key, at + key.length());
				}
				if (edit.to() > s.length()) {
					break;
				}
				String next = apply(s, edit);
				if (what < 2) {
					assertEquals(said, letters(s) - (what == 1 && edit.to() -
							edit.from() == 1 && at > 0 &&
							Character.isLetter(s.charAt(at - 1)) ? 1 : 0),
							letters(next));
				}
				int caret = edit.caret();
				DocEdit before = lines;
				for (int k = 0; k < 20; ++k) {
					lines = new DocEdit(next);
					DocEdit.Edit more = k == 0 && caret > -1
							? lines.mend(before, caret) : null;
					more = more == null && caret > -1 ? lines.guard(caret)
							: more;
					more = more == null && what > 1 ? lines.tidy(caret) : more;
					if (more == null) {
						break;
					}
					assertTrue(said + " goes on", k < 19);
					next = apply(next, more);
					caret = more.caret();
				}
				if (next.trim().matches("///+ ?/+.*|/\\*[*!]*/?")) {
					// A line of slashes, which the view shows as it is.
					break;
				}
				said += " key " + what + " -> " + next.replace("\n", "|");
				assertTrue(said, DocEdit.is(next));
				if (caret > -1) {
					assertEquals(said, caret, new DocEdit(next).near(caret));
				}
				s = next;
			}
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
