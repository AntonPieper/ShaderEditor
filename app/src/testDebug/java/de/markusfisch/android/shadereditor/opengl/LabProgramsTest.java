package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assume.assumeTrue;

import org.junit.Test;

import java.io.File;

public class LabProgramsTest {
	// The projects are copied beside the lab's cases, not committed.
	@Test
	public void preparesTheEngineStartProjects() {
		File root = new File("src/debug/assets/lab/projects");
		assumeTrue(root.isDirectory());
		assertEquals(8, LabPrograms.of(root, "Smoke/main.frag").size());
		assertEquals(13, LabPrograms.of(root, "Tinderbox/main.frag").size());
	}
}
