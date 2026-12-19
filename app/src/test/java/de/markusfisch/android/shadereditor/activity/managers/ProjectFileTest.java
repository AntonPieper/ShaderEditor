package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ProjectFileTest {
	@Test
	public void aReadOnlyProjectTellsOnceWhenAnyOfItsFilesHoldsAChange() {
		assertTrue(ProjectFile.tells(true, false, true));
		assertFalse(ProjectFile.tells(true, true, true));
	}

	@Test
	public void nothingIsToldWithoutAChangeOrWhereTheProjectCanBeWritten() {
		assertFalse(ProjectFile.tells(true, false, false));
		assertFalse(ProjectFile.tells(false, false, true));
	}
}
