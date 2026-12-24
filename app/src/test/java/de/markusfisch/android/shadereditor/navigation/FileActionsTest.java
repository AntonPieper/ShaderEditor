package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import de.markusfisch.android.shadereditor.editor.InsertTexture;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class FileActionsTest {
	private static final Level ROOT = Level.root("k");
	private static final List<Row> ROWS = new Reading(Reading.Phase.LISTED,
			List.of(new Reading.Entry("lib", true),
					new Reading.Entry("main.frag", false),
					new Reading.Entry("noise.png", false)), null,
			Reading.PAGE).rows(ROOT, "more", "%1$d of %2$d",
						Order.BY_NAME, null, Set.of());

	@Test
	public void aShaderFileThatDoesNotRunCanBeRun() {
		List<Row> rows = FileActions.of(ROWS, null, Map.of(), true, false);
		assertEquals(EnumSet.of(Row.Action.RUN, Row.Action.RENAME,
				Row.Action.DUPLICATE, Row.Action.DELETE), rows.get(1).actions());
		assertEquals(EnumSet.of(Row.Action.RENAME, Row.Action.DUPLICATE,
				Row.Action.DELETE), rows.get(2).actions());
		assertEquals(EnumSet.of(Row.Action.RENAME, Row.Action.DUPLICATE,
				Row.Action.DELETE), FileActions.of(ROWS, "main.frag", Map.of(), true, false)
				.get(1).actions());
	}

	@Test
	public void aFileKnownToDefineNoMainIsNotOfferedToRun() {
		assertEquals(EnumSet.of(Row.Action.RENAME, Row.Action.DUPLICATE,
				Row.Action.DELETE), FileActions.of(ROWS, null,
				Map.of("main.frag", OpenProject.Runs.NO), true, false).get(1)
				.actions());
		assertTrue(FileActions.offersRun(false, OpenProject.Runs.UNKNOWN));
		assertTrue(FileActions.offersRun(false, OpenProject.Runs.YES));
		assertFalse(FileActions.offersRun(true, OpenProject.Runs.YES));
	}

	@Test
	public void aFolderIsCreatedIn() {
		assertEquals(EnumSet.of(Row.Action.RENAME, Row.Action.SHARE,
				Row.Action.NEW_HERE,
				Row.Action.DELETE), FileActions.of(ROWS, null, Map.of(), true, false).get(0)
				.actions());
	}

	@Test
	public void aFolderThatCannotChangeOffersOnlyToRunAndToShare() {
		List<Row> rows = FileActions.of(ROWS, null, Map.of(), false, false);
		assertEquals(Set.of(Row.Action.SHARE), rows.get(0).actions());
		assertEquals(EnumSet.of(Row.Action.RUN), rows.get(1).actions());
	}

	// Pictures and shaders of the folder alike; what is no input, what is
	// read already and the file itself have no such entry.
	@Test
	public void whatTheEditedShaderCanReadIsInserted() {
		assertEquals(List.of("blur.frag", "noise.png"), inserted(edited(
				"#pragma se input \"grain.png\"\nuniform sampler2D g;\n" +
						"#pragma se input \"ripple.frag\"\n" +
						"uniform sampler2D r;", true, false)));
	}

	@Test
	public void nothingIsInsertedWhereNoShaderIsEdited() {
		assertEquals(List.of(), inserted(null));
		assertEquals(List.of(), inserted(edited("", false, false)));
		assertEquals(List.of(), inserted(edited("", true, true)));
	}

	// Also where its folder cannot be changed, after Run this file.
	@Test
	public void theRestOfTheMenuStays() {
		List<Row> rows = FileActions.of(ROWS, null, Map.of(), false,
				false);
		List<Item> items = FileActions.inserting(Item.of(new Listing("", null,
				true, true, Listing.Bar.NEW, null,
				List.of(new Listing.Section(null, rows)), null), ROOT, null,
				null, Set.of()), new InsertTexture.Target(path("edited.frag"),
				Text.of(""), ShaderLanguage.GLSL, true, false));
		assertEquals(Set.of(Row.Action.SHARE),
				items.get(0).row().actions());
		assertEquals(List.of(Row.Action.RUN, Row.Action.INSERT),
				List.copyOf(items.get(1).row().actions()));
		assertEquals(Set.of(Row.Action.INSERT),
				items.get(2).row().actions());
	}

	private static List<String> inserted(InsertTexture.Target edited) {
		List<Reading.Entry> entries = new ArrayList<>();
		for (String name : new String[]{"blur.frag", "data.json",
				"grain.png", "main.frag", "noise.glsl", "noise.png",
				"README.md", "ripple.frag"}) {
			entries.add(new Reading.Entry(name, false));
		}
		List<Row> rows = new Reading(Reading.Phase.LISTED, entries, null,
				Reading.PAGE).rows(ROOT, "more", "%1$d of %2$d",
						Order.BY_NAME, null, Set.of());
		List<String> names = new ArrayList<>();
		for (Item item : FileActions.inserting(Item.of(new Listing("", null,
				false, true, Listing.Bar.NEW, null,
				List.of(new Listing.Section("All files", rows)), null), ROOT,
				null, null, Set.of()), edited)) {
			if (item.row() != null && item.row().actions().contains(
					Row.Action.INSERT)) {
				names.add(item.row().name());
			}
		}
		return names;
	}

	private static InsertTexture.Target edited(String text, boolean runs,
			boolean included) {
		return new InsertTexture.Target(path("main.frag"), Text.of(text),
				ShaderLanguage.GLSL, runs, included);
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}

	// Not a folder, nor the manifest, which is one only at the root.
	@Test
	public void aFileIsMovedWhereTheStorageMoves() {
		List<Row> rows = new Reading(Reading.Phase.LISTED,
				List.of(new Reading.Entry("lib", true),
						new Reading.Entry("main.frag", false),
						new Reading.Entry("noise.png", false),
						new Reading.Entry("shader-project.json", false)),
				null, Reading.PAGE).rows(ROOT, "more", "%1$d of %2$d",
						Order.BY_NAME, null, Set.of());
		List<String> moved = new ArrayList<>();
		for (Row row : FileActions.of(rows, null, Map.of(), true, true)) {
			if (row.actions().contains(Row.Action.MOVE)) {
				moved.add(row.name());
			}
		}
		assertEquals(List.of("main.frag", "noise.png"), moved);
		for (Row row : FileActions.of(rows, null, Map.of(), false, true)) {
			assertFalse(row.actions().contains(Row.Action.MOVE));
		}
	}
}
