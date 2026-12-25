package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

public class UnsetGlobalWarningTest {
	// Of an included file two passes read: told once, at its line there.
	@Test
	public void aGlobalOfAnIncludeIsToldOnceAtItsDeclaration() {
		var preparation = prepare(
				"main.frag", lines("#version 300 es",
						"precision highp float;",
						"#pragma se input \"a.frag\"",
						"uniform sampler2D a;",
						"#include \"lib.glsl\"",
						"out vec4 c;",
						"void main() { c = texture(a, vec2(0)) + vec4(open_); }"),
				"a.frag", lines("#version 300 es",
						"precision highp float;",
						"#include \"lib.glsl\"",
						"out vec4 c;",
						"void main() { c = vec4(open_); }"),
				"lib.glsl", lines("// comment", "", "ivec2 open_;"));
		var diagnostics = new ArrayList<ProjectDiagnostic>();
		var runtime = PlanRuntime.link(new FakeGlDevice(),
				new PlanShader(preparation, 1f, "fix")
						.warningOfUnset(() -> "%1$s open, = %2$s"), null,
				TargetFormats.of(3, ""), () -> false, diagnostics);
		org.junit.Assert.assertNotNull(preparation.diagnostics() + " " + diagnostics, runtime);
		runtime.loadTextures(null);
		runtime.upload(diagnostics);
		assertEquals("[lib.glsl:3: open_ open, = ivec2(0)]",
				ProjectDiagnostic.distinct(diagnostics).toString());
		assertEquals(path("lib.glsl"),
				ProjectDiagnostic.distinct(diagnostics).get(0).file());
	}
}
