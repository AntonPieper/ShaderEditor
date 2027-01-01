package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;
import androidx.lifecycle.LifecycleOwner;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.hardware.FakeSensors;
import de.markusfisch.android.shadereditor.hardware.MicInputListener;
import de.markusfisch.android.shadereditor.hardware.SensorRegistry;
import de.markusfisch.android.shadereditor.hardware.Song;
import de.markusfisch.android.shadereditor.hardware.SoundPlayer;
import de.markusfisch.android.shadereditor.project.Preparation;

// An engine on a fake device, and shaders with a past to draw in it.
abstract class StateFixture {
	static final long SECOND = 1000000000L;
	// One number a channel that 8 bits, half floats and floats all hold
	// apart; a float target holds more.
	static final float[] BYTES = {0f, 1f / 255, 128f / 255, 1f};
	static final float[] HALVES = {-65504f, 0x1p-24f, 1.5f,
			Float.NEGATIVE_INFINITY};
	static final float[] FLOATS = {Float.MIN_VALUE, -0f, 1.1f,
			Float.intBitsToFloat(0x7fc12345)};

	final FakeGlDevice device = new FakeGlDevice();
	long now = 5 * SECOND;
	ShaderEngine engine;
	int glesVersion = 3;
	// The sensors of the device, for an engine made after it is set.
	SensorRegistry phone = new FakeSensors();
	// Of a test that needs one; and whether the host has notifications.
	@Nullable
	Context context;
	boolean notifications = true;
	boolean battery = true;
	// The microphone, what the phone plays, the loudspeaker and the decoder
	// of a test that needs them.
	@Nullable
	MicInputListener.Opener microphone;
	@Nullable
	MicInputListener.Opener playback;
	@Nullable
	SoundPlayer.Opener speaker;
	@Nullable
	Song.Opener songs;
	Executor encoder = Runnable::run;
	// Once a frame, after its time was taken and before its sources are
	// asked.
	Runnable meanwhile = () -> {
	};

	StateFixture() {
		device.extensions = "GL_OES_texture_half_float " +
				"GL_EXT_color_buffer_half_float GL_EXT_color_buffer_float";
		engine = engine();
	}

	// What a panel does as it opens or closes, and a host that comes back.
	void control(@NonNull String head) {
		engine.continuePlan(sim(head), 1f, "main.frag", List.of(), null);
	}

	// sim.frag reads its own last frame and says its frame, main.frag
	// shows it.
	@NonNull
	Preparation sim(@NonNull String head) {
		return prepare("main.frag", lines("#pragma se input \"sim.frag\"",
						"uniform sampler2D sim;", "uniform highp int frame;",
						"void main() { gl_FragColor = texture2D(sim, vec2(0.0))" +
								" * float(frame); }"),
				"sim.frag", past(head));
	}

	@NonNull
	static String past(@NonNull String head) {
		return lines(head, "#pragma se input self frame=previous",
				"uniform sampler2D self;",
				"uniform vec3 state;",
				"uniform float startRandom;",
				"uniform float time;",
				"uniform highp int frame;",
				"void main() { gl_FragColor = texture2D(self, vec2(0.0))" +
						" + vec4(startRandom + time + float(frame)); }");
	}

	// startRandom, time and frame of the last draw of a pass with a past.
	@NonNull
	float[] last(@NonNull String ignored) {
		var draw = device.draws.get(lastPast(1));
		return new float[]{draw.uniforms().get("startRandom")[0],
				draw.uniforms().get("time")[0],
				draw.uniforms().get("frame")[0]};
	}

	int lastPast(int fromEnd) {
		for (int i = device.draws.size() - 1; i >= 0; --i) {
			if (unit(device.draws.get(i), "self") > -1 && --fromEnd == 0) {
				return i;
			}
		}
		throw new AssertionError("no draw of a pass with a past");
	}

	int drawsOf(@NonNull String sampler, int from) {
		int count = 0;
		for (var draw : device.draws.subList(from, device.draws.size())) {
			count += unit(draw, sampler) > -1 ? 1 : 0;
		}
		return count;
	}

	int unit(@NonNull FakeGlDevice.Draw draw, @NonNull String sampler) {
		var program = device.programs.get(draw.program());
		return program == null ? -1 : program.getTextureUnit(sampler);
	}

	// The texture the last draw read through sampler.
	int readBy(@NonNull String sampler) {
		for (int i = device.draws.size() - 1; i >= 0; --i) {
			int unit = unit(device.draws.get(i), sampler);
			if (unit > -1) {
				return device.draws.get(i).units().get(unit);
			}
		}
		throw new AssertionError(sampler);
	}

	// The texture the last draw of the pass with sampler drew into.
	int output(@NonNull String sampler) {
		for (int i = device.draws.size() - 1; i >= 0; --i) {
			if (unit(device.draws.get(i), sampler) > -1) {
				return device.draws.get(i).target();
			}
		}
		throw new AssertionError(sampler);
	}

	// What the surface was drawn from last.
	@Nullable
	float[] presented() {
		var draw = device.draws.get(device.draws.size() - 1);
		assertEquals(0, draw.framebuffer());
		return device.texels.get(draw.units().values().iterator().next());
	}

	// The view a turn makes goes on with the engine and its context.
	@NonNull
	ShaderEngine turn() {
		return turn(4, 8);
	}

	@NonNull
	ShaderEngine turn(int width, int height) {
		engine.endScreen();
		engine.leaveScreen();
		now += SECOND;
		engine.onSurfaceChanged(width, height);
		return engine;
	}

	// What it kept is read on another thread, which then asks for a frame, as
	// this one may for other reasons. Held until the frame that asked is
	// over, so it is always the next one that draws the new build.
	static void awaitKept(@NonNull ShaderEngine engine)
			throws Exception {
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
		try {
			engine.drawFrame();
		} finally {
			over.countDown();
		}
		assertTrue("nothing was read, or nobody told",
				ready.await(30, TimeUnit.SECONDS));
		engine.setRenderRequester(null);
	}

	void frames(int count) {
		for (int i = 0; i < count; ++i) {
			frame();
		}
	}

	// The texture the last draw of the pass read as its previous frame.
	int readBySim() {
		var draw = device.draws.get(lastPast(1));
		return draw.units().get(unit(draw, "self"));
	}

	// The texture it drew last.
	int completed() {
		return device.draws.get(lastPast(1)).target();
	}

	float value(@NonNull String uniform) {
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
	float[] write(@NonNull String format, int texture) {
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

	static void assertTexels(@NonNull String format,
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

	void show(@NonNull Preparation preparation, int frames) {
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		engine.setPlan(preparation, 1f, "main.frag", null);
		for (int i = 0; i < frames; ++i) {
			frame();
		}
		assertNotEquals(0, device.draws.size());
	}

	// A quarter of a second after the frame before.
	void frame() {
		engine.drawFrame();
		now += SECOND / 4;
	}

	void pause() {
		engine.keepState();
		engine.onHidden();
		now += 60 * SECOND;
	}

	void resume() {
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		frame();
	}

	@NonNull
	ShaderEngine engine() {
		return new ShaderEngine(host(), device);
	}

	@NonNull
	EngineHost host() {
		return new EngineHost() {
			@NonNull
			@Override
			public Context context() {
				if (context == null) {
					throw new UnsupportedOperationException();
				}
				return context;
			}

			// Without a context a phone that plays nothing, but has a rate.
			@NonNull
			@Override
			public SoundPlayer.Opener speaker() {
				return speaker != null ? speaker : context != null ? EngineHost.super.speaker()
						: new SoundPlayer.Opener() {
					@Override
					public int rate() {
						return 48000;
					}

					@Nullable
					@Override
					public SoundPlayer.Speaker open(
							@NonNull Consumer<SoundPlayer.Loss> lost) {
						return null;
					}
				};
			}

			@NonNull
			@Override
			public MicInputListener.Opener microphone() {
				return microphone != null ? microphone
						: EngineHost.super.microphone();
			}

			@NonNull
			@Override
			public MicInputListener.Opener playback() {
				return playback != null ? playback
						: EngineHost.super.playback();
			}

			@NonNull
			@Override
			public Song.Opener songs() {
				return songs != null ? songs : EngineHost.super.songs();
			}

			@Override
			public boolean hasNotifications() {
				return notifications;
			}

			@NonNull
			@Override
			public Executor thumbnailEncoder() {
				return encoder;
			}

			@Override
			public boolean hasBattery() {
				return battery;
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
				return () -> {
					meanwhile.run();
					return 0;
				};
			}

			@NonNull
			@Override
			public SensorRegistry sensors() {
				return phone;
			}
		};
	}
}
