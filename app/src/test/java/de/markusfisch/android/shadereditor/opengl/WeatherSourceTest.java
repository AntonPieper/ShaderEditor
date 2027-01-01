package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.core.util.Consumer;
import androidx.lifecycle.LifecycleOwner;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Semaphore;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.hardware.SoundPlayer;

public class WeatherSourceTest {
	private static final class Sky implements Weather {
		final List<Long> wanted = new ArrayList<>();
		// Of the place alone.
		final List<Long> sought = new ArrayList<>();
		final List<Runnable> watchers = new ArrayList<>();
		Place place;
		float rain = -1f;
		Said lack;

		@Override
		public Said lack(long millis) {
			return lack;
		}

		@Override
		public Place place() {
			return place;
		}

		@Override
		public Now at(long millis) {
			return rain < 0f ? null : new Now(millis % 86400000 / 1000f, -4f,
					rain, 2f, .5f, 3f, -1f, 800f, true);
		}

		@Override
		public void wanted(long millis, boolean weather) {
			(weather ? wanted : sought).add(millis);
		}

		@NonNull
		@Override
		public Runnable watch(@NonNull Runnable changed) {
			watchers.add(changed);
			return () -> watchers.remove(changed);
		}

		void tell() {
			new ArrayList<>(watchers).forEach(Runnable::run);
		}
	}

	private final Sky sky = new Sky();
	private final FakeGlDevice device = new FakeGlDevice();
	private final ShaderEngine engine = new ShaderEngine(new Host(), device);
	private final List<Long> due = new ArrayList<>();
	private List<ProjectDiagnostic> told = List.of();
	private Set<String> reads = Set.of();
	private int offset = 3600;
	private long nanos = 5_000_000_000L;
	// 20 seconds into a minute.
	private long millis = 1_800_000_020_000L;

	@Before
	public void show() {
		device.samples = 0;
		engine.setPacer(new ShaderEngine.Pacer() {
			@Override
			public void onPace(int fps, boolean rests) {
			}

			@Override
			public void onFrameDue(long at) {
				if (at != Change.NEVER) {
					due.add(at);
				}
			}
		});
		engine.setListener(new ShaderEngine.Listener() {
			@Override
			public void onDiagnostics(@NonNull List<ProjectDiagnostic> all) {
				told = all;
			}

			@Override
			public void onTriable(@NonNull Set<String> names) {
				reads = names;
			}

			@Override
			public void onFramesPerSecond(int fps) {
			}
		});
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
	}

	private void run(String... uniforms) {
		engine.setPlan(prepare("main.frag", "#version 300 es\n" +
				lines(uniforms) + "\nout highp vec4 color;\nvoid main() {}"),
				1f, "main.frag", null);
		frame(0);
		// It comes to rest.
		frame(0);
		frame(0);
	}

	private void frame(long later) {
		millis += later;
		nanos += later * 1000000L;
		due.clear();
		engine.drawFrame();
	}

	private Map<String, float[]> uniforms() {
		return device.draws.get(device.draws.size() - 1).uniforms();
	}

	@Test
	public void triedWeatherStandsForTheOneOutsideUntilItEnds() {
		sky.rain = 0f;
		sky.lack = Said.of(Said.Kind.WEATHER_NO_PLACE);
		run("uniform highp float weatherRain;");
		assertEquals(1, told.size());

		sky.wanted.clear();
		engine.tryOut(Tried.of(new Weather.Now(0, 10, 4, 0, 1, 6, 0, 8000,
				false), 0, false));
		frame(0);
		assertEquals(4f, uniforms().get("weatherRain")[0], 0f);
		assertEquals("nothing is missing", 0, told.size());
		// Also once a minute turned, and without a question to a server.
		frame(61_000);
		assertEquals(4f, uniforms().get("weatherRain")[0], 0f);
		assertEquals(0, sky.wanted.size());

		engine.tryOut(Tried.NONE);
		frame(0);
		assertEquals(0f, uniforms().get("weatherRain")[0], 0f);
		assertEquals(1, told.size());
		assertEquals(1, sky.wanted.size());
	}

	@Test
	public void whatIsReadOfTheWeatherIsTold() {
		run("uniform highp float weatherRain;", "uniform vec2 location;",
				"uniform vec2 weatherWind;", "uniform highp float time;");
		assertEquals(Set.of("weatherRain", "weatherWind"), reads);
		// Another screen that the same engine draws on, as after a turn.
		reads = Set.of();
		engine.onHidden();
		frame(0);
		assertEquals(Set.of("weatherRain", "weatherWind"), reads);
		run("uniform highp float time;");
		assertEquals(Set.of(), reads);
	}

	@Test
	public void aSoundThatReadsWeatherTellsItToo()
			throws ReflectiveOperationException {
		// Its thread stops at its context: what it reads is known before.
		var sound = ShaderEngine.class.getDeclaredField("sound");
		sound.setAccessible(true);
		sound.set(engine, new EngineSound(new Host(), new EngineInputs(),
				() -> new SoundContext() {
					@NonNull
					@Override
					public GlDevice device() {
						return new FakeGlDevice();
					}

					@Override
					public int open() {
						new Semaphore(0).acquireUninterruptibly();
						return 0;
					}

					@Override
					public void close() {
					}
				}, () -> { }, why -> { }));
		engine.setPlan(prepare("main.frag", "#version 300 es\n" +
				"#pragma se sound \"s.frag\"\nout highp vec4 color;\n" +
				"void main() {}", "s.frag",
				"uniform highp float weatherRain;\nvoid main() {}"),
				1f, "main.frag", null);
		frame(0);
		frame(0);
		assertEquals(Set.of("weatherRain"), reads);
	}

	@Test
	public void withoutWeatherItIsAMildDryClearCalmDay() {
		run("uniform highp float weatherAge;", "uniform highp float weatherRain;",
				"uniform highp float weatherTemperature;",
				"uniform highp float weatherVisibility;");
		assertEquals(-1f, uniforms().get("weatherAge")[0], 0f);
		assertEquals(0f, uniforms().get("weatherRain")[0], 0f);
		assertEquals(15f, uniforms().get("weatherTemperature")[0], 0f);
		assertEquals(100000f, uniforms().get("weatherVisibility")[0], 0f);
	}

	@Test
	public void aPictureThatRestsIsDrawnOnceAMinute() {
		sky.place = new Weather.Place(1f, 2f);
		sky.rain = 1f;
		run("uniform highp float weatherRain;");
		assertEquals(1f, uniforms().get("weatherRain")[0], 0f);
		assertEquals("only when the minute turns",
				List.of(nanos + 40_000_000_000L), due);
		sky.rain = 2f;
		// For something else, within the minute.
		frame(39999);
		assertEquals(1, sky.wanted.size());
		frame(1);
		assertEquals(2f, uniforms().get("weatherRain")[0], 0f);
		assertEquals(2, sky.wanted.size());
	}

	@Test
	public void withoutAPlaceItIsNotDrawnAgain() {
		run("uniform highp float weatherRain;");
		assertEquals(List.of(), due);
	}

	// The next try hangs on it.
	@Test
	public void aPlaceSetStartsTheMinutesAlsoWithoutAnAnswer() {
		run("uniform highp float weatherRain;");
		sky.place = new Weather.Place(1f, 2f);
		sky.tell();
		assertEquals(List.of(nanos), due);
		frame(0);
		assertEquals(List.of(nanos + 40_000_000_000L), due);
		sky.place = null;
		sky.tell();
		frame(0);
		assertEquals(List.of(), due);
	}

	@Test
	public void aPlaceThatStandsIsNotDrawnAgain() {
		sky.place = new Weather.Place(1f, 2f);
		run("uniform highp vec3 location;");
		assertEquals(List.of(), due);
	}

	@Test
	public void anAnswerWakesItAtOnce() {
		run("uniform highp float weatherRain;");
		due.clear();
		sky.rain = 7f;
		sky.tell();
		assertEquals(List.of(nanos), due);
		frame(0);
		assertEquals(7f, uniforms().get("weatherRain")[0], 0f);
	}

	@Test
	public void outOfSightNothingIsAskedFor() {
		run("uniform highp float weatherRain;");
		int before = sky.wanted.size();
		engine.onHidden();
		millis += 7200000;
		sky.tell();
		assertEquals(before, sky.wanted.size());
	}

	@Test
	public void toSavePowerNothingIsAskedFor() {
		var sources = new UniformSources(new Host());
		sources.rest(true, false);
		var source = sources.start(WeatherSource.KEY);
		sky.rain = 1f;
		source.update(0);
		assertEquals("what is known is read", 1f, source.now.rain(), 0f);
		assertEquals(0, sky.wanted.size());
		sources.rest(false, false);
		millis += 60000;
		source.update(0);
		assertEquals(1, sky.wanted.size());
	}

	@Test
	public void thePlaceAloneAsksForNoWeather() {
		run("uniform highp vec3 location;");
		assertEquals(0, sky.wanted.size());
		assertEquals("where the phone is", 1, sky.sought.size());
		assertArrayEquals("the time zone's", new float[]{0f, 15f, 0f},
				uniforms().get("location"), 0f);
		sky.place = new Weather.Place(-18.1f, 180f);
		sky.tell();
		frame(0);
		assertArrayEquals(new float[]{-18.1f, 180f, 1f},
				uniforms().get("location"), 0f);
	}

	// Kiritimati is 14 hours ahead and lies west of Greenwich.
	@Test
	public void aTimeZoneBeyondTheDateLineIsWestOfIt() {
		offset = 14 * 3600;
		run("uniform highp vec3 location;");
		assertEquals(-150f, uniforms().get("location")[1], 0f);
	}

	private List<String> said() {
		var said = new ArrayList<String>();
		for (var problem : told) {
			said.add(problem.location() + " " + problem.said().kind());
		}
		return said;
	}

	@Test
	public void whatIsMissingIsSaidAtTheFirstLineThatReadsIt() {
		sky.lack = Said.of(Said.Kind.WEATHER_NO_PLACE);
		run("// uniform float weatherSnow;", "uniform highp float time;",
				"uniform highp float weatherRain;",
				"uniform highp vec2 weatherWind;");
		assertEquals(List.of("main.frag:4 WEATHER_NO_PLACE"), said());
		// Edited: the line moved.
		run("uniform highp float weatherRain;");
		assertEquals(List.of("main.frag:2 WEATHER_NO_PLACE"), said());

		sky.lack = Said.of(Said.Kind.WEATHER_OLD, "yesterday");
		sky.tell();
		frame(0);
		assertEquals(List.of("main.frag:2 WEATHER_OLD"), said());
		sky.lack = null;
		sky.tell();
		frame(0);
		assertEquals(List.of(), said());
	}

	// Its longitude is the time zone's, which is all right.
	@Test
	public void thePlaceAloneMissesNothing() {
		sky.lack = Said.of(Said.Kind.WEATHER_NO_PLACE);
		run("uniform highp vec3 location;");
		assertEquals(List.of(), said());
	}

	@Test
	public void aShaderThatStopsWatchesNoMore() {
		var sources = new UniformSources(new Host());
		sources.start(WeatherSource.KEY);
		sources.start(WeatherSource.PLACE);
		assertEquals(2, sky.watchers.size());
		sources.stop();
		assertTrue(sky.watchers.isEmpty());
	}

	private final class Host implements EngineHost {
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

		@NonNull
		@Override
		public Weather weather() {
			return sky;
		}

		@NonNull
		@Override
		public SoundPlayer.Opener speaker() {
			return new SoundPlayer.Opener() {
				@Override
				public int rate() {
					return 48000;
				}

				@Override
				public SoundPlayer.Speaker open(
						@NonNull Consumer<SoundPlayer.Loss> lost) {
					return null;
				}
			};
		}

		@Override
		public int soundRate() {
			return 48000;
		}

		@Override
		public long nanoTime() {
			return nanos;
		}

		@NonNull
		@Override
		public WallClock wallClock() {
			return new WallClock() {
				@Override
				public long millis() {
					return millis;
				}

				@Override
				public int utcOffset(long at) {
					return offset;
				}
			};
		}
	}
}
