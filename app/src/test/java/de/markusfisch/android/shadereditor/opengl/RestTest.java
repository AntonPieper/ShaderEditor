package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.hardware.Sensor;
import android.opengl.GLES20;

import androidx.annotation.NonNull;
import androidx.lifecycle.LifecycleOwner;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.TreeMap;

import de.markusfisch.android.shadereditor.hardware.FakeSensors;
import de.markusfisch.android.shadereditor.hardware.SensorRegistry;
import de.markusfisch.android.shadereditor.project.BuiltinNames;
import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.ExamplesTest;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;

// A picture that rests is, bit by bit, the one that is drawn in every frame.
@RunWith(RobolectricTestRunner.class)
public class RestTest {
	// Draws what a pass would: a number of all it reads. A pass that reads
	// its own picture steps towards such a number, so it comes to stand.
	private static final class Pictures extends FakeGlDevice {
		// By texture and level.
		private final Map<Integer, int[]> held = new HashMap<>();
		// By file, what it drew last.
		private final Map<String, Integer> last = new TreeMap<>();
		// By query whether a sample was drawn in it, and when it is said.
		private final Map<Integer, Boolean> drewIn = new HashMap<>();
		private final Map<Integer, Integer> due = new HashMap<>();
		private final Map<Integer, Integer> before = new HashMap<>();
		private FakeEngine engine;
		private int query;
		private int frames;
		private int passDraws;
		private int compares;
		// Every picture is another than the one before.
		private boolean never;

		// What a pass drew is the number of turns it says, two frames later.
		private final Map<Long, Integer> fences = new HashMap<>();

		@Override
		String readTexels(int x, int y, int width, int rows, int layout,
				int type, @NonNull java.nio.Buffer buffer) {
			((java.nio.ByteBuffer) buffer).putInt(0, levels(attachments.get(
					framebuffer.getId()).get(0))[0] % 4);
			return null;
		}

		@Override
		long createFence() {
			long fence = super.createFence();
			fences.put(fence, frames + 2);
			return fence;
		}

		@Override
		boolean hasPassed(long fence) {
			return fences.get(fence) <= frames;
		}

		@Override
		void beginQuery(int query) {
			this.query = query;
			drewIn.put(query, false);
			due.put(query, frames + (frames + query) % 3);
		}

		@Override
		void endQuery() {
			query = 0;
		}

		@Override
		int queryResult(int query) {
			return frames < due.get(query) ? -1 : drewIn.get(query) ? 1 : 0;
		}

		private int[] levels(int texture) {
			return held.computeIfAbsent(texture, t -> new int[16]);
		}

		@Override
		void clear(int mask) {
			super.clear(mask);
			if (framebuffer != null) {
				for (var output : attachments.getOrDefault(
						framebuffer.getId(), Map.of()).values()) {
					levels(output)[levels.getOrDefault(
							framebuffer.getId(), 0)] = 0;
				}
			}
		}

		@Override
		void draw(@NonNull FullScreenQuad quad) {
			super.draw(quad);
			drawn(draws.get(draws.size() - 1));
		}

		@Override
		void drawArrays(int mode, int count, int copies) {
			super.drawArrays(mode, count, copies);
			drawn(draws.get(draws.size() - 1));
		}

		@Override
		void drawVertices(@NonNull HostDirective.Draw draw) {
			super.drawVertices(draw);
			drawn(draws.get(draws.size() - 1));
		}

		// The one level the program looks at.
		private int level(@NonNull Draw draw, int unit) {
			var range = draw.read().get(unit);
			return levels(draw.units().get(unit))[range == null ? 0
					: Integer.parseInt(range.split("-")[0])];
		}

		private int seen(@NonNull Draw draw, int unit) {
			var range = draw.read().get(unit);
			int[] of = levels(draw.units().get(unit));
			return range == null ? Arrays.hashCode(of)
					: of[Integer.parseInt(range.split("-")[0])];
		}

		private void drawn(@NonNull Draw draw) {
			draws.clear();
			if (engine == null) {
				return;
			}
			if (compares(draw)) {
				++compares;
				var program = programs.get(draw.program());
				if (never || level(draw, program.getTextureUnit("se_now")) !=
						level(draw, program.getTextureUnit("se_was"))) {
					drewIn.put(query, true);
				}
				return;
			}
			PlanPass pass = null;
			for (var linked : engine.runtime.passes()) {
				pass = linked.program.getId() == draw.program() ? linked
						: pass;
			}
			var into = attachments.getOrDefault(draw.framebuffer(), Map.of());
			if (pass == null) {
				// A stretch, such as of a start; a tile copy draws nothing
				// that a whole draw does not draw over.
				if (draw.uniforms().get(Tiles.AREA) == null &&
						draw.target() != 0 && !draw.units().isEmpty()) {
					var from = levels(draw.units().get(
							engine.stretchUnit(draw)));
					for (var output : into.values()) {
						levels(output)[draw.level()] = from[0];
					}
				}
				return;
			}
			++passDraws;
			var file = pass.pass.target().file().toString();
			var uniforms = new TreeMap<String, String>();
			for (var uniform : draw.uniforms().entrySet()) {
				uniforms.put(uniform.getKey(),
						Arrays.toString(uniform.getValue()));
			}
			int value = Objects.hash(file, draw.viewport(), draw.level(),
					uniforms);
			Integer own = null;
			for (var binding : pass.bindings.passes) {
				int unit = engine.unit(file, binding.input().uniform());
				if (engine.runtime.passes().get(binding.pass()) == pass &&
						binding.frame() == HostDirective.Frame.PREVIOUS) {
					own = level(draw, unit);
				} else {
					value = 31 * value + seen(draw, unit);
				}
			}
			value = Math.floorMod(value, 7);
			if (own != null) {
				int was = Math.floorMod(own, 100);
				value = was < value ? was + 1 : was > value ? was - 1 : was;
			}
			if (query != 0 && !Integer.valueOf(value).equals(
					before.get(draw.program()))) {
				drewIn.put(query, true);
			}
			before.put(draw.program(), value);
			last.put(file, value);
			for (var output : into.entrySet()) {
				levels(output.getValue())[draw.level()] =
						value + 100 * output.getKey();
			}
		}
	}

	// A host with every sensor, none of which ever reads.
	private static final class Sensing implements EngineHost {
		private final FakeSensors sensors = new FakeSensors(
				Sensor.TYPE_GRAVITY, Sensor.TYPE_LINEAR_ACCELERATION,
				Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_MAGNETIC_FIELD,
				Sensor.TYPE_LIGHT, Sensor.TYPE_PRESSURE,
				Sensor.TYPE_PROXIMITY, Sensor.TYPE_GYROSCOPE);

		@NonNull
		@Override
		public Context context() {
			return RuntimeEnvironment.getApplication();
		}

		@Override
		public boolean onPermissionNeeded(@NonNull String permission,
				@NonNull Runnable granted, @NonNull Runnable denied) {
			return false;
		}

		@Override
		public boolean onNotificationAccessNeeded() {
			return false;
		}

		@Override
		public LifecycleOwner cameraOwner() {
			return null;
		}

		@NonNull
		@Override
		public WallClock wallClock() {
			return () -> 250;
		}

		@NonNull
		@Override
		public SensorRegistry sensors() {
			return sensors;
		}
	}

	private static final class Run {
		private final Pictures device = new Pictures();
		private final FakeEngine engine;
		private final boolean rests;
		private int last;

		private Run(@NonNull Preparation preparation, boolean rests) {
			this.rests = rests;
			engine = new FakeEngine(device, preparation, TargetFormats.of(3,
					"GL_EXT_color_buffer_float"), List.of(), new Sensing());
			device.engine = engine;
		}

		private void frame(int finger, boolean again) {
			var frame = engine.frame;
			frame.pointerCount = finger > 0 ? 1 : 0;
			frame.touchX = finger;
			frame.touchY = finger * 2;
			frame.touchStartY = 5;
			frame.touchBegan = finger > 0 && finger != last;
			last = finger;
			frame.timeDelta = 1f / 60;
			frame.time = device.frames / 60f;
			frame.frame = device.frames;
			if (!rests) {
				engine.runtime.drawAll();
			}
			engine.runtime.draw(engine.pipeline, engine.builtins(), frame,
					engine.runtime.shown(null),
					again ? Playback.Draw.AGAIN : Playback.Draw.FRAME, false);
			++device.frames;
		}
	}

	// Fingers that come and go, with long quiet between, and a paused frame
	// drawn again, a Restart and new targets now and then. Returns how many
	// draws of passes the one that rests left out.
	private static int same(@NonNull String what,
			@NonNull Preparation preparation, long seed) {
		var rests = new Run(preparation, true);
		var draws = new Run(preparation, false);
		for (var run : List.of(rests, draws)) {
			run.engine.resize(32, 16);
		}
		var random = new Random(seed);
		int finger = 0;
		float offset = 0;
		for (int f = 0; f < 600; ++f) {
			if (random.nextInt(f % 200 < 100 ? 20 : 400) == 0) {
				finger = random.nextInt(4);
			}
			if (random.nextInt(60) == 0) {
				offset = random.nextInt(9);
			}
			int event = random.nextInt(300);
			for (var run : List.of(rests, draws)) {
				run.engine.frame.offsetX = offset;
				if (event == 1) {
					run.engine.runtime.restart();
				} else if (event == 2) {
					run.engine.resize(16, 8);
				}
				run.frame(finger, event == 3);
			}
			assertEquals(what + " at frame " + f, draws.device.last,
					rests.device.last);
		}
		return draws.device.passDraws - rests.device.passDraws;
	}

	@Test
	public void everyExampleLooksTheSameWithAndWithoutRest() {
		var files = new DirectoryProjectFiles(ExamplesTest.folder());
		var rested = new ArrayList<String>();
		var sensors = new ArrayList<String>();
		int made = 0;
		for (var shader : ExamplesTest.shaders()) {
			var preparation = Preparation.prepare(files, shader,
					ProjectLimits.DEFAULT, BuiltinNames.ALL);
			var errors = new ArrayList<ProjectDiagnostic>();
			if (preparation.plan() == null || PlanRuntime.link(
					new FakeGlDevice(), new PlanShader(preparation, 1f, "fix"),
					null, TargetFormats.of(3, "GL_EXT_color_buffer_float"),
					() -> false, errors) == null) {
				continue;
			}
			++made;
			try {
				if (same(shader.toString(), preparation, made) > 0) {
					rested.add(shader.toString());
				}
			} catch (UnsupportedOperationException e) {
				// A sensor, which this host has not: such a picture never
				// rests.
				sensors.add(shader.toString());
			}
		}
		System.out.println("rest: " + made + " examples, left out draws in " +
				rested + ", not drawn " + sensors);
		assertTrue("linked " + made, made > 30);
	}

	// Files that rest, and one that never does, made to fool it.
	private static final String FADE = lines("#version 300 es",
			"#pragma se input self frame=previous",
			"uniform highp sampler2D own;", "uniform highp int pointerCount;",
			"out highp vec4 color;", "void main() {}");

	private static String reads(@NonNull String how, @NonNull String more) {
		return lines("#version 300 es", "#pragma se input \"fade.frag\"" + how,
				"uniform highp sampler2D fade;", more,
				"out highp vec4 color;", "void main() {}");
	}

	@Test
	public void aTouchThatFadesRestsAndWakes() {
		var run = new Run(prepare("main.frag", reads(" frame=previous", ""),
				"fade.frag", FADE), true);
		run.engine.resize(8, 4);
		for (int i = 0; i < 100; ++i) {
			run.frame(0, false);
		}
		assertTrue(run.engine.runtime.isStill());
		int drawn = run.device.passDraws;
		int asked = run.device.compares;
		for (int i = 0; i < 20; ++i) {
			run.frame(0, false);
		}
		assertEquals("no pass, but the one on the screen", drawn + 20,
				run.device.passDraws);
		assertEquals("asks nothing while it rests", asked,
				run.device.compares);
		run.frame(3, false);
		assertTrue(!run.engine.runtime.isStill());
		for (int i = 0; i < 100; ++i) {
			run.frame(3, false);
		}
		assertTrue(run.engine.runtime.isStill());
	}

	// What is told of a frame between two of its own draws is gone again in
	// the next, which no value of a frame says.
	@Test
	public void aFileOfFewerFramesRestsToo() {
		for (int seed = 0; seed < 40; ++seed) {
			var preparation = prepare("main.frag", lines("#version 300 es",
					"#pragma se input \"last.frag\"",
					"uniform highp sampler2D last;",
					"#pragma se input \"held.frag\"",
					"uniform highp sampler2D held;", "out highp vec4 color;",
					"void main() {}"), "last.frag", lines("#version 300 es",
					"#pragma se pass fps=" + (13 + seed % 40),
					"uniform vec4 mouse;",
					"out highp vec4 color;", "void main() {}"), "held.frag",
					reads("", "#pragma se pass fps=20\nuniform vec2 touch;"),
					"fade.frag", FADE);
			assertTrue(same("seed " + seed, preparation, seed) > 100);
		}
	}

	private static final String[] TOLD = {"vec2 touch", "vec2 offset",
			"int pointerCount", "vec4 mouse", "vec2 resolution"};

	// Files that read each other, themselves and what is told only.
	@NonNull
	private static Preparation anyPlan(long seed) {
		var random = new Random(seed);
		int count = 2 + random.nextInt(4);
		var files = new ArrayList<String>();
		var main = new StringBuilder("#version 300 es\n");
		for (int i = 0; i < count; ++i) {
			var text = new StringBuilder("#version 300 es\n#pragma se pass");
			int fps = new int[]{0, 0, 2, 7, 20}[random.nextInt(5)];
			text.append(" size=").append(random.nextBoolean() ? "8x4" : "4x4")
					.append(fps > 0 ? " fps=" + fps : "")
					.append(random.nextInt(4) == 0 ? " steps=3\n" : "\n");
			if (random.nextInt(3) == 0) {
				text.append(input("self", " frame=previous"));
			}
			for (int j = 0; j < count; ++j) {
				boolean before = random.nextInt(5) == 0;
				if (j != i && random.nextInt(2) == 0 && (j < i || before)) {
					text.append(input("\"p" + j + ".frag\"",
							before ? " frame=previous" : ""));
				}
			}
			if (random.nextInt(3) > 0) {
				text.append("uniform highp ").append(TOLD[random.nextInt(
						TOLD.length)]).append(";\n");
			}
			files.add("p" + i + ".frag");
			files.add(text + "out highp vec4 color;\nvoid main() {}\n");
			main.append(input("\"p" + i + ".frag\"", ""));
		}
		files.add("main.frag");
		files.add(main + "out highp vec4 color;\nvoid main() {}\n");
		return prepare(files.toArray(new String[0]));
	}

	private static String input(@NonNull String source, @NonNull String how) {
		return "#pragma se input " + source + how + "\nuniform highp " +
				"sampler2D " + source.replaceAll("\\W|frag", "") + "_;\n";
	}

	@Test
	public void anyPlanLooksTheSameWithAndWithoutRest() {
		int rested = 0;
		for (int seed = 0; seed < 60; ++seed) {
			rested += same("plan " + seed, anyPlan(seed), seed) > 0 ? 1 : 0;
		}
		assertTrue("rested " + rested, rested > 30);
	}

	// A loop whose number of turns is made of what is told and, one time in
	// two, of its own picture; seen by a file outside of it, which may go on
	// from that, and drawn at times with fps=.
	@NonNull
	private static Preparation countedPlan(long seed) {
		var random = new Random(seed);
		String fps = random.nextInt(3) == 0 ? " fps=20" : "";
		String head = "#version 300 es\n#pragma se pass size=4x4";
		String end = "out highp vec4 color;\nvoid main() {}\n";
		String told = "uniform highp " + TOLD[random.nextInt(4)] + ";\n";
		return prepare("a.frag", head + fps + "\n#pragma se loop 3 " +
						"turns=\"count.frag\"" + " \"b.frag\"\n" +
						input("\"b.frag\"", " frame=previous") +
						(random.nextBoolean() ? told : "") + end,
				"b.frag", head + fps + "\n" + input("\"a.frag\"", "") +
						input("self", " frame=previous") + end,
				"count.frag", "#version 300 es\n#pragma se pass size=1x1\n" +
						(random.nextBoolean() ? input("\"b.frag\"",
								random.nextBoolean() ? " frame=previous" : "")
								: "") + told + "out highp uint color;\n" +
						"void main() {}\n",
				"out.frag", head + "\n" + input("\"b.frag\"",
						random.nextBoolean() ? " frame=previous" : "") +
						(random.nextBoolean() ? input("self",
								" frame=previous") : "") + end,
				"main.frag", "#version 300 es\n" + input("\"out.frag\"", "") +
						input("\"a.frag\"", "") + end);
	}

	// Compared with a build whose pictures never are equal to the GPU. While
	// nothing is told, a picture that rests does not change; and it rests as
	// long as that build draws the same, but for the first frames of it.
	@Test
	public void aLoopWithTurnsRestsAndWakesByItsNumber() {
		int all = 0;
		for (int seed = 0; seed < 80; ++seed) {
			var preparation = countedPlan(seed);
			assertNotNull(preparation.diagnostics().toString(),
					preparation.plan());
			var rests = new Run(preparation, true);
			var draws = new Run(preparation, true);
			draws.device.never = true;
			var random = new Random(seed);
			int finger = 0;
			int told = 0;
			int sleeps = 0;
			int stood = 0;
			int since = 0;
			Map<String, Integer> was = null;
			Map<String, Integer> slept = null;
			for (var run : List.of(rests, draws)) {
				run.engine.resize(32, 16);
			}
			for (int f = 0; f < 500; ++f) {
				if (random.nextInt(f % 100 < 30 ? 8 : 400) == 0) {
					finger = random.nextInt(4);
					told = f;
				}
				for (var run : List.of(rests, draws)) {
					run.engine.frame.offsetX = finger;
					run.frame(finger, false);
				}
				assertEquals("plan " + seed + " at frame " + f,
						draws.device.last, rests.device.last);
				if (slept != null && f > told + 1) {
					assertEquals("plan " + seed + " slept at " + f, slept,
							rests.device.last);
				}
				slept = f > told + 1 && rests.engine.runtime.isStill() &&
						!rests.engine.runtime.holds()
						? new TreeMap<>(rests.device.last) : null;
				since = draws.device.last.equals(was) ? since + 1 : 0;
				was = new TreeMap<>(draws.device.last);
				stood += since > 20 ? 1 : 0;
				sleeps += slept != null ? 1 : 0;
			}
			// Files with fps= in the loop read a past that is an older one.
			if (preparation.plan().passes().stream().allMatch(
					pass -> pass.target().fps() == 0)) {
				assertTrue("plan " + seed + " slept " + sleeps + " of " +
						stood, sleeps * 10 >= stood * 9);
				all += stood;
			}
		}
		assertTrue("stood " + all, all > 5000);
	}

	// The change is there at once, and a second later in slow.frag; what
	// goes on from that was equal meanwhile. Nothing else changes after.
	@Test
	public void aPastBehindAHeldFileSeesItsChange() {
		var preparation = prepare("told.frag", lines("#version 300 es",
				"#pragma se pass size=4x4", "uniform highp vec2 offset;",
				"out highp vec4 color;", "void main() {}"), "slow.frag",
				lines("#version 300 es", "#pragma se pass size=4x4 fps=1",
						input("\"told.frag\"", ""), "out highp vec4 color;",
						"void main() {}"), "fade.frag", FADE + input(
						"\"slow.frag\"", ""), "main.frag", reads("", ""));
		var rests = new Run(preparation, true);
		var draws = new Run(preparation, false);
		for (var run : List.of(rests, draws)) {
			run.engine.resize(32, 16);
			for (int f = 0; f < 400; ++f) {
				run.engine.frame.offsetX = f < 200 ? 0 : 3;
				run.frame(0, false);
			}
		}
		assertEquals(draws.device.last, rests.device.last);
	}

	// One that reads the frame is never asked about; one that never comes
	// to stand is asked less and less often.
	@Test
	public void whatNeverRestsCostsLittle() {
		var clock = new Run(prepare("main.frag", reads(" frame=previous", ""),
				"fade.frag", FADE.replace("pointerCount", "frame")), true);
		var moving = new Run(prepare("main.frag", lines("#version 300 es",
				"#pragma se input self frame=previous",
				"uniform highp sampler2D own;", "out highp vec4 color;",
				"void main() {}")), true);
		for (var run : List.of(clock, moving)) {
			run.engine.resize(8, 4);
		}
		moving.device.never = true;
		for (int i = 0; i < 640; ++i) {
			clock.frame(0, false);
			moving.frame(0, false);
		}
		assertEquals(0, clock.device.compares);
		assertTrue(!clock.engine.runtime.isStill());
		assertTrue("asked " + moving.device.compares,
				moving.device.compares > 0 && moving.device.compares < 20);
	}
}
