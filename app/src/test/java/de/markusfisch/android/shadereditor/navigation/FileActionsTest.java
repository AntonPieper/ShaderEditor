package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

public class FileActionsTest {
	private static final FileActions.Runs ALL = (key, name) -> true;
	private static final Level ROOT = Level.root("k");
	private static final List<Row> ROWS = new Reading(Reading.Phase.LISTED,
			List.of(new Reading.Entry("lib", true),
					new Reading.Entry("main.frag", false),
					new Reading.Entry("noise.png", false)), null,
			Reading.PAGE).rows(ROOT, "more", "%1$d of %2$d",
						null, Set.of());

	@Test
	public void aShaderFileThatDoesNotRunCanBeRun() {
		List<Row> rows = FileActions.of(ROWS, null, ALL, true, false);
		assertEquals(EnumSet.of(Row.Action.RUN, Row.Action.RENAME,
				Row.Action.SAVE_COPY, Row.Action.DELETE), rows.get(1).actions());
		assertEquals(EnumSet.of(Row.Action.RENAME, Row.Action.SAVE_COPY,
				Row.Action.DELETE), rows.get(2).actions());
		assertEquals(EnumSet.of(Row.Action.RENAME, Row.Action.SAVE_COPY,
				Row.Action.DELETE), FileActions.of(ROWS, "main.frag", ALL, true, false)
				.get(1).actions());
	}

	@Test
	public void aFileNotOfferedHasNoRun() {
		assertEquals(EnumSet.of(Row.Action.RENAME, Row.Action.SAVE_COPY,
				Row.Action.DELETE), FileActions.of(ROWS, null,
				(key, name) -> !name.equals("main.frag"), true, false).get(1)
				.actions());
	}

	// Also while what it holds is not read, as through a provider of the
	// system, and where it is one shader; New in it is the New button.
	@Test
	public void aFolderThatMayBeOneShaderIsCopied() {
		Set<Row.Action> copied = EnumSet.of(Row.Action.RENAME,
				Row.Action.SHARE, Row.Action.SAVE_COPY, Row.Action.DELETE);
		assertEquals(copied, of(ROWS.get(0)));
		copied.add(Row.Action.SHOW_FILES);
		assertEquals(copied, of(folder(true)));
		assertEquals(EnumSet.of(Row.Action.RENAME, Row.Action.SHARE,
				Row.Action.DELETE),
				of(folder(false)));
	}

	private static Set<Row.Action> of(Row row) {
		return FileActions.of(List.of(row), null, ALL, true, false)
				.get(0).actions();
	}

	private static Row folder(boolean one) {
		Row row = ROWS.get(0);
		return new Row(row.key(), row.kind(), row.picture().with("",
				new Row.Inside(true, true, one ? row.key() + "/main.frag"
						: null, List.of())), row.name(), null,
				0, row.enters(), row.marks(), row.actions());
	}

	@Test
	public void aFolderThatCannotChangeOffersOnlyToRunAndToShare() {
		List<Row> rows = FileActions.of(ROWS, null, ALL, false, false);
		assertEquals(Set.of(Row.Action.SHARE), rows.get(0).actions());
		assertEquals(EnumSet.of(Row.Action.RUN), rows.get(1).actions());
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
						null, Set.of());
		List<String> moved = new ArrayList<>();
		for (Row row : FileActions.of(rows, null, ALL, true, true)) {
			if (row.actions().contains(Row.Action.MOVE)) {
				moved.add(row.name());
			}
		}
		assertEquals(List.of("main.frag", "noise.png"), moved);
		for (Row row : FileActions.of(rows, null, ALL, false, true)) {
			assertFalse(row.actions().contains(Row.Action.MOVE));
		}
	}
}
