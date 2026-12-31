package de.markusfisch.android.shadereditor.project;

import static de.markusfisch.android.shadereditor.project.OneFileUsesTest.path;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.editor.NewVertex;
import de.markusfisch.android.shadereditor.tree.ShaderTree;

// A file made as X.vert beside X.frag starts as a vertex shader that runs
// with its pass; any other file starts as it always did.
public class NewVertexTest {
	private static final String PASS = """
			#version 300 es
			precision highp float;
			uniform vec2 resolution;
			out vec4 fragColor;
			void main() { fragColor = vec4(gl_FragCoord.xy / resolution, 1.0, 1.0); }
			""";

	@Test
	public void aVertexShaderMadeBesideAPassRunsWithIt() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("Dots/main.frag", PASS);
		String text = NewVertex.or(path("Dots/main.vert"), files, null);
		assertNotNull(text);
		assertTrue(ShaderTree.read(text).references("gl_VertexID").size() > 0);
		files.put("Dots/main.vert", text);
		Preparation built = Preparation.prepare(files, path("Dots/main.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL);
		assertEquals(List.of(), built.diagnostics());
		assertNotNull(built.plan().passes().get(0).draw());
	}

	@Test
	public void theStarterIsInTheVersionOfA310Pass() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", PASS.replace("300 es", "310 es"));
		assertEquals("#version 310 es", NewVertex.or(path("main.vert"),
				files, null).split("\n")[0]);
	}

	// A uniform links only with the precision the pass has it with, as
	// resolution is mediump here: the starter shares no name with it.
	@Test
	public void theStarterDeclaresNothingItsPassMayHaveOtherwise() {
		MemoryProjectFiles files = new MemoryProjectFiles().put("main.frag",
				PASS.replace("highp", "mediump"));
		files.put("main.vert", NewVertex.or(path("main.vert"), files, null));
		BuiltTrees trees = BuiltTrees.of(Preparation.prepare(files,
				path("main.frag"), ProjectLimits.DEFAULT, BuiltinNames.ALL)
				.plan(), null);
		assertEquals(1, trees.programs.get(1).declared().size());
		assertEquals("main", trees.programs.get(1).declared().values()
				.iterator().next().name());
	}

	// A name Add pass takes for a vertex shader starts as one, whatever
	// the case it is typed in.
	@Test
	public void addPassTakesOnlyTheNamesThatStartAsAVertexShader() {
		List<String> names = List.of("X.frag", "Blur.FRAG", "a.frag");
		MemoryProjectFiles files = new MemoryProjectFiles();
		for (String name : names) {
			files.put(name, PASS);
		}
		Naming naming = new Naming(names);
		for (String name : new String[]{"X.vert", "x.vert", "X.VERT",
				"blur.vert", "Blur.vert", "a.vert", "A.vert", "a.Vert"}) {
			// Every .vert starts as one; Add pass wants its pass there.
			boolean vertex = !NewVertex.or(path(name), files, "").isEmpty();
			assertEquals(name, ShaderLanguage.passOf(name) != null, vertex);
			assertEquals(name, vertex &&
							!List.of("X.vert", "a.vert").contains(name),
					naming.checkPass(name) == Naming.Problem.NO_PASS);
		}
	}

	@Test
	public void anyOtherFileStartsAsBefore() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", PASS);
		for (String other : new String[]{"main.glsl", "main.frag",
				"other.VERT"}) {
			assertEquals("as before", NewVertex.or(path(other), files,
					"as before"));
		}
	}

	@Test
	public void aPassMadeBesideAVertexShaderSpeaksItsVersion() {
		String old = "void main() { gl_FragColor = vec4(1.0); }";
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("Form.vert", NewVertex.or(path("x.vert"),
						new MemoryProjectFiles().put("x.frag", PASS), null));
		files.put("Form.frag", NewVertex.or(path("Form.frag"), files, old));
		assertEquals(List.of(), Preparation.prepare(files, path("Form.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL).diagnostics());
		assertEquals("", NewVertex.or(path("Form.frag"), files, ""));
		files.put("Late.vert", "#version 320 es\nvoid main() {}\n");
		assertEquals("#version 320 es", NewVertex.or(path("Late.frag"),
				files, old).split("\n")[0]);
	}

	// Whether or not its pass is there yet; the pass made after it draws.
	@Test
	public void aVertFileStartsAsTheVertexShaderBeforeItsPassToo() {
		MemoryProjectFiles files = new MemoryProjectFiles();
		String vertex = NewVertex.or(path("Form.vert"), files,
				"void main() { gl_FragColor = vec4(1.0); }");
		assertTrue(vertex, vertex.contains("#pragma se draw"));
		files.put("Form.vert", vertex);
		files.put("Form.frag", NewVertex.or(path("Form.frag"), files,
				"void main() { gl_FragColor = vec4(1.0); }"));
		assertEquals(List.of(), Preparation.prepare(files, path("Form.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL).diagnostics());
	}
}
