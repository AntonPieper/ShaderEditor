package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.opengl.RunningPasses.Kind;
import de.markusfisch.android.shadereditor.opengl.RunningPasses.Read;
import de.markusfisch.android.shadereditor.opengl.RunningPasses.ReadKind;
import de.markusfisch.android.shadereditor.project.BuiltinNames;
import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.ExamplesTest;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectLimits;

// The passes as the sheet's rail draws them, from the build that runs:
// in drawing order, first frames above the pass they seed, and what
// each reads.
public class RunningPassesTest {
	private static final String MAIN = lines(
			"#ifdef GL_FRAGMENT_PRECISION_HIGH",
			"precision highp float;",
			"#else",
			"precision mediump float;",
			"#endif",
			"void main(void) {",
			"	gl_FragColor = vec4(1.0);",
			"}");

	// Ink: ink.frag reads itself and flow.frag, and starts as seed.frag's
	// one frame; main.frag reads ink.frag and a picture.
	@Test
	public void ink() {
		var rows = example("Wallpapers/Ink/main.frag").rows();
		assertEquals(List.of("Wallpapers/Ink/flow.frag", "Wallpapers/Ink/seed.frag",
				"Wallpapers/Ink/ink.frag", "Wallpapers/Ink/main.frag"),
				files(rows));
		var seed = rows.get(1);
		assertEquals(Kind.FIRST_FRAME, seed.kind());
		assertTrue(seed.drawn());
		var ink = rows.get(2);
		assertEquals(Kind.PASS, ink.kind());
		assertEquals(List.of(new Read(2, ReadKind.LAST_FRAME),
				new Read(0, ReadKind.THIS_FRAME),
				new Read(1, ReadKind.FIRST_FRAME)), ink.reads());
		var main = rows.get(3);
		assertTrue(main.output());
		assertFalse(ink.output());
		assertEquals(List.of(new Read(2, ReadKind.THIS_FRAME)), main.reads());
		assertEquals(List.of(path("Wallpapers/Ink/textures/noise.png")),
				main.pictures());
	}

	@Test
	public void onlyAShaderWithAPastHasAStateToSave() {
		assertTrue(example("Wallpapers/Ink/main.frag").remembers());
		assertFalse(example("Touch & tilt/Bloom/main.frag").remembers());
		assertFalse(RunningPasses.NONE.remembers());
	}

	// A chain with a fan-out: scene.frag is read by bright.frag and by
	// main.frag.
	@Test
	public void bloom() {
		var rows = example("Touch & tilt/Bloom/main.frag").rows();
		assertEquals(List.of("Touch & tilt/Bloom/scene.frag", "Touch & tilt/Bloom/bright.frag",
				"Touch & tilt/Bloom/blur-x.frag", "Touch & tilt/Bloom/blur-y.frag",
				"Touch & tilt/Bloom/main.frag"), files(rows));
		for (var row : rows) {
			assertEquals(Kind.PASS, row.kind());
			assertTrue(row.drawn());
			for (var read : row.reads()) {
				assertEquals(ReadKind.THIS_FRAME, read.kind());
			}
		}
		assertEquals(List.of(0), producers(rows.get(1)));
		assertEquals(List.of(1), producers(rows.get(2)));
		assertEquals(List.of(2), producers(rows.get(3)));
		assertTrue(producers(rows.get(4)).containsAll(List.of(0, 3)));
	}

	@Test
	public void gameOfLife() {
		var rows = example("Simulations/Game of Life/main.frag").rows();
		assertEquals(List.of("Simulations/Game of Life/seed.frag",
				"Simulations/Game of Life/life.frag",
				"Simulations/Game of Life/main.frag"),
				files(rows));
		assertEquals(List.of(new Read(1, ReadKind.LAST_FRAME),
				new Read(0, ReadKind.FIRST_FRAME)), rows.get(1).reads());
	}

	// An unannotated backbuffer is the pass reading itself.
	@Test
	public void trailsReadsItselfThroughItsBackbuffer() {
		var rows = example("Touch & tilt/Trails/main.frag").rows();
		assertEquals(1, rows.size());
		assertEquals(List.of(new Read(0, ReadKind.LAST_FRAME)),
				rows.get(0).reads());
	}

	// The line the sheet's Size line opens: the target directive, or
	// where a new one goes.
	@Test
	public void everyRowSaysWhereItsSizeIsWritten() {
		var ink = example("Wallpapers/Ink/main.frag").rows();
		// ink.frag: "#pragma se pass scale=0.5" on line 17.
		assertEquals(new RunningPasses.SizeLine(path("Wallpapers/Ink/ink.frag"), 17,
						true, 0.5, 0, 0),
				ink.get(2).sizeLine());
		// Horizon has none and no #version: a new one goes first.
		assertEquals(new RunningPasses.SizeLine(path("Wallpapers/Horizon/main.frag"), 1,
				false, 1, 0, 0),
				example("Wallpapers/Horizon/main.frag").rows().get(0).sizeLine());
		// With #version on line 1, it goes on line 2.
		var engine = new FakeEngine(prepare("main.frag", lines(
				"#version 300 es", "precision mediump float;",
				"out vec4 color;",
				"void main(void) {", "	color = vec4(1.0);", "}")), 3);
		assertEquals(new RunningPasses.SizeLine(path("main.frag"), 2, false,
						1, 0, 0),
				engine.runtime.running().rows().get(0).sizeLine());
	}

	// A first frame whose pass reads no last frame has no effect: it is
	// listed above the pass, not drawn, with the build's warning.
	@Test
	public void aFirstFrameNothingReadsIsNotDrawn() {
		var engine = new FakeEngine(prepare(
				"main.frag", lines(
						"#pragma se input \"a.frag\"",
						"uniform sampler2D a;",
						MAIN),
				"a.frag", lines(
						"#pragma se output initial=\"seed.frag\"",
						MAIN),
				"seed.frag", MAIN), 3);
		var rows = engine.runtime.running().rows();
		assertEquals(List.of("seed.frag", "a.frag", "main.frag"), files(rows));
		assertFalse(rows.get(0).drawn());
		assertEquals(List.of(), rows.get(1).reads());
		assertEquals(1, rows.get(1).problems().size());
		assertTrue(rows.get(1).problems().get(0).message()
				.startsWith("initial has no effect"));
		assertNull(rows.get(1).startsFrom());
		assertEquals(2, engine.runtime.running().indexOf(path("main.frag")));
	}

	// The sheet keeps its rows while only warnings and size lines move,
	// as when typing above a warning, and builds them again for a
	// change of what draws.
	@Test
	public void theGraphIsWhatDrawsWithoutWarningsOrSizeLines() {
		var ink = example("Wallpapers/Ink/main.frag");
		var moved = new ArrayList<RunningPasses.Row>();
		var read = new ArrayList<RunningPasses.Row>();
		for (var r : ink.rows()) {
			var size = r.sizeLine();
			moved.add(new RunningPasses.Row(r.file(), r.kind(), r.output(),
					r.drawn(), r.reads(), r.pictures(), r.words(), r.startsFrom(),
					List.of(new ProjectDiagnostic(ProjectDiagnostic.Severity.WARNING,
							"w", r.file(), 7)),
					new RunningPasses.SizeLine(size.file(), size.line() + 1,
							size.exists(), size.scale(), size.width(),
							size.height()), r.fps() + 1, r.steps(), r.outputs()));
			read.add(new RunningPasses.Row(r.file(), r.kind(), r.output(),
					r.drawn(), r.output() ? List.of() : r.reads(), r.pictures(),
					r.words(), r.startsFrom(), r.problems(), size, r.fps(),
					r.steps(), r.outputs()));
		}

		assertFalse(ink.equals(new RunningPasses(moved)));
		assertTrue(ink.sameGraph(new RunningPasses(moved)));
		assertFalse(ink.sameGraph(new RunningPasses(read)));
		assertFalse(ink.sameGraph(new RunningPasses(moved.subList(1, 3))));
		assertFalse(ink.sameGraph(example("Touch & tilt/Bloom/main.frag")));
	}

	@NonNull
	private static RunningPasses example(@NonNull String shader) {
		Preparation preparation = Preparation.prepare(
				new DirectoryProjectFiles(ExamplesTest.folder()),
				path(shader), ProjectLimits.DEFAULT, BuiltinNames.ALL);
		// Linked only: Ink's sensors do not start on the JVM.
		var errors = new ArrayList<ProjectDiagnostic>();
		var runtime = PlanRuntime.link(new FakeGlDevice(),
				new PlanShader(preparation, 1f, "fix"), null,
				TargetFormats.of(3, ""), () -> false, errors);
		assertTrue(errors.toString(), runtime != null);
		return runtime.running();
	}

	@NonNull
	private static List<String> files(@NonNull List<RunningPasses.Row> rows) {
		var files = new ArrayList<String>();
		for (var row : rows) {
			files.add(row.file().toString());
		}
		return files;
	}

	@NonNull
	private static List<Integer> producers(@NonNull RunningPasses.Row row) {
		var producers = new ArrayList<Integer>();
		for (var read : row.reads()) {
			producers.add(read.row());
		}
		return producers;
	}
}
