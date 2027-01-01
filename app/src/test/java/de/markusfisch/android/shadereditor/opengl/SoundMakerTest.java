package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;

import android.content.Context;
import android.hardware.SensorEventListener;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;
import androidx.lifecycle.LifecycleOwner;

import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntPredicate;

import de.markusfisch.android.shadereditor.hardware.MicInputListener;
import de.markusfisch.android.shadereditor.hardware.SensorRegistry;
import de.markusfisch.android.shadereditor.hardware.SoundPlayer;
import de.markusfisch.android.shadereditor.hardware.SoundPlayer.Loss;
import de.markusfisch.android.shadereditor.project.BuiltinNames;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.tuning.ControlValues;

// The whole way from a plan to the loudspeaker, with a GL device and a
// loudspeaker that take the next block when the test says so: no test
// waits for a time.
public class SoundMakerTest {
	private static final int BLOCK = SoundPlayer.BLOCK;
	private static final String MAIN = "void main() {}";
	// A sound that reads the block before; what else it reads keeps its
	// blocks from being made ahead.
	private static final String PAST = "uniform sampler2D backbuffer; " +
			"uniform vec2 touch; uniform float time, reads;";
	// Of the first day of 2027, in UTC.
	private static final long NOON = 1798804800000L;
	private static final String ES3 = "GL_EXT_color_buffer_half_float";

	private static final class Host implements EngineHost, SoundPlayer.Opener,
			SoundPlayer.Speaker {
		final List<short[]> written = Collections.synchronizedList(
				new ArrayList<>());
		final Semaphore began = new Semaphore(0);
		final Semaphore take = new Semaphore(0);
		// A permit for each write, which needs one of take: of every write, as
		// the last of a sound before may take what was let go for another.
		final Semaphore stands = new Semaphore(0);
		// One for each of those and for each draw: a test looks again.
		final Semaphore moved = new Semaphore(0);
		final Semaphore closed = new Semaphore(0);
		final AtomicInteger opened = new AtomicInteger();
		final AtomicInteger microphones = new AtomicInteger();
		// The sensors registered now, of every kind.
		final Map<SensorEventListener, Integer> sensors =
				new ConcurrentHashMap<>();
		// How often one was registered; a permit for each that began and
		// for each that ended.
		final AtomicInteger registered = new AtomicInteger();
		final Semaphore registrations = new Semaphore(0);
		final Semaphore unregistered = new Semaphore(0);
		volatile Consumer<Loss> lost;

		@NonNull
		@Override
		public SensorRegistry sensors() {
			return new SensorRegistry() {
				@Override
				public boolean register(@NonNull SensorEventListener listener,
						int sensorType, int period) {
					sensors.put(listener, sensorType);
					registered.incrementAndGet();
					registrations.release();
					return true;
				}

				@Override
				public void unregister(@NonNull SensorEventListener listener) {
					sensors.remove(listener);
					unregistered.release();
				}
			};
		}

		@NonNull
		@Override
		public SoundPlayer.Opener speaker() {
			return this;
		}

		@NonNull
		@Override
		public WallClock wallClock() {
			return () -> NOON;
		}

		@Override
		public int soundRate() {
			return rate();
		}

		@Override
		public int rate() {
			return 48000;
		}

		@NonNull
		@Override
		public SoundPlayer.Speaker open(@NonNull Consumer<Loss> lost) {
			this.lost = lost;
			opened.incrementAndGet();
			return this;
		}

		@Override
		public int buffer() {
			return 0;
		}

		@Override
		public boolean write(@NonNull short[] pairs) {
			written.add(pairs.clone());
			began.release();
			stands.release();
			moved.release();
			take.acquireUninterruptibly();
			return true;
		}

		@Override
		public long played() {
			return 0;
		}

		@Override
		public void close() {
			closed.release();
		}

		@NonNull
		@Override
		public Context context() {
			throw new UnsupportedOperationException();
		}

		@Override
		public boolean onPermissionNeeded(@NonNull String permission,
				@NonNull Runnable granted, @NonNull Runnable denied) {
			throw new AssertionError(permission);
		}

		@Override
		public boolean onNotificationAccessNeeded() {
			return false;
		}

		@Nullable
		@Override
		public LifecycleOwner cameraOwner() {
			return null;
		}

		@NonNull
		@Override
		public MicInputListener.Opener playback() {
			return microphone();
		}

		// Counts what would open it.
		@NonNull
		@Override
		public MicInputListener.Opener microphone() {
			return new MicInputListener.Opener() {
				@Override
				public boolean allowed() {
					return true;
				}

				@Nullable
				@Override
				public MicInputListener.Recorder open() {
					microphones.incrementAndGet();
					return null;
				}

				@Override
				public int rate() {
					return 48000;
				}

				@Override
				public int window() {
					return 1792;
				}
			};
		}
	}

	// Every draw is told, so a test waits for the block it is about.
	private final class Device extends FakeGlDevice {
		final List<Draw> blocks = Collections.synchronizedList(
				new ArrayList<>());
		final Semaphore read = new Semaphore(0);
		// The first sample of the block that a texture holds.
		private final Map<Integer, Integer> holds = new HashMap<>();
		// The first sample of each block that read another than the one
		// before it.
		final List<Integer> lost = Collections.synchronizedList(
				new ArrayList<>());

		@Override
		void clear(int mask) {
			super.clear(mask);
			holds.remove(target());
		}

		volatile boolean breaks;
		// What the last block read as heat. Noted as it is drawn: the next
		// build deletes the program, and nobody can ask it any more.
		volatile int heat = EMPTY;

		@Nullable
		@Override
		String readFloats(int width, int height,
				@NonNull java.nio.Buffer buffer) {
			var message = super.readFloats(width, height, buffer);
			var draw = draws.get(draws.size() - 1);
			int sample = (int) draw.uniforms().get("soundPosition")[0];
			if (sample != 0 && programs.get(draw.program())
					.getTextureUnit("backbuffer") > -1 &&
					!Integer.valueOf(sample - BLOCK).equals(holds.get(
							draw.units().get(programs.get(draw.program())
									.getTextureUnit("backbuffer"))))) {
				lost.add(sample);
			}
			holds.put(draw.target(), sample);
			int unit = programs.get(draw.program()).getTextureUnit("heat");
			heat = unit > -1 ? draw.units().get(unit) : EMPTY;
			blocks.add(draw);
			read.release();
			host.moved.release();
			return breaks ? "GL error" : message;
		}

		int sample(int block) {
			return (int) blocks.get(block).uniforms().get("soundPosition")[0];
		}
	}

	private final Host host = new Host();
	private final Device device = new Device();
	private final EngineInputs inputs = new EngineInputs();
	private final Semaphore told = new Semaphore(0);
	private final Semaphore opened = new Semaphore(0);
	private final Semaphore silenced = new Semaphore(0);
	private volatile Loss why;
	private final Semaphore contextClosed = new Semaphore(0);
	private final AtomicInteger contexts = new AtomicInteger();
	private int version = 3;
	// What happens while the sound is not built yet, on its thread.
	private Runnable opening = () -> {
	};
	private final EngineSound sound = new EngineSound(host, inputs, () -> {
		contexts.incrementAndGet();
		return new SoundContext() {
			@NonNull
			@Override
			public GlDevice device() {
				return device;
			}

			@Override
			public int open() {
				opening.run();
				return version;
			}

			@Override
			public void close() {
				contextClosed.release();
			}
		};
	}, this::tell, why -> {
		this.why = why;
		silenced.release();
	});

	// One for each time either is told.
	private final Semaphore news = new Semaphore(0);

	// That it opened is told apart from what is wrong. Not beside an engine
	// that draws: it asks takeKnown() too, and only one of them is told.
	private void tell() {
		(sound.takeKnown() ? opened : told).release();
		news.release();
	}

	public SoundMakerTest() {
		device.extensions = ES3;
		inputs.resize(100, 200);
	}

	@After
	public void end() {
		sound.end();
		host.take.release(1000000);
	}

	private static PlanShader shader(String... song) {
		return shaderOf(lines("uniform int soundPosition;",
				String.join("\n", song), MAIN));
	}

	private static PlanShader shaderOf(String song) {
		return new PlanShader(prepare("main.frag", lines("",
				"#pragma se sound \"Song.frag\"", MAIN),
				"Song.frag", song), 1f, "fix");
	}

	private void show(String... song) {
		sound.show(shader(song), true, null);
	}

	// The blocks up to this one are drawn. Until then the loudspeaker takes
	// what it is given, however much that is: not each write makes room for
	// a block. A gap, a jump and the end of a sound before are written too,
	// and one made ahead is made on only when half of it is written.
	private void until(int blocks) {
		while (device.blocks.size() < blocks) {
			if (host.stands.tryAcquire()) {
				host.take.release();
			} else {
				host.moved.acquireUninterruptibly();
			}
		}
	}

	// Lets the loudspeaker take the block it stands at.
	private void takeOne() {
		host.stands.acquireUninterruptibly();
		host.take.release();
	}

	// Two blocks are made before they are due, and no more. Counted while
	// the writer stands in a write: else it may hold a block that it has
	// not written yet.
	private void assertTwoAhead() {
		host.stands.acquireUninterruptibly();
		assertTrue(device.blocks.size() <= host.written.size() + 2);
		host.stands.release();
	}

	// On or off, a film has a track for it.
	@Test
	public void aTapGetsTheSound() {
		assertEquals(0, sound.tapRate());
		tap();
		show();
		assertEquals(48000, sound.tapRate());
		sound.setAudible(true);
		untilTapped(() -> {
		});
		assertEquals(48000, sound.tapRate());
	}

	@Test
	public void aShaderWithoutASoundMakesNothingForIt() {
		// Every call on the host throws or counts.
		sound.setAudible(true);
		sound.show(new PlanShader(prepare("main.frag", MAIN), 1f, "fix"),
				false, null);
		sound.setPaused(true);
		sound.restart();
		sound.applyTuning();
		assertEquals(0, sound.heard(Playback.Draw.FRAME, 1));
		assertFalse(sound.hearsTouch());
		assertFalse(sound.takeFresh());
		assertTrue(sound.problems().isEmpty());
		assertEquals(0, contexts.get());
		assertEquals(0, host.opened.get());
		assertTrue(device.calls.isEmpty());
	}

	@Test
	public void silentItIsBuiltButNothingIsDrawnOrOpened() {
		show("uniform float nothingProvidesThis;");
		// The warning of the build comes although it is silent.
		told.acquireUninterruptibly();
		assertTrue(sound.takeFresh());
		assertEquals(path("Song.frag"), sound.problems().get(0).file());
		sound.end();
		contextClosed.acquireUninterruptibly();
		assertEquals(0, host.opened.get());
		assertTrue(device.blocks.isEmpty());
		assertTrue(device.live.isEmpty());
	}

	@Test
	public void drawsBlocksOf256FromItsSample() {
		device.floats = draw -> new float[]{.1f, -.1f, 9, 9};
		show("uniform float time, timeDelta; uniform vec2 resolution;",
				"uniform vec2 touch;");
		sound.setAudible(true);
		until(3);
		for (int i = 0; i < 3; ++i) {
			var uniforms = device.blocks.get(i).uniforms();
			assertEquals(i * BLOCK, device.sample(i));
			assertEquals(256f, uniforms.get("resolution")[0], 0);
			assertEquals(1f, uniforms.get("resolution")[1], 0);
		}
		// It reads a touch.
		assertTwoAhead();
	}

	@Test
	public void aTouchIsReadAtEveryBlock() {
		show("uniform vec2 touch;");
		sound.setAudible(true);
		until(1);
		inputs.post(new Touch(Touch.DOWN,
				new float[]{50, 100, 1}, 1));
		// Those under way may not have it yet.
		until(6);
		assertTrue(sound.hearsTouch());
		// In the pixels of the block: the middle of 256 samples.
		assertEquals(128f, device.blocks.get(5).uniforms().get("touch")[0],
				0f);
		// The picture has not missed that it began.
		assertTrue(inputs.capture(0, 3).touchBegan);
		assertFalse(inputs.capture(1, 3).touchBegan);
	}

	@Test
	public void aSoundHearsTheHourThatIsTried() {
		sound.tryOut(Tried.of(null, 5 * 3600000L, false));
		// A touch keeps it from being made ahead.
		show("uniform vec3 daytime;", "uniform vec2 touch;");
		sound.setAudible(true);
		until(1);
		float now = host.wallClock().date(NOON).hour();
		assertEquals((now + 5) % 24, device.blocks.get(0).uniforms().get("daytime")[0],
				0f);
		sound.tryOut(Tried.NONE);
		// Those under way may not have it yet.
		until(6);
		assertEquals(now, device.blocks.get(5).uniforms().get("daytime")[0],
				0f);
	}

	@Test
	public void whatReadsNothingThatChangesIsMadeASecondAhead() {
		show("uniform float time;");
		sound.setAudible(true);
		// Not one block was taken from the loudspeaker.
		device.read.acquireUninterruptibly(48000 / BLOCK);
		assertTrue(host.written.size() <= 1);
		for (int i = 0; i < 48000 / BLOCK; ++i) {
			assertEquals(i * BLOCK, device.sample(i));
		}
	}

	@Test
	public void theBlockBeforeIsReadAndNotMadeAhead() {
		show("uniform sampler2D backbuffer;");
		sound.setAudible(true);
		until(4);
		assertTwoAhead();
		int unit = device.programs.get(device.blocks.get(0).program())
				.getTextureUnit("backbuffer");
		for (int i = 1; i < 4; ++i) {
			assertEquals(device.blocks.get(i - 1).target(),
					(int) device.blocks.get(i).units().get(unit));
		}
	}

	// A new build draws the block the old one drew, from the same block
	// before, and goes on from there: one fades into the other.
	@Test
	public void aNewBuildGoesOnFromTheSampleAndFadesIn() {
		device.floats = draw -> draw.uniforms().containsKey("b")
				? new float[]{.2f, .2f, 0, 0}
				: new float[]{-.2f, -.2f, 0, 0};
		show("uniform sampler2D backbuffer; uniform float a; uniform vec2 touch;");
		sound.setAudible(true);
		until(20);
		int old = device.blocks.get(0).program();
		// Asked now: the swap deletes the program.
		int unit = device.programs.get(old).getTextureUnit("backbuffer");
		show("uniform sampler2D backbuffer; uniform float b; uniform vec2 touch;");
		int at = device.blocks.size();
		while (device.blocks.get(device.blocks.size() - 1).program() == old) {
			until(++at);
		}
		int first = device.blocks.size() - 1;
		while (device.blocks.get(first - 1).program() != old) {
			--first;
		}
		until(first + 3);
		assertEquals(device.sample(first - 1), device.sample(first));
		assertEquals(device.sample(first) + BLOCK, device.sample(first + 1));
		var was = device.blocks.get(first - 1);
		var now = device.blocks.get(first);
		assertEquals(was.target(), now.target());
		int newUnit = device.programs.get(now.program())
				.getTextureUnit("backbuffer");
		assertEquals(was.units().get(unit), now.units().get(newUnit));
	}

	@Test
	public void anUnusedOutputKeepsTheBlockBefore() {
		String song = lines("#version 300 es", "uniform int soundPosition;",
				PAST, "layout(location = 0) out vec4 color;");
		sound.show(shaderOf(song + MAIN), true, null);
		sound.setAudible(true);
		until(5);
		int last = device.blocks.size() - 1;
		sound.show(shaderOf(song + lines(
				"layout(location = 1) out vec4 unused;", MAIN)), true, null);
		int first = untilAnotherProgram(last);
		assertNotEquals(0, device.sample(first));
		until(first + 4);
		assertEquals(List.of(), device.lost);
	}

	// The first pictures are drawn while the sound is still built.
	@Test
	public void aSoundWithAPastBeginsAtItsFirstSampleHoweverLate() {
		opening = () -> sound.heard(Playback.Draw.FRAME, .25f);
		sound.setAudible(true);
		show(PAST);
		until(5);
		assertEquals(0, device.sample(0));
		assertEquals(4 * BLOCK, device.sample(4));
		assertEquals(List.of(), device.lost);
	}

	@Test
	public void anEditBeforeTheFirstBlockLosesNoPast() {
		opening = () -> {
			sound.heard(Playback.Draw.FRAME, .25f);
			show(PAST, "uniform float b;");
		};
		sound.setAudible(true);
		show(PAST);
		until(5);
		assertEquals(0, device.sample(0));
		assertEquals(List.of(), device.lost);
	}

	// Silent, the picture's time went on, and no block was made of it.
	@Test
	public void aSoundWithAPastBeginsAnewAfterItWasNotMade() {
		show(PAST);
		sound.setAudible(true);
		until(5);
		silentForASecond();
		int last = device.blocks.size() - 1;
		sound.setAudible(true);
		int first = firstSinceSilence(last);
		assertEquals(0, device.sample(first));
		until(first + 4);
		assertEquals(List.of(), device.lost);
	}

	// One without a past is the same at any sample.
	@Test
	public void aSoundWithoutAPastGoesOnWithThePicture() {
		show("uniform vec2 touch;");
		sound.setAudible(true);
		until(5);
		silentForASecond();
		int last = device.blocks.size() - 1;
		sound.setAudible(true);
		assertTrue(device.sample(firstSinceSilence(last)) > 48000);
	}

	// Made a second ahead, what waits is made again with the new value.
	@Test
	public void aControlOfTheSoundReachesTheBlocksNotHeardYet() {
		var author = shader("#pragma se control min=0 max=1",
				"const float LOUD = 0.5;",
				"float loud() { return LOUD; }").preparation();
		var open = ControlValues.prepare(author, path("main.frag"), Map.of(),
				true, BuiltinNames.ALL);
		var key = new Control.Key(path("Song.frag"), "LOUD");
		String name = open.build().uniforms().get(key).tuning().name();
		sound.show(new PlanShader(open.preparation(), 1f, "fix",
				open.build().tunings(), null), true, null);
		sound.setAudible(true);
		device.read.acquireUninterruptibly(48000 / BLOCK);
		assertEquals(.5f, device.blocks.get(0).uniforms().get(name)[0], 0f);
		int made = device.blocks.size();
		assertTrue(open.build().set(key, new double[]{.25}));
		sound.applyTuning();
		int at = made;
		device.read.drainPermits();
		while (at >= device.blocks.size() || device.blocks.get(at).uniforms()
				.get(name)[0] != .25f) {
			if (at < device.blocks.size()) {
				++at;
			} else {
				device.read.acquireUninterruptibly();
			}
		}
		assertTrue(device.sample(at) < made * BLOCK);
	}

	// A turned control fades in over one block, as a new build does: that
	// block is drawn with both values.
	@Test
	public void aTurnedControlOfASoundMadeAheadMakesNoStep() {
		int at = turned("uniform float time;");
		assertEquals(device.sample(at), device.sample(at - 1));
		int block = device.sample(at) / BLOCK;
		host.take.release(block + 10);
		assertNoStepUpTo(block);
	}

	@Test
	public void aTurnedControlOfASoundWithAPastDrawsOneBlockWithBoth() {
		int at = turned("#pragma se input self frame=previous",
				"uniform sampler2D before;");
		assertEquals(device.sample(at), device.sample(at - 1));
	}

	// The loudspeaker takes nothing between the turns, so the second would
	// make the block anew in which the first fades in.
	@Test
	public void twoTurnsRightAfterEachOtherMakeNoStep() {
		String name = hear("uniform float time;");
		device.read.acquireUninterruptibly(48000 / BLOCK);
		turn.accept(.25);
		int first = drawnWith(name, .25f, 0);
		int block = device.sample(first) / BLOCK;
		// The one after it, too.
		drawnWith(name, .25f, first + 1);
		turn.accept(0.);
		drawnWith(name, 0f, first + 2);
		host.take.release(block + 10);
		assertNoStepUpTo(block + 2);
	}

	// The first draw from the one at on that has value. How many there are
	// is asked once a turn: one that arrives between two askings would be
	// passed over unseen.
	private int drawnWith(String name, float value, int at) {
		while (true) {
			if (at >= device.blocks.size()) {
				device.read.acquireUninterruptibly();
			} else if (device.blocks.get(at).uniforms().get(name)[0] == value) {
				return at;
			} else {
				++at;
			}
		}
	}

	// Turns a control of a heard sound that reads what reads declares;
	// returns the first draw with the new value.
	private int turned(String... reads) {
		String name = hear(reads);
		until(10);
		int at = device.blocks.size();
		turn.accept(.25);
		until(at + 1);
		while (device.blocks.get(at).uniforms().get(name)[0] != .25f) {
			until(++at + 1);
		}
		return at;
	}

	// Lets a sound out that reads what reads declares and is as loud as its
	// control, which turn sets; returns the uniform of that.
	private String hear(String... reads) {
		var song = new ArrayList<>(List.of(reads));
		song.add("#pragma se control min=0 max=1");
		song.add("const float LOUD = 0.5;");
		song.add("float loud() { return LOUD; }");
		var author = shader(song.toArray(new String[0])).preparation();
		var open = ControlValues.prepare(author, path("main.frag"), Map.of(),
				true, BuiltinNames.ALL);
		var key = new Control.Key(path("Song.frag"), "LOUD");
		String name = open.build().uniforms().get(key).tuning().name();
		device.floats = draw -> {
			float loud = draw.uniforms().get(name)[0];
			return new float[]{loud, loud, 0, 0};
		};
		sound.show(new PlanShader(open.preparation(), 1f, "fix",
				open.build().tunings(), null), true, null);
		sound.setAudible(true);
		turn = value -> {
			assertTrue(open.build().set(key, new double[]{value}));
			sound.applyTuning();
		};
		return name;
	}

	// Sets the control of what hear() lets out.
	private Consumer<Double> turn;

	private void assertNoStepUpTo(int block) {
		host.began.acquireUninterruptibly(block + 3);
		int most = 0;
		for (int b = 0; b < block + 3; ++b) {
			for (int i = 0; i < 2 * BLOCK; i += 2) {
				int before = i > 0 ? host.written.get(b)[i - 2]
						: b > 0 ? host.written.get(b - 1)[2 * BLOCK - 2] : 0;
				most = Math.max(most, Math.abs(
						host.written.get(b)[i] - before));
			}
		}
		assertTrue("step of " + most + " of 32767", most < 1000);
	}

	// A sound made a second ahead is edited while it is heard: what was
	// ahead is made again, and the old and the new one fade at one block.
	private int editedAhead() {
		device.floats = draw -> draw.uniforms().containsKey("timeDelta")
				? new float[]{.2f, .2f, 0, 0}
				: new float[]{-.2f, -.2f, 0, 0};
		show("uniform float time;");
		sound.setAudible(true);
		device.read.acquireUninterruptibly(48000 / BLOCK);
		int last = device.blocks.size() - 1;
		show("uniform float time; uniform float timeDelta;",
				"uniform float nothingProvidesThis;");
		// Built, and what was ahead is thrown away.
		told.acquireUninterruptibly();
		return untilAnotherProgram(last);
	}

	@Test
	public void anEditOfASoundMadeAheadDrawsOneBlockWithBoth() {
		int first = editedAhead();
		assertEquals(device.sample(first), device.sample(first - 1));
	}

	@Test
	public void anEditOfASoundMadeAheadMakesNoStep() {
		int block = device.sample(editedAhead()) / BLOCK;
		host.take.release(block + 10);
		assertNoStepUpTo(block);
	}

	private void silentForASecond() {
		sound.setAudible(false);
		host.take.release(100);
		host.closed.acquireUninterruptibly();
		host.take.drainPermits();
		sound.heard(Playback.Draw.FRAME, 1);
	}

	// An edit that begins to read the block before has none to go on from;
	// one that stops to read it needs none.
	@Test
	public void anEditThatBeginsToReadThePastBeginsAnew() {
		show("uniform vec2 touch;");
		sound.setAudible(true);
		until(5);
		int last = device.blocks.size() - 1;
		show(PAST);
		int first = untilAnotherProgram(last);
		assertEquals(0, device.sample(first));
		until(first + 5);
		assertEquals(List.of(), device.lost);
		last = device.blocks.size() - 1;
		show("uniform vec2 touch;");
		assertNotEquals(0, device.sample(untilAnotherProgram(last)));
	}

	// The first block of a program that did not draw block last.
	// What waits takes over after the silence, and it reads no past: it
	// goes on with the picture, though the one before read its own.
	@Test
	public void anEditWhileSilentThatDropsThePastGoesOnWithThePicture() {
		show(PAST);
		sound.setAudible(true);
		until(5);
		silentForASecond();
		int last = device.blocks.size() - 1;
		int heard = told.availablePermits();
		show("uniform vec2 touch; uniform float nothingProvidesThis;");
		told.acquireUninterruptibly(heard + 1);
		sound.setAudible(true);
		int first = untilAnotherProgram(last);
		assertTrue("began at " + device.sample(first),
				device.sample(first) > 40000);
	}

	private int untilAnotherProgram(int last) {
		int old = device.blocks.get(last).program();
		int at = last;
		while (device.blocks.get(at).program() == old) {
			until(++at + 1);
		}
		return at;
	}

	// The first block made since a silence, drawn after last. One may still
	// have been in the making when the sound fell silent, no more than one:
	// it follows the one before it.
	private int firstSinceSilence(int last) {
		until(last + 3);
		return device.sample(last + 1) == device.sample(last) + BLOCK
				? last + 2 : last + 1;
	}

	@Test
	public void anotherSoundBeginsAtItsFirstSample() {
		show("uniform vec2 touch;");
		sound.setAudible(true);
		until(5);
		int old = device.blocks.get(0).program();
		sound.show(new PlanShader(prepare("main.frag",
				lines("#pragma se sound \"Other.frag\"", MAIN),
				"Other.frag", lines("uniform int soundPosition;",
						"uniform vec2 touch;", MAIN)), 1f, "fix"), true, null);
		int at = 5;
		while (device.blocks.get(device.blocks.size() - 1).program() == old) {
			until(++at);
		}
		int first = device.blocks.size() - 1;
		while (device.blocks.get(first - 1).program() != old) {
			--first;
		}
		assertEquals(0, device.sample(first));
	}

	@Test
	public void restartBeginsAtSample0WithoutTheBlockBefore() {
		show("uniform sampler2D backbuffer; uniform vec2 touch;");
		sound.setAudible(true);
		until(5);
		sound.restart();
		// Only a block under way may still be one of those before. Each is
		// looked at: made on, sample 0 is soon not the last one any more.
		int latest = device.blocks.size() + 1;
		int at = 5;
		until(at + 1);
		while (device.sample(at) != 0) {
			assertTrue("no block began at sample 0", at < latest);
			until(++at + 1);
		}
	}

	@Test
	public void aSoundThatDoesNotCompileIsAnErrorInItsFile() {
		device.fail("createProgram", 1);
		show("");
		sound.setAudible(true);
		told.acquireUninterruptibly();
		assertTrue(sound.takeFresh());
		assertFalse(sound.takeFresh());
		var error = sound.problems().get(0);
		assertEquals(ProjectDiagnostic.Severity.ERROR, error.severity());
		assertEquals(path("Song.frag"), error.file());
		assertEquals(0, host.opened.get());
	}

	// What GL reads decides, a name behind a #define too: the loudspeaker
	// would feed the microphone.
	@Test
	public void aSoundThatReadsTheMicrophoneIsRefusedAndOpensNone() {
		show("#define AMP micAmplitude", "uniform float AMP;",
				"uniform float nothingProvidesThis;",
				"float a() { return AMP; }");
		sound.setAudible(true);
		told.acquireUninterruptibly();
		var error = sound.problems().get(0);
		assertEquals(ProjectDiagnostic.Severity.ERROR, error.severity());
		assertTrue(error.message(), error.message().contains("micAmplitude"));
		assertEquals(path("Song.frag"), error.file());
		assertEquals(0, host.opened.get());
	}

	// A wallpaper that stands still from the start, as in battery saver:
	// what its sound reads rests with it, and wakes with it.
	@Test
	public void theSoundsSensorsRestWhileThePictureStands() {
		sound.rest(true, false);
		sound.setRead(true);
		show("uniform vec3 gyroscope;");
		device.read.acquireUninterruptibly();
		assertTrue(host.sensors.toString(), host.sensors.isEmpty());
		int before = host.registered.get();
		sound.rest(false, false);
		host.registrations.acquireUninterruptibly(before + 1);
		assertEquals(1, host.sensors.size());
	}

	// The declaration in #if 0 is not the one GL reads: the refusal is
	// said in the file, not on that line.
	@Test
	public void aRefusalIsNotOnADeclarationThatIsNotCompiled() {
		show("#if 0", "uniform float micAmplitude;", "#endif",
				"#define AMP micAmplitude", "uniform float AMP;",
				"uniform float nothingProvidesThis;",
				"float a() { return AMP; }");
		sound.setAudible(true);
		told.acquireUninterruptibly();
		var error = sound.problems().get(0);
		assertTrue(error.message(), error.message().contains("micAmplitude"));
		assertEquals(path("Song.frag"), error.file());
		assertEquals(0, error.line());
	}

	// Unheard, a sound holds no sensor, not even one that is not of
	// motion, such as the light.
	@Test
	public void anUnheardSoundHoldsNoSensor() {
		show("uniform float light;", "uniform float nothingProvidesThis;");
		told.acquireUninterruptibly();
		assertTrue(host.sensors.toString(), host.sensors.isEmpty());
	}

	// Heard or read by a pass: out of sight it holds no sensor and is
	// silent; back, what a pass reads is made again.
	@Test
	public void outOfSightItHoldsNoSensorAndIsSilent() {
		show("uniform float light;");
		sound.setRead(true);
		sound.setAudible(true);
		until(5);
		int before = host.registered.get();
		sound.setHidden(true);
		host.unregistered.acquireUninterruptibly();
		assertTrue(host.sensors.toString(), host.sensors.isEmpty());
		// Nor does a new build ask for one.
		sound.setRead(true);
		assertTrue(host.sensors.toString(), host.sensors.isEmpty());
		host.registrations.drainPermits();
		host.take.release(100);
		sound.setHidden(false);
		host.registrations.acquireUninterruptibly();
		assertEquals(before + 1, host.registered.get());
		// Nothing took the sound: a Loss would end it over a turn.
		assertEquals(0, silenced.availablePermits());
	}

	// It fades out with what was made: nothing is drawn after its sensor
	// is gone, so none is registered again.
	@Test
	public void aSoundThatIsSilencedTakesNoSensorAgain() {
		show("uniform float light;");
		sound.setAudible(true);
		until(5);
		assertEquals(1, host.sensors.size());
		sound.setAudible(false);
		host.unregistered.acquireUninterruptibly();
		int made = device.blocks.size();
		host.take.release(100);
		host.closed.acquireUninterruptibly();
		sound.end();
		contextClosed.acquireUninterruptibly();
		assertEquals(made, device.blocks.size());
		assertEquals(1, host.registered.get());
	}

	// A sequence may begin with what the first block reads.
	@Test
	public void theFirstBlockReadsTheDate() {
		show("uniform vec4 date;");
		sound.setAudible(true);
		until(1);
		float year = device.blocks.get(0).uniforms().get("date")[0];
		assertTrue("year " + year, year > 2000f);
	}

	// An edit that leaves what the sound reads keeps its sensor, and with
	// it the turn since it began.
	@Test
	public void aNewBuildKeepsTheSensorsOfTheOneBefore() {
		show("uniform vec3 gyroscope;");
		sound.setAudible(true);
		until(5);
		int old = device.blocks.get(0).program();
		show("uniform vec3 gyroscope;", "// Another text, so another program.");
		int at = device.blocks.size();
		while (device.blocks.get(device.blocks.size() - 1).program() == old) {
			until(++at);
		}
		assertEquals(1, host.registered.get());
		assertEquals(0, host.unregistered.availablePermits());
	}

	// GL reads the declaration after the #if 0, whose name is on a line
	// apart.
	@Test
	public void aRefusalIsAtTheDeclarationGlReadsAlsoAcrossLines() {
		show("uniform float", "#if 0", "micAmplitude;", "#else", "spare;",
				"#endif", "uniform float micAmplitude;",
				"uniform float nothingProvidesThis;");
		sound.setAudible(true);
		told.acquireUninterruptibly();
		var error = sound.problems().get(0);
		assertTrue(error.message(), error.message().contains("micAmplitude"));
		assertEquals(path("Song.frag"), error.file());
		assertEquals(8, error.line());
	}

	// One that does not compile is none: the bar would offer nothing.
	@Test
	public void saysWhetherThereIsASoundOnceItIsBuilt() {
		assertEquals(false, sound.runs());
		var opens = new Semaphore(0);
		opening = opens::acquireUninterruptibly;
		device.fail("createProgram", 1);
		show("broken");
		assertNull(sound.runs());
		opens.release();
		opened.acquireUninterruptibly();
		assertEquals(false, sound.runs());
		assertFalse(sound.takeKnown());
		show("");
		opened.acquireUninterruptibly();
		assertEquals(true, sound.runs());
		// An edit that breaks leaves the old one, which is heard on.
		told.drainPermits();
		device.fail("createProgram", 1);
		show("broken again");
		told.acquireUninterruptibly();
		assertEquals(true, sound.runs());
		sound.show(new PlanShader(prepare("main.frag", MAIN), 1f, "fix"),
				true, null);
		assertEquals(false, sound.runs());
	}

	// To listen is no sound of its own.
	@Test
	public void aPictureThatOnlyListensHasNone() {
		for (String reads : new String[]{"uniform float micAmplitude;",
				"#pragma se input microphoneSamples filter=nearest\nuniform sampler2D heard;",
				"#pragma se input playbackSamples filter=nearest\nuniform sampler2D heard;"}) {
			sound.show(new PlanShader(prepare("main.frag",
					lines(reads, MAIN)), 1f, "fix"), false, null);
			assertEquals(false, sound.runs());
		}
		assertEquals(0, contexts.get());
	}

	@Test
	public void ofAnotherPictureItIsNotKnownBeforeItIsBuilt() {
		show("");
		opened.acquireUninterruptibly();
		assertEquals(true, sound.runs());
		device.fail("createProgram", 1);
		sound.show(shader("broken"), false, null);
		opened.acquireUninterruptibly();
		assertEquals(false, sound.runs());
	}

	@Test
	public void aBrokenEditLeavesTheOldSoundPlaying() {
		show("uniform vec2 touch;");
		sound.setAudible(true);
		until(3);
		device.fail("createProgram", 1);
		show("uniform vec2 touch; broken");
		told.acquireUninterruptibly();
		int made = device.blocks.size();
		until(made + 3);
		assertEquals(device.blocks.get(0).program(),
				device.blocks.get(made + 2).program());
		assertEquals(1, host.opened.get());
	}

	@Test
	public void whatTheDeviceCannotIsAWarningOnTheLine() {
		version = 2;
		assertRefused("OpenGL ES 3.0");
	}

	@Test
	public void noContextIsAWarningOnTheLine() {
		version = 0;
		assertRefused("context of its own");
		assertTrue(device.calls.isEmpty());
	}

	@Test
	public void noHalfFloatsAreAWarningOnTheLine() {
		device.drawsHalfFloat = false;
		assertRefused("half-float");
	}

	private void assertRefused(String why) {
		show("");
		opened.acquireUninterruptibly();
		assertEquals(false, sound.runs());
		sound.setAudible(true);
		told.acquireUninterruptibly();
		var warning = sound.problems().get(0);
		assertEquals(ProjectDiagnostic.Severity.WARNING, warning.severity());
		assertTrue(warning.message(), warning.message().contains(why));
		assertEquals(path("main.frag"), warning.file());
		assertEquals(2, warning.line());
		assertEquals(0, host.opened.get());
	}

	@Test
	public void aLostContextEndsItAndIsNotTold() {
		show("uniform vec2 touch;");
		sound.setAudible(true);
		until(3);
		sound.lost();
		assertEquals(0, silenced.availablePermits());
		host.take.release(100);
		host.closed.acquireUninterruptibly();
		contextClosed.acquireUninterruptibly();
		assertTrue(device.live.isEmpty());
		// Silent until the host says so again.
		show("uniform vec2 touch;");
		assertEquals(1, host.opened.get());
	}

	@Test
	public void anotherAppThatTakesTheSoundIsTold() {
		show("uniform vec2 touch;");
		sound.setAudible(true);
		until(3);
		host.lost.accept(Loss.APP);
		silenced.acquireUninterruptibly();
		assertEquals(Loss.APP, why);
		assertFalse(sound.hearsTouch());
	}

	// The GPU fails while it is heard.
	@Test
	public void aSoundThatStopsIsToldAsSilenced() {
		show("");
		sound.setAudible(true);
		until(3);
		device.breaks = true;
		host.take.release(100);
		told.acquireUninterruptibly();
		assertTrue(sound.problems().get(0).message()
				.contains("The sound stopped"));
		assertEquals(1, silenced.availablePermits());
		assertEquals(Loss.FAILED, why);
	}

	@Test
	public void aPlanWithoutASoundEndsTheOneBefore() {
		show("uniform vec2 touch;");
		sound.setAudible(true);
		until(3);
		sound.show(new PlanShader(prepare("main.frag", MAIN), 1f, "fix"),
				true, null);
		host.take.release(100);
		contextClosed.acquireUninterruptibly();
		host.closed.acquireUninterruptibly();
		assertTrue(device.live.isEmpty());
		assertEquals(0, silenced.availablePermits());
	}

	private static int sign(long sample) {
		return sample / BLOCK % 2 == 0 ? 1 : -1;
	}

	@Test
	public void readByThePictureItIsMadeSilentlyByThePicturesTime() {
		// The other way round in each block, which the guard lets through.
		device.floats = draw -> {
			float x = sign((long) draw.uniforms().get("soundPosition")[0]) * .1f;
			return new float[]{x, -x, 0, 0};
		};
		sound.setRead(true);
		show("uniform vec2 touch;");
		var left = new float[2048];
		var right = new float[2048];
		// Each picture lets it make what that picture is about to show.
		// Which sample is the first depends on how many pictures came
		// before it was built.
		long heard;
		while ((heard = sound.heard(Playback.Draw.FRAME,
				BLOCK / 48000f)) < 4096) {
			device.read.acquireUninterruptibly();
		}
		sound.newest(left, right);
		for (int i = 1024; i < 2048; ++i) {
			float x = left[i] * sign(heard - 2048 + i);
			assertTrue(i + ": " + x, x > .07f && x < .13f);
			assertEquals(-left[i], right[i], 1e-4f);
		}
		assertEquals(0, host.opened.get());
	}

	@Test
	public void withoutASoundItReadsSilence() {
		sound.setRead(true);
		var left = new float[]{1, 1};
		var right = new float[]{1, 1};
		sound.newest(left, right);
		assertEquals(0f, left[0] + left[1] + right[0] + right[1], 0f);
		assertEquals(0, contexts.get());
	}

	@Test
	public void silentThePictureCountsTheSamplesByItsOwnTime() {
		show("");
		assertEquals(4800, sound.heard(Playback.Draw.FRAME, .1f), 1);
		assertEquals(4800, sound.heard(Playback.Draw.AGAIN, .1f), 1);
		assertEquals(4800, sound.heard(Playback.Draw.STEP, .1f), 1);
		sound.restart();
		assertEquals(0, sound.heard(Playback.Draw.AGAIN, .1f));
	}

	private static final String READS_HEAT = lines(
			"#pragma se input \"heat.frag\"", "uniform sampler2D heat;",
			"uniform int soundPosition;");
	private final FakeGlDevice picture = new FakeGlDevice();

	private Preparation shown;

	private FakeEngine shows(String song) {
		return shows(song, 50);
	}

	private FakeEngine shows(String song, int width) {
		var preparation = shown = prepare("main.frag",
				lines("#pragma se sound \"Song.frag\"",
						"uniform float time;", MAIN),
				"Song.frag", song + MAIN,
				"heat.frag", lines("uniform float time;", MAIN));
		var engine = new FakeEngine(picture, preparation,
				TargetFormats.of(3, ES3));
		engine.resize(width, 100);
		sound.show(new PlanShader(preparation, 1f, "fix"), true,
				engine.runtime.handedOn());
		return engine;
	}

	// Black while the picture has drawn nothing, or takes long over it; and
	// never made ahead, as what comes is not known.
	@Test
	public void readsWhatAPassDrewAndNeverWaitsForIt() {
		var engine = shows(READS_HEAT);
		picture.fencesPass = false;
		sound.setAudible(true);
		until(3);
		assertEquals(FakeGlDevice.EMPTY, device.heat);
		engine.draw(0);
		engine.draw(1);
		until(device.blocks.size() + 4);
		assertEquals(FakeGlDevice.EMPTY, device.heat);
		picture.fencesPass = true;
		engine.draw(2);
		until(device.blocks.size() + 4);
		assertTwoAhead();
		assertNotEquals(FakeGlDevice.EMPTY, device.heat);
	}

	@Test
	public void aDeviceThatCannotSaysSoAndSoundsOn() {
		picture.copiesTexels = false;
		var engine = shows(READS_HEAT);
		sound.setAudible(true);
		until(3);
		var problem = sound.problems().get(0);
		assertEquals(path("Song.frag"), problem.file());
		assertEquals(1, problem.line());
		assertEquals("heat.frag reads black in a sound: this device does " +
				"not hand on what a pass draws", problem.message());
		engine.draw(0);
		assertTrue(picture.readBuffers.isEmpty());
	}

	// The error stands at the line, and the sound before is heard on; once
	// it fits, it is built.
	@Test
	public void moreThanASoundReadsIsAnErrorUntilItFits() {
		show("uniform int soundPosition;");
		sound.setAudible(true);
		until(4);
		var engine = shows(READS_HEAT, 300);
		until(device.blocks.size() + 4);
		var problem = sound.problems().get(0);
		assertEquals(ProjectDiagnostic.Severity.ERROR, problem.severity());
		assertEquals(path("Song.frag"), problem.file());
		assertEquals(1, problem.line());
		assertEquals(Boolean.TRUE, sound.runs());
		engine.resize(50, 100);
		sound.show(new PlanShader(shown, 1f, "fix"), true,
				engine.runtime.handedOn());
		until(device.blocks.size() + 4);
		assertEquals(List.of(), sound.problems());
	}

	// All of it, on the engine a view has.
	private ShaderEngine runs(int width) throws ReflectiveOperationException {
		reading = readsHeat();
		picture.extensions = ES3;
		var engine = new ShaderEngine(host, picture);
		var field = ShaderEngine.class.getDeclaredField("sound");
		field.setAccessible(true);
		field.set(engine, sound);
		engine.onContextCreated(3);
		engine.onSurfaceChanged(width, 100);
		engine.setPlan(reading, 1f, "main.frag", null);
		return engine;
	}

	private Preparation reading;

	private static Preparation readsHeat() {
		return prepare("main.frag",
				lines("#pragma se sound \"Song.frag\"", MAIN),
				"Song.frag", READS_HEAT + MAIN,
				"heat.frag", lines("uniform float time;", MAIN));
	}

	// The phone turns while it is heard, as the screens do it: the old one
	// leaves on the main thread, the next sets the same shader and lets the
	// sound out before its first frame.
	private void turn(ShaderEngine engine, int width, int height) {
		engine.endScreen();
		int calls = picture.calls.size();
		int buffers = picture.readBuffers.size();
		engine.leaveScreen();
		assertEquals(calls, picture.calls.size());
		assertEquals(buffers, picture.readBuffers.size());
		// The loudspeaker plays what it has, however long it takes.
		host.take.release(1000);
		engine.setListener(new ShaderEngine.Listener() {
			@Override
			public void onDiagnostics(
					@NonNull List<ProjectDiagnostic> diagnostics) {
				said = diagnostics;
			}

			@Override
			public void onFramesPerSecond(int fps) {
			}
		});
		engine.setAudible(true);
		engine.onSurfaceChanged(width, height);
		engine.setPlan(readsHeat(), 1f, "main.frag", null);
	}

	private List<ProjectDiagnostic> said = List.of();

	// Until the last block read a picture of so many pixels, or black (0).
	private void untilHeat(ShaderEngine engine, int pixels) {
		for (int i = 0; i < 1000; ++i) {
			engine.drawFrame();
			until(device.blocks.size() + 1);
			int heat = device.heat;
			var texels = device.texels.get(heat);
			if (pixels == 0 ? heat == FakeGlDevice.EMPTY
					: heat != FakeGlDevice.EMPTY && texels != null &&
							texels.length == 4 * pixels) {
				return;
			}
		}
		throw new AssertionError("The sound does not read " + pixels);
	}

	@Test
	public void aSoundThatReadsAPassGoesOnOverATurn()
			throws ReflectiveOperationException {
		var engine = runs(50);
		sound.setAudible(true);
		untilHeat(engine, 50 * 100);
		int programs = device.programs.size();
		int sample = device.sample(device.blocks.size() - 1);
		// A copy is on its way as it turns.
		picture.fencesPass = false;
		engine.drawFrame();
		turn(engine, 100, 60);
		picture.fencesPass = true;
		untilHeat(engine, 100 * 60);
		int reads = picture.reads;
		frames(engine, 5);
		assertTrue("live", picture.reads > reads);
		assertTrue(device.sample(device.blocks.size() - 1) > sample);
		assertEquals(programs, device.programs.size());
		assertEquals(1, contexts.get());
		assertEquals(0, silenced.availablePermits());
		assertEquals(List.of(), said);
	}

	// A paused picture draws no frame by itself.
	@Test
	public void aPausedPictureReachesItsSoundAfterATurn()
			throws ReflectiveOperationException {
		var engine = runs(50);
		sound.setAudible(true);
		untilHeat(engine, 50 * 100);
		engine.setPaused(true, false);
		engine.drawFrame();
		turn(engine, 100, 60);
		int[] asked = {0};
		engine.setRenderRequester(() -> ++asked[0]);
		engine.drawFrame();
		assertTrue(asked[0] > 0);
		untilHeat(engine, 100 * 60);
	}

	// Too large lying: black there and said, live again upright and no
	// longer said.
	@Test
	public void aPassTooLargeLyingIsReadAgainUpright()
			throws ReflectiveOperationException {
		var engine = runs(50);
		sound.setAudible(true);
		untilHeat(engine, 50 * 100);
		int sample = device.sample(device.blocks.size() - 1);
		for (int i = 0; i < 2; ++i) {
			turn(engine, 300, 100);
			untilHeat(engine, 0);
			while (said.isEmpty()) {
				frames(engine, 1);
			}
			assertEquals(ProjectDiagnostic.Severity.ERROR,
					said.get(0).severity());
			assertEquals(true, sound.runs());
			assertTrue(picture.readBuffers.isEmpty());
			turn(engine, 50, 100);
			untilHeat(engine, 50 * 100);
			int reads = picture.reads;
			frames(engine, 5);
			assertTrue("live", picture.reads > reads);
			assertEquals(List.of(), said);
		}
		assertTrue(device.sample(device.blocks.size() - 1) > sample);
		assertEquals(1, contexts.get());
	}

	// The mark does not go and come at each resize while it stays.
	@Test
	public void aPassStillTooLargeKeepsItsErrorOverAResize()
			throws ReflectiveOperationException {
		var engine = runs(50);
		sound.setAudible(true);
		untilHeat(engine, 50 * 100);
		turn(engine, 300, 100);
		untilHeat(engine, 0);
		while (said.isEmpty()) {
			frames(engine, 1);
		}
		var reports = new java.util.ArrayList<List<ProjectDiagnostic>>();
		engine.setListener(new ShaderEngine.Listener() {
			@Override
			public void onDiagnostics(
					@NonNull List<ProjectDiagnostic> diagnostics) {
				reports.add(diagnostics);
			}

			@Override
			public void onFramesPerSecond(int fps) {
			}
		});
		for (int width : new int[]{310, 320, 330}) {
			engine.onSurfaceChanged(width, 100);
			frames(engine, 5);
		}
		for (var report : reports) {
			assertTrue(reports.toString(),
					ProjectDiagnostic.errorCount(report) > 0);
		}
	}

	// Frames and blocks in turns, until the sound reads a picture.
	private void untilHeat(ShaderEngine engine) {
		for (int i = 0; i < 100; ++i) {
			engine.drawFrame();
			until(device.blocks.size() + 1);
			if (device.heat != FakeGlDevice.EMPTY) {
				return;
			}
		}
		throw new AssertionError("The sound reads black");
	}

	// The picture has drawn before anybody listens, and draws no more.
	@Test
	public void aPausedPictureReachesASoundThatIsSwitchedOnLater()
			throws ReflectiveOperationException {
		var engine = runs(50);
		engine.drawFrame();
		engine.setPaused(true);
		engine.drawFrame();
		assertTrue(picture.readBuffers.isEmpty());
		sound.setPaused(false);
		sound.setAudible(true);
		untilHeat(engine);
	}

	@Test
	public void anotherSizeOfTheViewBuildsTheSoundAgain()
			throws ReflectiveOperationException {
		var engine = runs(300);
		sound.setAudible(true);
		engine.drawFrame();
		while (sound.runs() == null) {
			news.acquireUninterruptibly();
		}
		assertEquals(ProjectDiagnostic.Severity.ERROR,
				sound.problems().get(0).severity());
		assertEquals(false, sound.runs());
		engine.onSurfaceChanged(50, 100);
		engine.drawFrame();
		untilHeat(engine);
		assertEquals(List.of(), sound.problems());
		assertEquals(true, sound.runs());
	}

	@Test
	public void aLineThatReadsAPassGoesOnInTheSameContext() {
		show();
		sound.setAudible(true);
		until(4);
		shows(READS_HEAT);
		until(device.blocks.size() + 4);
		assertEquals(1, contexts.get());
	}

	private void frames(ShaderEngine engine, int count) {
		for (int i = 0; i < count; ++i) {
			engine.drawFrame();
			until(device.blocks.size() + 1);
		}
	}

	// A held string of a harp would sound for ever.
	@Test
	public void theSoundHeardOnOverAMistakeGoesOnReadingThePicture()
			throws ReflectiveOperationException {
		var engine = runs(50);
		sound.setAudible(true);
		untilHeat(engine);
		device.fail("createProgram", 1);
		engine.setPlan(prepare("main.frag",
				lines("#pragma se sound \"Song.frag\"", MAIN),
				"Song.frag", READS_HEAT + "uniform float typo;" + MAIN,
				"heat.frag", lines("uniform float time;", MAIN)),
				1f, "main.frag", null);
		frames(engine, 10);
		assertEquals(true, sound.runs());
		assertFalse(sound.problems().isEmpty());
		int before = picture.reads;
		frames(engine, 10);
		assertTrue(picture.reads > before);
		assertNotEquals(FakeGlDevice.EMPTY, device.heat);
	}

	// A new sound waits for its first picture, and the view grows too large.
	@Test
	public void aSoundThatWaitsIsNotHeardBlackOnceItNoLongerFits() {
		show("uniform int soundPosition;");
		sound.setAudible(true);
		until(4);
		int plain = device.blocks.get(3).program();
		var engine = shows(READS_HEAT, 50);
		until(device.blocks.size() + 6);
		engine.resize(300, 100);
		// The engine offers the sound anew only a moment later.
		until(device.blocks.size() + 6);
		assertEquals(plain,
				device.blocks.get(device.blocks.size() - 1).program());
	}

	// Else every later build goes on handing it its passes.
	@Test
	public void aSoundThatEndsBeforeItIsTakenLeavesWhatItReads() {
		var ended = new Semaphore(0);
		opening = ended::acquireUninterruptibly;
		var engine = shows(READS_HEAT);
		sound.end();
		assertTrue(engine.runtime.handedOn().isLeft());
		ended.release();
		contextClosed.acquireUninterruptibly();
	}

	// A permit for each block that the tap gets and is more than silence.
	private final Semaphore loud = new Semaphore(0);
	// The same for each that has something of the room, which sounds at the
	// right only, all else at the left only; and how many were drawn.
	private final AtomicInteger leaked = new AtomicInteger();
	private final AtomicInteger ofTheRoom = new AtomicInteger();
	private volatile IntPredicate readsRoom = texture -> false;
	// Whether it may be in the past of the sound that draws. Each has a
	// thread of its own, and one that ends may draw beside the next.
	private final ThreadLocal<Boolean> past =
			ThreadLocal.withInitial(() -> false);

	private void tap() {
		// A block that read no picture yet is silence and has no room in it.
		// Else the other way round in each block: the guard takes away what
		// stays the same, and after some blocks nothing would be loud.
		device.floats = draw -> {
			int unit = device.programs.get(draw.program())
					.getTextureUnit("heat");
			boolean black = unit > -1 && Integer.valueOf(FakeGlDevice.EMPTY)
					.equals(draw.units().get(unit));
			long sample = (long) draw.uniforms().get("soundPosition")[0];
			boolean room = past.get() && sample != 0 || unit > -1 && !black &&
					readsRoom.test(draw.units().get(unit));
			past.set(room);
			if (room) {
				ofTheRoom.incrementAndGet();
			}
			float x = black && !room ? 0 : .5f * sign(sample);
			return new float[]{room ? 0 : x, room ? x : 0, 0, 0};
		};
		sound.setTap((place, pairs) -> {
			boolean sounds = false;
			boolean leaks = false;
			for (int i = 0; i < pairs.length; i += 2) {
				sounds |= pairs[i] != 0;
				leaks |= pairs[i + 1] != 0;
			}
			if (sounds) {
				loud.release();
			}
			if (leaks) {
				leaked.incrementAndGet();
			}
		});
	}

	// What a sound reads from now on is made of it: it gets textures of its
	// own for another picture, though the program stays.
	private void letRoomIn(ShaderEngine engine, Preparation plan,
			String name) {
		int before = device.heat;
		readsRoom = texture -> texture != before;
		engine.setPlan(plan, 1f, name, null);
	}

	// Until it got one. The picture goes on: a sound that did not get its
	// last frame yet reads black until the next.
	private void untilTapped(Runnable picture) {
		while (!loud.tryAcquire()) {
			picture.run();
			takeOne();
		}
	}

	// Of all blocks that have the room in them not one, though they come.
	private void assertTapHearsNothing(ShaderEngine engine) {
		int before = ofTheRoom.get();
		frames(engine, 40);
		// Frames bring draws, and one made ahead is drawn before it is heard.
		for (int i = 0; i < 10; ++i) {
			takeOne();
		}
		assertTrue(ofTheRoom.get() > before + 10);
		assertEquals(0, leaked.get());
		assertEquals(0, sound.tapRate());
	}

	private static Preparation hears(String song, String... heat) {
		return prepare("main.frag",
				lines("#pragma se sound \"Song.frag\"", MAIN),
				"Song.frag", READS_HEAT + song + MAIN,
				"heat.frag", lines(String.join("\n", heat), MAIN),
				"far.frag", lines("uniform float micAmplitude;", MAIN));
	}

	private static final String MICROPHONE =
			"uniform sampler2D microphoneSamples;";

	// NEVER (NAVIGATION, "A film"), whichever way the room goes, and the
	// next picture is free of it.
	@Test
	public void aTapGetsNothingOfTheRoom() throws ReflectiveOperationException {
		tap();
		var engine = runs(50);
		sound.setAudible(true);
		untilHeat(engine);
		untilTapped(engine::drawFrame);
		for (String room : List.of(MICROPHONE,
				"uniform sampler2D playbackSamples;",
				lines(MICROPHONE, "uniform sampler2D playbackSamples;"),
				lines("#pragma se input microphoneSamples filter=nearest",
						"uniform sampler2D heard;"),
				"uniform float micAmplitude;",
				// GLSL joins the lines, the text of neither says it.
				"uniform float micAmp\\\nlitude;",
				lines("#pragma se input \"far.frag\"",
						"uniform sampler2D far;"))) {
			letRoomIn(engine, hears("", room), room);
			untilHeat(engine);
			assertTapHearsNothing(engine);
			assertEquals(room, (room.contains("playbackSamples")
					? ShaderEngine.HEARS_PLAYBACK : 0) |
					(room.equals("uniform sampler2D playbackSamples;")
							? 0 : ShaderEngine.HEARS_MICROPHONE),
					engine.withheldSound());
			readsRoom = texture -> false;
			engine.setPlan(hears("", "uniform float time;"), 1f, "clean",
					null);
			frames(engine, 5);
			assertEquals(room, 48000, sound.tapRate());
			assertEquals(room, 0, engine.withheldSound());
			loud.drainPermits();
			untilTapped(engine::drawFrame);
		}
	}

	// The picture may read it beside a sound that reads nothing of it.
	@Test
	public void aTapGetsASoundBesideThePictureOfTheRoom()
			throws ReflectiveOperationException {
		tap();
		var engine = runs(50);
		engine.setPlan(prepare("main.frag",
				lines("#pragma se sound \"Song.frag\"", MICROPHONE, MAIN),
				"Song.frag", lines("uniform int soundPosition;", MAIN)),
				1f, "main.frag", null);
		sound.setAudible(true);
		frames(engine, 5);
		assertEquals(48000, sound.tapRate());
		untilTapped(engine::drawFrame);
	}

	// A plan changed while a film is made: what was made of the room
	// reaches it as silence, though the film has a track.
	@Test
	public void aTapFallsSilentOnceTheRoomComesIn()
			throws ReflectiveOperationException {
		tap();
		var engine = runs(50);
		sound.setAudible(true);
		untilHeat(engine);
		untilTapped(engine::drawFrame);
		letRoomIn(engine, hears("", MICROPHONE), "main.frag");
		assertTapHearsNothing(engine);
	}

	// The passes and the sound may still have some of it in their past.
	@Test
	public void theRoomStaysAfterAnEditThatTakesTheMicrophoneOut()
			throws ReflectiveOperationException {
		tap();
		var engine = runs(50);
		letRoomIn(engine, hears("", MICROPHONE), "main.frag");
		sound.setAudible(true);
		untilHeat(engine);
		assertTapHearsNothing(engine);
		engine.setPlan(hears("", "uniform float time;"), 1f, "main.frag",
				null);
		frames(engine, 10);
		assertTapHearsNothing(engine);
		// Nor through a sound that was away meanwhile.
		engine.setPlan(prepare("main.frag", MAIN), 1f, "main.frag", null);
		engine.drawFrame();
		engine.setPlan(hears("", "uniform float time;"), 1f, "main.frag",
				null);
		untilHeat(engine);
		assertTapHearsNothing(engine);
	}

	// It reads the picture no more, but may have some in its own past.
	@Test
	public void theRoomStaysInTheSoundsOwnPast()
			throws ReflectiveOperationException {
		tap();
		var engine = runs(50);
		letRoomIn(engine, hears("", MICROPHONE), "main.frag");
		sound.setAudible(true);
		untilHeat(engine);
		assertTapHearsNothing(engine);
		engine.setPlan(prepare("main.frag",
				lines("#pragma se sound \"Song.frag\"", MAIN),
				"Song.frag", lines("uniform int soundPosition;", MAIN)),
				1f, "main.frag", null);
		assertTapHearsNothing(engine);
	}

	// The old sound is heard on where the new one has a mistake.
	@Test
	public void theRoomStaysWhileTheOldSoundIsHeard()
			throws ReflectiveOperationException {
		tap();
		var engine = runs(50);
		letRoomIn(engine, hears("", MICROPHONE), "main.frag");
		sound.setAudible(true);
		untilHeat(engine);
		device.fail("createProgram", 1);
		engine.setPlan(hears("uniform float typo;", "uniform float time;"),
				1f, "main.frag", null);
		frames(engine, 10);
		assertFalse(sound.problems().isEmpty());
		assertTapHearsNothing(engine);
	}

	// The passes were filled while the sound was off.
	@Test
	public void theRoomIsKnownBeforeTheSoundIsTurnedOn()
			throws ReflectiveOperationException {
		tap();
		var engine = runs(50);
		letRoomIn(engine, hears("", MICROPHONE), "main.frag");
		for (int i = 0; i < 5; ++i) {
			engine.drawFrame();
		}
		assertEquals(0, sound.tapRate());
		engine.setPlan(hears("", "uniform float time;"), 1f, "main.frag",
				null);
		for (int i = 0; i < 5; ++i) {
			engine.drawFrame();
		}
		assertEquals(0, sound.tapRate());
		sound.setAudible(true);
		untilHeat(engine);
		assertTapHearsNothing(engine);
	}

	// Over a turn the passes go on from what was read back.
	@Test
	public void theRoomStaysOverATurn() throws ReflectiveOperationException {
		tap();
		var engine = runs(50);
		letRoomIn(engine, hears("", MICROPHONE), "main.frag");
		sound.setAudible(true);
		untilHeat(engine);
		// Which sets a text without it.
		turn(engine, 100, 60);
		untilHeat(engine, 100 * 60);
		assertTapHearsNothing(engine);
	}
}
