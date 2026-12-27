package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.junit.Test;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.RenderPlan;

// A build compiles only the programs whose text is not one of the build
// that draws, and either can go first.
public class KeptProgramsTest {
	private static final String TAIL = lines(
			"uniform float time;",
			"void main() { gl_FragColor = vec4(time + 1.0); }");

	private final ProgramCounter device = new ProgramCounter();
	private final ShaderEngine engine = new ShaderEngine(
			UniformSourcesTest.HOST, device);
	private final List<ProjectDiagnostic> told = new ArrayList<>();
	// main reads a and b; a and b read c; a and c include wave.glsl.
	private final Map<String, String> files = new LinkedHashMap<>(Map.of(
			"main.frag", reads("a", "b") + "// main\n" + TAIL,
			"a.frag", reads("c") + "#include \"wave.glsl\"\n// a\n" + TAIL,
			"b.frag", reads("c") + "// b\n" + TAIL,
			"c.frag", "#include \"wave.glsl\"\n// c\n" + TAIL,
			"wave.glsl", "float wave() { return 1.0; }\n"));

	private void start(int glesVersion) {
		engine.setListener(new ShaderEngine.Listener() {
			@Override
			public void onDiagnostics(
					@NonNull List<ProjectDiagnostic> diagnostics) {
				told.clear();
				told.addAll(diagnostics);
			}

			@Override
			public void onFramesPerSecond(int fps) {
			}
		});
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		assertCompiles("a", "b", "c", "main");
	}

	@Test
	public void anEditCompilesWhatReadsTheFile() {
		for (int version = 2; version <= 3; ++version) {
			start(version);
			assertCompiles();
			edit("wave.glsl", "1.0", "2.0");
			assertCompiles("a", "c");
			edit("b.frag", "1.0", "3.0");
			assertCompiles("b");
			edit("main.frag", "1.0", "3.0");
			assertCompiles("main");
			edit("wave.glsl", "2.0", "1.0");
			edit("b.frag", "3.0", "1.0");
			edit("main.frag", "3.0", "1.0");
			device.there.clear();
		}
	}

	@Test
	public void aPassAddedRemovedOrRenamed() {
		start(3);
		files.put("d.frag", "// d\n" + TAIL);
		files.put("b.frag", reads("c", "d") + "// b\n" + TAIL);
		assertCompiles("b", "d");
		files.put("b.frag", reads("c") + "// b\n" + TAIL);
		assertCompiles("b");
		// Only who names it has another text.
		files.put("e.frag", files.remove("c.frag"));
		files.put("a.frag", reads("e") + "#include \"wave.glsl\"\n// a\n" +
				TAIL);
		files.put("b.frag", reads("e") + "// b\n" + TAIL);
		assertCompiles("a", "b");
	}

	// Two passes of one text have a program each, before and after: each
	// has values of its own.
	@Test
	public void passesOfTheSameTextShareNone() {
		files.put("b.frag", files.get("a.frag"));
		files.put("d.frag", files.get("a.frag"));
		files.put("main.frag", reads("a", "b") + "// main\n" + TAIL);
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		assertCompiles("a", "a", "c", "main");
		files.put("main.frag", reads("a", "b", "d") + "// main\n" + TAIL);
		assertCompiles("a", "main");
	}

	@Test
	public void anErrorInOnePassAndItsCure() {
		start(3);
		var drawing = new HashSet<>(device.there.keySet());
		edit("c.frag", "1.0", "not_compiled");
		set();
		engine.drawFrame();
		assertEquals(1, told.size());
		assertEquals(drawing, device.there.keySet());
		engine.drawFrame();
		assertDraws();
		device.compiled.clear();
		edit("c.frag", "not_compiled", "4.0");
		assertCompiles("c");
		assertEquals(List.of(), told);
	}

	@Test
	public void replacedAtEveryPass() {
		start(3);
		var drawing = new HashSet<>(device.there.keySet());
		for (int at = 1; at <= 2; ++at) {
			var left = new int[]{at};
			device.meanwhile = () -> {
				if (--left[0] == 0) {
					engine.request();
				}
			};
			device.compiled.clear();
			edit("wave.glsl", "1.0", "2.0");
			set();
			engine.drawFrame();
			assertEquals(at, device.compiled.size());
			assertEquals(drawing, device.there.keySet());
			engine.drawFrame();
			assertDraws();
			edit("wave.glsl", "2.0", "1.0");
		}
		device.compiled.clear();
		assertCompiles();
	}

	// A build can go before the one that draws, as when it is replaced
	// while its images load.
	@Test
	public void whicheverGoesFirstTheOtherKeepsThem() {
		for (boolean newerFirst : new boolean[]{false, true}) {
			var older = link(null);
			edit("c.frag", "1.0", "2.0");
			var newer = link(older);
			edit("c.frag", "2.0", "1.0");
			var last = newerFirst ? older : newer;
			assertEquals(5, device.there.size());
			(newerFirst ? newer : older).release();
			var kept = new HashSet<Integer>();
			for (var pass : last.passes()) {
				assertTrue(pass.program.isValid());
				kept.add(pass.program.getId());
			}
			assertEquals(4, kept.size());
			assertEquals(kept, device.there.keySet());
			last.release();
			assertEquals(Map.of(), device.there);
		}
	}

	// Wherever memory runs out while a pass is made of a kept program: the
	// build that draws stays its only owner.
	@Test
	public void aPassThatDoesNotFitIntoMemoryKeepsNoProgram() {
		var older = link(null);
		var plan = project().plan();
		int failed = 0;
		for (int uses = 0; ; ++uses) {
			var held = new ArrayList<>(older.passes());
			for (var pass : held) {
				pass.program.share();
			}
			var pass = linkWith(new ScarceMemory(uses), plan, held);
			for (var left : held) {
				assertFalse(left.program.release());
			}
			if (pass != null) {
				assertEquals(3, held.size());
				pass.release();
				break;
			}
			++failed;
		}
		assertTrue(failed > 1);
		assertEquals(4, device.there.size());
		older.release();
		assertEquals(Map.of(), device.there);
	}

	@Nullable
	private PlanPass linkWith(@NonNull List<Tuning> tunings,
			@NonNull RenderPlan plan, @NonNull List<PlanPass> held) {
		PlanPass.Making making = null;
		try {
			making = PlanPass.start(device, plan, 0, 3, tunings, held);
			held.remove(making.replaces());
			return PlanPass.finish(making, "fix", tunings,
					new ArrayList<>());
		} catch (OutOfMemoryError e) {
			if (making != null) {
				making.drop();
			}
			return null;
		}
	}

	// No tunings, and no memory once they were looked through this often.
	private static final class ScarceMemory extends AbstractList<Tuning> {
		private int uses;

		private ScarceMemory(int uses) {
			this.uses = uses;
		}

		@Override
		public Tuning get(int index) {
			throw new IndexOutOfBoundsException();
		}

		@Override
		public int size() {
			return 0;
		}

		@NonNull
		@Override
		public Iterator<Tuning> iterator() {
			if (uses-- == 0) {
				throw new OutOfMemoryError();
			}
			return super.iterator();
		}
	}

	@Test
	public void bothGoWithTheContext() {
		var older = link(null);
		var newer = link(older);
		newer.discard();
		older.discard();
		// A name may be another program's in the next context.
		assertFalse(device.calls.contains("deleteProgram"));
		for (var pass : newer.passes()) {
			assertFalse(pass.program.isValid());
		}
	}

	// Its uniform goes with its number: not even a build with the same
	// text and the same number takes it.
	@Test
	public void aProgramWithATunedNumberIsNotTaken() {
		start(3);
		var tuning = new Tuning("se_tune0", Tuning.Type.FLOAT, 1);
		edit("c.frag", "1.0", "se_tune0");
		for (int i = 0; i < 2; ++i) {
			device.compiled.clear();
			engine.continuePlan(project(), 1f, "", List.of(tuning), null);
			engine.drawFrame();
			assertEquals(List.of("c"), names());
			engine.drawFrame();
			assertDraws();
		}
		device.compiled.clear();
		edit("c.frag", "se_tune0", "1.0");
		assertCompiles("c");
	}

	// A new program reads zero until the engine writes it, and so does
	// one that drew for the build before.
	@Test
	public void nothingOfTheBuildBeforeIsRead() {
		var pointers = lines("uniform vec3 pointers[10];",
				"void main() { gl_FragColor = pointers[0].xyzz; }");
		files.put("c.frag", "// c\n" + pointers);
		start(3);
		engine.pointer(new Touch(Touch.DOWN, new float[]{2f, 1f, 1f}, 1));
		engine.drawFrame();
		assertEquals(2f, pointers()[0], 0f);
		engine.pointer(new Touch(Touch.UP, new float[]{2f, 1f, 1f}, 1));
		engine.drawFrame();
		device.compiled.clear();
		edit("main.frag", "1.0", "2.0");
		assertCompiles("main");
		assertArrayEquals(new float[10 * 3], pointers(), 0f);
	}

	@Test
	public void aPassWithAVertexShaderOfItsOwn() {
		var dots = lines("#version 300 es",
				"#pragma se draw points vertices=3 blend=add",
				"void main() { gl_Position = vec4(1.0); }");
		files.put("c.vert", dots);
		files.put("c.frag", lines("#version 300 es",
				"precision mediump float;",
				"// c",
				"out vec4 color;",
				"void main() { color = vec4(1.0); }"));
		start(3);
		edit("main.frag", "1.0", "2.0");
		assertCompiles("main");
		edit("c.vert", "1.0", "2.0");
		assertCompiles("c");
	}

	// b takes its size from c: edited there, no program is compiled, and
	// both draw at the new size.
	@Test
	public void aKeptProgramDrawsAtTheNewSizeOfItsPass() {
		files.put("b.frag", lines(
				"#pragma se pass size=\"c.frag\" scale=0.5", "// b",
				"uniform vec2 resolution;",
				"void main() { gl_FragColor = resolution.xyxy; }"));
		files.put("c.frag", "#pragma se pass size=64x32\n// c\n" + TAIL);
		start(3);
		assertEquals("32x16", drawnBy("b").viewport());
		edit("c.frag", "64x32", "128x16");
		assertCompiles();
		assertEquals("128x16", drawnBy("c").viewport());
		var draw = drawnBy("b");
		assertEquals("64x8", draw.viewport());
		assertArrayEquals(new float[]{64f, 8f},
				draw.uniforms().get("resolution"), 0f);
	}

	@NonNull
	private FakeGlDevice.Draw drawnBy(@NonNull String name) {
		for (int i = device.draws.size() - 1; i >= 0; --i) {
			var text = device.there.get(device.draws.get(i).program());
			if (text != null && text.contains("// " + name + "\n")) {
				return device.draws.get(i);
			}
		}
		throw new AssertionError(name);
	}

	// The wallpaper beside the editor has a context of its own.
	@Test
	public void anotherEngineTakesNothing() {
		start(3);
		var other = new ProgramCounter();
		var wallpaper = new ShaderEngine(UniformSourcesTest.HOST, other);
		wallpaper.onContextCreated(3);
		wallpaper.onSurfaceChanged(8, 4);
		wallpaper.setPlan(project(), 1f, "", null);
		wallpaper.drawFrame();
		assertEquals(4, names(other).size());
		edit("b.frag", "1.0", "2.0");
		assertCompiles("b");
		wallpaper.drawFrame();
		for (var draw : other.draws) {
			assertTrue(other.there.containsKey(draw.program()));
		}
	}

	private void edit(@NonNull String file, @NonNull String from,
			@NonNull String to) {
		assertTrue(files.get(file).contains(from));
		files.put(file, files.get(file).replace(from, to));
	}

	private void set() {
		engine.setPlan(project(), 1f, "", null);
	}

	@NonNull
	private Preparation project() {
		var all = new ArrayList<String>();
		files.forEach((path, text) -> all.addAll(List.of(path, text)));
		var preparation = prepare(all.toArray(new String[0]));
		assertNotNull(preparation.diagnostics().toString(),
				preparation.plan());
		return preparation;
	}

	// Builds the files as they are now, which compiles these passes, and
	// leaves the programs of this build only.
	private void assertCompiles(@NonNull String... names) {
		device.compiled.clear();
		set();
		engine.drawFrame();
		assertEquals(List.of(names), names());
		engine.drawFrame();
		assertDraws();
		assertEquals(project().plan().passes().size(),
				names(device.there.values()).size());
	}

	// The newest frame, with programs that are there.
	private void assertDraws() {
		int from = device.draws.size();
		engine.drawFrame();
		assertTrue(device.draws.size() > from);
		for (var draw : device.draws.subList(from, device.draws.size())) {
			assertTrue(device.there.containsKey(draw.program()));
		}
	}

	@NonNull
	private PlanRuntime link(@Nullable PlanRuntime before) {
		var errors = new ArrayList<ProjectDiagnostic>();
		var build = PlanRuntime.link(device,
				new PlanShader(project(), 1f, "fix"), before,
				TargetFormats.of(3, ""), () -> false, errors);
		assertNotNull(errors.toString(), build);
		return build;
	}

	@NonNull
	private List<String> names() {
		return names(device);
	}

	@NonNull
	private static List<String> names(@NonNull ProgramCounter device) {
		return names(device.compiled);
	}

	// The passes these texts are of, by their comments.
	@NonNull
	private static List<String> names(
			@NonNull java.util.Collection<String> texts) {
		var names = new ArrayList<String>();
		for (var text : texts) {
			for (var name : List.of("a", "b", "c", "d", "main")) {
				if (text.contains("// " + name + "\n")) {
					names.add(name);
				}
			}
		}
		names.sort(null);
		return names;
	}

	// What the pass that reads them read in the frame drawn last.
	@NonNull
	private float[] pointers() {
		for (int i = device.draws.size() - 1; i >= 0; --i) {
			var value = device.draws.get(i).uniforms().get("pointers[0]");
			if (value != null) {
				return value;
			}
		}
		throw new AssertionError();
	}

	@NonNull
	private static String reads(@NonNull String... passes) {
		var text = new StringBuilder();
		for (var pass : passes) {
			text.append("#pragma se input \"").append(pass)
					.append(".frag\"\nuniform sampler2D ").append(pass)
					.append(";\n");
		}
		return text.toString();
	}
}
