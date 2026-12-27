package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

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
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// What GlDevice asks a driver for while it makes a program, and that
// nothing is left of one that fails or is dropped.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23, shadows = GlDeviceProgramsTest.Driver.class)
public class GlDeviceProgramsTest {
	@Implements(GLES20.class)
	public static class Driver {
		static final List<String> calls = new ArrayList<>();
		// Shaders by the number of their type, and programs.
		static final Set<Integer> live = new HashSet<>();
		static String extensions;
		static String fails;
		// Null when the driver does not know the question.
		static Boolean made;
		private static int names;

		@Implementation
		protected static String glGetString(int name) {
			return name == GLES20.GL_EXTENSIONS ? extensions : "";
		}

		@Implementation
		protected static int glCreateShader(int type) {
			return create(type == GLES20.GL_VERTEX_SHADER
					? "vertex" : "fragment");
		}

		@Implementation
		protected static int glCreateProgram() {
			return create("program");
		}

		private static int create(@NonNull String what) {
			calls.add(what);
			if ((what + " name").equals(fails)) {
				return 0;
			}
			live.add(++names);
			return names;
		}

		@Implementation
		protected static void glCompileShader(int shader) {
			calls.add("compile");
		}

		@Implementation
		protected static void glLinkProgram(int program) {
			calls.add("link");
		}

		@Implementation
		protected static void glGetShaderiv(int shader, int name,
				int[] values, int offset) {
			calls.add("compiled?");
			// A vertex shader is made first.
			boolean isVertex = shader % 3 == 1;
			values[offset] = (isVertex ? "vertex" : "fragment").equals(fails)
					? 0 : 1;
		}

		@Implementation
		protected static void glGetProgramiv(int program, int name,
				int[] values, int offset) {
			if (name == GLES20.GL_LINK_STATUS) {
				calls.add("linked?");
				values[offset] = "link".equals(fails) ? 0 : 1;
			} else if (name == GLES20.GL_ACTIVE_UNIFORMS) {
				calls.add("uniforms?");
			} else if (made != null) {
				values[offset] = made ? 1 : 0;
			}
		}

		@Implementation
		protected static String glGetShaderInfoLog(int shader) {
			assertTrue(live.contains(shader));
			return "ERROR: 0:1: wrong";
		}

		@Implementation
		protected static String glGetProgramInfoLog(int program) {
			assertTrue(live.contains(program));
			return "ERROR: wrong";
		}

		@Implementation
		protected static void glDeleteShader(int shader) {
			delete(shader);
		}

		@Implementation
		protected static void glDeleteProgram(int program) {
			delete(program);
		}

		private static void delete(int name) {
			if (name != 0) {
				calls.add("delete");
				assertTrue("deleted twice", live.remove(name));
			}
		}
	}

	private static final String[] FAILURES = {"vertex name", "vertex",
			"fragment name", "fragment", "program name", "link"};

	private final GlDevice device = new GlDevice();

	@Before
	public void begin() {
		Driver.extensions = "GL_OES_one";
		Driver.made = false;
		Driver.fails = null;
		device.createContextResources(2);
		forget();
	}

	private void forget() {
		Driver.calls.clear();
		Driver.live.clear();
		Driver.names = 0;
	}

	private void tells() {
		Driver.extensions = "GL_OES_one GL_KHR_parallel_shader_compile";
		device.createContextResources(2);
		forget();
	}

	@NonNull
	private GlDevice.Started start() {
		return device.startProgram("vertex", null, "fragment", null);
	}

	// The order every Android driver was asked in before.
	@Test
	public void aDriverThatDoesNotSayWhenIsAskedStepByStep() {
		assertFalse(device.tellsWhenMade());
		assertTrue(device.createProgram("vertex", null, "fragment", null)
				.succeeded());
		assertEquals(List.of("vertex", "compile", "compiled?",
				"fragment", "compile", "compiled?", "program", "link",
				"delete", "delete", "linked?", "uniforms?"), Driver.calls);
	}

	@Test
	public void aDriverThatSaysWhenIsAskedNothingAtFirst() {
		tells();
		assertTrue(device.tellsWhenMade());
		var started = start();
		assertEquals(List.of("vertex", "compile", "fragment", "compile",
				"program", "link"), Driver.calls);
		assertFalse(device.isMade(started));
		Driver.made = true;
		assertTrue(device.isMade(started));
		assertTrue(device.finishProgram(started).succeeded());
		assertEquals(1, Driver.live.size());
	}

	// It names the extension and does not know its question, or the context
	// is lost: a build must not wait for ever.
	@Test
	public void noAnswerIsNotNotYet() {
		tells();
		Driver.made = null;
		assertTrue(device.isMade(start()));
	}

	@Test
	public void nothingIsLeftOfOneThatFailsOrIsDropped() {
		for (boolean tells : new boolean[]{false, true}) {
			if (tells) {
				tells();
			}
			for (var fails : FAILURES) {
				forget();
				Driver.fails = fails;
				var result = device.finishProgram(start());
				assertFalse(fails, result.succeeded());
				assertEquals(fails, 1, result.getInfoLog().size());
				assertEquals(fails, Set.of(), Driver.live);
				forget();
				device.dropProgram(start());
				assertEquals(fails, Set.of(), Driver.live);
			}
		}
	}
}
