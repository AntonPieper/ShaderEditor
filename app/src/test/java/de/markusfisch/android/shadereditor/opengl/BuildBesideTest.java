package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// A build whose programs are made beside the thread that draws: the test
// says when that thread gets to it, so every order of events is forced.
public class BuildBesideTest {
	private static final int PASSES = 3;

	private final ProgramCounter device = new ProgramCounter();
	// What waits for the compiler, of all engines.
	private final ArrayDeque<Runnable> compiler = new ArrayDeque<>();
	private final List<String> told = new ArrayList<>();
	// Of a context that shares nothing.
	private final ProgramCounter apart = new ProgramCounter();
	private Way way = link -> link.run(true);
	private ShaderEngine engine;
	private int asked;
	private int warmedBefore;
	// The host has no other thread.
	private boolean alone;

	private interface Way {
		void make(@NonNull PlanLink link);
	}

	@Before
	public void show() {
		engine = engine();
		set("1");
		engine.drawFrame();
		assertEquals(0, compiled());
		compile();
		engine.drawFrame();
		assertShows("1");
		device.compiled.clear();
		asked = 0;
		warmedBefore = warmed();
	}

	@NonNull
	private ShaderEngine engine() {
		var engine = new ShaderEngine(UniformSourcesTest.HOST, device,
				(link, glesVersion, done) -> {
					if (alone) {
						Builder.BETWEEN_FRAMES.build(link, glesVersion, done);
						return;
					}
					compiler.add(() -> {
						way.make(link);
						done.run();
					});
				});
		engine.setRenderRequester(() -> ++asked);
		engine.setListener(new ShaderEngine.Listener() {
			@Override
			public void onDiagnostics(
					@NonNull List<ProjectDiagnostic> diagnostics) {
				for (var diagnostic : diagnostics) {
					told.add(diagnostic.message());
				}
			}

			@Override
			public void onFramesPerSecond(int fps) {
			}
		});
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		return engine;
	}

	@Test
	public void thePictureGoesOnAndNothingIsCompiledWhereItIsDrawn() {
		set("2");
		for (int i = 0; i < 5; ++i) {
			assertShows("1");
		}
		assertEquals(0, compiled());
		assertEquals(1, compiler.size());
		compile();
		assertEquals(PASSES, compiled());
		// Done, and a view that draws on demand is asked for a frame.
		assertTrue(asked > 0);
		device.compiled.clear();
		assertShows("2");
		assertEquals(0, compiled());
		assertEquals(PASSES, there());
	}

	@Test
	public void aNewerEditStopsItBetweenTwoPrograms() {
		for (int at = 1; at < PASSES; ++at) {
			set("2");
			engine.drawFrame();
			during(at, () -> set("3"));
			device.compiled.clear();
			compile();
			assertEquals(at, compiled());
			// Still one at a time: the newest begins once that one ended.
			assertEquals(0, compiler.size());
			assertShows("1");
			assertEquals(1, compiler.size());
			compile();
			assertShows("3");
			assertEquals(PASSES, there());
			set("1");
			engine.drawFrame();
			compile();
			assertShows("1");
		}
		assertEquals(List.of(), told);
	}

	// Many edits while one compiles: only the last is built.
	@Test
	public void whatWaitsAndIsReplacedIsNeverCompiled() {
		set("2");
		engine.drawFrame();
		for (int i = 3; i < 9; ++i) {
			set("" + i);
			assertShows("1");
		}
		compile();
		assertEquals(0, compiled());
		engine.drawFrame();
		compile();
		assertShows("8");
		assertEquals(PASSES, compiled());
	}

	// Replaced once it was done, before a frame came for it.
	@Test
	public void aFinishedBuildThatWasReplacedLeavesNothing() {
		set("2");
		engine.drawFrame();
		compile();
		set("3");
		assertShows("1");
		assertEquals(PASSES, there());
		compile();
		assertShows("3");
		assertEquals(PASSES, there());
	}

	@Test
	public void aBuildThatFailsLeavesThePicture() {
		set("not_compiled");
		engine.drawFrame();
		compile();
		assertEquals(List.of(), told);
		assertShows("1");
		assertEquals("not_compiled", told.get(0));
		assertEquals(PASSES, there());
	}

	// Paused, no frame comes by itself: the one asked for shows it.
	@Test
	public void aPausedPictureChangesWithTheFrameAskedFor() {
		engine.setPaused(true);
		engine.drawFrame();
		set("2");
		int from = device.draws.size();
		engine.drawFrame();
		for (var draw : device.draws.subList(from, device.draws.size())) {
			assertFalse(draw.toString(), String.valueOf(
					device.there.get(draw.program())).contains("/2/"));
		}
		asked = 0;
		compile();
		assertTrue(asked > 0);
		assertShows("2");
	}

	// The context goes while it compiles: before the compiler got to it, in
	// the middle, and after. Nothing of it is used in the next.
	@Test
	public void theContextIsLostMeanwhile() {
		for (int at = 0; at <= PASSES; ++at) {
			var name = "a" + at;
			set(name);
			engine.drawFrame();
			device.compiled.clear();
			var lost = new HashSet<Integer>();
			Runnable lose = () -> {
				engine.onHidden();
				lost.addAll(device.there.keySet());
				engine.onContextCreated(3);
				engine.onSurfaceChanged(8, 4);
			};
			if (at == 0) {
				lose.run();
			} else {
				during(at, lose);
			}
			compile();
			assertEquals(at, compiled());
			device.there.keySet().removeAll(lost);
			engine.drawFrame();
			compile();
			assertShows(name);
			for (var id : lost) {
				assertFalse(device.there.containsKey(id));
			}
			device.there.clear();
			engine.onContextCreated(3);
			engine.onSurfaceChanged(8, 4);
			engine.drawFrame();
			compile();
			assertShows(name);
			assertEquals(PASSES, there());
		}
		assertEquals(List.of(), told);
	}

	// Home while it compiles, and the context stays: the build is made out
	// of sight, once, and the picture before stands until then.
	@Test
	public void aBuildGoesOnOutOfSight() {
		for (int at = 0; at <= PASSES; ++at) {
			var name = "a" + at;
			set(name);
			engine.drawFrame();
			device.compiled.clear();
			if (at == 0) {
				engine.onHidden();
			} else {
				during(at, engine::onHidden);
			}
			compile();
			engine.onSurfaceChanged(8, 4);
			assertShows(name);
			assertEquals(PASSES, compiled());
			assertEquals(0, compiler.size());
			assertEquals(PASSES, there());
		}
		assertEquals(List.of(), told);
	}

	// A turn: another engine has the picture, and waits for the compiler
	// that the one before still has.
	@Test
	public void aTurnWaitsForTheOneCompiler() {
		set("2");
		engine.drawFrame();
		var before = engine;
		var earlier = before.drawn("");
		before.onDetached();
		device.there.clear();
		engine = engine();
		engine.setPlan(project("2"), 1f, "", earlier);
		engine.drawFrame();
		assertEquals(2, compiler.size());
		compiler.remove().run();
		assertEquals(0, compiled());
		compile();
		assertShows("2");
	}

	// What draws ends while a build that took over its programs is made.
	@Test
	public void keptProgramsOutliveTheBuildTheyAreOf() {
		var edited = project("1", "// edited");
		engine.setPlan(edited, 1f, "", null);
		engine.drawFrame();
		compile();
		assertEquals(1, compiled());
		device.allocating = () -> device.failAt = "allocateTexture2D";
		engine.onSurfaceChanged(16, 8);
		device.allocating = () -> {
		};
		device.failAt = null;
		assertShows("1");
		assertEquals(PASSES, there());
	}

	@Test
	public void aNumberTurnedMeanwhileIsTheOneItStartsWith() {
		var tuning = new Tuning("se_tune0", Tuning.Type.FLOAT, 1);
		engine.continuePlan(prepare("main.frag",
				"void main() { gl_FragColor = vec4(se_tune0); }"), 1f, "",
				List.of(tuning), null);
		engine.drawFrame();
		compile();
		tuning.set(7);
		engine.applyTuning();
		engine.drawFrame();
		boolean seen = false;
		for (var draw : device.draws) {
			var value = draw.uniforms().get("se_tune0");
			// Not the draw nobody sees, which had no value yet.
			if (value != null && !draw.viewport().equals("1x1")) {
				assertEquals(7f, value[0], 0f);
				seen = true;
			}
		}
		assertTrue(seen);
	}

	// Each new program draws once into one pixel of its own formats, so the
	// picture's thread does not wait for what a driver leaves to that.
	@Test
	public void newProgramsDrawOnceBeforeThePictureHasThem() {
		int from = device.draws.size();
		var objects = new HashSet<>(device.live);
		engine.setPlan(project("1", "// edited"), 1f, "", null);
		engine.drawFrame();
		int drawn = device.draws.size();
		compile();
		var warm = device.draws.subList(drawn, device.draws.size());
		assertTrue(drawn > from);
		assertEquals(1, warm.size());
		assertEquals("1x1", warm.get(0).viewport());
		assertTrue(warm.get(0).target() != 0);
		assertTrue(device.there.get(warm.get(0).program())
				.contains("// edited"));
		assertEquals(objects, device.live);
	}

	@Test
	public void aMillionPointsAreWarmedByThree() {
		engine.setPlan(prepare(
				"main.frag", lines("#version 300 es",
						"precision mediump float;",
						"#pragma se output format=r8",
						"out vec4 color;",
						"void main() { color = vec4(1.0); }"),
				"main.vert", lines("#version 300 es",
						"#pragma se draw points vertices=1000000 blend=add",
						"void main() { gl_Position = vec4(1.0); }")),
				1f, "", null);
		engine.drawFrame();
		int from = device.draws.size();
		compile();
		var warm = new ArrayList<>(
				device.draws.subList(from, device.draws.size()));
		engine.drawFrame();
		assertEquals(List.of(), told);
		assertEquals(1, warm.size());
		var draw = warm.get(0).drawn();
		assertEquals(3, draw.vertices());
		assertEquals(1, draw.copies());
		assertEquals(HostDirective.Mode.POINTS, draw.mode());
		assertEquals(HostDirective.Blend.ADD, draw.blend());
	}

	// ANGLE: made apart first, then where it is drawn, one a frame.
	@Test
	public void apartItIsRehearsedAndThenMadeOneAFrame() {
		rehearses();
		set("2");
		assertShows("1");
		compile();
		assertEquals(0, compiled());
		assertEquals(PASSES, count(apart.compiled));
		assertEquals(PASSES, apart.draws.size());
		// All it made is gone, and none of it is taken for one of here.
		assertEquals(0, apart.there.size());
		assertEquals(Set.of(), apart.live);
		for (int i = 1; i < PASSES; ++i) {
			asked = 0;
			assertShows("1");
			assertEquals(i, compiled());
			assertEquals(i, warmed());
			assertTrue(asked > 0);
		}
		assertShows("2");
		assertEquals(PASSES, compiled());
		assertEquals(PASSES, warmed());
		assertEquals(PASSES, there());
		assertEquals(PASSES, count(apart.compiled));
	}

	@Test
	public void apartAnEditMakesOnlyWhatItChanged() {
		rehearses();
		engine.setPlan(project("1", "// edited"), 1f, "", null);
		engine.drawFrame();
		compile();
		assertEquals(1, count(apart.compiled));
		assertEquals(1, apart.draws.size());
		assertShows("1");
		assertEquals(1, compiled());
		assertEquals(1, warmed());
		assertEquals(PASSES, there());
	}

	// Replaced while it is rehearsed, and after each program made here.
	@Test
	public void apartANewerEditStopsIt() {
		rehearses();
		set("2");
		engine.drawFrame();
		apart.meanwhile = () -> set("3");
		compile();
		apart.meanwhile = () -> {
		};
		assertEquals(1, count(apart.compiled));
		for (int at = 1; at < PASSES; ++at) {
			assertShows("1");
			compile();
			device.compiled.clear();
			for (int i = 0; i < at; ++i) {
				assertShows("1");
			}
			assertEquals(at, compiled());
			set("" + (3 + at));
		}
		assertShows("1");
		assertEquals(PASSES, there());
		compile();
		for (int i = 1; i < PASSES; ++i) {
			assertShows("1");
		}
		assertShows("" + (2 + PASSES));
		assertEquals(PASSES, there());
		assertEquals(List.of(), told);
	}

	@Test
	public void apartABuildThatFailsIsToldOnceForEachPass() {
		rehearses();
		set("not_compiled");
		engine.drawFrame();
		compile();
		assertEquals(List.of(), told);
		for (int i = 0; i < PASSES; ++i) {
			assertShows("1");
		}
		assertEquals("not_compiled", told.get(0));
		assertEquals(PASSES, Collections.frequency(told, "not_compiled"));
		assertEquals(PASSES, there());
	}

	// Home while it is rehearsed, and between two programs made here.
	@Test
	public void apartTheContextIsLostMeanwhile() {
		rehearses();
		for (int made = 0; made < PASSES; ++made) {
			var name = "a" + made;
			set(name);
			engine.drawFrame();
			if (made == 0) {
				apart.meanwhile = engine::onHidden;
			}
			compile();
			apart.meanwhile = () -> {
			};
			for (int i = 0; i < made; ++i) {
				engine.drawFrame();
			}
			if (made > 0) {
				engine.onHidden();
			}
			device.there.clear();
			engine.onContextCreated(3);
			engine.onSurfaceChanged(8, 4);
			engine.drawFrame();
			compile();
			for (int i = 1; i < PASSES; ++i) {
				engine.drawFrame();
			}
			assertShows(name);
			assertEquals(PASSES, there());
		}
		assertEquals(List.of(), told);
	}

	// The other context is made, and then cannot be entered.
	@Test
	public void withoutTheOtherContextItIsMadeWhereItIsDrawn() {
		way = PlanLink::runWhereItIsDrawn;
		set("2");
		engine.drawFrame();
		compile();
		for (int i = 1; i < PASSES; ++i) {
			assertShows("1");
			assertEquals(i, compiled());
		}
		assertShows("2");
		assertEquals(List.of(), told);
		assertEquals(PASSES, there());
	}

	@Test
	public void aloneItIsMadeOneAFrameAndBeginsAtOnce() {
		alone = true;
		set("2");
		for (int i = 1; i < PASSES; ++i) {
			asked = 0;
			assertShows("1");
			assertEquals(i, compiled());
			assertTrue(asked > 0);
		}
		assertShows("2");
		assertEquals(PASSES, compiled());
		assertEquals(PASSES, there());
	}

	// FakeGlDevice refuses to finish what is not made: that would wait.
	@Test
	public void aDriverThatSaysWhenIsGivenAllAtOnce() {
		tells();
		set("2");
		for (int i = 0; i < 3; ++i) {
			asked = 0;
			assertShows("1");
			assertEquals(PASSES, device.beingMade.size());
			assertTrue(asked > 0);
		}
		// In any order; the picture comes whole.
		while (device.beingMade.size() > 1) {
			device.beingMade.remove(device.beingMade.size() - 1);
			assertShows("1");
		}
		device.beingMade.clear();
		assertShows("2");
		assertEquals(PASSES, there());
		assertEquals(List.of(), told);
	}

	@Test
	public void ofAnEditOnlyWhatItChangedIsGiven() {
		tells();
		engine.setPlan(project("1", "// edited"), 1f, "", null);
		engine.drawFrame();
		assertEquals(1, device.beingMade.size());
		device.beingMade.clear();
		assertShows("1");
		assertEquals(1, compiled());
		assertEquals(PASSES, there());
	}

	@Test
	public void aNewerEditDropsWhatTheDriverStillMakes() {
		tells();
		int objects = device.live.size();
		for (int made = 0; made < PASSES; ++made) {
			set("2");
			assertShows("1");
			device.beingMade.subList(0, made).clear();
			assertShows("1");
			set("3");
			assertShows("1");
			assertEquals(PASSES, device.beingMade.size());
			for (var program : device.beingMade) {
				assertTrue(program.fragmentSource().contains("/3/"));
			}
			// The kept programs of an edit go back to what draws.
			set("1");
			engine.drawFrame();
			assertEquals(0, device.beingMade.size());
			assertShows("1");
			assertEquals(PASSES, there());
			assertEquals(objects, device.live.size());
		}
		assertEquals(List.of(), told);
	}

	// The programs it took over wait behind the one that is not made.
	@Test
	public void aDroppedEditGivesBackWhatItTookOver() {
		tells();
		engine.setPlan(edited("1", PASSES - 1, "// edited"), 1f, "", null);
		engine.drawFrame();
		assertEquals(1, device.beingMade.size());
		set("3");
		assertShows("1");
		device.beingMade.clear();
		assertShows("3");
		assertEquals(PASSES, there());
	}

	@Test
	public void errorsComeInTheOrderOfThePassesWhicheverIsMadeFirst() {
		var expected = errors(() -> {
		});
		tells();
		assertEquals(PASSES, expected.size());
		assertEquals(expected, errors(() -> {
			assertEquals(PASSES, device.beingMade.size());
			while (!device.beingMade.isEmpty()) {
				device.beingMade.remove(device.beingMade.size() - 1);
				engine.drawFrame();
			}
		}));
		assertShows("1");
		assertEquals(PASSES, there());
	}

	// What a build that cannot work says, once made has let it be made.
	@NonNull
	private List<ProjectDiagnostic> errors(@NonNull Runnable made) {
		var errors = new ArrayList<ProjectDiagnostic>();
		engine.setListener(new ShaderEngine.Listener() {
			@Override
			public void onDiagnostics(
					@NonNull List<ProjectDiagnostic> diagnostics) {
				errors.addAll(diagnostics);
			}

			@Override
			public void onFramesPerSecond(int fps) {
			}
		});
		alone = true;
		set("not_compiled");
		engine.drawFrame();
		made.run();
		for (int i = 0; i < PASSES; ++i) {
			engine.drawFrame();
		}
		return errors;
	}

	// Lost with none made, some, and all but one; and out of sight without
	// a loss, where the driver goes on.
	@Test
	public void theContextIsLostWhileTheDriverMakes() {
		tells();
		for (int made = 0; made < PASSES; ++made) {
			for (boolean lost : new boolean[]{true, false}) {
				var name = "a" + made + lost;
				set(name);
				engine.drawFrame();
				device.beingMade.subList(0, made).clear();
				engine.drawFrame();
				engine.onHidden();
				if (lost) {
					device.beingMade.clear();
					device.there.clear();
					engine.onContextCreated(3);
				}
				engine.onSurfaceChanged(8, 4);
				engine.drawFrame();
				assertEquals(lost ? PASSES : PASSES - made,
						device.beingMade.size());
				device.beingMade.clear();
				assertShows(name);
				assertEquals(PASSES, there());
			}
		}
		assertEquals(List.of(), told);
	}

	// Another engine may hold the compiler for seconds.
	@Test
	public void anErrorThatNeedsNoCompilerDoesNotWaitForIt() {
		var wrong = prepare("main.frag", lines(
				"#pragma se input \"gone.frag\"", "uniform sampler2D gone;",
				"void main() { gl_FragColor = texture2D(gone, vec2(0)); }"));
		assertNull(wrong.plan());
		engine.setPlan(wrong, 1f, "", null);
		engine.drawFrame();
		assertEquals(0, compiler.size());
		assertEquals(1, told.size());
	}

	// A pass with where= is drawn whole at first, and then by points.
	@Test
	public void aWherePassIsWarmedByAllItIsDrawnBy() {
		engine.setPlan(tiled(), 1f, "", null);
		engine.drawFrame();
		compile();
		var warm = new HashSet<HostDirective.Mode>();
		var drawn = new HashSet<HostDirective.Mode>();
		for (int i = 0; i < 4; ++i) {
			engine.drawFrame();
		}
		for (var draw : device.draws) {
			// Not the program that keeps what rests.
			if (draw.drawn() != null && !device.there.get(draw.program())
					.contains("blank")) {
				(draw.viewport().equals("1x1") ? warm : drawn)
						.add(draw.drawn().mode());
			}
		}
		assertTrue(drawn.contains(HostDirective.Mode.POINTS));
		assertTrue(drawn + " of " + warm, warm.containsAll(drawn));
		assertTrue(warm.contains(HostDirective.Mode.TRIANGLE_STRIP));
	}

	@NonNull
	private static Preparation tiled() {
		return prepare("main.frag", lines("#version 300 es",
				"#pragma se input \"world.frag\"",
				"uniform highp sampler2D world;",
				"uniform highp float time;",
				"out highp vec4 c;", "void main() {}"),
				"world.frag", lines("#version 300 es",
				"#pragma se pass size=8x8 where=\"mask.frag\"",
				"#pragma se input self frame=previous",
				"uniform highp sampler2D own;",
				"out highp vec4 c;", "void main() {}"),
				"mask.frag", lines("#version 300 es",
				"#pragma se pass size=2x2", "uniform highp int frame;",
				"out highp vec4 c;", "void main() {}"));
	}

	private void tells() {
		alone = true;
		device.tellsWhenMade = true;
	}

	private void rehearses() {
		way = link -> link.rehearse(apart);
	}

	// Draws nobody sees, where the picture is drawn.
	private int warmed() {
		int count = 0;
		for (var draw : device.draws) {
			count += draw.viewport().equals("1x1") ? 1 : 0;
		}
		return count - warmedBefore;
	}

	// Of the picture: the surface's own program comes with the context.
	private int compiled() {
		return count(device.compiled);
	}

	private int there() {
		return count(device.there.values());
	}

	private static int count(@NonNull Iterable<String> texts) {
		int count = 0;
		for (var text : texts) {
			count += text.contains("NAME") ? 1 : 0;
		}
		return count;
	}

	private void compile() {
		assertTrue(compiler.size() > 0);
		while (!compiler.isEmpty()) {
			compiler.remove().run();
		}
	}

	// Runs then once the program compiled as the at-th from now is.
	private void during(int at, @NonNull Runnable then) {
		var left = new int[]{at};
		device.meanwhile = () -> {
			if (--left[0] == 0) {
				then.run();
			}
		};
	}

	private void set(@NonNull String name) {
		engine.setPlan(project(name), 1f, "", null);
	}

	// What the next frame shows, all of it.
	private void assertShows(@NonNull String name) {
		int from = device.draws.size();
		engine.drawFrame();
		var programs = new HashSet<Integer>();
		for (var draw : device.draws.subList(from, device.draws.size())) {
			var text = device.there.get(draw.program());
			if (text != null && text.contains("NAME") &&
					!draw.viewport().equals("1x1")) {
				assertTrue(name, text.contains("/" + name + "/"));
				programs.add(draw.program());
			}
		}
		assertEquals(PASSES, programs.size());
	}

	// A chain of passes, each of which says the name; more is in the first.
	@NonNull
	private static Preparation project(@NonNull String name,
			@NonNull String... more) {
		return edited(name, 0, String.join("\n", more));
	}

	// The last file is the first pass to be made.
	@NonNull
	private static Preparation edited(@NonNull String name, int file,
			@NonNull String more) {
		var files = new ArrayList<String>();
		for (int i = 0; i < PASSES; ++i) {
			boolean last = i == PASSES - 1;
			files.add(i == 0 ? "main.frag" : i + ".frag");
			files.add(lines(
					last ? "" : "#pragma se input \"" + (i + 1) + ".frag\"",
					last ? "" : "uniform sampler2D next;",
					"uniform float time;",
					"#define NAME /" + name + "/",
					i == file ? more : "",
					"void main() { gl_FragColor = vec4(time); }"));
		}
		return prepare(files.toArray(new String[0]));
	}
}
