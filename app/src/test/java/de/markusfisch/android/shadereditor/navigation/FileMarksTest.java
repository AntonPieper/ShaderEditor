package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.Shot;

public class FileMarksTest {
	private static final Level ROOT = Level.root("1");

	@Test
	public void aFileAndTheFoldersAboveItShowItsUnsavedText() {
		List<Row> rows = FileMarks.unsaved(rows(Reading.started().listed(
				List.of(new Reading.Entry("lib", true),
						new Reading.Entry("other", true),
						new Reading.Entry("main.frag", false),
						new Reading.Entry("noise.glsl", false))), ROOT),
				Set.of("main.frag", "lib/deep/common.glsl"));
		assertTrue(rows.get(0).marks().contains(Row.Mark.UNSAVED));
		assertTrue(rows.get(1).marks().isEmpty());
		assertTrue(rows.get(2).marks().contains(Row.Mark.UNSAVED));
		assertTrue(rows.get(3).marks().isEmpty());
	}

	@Test
	public void aFileIsFoundAtTheLevelOfItsFolder() {
		Level lib = ROOT.enter("lib");
		Row row = rows(Reading.started().listed(List.of(
				new Reading.Entry("common.glsl", false))), lib).get(0);
		assertEquals(new Item.Place(lib, row.key()),
				Item.Place.file("1", "lib/common.glsl"));
		assertEquals(new Item.Place(ROOT, "main.frag"),
				Item.Place.file("1", "main.frag"));
	}

	@Test
	public void aShaderThatFailedLosesItsEmptyFrameButNotItsPicture() {
		Reading reading = Reading.started().listed(List.of(
				new Reading.Entry("a.frag", false),
				new Reading.Entry("b.frag", false),
				new Reading.Entry("c.frag", false)));
		List<Row> rows = new ArrayList<>();
		rows.add(withFace(rows(reading, ROOT).get(0),
				Face.of(Face.Of.FILE, "a.frag", null, true)));
		rows.add(withFace(rows(reading, ROOT).get(1),
				Face.of(Face.Of.FILE, "b.frag",
						Shot.of(new byte[]{1}), true)));
		rows.add(withFace(rows(reading, ROOT).get(2),
				Face.of(Face.Of.FILE, "c.frag", null, true)));
		List<Row> marked = FileMarks.failed(rows, Set.of("a.frag", "b.frag"));
		assertEquals(Row.Picture.Spoken.SHADER_FAILED,
				marked.get(0).picture().spoken());
		assertEquals(Row.Picture.Icon.WARNING, marked.get(0).picture().icon());
		assertFalse(marked.get(0).picture().frame());
		assertEquals(Row.Picture.Spoken.SHADER, marked.get(1).picture().spoken());
		assertEquals(Row.Picture.Spoken.SHADER_NOT_RUN,
				marked.get(2).picture().spoken());
	}

	private static Row withFace(Row row, Row.Picture face) {
		return new Row(row.key(), row.kind(), face, row.name(), row.detail(),
				row.changed(), row.enters(), row.marks(), row.actions());
	}

	private static List<Row> rows(Reading reading, Level level) {
		return reading.rows(level, "more", "%1$d of %2$d",
						null, Set.of());
	}
}
