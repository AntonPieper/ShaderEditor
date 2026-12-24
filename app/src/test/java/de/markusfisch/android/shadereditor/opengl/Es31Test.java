package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.plan;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.CompiledSource;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic.Severity;
import de.markusfisch.android.shadereditor.project.RenderPlan;

// GLSL ES 3.10: which context compiles it, and what a person reads on one
// that does not.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = {23, 35})
public class Es31Test {
	private static final String DRAWS =
			"#pragma se draw points vertices=1 blend=add";
	private static final String VERTEX_310 = lines("#version 310 es", DRAWS,
			"void main() { gl_Position = vec4(0.0); }");

	@Test
	public void theNewestLanguageOfAContext() {
		assertEquals(100, CompiledSource.language(2, 0));
		assertEquals(300, CompiledSource.language(3, 0));
		assertEquals(310, CompiledSource.language(3, 1));
		assertEquals(320, CompiledSource.language(3, 2));
		assertTrue(CompiledSource.compiles(100, 100));
		assertTrue(CompiledSource.compiles(300, 310));
		assertTrue(CompiledSource.compiles(310, 320));
		// Any other number is the driver's to refuse.
		assertTrue(CompiledSource.compiles(330, 300));
	}

	@Test
	public void aContextBelowSaysWhatIsMissingAtTheVersionLine() {
		assertEquals(List.of(error("main.frag", 2, "#version 310 es needs " +
				"OpenGL ES 3.1, but this device only has OpenGL ES 3.0")),
				refused(300, "main.frag", lines("// x", "#version 310 es",
						"void main() {}")));
		assertEquals(List.of(error("main.frag", 1, "#version 320 es needs " +
				"OpenGL ES 3.2, but this device only has OpenGL ES 3.1")),
				refused(310, "main.frag", lines("#version 320 es",
						"void main() {}")));
	}

	@Test
	public void theVertexFileOfAPassSaysTheSameVersion() {
		var fragment = lines("#version 310 es", "void main() {}");
		var older = lines("#version 300 es", "void main() {}");
		var olderVertex = lines("#version 300 es", DRAWS,
				"void main() { gl_Position = vec4(0.0); }");
		String needed = "#version 310 es is needed here, as in both files " +
				"of a pass with a vertex shader";
		assertEquals(List.of(error("main.vert", 1, needed)),
				refused(320, "main.frag", fragment, "main.vert", olderVertex));
		assertEquals(List.of(error("main.frag", 1, needed)),
				refused(320, "main.frag", older, "main.vert", VERTEX_310));
		assertEquals(List.of(error("main.vert", 1, "#version 310 es needs " +
				"OpenGL ES 3.1, but this device only has OpenGL ES 3.0")),
				refused(300, "main.frag", older, "main.vert", VERTEX_310));
		assertNotNull(source(310, "main.frag", fragment, "main.vert",
				VERTEX_310));
	}

	@Test
	public void computeImagesAndStorageBuffersAreNotOffered() {
		String message = "The app has no compute shaders, images or " +
				"storage buffers";
		for (String line : new String[]{
				"layout(std430, binding = 0) buffer B { uint n[]; };",
				"uniform highp uimage2D picture;",
				"layout(binding = 0) uniform atomic_uint count;",
				"layout(local_size_x = 8) in;"}) {
			assertEquals(line, List.of(error("main.frag", 3, message)),
					refused(310, "main.frag", lines("#version 310 es",
							"// image2D in a comment", line,
							"void main() {}")));
		}
		// What may be left out, a layout of a uniform block, and 3.00,
		// where the words are names.
		assertNotNull(source(310, "main.frag", lines("#version 310 es",
				"#ifdef NOT_DEFINED", "buffer B { uint n; };", "#endif",
				"layout(shared) uniform U { float f; };",
				"void main() {}")));
		assertNotNull(source(310, "main.frag", lines("#version 300 es",
				"uniform sampler2D buffer;", "void main() {}")));
	}

	// The engine would set no unit for one, and GL would draw nothing.
	@Test
	public void aMultisampleSamplerIsRefused() {
		for (String type : new String[]{"sampler2DMS", "usampler2DMS"}) {
			assertEquals(type, List.of(error("main.frag", 2,
					"The app has no multisample textures")),
					refused(310, "main.frag", lines("#version 310 es",
							"uniform highp " + type + " m;",
							"void main() {}")));
		}
	}

	@Test
	public void aDirectiveGoesOnOverItsLines() {
		assertNotNull(source(310, "main.frag", lines("#version 310 es",
				"#define STORE(N) \\", "\tbuffer N { uint n; }",
				"void main() {}")));
		assertEquals(1, refused(310, "main.frag", lines("#version 310 es",
				"#define A \\", "\t1", "buffer B { uint n; };",
				"void main() {}")).size());
	}

	@Test
	public void anyOtherVersionNeedsOpenGlEs3() {
		assertEquals(List.of(error("main.frag", 1, "#version 330 es needs " +
				"OpenGL ES 3.0, but this device only has OpenGL ES 2.0")),
				refused(100, "main.frag", lines("#version 330 es",
						"void main() {}")));
	}

	@Test
	public void passesOf300And310MixWhereTheContextHasBoth() {
		var preparation = prepare(
				"main.frag", lines("#version 300 es",
						"precision mediump float;",
						"#pragma se input \"a.frag\"",
						"uniform sampler2D a;",
						"out vec4 color;",
						"void main() { color = texture(a, vec2(0.0)); }"),
				"a.frag", lines("#version 310 es",
						"precision mediump float;",
						"out vec4 color;",
						"void main() { color = vec4(1.0); }"));
		var device = new FakeGlDevice();
		device.minor = 1;
		var newer = new FakeEngine(device, preparation,
				TargetFormats.of(3, ""));
		assertEquals(List.of(), newer.diagnostics);
		assertNotNull(newer.runtime);
		newer.resize(4, 4);
		newer.draw(0f);
		// Both passes, and the picture onto the surface.
		assertEquals(3, device.draws.size());

		var older = new FakeEngine(preparation, 3);
		assertNull(older.runtime);
		assertEquals(List.of(error("a.frag", 1, "#version 310 es needs " +
				"OpenGL ES 3.1, but this device only has OpenGL ES 3.0")),
				older.diagnostics);
	}

	@Test
	public void aTunedNumberIsDeclaredAfterTheVersion() {
		var errors = new ArrayList<ProjectDiagnostic>();
		var tuned = PlanSource.of(plan("main.frag", lines("#version 310 es",
						"precision mediump float;",
						"out vec4 color;",
						"void main() { color = vec4(se_tune0); }"))
						.programs().get(0), 310,
				List.of(new Tuning("se_tune0", Tuning.Type.FLOAT, .5)),
				errors);
		assertNotNull(errors.toString(), tuned);
		assertTrue(tuned.fragment(),
				tuned.fragment().startsWith("#version 310 es\n"));
		assertTrue(tuned.fragment().contains("uniform"));
		assertEquals("#version 310 es\n" + FullScreenQuad.VERTEX_SHADER_3,
				tuned.vertex());
	}

	private static ProjectDiagnostic error(String file, int line,
			String message) {
		return new ProjectDiagnostic(Severity.ERROR, message, path(file),
				line);
	}

	private static List<ProjectDiagnostic> refused(int language,
			String... files) {
		var errors = new ArrayList<ProjectDiagnostic>();
		assertNull(PlanSource.of(output(files), language, errors));
		return errors;
	}

	private static PlanSource source(int language, String... files) {
		var errors = new ArrayList<ProjectDiagnostic>();
		var source = PlanSource.of(output(files), language, errors);
		assertEquals(List.of(), errors);
		return source;
	}

	private static RenderPlan.Program output(String... files) {
		var plan = plan(files);
		return plan.programs().get(plan.output());
	}
}
