package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;

import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

// What a picture hands its sound, both on one thread: a test says which
// frames the GPU is through with.
public class PassCopiesTest {
	private static final String MAIN = "void main() {}";
	private static final String READS = lines(
			"#pragma se input \"heat.frag\"", "uniform sampler2D heat;", MAIN);

	// Its fences pass when a test says so.
	private static final class Device extends FakeGlDevice {
		final Set<Long> passed = new HashSet<>();
		final Set<Long> fences = new HashSet<>();
		boolean fast = true;

		@Override
		long createFence() {
			long fence = super.createFence();
			fences.add(fence);
			return fence;
		}

		@Override
		boolean hasPassed(long fence) {
			assertTrue(fences.contains(fence));
			return fast || passed.contains(fence);
		}

		@Override
		void deleteFence(long fence) {
			assertTrue(fences.remove(fence));
		}

		void pass() {
			passed.addAll(fences);
		}
	}

	private final Device device = new Device();
	private FakeEngine engine;
	private PassCopies copies;

	private void show(String song, String... files) {
		var all = new String[files.length + 4];
		all[0] = "main.frag";
		all[1] = lines("#pragma se sound \"Song.frag\"",
				"uniform float time;", MAIN);
		all[2] = "Song.frag";
		all[3] = song;
		System.arraycopy(files, 0, all, 4, files.length);
		engine = new FakeEngine(device, prepare(all), TargetFormats.of(3,
				"GL_EXT_color_buffer_float GL_EXT_color_buffer_half_float"));
		assertNotNull(engine.diagnostics.toString(), engine.runtime);
		engine.resize(100, 200);
		copies = engine.runtime.copies();
	}

	private void showHeat() {
		show(READS, "heat.frag", lines("uniform float time;", MAIN));
		copies.want(true);
	}

	private Integer read() {
		copies.take(device);
		var texture = copies.get(pass(), 0);
		return texture != null ? texture.getId() : null;
	}

	private int pass() {
		return engine.runtime.passes().size() - 2;
	}

	// What the texture the sound reads was copied from last.
	private int from(int texture) {
		int from = 0;
		for (var copy : device.copies) {
			from = copy.into() == texture ? copy.from() : from;
		}
		return from;
	}

	@Test
	public void aSoundThatReadsNoPassHasNone() {
		show(MAIN);
		assertNull(copies);
	}

	@Test
	public void nothingIsMadeWhileTheSoundIsOff() {
		show(READS, "heat.frag", lines("uniform float time;", MAIN));
		int live = device.live.size();
		engine.draw(0);
		engine.draw(1);
		assertTrue(device.copies.isEmpty());
		assertEquals(live, device.live.size());
		// It draws all the same: it may have a past.
		assertEquals(2, engine.draws("heat.frag").size());
	}

	@Test
	public void switchedOffTheTexturesGo() {
		showHeat();
		int live = device.live.size();
		engine.draw(0);
		assertNotNull(read());
		assertTrue(device.live.size() > live);
		copies.leave(device);
		engine.draw(1);
		assertEquals(live, device.live.size());
		assertTrue(device.fences.isEmpty());
	}

	@Test
	public void itAsksForAFrameOnceItWantsOne() {
		show(READS, "heat.frag", MAIN);
		int[] asked = {0};
		copies.setOnWanted(() -> ++asked[0]);
		copies.want(false);
		copies.want(true);
		copies.want(true);
		assertEquals(1, asked[0]);
	}

	@Test
	public void beforeTheFirstPictureThereIsNone() {
		showHeat();
		device.fast = false;
		assertNull(read());
		engine.draw(0);
		// The GPU is not through with it.
		assertNull(read());
		assertFalse(copies.hasArrived(device));
		device.pass();
		assertTrue(copies.hasArrived(device));
		assertNotNull(read());
	}

	@Test
	public void itHoldsTheNewestThatIsDoneAndNothingWritesIntoThat() {
		showHeat();
		engine.draw(0);
		int first = read();
		device.fast = false;
		for (int i = 1; i < 10; ++i) {
			engine.draw(i);
			assertEquals(first, (int) read());
			assertNotEquals(first, device.copies.get(
					device.copies.size() - 1).into());
		}
		device.pass();
		engine.draw(10);
		int later = read();
		assertNotEquals(first, later);
	}

	// Were the oldest written over, none would ever be done.
	@Test
	public void aGpuFramesBehindStillGetsPicturesThrough() {
		showHeat();
		device.fast = false;
		var seen = new HashSet<Integer>();
		var behind = new java.util.ArrayDeque<Set<Long>>();
		for (int i = 0; i < 30; ++i) {
			engine.draw(i);
			behind.add(new HashSet<>(device.fences));
			if (behind.size() > 5) {
				device.passed.addAll(behind.remove());
			}
			Integer now = read();
			if (now != null) {
				seen.add(now);
			}
		}
		assertEquals(3, seen.size());
	}

	@Test
	public void aPictureThatStandsIsCopiedOnce() {
		show(READS, "heat.frag", MAIN);
		copies.want(true);
		for (int i = 0; i < 4; ++i) {
			engine.draw(i);
			read();
		}
		assertEquals(1, device.copies.size());
		// Restarted, it is another picture.
		engine.runtime.restart();
		assertNull(read());
		engine.draw(5);
		assertNotNull(read());
		assertEquals(2, device.copies.size());
	}

	@Test
	public void aSoundThatComesToAPictureThatStandsGetsItWhenPresented() {
		show(READS, "heat.frag", MAIN);
		engine.draw(0);
		copies.want(true);
		assertNull(read());
		engine.runtime.present(engine.pipeline, 100, 200,
				engine.runtime.shown(null));
		assertNotNull(read());
	}

	@Test
	public void turnedItKeepsTheOldPictureUntilTheNewOneCame() {
		showHeat();
		engine.draw(0);
		int old = read();
		engine.resize(200, 100);
		assertEquals(old, (int) read());
		assertTrue(device.live.contains(old));
		engine.draw(1);
		int now = read();
		assertNotEquals(old, now);
		// The sound was the last to have it.
		assertFalse(device.live.contains(old));
		assertEquals(200, copies.get(pass(), 0).getWidth());
	}

	@Test
	public void aFixedSizeStaysOverATurn() {
		show(READS, "heat.frag", lines("#pragma se pass size=20x1",
				"uniform float time;", MAIN));
		copies.want(true);
		engine.draw(0);
		read();
		engine.resize(200, 100);
		engine.draw(1);
		read();
		assertEquals(20, copies.get(pass(), 0).getWidth());
		assertEquals(1, copies.get(pass(), 0).getHeight());
	}

	// The build goes, its sound is heard until the next is there.
	@Test
	public void whoLeavesLastDeletesThem() {
		showHeat();
		engine.draw(0);
		int held = read();
		engine.runtime.release();
		assertTrue(device.live.contains(held));
		assertEquals(held, (int) read());
		copies.leave(device);
		assertFalse(device.live.contains(held));
		assertTrue(device.fences.isEmpty());
	}

	@Test
	public void aLostContextLeavesNothingToRead() {
		showHeat();
		engine.draw(0);
		assertNotNull(read());
		engine.runtime.discard();
		assertNull(read());
	}

	@Test
	public void wholeNumbersStayWholeAndLevelsAreCopiedEach() {
		show(lines("#version 300 es", "precision highp float;",
				"#pragma se input \"cells.frag\"",
				"uniform highp usampler2D cells;",
				"#pragma se input \"levels.frag\"",
				"uniform sampler2D levels;",
				"out vec4 color;", MAIN),
				"cells.frag", lines("#version 300 es",
						"#pragma se pass size=8x8",
						"uniform float time;",
						"out highp uvec4 cell;", MAIN),
				"levels.frag", lines("#version 300 es",
						"precision highp float;",
						"#pragma se pass size=8x8 levels=3",
						"uniform float time;",
						"out vec4 color;", MAIN));
		copies.want(true);
		engine.draw(0);
		copies.take(device);
		assertEquals(4, device.copies.size());
		assertTrue(copies.get(0, 0).isWhole());
		assertFalse(copies.get(1, 0).isWhole());
		assertTrue(copies.get(1, 0).hasMipmaps());
	}

	@Test
	public void onlyTheCopyGetsTheMipmapsOfTheSound() {
		show(lines("#pragma se input \"heat.frag\" mipmap=linear",
				"uniform sampler2D heat;", MAIN),
				"heat.frag", lines("uniform float time;", MAIN));
		copies.want(true);
		device.calls.clear();
		engine.draw(0);
		int texture = read();
		assertEquals(List.of("mipmap " + texture), device.calls.stream()
				.filter(call -> call.startsWith("mipmap")).toList());
	}

	// The picture itself as an input, and one of a loop with a past.
	@Test
	public void readsTheRunningPictureAndTheLastTurnOfALoop() {
		show(lines("#pragma se input \"main.frag\"",
				"uniform sampler2D all;",
				"#pragma se input \"heat.frag\"",
				"uniform sampler2D heat;", MAIN),
				"heat.frag", lines("#pragma se pass steps=4",
						"#pragma se input self frame=previous",
						"uniform sampler2D before;",
						"uniform float time;", MAIN));
		copies.want(true);
		for (int i = 0; i < 3; ++i) {
			engine.draw(i);
			copies.take(device);
			assertEquals(engine.draws("heat.frag").get(4 * i + 3).target(),
					from(copies.get(0, 0).getId()));
			assertEquals(engine.draws("main.frag").get(i).target(),
					from(copies.get(1, 0).getId()));
		}
	}

	@Test
	public void withoutRoomItReadsBlackAndThePictureDraws() {
		showHeat();
		device.failAt = "allocateTexture2D";
		engine.draw(0);
		assertTrue(copies.isRefused());
		assertTrue(copies.hasArrived(device));
		assertNull(read());
		engine.draw(1);
		assertTrue(device.copies.isEmpty());
		assertEquals(2, engine.draws("main.frag").size());
	}

	@Test
	public void aPassTheSoundReadsLendsItsTextureToNoOther() {
		showHeat();
		var schedule = PassSchedule.of(prepare("main.frag",
				lines("#pragma se sound \"Song.frag\"",
						"#pragma se input \"heat.frag\"",
						"uniform sampler2D heat;", MAIN),
				"Song.frag", READS, "heat.frag", MAIN).plan());
		assertNull(schedule.until(0));
	}
}
