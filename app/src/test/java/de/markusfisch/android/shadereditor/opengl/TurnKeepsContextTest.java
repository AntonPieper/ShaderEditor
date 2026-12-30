package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// A turn of the phone: the next screen goes on with the engine and context of
// the one before. The programs and textures made, sent and read are counted.
public class TurnKeepsContextTest extends StateFixture {
	private static final String FIXED = "#pragma se pass size=4x2";

	private final ArrayDeque<Runnable> compiler = new ArrayDeque<>();
	private final List<String> told = new ArrayList<>();
	private int programs;
	private int uploads;
	private int reads;

	// Two texts, which are sent as pictures are, and a past.
	@NonNull
	private Preparation full(@NonNull String past) {
		return prepare("main.frag", lines("#version 300 es",
				"precision highp float;",
				"#pragma se input \"sim.frag\"", "uniform sampler2D sim;",
				"#pragma se input \"a.txt\"", "uniform highp usampler2D a;",
				"#pragma se input \"b.txt\"", "uniform highp usampler2D b;",
				"out vec4 c;",
				"void main() { c = texture(sim, vec2(0)) + " +
						"vec4(texelFetch(a, ivec2(0), 0).r + " +
						"texelFetch(b, ivec2(0), 0).r); }"),
				"sim.frag", past(past), "a.txt", "ho", "b.txt", "hi");
	}

	private void start(@NonNull Preparation shader) throws Exception {
		assertNotEquals(shader.diagnostics().toString(), null, shader.plan());
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		engine.setPlan(shader, 1f, "main.frag", null);
		decoded();
		count();
	}

	// Texts are made off the GL thread.
	private void decoded() throws Exception {
		frame();
		for (var thread : Thread.getAllStackTraces().keySet()) {
			if (thread.getName().equals("PlanImageDecoder")) {
				thread.join();
			}
		}
		frames(3);
	}

	private void count() {
		programs = device.programs.size();
		uploads = device.uploads;
		reads = device.reads;
	}

	private void assertNothingMade() {
		assertEquals("compiles", programs, device.programs.size());
		assertEquals("uploads", uploads, device.uploads);
		assertEquals("read-backs", reads, device.reads);
	}

	private void listen() {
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
	}

	@Test
	public void aTurnMakesSendsAndReadsNothing() throws Exception {
		start(full(FIXED));
		assertNotEquals(0, uploads);
		float before = last("state")[2];
		float random = value("startRandom");
		int past = completed();
		turn().setPlan(full(FIXED), 1f, "main.frag", null);
		frame();
		assertEquals(before + 1, last("state")[2], 0f);
		assertEquals(random, value("startRandom"), 0f);
		assertEquals(past, readBySim());
		assertNothingMade();
	}

	// The second screen goes before it drew, or even set its shader.
	@Test
	public void twoQuickTurns() throws Exception {
		start(full(FIXED));
		float before = last("state")[2];
		turn();
		turn(8, 4).setPlan(full(FIXED), 1f, "main.frag", null);
		turn().setPlan(full(FIXED), 1f, "main.frag", null);
		frame();
		assertEquals(before + 1, last("state")[2], 0f);
		assertNothingMade();
	}

	// The sides of a window with a bar more: as Full screen comes and goes.
	@Test
	public void aTurnInFullScreen() throws Exception {
		start(full(FIXED));
		float before = last("state")[2];
		turn(5, 9).setPlan(full(FIXED), 1f, "main.frag", null);
		frame();
		engine.onSurfaceChanged(5, 11);
		frame();
		assertEquals(before + 2, last("state")[2], 0f);
		assertNothingMade();
	}

	@Test
	public void aTurnWhileABuildRuns() throws Exception {
		engine = new ShaderEngine(host(), device,
				(link, glesVersion, done) -> compiler.add(() -> {
					link.run(true);
					done.run();
				}));
		engine.setPlan(full(FIXED), 1f, "main.frag", null);
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		frame();
		compiler.remove().run();
		decoded();
		var edited = full(FIXED + "\n// edited");
		engine.setPlan(edited, 1f, "main.frag", null);
		frame();
		assertEquals(1, compiler.size());
		count();
		float before = last("state")[2];
		engine.endScreen();
		engine.leaveScreen();
		assertFalse(engine.isSettled());
		engine.onSurfaceChanged(4, 8);
		engine.setPlan(edited, 1f, "main.frag", null);
		frame();
		// The old picture goes on beside the same build, begun once.
		assertEquals(before + 1, last("state")[2], 0f);
		assertEquals(1, compiler.size());
		assertNothingMade();
		compiler.remove().run();
		frames(2);
		assertEquals(0, compiler.size());
		// Of the pass that was edited.
		assertEquals(programs + 1, device.programs.size());
	}

	@Test
	public void aTurnWithAnErrorTellsItAgain() throws Exception {
		start(full(FIXED));
		var broken = prepare("main.frag", "#include \"gone\"\n");
		listen();
		engine.setPlan(broken, 1f, "main.frag", null);
		frame();
		var first = List.copyOf(told);
		assertFalse(first.isEmpty());
		told.clear();
		float before = last("state")[2];
		count();
		turn();
		listen();
		engine.setPlan(broken, 1f, "main.frag", null);
		frame();
		assertEquals(first, told);
		assertEquals(before + 1, last("state")[2], 0f);
		assertNothingMade();
	}

	// Text typed as the screen turned is built; its run starts anew.
	@Test
	public void anEditDuringIt() throws Exception {
		start(sim(FIXED));
		turn().setPlan(sim(FIXED + "\n// edited"), 1f, "main.frag", null);
		frame();
		assertEquals(programs + 1, device.programs.size());
		assertEquals(0f, last("state")[2], 0f);
	}

	// Its state is read once, for a context that may go meanwhile.
	@Test
	public void goingAwayRightAfter() throws Exception {
		start(full(FIXED));
		float before = last("state")[2];
		turn().setPlan(full(FIXED), 1f, "main.frag", null);
		engine.keepState();
		engine.onHidden();
		now += 60 * SECOND;
		engine.onSurfaceChanged(4, 8);
		frame();
		assertEquals(before + 1, last("state")[2], 0f);
		assertEquals(programs, device.programs.size());
		assertEquals(uploads, device.uploads);
	}

	// Only what depends on the size of the window is made anew.
	@Test
	public void aPastOfTheWindowsSizeStartsAnewWithoutABuild()
			throws Exception {
		start(full(""));
		turn().setPlan(full(""), 1f, "main.frag", null);
		frame();
		assertEquals(0f, last("state")[2], 0f);
		assertNothingMade();
	}

	// A shader of the release is told by its text.
	@Test
	public void aTextThatIsTheSameGoesOn() throws Exception {
		var text = full(FIXED);
		start(text);
		turn();
		assertTrue(engine.goesOn(text, 1f));
		// Asked once: what is set later on this screen runs anew.
		assertFalse(engine.goesOn(text, 1f));
		frame();
		assertNothingMade();
		turn();
		assertFalse(engine.goesOn(text, .5f));
	}

	// Its request would wait in the engine, and hold the screen.
	@Test
	public void aPictureThatCouldNotBeTakenIsAnsweredAsTheScreenGoes()
			throws Exception {
		start(full(FIXED));
		engine.setPlan(full(FIXED + "\n// edited"), 1f, "main.frag", null);
		var answers = new ArrayList<byte[]>();
		engine.requestThumbnail(answers::add);
		turn();
		assertEquals(1, answers.size());
		assertNull(answers.get(0));
		engine.requestThumbnail(answers::add);
		assertEquals("the next screen's waits", 1, answers.size());
	}

	// The screen that ended hears nothing more.
	@Test
	public void theScreenBeforeHearsNothing() throws Exception {
		int[] asked = {0};
		start(full(FIXED));
		listen();
		engine.setRenderRequester(() -> ++asked[0]);
		engine.endScreen();
		engine.leaveScreen();
		told.clear();
		asked[0] = 0;
		engine.onSurfaceChanged(4, 8);
		engine.setPlan(prepare("main.frag", "#include \"gone\"\n"), 1f,
				"main.frag", null);
		frame();
		assertEquals(List.of(), told);
		assertEquals(0, asked[0]);
	}
}
