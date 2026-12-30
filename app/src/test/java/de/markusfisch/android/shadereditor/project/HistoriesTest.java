package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.RoomKept;
import de.markusfisch.android.shadereditor.editor.Text;

public class HistoriesTest {
	private static final ProjectPath A = ProjectPath.parse("a.glsl").value();

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private File dir;
	private Document document;
	private String hash;

	@Before
	public void setUp() throws IOException {
		dir = temp.newFolder("history");
		document = new Document(Text.of("one\n"));
		document.replace(0, 3, Text.of("two"));
		document.select(1, 2);
		document.replace(3, 3, Text.of("\né \uD800 😀"));
		document.replace(0, 0, Text.of("// "));
		document.undo();
		hash = Histories.hash(document.text());
		assertTrue(new Histories(dir).write(A, hash,
				new Histories.Kept(document.history(), null)));
	}

	@Test
	public void roundTripsAHistoryForItsTextOnly() {
		Document.History kept = new Histories(dir).read(A, hash).history();
		Document restored = new Document(document.text());

		assertTrue(restored.restore(kept));
		assertEquals(document.selection(), restored.selection());
		restored.redo();
		document.redo();
		assertEquals(document.text().toString(), restored.text().toString());
		while (document.canUndo()) {
			document.undo();
			restored.undo();
			assertEquals(document.text().toString(),
					restored.text().toString());
			assertEquals(document.selection(), restored.selection());
		}
		assertFalse(restored.canUndo());

		Histories histories = new Histories(dir);
		assertNull(histories.read(A, Histories.hash(Text.of("other"))));
		assertFalse(histories.has(A));
	}

	@Test
	public void historyCutAnywhereIsIgnoredAndDeleted() throws IOException {
		File file = dir.listFiles()[0];
		byte[] full = Files.readAllBytes(file.toPath());

		for (int cut = 0; cut < full.length; ++cut) {
			Files.write(file.toPath(), Arrays.copyOf(full, cut));
			assertNull("cut at " + cut, new Histories(dir).read(A, hash));
			assertFalse("cut at " + cut, file.exists());
		}
		Files.write(file.toPath(), full);
		assertTrue(new Histories(dir).read(A, hash) != null);
	}

	@Test
	public void namesTextsThatDifferOnlyInWhatAFileCannotHoldApart() {
		String high = Histories.hash(Text.of("\uD800"));
		String low = Histories.hash(Text.of("\uDC00"));

		assertNotEquals(high, low);
		assertNotEquals(high, Histories.hash(Text.of("?")));
		assertNotEquals(Histories.hash(Text.of("a\nb")),
				Histories.hash(Text.of("a\n\nb")));
		assertEquals(high, Histories.hash(Text.of("\uD800")));
		Histories histories = new Histories(dir);
		assertTrue(histories.write(A, high,
				new Histories.Kept(document.history(), null)));
		assertNull(histories.read(A, low));
	}

	@Test
	public void keepsTheNewestHistoriesWithinTheBytesOfASession()
			throws IOException {
		File[] files = new File[4];
		for (int i = 0; i < files.length; ++i) {
			files[i] = new File(dir, i + ".history");
			try (java.io.RandomAccessFile file =
					new java.io.RandomAccessFile(files[i], "rw")) {
				file.setLength(Histories.MAX_BYTES / 4);
			}
			assertTrue(files[i].setLastModified(1_000_000L * (i + 1)));
		}

		new Histories(dir).trim();

		assertFalse(files[0].exists());
		assertTrue(files[1].exists() && files[2].exists() &&
				files[3].exists());

		// Writing one keeps the bound too, and what was written.
		try (java.io.RandomAccessFile file =
				new java.io.RandomAccessFile(files[0], "rw")) {
			file.setLength(Histories.MAX_BYTES / 4);
		}
		assertTrue(files[0].setLastModified(1_000_000L));
		ProjectPath b = ProjectPath.parse("b.glsl").value();
		assertTrue(new Histories(dir).write(b, hash,
				new Histories.Kept(document.history(), null)));
		assertFalse(files[0].exists());
		assertTrue(files[1].exists() && files[2].exists() &&
				files[3].exists());
		assertTrue(new Histories(dir).has(b));
	}

	// What there is no memory for is lost with its Undo alone.
	@Test
	public void aRenameWithoutMemoryLosesOnlyThatText() {
		ProjectPath b = ProjectPath.of("b.glsl");
		ProjectPath c = ProjectPath.of("c.glsl");
		Text large = Text.of("x".repeat(1_100_000));
		Histories histories = new Histories(dir);
		histories.keep(A, List.of(new Histories.Read("r", large)));
		histories.keep(b, List.of(new Histories.Read("r", large),
				new Histories.Read("s", Text.of("small"))));

		RoomKept.small(() -> histories.follow(new Journal.Move(b, c)));

		assertEquals(large.toString(), histories.base(A, "r").toString());
		assertTrue(histories.has(A));
		assertEquals("small", histories.base(c, "s").toString());
		assertNull(histories.base(c, "r"));
		assertNull(histories.base(b, "r"));
		assertNull(histories.base(b, "s"));
	}
}
