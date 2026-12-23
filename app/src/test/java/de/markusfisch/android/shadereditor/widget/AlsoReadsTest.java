package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.FileRole;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/** What the passes sheet lists under the passes. */
public class AlsoReadsTest {
	private static final AlsoReads.Words WORDS = (kind, of) ->
			kind + " " + of;

	// Its includes and textures, and a picture a pass starts from, in
	// build order; never what runs, a pass, or a shader a pass starts
	// from, which are rows of the passes.
	@Test
	public void listsWhatIsNotAPassInBuildOrder() {
		List<AlsoReads.File> files = AlsoReads.of(List.of(
				used("main.frag", false, FileRole.Kind.RUNS),
				used("lib/noise.glsl", false, FileRole.Kind.INCLUDE,
						"ink.frag", "seed.frag"),
				used("ink.frag", false, FileRole.Kind.PASS, "main.frag"),
				used("seed.frag", false, FileRole.Kind.FIRST_FRAME,
						"ink.frag"),
				used("textures/noise.png", true, FileRole.Kind.TEXTURE,
						"main.frag"),
				used("start.png", true, FileRole.Kind.FIRST_FRAME,
						"main.frag"),
				used("lib/color.glsl", false, FileRole.Kind.INCLUDE,
						"lib/noise.glsl")), WORDS);
		List<String> paths = new ArrayList<>();
		for (AlsoReads.File file : files) {
			paths.add(file.path().toString());
		}
		assertEquals(List.of("lib/noise.glsl", "textures/noise.png",
				"start.png", "lib/color.glsl"), paths);
	}

	// Each says what it is to the shader, to which files by their
	// names, in the order the build found them.
	@Test
	public void eachHasItsRole() {
		List<AlsoReads.File> files = AlsoReads.of(List.of(
				used("lib/noise.glsl", false, FileRole.Kind.INCLUDE,
						"ink.frag", "seed.frag"),
				used("a/b/noise.png", true, FileRole.Kind.TEXTURE,
						"passes/main.frag"),
				new OpenProject.Used(path("x.glsl"), false),
				used("Sparks/Sparks.vert", false, FileRole.Kind.VERTEX,
						"Sparks/Sparks.frag")), WORDS);
		assertEquals("INCLUDE ink.frag, seed.frag", files.get(0).role());
		assertEquals(FileRole.Kind.INCLUDE, files.get(0).kind());
		assertEquals("TEXTURE main.frag", files.get(1).role());
		// A file without a known role is listed without a line.
		assertNull(files.get(2).role());
		// A pass's vertex shader is its own, not an include.
		assertEquals("VERTEX Sparks.frag", files.get(3).role());
	}

	// Six, then Show all; never Show all for a single more file.
	@Test
	public void sixThenShowAll() {
		assertEquals(6, AlsoReads.shown(6, false));
		assertEquals(7, AlsoReads.shown(7, false));
		assertEquals(6, AlsoReads.shown(8, false));
		assertEquals(8, AlsoReads.shown(8, true));
		assertEquals(0, AlsoReads.shown(0, false));
	}

	private static OpenProject.Used used(String path, boolean image,
			FileRole.Kind kind, String... of) {
		List<ProjectPath> to = new ArrayList<>();
		for (String name : of) {
			to.add(path(name));
		}
		return new OpenProject.Used(path(path), image, new FileRole(kind, to));
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
