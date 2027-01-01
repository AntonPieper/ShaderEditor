package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.opengl.GLES20;
import android.opengl.GLES30;

import androidx.annotation.NonNull;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import de.markusfisch.android.shadereditor.editor.RoomKept;
import de.markusfisch.android.shadereditor.project.BuiltinNames;
import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.RenderPlan.Sampling;

// An OpenEXR file as an input: its texture, and what its line is told.
@RunWith(RobolectricTestRunner.class)
public class ExrInputTest extends StateFixture {
	private PassMemory memory = PassMemory.NONE;
	private final List<ProjectDiagnostic> told = new ArrayList<>();

	@Test
	public void itsTextureHoldsItsBits() throws Exception {
		for (var format : Format.values()) {
			if (format.bits == 8 || format.channels == 2) {
				continue;
			}
			device.exacts.clear();
			byte[] texels = ExrFileTest.texels(format, 5, 3);
			run(read("", format.whole), ExrFileTest.written(texels, 5, 3,
					format));
			assertEquals(List.of(), told);
			assertEquals(format.name(), 1, device.exacts.size());
			var exact = device.exacts.get(0);
			assertEquals(5, exact.width());
			assertEquals(3, exact.height());
			assertEquals(gl(format), List.of(exact.internalFormat(),
					exact.layout(), exact.type()));
			assertArrayEquals(format.name(), texels, exact.bytes());
			assertEquals(exact.texture(), readBy("lut"));
			assertEquals(texels.length, memory.files().get(path("lut.exr")).longValue());
			engine = engine();
		}
	}

	@Test
	public void byItselfItIsReadAsAPassIs() throws Exception {
		for (var format : new Format[]{Format.R32F, Format.R16F,
				Format.R32UI}) {
			assertEquals(Sampling.PASS.toString(),
					input(read("", format.whole), format).sampling()
							.toString());
		}
	}

	@Test
	public void halfFloatsFilterAndOthersSayTheyDoNot() throws Exception {
		assertEquals(List.of(), problems(read("filter=linear mipmap=linear",
				false), Format.RGBA16F));
		assertEquals(List.of("3 ERROR: lut reads lut.exr, with a linear " +
						"filter, which 32-bit floats do not allow, read it " +
						"with filter=nearest"),
				problems(read("filter=linear", false), Format.RGBA32F));
		assertEquals(List.of("3 ERROR: lut reads lut.exr, with a linear " +
						"filter, which whole numbers do not allow, read it " +
						"with filter=nearest"),
				problems(read("mag=linear", true), Format.R32UI));
		var mipmaps = problems(read("mipmap=nearest", false), Format.R32F);
		assertEquals(1, mipmaps.size());
		assertTrue(mipmaps.toString(), mipmaps.get(0).startsWith(
				"3 WARNING: lut reads lut.exr with min=nearest instead of " +
						"mipmaps: "));
		assertEquals(Sampling.PASS.toString(), input(
				read("mipmap=nearest", false), Format.R32F).sampling()
				.toString());
	}

	@Test
	public void theDeclarationIsThatOfItsNumbers() throws Exception {
		assertEquals(List.of("3 ERROR: lut.exr holds whole numbers, read it " +
						"as uniform highp usampler2D lut"),
				problems(read("", false), Format.RGBA32UI));
		assertEquals(List.of("3 ERROR: lut.exr is a picture and holds no " +
						"whole numbers, read it as uniform highp " +
						"sampler2D lut"),
				problems(read("", true), Format.R16F));
	}

	// What it holds is not known, so nothing else is said of it.
	@Test
	public void aRefusedOneHasOneSentence() throws Exception {
		for (String name : new String[]{"no-tiled", "no-PIZ"}) {
			for (String main : new String[]{read("", true),
					read("filter=linear", false), read("output=x", false)}) {
				var said = texts(prepare(main, ExrFileTest.library()
						.get(name)).diagnostics());
				assertEquals(said.toString(), 1, said.size());
				assertTrue(said.get(0), said.get(0).startsWith("3 ERROR: " +
						"lut.exr is an OpenEXR file of a kind"));
			}
		}
	}

	@Test
	public void mipmapsOfHalfFloatsNeedADeviceThatDrawsThem()
			throws Exception {
		byte[] file = file(Format.RGBA16F);
		String main = read("filter=linear mipmap=linear", false);
		run(main, file);
		assertEquals(List.of(), texts(told));
		int texture = readBy("lut");
		assertTrue(device.calls.contains("mipmap " + texture));
		long all = memory.files().get(path("lut.exr"));
		device.extensions = "";
		device.calls.clear();
		engine = engine();
		run(main, file);
		assertEquals(List.of("3 WARNING: lut reads lut.exr with min=linear " +
				"instead of mipmaps: OpenGL ES makes mipmaps of " +
				"format=rgba16f only where the device draws into it, " +
				"which this one does not"), texts(told));
		assertTrue(device.calls.toString(), device.calls.stream()
				.noneMatch(call -> call.startsWith("mipmap ")));
		assertEquals(6 * 8, memory.files().get(path("lut.exr")).longValue());
		assertTrue(all > 6 * 8);
	}

	@Test
	public void itIsNoCubemap() throws Exception {
		for (var format : new Format[]{Format.RGBA16F, Format.R32UI}) {
			assertEquals(List.of("3 ERROR: lut.exr is an OpenEXR file, " +
							"which is not read as a cubemap; read it as " +
							(format.whole ? "uniform highp usampler2D lut"
									: "uniform highp sampler2D lut")),
					problems(read("", false).replace("sampler2D",
							"samplerCube").replace("vec2(0)", "vec3(0)"),
							format));
		}
	}

	// Its head is good, so only reading it finds out.
	@Test
	public void aBrokenOneIsAnErrorAtItsLine() throws Exception {
		byte[] file = file(Format.R32F);
		for (int length : new int[]{file.length - 1, 50}) {
			told.clear();
			run(read("", false), java.util.Arrays.copyOf(file, length));
			assertEquals(List.of("3 ERROR: lut.exr is not a whole OpenEXR " +
					"file: it is cut off or damaged"), texts(told));
			assertTrue(device.exacts.isEmpty());
			engine = engine();
		}
	}

	// A large one is read when its texture is made.
	@Test
	public void theNumbersOfAWholeScreenComeBack() throws Exception {
		byte[] texels = ExrFileTest.texels(Format.RGBA32F, 1080, 2400);
		byte[] file = ExrFileTest.written(texels, 1080, 2400,
				Format.RGBA32F);
		var whole = new ProjectFiles.Content(file, "r");
		runLarge(file, () -> whole);
		assertEquals(List.of(), told);
		assertArrayEquals(texels, device.exacts.get(0).bytes());
	}

	@Test
	public void aLargeOneThatIsNotReadIsAnErrorAtItsLine() throws Exception {
		byte[] file = file(Format.R32F);
		runLarge(file, () -> new ProjectFiles.Failed(ProjectFiles.NO_MEMORY));
		assertEquals(List.of("3 ERROR: Could not read lut.exr: it is too " +
				"large for this device"), texts(told));
		told.clear();
		engine = engine();
		runLarge(file, () -> {
			throw new OutOfMemoryError();
		});
		assertEquals(1, told.size());
		assertEquals(3, told.get(0).line());
		assertTrue(device.exacts.isEmpty());
	}

	// Each holds some 100 MB for a moment. A small one waits for none.
	@Test(timeout = 60000)
	public void largeOnesAreReadOneAtATimeAndOnlyWhileAwaited()
			throws Exception {
		byte[] file = file(Format.R32F);
		var whole = new ProjectFiles.Content(file, "r");
		var reading = new CountDownLatch(1);
		var goOn = new CountDownLatch(1);
		var first = new Thread(() -> decode(() -> {
			reading.countDown();
			try {
				goOn.await();
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
			return whole;
		}, () -> true));
		first.start();
		reading.await();
		var read = new AtomicInteger();
		var awaited = new AtomicBoolean(true);
		var second = new Thread(() -> decode(() -> {
			read.incrementAndGet();
			return whole;
		}, awaited::get));
		second.start();
		while (second.getState() != Thread.State.BLOCKED) {
			assertTrue("the second did not wait", second.isAlive());
			Thread.yield();
		}
		assertEquals(1, DecodedImages.decode(Map.of(path("lut.exr"), whole),
				1, () -> true).images.size());
		awaited.set(false);
		goOn.countDown();
		first.join();
		second.join();
		assertEquals(0, read.get());
	}

	private static void decode(ProjectFiles.Whole whole,
			DecodedImages.Waiting waiting) {
		try {
			DecodedImages.decode(Map.of(path("lut.exr"),
					new ProjectFiles.Content(file(Format.R32F), "r", null,
							whole)), 1, waiting);
		} catch (Exception e) {
			throw new AssertionError(e);
		}
	}

	// As while somebody types: the first still reads when the last is made.
	@Test(timeout = 60000)
	public void ofFiveQuickBuildsOneFileIsHeldAndTheLastIsToldOrDrawn()
			throws Exception {
		typeFive(false);
		assertEquals(List.of(), told);
		assertEquals(1, device.exacts.size());

		// The file is there, and there is no room for its numbers.
		device.exacts.clear();
		engine = engine();
		typeFive(true);
		assertEquals(List.of("3 ERROR: Cannot decode lut.exr, it does not " +
				"fit into memory"), texts(told));
		assertEquals(List.of(), device.exacts);
	}

	private void typeFive(boolean full) throws Exception {
		byte[] file = file(Format.R32F);
		var builds = java.util.Collections.synchronizedList(
				new ArrayList<Integer>());
		var now = new AtomicInteger();
		var most = new AtomicInteger();
		var reading = new CountDownLatch(1);
		var goOn = new CountDownLatch(1);
		var thrown = new java.util.concurrent.ConcurrentLinkedQueue<
				Throwable>();
		var threads = new ArrayList<Thread>();
		var decoder = PlanRuntime.decoder;
		listen();
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		try {
			PlanRuntime.decoder = task -> {
				var thread = new Thread(task);
				thread.setUncaughtExceptionHandler((t, e) -> thrown.add(e));
				threads.add(thread);
				thread.start();
			};
			for (int i = 0; i < 5; ++i) {
				int build = i;
				engine.setPlan(prepare(read("", false) + "// " + i + "\n",
						new ProjectFiles.Content(file, "r", null, () -> {
							builds.add(build);
							most.accumulateAndGet(now.incrementAndGet(),
									Math::max);
							reading.countDown();
							try {
								goOn.await();
							} catch (InterruptedException e) {
								throw new AssertionError(e);
							}
							now.decrementAndGet();
							return new ProjectFiles.Content(file, "r");
						})), 1f, "main.frag", null);
				frame();
				reading.await();
			}
			assertEquals(5, threads.size());
			Runnable end = () -> {
				goOn.countDown();
				for (var thread : threads) {
					try {
						thread.join();
					} catch (InterruptedException e) {
						throw new AssertionError(e);
					}
				}
			};
			if (full) {
				RoomKept.none(end);
			} else {
				end.run();
			}
		} finally {
			goOn.countDown();
			PlanRuntime.decoder = decoder;
		}
		assertEquals(List.of(), List.copyOf(thrown));
		assertEquals(1, most.get());
		assertEquals(List.of(0, 4), builds);
		frames(2);
	}

	// Its head tells, so nothing is read for it.
	@Test
	public void oneOfTooManyNumbersIsNotRead() throws Exception {
		byte[] file = ExrFileTest.written(new byte[2048 * 2049 * 16], 2048,
				2049, Format.RGBA32F);
		runLarge(file, () -> {
			throw new AssertionError("read");
		});
		assertEquals(List.of("3 ERROR: lut.exr takes 65 MB as a texture, " +
				"more than the limit of 64 MB"), texts(told));
	}

	@Test
	public void openGlEs2SaysItCannot() throws Exception {
		glesVersion = 2;
		run(lines("precision highp float;", "", "#pragma se input " +
				"\"lut.exr\"", "uniform sampler2D lut;", "void main() { " +
				"gl_FragColor = texture2D(lut, vec2(0)); }"),
				file(Format.R16F));
		assertEquals(List.of("3 ERROR: lut.exr is an OpenEXR file, whose " +
				"numbers need OpenGL ES 3.0, and this device only has " +
				"OpenGL ES 2.0"), texts(told));
		assertTrue(device.exacts.isEmpty());
	}

	@Test
	public void anOutputStartsFromItsNumbersOnlyInKind() throws Exception {
		assertEquals(List.of(), start("vec4", "rgba32f", Format.RGBA32F));
		assertEquals(List.of(), start("uvec4", null, Format.RGBA32UI));
		assertEquals(List.of("3 ERROR: lut.exr holds whole numbers, and " +
						"only an output of whole numbers starts as those"),
				start("vec4", "rgba32f", Format.RGBA32UI));
		assertEquals(List.of("3 ERROR: An output of whole numbers starts as " +
						"one of whole numbers too: initial= names a pass " +
						"that draws them, or an OpenEXR file that holds them"),
				start("uvec4", null, Format.RGBA32F));
	}

	private List<String> start(String type, String format, Format file)
			throws Exception {
		told.clear();
		engine = engine();
		boolean whole = type.startsWith("u");
		run(lines("#version 300 es", "precision highp float;",
				"#pragma se output initial=\"lut.exr\"" + (format != null
						? " format=" + format : ""),
				"out highp " + type + " c;",
				"#pragma se input self frame=previous",
				"uniform highp " + (whole ? "u" : "") + "sampler2D was;",
				"void main() { c = texelFetch(was, ivec2(0), 0); }"),
				file(file));
		return texts(told);
	}

	private static String read(String options, boolean whole) {
		return lines("#version 300 es", "precision highp float;",
				("#pragma se input \"lut.exr\" " + options).trim(),
				"uniform highp " + (whole ? "u" : "") + "sampler2D lut;",
				"out vec4 c;", whole
						? "void main() { c = vec4(texelFetch(lut, " +
						"ivec2(0), 0)); }"
						: "void main() { c = texture(lut, vec2(0)); }");
	}

	private static byte[] file(Format format) throws Exception {
		return ExrFileTest.written(ExrFileTest.texels(format, 6, 1), 6, 1,
				format);
	}

	private static List<Integer> gl(Format format) {
		return switch (format) {
			case R16F -> List.of(GLES30.GL_R16F, GLES30.GL_RED,
					GLES30.GL_HALF_FLOAT);
			case RGBA16F -> List.of(GLES30.GL_RGBA16F, GLES20.GL_RGBA,
					GLES30.GL_HALF_FLOAT);
			case R32F -> List.of(GLES30.GL_R32F, GLES30.GL_RED,
					GLES20.GL_FLOAT);
			case RGBA32F -> List.of(GLES30.GL_RGBA32F, GLES20.GL_RGBA,
					GLES20.GL_FLOAT);
			case R32UI -> List.of(GLES30.GL_R32UI, GLES30.GL_RED_INTEGER,
					GLES20.GL_UNSIGNED_INT);
			default -> List.of(GLES30.GL_RGBA32UI, GLES30.GL_RGBA_INTEGER,
					GLES20.GL_UNSIGNED_INT);
		};
	}

	private void runLarge(byte[] file, ProjectFiles.Whole whole) {
		run(read("", false), new ProjectFiles.Content(
				java.util.Arrays.copyOf(file, Math.min(file.length, 1 << 20)),
				"r", null, whole));
	}

	private static Preparation prepare(String main, byte[] exr) {
		return prepare(main, new ProjectFiles.Content(exr,
				"r" + java.util.Arrays.hashCode(exr)));
	}

	private static Preparation prepare(String main,
			ProjectFiles.Content exr) {
		var files = new HashMap<ProjectPath, ProjectFiles.Content>();
		files.put(path("main.frag"), new ProjectFiles.Content(
				main.getBytes(StandardCharsets.UTF_8), main));
		files.put(path("lut.exr"), exr);
		return Preparation.prepare(files::get, path("main.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL);
	}

	private static List<String> problems(String main, Format format)
			throws Exception {
		return texts(prepare(main, file(format)).diagnostics());
	}

	private static RenderPlan.Input input(String main, Format format)
			throws Exception {
		var plan = prepare(main, file(format)).plan();
		assertNotNull(plan);
		return plan.passes().get(0).inputs().get(0);
	}

	private static List<String> texts(List<ProjectDiagnostic> all) {
		return all.stream().map(d -> d.line() + " " + d.severity() + ": " +
				d.message()).toList();
	}

	private void run(String main, byte[] exr) {
		run(main, new ProjectFiles.Content(exr,
				"r" + java.util.Arrays.hashCode(exr)));
	}

	private void listen() {
		engine.setListener(new ShaderEngine.Listener() {
			@Override
			public void onFramesPerSecond(int fps) {
			}

			@Override
			public void onDiagnostics(
					@NonNull List<ProjectDiagnostic> diagnostics) {
				for (var one : diagnostics) {
					if (!told.contains(one)) {
						told.add(one);
					}
				}
			}
		});
	}

	private void run(String main, ProjectFiles.Content exr) {
		var preparation = prepare(main, exr);
		told.addAll(preparation.diagnostics());
		if (preparation.plan() == null) {
			return;
		}
		listen();
		engine.watchPasses(new ShaderEngine.PassWatcher() {
			@Override
			public void onPictures(@NonNull List<PassPicture> pictures) {
			}

			@Override
			public void onFacts(@NonNull List<PassFacts> facts,
					@NonNull PassMemory now) {
				memory = now;
			}
		});
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		engine.setPlan(preparation, 1f, "main.frag", null);
		frame();
		for (var thread : Thread.getAllStackTraces().keySet()) {
			if (thread.getName().equals("PlanImageDecoder")) {
				try {
					thread.join();
				} catch (InterruptedException e) {
					throw new AssertionError(e);
				}
			}
		}
		frames(2);
	}
}
