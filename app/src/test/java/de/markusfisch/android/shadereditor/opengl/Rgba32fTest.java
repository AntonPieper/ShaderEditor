package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import android.opengl.GLES20;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// format=rgba32f in a build: where the device draws into it a pass has a
// target of 32-bit floats, and where not the build is refused at the
// line that asks for it, as it is for rgba16f.
public class Rgba32fTest {
	private static final String MAIN = lines(
			"#ifdef GL_FRAGMENT_PRECISION_HIGH",
			"precision highp float;",
			"#else",
			"precision mediump float;",
			"#endif",
			"void main(void) { gl_FragColor = vec4(1.0); }");

	@Test
	public void aPassInRgba32fDrawsIntoATextureOf32BitFloats() {
		var engine = new FakeEngine(prepare("main.frag", lines(
				"#pragma se output format=rgba32f", MAIN)), 3);
		assertNotNull(engine.runtime);
		engine.resize(8, 4);
		engine.draw(0);
		assertEquals(List.of(), engine.diagnostics);
		assertEquals(1, engine.device.types.values().stream()
				.filter(type -> type == GLES20.GL_FLOAT).count());
	}

	@Test
	public void aDeviceWithoutItRefusesTheBuildAtTheTargetLine() {
		var formats = TargetFormats.of(2, "GL_OES_texture_half_float " +
				"GL_EXT_color_buffer_half_float");
		var engine = new FakeEngine(new FakeGlDevice(), prepare(
				"main.frag", lines("#pragma se output format=rgba32f", MAIN)),
				formats);
		assertNull(engine.runtime);
		assertEquals(List.of(new ProjectDiagnostic(
						ProjectDiagnostic.Severity.ERROR,
						formats.refusal(Format.RGBA32F).english(),
						path("main.frag"), 1)),
				engine.diagnostics);
	}
}
