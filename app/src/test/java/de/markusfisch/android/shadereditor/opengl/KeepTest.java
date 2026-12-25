package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.opengl.GLES20;
import android.opengl.GLES30;

import androidx.annotation.NonNull;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

import de.markusfisch.android.shadereditor.project.KeptStore;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// keep=yes: what an output held last is what it starts as the next time.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class KeepTest extends StateFixture {
	private static final String KEEP = "#pragma se pass size=4x2\n" +
			"#pragma se output keep=yes";

	// A storage in memory, which a new app finds as the old one left it.
	private static final class Storage implements Keep.Storage {
		private Map<String, byte[]> stored = Map.of();
		private boolean damaged;
		private boolean fails;
		private int writes;

		@NonNull
		@Override
		public synchronized KeptStore.Kept read() {
			return new KeptStore.Kept(new LinkedHashMap<>(stored), damaged);
		}

		@Override
		public synchronized void write(@NonNull Map<String, byte[]> values)
				throws IOException {
			++writes;
			if (fails) {
				throw new IOException("full");
			}
			stored = values;
		}
	}

	// The picture of a run of the app.
	private record Run(@NonNull Keep keep) implements Keep.Holder {
	}

	private final Storage storage = new Storage();
	private final List<String> said = new ArrayList<>();
	private Run run = new Run(new Keep(storage));

	@Test
	public void aPictureIsThereAgainAfterTheAppWasLeft() throws Exception {
		for (String format : new String[]{"rgba8", "rg8", "r16f",
				"rgba32f"}) {
			storage.stored = Map.of();
			startApp(kept(format), 3);
			float[] pixels = write(format, 4 * 2, completed());
			leave();
			startApp(kept(format), 1);
			assertTexels(format, pixels, device.texels.get(readBySim()));
			// The app carries bytes, no clock.
			assertEquals(0f, last("state")[2], 0f);
		}
	}

	// Nobody leaves: it is killed. No frame waited for the GPU.
	@Test
	public void itIsLookedAtWhileItRunsWithoutAWait() throws Exception {
		int reads = device.reads;
		device.fencesPass = false;
		startApp(kept("rgba8"), 1);
		frames(40);
		settle();
		assertEquals(0, storage.writes);
		assertEquals(reads + 1, device.reads);
		device.fencesPass = true;
		frame();
		settle();
		assertEquals(1, storage.writes);
		// What changes all the time is looked at less and less often.
		frames(4 * 60);
		settle();
		assertTrue("" + storage.writes, storage.writes < 8);
	}

	// The context went without a word: what the last look found is there,
	// in the first frame.
	@Test
	public void aLostContextDrawsAtOnce() throws Exception {
		startApp(kept("rgba8"), 3);
		float[] pixels = write("rgba8", 4 * 2, completed());
		leave();
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		device.draws.clear();
		frame();
		assertTexels("lost", pixels, device.texels.get(readBySim()));
	}

	// It is taken out over several frames, all of one frame.
	@Test
	public void aLargePictureIsReadWholeWhileItRuns() throws Exception {
		var large = KEEP.replace("4x2", "512x300");
		startApp(sim(large), 1);
		int size = 512 * 300 * 4;
		frames(3);
		settle();
		frames(8);
		var pixels = new float[size];
		for (int i = 0; i < size; ++i) {
			pixels[i] = (i % 251) / 255f;
		}
		for (int texture : List.of(completed(), readBySim())) {
			device.texels.put(texture, pixels.clone());
		}
		frames(12);
		settle();
		var kept = storage.stored.values().iterator().next();
		assertEquals(size, kept.length);
		for (int i = 0; i < size; ++i) {
			assertEquals("" + i, i % 251, kept[i] & 0xff);
		}
	}

	@Test
	public void restartGoesBackToTheFirstStart() throws Exception {
		startApp(kept("rgba8"), 3);
		write("rgba8", 4 * 2, completed());
		leave();
		startApp(kept("rgba8"), 1);
		engine.restart();
		frame();
		assertNull(device.texels.get(readBySim()));
		settle();
		assertEquals(Map.of(), storage.stored);
	}

	@Test
	public void anEditAndATurnGoOnFromTheFrameBefore() throws Exception {
		startApp(kept("rgba8"), 3);
		float[] pixels = write("rgba8", 4 * 2, completed());
		// Drawn at once, as all of it is in memory.
		engine.setPlan(sim(KEEP + "\n// edited"), 1f, run, null);
		frame();
		assertTexels("edit", pixels, device.texels.get(readBySim()));
		pixels = write("rgba8", 4 * 2, completed());
		engine.onSurfaceChanged(4, 8);
		frame();
		assertTexels("turn", pixels, device.texels.get(readBySim()));
	}

	// While somebody types 8x2 it is 4x2 again; nothing of it is lost.
	@Test
	public void anotherSizeStartsAnewAndTheOldOneStays() throws Exception {
		startApp(kept("rgba8"), 3);
		float[] pixels = write("rgba8", 4 * 2, completed());
		engine.setPlan(sim(KEEP.replace("4x2", "8x2")), 1f, run, null);
		frame();
		assertNull(device.texels.get(readBySim()));
		engine.setPlan(sim(KEEP), 1f, run, null);
		frame();
		assertTexels("back", pixels, device.texels.get(readBySim()));
	}

	@Test
	public void whatIsNotKeptStartsAnew() throws Exception {
		startApp(sim("#pragma se pass size=4x2"), 3);
		write("rgba8", 4 * 2, completed());
		leave();
		assertEquals(0, storage.writes);
	}

	@Test
	public void damageAndAFullPhoneAreSaidOnceAtTheLine() throws Exception {
		storage.damaged = true;
		storage.fails = true;
		startApp(kept("rgba8"), 2);
		assertEquals(said.toString(), 1, count("cannot be read"));
		frames(8);
		settle();
		frames(60);
		settle();
		assertEquals(said.toString(), 1, count("cannot be written"));
		// Once there is room, all of it is written.
		storage.fails = false;
		leave();
		assertEquals(1, storage.stored.size());
	}

	// Android 6 cannot read a picture without a wait: it does on leaving.
	@Test
	public void withoutTheCallItIsReadOnLeavingOnly() throws Exception {
		device.copiesTexels = false;
		startApp(kept("rgba8"), 40);
		settle();
		assertEquals(0, storage.writes);
		leave();
		assertEquals(1, storage.writes);
	}

	@Test
	public void theNumbersOfAStructAreFoundByNameAndType() throws Exception {
		device.shape = List.of(member(".room", GLES20.GL_INT, 1),
				member(".burnt[0]", GLES20.GL_FLOAT, 2));
		startApp(rule(), 1);
		// By Values: burnt[0], burnt[1], room.
		device.written.put(device.runs.get(0).into(), ints(
				Float.floatToRawIntBits(.5f), 0x7fc12345, 6, 0));
		leave();

		// One more before all, one wider, one gone, one of another type.
		device.shape = List.of(member(".at", GLES20.GL_FLOAT_VEC2, 1),
				member(".burnt[0]", GLES20.GL_FLOAT, 3),
				member(".room", GLES30.GL_UNSIGNED_INT, 1));
		startApp(rule(), 1);
		assertArrayEquals(ints(0, 0, Float.floatToRawIntBits(.5f),
				0x7fc12345, 0, 0, 0, 0), startedAs());
		leave();

		// And back again: what the text left out for a while is there.
		device.shape = List.of(member(".room", GLES20.GL_INT, 1));
		startApp(rule(), 1);
		assertArrayEquals(ints(6, 0, 0, 0), startedAs());
	}

	@Test
	public void aRuleIsReadWithoutAWaitOnAndroid6Too() throws Exception {
		device.copiesTexels = false;
		device.shape = List.of(member(".room", GLES20.GL_INT, 1));
		startApp(rule(), 1);
		device.written.put(device.runs.get(0).into(), ints(6, 0, 0, 0));
		int reads = device.reads;
		frames(9);
		settle();
		assertEquals(reads, device.reads);
		assertEquals(1, storage.stored.size());
	}

	private byte[] startedAs() {
		return device.put.get(device.runs.get(0).blocks().get(0));
	}

	private Preparation kept(@NonNull String format) {
		return sim(KEEP.replace("keep", "format=" + format + " keep"));
	}

	@NonNull
	private static Preparation rule() {
		var hero = "struct Hero { int n; };\n";
		return prepare("hero.glsl", hero, "hero.vert", lines(
						"#version 300 es", "#include \"hero.glsl\"",
						"#pragma se input self frame=previous",
						"uniform Before { Hero was; };",
						"#pragma se output keep=yes", "out Hero hero;",
						"void main() { hero = was; }"),
				"main.frag", lines("#version 300 es",
						"precision highp float;",
						"#include \"hero.glsl\"",
						"#pragma se input \"hero.vert\"",
						"uniform Now { Hero hero; };", "out vec4 c;",
						"void main() { c = vec4(hero.n); }"));
	}

	// A new process: nothing but the storage is left.
	private void startApp(@NonNull Preparation preparation, int frames)
			throws Exception {
		assertNotNull(preparation.diagnostics().toString(),
				preparation.plan());
		device.runs.clear();
		device.put.clear();
		device.texels.clear();
		run = new Run(new Keep(storage));
		engine = engine();
		engine.setListener(new ShaderEngine.Listener() {
			@Override
			public void onDiagnostics(@NonNull List<ProjectDiagnostic> all) {
				said.clear();
				for (var one : all) {
					said.add(one.file() + ":" + one.line() + " " +
							one.message());
				}
			}

			@Override
			public void onFramesPerSecond(int fps) {
			}
		});
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		engine.setPlan(preparation, 1f, run, null);
		boolean keeps = false;
		for (var pass : preparation.plan().passes()) {
			keeps |= pass.keep() != null;
		}
		if (keeps) {
			awaitBuild();
		} else {
			// Built within the frame; nothing asks for another.
			frame();
		}
		frames(frames - 1);
	}

	private void awaitBuild() throws Exception {
		awaitKept();
		frame();
	}

	// What it kept is read on another thread, which then asks for a frame, as
	// this one may for other reasons. Held until the frame that asked is
	// over, so it is always the next one that draws the new build.
	private void awaitKept() throws Exception {
		var over = new CountDownLatch(1);
		var ready = new CountDownLatch(1);
		Keep.later(() -> {
			try {
				over.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		var draws = Thread.currentThread();
		engine.setRenderRequester(() -> {
			if (Thread.currentThread() != draws) {
				ready.countDown();
			}
		});
		engine.drawFrame();
		over.countDown();
		ready.await();
		engine.setRenderRequester(null);
	}

	private void leave() throws Exception {
		engine.keepState();
		engine.onHidden();
		settle();
	}

	// What was handed to the other thread is done, and what that handed on.
	private void settle() throws Exception {
		for (int i = 0; i < 2; ++i) {
			var done = new CountDownLatch(1);
			Keep.later(done::countDown);
			done.await();
		}
	}

	private int count(@NonNull String words) {
		int count = 0;
		for (var one : said) {
			count += one.startsWith("sim.frag:2 ") && one.contains(words)
					? 1 : 0;
		}
		return count;
	}

	// Numbers of the format in each of pixels of the texture.
	private float[] write(@NonNull String format, int pixels, int texture) {
		var all = write(format, texture);
		var some = java.util.Arrays.copyOf(all, pixels * 4);
		device.texels.put(texture, some);
		return some;
	}

	private static byte[] ints(int... numbers) {
		var bytes = ByteBuffer.allocate(numbers.length * 4)
				.order(ByteOrder.nativeOrder());
		bytes.asIntBuffer().put(numbers);
		return bytes.array();
	}

	private static GlUniform member(String name, int type, int size) {
		return new GlUniform("se_value" + name, type, size, -1);
	}
}
