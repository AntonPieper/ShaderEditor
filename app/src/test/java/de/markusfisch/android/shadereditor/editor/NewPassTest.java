package de.markusfisch.android.shadereditor.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;

public class NewPassTest {
	private static final String ES1 = "void main() { gl_FragColor = vec4(1.); }";
	private static final String ES3 = "#version 300 es\n" +
			"precision highp float;\nout vec4 c;\n" +
			"void main() { c = vec4(1.); }";

	@Test
	public void drawsAShaderOfEs1() {
		assertEquals("""
				#ifdef GL_FRAGMENT_PRECISION_HIGH
				precision highp float;
				precision highp int;
				#else
				precision mediump float;
				#endif

				uniform vec2 resolution;

				#pragma se input "ripples.frag"
				uniform sampler2D ripples;

				void main(void) {
					vec2 uv = gl_FragCoord.xy / resolution.xy;

					gl_FragColor = texture2D(ripples, uv);
				}
				""", builds("blur.frag", "ripples.frag", ES1));
	}

	// What runs after Add pass is the new pass, and it is heard as the one
	// it reads was.
	@Test
	public void theNewPassHasTheSoundOfTheOneItReads() {
		String main = "#pragma se sound \"song.frag\"\n" + ES1;
		Map<ProjectPath, String> texts = new HashMap<>();
		texts.put(path("main.frag"), main);
		texts.put(path("song.frag"), ES1);
		texts.put(path("blur.frag"), NewPass.of("blur.frag", "main.frag",
				main, 0));
		Preparation built = Preparation.prepare(at -> texts.containsKey(at)
				? new ProjectFiles.Content(texts.get(at).getBytes(
						StandardCharsets.UTF_8), "r")
				: null, path("blur.frag"), ProjectLimits.DEFAULT,
				UniformTable.builtins());
		assertTrue(built.diagnostics().toString(),
				built.diagnostics().isEmpty());
		assertEquals(path("song.frag"),
				built.plan().sound().plan().programs().get(0).file());
	}

	@Test
	public void drawsAShaderOfEs3() {
		assertEquals("""
				#version 300 es

				precision highp float;
				precision highp int;

				uniform vec2 resolution;

				#pragma se input "ripples.frag"
				uniform sampler2D ripples;

				out vec4 fragColor;

				void main(void) {
					vec2 uv = gl_FragCoord.xy / resolution.xy;

					fragColor = texture(ripples, uv);
				}
				""", builds("blur.frag", "ripples.frag", ES3));
	}

	@Test
	public void hasTheVersionTheCompilerReads() {
		assertTrue(builds("b.frag", "a.frag", ES3.replace("300", "310"))
				.startsWith("#version 310 es\n"));
		// In a comment it says nothing; with Windows line ends it does.
		assertTrue(builds("b.frag", "a.frag", "// #version 300 es\n" + ES1)
				.contains("texture2D(a, uv)"));
		assertTrue(builds("b.frag", "a.frag", ES3.replace("\n", "\r\n"))
				.contains("texture(a, uv)"));
		assertTrue(NewPass.of("b.frag", "a.frag", "", 0).contains("texture2D"));
	}

	// Nor a word of the text itself.
	@Test
	public void theSamplerHasANameThatCompiles() {
		for (String[] name : new String[][]{{"texture", "texture2"},
				{"sample", "sample2"}, {"3d", "image3d"}, {"uv", "uv2"},
				{"resolution", "resolution2"}, {"main", "main2"}}) {
			for (String text : new String[]{ES1, ES3}) {
				String pass = builds("b.frag", name[0] + ".frag", text);
				assertTrue(pass, pass.contains(
						"uniform sampler2D " + name[1] + ";"));
				assertTrue(pass, pass.contains("(" + name[1] + ", uv);"));
			}
		}
		assertTrue(builds("b.frag", "fragColor.frag", ES3)
				.contains("texture(fragColor2, uv)"));
	}

	@Test
	public void aShaderInASubfolderIsReadByItsName() {
		assertTrue(builds("Ink/Blur/b.frag", "Ink/Blur/main.frag", ES1)
				.contains("#pragma se input \"main.frag\"\n" +
						"uniform sampler2D main2;"));
	}

	// The pass reads the shader of the same frame, and nothing else runs.
	private static String builds(String path, String reads, String text) {
		String pass = NewPass.of(path, reads, text, 0);
		Map<ProjectPath, String> texts = new HashMap<>();
		texts.put(path(path), pass);
		texts.put(path(reads), text);
		Preparation built = Preparation.prepare(at -> texts.containsKey(at)
				? new ProjectFiles.Content(texts.get(at).getBytes(
						StandardCharsets.UTF_8), "r")
				: null, path(path), ProjectLimits.DEFAULT,
				UniformTable.builtins());
		assertTrue(built.diagnostics().toString(),
				built.diagnostics().isEmpty());
		RenderPlan plan = built.plan();
		assertEquals(2, plan.passes().size());
		var inputs = plan.passes().get(plan.output()).inputs();
		assertEquals(1, inputs.size());
		assertEquals(path(reads), plan.programs().get(plan.passes().get(
				inputs.get(0).source().pass()).program()).file());
		return pass;
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
