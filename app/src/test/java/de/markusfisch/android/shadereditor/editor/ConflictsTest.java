package de.markusfisch.android.shadereditor.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import de.markusfisch.android.shadereditor.editor.Conflicts.Conflict;
import de.markusfisch.android.shadereditor.editor.Conflicts.Role;
import de.markusfisch.android.shadereditor.editor.Conflicts.Side;

public class ConflictsTest {
	@Rule
	public final TemporaryFolder temporary = new TemporaryFolder();

	private static final String ONE = "<<<<<<< HEAD\nours\n=======\n" +
			"theirs\n>>>>>>> 1a2b\n";
	private static final String BASE = "<<<<<<< HEAD\nours\n||||||| 0c\n" +
			"old\n=======\ntheirs\n>>>>>>> 1a2b\n";

	@Test
	public void aWholeOneIsFoundWithItsSides() {
		Conflicts found = of("a\n" + BASE + "b\n" + ONE);
		assertEquals(2, found.count());
		assertEquals(new Conflict(1, 3, 5, 7), found.get(0));
		assertEquals(new Conflict(9, 11, 11, 13), found.get(1));
		assertEquals(-1, found.left());
		assertEquals(List.of(Role.NONE, Role.OURS_MARK, Role.OURS,
				Role.BASE_MARK, Role.BASE, Role.THEIRS_MARK, Role.THEIRS,
				Role.END_MARK, Role.NONE), roles(found, 0, 9));
		assertEquals(List.of(-1, 0, 0, 1, 1), List.of(found.at(0),
				found.at(1), found.at(7), found.next(8), found.at(13)));
		assertEquals(2, found.next(14));
	}

	@Test
	public void whatIsNotWholeIsText() {
		String[] plain = {
				"<<<<<<< HEAD\nours\n=======\ntheirs\n",
				"ours\n=======\ntheirs\n>>>>>>> 1a2b\n",
				"<<<<<<< HEAD\nours\n>>>>>>> 1a2b\n",
				"<<<<<<< HEAD\na\n=======\nb\n=======\nc\n>>>>>>> 1a2b\n",
				"<<<<<<< HEAD\na\n=======\nb\n||||||| c\nd\n>>>>>>> 1a2b\n",
		};
		for (String text : plain) {
			assertEquals(text, 0, of(text).count());
			assertTrue(text, of(text).left() > -1);
			assertEquals(text, of(text).ours(Text.of(text)).toString());
		}
		// Too short, too long, indented or without a name.
		for (String text : new String[]{ONE.replace("<<<<<<<", "<<<<<<"),
				ONE.replace("=======", "========"),
				ONE.replace("<<<<<<< ", " <<<<<<< "),
				ONE.replace("<<<<<<< HEAD", "<<<<<<<")}) {
			assertEquals(text, 0, of(text).count());
		}
		assertEquals(-1, of("A heading\n=======\n||||||| a\n").left());
	}

	// The marks around the inner one are plain text, and stay.
	@Test
	public void theInnermostIsDecided() {
		String text = "<<<<<<< HEAD\na\n" + ONE + "=======\nb\n>>>>>>> x\n";
		Conflicts found = of(text);
		assertEquals(1, found.count());
		assertEquals(0, found.left());
		assertEquals("<<<<<<< HEAD\na\ntheirs\n=======\nb\n>>>>>>> x\n",
				decided(text, 0, 1, Side.THEIRS));
	}

	@Test
	public void eachSideStaysWithItsLineBreaks() {
		String text = "a\n" + BASE + "b";
		assertEquals("a\nours\nb", decided(text, 0, 1, Side.OURS));
		assertEquals("a\ntheirs\nb", decided(text, 0, 1, Side.THEIRS));
		assertEquals("a\nours\ntheirs\nb", decided(text, 0, 1, Side.BOTH));
		String cut = ONE.substring(0, ONE.length() - 1);
		assertEquals("a\ntheirs", decided("a\n" + cut, 0, 1, Side.THEIRS));
		String empty = "<<<<<<< HEAD\n=======\ntheirs\n>>>>>>> 1a2b";
		assertEquals("", decided(empty, 0, 1, Side.OURS));
		assertEquals("a\n", decided("a\n" + empty, 0, 1, Side.OURS));
		assertEquals("theirs", decided(empty, 0, 1, Side.BOTH));
	}

	@Test
	public void oneDecisionIsOneStep() {
		String text = ONE + "m\n" + ONE + "n\n" + ONE;
		Document document = new Document(Text.of(text));
		Conflicts.of(document.text()).decide(document, 0, 3, Side.THEIRS);
		assertEquals("theirs\nm\ntheirs\nn\ntheirs\n",
				document.text().toString());
		assertEquals(0, document.selection().head());
		document.undo();
		assertEquals(text, document.text().toString());
		assertFalse(document.canUndo());
		document.redo();
		assertEquals("theirs\nm\ntheirs\nn\ntheirs\n",
				document.text().toString());
	}

	@Test
	public void oursKeepsEveryLineInItsPlace() {
		String text = "a\n" + BASE + "b\n" + ONE + "c";
		assertEquals("a\n\nours\n\n\n\n\n\nb\n\nours\n\n\n\nc",
				of(text).ours(Text.of(text)).toString());
	}

	// What an edit leaves is what reading the whole text would find.
	@Test
	public void afterAnyEditItIsAsReadAnew() {
		String[] pieces = {"<<<<<<< HEAD\n", "||||||| b\n", "=======\n",
				">>>>>>> x\n", "\n", "a", "b\nc\n", "<", "=", ">>>>>>> ", ""};
		for (int seed = 0; seed < 300; ++seed) {
			Random random = new Random(seed);
			Document document = new Document(Text.of(ONE + "a\n" + BASE +
					"b\n" + ONE + "c\n"));
			Conflicts[] now = {Conflicts.of(document.text())};
			document.addListener(new Document.Listener() {
				@Override
				public void onChange(Document.Change change, Text before) {
					now[0] = now[0].after(change, before, document.text());
				}

				@Override
				public void onUpdate() {
				}
			});
			for (int i = 0; i < 40; ++i) {
				int length = document.text().length();
				int from = random.nextInt(length + 1);
				int to = Math.min(length, from + (random.nextInt(3) == 0
						? random.nextInt(30)
						: random.nextInt(2)));
				if (random.nextInt(6) == 0) {
					document.undo();
				} else if (random.nextInt(8) == 0 && now[0].count() > 0) {
					now[0].decide(document, 0, 1 + random.nextInt(
									now[0].count()),
							Side.values()[random.nextInt(3)]);
				} else {
					document.replace(from, to, Text.of(
							pieces[random.nextInt(pieces.length)]));
				}
				assertSame(seed, i, Conflicts.of(document.text()), now[0],
						document.text().lineCount());
			}
		}
	}

	// Files that both sides changed at random, decided as Git itself does.
	@Test
	public void everyDecisionIsWhatGitMakesOfIt() throws Exception {
		int conflicts = 0;
		for (int seed = 0; seed < 25; ++seed) {
			Random random = new Random(seed);
			List<String> lines = new ArrayList<>();
			for (int i = 0; i < 40; ++i) {
				lines.add("line " + i);
			}
			File base = file(lines);
			File ours = file(changed(lines, random));
			File theirs = file(changed(lines, random));
			String marked = git(ours, base, theirs, "-p");
			int count = of(marked).count();
			conflicts += count;
			if (count > 0) {
				assertEquals(git(ours, base, theirs, "--ours"),
						decided(marked, 0, count, Side.OURS));
				assertEquals(git(ours, base, theirs, "--theirs"),
						decided(marked, 0, count, Side.THEIRS));
				assertEquals(git(ours, base, theirs, "--union"),
						decided(marked, 0, count, Side.BOTH));
			}
		}
		assertTrue("" + conflicts, conflicts > 25);
	}

	private static List<String> changed(List<String> lines, Random random) {
		List<String> changed = new ArrayList<>();
		for (String line : lines) {
			switch (random.nextInt(8)) {
				case 0 -> {
				}
				case 1 -> changed.add(line + " " + random.nextInt(9));
				case 2 -> {
					changed.add("new " + random.nextInt(9));
					changed.add(line);
				}
				default -> changed.add(line);
			}
		}
		return changed;
	}

	private File file(List<String> lines) throws Exception {
		File file = temporary.newFile();
		Files.writeString(file.toPath(), String.join("\n", lines) + "\n");
		return file;
	}

	private static String git(File ours, File base, File theirs,
			String option) throws Exception {
		Process git = new ProcessBuilder("git", "merge-file", "-p", option,
				ours.getPath(), base.getPath(), theirs.getPath())
				.redirectError(ProcessBuilder.Redirect.INHERIT).start();
		return new String(git.getInputStream().readAllBytes(),
				StandardCharsets.UTF_8);
	}

	private static void assertSame(int seed, int step, Conflicts expected,
			Conflicts now, int lines) {
		String at = "seed " + seed + ", step " + step;
		assertEquals(at, all(expected), all(now));
		assertEquals(at, expected.left(), now.left());
		assertEquals(at, roles(expected, 0, lines), roles(now, 0, lines));
	}

	private static List<Conflict> all(Conflicts conflicts) {
		List<Conflict> all = new ArrayList<>();
		for (int i = 0; i < conflicts.count(); ++i) {
			all.add(conflicts.get(i));
		}
		return all;
	}

	private static List<Role> roles(Conflicts conflicts, int from, int to) {
		List<Role> roles = new ArrayList<>();
		for (int i = from; i < to; ++i) {
			roles.add(conflicts.role(i));
		}
		return roles;
	}

	private static Conflicts of(String text) {
		return Conflicts.of(Text.of(text));
	}

	private static String decided(String text, int from, int to, Side side) {
		Document document = new Document(Text.of(text));
		Conflicts.of(document.text()).decide(document, from, to, side);
		return document.text().toString();
	}
}
