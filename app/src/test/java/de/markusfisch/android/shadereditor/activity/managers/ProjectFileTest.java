package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;

public class ProjectFileTest {
	@Test
	public void everyFileWrittenCountsAsSavedWhateverElseWasNot() {
		ProjectPath a = ProjectPath.parse("a.frag").value();
		ProjectPath b = ProjectPath.parse("b.frag").value();
		ProjectPath c = ProjectPath.parse("c.frag").value();
		ProjectPath d = ProjectPath.parse("d.frag").value();
		Map<ProjectPath, OpenProject.Outcome> outcomes = new LinkedHashMap<>();
		outcomes.put(a, new OpenProject.Saved("sha256:a"));
		outcomes.put(b, new OpenProject.Failed("a character cannot be held"));
		outcomes.put(c, new OpenProject.Created("sha256:c"));
		outcomes.put(d, new OpenProject.Conflict("changed elsewhere"));

		assertEquals(Set.of(a, c), ProjectFile.written(outcomes, null));
		assertTrue(ProjectFile.written(Map.of(), null).isEmpty());
		// Saved on request, it gets a new picture also without a change.
		assertEquals(Set.of(a), ProjectFile.written(Map.of(), a));
	}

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

	@Test
	public void aReasonThatNamesTheFileSaysEnoughByItself() {
		ProjectPath file = ProjectPath.parse("lib/noise.glsl").value();

		assertTrue(ProjectFileManager.names("File not found: lib/noise.glsl",
				file));
		assertTrue(ProjectFileManager.names("lib/noise.glsl is too large",
				file));
		assertFalse(ProjectFileManager.names("File not found: noise.glsl",
				file));
	}
}
