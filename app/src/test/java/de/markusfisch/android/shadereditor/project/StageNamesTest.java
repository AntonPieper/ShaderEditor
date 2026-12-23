package de.markusfisch.android.shadereditor.project;

import static de.markusfisch.android.shadereditor.project.OneFileUsesTest.at;
import static de.markusfisch.android.shadereditor.project.OneFileUsesTest.path;
import static de.markusfisch.android.shadereditor.project.OneFileUsesTest.renamed;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;

import org.junit.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.editor.WordPlaces;

// Uses and Rename of a name that is one in two files: the out of a vertex
// shader and the in of its pass, a uniform both declare, and output= and
// the out variable it names.
public class StageNamesTest {
	private static final String VERTEX = """
			#version 300 es
			#pragma se draw points vertices=30 blend=add
			uniform float speed;
			out vec3 colour;
			void main() {
				gl_Position = vec4(speed, 0.0, 0.0, 1.0);
				colour = vec3(speed);
			}
			""";
	private static final String FRAGMENT = """
			#version 300 es
			precision highp float;
			uniform float speed;
			in vec3 colour;
			out vec4 fragColor;
			void main() { fragColor = vec4(colour * speed, 1.0); }
			""";

	@Test
	public void anOutAndItsInAreOneName() {
		BuiltTrees trees = build(new MemoryProjectFiles()
				.put("main.frag", FRAGMENT)
				.put("main.vert", VERTEX));
		// Each is its own declaration to Go to.
		assertEquals("main.vert:3:9-15", at(trees, "main.vert", VERTEX,
				"colour ="));
		assertEquals("main.frag:3:8-14", at(trees, "main.frag", FRAGMENT,
				"colour *"));
		// Asked in either file, a rename changes both.
		String both = "3:8 5:31 main.vert:3:9 main.vert:6:1";
		assertEquals(both, renamed(trees, "colour", "colour *", "main.frag",
				FRAGMENT, "main.vert", VERTEX));
		assertEquals("main.vert:3:9 main.vert:6:1 3:8 5:31", renamed(trees,
				"colour", "colour =", "main.vert", VERTEX, "main.frag",
				FRAGMENT));
	}

	@Test
	public void aUniformBothDeclareIsOneName() {
		BuiltTrees trees = build(new MemoryProjectFiles()
				.put("main.frag", FRAGMENT)
				.put("main.vert", VERTEX));
		assertEquals("2:14 5:40 main.vert:2:14 main.vert:5:20 " +
						"main.vert:6:15",
				renamed(trees, "speed", "speed;", "main.frag", FRAGMENT,
						"main.vert", VERTEX));
	}

	// output= reads an out variable by its name: the word and the
	// variable are one name, the uniform of the input another.
	@Test
	public void outputAndTheVariableItNamesAreOneName() {
		String flow = """
				#version 300 es
				precision highp float;
				layout(location = 0) out vec4 flow;
				layout(location = 1) out vec4 ink;
				void main() { flow = vec4(0.0); ink = vec4(1.0); }
				""";
		String main = """
				#version 300 es
				precision highp float;
				#pragma se input "flow.frag" output=ink
				uniform sampler2D dye;
				out vec4 fragColor;
				void main() { fragColor = texture(dye, vec2(0.0)); }
				""";
		BuiltTrees trees = build(new MemoryProjectFiles()
				.put("main.frag", main)
				.put("flow.frag", flow));
		assertEquals("flow.frag:3:30 flow.frag:4:32 2:36",
				renamed(trees, "ink", "ink;", "flow.frag", flow,
						"main.frag", main));
		assertEquals("2:36 flow.frag:3:30 flow.frag:4:32",
				renamed(trees, "ink", "ink\n", "main.frag", main,
						"flow.frag", flow));
	}

	// Written in both files of a pass, one input is read once; the word
	// is in both lines. A line in a comment reads nothing.
	@Test
	public void outputIsRenamedInBothFilesOfAPass() {
		String flow = """
				#version 300 es
				precision highp float;
				layout(location = 0) out vec4 flow;
				layout(location = 1) out vec4 ink;
				void main() { flow = vec4(0.0); ink = vec4(1.0); }
				""";
		String input = """
				#pragma se input "flow.frag" output=ink
				uniform sampler2D dye;
				""";
		String main = FRAGMENT.replace("in vec3", input + "in vec3");
		String vertex = VERTEX.replace("out vec3", input + "/*\n" + input +
				"*/\nout vec3");
		BuiltTrees trees = build(new MemoryProjectFiles()
				.put("main.frag", main)
				.put("main.vert", vertex)
				.put("flow.frag", flow));
		assertEquals("flow.frag:3:30 flow.frag:4:32 3:36 main.vert:3:36",
				renamed(trees, "ink", "ink;", "flow.frag", flow,
						"main.frag", main, "main.vert", vertex));
		assertEquals("main.vert:3:36 3:36 flow.frag:3:30 flow.frag:4:32",
				renamed(trees, "ink", "ink\n", "main.vert", vertex,
						"main.frag", main, "flow.frag", flow));
	}

	// Only the output= the line itself has: what a comment behind it
	// says, or its path, is no name.
	@Test
	public void outputInACommentIsNoName() {
		String flow = """
				#version 300 es
				precision highp float;
				layout(location = 0) out vec4 flow;
				layout(location = 1) out vec4 ink;
				void main() { flow = vec4(0.0); ink = vec4(1.0); }
				""";
		String of = "flow.frag:3:30 flow.frag:4:32";
		for (String[] line : new String[][]{
				{"\"flow.frag\" output=flow // previously output=ink", ""},
				{"\"flow.frag\" output=ink // output=ink too", " 3:36"},
				{"\"a output=ink.frag\" output=ink wrap=repeat",
						" 3:44"}}) {
			String source = line[0].substring(1, line[0].indexOf('"', 1));
			String main = FRAGMENT.replace("in vec3", "#pragma se input " +
					line[0] + "\nuniform sampler2D dye;\nin vec3");
			BuiltTrees trees = build(new MemoryProjectFiles()
					.put("main.frag", main)
					.put("main.vert", VERTEX)
					.put(source, flow));
			assertEquals(of.replace("flow.frag", source) + line[1],
					renamed(trees, "ink", "ink;", source, flow,
							"main.frag", main));
		}
	}

	// Two passes include the declaration of their in: it is one name with
	// the out of each one's vertex shader.
	@Test
	public void anInTwoPassesIncludeIsTheOutOfBoth() {
		String shared = "in vec3 colour;\n";
		String main = FRAGMENT.replace(shared, "#include \"in.glsl\"\n");
		String reads = main.replace(
				"uniform float speed;", "#pragma se input \"b.frag\"\n" +
						"uniform sampler2D b;\nuniform float speed;");
		BuiltTrees trees = build(new MemoryProjectFiles()
				.put("main.frag", reads).put("main.vert", VERTEX)
				.put("b.frag", main).put("b.vert", VERTEX)
				.put("in.glsl", shared));
		assertEquals("in.glsl:0:8 7:31 main.vert:3:9 main.vert:6:1 " +
						"b.frag:5:31 b.vert:3:9 b.vert:6:1",
				renamed(trees, "colour", "colour;", "in.glsl", shared,
						"main.frag", reads, "main.vert", VERTEX,
						"b.frag", main, "b.vert", VERTEX));
	}

	// Of a pair that does not run, prepared as Run this file reads it,
	// also where it cannot be put together.
	@Test
	public void aVertexShaderThatDoesNotRunHasItsNames() {
		String vertex = VERTEX.replace("void main() {",
				"#include \"math.glsl\"\nvoid main() {\n\tfloat x = twice(1.0);");
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", FRAGMENT)
				.put("main.vert", vertex)
				.put("math.glsl", "float twice(float a) { return a + a; }\n");
		BuiltTrees trees = programs(files);
		assertEquals("math.glsl:0:6-11", at(trees, "main.vert", vertex,
				"twice"));
		assertEquals(List.of("twice"), IncludedNames.of(trees,
				path("main.vert")).names(path("main.vert")));
		// It lacks what its own includes do, not its fragment shader.
		vertex = vertex.replace("math", "gone");
		files.put("main.vert", vertex);
		assertEquals("UNREAD", at(programs(files), "main.vert", vertex,
				"twice"));
		files.put("main.frag", FRAGMENT.replace("speed, 1.0", "sped, 1.0"));
		assertEquals("NOT_DECLARED", at(programs(files), "main.frag",
				FRAGMENT.replace("speed, 1.0", "sped, 1.0"), "sped,"));
	}

	private static BuiltTrees programs(MemoryProjectFiles files) {
		return BuiltTrees.of(Preparation.programs(files, path("main.vert"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL), null);
	}

	// An edit of the pass reads no new tree of its vertex shader, nor the
	// other way round: a key in one costs what it cost without the other.
	@Test
	public void anEditOfOneFileKeepsTheTreeOfTheOther() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", FRAGMENT)
				.put("main.vert", VERTEX);
		BuiltTrees before = build(files);
		files.put("main.frag", FRAGMENT.replace("1.0); }", "0.5); }"));
		BuiltTrees after = BuiltTrees.of(Preparation.prepare(files,
				path("main.frag"), ProjectLimits.DEFAULT,
				BuiltinNames.ALL).plan(), before);
		assertEquals(2, after.programs.size());
		assertNotSame(before.programs.get(0).tree(),
				after.programs.get(0).tree());
		assertSame(before.programs.get(1).tree(),
				after.programs.get(1).tree());
	}

	// The rename stays in the files connected to the one asked: a pass
	// and its vertex shader are, a vertex shader of another name not.
	@Test
	public void aPassAndItsVertexShaderAreConnected() {
		Map<String, List<String>> names = Map.of(
				"a/main.frag", List.of(),
				"a/main.vert", List.of(),
				"a/other.vert", List.of(),
				"b/main.vert", List.of());
		assertEquals(Set.of("a/main.frag", "a/main.vert"),
				WordPlaces.connected(names, "a/main.vert"));
		assertEquals(Set.of("a/main.frag", "a/main.vert"),
				WordPlaces.connected(names, "a/main.frag"));
	}

	private static BuiltTrees build(MemoryProjectFiles files) {
		Preparation built = Preparation.prepare(files, path("main.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL);
		assertEquals(List.of(), built.diagnostics());
		return BuiltTrees.of(built.plan(), null);
	}
}
