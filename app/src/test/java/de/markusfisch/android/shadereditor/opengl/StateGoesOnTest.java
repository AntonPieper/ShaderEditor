package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LifecycleOwner;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.hardware.FakeSensors;
import de.markusfisch.android.shadereditor.hardware.SensorRegistry;
import de.markusfisch.android.shadereditor.project.Preparation;

// A shader's state goes on over a lost context that its view paused for.
// The calls of a host that pauses and resumes are pause() and resume().
public class StateGoesOnTest {
	private static final long SECOND = 1000000000L;
	// One number a channel that 8 bits, half floats and floats all hold
	// apart; a float target holds more.
	private static final float[] BYTES = {0f, 1f / 255, 128f / 255, 1f};
	private static final float[] HALVES = {-65504f, 0x1p-24f, 1.5f,
			Float.NEGATIVE_INFINITY};
	private static final float[] FLOATS = {Float.MIN_VALUE, -0f, 1.1f,
			Float.intBitsToFloat(0x7fc12345)};

	private final FakeGlDevice device = new FakeGlDevice();
	private long now = 5 * SECOND;
	private ShaderEngine engine;
	private int glesVersion = 3;

	public StateGoesOnTest() {
		device.extensions = "GL_OES_texture_half_float " +
				"GL_EXT_color_buffer_half_float GL_EXT_color_buffer_float";
		engine = engine();
	}

	@Test
	public void theClockAndThePixelsGoOnInEveryFormat() {
		for (String format : new String[]{"rgba8", "r8", "rg8", "rgba16f",
				"r16f", "rg16f", "rgba32f", "r32f", "rg32f"}) {
			engine = engine();
			var sim = sim("#pragma se output format=" + format);
			show(sim, 3);
			var before = last("state");
			float[] pixels = write(format, completed());
			pause();
			resume();
			var after = last("state");
			assertEquals(format, before[2] + 1, after[2], 0f);
			assertEquals(format, before[1] + .25f, after[1], 1e-6f);
			assertEquals(format, before[0], after[0], 0f);
			var read = device.texels.get(readBySim());
			assertTexels(format, pixels, read);
		}
	}

	// Any 32 bits, those of a NaN too.
	@Test
	public void wholeNumbersGoOnInEveryBit() {
		for (String format : new String[]{"uint", "uvec2", "uvec4"}) {
			engine = engine();
			show(prepare("main.frag", lines("#version 300 es",
							"#pragma se input \"sim.frag\"",
							"uniform highp usampler2D sim;",
							"out highp vec4 color;",
							"void main() { color = vec4(texelFetch(sim, " +
									"ivec2(0), 0)); }"),
					"sim.frag", lines("#version 300 es",
							"#pragma se input self frame=previous",
							"uniform highp usampler2D self;",
							"out highp " + format + " color;",
							"void main() { color = " + format +
									"(texelFetch(self, ivec2(0), 0)); }")),
					3);
			float[] pixels = write(format, completed());
			pause();
			resume();
			assertTexels(format, pixels, device.texels.get(readBySim()));
		}
	}

	@Test
	public void onOpenGlEs2TheTwoFormatsGoOn() {
		glesVersion = 2;
		for (String format : new String[]{"rgba8", "rgba16f"}) {
			engine = engine();
			show(sim("#pragma se output format=" + format), 2);
			float[] pixels = write(format, completed());
			pause();
			resume();
			assertEquals(format, 2f, last("state")[2], 0f);
			assertTexels(format, pixels, device.texels.get(readBySim()));
		}
	}

	@Test
	public void aShaderWithoutAPastStartsAtZero() {
		show(prepare("main.frag", lines("uniform float time;",
				"uniform int frame;",
				"void main() { gl_FragColor = vec4(time, frame, 0, 1); }")), 3);
		pause();
		resume();
		assertEquals(0f, value("time"), 0f);
		assertEquals(0f, value("frame"), 0f);
	}

	// Paused, also without a past: the picture left, its time and frame.
	// Paused just after a frame that may be on the screen only.
	@Test
	public void aPausedPictureWithoutAPastStaysWhereItStood() {
		for (int drawnPaused = 0; drawnPaused < 2; ++drawnPaused) {
			engine = engine();
			show(prepare("main.frag", lines("uniform float time;",
					"uniform int frame;",
					"void main() { gl_FragColor = vec4(time, frame, 0, 1); }")),
					3);
			float time = value("time");
			float number = value("frame");
			engine.setPaused(true);
			if (drawnPaused > 0) {
				frame();
			}
			pause();
			resume();
			assertEquals(number, value("frame"), 0f);
			assertEquals(time, value("time"),
					1e-6f);
			engine.step();
			frame();
			assertEquals(number + 1, value("frame"), 0f);
			engine.setPaused(false);
		}
	}

	// A turn makes another engine of another shape, which is paused before
	// its first plan: drawn once at the time it stood at.
	@Test
	public void aPausedPictureIsDrawnAtTheNewShape() {
		var plan = prepare("main.frag", lines("uniform float time;",
				"uniform int frame;",
				"void main() { gl_FragColor = vec4(time, frame, 0, 1); }"));
		show(plan, 3);
		float time = value("time");
		engine.setPaused(true);
		frame();
		pause();
		var drawn = engine.drawn("main.frag");
		turn().setPaused(true);
		int from = device.draws.size();
		engine.setPlan(plan, 1f, "main.frag", drawn);
		frame();
		frame();
		assertEquals(2f, value("frame"), 0f);
		assertEquals(time, value("time"), 1e-6f);
		// The pass once, then only the surface.
		assertEquals(3, device.draws.size() - from);
	}

	// Another shader opened under a pause: the sheet lets Play go before
	// its first frame, which takes both at once.
	@Test
	public void theShaderAfterAPausedOneStartsAtZero() {
		show(clocked("float(frame)"), 3);
		engine.setPaused(true);
		frame();
		engine.setPlan(clocked("float(frame) + 1.0"), 1f, "other.frag", null);
		engine.setPaused(false);
		frame();
		assertEquals(0f, value("frame"), 0f);
		assertEquals(0f, value("time"), 0f);
	}

	// Drawn again with the clock put back it is the same: nothing is kept.
	@Test
	public void aPausedPictureOfTheClockAloneIsDrawnAgain() {
		var plan = prepare("main.frag", lines("uniform float time;",
				"void main() { gl_FragColor = vec4(time); }"));
		show(plan, 3);
		float time = value("time");
		engine.setPaused(true);
		frame();
		pause();
		int from = device.draws.size();
		resume();
		assertEquals(2, device.draws.size() - from);
		assertEquals(time, value("time"), 1e-6f);
	}

	@NonNull
	private Preparation clocked(@NonNull String blue) {
		return prepare("main.frag", lines("uniform float time;",
				"uniform int frame;",
				"void main() { gl_FragColor = vec4(time, 0, " + blue +
						", 1); }"));
	}

	@Test
	public void aDeviceThatCannotReadBackStartsAnew() {
		show(sim(""), 3);
		device.readsBack = false;
		pause();
		resume();
		assertEquals(0f, last("state")[2], 0f);
	}

	@Test
	public void aContextLostWithoutAPauseStartsAnew() {
		show(sim(""), 3);
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		frame();
		assertEquals(0f, last("state")[2], 0f);
	}

	// What was taken before is of an older frame once it draws again.
	@Test
	public void aSurfaceThatComesBackDropsWhatWasTaken() {
		show(sim(""), 3);
		engine.keepState();
		engine.onSurfaceChanged(8, 4);
		frame();
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		frame();
		assertEquals(0f, last("state")[2], 0f);
	}

	@Test
	public void twoPausesInARowKeepIt() {
		show(sim(""), 3);
		pause();
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		// Paused again before a frame.
		pause();
		resume();
		assertEquals(3f, last("state")[2], 0f);
	}

	@Test
	public void restartAndAnEditStartAnew() {
		show(sim(""), 3);
		pause();
		resume();
		engine.restart();
		frame();
		assertEquals(0f, last("state")[2], 0f);
		frame();
		pause();
		engine.setPlan(sim("// edited"), 1f, "main.frag", null);
		resume();
		assertEquals(0f, last("state")[2], 0f);
		// Nor does the text before get it back.
		engine.setPlan(sim(""), 1f, "main.frag", null);
		frame();
		assertEquals(0f, last("state")[2], 0f);
	}

	@Test
	public void anotherFileStartsAnew() {
		show(sim(""), 3);
		pause();
		engine.setPlan(sim(""), 1f, "other.frag", null);
		resume();
		assertEquals(0f, last("state")[2], 0f);
	}

	// The pause comes while a newer text builds: that one starts anew, and
	// where it fails, the one before goes on.
	@Test
	public void aPauseWhileABuildIsOnItsWay() {
		show(sim(""), 3);
		engine.setPlan(sim("// newer"), 1f, "main.frag", null);
		pause();
		resume();
		assertEquals(0f, last("state")[2], 0f);

		engine = engine();
		show(sim(""), 3);
		engine.setPlan(prepare("main.frag", "#include \"gone\"\n"), 1f,
				"main.frag", null);
		pause();
		resume();
		assertEquals(3f, last("state")[2], 0f);
	}

	@Test
	public void atAnotherSizeOnlyFixedSizesGoOn() {
		show(sim("#pragma se pass size=4x2"), 3);
		pause();
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(4, 8);
		frame();
		assertEquals(3f, last("state")[2], 0f);

		engine = engine();
		show(sim("#pragma se pass scale=0.5"), 3);
		pause();
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(4, 8);
		frame();
		assertEquals(0f, last("state")[2], 0f);
	}

	@Test
	public void aSizeThatComesInTwoStepsGoesOn() {
		show(sim(""), 3);
		var pixels = write("rgba8", completed());
		pause();
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(4, 8);
		frame();
		assertEquals(0f, last("state")[2], 0f);
		engine.onSurfaceChanged(8, 4);
		frame();
		assertEquals(3f, last("state")[2], 0f);
		assertTexels("rgba8", pixels, device.texels.get(readBySim()));
	}

	// One past of a size the shape of the screen says: the fixed one does
	// not go on alone.
	@Test
	public void allPastsGoOnOrNone() {
		var two = prepare("main.frag", lines(
						"#pragma se input \"a.frag\"",
						"uniform sampler2D a;",
						"#pragma se input \"b.frag\"",
						"uniform sampler2D b;",
						"void main() { gl_FragColor = texture2D(a, vec2(0.0))" +
								" + texture2D(b, vec2(0.0)); }"),
				"a.frag", past("#pragma se pass size=4x2"),
				"b.frag", past(""));
		show(two, 3);
		pause();
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(4, 8);
		frame();
		assertEquals(0f, last("state")[2], 0f);
		for (var draw : device.draws.subList(device.draws.size() - 3,
				device.draws.size())) {
			var value = draw.uniforms().get("frame");
			assertTrue(value == null || value[0] == 0f);
		}
	}

	@Test
	public void aPausedPictureIsPresentedAsItWas() {
		show(sim(""), 3);
		engine.setPaused(true);
		frame();
		pause();
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		int from = device.draws.size();
		frame();
		// Only the surface: main.frag's picture was kept, so neither file
		// is drawn.
		assertEquals(from + 1, device.draws.size());
		assertEquals(0, device.draws.get(from).target());
		engine.step();
		frame();
		assertEquals(3f, last("state")[2], 0f);
	}

	// A host waits to be told that what it asked for drew.
	@Test
	public void aPictureThatIsOnlyPresentedSettles() {
		var settled = new ArrayList<Integer>();
		engine.setListener(new ShaderEngine.Listener() {
			@Override
			public void onDiagnostics(@NonNull List<
					de.markusfisch.android.shadereditor.project.ProjectDiagnostic>
					diagnostics) {
			}

			@Override
			public void onFramesPerSecond(int fps) {
			}

			@Override
			public void onSettled(int request, boolean drew) {
				settled.add(request);
			}
		});
		show(sim(""), 3);
		engine.setPaused(true);
		frame();
		pause();
		settled.clear();
		resume();
		frame();
		assertEquals(List.of(engine.requested()), settled);
	}

	// A held pass keeps its picture and the one before, and its clock.
	@Test
	public void aPassWithFpsGoesOnAtItsOwnClock() {
		show(sim("#pragma se pass fps=1"), 6);
		assertEquals(1f, last("state")[2], 0f);
		pause();
		int from = device.draws.size();
		resume();
		// Not due yet.
		assertEquals(0, drawsOf("self", from));
		for (int i = 0; i < 4; ++i) {
			frame();
		}
		assertEquals(2f, last("state")[2], 0f);
	}

	// Its picture is gone, so it is not waited for.
	@Test
	public void aPassWithFpsAndNoPastIsDrawnAtOnce() {
		var plan = prepare("main.frag", lines(
						"#pragma se input \"sim.frag\"",
						"uniform sampler2D sim;",
						"#pragma se input \"slow.frag\"",
						"uniform sampler2D slow;",
						"void main() { gl_FragColor = texture2D(sim, vec2(0.0))" +
								" + texture2D(slow, vec2(0.0)); }"),
				"sim.frag", past(""),
				"slow.frag", lines("#pragma se pass fps=1",
						"uniform sampler2D ticks;",
						"void main() { gl_FragColor = texture2D(ticks, vec2(0.0)); }"));
		show(plan, 6);
		pause();
		int from = device.draws.size();
		resume();
		assertEquals(1, drawsOf("ticks", from));
	}

	// A host that comes back sets what runs as a build that goes on.
	@Test
	public void whatIsSetToGoOnAfterAReturnDoes() {
		show(sim(""), 3);
		pause();
		resume();
		control("");
		frame();
		assertEquals(4f, last("state")[2], 0f);
	}

	// A pass that reads another's previous frame draws the same again.
	@Test
	public void aPausedPictureOfAPreviousFrameIsAsItWas() {
		var plan = prepare("main.frag", lines(
						"#pragma se input \"sim.frag\" frame=previous",
						"uniform sampler2D before;",
						"void main() { gl_FragColor = texture2D(before, " +
								"vec2(0.0)); }"),
				"sim.frag", past(""));
		show(plan, 3);
		engine.setPaused(true);
		frame();
		write("rgba8", completed());
		var previous = new float[8 * 4 * 4];
		java.util.Arrays.fill(previous, 1f);
		device.texels.put(readBy("before"), previous);
		var picture = write("rgba8", output("before"));
		pause();
		resume();
		assertTexels("presented", picture, presented());
		// A tuned value draws the frame again, from what it read.
		engine.applyTuning();
		frame();
		assertTexels("read", previous, device.texels.get(readBy("before")));
		// What comes back with it draws no pass again, only the surface.
		int from = device.draws.size();
		engine.continuePlan(plan, 1f, "main.frag", List.of(), null);
		frame();
		assertEquals(0, drawsOf("self", from) + drawsOf("before", from));
		assertEquals(1, device.draws.size() - from);
	}

	// Of a loop every picture is kept: the next turn may read any of them.
	@Test
	public void aLoopGoesOnOverAPauseWithAllItsPictures() {
		String other = lines("#pragma se input \"sim.frag\"",
				"uniform sampler2D before;",
				"void main() { gl_FragColor = texture2D(before, " +
						"vec2(0.0)); }");
		var plan = prepare("main.frag", lines("#pragma se input \"b.frag\"",
						"uniform sampler2D shown;",
						"void main() { gl_FragColor = texture2D(shown, " +
								"vec2(0.0)); }"),
				"b.frag", "#pragma se loop 4 \"sim.frag\"\n" + other,
				"sim.frag", past("#pragma se input \"b.frag\" " +
						"frame=previous\nuniform sampler2D b;\n")
						.replace("texture2D(self, vec2(0.0))",
								"texture2D(self, vec2(0.0)) + " +
										"texture2D(b, vec2(0.0))"));
		assertTrue(plan.diagnostics().toString(), plan.plan() != null);
		show(plan, 3);
		assertEquals(11f, last("state")[2], 0f);
		var self = write("rgba8", completed());
		int drawn = 0;
		for (var draw : device.draws) {
			drawn = unit(draw, "before") > -1 ? draw.target() : drawn;
		}
		var b = new float[8 * 4 * 4];
		java.util.Arrays.fill(b, 1f);
		device.texels.put(drawn, b);
		pause();
		int from = device.draws.size();
		resume();
		var first = device.draws.get(lastPast(4));
		assertTexels("self", self, device.texels.get(
				first.units().get(unit(first, "self"))));
		assertTexels("b", b, device.texels.get(
				first.units().get(unit(first, "b"))));
		assertEquals(4, drawsOf("self", from));
		assertEquals(15f, last("state")[2], 0f);
	}

	// One without a past too: drawn again alone it would read what the
	// last turn left, not what the turn before it did.
	@Test
	public void aPausedLoopShowsThePictureOfAFileWithoutAPast() {
		String read = "void main() { gl_FragColor = texture2D(before, " +
				"vec2(0.0)); }";
		show(prepare("main.frag", lines("#pragma se input \"m.frag\"",
						"uniform sampler2D shown;",
						read.replace("before", "shown")),
				"m.frag", lines("#pragma se input \"sim.frag\" " +
						"frame=previous", "uniform sampler2D before;", read),
				"sim.frag", past("#pragma se loop 4 \"m.frag\"\n" +
						"#pragma se input \"m.frag\"\n" +
						"uniform sampler2D m;\n")
						.replace("texture2D(self, vec2(0.0))",
								"texture2D(self, vec2(0.0)) + " +
										"texture2D(m, vec2(0.0))")), 3);
		engine.setPaused(true);
		frame();
		var picture = write("rgba8", readBy("shown"));
		pause();
		int from = device.draws.size();
		resume();
		assertEquals(0, drawsOf("before", from));
		assertTexels("shown", picture, device.texels.get(readBy("shown")));
	}

	// The host sets the broken text again as it comes back.
	@Test
	public void homeAndBackWithAnErrorInTheTextGoesOn() {
		show(sim(""), 3);
		var broken = prepare("main.frag", "#include \"gone\"\n");
		engine.setPlan(broken, 1f, "main.frag", null);
		frame();
		pause();
		engine.continuePlan(broken, 1f, "main.frag", List.of(), null);
		resume();
		assertEquals(4f, last("state")[2], 0f);
	}

	@Test
	public void anEditThatHadNotDrawnStartsAnewAfterAReturn() {
		show(sim(""), 3);
		engine.setPlan(sim("// newer"), 1f, "main.frag", null);
		pause();
		control("// newer");
		resume();
		assertEquals(0f, last("state")[2], 0f);
	}

	// A build set to go on that fails leaves the state to what drew it.
	@Test
	public void aBuildThatGoesOnAndFailsDoesNotTakeTheStateAway() {
		show(sim(""), 3);
		pause();
		engine.continuePlan(prepare("main.frag", "#include \"gone\"\n"), 1f,
				"main.frag", List.of(), null);
		resume();
		assertEquals(3f, last("state")[2], 0f);
	}

	// A panel opened or closed right before Home, whether the host or a
	// frame comes first after it.
	@Test
	public void aControlsBuildThatHadNotDrawnGoesOn() {
		for (boolean hostFirst : new boolean[]{true, false}) {
			engine = engine();
			show(sim(""), 3);
			control("// values");
			pause();
			if (hostFirst) {
				control("// values");
			}
			resume();
			assertEquals(3f, last("state")[2], 0f);
		}
	}

	// The next screen sets the text with the values in it, not the
	// uniforms of the panel that was open, whether those drew or not.
	@Test
	public void aTurnWithAPanelOpenGoesOn() {
		var text = sim("#pragma se pass size=4x2");
		var uniforms = sim("#pragma se pass size=4x2 // uniforms");
		var open = new Preparation(uniforms.plan(), uniforms.diagnostics(),
				uniforms.uses(), uniforms.files(), text.author(),
				uniforms.roles(), true);
		for (int drawn = 0; drawn < 2; ++drawn) {
			engine = engine();
			show(text, 3);
			engine.continuePlan(open, 1f, "main.frag", List.of(), null);
			frames(drawn);
			pause();
			var before = engine.drawn("main.frag");
			turn().setPlan(text, 1f, "main.frag", before);
			// The panel opens there again.
			engine.continuePlan(open, 1f, "main.frag", List.of(), null);
			frame();
			assertEquals(3f + drawn, last("state")[2], 0f);
		}
	}

	// The same files, but not to go on: also over a turn.
	@Test
	public void aRunThatHadNotDrawnStartsAnew() {
		var fixed = sim("#pragma se pass size=4x2");
		show(fixed, 3);
		engine.setPlan(fixed, 1f, "main.frag", null);
		pause();
		resume();
		assertEquals(0f, last("state")[2], 0f);

		engine = engine();
		show(fixed, 3);
		engine.setPlan(fixed, 1f, "main.frag", null);
		pause();
		var drawn = engine.drawn("main.frag");
		turn().setPlan(fixed, 1f, "main.frag", drawn);
		frame();
		assertEquals(0f, last("state")[2], 0f);
	}

	// Asked for, but no frame came before the turn.
	@Test
	public void aRestartRightBeforeATurnStartsAnew() {
		var fixed = sim("#pragma se pass size=4x2");
		show(fixed, 3);
		engine.restart();
		pause();
		var drawn = engine.drawn("main.frag");
		turn().setPlan(fixed, 1f, "main.frag", drawn);
		frame();
		assertEquals(0f, last("state")[2], 0f);
	}

	// Nor does the next turn bring it back.
	@Test
	public void anotherFileFirstAfterATurnStartsAnew() {
		var fixed = sim("#pragma se pass size=4x2");
		show(fixed, 3);
		pause();
		var drawn = engine.drawn("main.frag");
		turn().setPlan(sim("// b"), 1f, "b.frag", null);
		frame();
		engine.setPlan(fixed, 1f, "main.frag", drawn);
		frame();
		assertEquals(0f, last("state")[2], 0f);
		turn().setPlan(fixed, 1f, "main.frag", drawn);
		frame();
		assertEquals(0f, last("state")[2], 0f);
	}

	@Test
	public void aRunWithAStateAlreadyTakenStartsAnew() {
		show(sim(""), 3);
		pause();
		var drawn = engine.drawn("main.frag");
		resume();
		engine.setPlan(sim(""), 1f, "main.frag", drawn);
		frame();
		assertEquals(0f, last("state")[2], 0f);
	}

	// The GL thread may draw once more before it pauses: the clock of the
	// pass is of the same frame as its pixels.
	@Test
	public void aFrameDrawnAfterTheStateWasTakenDoesNotCount() {
		show(sim("#pragma se pass steps=3"), 3);
		assertEquals(8f, last("state")[2], 0f);
		engine.keepState();
		frame();
		engine.onContextLost();
		resume();
		assertEquals(11f, last("state")[2], 0f);
	}

	@Test
	public void aRunAfterATurnStartsAnew() {
		var fixed = sim("#pragma se pass size=4x2");
		show(fixed, 3);
		pause();
		var drawn = engine.drawn("main.frag");
		turn().setPlan(fixed, 1f, "main.frag", drawn);
		frame();
		assertEquals(3f, last("state")[2], 0f);
		engine.setPlan(fixed, 1f, "main.frag", drawn);
		frame();
		assertEquals(0f, last("state")[2], 0f);
	}

	@Test
	public void aPausedPictureShowsAValueSetBeforeTheFirstFrame() {
		show(sim(""), 3);
		engine.setPaused(true);
		frame();
		pause();
		control("// other value");
		int from = device.draws.size();
		resume();
		assertEquals(1, drawsOf("self", from));
		assertEquals(2f, last("state")[2], 0f);
	}

	@Test
	public void twoReturnsBeforeAFrameGoOn() {
		show(sim(""), 3);
		for (int i = 0; i < 2; ++i) {
			pause();
			control("");
			engine.onContextCreated(glesVersion);
			engine.onSurfaceChanged(8, 4);
		}
		frame();
		assertEquals(3f, last("state")[2], 0f);
	}

	// A panel open over the pause: its values in the text, then uniforms.
	@Test
	public void buildsThatGoOnFromOneAnotherKeepTheState() {
		show(sim(""), 3);
		control("// uniforms");
		frame();
		pause();
		control("// values");
		control("// uniforms");
		resume();
		assertEquals(4f, last("state")[2], 0f);
	}

	@Test
	public void homeAndBackAfterATurnGoesOn() {
		show(sim(""), 3);
		pause();
		var drawn = engine.drawn("main.frag");
		turn().setPlan(sim(""), 1f, "main.frag", drawn);
		frames(5);
		pause();
		control("");
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(4, 8);
		frame();
		assertEquals(5f, last("state")[2], 0f);
	}

	// The last picture goes on where it was, and taking the error back is
	// an edit: not the world of the turn.
	@Test
	public void aTurnWithAnErrorInTheText() {
		var fixed = sim("#pragma se pass size=4x2");
		show(fixed, 3);
		var broken = prepare("main.frag", "#include \"gone\"\n");
		engine.setPlan(broken, 1f, "main.frag", null);
		pause();
		var drawn = engine.drawn("main.frag");
		turn().setPlan(broken, 1f, "main.frag", drawn);
		frame();
		assertEquals(3f, last("state")[2], 0f);
		frames(3);
		engine.setPlan(fixed, 1f, "main.frag", drawn);
		frame();
		assertEquals(0f, last("state")[2], 0f);
	}

	// A world that started anew at another size keeps nothing of the old
	// one, whether another file ran or the size came back.
	@Test
	public void aWorldThatStartedAnewStaysAnew() {
		show(sim(""), 3);
		pause();
		var drawn = engine.drawn("main.frag");
		turn().setPlan(sim(""), 1f, "main.frag", drawn);
		frames(10);
		var left = engine.drawn("main.frag");
		engine.onSurfaceChanged(8, 4);
		frame();
		assertEquals(0f, last("state")[2], 0f);
		engine.setPlan(sim("// b"), 1f, "b.frag", null);
		frame();
		engine.setPlan(sim(""), 1f, "main.frag", left);
		frame();
		assertEquals(0f, last("state")[2], 0f);
	}

	// Nor when another file runs before it ran for a second.
	@Test
	public void anotherFileDropsAStateThatDidNotFit() {
		show(sim(""), 3);
		pause();
		var drawn = engine.drawn("main.frag");
		turn().setPlan(sim(""), 1f, "main.frag", drawn);
		frame();
		var left = engine.drawn("main.frag");
		engine.setPlan(sim("// b"), 1f, "b.frag", null);
		frame();
		engine.onSurfaceChanged(8, 4);
		engine.setPlan(sim(""), 1f, "main.frag", left);
		frame();
		assertEquals(0f, last("state")[2], 0f);
	}

	@Test
	public void aNewSizeAndAPlanThatGoesOnDrawTheFirstFrames() {
		var plan = prepare("main.frag", lines("#pragma se input \"sim.frag\"",
						"uniform sampler2D sim;",
						"void main() { gl_FragColor = texture2D(sim, " +
								"vec2(0.0)); }"),
				"sim.frag", past("#pragma se output initial=\"seed.frag\""),
				"seed.frag", lines("uniform float seed;",
						"void main() { gl_FragColor = vec4(1.0); }"));
		show(plan, 3);
		int first = device.draws.size();
		engine.onSurfaceChanged(4, 8);
		frame();
		int anew = device.draws.size() - first;
		engine.onSurfaceChanged(8, 4);
		engine.continuePlan(plan, 1f, "main.frag", List.of(), null);
		int from = device.draws.size();
		frame();
		assertEquals(anew, device.draws.size() - from);
	}

	// A turn makes another view and engine, which take what was drawn.
	@Test
	public void theNextEngineTakesItOnce() {
		show(sim("#pragma se pass size=1024x1024\n#pragma se output format=rgba16f"), 3);
		pause();
		var drawn = engine.drawn("main.frag");
		// Two textures of 8 MB would be read, one is kept, and the files.
		assertTrue(drawn.bytes() >= 1024 * 1024 * 8);
		assertTrue(drawn.bytes() < 1024 * 1024 * 9);
		engine = engine();
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(4, 8);
		engine.setPlan(sim("#pragma se pass size=1024x1024\n#pragma se output format=rgba16f"),
				1f, "main.frag", drawn);
		frame();
		assertEquals(3f, last("state")[2], 0f);
		// Taken: nothing is held for another.
		assertTrue(drawn.bytes() < 1024 * 1024);
		engine.setPlan(sim("#pragma se pass size=1024x1024\n#pragma se output format=rgba16f"),
				1f, "main.frag", drawn);
		frame();
		assertEquals(0f, last("state")[2], 0f);
	}

	@Test
	public void everyHalfFloatComesBackAsItWas() {
		for (int half = 0; half < 0x10000; ++half) {
			float value = FakeGlDevice.fromHalf((short) half);
			assertEquals((short) half,
					ShaderState.half(Float.floatToRawIntBits(value)));
		}
	}

	// What a panel does as it opens or closes, and a host that comes back.
	private void control(@NonNull String head) {
		engine.continuePlan(sim(head), 1f, "main.frag", List.of(), null);
	}

	// sim.frag reads its own last frame and says its frame, main.frag
	// shows it.
	@NonNull
	private Preparation sim(@NonNull String head) {
		return prepare("main.frag", lines("#pragma se input \"sim.frag\"",
						"uniform sampler2D sim;", "uniform int frame;",
						"void main() { gl_FragColor = texture2D(sim, vec2(0.0))" +
								" * float(frame); }"),
				"sim.frag", past(head));
	}

	@NonNull
	private static String past(@NonNull String head) {
		return lines(head, "#pragma se input self frame=previous",
				"uniform sampler2D self;",
				"uniform vec3 state;",
				"uniform float startRandom;",
				"uniform float time;",
				"uniform int frame;",
				"void main() { gl_FragColor = texture2D(self, vec2(0.0))" +
						" + vec4(startRandom + time + float(frame)); }");
	}

	// startRandom, time and frame of the last draw of a pass with a past.
	@NonNull
	private float[] last(@NonNull String ignored) {
		var draw = device.draws.get(lastPast(1));
		return new float[]{draw.uniforms().get("startRandom")[0],
				draw.uniforms().get("time")[0],
				draw.uniforms().get("frame")[0]};
	}

	private int lastPast(int fromEnd) {
		for (int i = device.draws.size() - 1; i >= 0; --i) {
			if (unit(device.draws.get(i), "self") > -1 && --fromEnd == 0) {
				return i;
			}
		}
		throw new AssertionError("no draw of a pass with a past");
	}

	private int drawsOf(@NonNull String sampler, int from) {
		int count = 0;
		for (var draw : device.draws.subList(from, device.draws.size())) {
			count += unit(draw, sampler) > -1 ? 1 : 0;
		}
		return count;
	}

	private int unit(@NonNull FakeGlDevice.Draw draw, @NonNull String sampler) {
		var program = device.programs.get(draw.program());
		return program == null ? -1 : program.getTextureUnit(sampler);
	}

	// The texture the last draw read through sampler.
	private int readBy(@NonNull String sampler) {
		for (int i = device.draws.size() - 1; i >= 0; --i) {
			int unit = unit(device.draws.get(i), sampler);
			if (unit > -1) {
				return device.draws.get(i).units().get(unit);
			}
		}
		throw new AssertionError(sampler);
	}

	// The texture the last draw of the pass with sampler drew into.
	private int output(@NonNull String sampler) {
		for (int i = device.draws.size() - 1; i >= 0; --i) {
			if (unit(device.draws.get(i), sampler) > -1) {
				return device.draws.get(i).target();
			}
		}
		throw new AssertionError(sampler);
	}

	// What the surface was drawn from last.
	@Nullable
	private float[] presented() {
		var draw = device.draws.get(device.draws.size() - 1);
		assertEquals(0, draw.framebuffer());
		return device.texels.get(draw.units().values().iterator().next());
	}

	// The engine of the view a turn makes.
	@NonNull
	private ShaderEngine turn() {
		engine = engine();
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(4, 8);
		return engine;
	}

	private void frames(int count) {
		for (int i = 0; i < count; ++i) {
			frame();
		}
	}

	// The texture the last draw of the pass read as its previous frame.
	private int readBySim() {
		var draw = device.draws.get(lastPast(1));
		return draw.units().get(unit(draw, "self"));
	}

	// The texture it drew last.
	private int completed() {
		return device.draws.get(lastPast(1)).target();
	}

	private float value(@NonNull String uniform) {
		for (int i = device.draws.size() - 1; i >= 0; --i) {
			var value = device.draws.get(i).uniforms().get(uniform);
			if (value != null) {
				return value[0];
			}
		}
		throw new AssertionError(uniform);
	}

	// Puts numbers the format holds into all of the texture.
	@NonNull
	private float[] write(@NonNull String format, int texture) {
		float[] numbers = format.contains("32") ? FLOATS
				: format.endsWith("16f") ? HALVES : BYTES;
		int channels = format.startsWith("rgba") ? 4
				: format.startsWith("rg") ? 2 : 1;
		var pixels = new float[8 * 4 * 4];
		for (int i = 0; i < pixels.length; ++i) {
			int c = i % 4;
			pixels[i] = c < channels ? numbers[(i / 4 + c) % 4]
					: c == 3 ? 1 : 0;
		}
		device.texels.put(texture, pixels);
		return pixels;
	}

	private static void assertTexels(@NonNull String format,
			@NonNull float[] expected, @Nullable float[] actual) {
		assertTrue(format, actual != null);
		var a = new int[expected.length];
		var b = new int[actual.length];
		for (int i = 0; i < a.length; ++i) {
			a[i] = Float.floatToRawIntBits(expected[i]);
			b[i] = Float.floatToRawIntBits(actual[i]);
		}
		assertArrayEquals(format, a, b);
	}

	private void show(@NonNull Preparation preparation, int frames) {
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		engine.setPlan(preparation, 1f, "main.frag", null);
		for (int i = 0; i < frames; ++i) {
			frame();
		}
		assertNotEquals(0, device.draws.size());
	}

	// A quarter of a second after the frame before.
	private void frame() {
		engine.drawFrame();
		now += SECOND / 4;
	}

	private void pause() {
		engine.keepState();
		engine.onContextLost();
		now += 60 * SECOND;
	}

	private void resume() {
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		frame();
	}

	@NonNull
	private ShaderEngine engine() {
		var sensors = new FakeSensors();
		return new ShaderEngine(new EngineHost() {
			@NonNull
			@Override
			public Context context() {
				throw new UnsupportedOperationException();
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

			@Override
			public long nanoTime() {
				return now;
			}

			@NonNull
			@Override
			public WallClock wallClock() {
				return () -> 0;
			}

			@NonNull
			@Override
			public SensorRegistry sensors() {
				return sensors;
			}
		}, device);
	}
}
