package de.markusfisch.android.shadereditor.syntax;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Collections;
import java.util.EnumSet;
import java.util.List;

import de.markusfisch.android.shadereditor.project.FileRole;
import de.markusfisch.android.shadereditor.project.HostCompletion;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// Completion offers what the stage a file is written for has: in a vertex
// shader what only a vertex shader has, and not what only a fragment
// shader has, and the other way round; the app's uniforms in both.
public class StageCompletionTest {
	private static final List<String> UNIFORMS = List.of("time",
			"resolution");

	@Test
	public void theLanguageOffersTheWordsOfTheStage() {
		List<String> vertex = words("gl_", ShaderStage.VERTEX);
		assertTrue(vertex.containsAll(List.of("gl_Position", "gl_PointSize",
				"gl_VertexID", "gl_InstanceID")));
		assertFalse(vertex.contains("gl_FragCoord"));
		assertFalse(vertex.contains("gl_PointCoord"));
		assertFalse(vertex.contains("gl_FragColor"));
		assertEquals(GlslCompletion.KEYS, words("disc", ShaderStage.VERTEX));
		// A fragment's derivatives.
		assertEquals(GlslCompletion.KEYS, words("dFd", ShaderStage.VERTEX));
		assertEquals(GlslCompletion.KEYS, words("fwid", ShaderStage.VERTEX));
		assertEquals(List.of("dFdx", "dFdy"),
				words("dFd", ShaderStage.FRAGMENT));
		assertEquals(List.of("fwidth"), words("fwid", ShaderStage.BOTH));
		List<String> fragment = words("gl_", ShaderStage.FRAGMENT);
		assertTrue(fragment.containsAll(List.of("gl_FragCoord",
				"gl_PointCoord", "gl_FrontFacing")));
		assertFalse(fragment.contains("gl_Position"));
		assertFalse(fragment.contains("gl_VertexID"));
		assertEquals(List.of("discard"), words("disc", ShaderStage.FRAGMENT));
		// An include either stage may read has both.
		List<String> both = words("gl_", ShaderStage.BOTH);
		assertTrue(both.containsAll(List.of("gl_Position", "gl_FragCoord")));
		for (ShaderStage stage : ShaderStage.values()) {
			assertEquals(List.of("time"), words("ti", stage));
		}
	}

	@Test
	public void aHostLineOffersTheCommandsOfTheStage() {
		assertEquals(List.of("input", "control", "draw"),
				host("#pragma se ", ShaderStage.VERTEX));
		assertEquals(List.of("input", "pass", "output", "loop",
						"control", "sound"),
				host("#pragma se ", ShaderStage.FRAGMENT));
		// An included file has no other: HostDirectives refuses them.
		assertEquals(List.of("input", "control"),
				host("#pragma se ", ShaderStage.BOTH));
		// What se draw takes, as HostDirective has it: what is drawn
		// first, then its options.
		assertEquals(List.of("points", "lines", "line_strip", "line_loop",
				"triangles", "triangle_strip", "triangle_fan"),
				host("#pragma se draw ", ShaderStage.VERTEX));
		assertEquals(List.of("triangles", "triangle_strip", "triangle_fan"),
				host("#pragma se draw tri", ShaderStage.VERTEX));
		assertEquals(List.of("vertices=", "copies=", "blend="),
				host("#pragma se draw points ", ShaderStage.VERTEX));
		assertEquals(List.of("copies=", "blend="),
				host("#pragma se draw points vertices=30 ", ShaderStage.VERTEX));
		assertEquals(List.of("add", "mix"), host("#pragma se draw points " +
				"vertices=30 blend=", ShaderStage.VERTEX));
	}

	// By the role of the last build, else by the name.
	@Test
	public void theStageIsTheRolesElseTheNames() {
		ProjectPath vert = ProjectPath.parse("a.vert").value();
		ProjectPath glsl = ProjectPath.parse("lib.glsl").value();
		assertEquals(ShaderStage.FRAGMENT, FileRole.stage(new FileRole(
				FileRole.Kind.PASS, List.of()), vert));
		assertEquals(ShaderStage.VERTEX, FileRole.stage(new FileRole(
				FileRole.Kind.VERTEX, List.of()), vert));
		assertEquals(ShaderStage.BOTH, FileRole.stage(new FileRole(
				FileRole.Kind.INCLUDE, List.of(vert)), glsl));
		assertEquals(ShaderStage.VERTEX, FileRole.stage(null, vert));
		assertEquals(ShaderStage.BOTH, FileRole.stage(null, glsl));
		assertEquals(ShaderStage.FRAGMENT, FileRole.stage(null,
				ProjectPath.parse("a.frag").value()));
	}

	private static List<String> words(String line, ShaderStage stage) {
		return GlslCompletion.atColumn(LexedLine.of(GlslSyntax.INSTANCE,
						line, false, Syntax.TEXT_START, new LineTokens()),
				line.length(), 0, Syntax.Names.NONE, Syntax.CURRENT, UNIFORMS,
				new Knowledge.Scope() {
					@Override
					public List<String> names() {
						return Collections.emptyList();
					}

					@Override
					public List<Knowledge.Symbol> find(CharSequence word) {
						return Collections.emptyList();
					}

					@Override
					public int line(Knowledge.Symbol symbol) {
						return -1;
					}

					@Override
					public ShaderStage stage() {
						return stage;
					}
				}).words();
	}

	private static List<String> host(String line, ShaderStage stage) {
		return HostCompletion.offer(line, line.length(),
				ProjectPath.parse("main.vert").value(), folder -> List.of(),
				EnumSet.of(HostDirective.Format.RGBA8), stage, false).words();
	}
}
