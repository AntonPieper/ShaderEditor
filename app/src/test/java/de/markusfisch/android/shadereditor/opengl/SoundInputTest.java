package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LifecycleOwner;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;

import de.markusfisch.android.shadereditor.hardware.MicInputListener;
import de.markusfisch.android.shadereditor.project.HostDirective.Filter;
import de.markusfisch.android.shadereditor.project.HostDirective.Wrap;
import de.markusfisch.android.shadereditor.project.RenderPlan.Sampling;

// A shader that reads the microphone: samples in, numbers out.
public class SoundInputTest {
	private static final int RATE = 48000;
	private static final String MAIN = "void main() {}";
	private static final TargetFormats HALF_FLOATS = TargetFormats.of(3, "");

	// A microphone that gives the blocks the test hands it.
	private static final class Microphone implements EngineHost,
			MicInputListener.Opener, MicInputListener.Recorder {
		final BlockingQueue<short[]> blocks = new LinkedBlockingQueue<>();
		final Semaphore reading = new Semaphore(0);
		int opened;
		boolean allowed = true;
		final List<String> asked = new ArrayList<>();
		// What the last question was given for its answer.
		Runnable granted;
		// What playback() gives; null on a host that has none.
		Microphone played;
		boolean silent;
		boolean music;
		boolean wallpaper;
		boolean silenced;

		@Override
		public boolean hasMicrophone() {
			return !silenced;
		}

		@Override
		public boolean isMediaSilent() {
			return silent;
		}

		@Override
		public boolean isMusicActive() {
			return music;
		}

		@Override
		public boolean isWallpaper() {
			return wallpaper;
		}

		@NonNull
		@Override
		public MicInputListener.Opener playback() {
			return played;
		}

		@Override
		public boolean hasPlayback() {
			return played != null;
		}

		@NonNull
		@Override
		public Context context() {
			throw new UnsupportedOperationException();
		}

		@NonNull
		@Override
		public MicInputListener.Opener microphone() {
			return this;
		}

		@Override
		public boolean onPermissionNeeded(@NonNull String permission,
				@NonNull Runnable granted, @NonNull Runnable denied) {
			asked.add("microphone");
			this.granted = granted;
			return true;
		}

		@Override
		public boolean onPlaybackPermissionNeeded(@NonNull Runnable granted,
				@NonNull Runnable denied) {
			asked.add("playback");
			this.granted = granted;
			return true;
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
		public boolean allowed() {
			return allowed;
		}

		@Nullable
		@Override
		public MicInputListener.Recorder open() {
			++opened;
			return this;
		}

		@Override
		public int rate() {
			return RATE;
		}

		@Override
		public int soundRate() {
			return RATE;
		}

		@Override
		public int window() {
			return 1792;
		}

		@Override
		public int read(@NonNull short[] block, int count) {
			reading.release();
			try {
				var next = blocks.take();
				System.arraycopy(next, 0, block, 0, count);
				return count;
			} catch (InterruptedException e) {
				return -1;
			}
		}

		@Override
		public void stop() {
		}

		// Samples start, start + 1, ... in blocks, and when the thread
		// has taken them in and waits for more.
		void give(int start, int count) throws InterruptedException {
			for (int at = 0; at < count; at += MicInputListener.BLOCK) {
				var block = new short[MicInputListener.BLOCK];
				for (int i = 0; i < block.length; ++i) {
					block[i] = (short) (start + at + i);
				}
				blocks.add(block);
				reading.acquire();
			}
		}
	}

	private static FakeEngine engine(Microphone mic, FakeGlDevice device,
			TargetFormats formats, String main) {
		var engine = new FakeEngine(device, prepare("main.frag", main), formats,
				List.of(), mic);
		engine.resize(8, 4);
		return engine;
	}

	private static String shader(String options) {
		return lines("#pragma se input microphoneSamples" +
						(options.isEmpty() ? " filter=nearest" : options),
				"uniform highp sampler2D samples;", MAIN);
	}

	private static float half(short bits) {
		int exponent = (bits >> 10) & 0x1f;
		int mantissa = bits & 0x3ff;
		float value = exponent == 0
				? mantissa * (float) Math.pow(2, -24)
				: (1 + mantissa / 1024f) * (float) Math.pow(2, exponent - 15);
		return bits < 0 ? -value : value;
	}

	@Test
	public void theNewestSampleIsAtTheRightAndAllFourChannelsAreTheSame()
			throws Exception {
		var mic = new Microphone();
		var device = new FakeGlDevice();
		var engine = engine(mic, device, HALF_FLOATS, shader(""));
		mic.reading.acquire();
		// 1000 samples of 0, 1, 2, ... in blocks; the last block ends at 1023.
		mic.give(0, 1024);
		engine.draw(0);
		// After the silence the build made.
		assertEquals(2, device.halves.size());
		var upload = device.halves.get(1);
		assertEquals(2048, upload.width());
		assertEquals(1, upload.height());
		assertEquals(2048 * 4, upload.values().length);
		for (int i = 0; i < 2048; ++i) {
			// Before the first sample: silence.
			float expected = i < 2048 - 1024 ? 0f : (i - 1024) / 32768f;
			for (int channel = 0; channel < 4; ++channel) {
				assertEquals("sample " + i, expected,
						half(upload.values()[i * 4 + channel]),
						Math.abs(expected) / 1024f);
			}
		}
		// The next frame, another block: the same row, moved.
		mic.give(1024, 256);
		engine.sources.update(0);
		engine.draw(0.1f);
		assertEquals(3, device.halves.size());
		assertEquals(1280 / 32768f, half(device.halves.get(2).values()[2047 * 4]),
				1280 / 32768f / 1024f);
		mic.blocks.add(new short[MicInputListener.BLOCK]);
	}

	// A frame that has nothing new does not upload the same row again.
	@Test
	public void nothingIsUploadedWhereNothingNewCame() throws Exception {
		var mic = new Microphone();
		var device = new FakeGlDevice();
		var engine = engine(mic, device, HALF_FLOATS, shader(""));
		mic.reading.acquire();
		mic.give(0, 256);
		engine.draw(0);
		engine.sources.update(0);
		engine.draw(0.1f);
		engine.sources.update(0);
		engine.draw(0.2f);
		assertEquals(2, device.halves.size());
		mic.blocks.add(new short[MicInputListener.BLOCK]);
	}

	@Test
	public void twoPassesReadTheSameNumbersFromOneUpload() throws Exception {
		var mic = new Microphone();
		var device = new FakeGlDevice();
		var two = new FakeEngine(device, prepare("main.frag", lines(
						"#pragma se input microphoneSamples filter=linear",
						"uniform highp sampler2D samples;",
						"#pragma se input \"other.frag\"",
						"uniform sampler2D other;", MAIN),
				"other.frag", lines(
						"#pragma se input microphoneSamples filter=nearest",
						"uniform highp sampler2D heard;", MAIN)),
				HALF_FLOATS, List.of(), mic);
		two.resize(8, 4);
		mic.reading.acquire();
		mic.give(0, 256);
		two.draw(0);
		assertEquals(2, device.halves.size());
		int main = two.unit("main.frag", "samples");
		int other = two.unit("other.frag", "heard");
		assertEquals(two.draws("main.frag").get(0).units().get(main),
				two.draws("other.frag").get(0).units().get(other));
		mic.blocks.add(new short[MicInputListener.BLOCK]);
		mic.blocks.add(new short[MicInputListener.BLOCK]);
	}

	// ShaderToy's 512x2: the spectrum in row 0, the wave in row 1.
	private static final String TOY =
			"#pragma se input microphoneSamples form=shadertoy filter=linear";

	private static float red(FakeGlDevice.Halves upload, int x, int y) {
		return half(upload.values()[(y * 512 + x) * 4]);
	}

	// Blocks of a sine that turns turns times in 2048 samples, 1 being full.
	private static void sine(Microphone mic, double turns, double height,
			int from, int count) throws InterruptedException {
		for (int at = from; at < from + count; at += MicInputListener.BLOCK) {
			var block = new short[MicInputListener.BLOCK];
			for (int i = 0; i < block.length; ++i) {
				block[i] = (short) Math.round(32767 * height *
						Math.sin(2 * Math.PI * turns * (at + i) / 2048));
			}
			mic.blocks.add(block);
			mic.reading.acquire();
		}
	}

	// Expected by the formulas of the Web Audio API: a Blackman window over
	// 2048 samples, 1 / 2048, -100 to -30 decibels in 255 steps.
	private static float expected(double[] samples, int k) {
		double re = 0;
		double im = 0;
		for (int n = 0; n < 2048; ++n) {
			double a = 2 * Math.PI * n / 2048;
			double x = samples[n] *
					(0.42 - 0.5 * Math.cos(a) + 0.08 * Math.cos(2 * a));
			re += x * Math.cos(a * k);
			im -= x * Math.sin(a * k);
		}
		double db = 20 * Math.log10(Math.hypot(re, im) / 2048);
		return (float) (Math.max(0, Math.min(255,
				Math.floor(255 / 70.0 * (db + 100)))) / 255);
	}

	@Test
	public void asShaderToyTheSpectrumAndTheWaveAreTwoRows() throws Exception {
		var mic = new Microphone();
		var device = new FakeGlDevice();
		var engine = engine(mic, device, HALF_FLOATS,
				lines(TOY, "uniform sampler2D iChannel0;", MAIN));
		mic.reading.acquire();
		// No sound yet: no tone, and a wave at its middle, 128 of 255.
		var silent = device.halves.get(0);
		assertEquals(512, silent.width());
		assertEquals(2, silent.height());
		assertEquals(0f, red(silent, 100, 0), 0f);
		assertEquals(128 / 255f, red(silent, 100, 1), 1e-3f);

		// Quiet, as a full one is above the -30 decibels where it ends.
		sine(mic, 100.3, .02, 0, 2048);
		engine.draw(0);
		var upload = device.halves.get(1);
		var samples = new double[2048];
		for (int i = 0; i < 2048; ++i) {
			samples[i] = Math.round(32767 * .02 *
					Math.sin(2 * Math.PI * 100.3 * i / 2048)) / 32768.0;
		}
		for (int k = 0; k < 512; ++k) {
			assertEquals("tone " + k, expected(samples, k), red(upload, k, 0),
					1.01f / 255);
			// The first 512 of the 2048, as the site gets them.
			assertEquals("wave " + k,
					Math.floor(128 * (1 + samples[k])) / 255,
					red(upload, k, 1), 1e-3);
		}
		assertTrue(red(upload, 100, 0) > .7f);
		assertEquals(0f, red(upload, 400, 0), 0f);
		// One channel there: green and blue are 0, alpha is 1.
		assertEquals(0f, half(upload.values()[100 * 4 + 1]), 0f);
		assertEquals(0f, half(upload.values()[100 * 4 + 2]), 0f);
		assertEquals(1f, half(upload.values()[100 * 4 + 3]), 0f);
		mic.blocks.add(new short[MicInputListener.BLOCK]);
	}

	// It falls by time, as on a site of 60 frames a second: in one step of
	// 2048 samples or in eight.
	@Test
	public void theSpectrumFallsAlikeAtEveryFrameRate() throws Exception {
		float[] after = new float[2];
		for (int i = 0; i < 2; ++i) {
			var mic = new Microphone();
			var device = new FakeGlDevice();
			var engine = engine(mic, device, HALF_FLOATS,
					lines(TOY, "uniform sampler2D iChannel0;", MAIN));
			mic.reading.acquire();
			sine(mic, 100, .02, 0, 2048);
			engine.draw(0);
			float loud = red(device.halves.get(1), 100, 0);
			// The window is silent after these, and its smoothing goes on.
			sine(mic, 100, 0, 0, 2048);
			engine.sources.update(0);
			engine.draw(.05f);
			for (int at = 0; at < 4800 / 256; at += i == 0 ? 1 : 6) {
				sine(mic, 100, 0, 0, i == 0 ? 256 : 6 * 256);
				engine.sources.update(0);
				engine.draw(.1f);
			}
			after[i] = red(device.halves.get(device.halves.size() - 1), 100, 0);
			assertTrue(after[i] < loud - .1f);
			assertTrue(after[i] > 0);
			mic.blocks.add(new short[MicInputListener.BLOCK]);
		}
		assertEquals(after[0], after[1], 2.01f / 255);
	}

	// One texture for both, beside that of the samples as they are.
	@Test
	public void twoPassesReadOneSpectrumAndTheSamplesBesideIt()
			throws Exception {
		var mic = new Microphone();
		var device = new FakeGlDevice();
		var engine = new FakeEngine(device, prepare("main.frag", lines(TOY,
						"uniform sampler2D iChannel0;",
						"uniform sampler2D microphoneSamples;",
						"#pragma se input \"bufferA.frag\"",
						"uniform sampler2D iChannel1;", MAIN),
				"bufferA.frag", lines(TOY, "uniform sampler2D iChannel2;",
						MAIN)), HALF_FLOATS, List.of(), mic);
		engine.resize(8, 4);
		mic.reading.acquire();
		mic.give(0, 256);
		engine.draw(0);
		assertEquals(4, device.halves.size());
		assertEquals(1, mic.opened);
		var main = engine.draws("main.frag").get(0).units();
		int toy = main.get(engine.unit("main.frag", "iChannel0"));
		assertEquals((Integer) toy, engine.draws("bufferA.frag").get(0).units()
				.get(engine.unit("bufferA.frag", "iChannel2")));
		assertFalse(toy == main.get(
				engine.unit("main.frag", "microphoneSamples")));
		mic.blocks.add(new short[MicInputListener.BLOCK]);
	}

	// On OpenGL ES 2.0 the two forms are two textures, each with its filter.
	@Test
	public void bothFormsAreReadOnGles2() {
		var engine = engine(new Microphone(), new FakeGlDevice(),
				TargetFormats.of(2, "GL_OES_texture_half_float " +
						"GL_OES_texture_half_float_linear"), lines(TOY,
						"uniform sampler2D iChannel0;",
						"#pragma se input microphoneSamples filter=nearest",
						"uniform sampler2D heard;", MAIN));
		assertFalse(engine.diagnostics.toString(), engine.runtime.hasFailed());
	}

	@Test
	public void asShaderToyWithoutThePermissionItAsksAndIsSilent() {
		var mic = new Microphone();
		mic.allowed = false;
		var device = new FakeGlDevice();
		var engine = engine(mic, device, HALF_FLOATS,
				lines(TOY, "uniform sampler2D iChannel0;", MAIN));
		engine.draw(0);
		assertEquals(List.of("microphone"), mic.asked);
		assertEquals(0, mic.opened);
		var last = device.halves.get(device.halves.size() - 1);
		assertEquals(0f, red(last, 3, 0), 0f);
		assertEquals(128 / 255f, red(last, 3, 1), 1e-3f);
	}

	@Test
	public void asShaderToyWhatThePhonePlaysLeavesTheMicrophoneClosed()
			throws Exception {
		var mic = new Microphone();
		mic.played = new Microphone();
		var engine = engine(mic, new FakeGlDevice(), HALF_FLOATS,
				lines("#pragma se input playbackSamples form=shadertoy",
						"uniform sampler2D iChannel0;", MAIN));
		engine.draw(0);
		mic.played.reading.acquire();
		assertEquals(0, mic.opened);
		assertEquals(1, mic.played.opened);
		mic.played.blocks.add(new short[MicInputListener.BLOCK]);
	}

	@Test
	public void noMicrophoneIsOpenedOrUploadedWhereNoPassReadsIt() {
		var mic = new Microphone();
		var device = new FakeGlDevice();
		var engine = engine(mic, device, HALF_FLOATS, lines(
				"uniform float soundRate;", MAIN));
		engine.draw(0);
		assertNull(engine.builtins().microphone());
		assertEquals(0, mic.opened);
		assertTrue(device.halves.isEmpty());
	}

	// An initial shader that nothing reads is never drawn.
	// As in the screensaver, whose shader hears silence.
	@Test
	public void aHostWithoutAMicrophoneOpensNoneAndAsksForNothing() {
		var mic = new Microphone();
		mic.silenced = true;
		var device = new FakeGlDevice();
		var engine = engine(mic, device, HALF_FLOATS, shader(""));
		engine.draw(0);
		engine.draw(0.1f);
		assertEquals(0, mic.opened);
		assertTrue(mic.asked.isEmpty());
		for (var upload : device.halves) {
			for (short value : upload.values()) {
				assertEquals(0, value);
			}
		}
	}

	@Test
	public void noMicrophoneIsOpenedForAShaderThatIsNeverDrawn() {
		var mic = new Microphone();
		var engine = new FakeEngine(new FakeGlDevice(), prepare(
						"main.frag", lines(
								"#pragma se output initial=\"seed.frag\"",
								MAIN),
						"seed.frag", shader("")),
				HALF_FLOATS, List.of(), mic);
		engine.resize(8, 4);
		engine.draw(0);
		assertNull(engine.builtins().microphone());
		assertEquals(0, mic.opened);
	}

	@Test
	public void playbackNeverOpensTheMicrophone() throws Exception {
		var mic = new Microphone();
		mic.played = new Microphone();
		var engine = engine(mic, new FakeGlDevice(), HALF_FLOATS,
				lines("#pragma se input playbackSamples filter=nearest",
						"uniform highp sampler2D samples;", MAIN));
		engine.draw(0);
		mic.played.reading.acquire();
		assertNull(engine.builtins().microphone());
		assertEquals(0, mic.opened);
		assertEquals(1, mic.played.opened);
		mic.played.blocks.add(new short[MicInputListener.BLOCK]);
	}

	@Test
	public void theMicrophoneAndPlaybackAreReadSideBySide() throws Exception {
		var mic = new Microphone();
		mic.played = new Microphone();
		var device = new FakeGlDevice();
		var engine = engine(mic, device, HALF_FLOATS, lines(
				"#pragma se input microphoneSamples filter=nearest",
				"uniform highp sampler2D room;",
				"#pragma se input playbackSamples filter=nearest",
				"uniform highp sampler2D music;", MAIN));
		mic.reading.acquire();
		mic.played.reading.acquire();
		assertEquals(1, mic.opened);
		assertEquals(1, mic.played.opened);
		mic.blocks.add(new short[MicInputListener.BLOCK]);
		mic.played.blocks.add(new short[MicInputListener.BLOCK]);
	}

	// The compiler leaves out what the constant of a choice says no to: that
	// source stays shut, and nobody is told that a line was forgotten.
	@Test
	public void onlyTheChosenSourceIsOpened() throws Exception {
		var mic = new Microphone();
		mic.played = new Microphone();
		var device = new FakeGlDevice();
		device.droppedUniform = "music";
		var engine = engine(mic, device, HALF_FLOATS, lines(
				"#version 300 es",
				"precision highp float;",
				"const bool ROOM = true;",
				"#pragma se input microphoneSamples filter=nearest",
				"uniform highp sampler2D room;",
				"#pragma se input playbackSamples filter=nearest",
				"uniform highp sampler2D music;",
				"out vec4 c;",
				"void main() { c = ROOM ? texture(room, vec2(0.0)) " +
						": texture(music, vec2(0.0)); }"));
		engine.draw(0);
		mic.reading.acquire();
		assertEquals(1, mic.opened);
		assertEquals(0, mic.played.opened);
		assertEquals(List.of(), engine.diagnostics);
		mic.blocks.add(new short[MicInputListener.BLOCK]);
	}

	// Android tells only the last that asked.
	@Test
	public void oneAnswerStartsTheMicrophoneAndPlayback() throws Exception {
		var mic = new Microphone();
		mic.played = new Microphone();
		mic.allowed = mic.played.allowed = false;
		var engine = engine(mic, new FakeGlDevice(), HALF_FLOATS, lines(
				"#pragma se input playbackSamples filter=nearest",
				"uniform highp sampler2D music;",
				"uniform float micAmplitude;", MAIN));
		assertEquals(List.of("microphone", "playback"), mic.asked);
		mic.allowed = mic.played.allowed = true;
		mic.granted.run();
		engine.sources.update(0);
		mic.reading.acquire();
		mic.played.reading.acquire();
		mic.blocks.add(new short[MicInputListener.BLOCK]);
		mic.played.blocks.add(new short[MicInputListener.BLOCK]);
	}

	// What the sources say a second later.
	private static List<String> saidAt(FakeEngine engine, int second) {
		engine.sources.update(second * 1_000_000_000L);
		var said = new ArrayList<String>();
		for (var warning : engine.sources.withWarnings(List.of())) {
			said.add(warning.message());
		}
		return said;
	}

	private static FakeEngine playing(Microphone mic) throws Exception {
		mic.played = new Microphone();
		var engine = engine(mic, new FakeGlDevice(), HALF_FLOATS,
				lines("#pragma se input playbackSamples filter=nearest",
						"uniform highp sampler2D music;", MAIN));
		mic.played.reading.acquire();
		return engine;
	}

	private static final List<String> VOLUME = List.of("Media volume is 0");

	@Test
	public void musicAtVolumeZeroIsSaidUntilTheVolumeIsAnother()
			throws Exception {
		var mic = new Microphone();
		var engine = playing(mic);
		mic.silent = true;
		assertEquals(List.of(), saidAt(engine, 1));
		mic.music = true;
		assertEquals(VOLUME, saidAt(engine, 2));
		// Between two songs.
		mic.music = false;
		assertEquals(VOLUME, saidAt(engine, 3));
		mic.music = true;
		mic.silent = false;
		assertEquals(List.of(), saidAt(engine, 4));
		mic.silent = true;
		assertEquals(VOLUME, saidAt(engine, 5));
		mic.played.blocks.add(new short[MicInputListener.BLOCK]);
	}

	// As a notification, which has a volume of its own.
	@Test
	public void soundThatArrivesTakesItBackForThisTime() throws Exception {
		var mic = new Microphone();
		var engine = playing(mic);
		mic.silent = mic.music = true;
		assertEquals(VOLUME, saidAt(engine, 1));
		mic.played.give(1, MicInputListener.BLOCK);
		engine.sources.update(1_000_000_001L);
		assertEquals(List.of(), engine.sources.withWarnings(List.of()));
		mic.played.blocks.add(new short[MicInputListener.BLOCK]);
		mic.played.reading.acquire();
		assertEquals(List.of(), saidAt(engine, 2));
		mic.played.blocks.add(new short[MicInputListener.BLOCK]);
	}

	@Test
	public void theVolumeIsNotSaidWhereItIsNotRead() throws Exception {
		var mic = new Microphone();
		mic.silent = mic.music = true;
		var room = engine(mic, new FakeGlDevice(), HALF_FLOATS, shader(""));
		mic.reading.acquire();
		assertEquals(List.of(), saidAt(room, 1));
		mic.blocks.add(new short[MicInputListener.BLOCK]);
		var wallpaper = new Microphone();
		wallpaper.silent = wallpaper.music = wallpaper.wallpaper = true;
		assertEquals(List.of(), saidAt(playing(wallpaper), 1));
		wallpaper.played.blocks.add(new short[MicInputListener.BLOCK]);
	}

	@Test
	public void aHostWithoutPlaybackWarnsOnTheLine() {
		var engine = engine(new Microphone(), new FakeGlDevice(), HALF_FLOATS,
				lines("#pragma se input playbackSamples filter=nearest",
						"uniform highp sampler2D music;", MAIN));
		var warnings = engine.runtime.withoutPlayback();
		assertEquals(1, warnings.size());
		assertEquals(1, warnings.get(0).line());
	}

	// Nothing late, nothing is made for it, once a frame.
	@Test
	public void nothingLateMakesNoList() {
		var engine = engine(new Microphone(), new FakeGlDevice(), HALF_FLOATS,
				shader(""));
		assertTrue(engine.runtime.takeLate() == engine.runtime.takeLate());
	}

	// As the microphone: what reads the own sound but is never drawn
	// starts no sound.
	@Test
	public void anUndrawnShaderDoesNotReadTheOwnSound() {
		var engine = new FakeEngine(new FakeGlDevice(), prepare(
						"main.frag", lines(
								"#pragma se output initial=\"seed.frag\"",
								MAIN),
						"seed.frag", lines("#pragma se input soundSamples filter=nearest",
								"uniform highp sampler2D heard;", MAIN)),
				HALF_FLOATS, List.of(), new Microphone());
		assertFalse(engine.runtime.readsOwnSound());
	}

	@Test
	public void aPassThatReadsItIsDrawnInEveryFrame() {
		var mic = new Microphone();
		var engine = engine(mic, new FakeGlDevice(), HALF_FLOATS, shader(""));
		assertTrue(engine.runtime.changes().contains(Change.ALWAYS));
		mic.blocks.add(new short[MicInputListener.BLOCK]);
	}

	// One texture, two settings: a sampler each on OpenGL ES 3.0, an
	// error that names both lines on 2.0.
	@Test
	public void twoInputsOfOnePassReadTheMicrophoneEachWithItsOwnSettings()
			throws Exception {
		var both = lines(
				"#pragma se input microphoneSamples wrap=clamp",
				"uniform highp sampler2D samples;",
				"#pragma se input microphoneSamples wrap=repeat",
				"uniform highp sampler2D heard;", MAIN);
		var mic = new Microphone();
		var device = new FakeGlDevice();
		var engine = engine(mic, device, HALF_FLOATS, both);
		mic.reading.acquire();
		mic.give(0, 256);
		engine.draw(0);
		assertEquals(Wrap.CLAMP, device.unitSamplings.get(
				engine.unit("main.frag", "samples")).wrapS());
		assertEquals(Wrap.REPEAT, device.unitSamplings.get(
				engine.unit("main.frag", "heard")).wrapS());
		mic.blocks.add(new short[MicInputListener.BLOCK]);
		var es2 = engine(new Microphone(), new FakeGlDevice(),
				TargetFormats.of(2, "GL_OES_texture_half_float"), both);
		assertTrue(es2.runtime.hasFailed());
		var error = es2.diagnostics.get(es2.diagnostics.size() - 1);
		assertEquals(3, error.line());
		assertTrue(error.message(), error.message().contains("samples (main.frag:1)"));
	}

	// An initial shader drawn on reset reads the samples of this frame.
	@Test
	public void anInitialShaderReadsTheSamplesOfItsFrame() throws Exception {
		var mic = new Microphone();
		var device = new FakeGlDevice();
		var engine = new FakeEngine(device, prepare("main.frag", lines(
						"#pragma se input self frame=previous",
						"uniform sampler2D self;",
						"#pragma se output initial=\"seed.frag\"",
						MAIN),
				"seed.frag", shader("")), HALF_FLOATS, List.of(), mic);
		engine.resize(8, 4);
		mic.reading.acquire();
		mic.give(0, 256);
		engine.draw(0);
		// The silence of the build, then this frame's samples.
		assertEquals(2, device.halves.size());
		assertEquals(0, device.halves.get(1).drawn());
		mic.blocks.add(new short[MicInputListener.BLOCK]);
	}

	@Test
	public void soundRateIsTheRateTheMicrophoneIsOpenedAt() {
		var rate = new SystemSources.SoundRate();
		rate.start(new Microphone(), null);
		var out = new UniformTableTest.RecordingOutput();
		UniformTable.get("soundRate").write(new FrameInputs(), rate, out);
		assertEquals(List.of("int"), out.calls);
		assertEquals(RATE, (int) out.values.get(0)[0]);
	}

	@Test
	public void aDeviceWithoutHalfFloatsRefusesOnTheLineOfTheInput() {
		var plan = prepare("main.frag", shader("")).plan();
		assertNotNull(plan);
		var none = TargetFormats.of(2, "");
		var errors = PlanSupport.refusals(plan, none);
		assertEquals(1, errors.size());
		assertEquals(1, errors.get(0).line());
		assertTrue(errors.get(0).message(),
				errors.get(0).message().contains("OES_texture_half_float"));
		assertEquals(List.of(), PlanSupport.refusals(plan, HALF_FLOATS));
	}

	// The row is 2048 samples wide; a device whose textures are narrower
	// refuses at the line of the input, before a frame draws.
	@Test
	public void aDeviceWithNarrowerTexturesRefusesOnTheLineOfTheInput() {
		var device = new FakeGlDevice();
		device.maxTextureSize = 1024;
		var engine = engine(new Microphone(), device, HALF_FLOATS,
				shader(""));
		assertTrue(engine.runtime.hasFailed());
		var error = engine.diagnostics.get(engine.diagnostics.size() - 1);
		assertEquals(1, error.line());
		assertTrue(error.message(), error.message().contains("1024"));
	}

	// Samples that cannot be uploaded after the build made the row: said
	// at the input, as when it could not be made.
	@Test
	public void anUploadThatFailsLaterIsSaidOnTheLineOfTheInput()
			throws Exception {
		var mic = new Microphone();
		var device = new FakeGlDevice();
		var engine = engine(mic, device, HALF_FLOATS, shader(""));
		mic.reading.acquire();
		int before = engine.diagnostics.size();
		device.halvesFail = "GL_OUT_OF_MEMORY";
		mic.give(0, 1024);
		engine.draw(0);
		assertEquals(before + 1, engine.diagnostics.size());
		var error = engine.diagnostics.get(before);
		assertEquals(1, error.line());
		assertTrue(error.message(), error.message().contains(
				"cannot get its samples: GL_OUT_OF_MEMORY"));
		// Once.
		mic.give(1024, 256);
		engine.sources.update(0);
		engine.draw(0.1f);
		assertEquals(before + 1, engine.diagnostics.size());
		mic.blocks.add(new short[MicInputListener.BLOCK]);
	}

	// Of the inputs that read the samples, the one a pass that is drawn
	// has: not that of an initial shader nobody reads.
	@Test
	public void aProblemIsSaidAtAnInputThatIsDrawn() throws Exception {
		var mic = new Microphone();
		var device = new FakeGlDevice();
		// Passes go by path where nothing orders them: a.frag first.
		var engine = new FakeEngine(device, prepare(
						"main.frag", lines(
								"#pragma se output initial=\"a.frag\"",
								shader("")),
						"a.frag", shader("")),
				HALF_FLOATS, List.of(), mic);
		engine.resize(8, 4);
		mic.reading.acquire();
		int before = engine.diagnostics.size();
		device.halvesFail = "GL_OUT_OF_MEMORY";
		mic.give(0, 1024);
		engine.draw(0);
		var error = engine.diagnostics.get(before);
		assertEquals(path("main.frag"), error.file());
		assertEquals(2, error.line());
		mic.blocks.add(new short[MicInputListener.BLOCK]);
	}

	@Test
	public void aLinearFilterNeedsHalfFloatsThatFilter() {
		var linear = prepare("main.frag", shader(" filter=linear")).plan();
		var onlyFetch = TargetFormats.of(2, "GL_OES_texture_half_float");
		var errors = PlanSupport.refusals(linear, onlyFetch);
		assertEquals(1, errors.size());
		assertTrue(errors.get(0).message().contains("filter=nearest"));
		assertEquals(List.of(), PlanSupport.refusals(prepare("main.frag",
				shader("")).plan(), onlyFetch));
		assertEquals(Filter.LINEAR, linear.passes().get(0).inputs().get(0)
				.sampling().min());
		assertFalse(Sampling.PASS.equals(linear.passes().get(0).inputs().get(0)
				.sampling()));
	}

	@Test
	public void toHalfRoundsToTheNearestForEverySampleTheMicrophoneGives() {
		for (int k = -32768; k <= 32767; ++k) {
			float exact = k / 32768f;
			float rounded = half(SoundTexture.half(exact));
			// Half a unit in the last place of the half float, at most.
			float ulp = Math.max(Math.abs(exact) / 1024f, (float) Math.pow(2, -24));
			assertTrue("sample " + k, Math.abs(rounded - exact) <= ulp / 2 * 1.0001f);
		}
	}

	@Test
	public void theOwnSoundIsLeftInRedAndRightInGreenAndOpensNoMicrophone() {
		var device = new FakeGlDevice();
		var mic = new Microphone();
		var engine = engine(mic, device, HALF_FLOATS, lines(
				"#pragma se input soundSamples filter=nearest",
				"uniform highp sampler2D heard;", MAIN));
		assertTrue(engine.runtime.readsOwnSound());
		engine.runtime.setOwnSound(new SoundTexture.Samples() {
			@Override
			public long newest(@NonNull float[] left, @NonNull float[] right) {
				left[2047] = .5f;
				right[2047] = -.25f;
				return 1;
			}

			@Override
			public int rate() {
				return RATE;
			}
		});
		engine.draw(0);
		// After the silence the build made.
		var values = device.halves.get(1).values();
		assertEquals(.5f, half(values[2047 * 4]), 0f);
		assertEquals(-.25f, half(values[2047 * 4 + 1]), 0f);
		assertEquals(0, mic.opened);
	}
}
