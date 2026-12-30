package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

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
		boolean maps = true;

		@Override
		ByteBuffer mapBuffer(int buffer, int size) {
			return maps ? super.mapBuffer(buffer, size) : null;
		}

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
	// The sound's: it shares nothing with the picture's.
	private final FakeGlDevice heard = new FakeGlDevice();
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
		engine.resize(50, 100);
		copies = engine.runtime.handedOn();
	}

	private void showHeat() {
		show(READS, "heat.frag", lines("uniform float time;", MAIN));
		copies.want(true);
	}

	// What the sound reads of an input's first pixel, null for black.
	private Float read(int pass) {
		copies.take(heard);
		var texture = copies.get(pass, 0);
		return texture != null ? heard.texels.get(texture.getId())[0] * 255
				: null;
	}

	private Float read() {
		return read(engine.runtime.passes().size() - 2);
	}

	// Draws a frame in which every texture holds number, of the 255 that
	// eight bits have.
	private void draw(int frame, float number) {
		for (int id : device.live) {
			var texels = new float[4 * 200 * 200];
			Arrays.fill(texels, number / 255);
			device.texels.put(id, texels);
		}
		engine.draw(frame);
	}

	@Test
	public void aSoundThatReadsNoPassHasNone() {
		show(MAIN);
		assertNull(copies);
	}

	@Test
	public void nothingIsMadeWhileTheSoundIsOff() {
		show(READS, "heat.frag", lines("uniform float time;", MAIN));
		draw(0, 1);
		draw(1, 1);
		assertEquals(0, device.reads);
		// It draws all the same: it may have a past.
		assertEquals(2, engine.draws("heat.frag").size());
	}

	@Test
	public void switchedOffNothingStays() {
		showHeat();
		draw(0, 1);
		draw(1, 1);
		assertNotNull(read());
		assertFalse(heard.live.isEmpty());
		copies.leave(heard);
		draw(2, 1);
		assertTrue(heard.live.isEmpty());
		assertTrue(device.readBuffers.isEmpty());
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
		draw(0, 1);
		draw(1, 2);
		assertFalse(copies.hasArrived(heard));
		assertNull(read());
		device.pass();
		draw(2, 3);
		assertTrue(copies.hasArrived(heard));
		assertEquals(2f, read(), 1e-3f);
	}

	// The oldest is not given up for a newer one, or none would ever come.
	@Test
	public void aGpuFramesBehindStillGetsPicturesThrough() {
		showHeat();
		device.fast = false;
		var seen = new HashSet<Float>();
		var behind = new java.util.ArrayDeque<Set<Long>>();
		for (int i = 0; i < 30; ++i) {
			draw(i, i + 1);
			assertTrue(device.readBuffers.size() <= 3);
			behind.add(new HashSet<>(device.fences));
			if (behind.size() > 5) {
				device.passed.addAll(behind.remove());
			}
			seen.add(read());
		}
		assertTrue("" + seen, seen.size() > 8);
	}

	@Test
	public void aPictureThatStandsIsReadOnce() {
		show(READS, "heat.frag", MAIN);
		copies.want(true);
		for (int i = 0; i < 4; ++i) {
			draw(i, 1);
			read();
		}
		assertEquals(1, device.reads);
		assertFalse(engine.runtime.owes());
		// Restarted, it is another picture.
		engine.runtime.restart();
		assertNull(read());
		draw(5, 2);
		draw(6, 2);
		assertEquals(2f, read(), 1e-3f);
		assertEquals(2, device.reads);
	}

	// A frame of a picture that rests is shown again until the sound has it.
	@Test
	public void aSoundThatComesToAPictureThatStandsGetsItWhenPresented() {
		show(READS, "heat.frag", MAIN);
		draw(0, 1);
		copies.want(true);
		device.fast = false;
		for (int i = 0; i < 3; ++i) {
			present();
			assertTrue(engine.runtime.owes());
			assertNull(read());
		}
		device.pass();
		present();
		assertFalse(engine.runtime.owes());
		assertEquals(1f, read(), 1e-3f);
		assertEquals(1, device.reads);
	}

	private void present() {
		engine.runtime.present(engine.pipeline, 50, 100,
				engine.runtime.shown(null));
	}

	@Test
	public void turnedItKeepsTheOldPictureUntilTheNewOneCame() {
		showHeat();
		draw(0, 1);
		draw(1, 1);
		assertEquals(1f, read(), 1e-3f);
		engine.resize(100, 50);
		assertEquals(1f, read(), 1e-3f);
		draw(2, 2);
		assertEquals(50, width());
		draw(3, 2);
		assertEquals(2f, read(), 1e-3f);
		assertEquals(100, width());
		assertEquals(1, heard.live.size());
	}

	private int width() {
		read();
		return copies.get(engine.runtime.passes().size() - 2, 0).getWidth();
	}

	@Test
	public void aFixedSizeKeepsItsTextureOverATurn() {
		show(READS, "heat.frag", lines("#pragma se pass size=20x1",
				"uniform float time;", MAIN));
		copies.want(true);
		draw(0, 1);
		draw(1, 1);
		assertEquals(20, width());
		var live = Set.copyOf(heard.live);
		engine.resize(100, 50);
		draw(2, 2);
		draw(3, 2);
		assertEquals(2f, read(), 1e-3f);
		assertEquals(live, heard.live);
	}

	// The build goes, its sound is heard until the next is there.
	@Test
	public void theSoundKeepsWhatItHasOfABuildThatWent() {
		showHeat();
		draw(0, 1);
		draw(1, 1);
		draw(2, 1);
		engine.runtime.release();
		assertTrue(device.readBuffers.isEmpty());
		assertTrue(device.fences.isEmpty());
		assertEquals(1f, read(), 1e-3f);
		copies.leave(heard);
		assertTrue(heard.live.isEmpty());
	}

	@Test
	public void aLostContextLeavesNothingToRead() {
		showHeat();
		draw(0, 1);
		draw(1, 1);
		assertNotNull(read());
		int fences = device.fences.size();
		engine.runtime.discard();
		// They went with the context.
		assertEquals(fences, device.fences.size());
		assertNull(read());
	}

	@Test
	public void wholeNumbersStayWholeAndLevelsAreReadEach() {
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
		draw(0, 1);
		draw(1, 1);
		copies.take(heard);
		assertTrue(copies.get(0, 0).isWhole());
		var levels = copies.get(1, 0);
		assertFalse(levels.isWhole());
		assertTrue(levels.hasMipmaps());
		assertEquals(4 * 2 * 2, heard.texels.get(levels.getId() +
				2 * FakeGlDevice.LEVEL).length);
	}

	// One channel is read back as four, and is written as four.
	@Test
	public void aPassOfOneChannelReadsAsItIs() {
		show(READS, "heat.frag", lines("#version 300 es",
				"precision highp float;", "#pragma se pass size=4x4",
				"#pragma se output format=r16f", "out vec4 color;",
				"uniform float time;", MAIN));
		copies.want(true);
		draw(0, .3f);
		draw(1, .3f);
		assertEquals(.3f, read(), 1e-3f);
	}

	@Test
	public void onlyTheSoundMakesTheMipmapsItReads() {
		show(lines("#pragma se input \"heat.frag\" mipmap=linear",
				"uniform sampler2D heat;", MAIN),
				"heat.frag", lines("uniform float time;", MAIN));
		copies.want(true);
		draw(0, 1);
		draw(1, 1);
		read();
		assertTrue(device.calls.stream()
				.noneMatch(call -> call.startsWith("mipmap")));
		assertEquals(1, heard.calls.stream()
				.filter(call -> call.startsWith("mipmap")).count());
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
		for (int i = 0; i < 4; ++i) {
			for (int id : device.live) {
				var texels = new float[4 * 200 * 200];
				Arrays.fill(texels, id / 255f);
				device.texels.put(id, texels);
			}
			engine.draw(i);
			if (i > 0) {
				assertEquals(engine.draws("heat.frag").get(4 * i - 1).target(),
						read(0), 1e-3f);
				assertEquals(engine.draws("main.frag").get(i - 1).target(),
						read(1), 1e-3f);
			}
		}
	}

	@Test
	public void withoutRoomItReadsBlackUntilThereIsSome() {
		showHeat();
		heard.failAt = "allocateTexture2D";
		draw(0, 1);
		draw(1, 1);
		assertNull(read());
		assertTrue(heard.live.isEmpty());
		heard.failAt = null;
		draw(2, 2);
		draw(3, 2);
		assertEquals(2f, read(), 1e-3f);
	}

	// 64 KB is 128x128 of rgba8, or 64x64 of any format of more bits, and
	// nothing beside it.
	@Test
	public void moreThanTheLimitIsAnErrorAtItsLine() {
		for (var size : new String[]{"128x128", "128x129"}) {
			show(READS, "heat.frag", lines("#pragma se pass size=" + size,
					"uniform float time;", MAIN));
			copies.want(true);
			engine.draw(0);
			boolean fits = size.equals("128x128");
			assertEquals(fits, copies.problems().isEmpty());
			assertEquals(fits, engine.runtime.owes());
			assertEquals(fits, device.readBuffers.size() == 1);
			engine.runtime.release();
		}
		var error = copies.problems().get(0);
		assertEquals(ProjectDiagnostic.Severity.ERROR, error.severity());
		assertEquals("Song.frag", error.file().toString());
		assertEquals(1, error.line());
		assertEquals("heat.frag is 65 KB of the 65 KB this sound reads of a " +
				"frame, and it can read 64 KB: read it through a smaller pass",
				error.message());
	}

	// As many bytes as an int has not.
	@Test
	public void aVeryLargePassDoesNotFitEither() {
		device.maxTextureSize = 16384;
		show(READS, "heat.frag", lines("#version 300 es",
				"precision highp float;",
				"#pragma se pass size=16384x16384",
				"#pragma se output format=rgba32f", "out vec4 color;", MAIN));
		assertEquals(1, copies.problems().size());
	}

	// Two that would fit alone: the larger is told. Of half floats four
	// whole floats are read.
	@Test
	public void theLimitIsForAllItReads() {
		var es3 = lines("#version 300 es", "precision highp float;");
		show(lines(es3, "#pragma se input \"small.frag\"",
				"uniform sampler2D small;", "#pragma se input \"large.frag\"",
				"uniform sampler2D large;", "out vec4 color;", MAIN),
				"small.frag", lines(es3, "#pragma se pass size=100x100",
						"out vec4 color;", MAIN),
				"large.frag", lines(es3, "#pragma se pass size=52x60",
						"#pragma se output format=r16f", "out vec4 color;",
						MAIN));
		assertEquals(1, copies.problems().size());
		var error = copies.problems().get(0);
		assertEquals(6, error.line());
		assertEquals("large.frag is 49 KB of the 88 KB this sound reads of a " +
				"frame, and it can read 64 KB: read it through a smaller pass",
				error.message());
	}

	// Others then, with which the sound is built anew.
	@Test
	public void aSizeThatFitsAndNoLongerDoesGivesOthers() {
		showHeat();
		var fitting = copies;
		draw(0, 1);
		draw(1, 1);
		assertEquals(1f, read(), 1e-3f);
		engine.resize(100, 50);
		assertSame(fitting, engine.runtime.handedOn());
		engine.resize(200, 200);
		var large = engine.runtime.handedOn();
		assertNotSame(fitting, large);
		assertFalse(large.problems().isEmpty());
		assertTrue(device.fences.isEmpty());
		// The sound before is heard on, and reads black.
		assertNull(read());
		engine.resize(50, 100);
		copies = engine.runtime.handedOn();
		assertNotSame(large, copies);
		assertTrue(copies.problems().isEmpty());
		copies.want(true);
		draw(2, 2);
		draw(3, 2);
		assertEquals(2f, read(), 1e-3f);
	}

	@Test
	public void tooLargeAtAnotherSizeSaysTheSizeItHasNow() {
		showHeat();
		engine.resize(200, 200);
		var large = engine.runtime.handedOn();
		var said = large.problems();
		engine.resize(400, 400);
		assertNotSame(large, engine.runtime.handedOn());
		assertNotEquals(said, engine.runtime.handedOn().problems());
	}

	// At the frame a picture rests at, no other follows by itself.
	@Test
	public void aFrameThatCouldNotBeMappedIsAskedForAgain() {
		showHeat();
		device.maps = false;
		draw(0, 1);
		present();
		assertNull(read());
		assertTrue(engine.runtime.owes());
		device.maps = true;
		present();
		present();
		assertEquals(1f, read(), 1e-3f);
		assertFalse(engine.runtime.owes());
	}

	// The build after it, with another sound that is never heard.
	private void goOn(String song, String... files) {
		var before = engine.runtime;
		var old = copies;
		show(song, files);
		engine.runtime.handOnAsBefore(before);
		before.release();
		copies = old;
	}

	@Test
	public void theSoundBeforeReadsThePassesOfTheNextBuild() {
		show(lines("#pragma se input \"heat.frag\"", "uniform sampler2D heat;",
				"#pragma se input \"air.frag\"", "uniform sampler2D air;",
				MAIN), "heat.frag", lines("#pragma se pass size=8x8",
				"uniform float time;", MAIN), "air.frag",
				lines("#pragma se pass size=8x8", "uniform float time;", MAIN));
		copies.want(true);
		int heat = passOf("heat.frag");
		int air = passOf("air.frag");
		draw(0, 1);
		draw(1, 1);
		assertEquals(1f, read(heat), 1e-3f);
		// Without the line of heat.frag, which nobody else reads; and air.frag
		// of another size and at another place.
		goOn(lines("#pragma se input \"air.frag\"", "uniform sampler2D air;",
				MAIN), "air.frag", lines("#pragma se pass size=4x4",
				"uniform float time;", MAIN));
		draw(0, 2);
		draw(1, 2);
		assertEquals(2f, read(air), 1e-3f);
		assertNull("it is gone", read(heat));
		// And the one after that, which has both again.
		goOn(READS, "heat.frag", lines("#pragma se pass size=8x8",
				"uniform float time;", MAIN));
		draw(0, 3);
		draw(1, 3);
		assertEquals(3f, read(heat), 1e-3f);
		assertNull("it is gone", read(air));
		// Of another format it is another.
		goOn(READS, "heat.frag", lines(
				"#pragma se pass size=8x8",
				"#pragma se output format=rgba16f",
				"uniform float time;", MAIN));
		draw(0, 4);
		draw(1, 4);
		assertNull(read(heat));
	}

	// The pass is there, and one output of it goes on.
	@Test
	public void anOutputTheNextBuildDoesNotReadIsBlackToTheSoundBefore() {
		var two = lines("#version 300 es", "precision highp float;",
				"#pragma se pass size=8x8", "uniform float time;",
				"layout(location=0) out vec4 one;",
				"layout(location=1) out vec4 other;", MAIN);
		var both = lines("#version 300 es", "precision highp float;",
				"#pragma se input \"heat.frag\" output=one",
				"uniform sampler2D heat;",
				"#pragma se input \"heat.frag\" output=other",
				"uniform sampler2D more;", "out vec4 color;", MAIN);
		show(both, "heat.frag", two);
		copies.want(true);
		int heat = passOf("heat.frag");
		draw(0, 1);
		draw(1, 1);
		assertEquals(1f, read(heat), 1e-3f);
		assertNotNull(copies.get(heat, 1));
		goOn(lines("#version 300 es", "precision highp float;",
				"#pragma se input \"heat.frag\" output=one",
				"uniform sampler2D heat;", "out vec4 color;", MAIN),
				"heat.frag", two);
		draw(0, 2);
		draw(1, 2);
		assertEquals(2f, read(heat), 1e-3f);
		assertNull(copies.get(heat, 1));
	}

	@Test
	public void eachSizeTooLargeLeavesNothingBehind()
			throws ReflectiveOperationException {
		showHeat();
		var field = PlanRuntime.class.getDeclaredField("readers");
		field.setAccessible(true);
		for (int i = 0; i < 20; ++i) {
			engine.resize(200 + 8 * i, 200);
			// As the sound does, where it cannot be built.
			engine.runtime.handedOn().leave(heard);
		}
		// That of the sound before, and at most the last two.
		assertTrue(((List<?>) field.get(engine.runtime)).size() <= 3);
		engine.resize(50, 100);
		draw(0, 1);
		draw(1, 1);
		assertEquals(1f, read(), 1e-3f);
	}

	private int passOf(String file) {
		for (int i = 0; ; ++i) {
			if (engine.runtime.fileOf(i).toString().equals(file)) {
				return i;
			}
		}
	}

	// The running pass is not drawn past its texture then.
	@Test
	public void theSoundBeforeReadsTheScreensPassOfTheNextBuild() {
		show(lines("#pragma se input \"main.frag\"",
				"uniform sampler2D main_;", MAIN));
		copies.want(true);
		int main = passOf("main.frag");
		draw(0, 1);
		draw(1, 1);
		assertEquals(1f, read(main), 1e-3f);
		goOn(MAIN);
		draw(0, 2);
		draw(1, 2);
		assertEquals(2f, read(main), 1e-3f);
		copies.leave(heard);
		int before = device.reads;
		draw(2, 2);
		assertEquals(before, device.reads);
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
