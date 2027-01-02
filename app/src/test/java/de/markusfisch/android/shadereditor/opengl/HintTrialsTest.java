package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.opengl.GLES20;

import androidx.annotation.NonNull;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// How often a build compiles a changed text for a hint: each is a whole
// compile on the thread that draws.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23, shadows = HintTrialsTest.Driver.class)
public class HintTrialsTest {
	private static final String WRONG = "float s = 2;";
	private static final String CURED = "float s = 2.0;";
	private static final String TAIL = lines(
			"#include \"common.glsl\"",
			"void main() { gl_FragColor = vec4(s); }");

	// Refuses a text with WRONG in it, at its line.
	@Implements(GLES20.class)
	public static class Driver {
		static final Map<Integer, String> texts = new HashMap<>();
		// The texts compiled, in order.
		static final List<String> compiled = new ArrayList<>();
		static String extensions;
		private static int names;

		@Implementation
		protected static String glGetString(int name) {
			return name == GLES20.GL_EXTENSIONS ? extensions : "";
		}

		@Implementation
		protected static int glCreateShader(int type) {
			return ++names;
		}

		@Implementation
		protected static int glCreateProgram() {
			return ++names;
		}

		@Implementation
		protected static void glShaderSource(int shader, String text) {
			texts.put(shader, text);
		}

		@Implementation
		protected static void glCompileShader(int shader) {
			compiled.add(texts.get(shader));
		}

		@Implementation
		protected static void glGetShaderiv(int shader, int name,
				int[] values, int offset) {
			values[offset] = texts.get(shader).contains(WRONG) ? 0 : 1;
		}

		@Implementation
		protected static void glGetProgramiv(int program, int name,
				int[] values, int offset) {
			values[offset] = name == GLES20.GL_ACTIVE_UNIFORMS ? 0 : 1;
		}

		@Implementation
		protected static String glGetShaderInfoLog(int shader) {
			String text = texts.get(shader);
			return "ERROR: 0:" + text.substring(0, text.indexOf(WRONG))
					.split("\n", -1).length + ": wrong";
		}

		static int trials() {
			int trials = 0;
			for (String text : compiled) {
				trials += text.contains(CURED) ? 1 : 0;
			}
			return trials;
		}
	}

	private final GlDevice device = new GlDevice();
	// How many passes the hint is asked about and has no cure to try for.
	private int withoutTrial;

	@Before
	public void begin() {
		device.setCompileHint((source, sourceMap, line, trial) -> {
			if (withoutTrial-- > 0) {
				return null;
			}
			return trial.firstErrorLine(source.replace(WRONG, CURED)) > line
					? ProjectDiagnostic.error("hint") : null;
		});
	}

	// The messages of a build of four passes that include one file.
	@NonNull
	private List<ProjectDiagnostic> build(boolean tells) {
		Driver.texts.clear();
		Driver.compiled.clear();
		Driver.extensions = tells
				? "GL_KHR_parallel_shader_compile" : "GL_OES_one";
		device.createContextResources(2);
		var preparation = prepare("common.glsl", WRONG + "\n",
				"a.frag", TAIL, "b.frag", "// b\n" + TAIL,
				"c.frag", "// c\n" + TAIL,
				"main.frag", lines(
						"#pragma se input \"a.frag\"", "uniform sampler2D a;",
						"#pragma se input \"b.frag\"", "uniform sampler2D b;",
						"#pragma se input \"c.frag\"", "uniform sampler2D c;") +
						TAIL);
		assertEquals(4, preparation.plan().passes().size());
		var errors = new ArrayList<ProjectDiagnostic>();
		assertNull(PlanRuntime.link(device,
				new PlanShader(preparation, 1f, ""), null,
				TargetFormats.of(2, ""), () -> false, errors));
		return errors;
	}

	private static long hints(@NonNull List<ProjectDiagnostic> errors) {
		return errors.stream().filter(error ->
				error.message().equals("hint")).count();
	}

	@Test
	public void aBuildTriesOneCureHoweverManyPassesFail() {
		for (boolean tells : new boolean[]{false, true}) {
			// Each build has its own.
			for (int i = 0; i < 2; ++i) {
				var errors = build(tells);
				assertEquals(1, Driver.trials());
				assertEquals(5, errors.size());
				assertEquals("hint", errors.get(1).message());
				assertEquals(1, hints(errors));
			}
		}
	}

	@Test
	public void aPassWithNothingToTryLeavesItToTheNext() {
		withoutTrial = 2;
		var errors = build(false);
		assertEquals(1, Driver.trials());
		assertEquals("hint", errors.get(3).message());
		assertEquals(1, hints(errors));
	}
}
