package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.opengl.GLES20;
import android.view.MotionEvent;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// The frame uniforms as upstream's renderer computes them, against
// EngineInputs and the UniformTable writers. Each formula of Upstream is
// copied from upstream ff323ae1c, opengl/BuiltinUniforms.java unless
// another file is named, at the lines given.
public class UniformValuesAsUpstreamTest {
	private static final long SECOND = 1000000000L;
	private static final float PERIOD = 2.5f;

	// Name, type of the declaration, and upstream's name for the value.
	private static final Object[][] UNIFORMS = {
			{"time", GLES20.GL_FLOAT, "time"},
			{"second", GLES20.GL_INT, "second"},
			{"subsecond", GLES20.GL_FLOAT, "subsecond"},
			{"frame", GLES20.GL_INT, "frame"},
			{"ftime", GLES20.GL_FLOAT, "ftime"},
			{"resolution", GLES20.GL_FLOAT_VEC2, "resolution"},
			{"touch", GLES20.GL_FLOAT_VEC2, "touch"},
			{"touchStart", GLES20.GL_FLOAT_VEC2, "touchStart"},
			{"mouse", GLES20.GL_FLOAT_VEC2, "mouse"},
			{"mouse", GLES20.GL_FLOAT_VEC4, "shaderToyMouse"},
			{"pointerCount", GLES20.GL_INT, "pointerCount"},
			{"pointers", GLES20.GL_FLOAT_VEC3, "pointers"},
			{"offset", GLES20.GL_FLOAT_VEC2, "offset"},
	};

	@Test
	public void frameUniformsAreUpstreamsThroughATouch() {
		// 1917 * .5 rounds up: resolution as upstream's :111–112.
		var fork = new EngineInputs();
		fork.resize(1080, 1917);
		fork.restart(.5f, 0L);
		var upstream = new Upstream(1080, 1917, .5f, 0L);

		// Before any touch.
		compare(fork, upstream, SECOND / 2);
		// The frame a touch began in: w of mouse is positive.
		touch(fork, upstream, MotionEvent.ACTION_DOWN, 100.4f, 200.6f, 7f);
		compare(fork, upstream, SECOND + SECOND / 4);
		// The frame after: w is negative.
		compare(fork, upstream, 2 * SECOND);
		// Two fingers, and the wallpaper scrolled; ftime wrapped.
		touch(fork, upstream, MotionEvent.ACTION_MOVE,
				300f, 400f, 8f, 500.5f, 1900f, 9f);
		fork.postOffset(.25f, .5f);
		upstream.updateOffset(.25f, .5f);
		compare(fork, upstream, 3 * SECOND + SECOND * 7 / 10);
		// Ended: z of mouse is negative. Not as upstream: this frame still
		// has the finger where it lifted (SPEC 7), the next none.
		touch(fork, upstream, MotionEvent.ACTION_UP, 510f, 1910f, 9f);
		compare(fork, upstream, 4 * SECOND, 1);
		compare(fork, upstream, 4 * SECOND + SECOND / 2);
		// Down and up between two frames.
		touch(fork, upstream, MotionEvent.ACTION_DOWN, 20f, 30f, 5f);
		touch(fork, upstream, MotionEvent.ACTION_UP, 25f, 35f, 5f);
		compare(fork, upstream, 5 * SECOND, 1);
		// More fingers than pointers holds.
		touch(fork, upstream, MotionEvent.ACTION_DOWN, 1f, 2f, 3f);
		var eleven = new float[33];
		for (int i = 0; i < eleven.length; ++i) {
			eleven[i] = i * 10f;
		}
		touch(fork, upstream, MotionEvent.ACTION_MOVE, eleven);
		compare(fork, upstream, 6 * SECOND);
	}

	// ShaderSourcePreparer.java:28–30 and :117–135: the first #define
	// of digits and dots counts; one that is not positive and finite
	// gives 3 seconds. Not in this table, and not as upstream: a period
	// that is not a number, such as 1..2, fails the build; and comments
	// count for nothing (SPEC 3), so "#define FTIME_PERIOD 4.0 // s" is
	// 4 and a #define inside a comment is none.
	@Test
	public void ftimePeriodIsUpstreams() {
		for (String text : new String[]{
				"void main() {}",
				"#define FTIME_PERIOD 2.5\nvoid main() {}",
				"#define FTIME_PERIOD .5\nvoid main() {}",
				"#define FTIME_PERIOD 12\nvoid main() {}",
				"#define FTIME_PERIOD 0\nvoid main() {}",
				"#define FTIME_PERIOD 0.0\nvoid main() {}",
				"#define FTIME_PERIOD " + "9".repeat(50) + "\nvoid main() {}",
				"#define FTIME_PERIOD (2.0 * 2.0)\n" +
						"#define FTIME_PERIOD 5.0\nvoid main() {}",
				"#define FTIME_PERIOD 5.0\n" +
						"#define FTIME_PERIOD 6.0\nvoid main() {}",
				"#define\tFTIME_PERIOD\t4.0\t\nvoid main() {}",
				"precision mediump float;\n" +
						"#define FTIME_PERIOD 1.5\nvoid main() {}",
		}) {
			var errors = new ArrayList<ProjectDiagnostic>();
			var plan = TestProjects.plan("main.frag", text);
			var source = PlanSource.of(plan.programs().get(plan.output()), 100,
					errors);
			assertTrue(text + errors, errors.isEmpty());
			assertEquals(text, Upstream.parseFTime(text), source.fTimeMax(),
					0f);
		}
	}

	// BuiltinSystemUniforms.java:136–163: date.w is the calendar's second
	// of the day with the fraction, and goes on in every frame; daytime is
	// the hour, minute and second. Not as upstream: there the calendar is
	// asked a second after the last time, here when the second turns.
	@Test
	public void dateAndDaytimeAreUpstreams() {
		long[] wall = {1_800_000_000_125L};
		var clock = new SystemSources.Clock(() -> wall[0]);
		var then = Calendar.getInstance();
		then.setTimeInMillis(wall[0]);
		clock.update(0);
		float secondOfDay = clock.secondOfDay;
		assertEquals(Upstream.secondOfDay(then), secondOfDay, 0f);
		// :140–142: the month from 0.
		assertArrayEquals(new float[]{then.get(Calendar.YEAR),
				then.get(Calendar.MONTH), then.get(Calendar.DAY_OF_MONTH)},
				new float[]{clock.year, clock.month, clock.day}, 0f);
		float whole = clock.hour * 3600f + clock.minute * 60f + clock.second;
		// Up to 1: late in the day a float is 1/128 s apart, so a
		// fraction of .996 or more rounds to the next whole second.
		assertTrue(secondOfDay - whole >= 0f && secondOfDay - whole <= 1f);
		wall[0] += 750;
		clock.update(0);
		var date = write(UniformTable.get("date"), null, clock);
		var daytime = write(UniformTable.get("daytime"), null, clock);
		// :156–158.
		assertArrayEquals(new float[]{clock.year, clock.month, clock.day,
				secondOfDay + .75f}, date, .02f);
		// :149–151.
		assertArrayEquals(new float[]{clock.hour, clock.minute,
				clock.second}, daytime, 0f);
	}

	private static void touch(@NonNull EngineInputs fork,
			@NonNull Upstream upstream, int action, float... pointers) {
		int count = Math.min(pointers.length / 3, FrameInputs.MAX_POINTERS);
		var touch = new Touch(action, pointers, count);
		fork.post(touch);
		upstream.updateTouch(touch, pointers.length / 3);
	}

	// One frame of both at now, uniform by uniform.
	private static void compare(@NonNull EngineInputs fork,
			@NonNull Upstream upstream, long now) {
		compare(fork, upstream, now, 0);
	}

	// lifted: the fingers only the fork still has.
	private static void compare(@NonNull EngineInputs fork,
			@NonNull Upstream upstream, long now, int lifted) {
		var in = fork.capture(now, PERIOD);
		assertEquals(lifted, in.lifted);
		var expected = upstream.bindFrameUniforms(now, PERIOD);
		for (Object[] row : UNIFORMS) {
			String name = (String) row[0];
			var declared = new GlUniform(name, (int) row[1],
					name.equals("pointers") ? FrameInputs.MAX_POINTERS : 1, 0);
			var def = UniformTable.get(name).fitting(declared);
			if (lifted > 0 && name.startsWith("pointer")) {
				continue;
			}
			assertArrayEquals(row[2] + " at " + now,
					expected.get((String) row[2]), write(def, in, null),
					1e-4f);
		}
	}

	@NonNull
	private static float[] write(@NonNull UniformDef def,
			FrameInputs in, UniformSource source) {
		var out = new UniformTableTest.RecordingOutput();
		def.write(in != null ? in : new FrameInputs(), source, out);
		return out.values.isEmpty() ? new float[0] : out.values.get(0);
	}

	// Upstream's BuiltinUniforms, the part that makes the frame
	// uniforms, with a Touch for the MotionEvent.
	private static final class Upstream {
		private static final Pattern PATTERN_FTIME = Pattern.compile(
				"^#define[ \\t]+FTIME_PERIOD[ \\t]+([0-9.]+)[ \\t]*$",
				Pattern.MULTILINE);

		final float quality;
		final float[] resolution = new float[]{0, 0};
		final float[] touch = new float[]{0, 0};
		final float[] touchStart = new float[]{0, 0};
		final float[] mouse = new float[]{0, 0};
		final float[] shaderToyMouse = new float[]{0, 0, 0, 0};
		final float[] pointers = new float[FrameInputs.MAX_POINTERS * 3];
		final float[] offset = new float[]{0, 0};
		final long startTime;
		int pointerCount;
		int frameNum;
		boolean touchBegan;

		// :99–114.
		Upstream(int width, int height, float quality, long now) {
			this.quality = quality;
			startTime = now;
			resolution[0] = Math.round(width * quality);
			resolution[1] = Math.round(height * quality);
		}

		// ShaderSourcePreparer.java:117–135.
		static float parseFTime(@NonNull String source) {
			Matcher matcher = PATTERN_FTIME.matcher(source);
			if (matcher.find()) {
				try {
					float value = Float.parseFloat(matcher.group(1));
					if (value > 0f && value < Float.POSITIVE_INFINITY) {
						return value;
					}
				} catch (NumberFormatException e) {
					// The default, as upstream.
				}
			}
			return 3f;
		}

		// :126–160; count is e.getPointerCount().
		void updateTouch(@NonNull Touch e, int count) {
			float[] p = e.pointers();
			float x = p[0] * quality;
			float y = p[1] * quality;
			touch[0] = x;
			touch[1] = resolution[1] - y;
			mouse[0] = x / resolution[0];
			mouse[1] = 1 - y / resolution[1];
			shaderToyMouse[0] = touch[0];
			shaderToyMouse[1] = touch[1];
			switch (e.action()) {
				case MotionEvent.ACTION_DOWN:
					touchStart[0] = touch[0];
					touchStart[1] = touch[1];
					shaderToyMouse[2] = touch[0];
					touchBegan = true;
					break;
				case MotionEvent.ACTION_UP:
				case MotionEvent.ACTION_CANCEL:
					shaderToyMouse[2] = -Math.abs(shaderToyMouse[2]);
					pointerCount = 0;
					return;
				default:
					break;
			}
			pointerCount = Math.min(count, pointers.length / 3);
			for (int i = 0, o = 0; i < pointerCount; ++i) {
				pointers[o++] = p[i * 3] * quality;
				pointers[o++] = resolution[1] - p[i * 3 + 1] * quality;
				pointers[o++] = p[i * 3 + 2];
			}
		}

		// BuiltinSystemUniforms.java:143–146.
		static float secondOfDay(@NonNull Calendar calendar) {
			return calendar.get(Calendar.HOUR_OF_DAY) * 3600f +
					calendar.get(Calendar.MINUTE) * 60f +
					calendar.get(Calendar.SECOND) +
					calendar.get(Calendar.MILLISECOND) / 1000f;
		}

		// :162–165.
		void updateOffset(float x, float y) {
			offset[0] = x;
			offset[1] = y;
		}

		// :175, :211–247 and endFrame() :196–198; both declarations of
		// mouse, so touchBegan is read once.
		@NonNull
		Map<String, float[]> bindFrameUniforms(long now, float fTimeMax) {
			float delta = (now - startTime) / 1000000000f;
			var values = new HashMap<String, float[]>();
			values.put("time", new float[]{delta});
			values.put("second", new float[]{(int) delta});
			values.put("subsecond", new float[]{delta - (int) delta});
			values.put("frame", new float[]{frameNum});
			values.put("ftime", new float[]{
					(delta % fTimeMax) / fTimeMax * 2f - 1f});
			values.put("resolution", resolution.clone());
			values.put("touch", touch.clone());
			values.put("touchStart", touchStart.clone());
			if (touchBegan) {
				touchBegan = false;
				shaderToyMouse[3] = touchStart[1];
			} else {
				shaderToyMouse[3] = -touchStart[1];
			}
			values.put("shaderToyMouse", shaderToyMouse.clone());
			values.put("mouse", mouse.clone());
			values.put("pointerCount", new float[]{pointerCount});
			float[] written = new float[pointerCount * 3];
			System.arraycopy(pointers, 0, written, 0, written.length);
			values.put("pointers", written);
			values.put("offset", offset.clone());
			++frameNum;
			return values;
		}
	}
}
