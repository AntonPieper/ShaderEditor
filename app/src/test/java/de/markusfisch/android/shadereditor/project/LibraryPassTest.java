package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** A library brings its own pass: se input lines in included files. */
public class LibraryPassTest {
	private static final String MAIN = "void main() {}";
	// A library's file as they are written: the line inside the guard.
	private static final String TOUCH = "#ifndef LIB_TOUCH\n" +
			"#define LIB_TOUCH\n" +
			"#pragma se input \"touch.frag\"\n" +
			"uniform sampler2D touchState;\n" +
			"#endif";

	@Test
	public void anIncludeBringsThePassOfItsLibrary() {
		PassGraph graph = discover(touch(files()
				.put("main.frag", "#include <touch/touch.glsl>\n" + MAIN)));
		assertEquals(List.of(), graph.diagnostics);
		assertEquals(List.of("lib/touch/touch.frag", "main.frag"),
				paths(graph));
		assertEquals("touchState",
				graph.entry.inputs.get(0).input().uniform());
	}

	@Test
	public void oneInputAndPassHoweverManyFilesIncludeIt() {
		PassGraph graph = discover(touch(files()
				.put("main.frag", "#include <touch/touch.glsl>\n" +
						"#include \"a.glsl\"\n" +
						"#include \"b.glsl\"\n" +
						"#pragma se input \"c.glsl\"\n" +
						"uniform sampler2D c;\n" + MAIN)
				.put("a.glsl", "#include <touch/touch.glsl>")
				.put("b.glsl", "#include <touch/touch.glsl>")
				.put("c.glsl", "#include <touch/touch.glsl>\n" + MAIN)));
		assertEquals(List.of(), graph.diagnostics);
		assertEquals(2, graph.entry.inputs.size());
		assertEquals(List.of("lib/touch/touch.frag", "c.glsl", "main.frag"),
				paths(graph));
	}

	@Test
	public void anOwnIncludeBringsItsLineToo() {
		PassGraph graph = discover(files()
				.put("main.frag", "#include \"common.glsl\"\n" + MAIN)
				.put("common.glsl",
						"#pragma se input \"p.glsl\"\nuniform sampler2D p;")
				.put("p.glsl", MAIN));
		assertEquals(List.of(), graph.diagnostics);
		assertEquals(List.of("p.glsl", "main.frag"), paths(graph));
	}

	@Test
	public void aLineUnderAnotherConditionIsStillRefused() {
		PassGraph graph = discover(files()
				.put("main.frag", "#include \"common.glsl\"\n" + MAIN)
				.put("common.glsl", "#if 0\n" +
						"#pragma se input \"p.glsl\"\n" +
						"uniform sampler2D p;\n#endif")
				.put("p.glsl", MAIN));
		assertEquals(Said.Kind.NOT_IN_CONDITIONAL,
				graph.diagnostics.get(0).said().kind());
		assertTrue(graph.diagnostics.get(0).message(), graph.diagnostics
				.get(0).message().contains("guard of an included file"));
	}

	@Test
	public void otherDirectivesStayOutOfIncludes() {
		PassGraph graph = discover(files()
				.put("main.frag", "#include \"common.glsl\"\n" + MAIN)
				.put("common.glsl", "#pragma se pass size=4x4"));
		assertEquals(Said.Kind.NOT_IN_INCLUDE,
				graph.diagnostics.get(0).said().kind());
	}

	@Test
	public void aMissingPassIsToldAtTheUsersIncludeLine() {
		ProjectDiagnostic problem = discover(files()
				.put("shader-project.json", "{}")
				.put("main.frag", "// mine\n#include <touch/touch.glsl>\n" +
						MAIN)
				.put("lib/touch/touch.glsl", TOUCH))
				.diagnostics.get(0);
		assertAt(problem, "main.frag", 2);
		assertTrue(problem.message(), problem.message()
				.startsWith("lib/touch/touch.glsl:3: "));
		assertTrue(problem.message(),
				problem.message().contains("lib/touch/touch.frag"));
	}

	@Test
	public void throughAnotherLibraryToo() {
		ProjectDiagnostic problem = discover(files()
				.put("shader-project.json", "{}")
				.put("main.frag", "#include <pen/pen.glsl>\n" + MAIN)
				.put("lib/pen/pen.glsl", "#include <touch/touch.glsl>")
				.put("lib/touch/touch.glsl", TOUCH))
				.diagnostics.get(0);
		assertAt(problem, "main.frag", 1);
	}

	@Test
	public void passesThatReadEachOtherAreACycle() {
		PassGraph graph = discover(files()
				.put("shader-project.json", "{}")
				.put("main.frag", "#include <a/a.glsl>\n" + MAIN)
				.put("lib/a/a.glsl",
						"#pragma se input \"a.frag\"\nuniform sampler2D a;")
				.put("lib/a/a.frag", "#include <b/b.glsl>\n" + MAIN)
				.put("lib/b/b.glsl",
						"#pragma se input \"b.frag\"\nuniform sampler2D b;")
				.put("lib/b/b.frag", "#include <a/a.glsl>\n" + MAIN));
		assertEquals(1, graph.diagnostics.size());
		assertEquals(Said.Kind.CURRENT_CYCLE,
				graph.diagnostics.get(0).said().kind());
	}

	@Test
	public void aPassThatIncludesItsOwnHeaderReadsItself() {
		PassGraph graph = discover(files()
				.put("shader-project.json", "{}")
				.put("main.frag", "#include <touch/touch.glsl>\n" + MAIN)
				.put("lib/touch/touch.glsl", TOUCH)
				.put("lib/touch/touch.frag",
						"#include \"touch.glsl\"\n" + MAIN));
		assertEquals(1, graph.diagnostics.size());
		assertTrue(graph.diagnostics.get(0).message(), graph.diagnostics.get(0)
				.message().contains("lib/touch/touch.frag"));
	}

	// An old copy kept beside the new one, both included: one uniform
	// cannot read two passes.
	@Test
	public void twoCopiesOfOneLibraryDisagreeAtTheUsersLine() {
		PassGraph graph = discover(touch(files()
				.put("main.frag", "#include <touch/touch.glsl>\n" +
						"#include <touch 2/touch.glsl>\n" + MAIN))
				.put("lib/touch 2/touch.glsl", TOUCH)
				.put("lib/touch 2/touch.frag", MAIN));
		assertEquals(1, graph.diagnostics.size());
		ProjectDiagnostic problem = graph.diagnostics.get(0);
		assertAt(problem, "main.frag", 2);
		assertTrue(problem.message(),
				problem.message().contains("touchState"));
	}

	// Told where the include stands in the pass that has the problem, not in
	// another that includes the same file.
	@Test
	public void eachPassIsToldAtItsOwnInclude() {
		PassGraph graph = discover(touch(files()
				.put("main.frag", "#include <touch/touch.glsl>\n" +
						"#include <touch 2/touch.glsl>\n" +
						"#pragma se input \"b.frag\"\n" +
						"uniform sampler2D b;\n" + MAIN)
				.put("b.frag", "// b\n// b\n// b\n" +
						"#include <touch 2/touch.glsl>\n" + MAIN))
				.put("lib/touch 2/touch.glsl", TOUCH)
				.put("lib/touch 2/touch.frag", MAIN));
		assertEquals(1, graph.diagnostics.size());
		assertAt(graph.diagnostics.get(0), "main.frag", 2);
	}

	// The picture and its sound read one pass, drawn once.
	@Test
	public void aSoundReadsThePassOfALibraryToo() {
		PassGraph graph = discover(touch(files()
				.put("main.frag", "#pragma se sound \"tone.frag\"\n" +
						"#include <touch/touch.glsl>\n" + MAIN)
				.put("tone.frag", "#include <touch/touch.glsl>\n" + MAIN)));
		assertEquals(List.of(), graph.diagnostics);
		assertEquals(List.of("lib/touch/touch.frag", "main.frag"),
				paths(graph));
	}

	@Test
	public void aSoundIsToldAtItsOwnInclude() {
		PassGraph graph = discover(files()
				.put("main.frag", "#pragma se sound \"tone.frag\"\n" + MAIN)
				.put("tone.frag", "// a tone\n// of mine\n\n" +
						"#include <ear/ear.glsl>\n" + MAIN)
				.put("lib/ear/ear.glsl", "#pragma se input microphoneSamples " +
						"filter=nearest\n" +
						"uniform sampler2D heard;"));
		assertEquals(1, graph.diagnostics.size());
		ProjectDiagnostic problem = graph.diagnostics.get(0);
		assertAt(problem, "tone.frag", 4);
		assertTrue(problem.message(), problem.message().contains(
				"cannot read the microphoneSamples"));
	}

	@Test
	public void bothFilesOfAPassMayIncludeIt() {
		PassGraph graph = discover(touch(files()
				.put("main.frag", "#include <touch/touch.glsl>\n" + MAIN)
				.put("main.vert", "#pragma se draw points vertices=1 " +
						"blend=add\n#include <touch/touch.glsl>\n" + MAIN)));
		assertEquals(List.of(), graph.diagnostics);
		assertEquals(1, graph.entry.inputs.size());
	}

	@Test
	public void anIncludeMayAskForAList() {
		PassGraph graph = discover(files()
				.put("main.frag", "#include \"pen.glsl\"\n" +
						"#include \"pen.glsl\"\n" + MAIN)
				.put("pen.glsl", "#ifndef PEN\n#define PEN\n" +
						"#pragma se input touchEvents axes=x,y\n" +
						"uniform vec4 pen[8];\n#endif"));
		assertEquals(List.of(), graph.diagnostics);
		assertEquals(1, graph.entry.source.asks().size());
	}

	@Test
	public void theUsersOwnNameIsToldAtTheInclude() {
		PassGraph graph = discover(touch(files()
				.put("main.frag", "#pragma se input self frame=previous\n" +
						"uniform sampler2D touchState;\n" +
						"#include <touch/touch.glsl>\n" + MAIN)));
		assertEquals(1, graph.diagnostics.size());
		assertAt(graph.diagnostics.get(0), "main.frag", 3);
	}

	@Test
	public void twoPassesShareOneMemory() {
		PassGraph graph = discover(touch(files()
				.put("main.frag", "#include <touch/touch.glsl>\n" +
						"#pragma se input \"b.frag\"\n" +
						"uniform sampler2D b;\n" + MAIN)
				.put("b.frag", "#include <touch/touch.glsl>\n" + MAIN))
				.put("lib/touch/touch.frag", "#pragma se output keep=yes\n" +
						"#pragma se input self frame=previous\n" +
						"uniform sampler2D self;\n" + MAIN));
		assertEquals(List.of(), graph.diagnostics);
		assertEquals(List.of("lib/touch/touch.frag", "b.frag", "main.frag"),
				paths(graph));
		PassGraph.Node touch = graph.nodes.get(0);
		assertTrue(touch.history);
		assertNotNull(touch.keep());
		for (int i = 1; i < 3; ++i) {
			assertSame(touch, graph.nodes.get(i).inputs.get(0).producer());
		}
	}

	// What the app brings, as Add to shader copies it.
	@Test
	public void theBundledLibrariesWithAPassBuild() throws IOException {
		for (String[] use : new String[][]{
				{"", "touch/touch", "finger(0).at"},
				{"#version 300 es\n", "touch/touch", "finger(0).at"},
				{"", "look/look", "shownAt(looked(vec2(lookedZoom())))"},
				{"#version 300 es\n", "look/look",
						"shownAt(looked(vec2(lookedZoom())))"},
				{"", "was/touch", "wasTouch(vec2(1.0))"},
				{"#version 300 es\n", "was/touch", "wasTouch(vec2(1.0))"},
				{"", "sense/attitude", "attitude().xy"},
				{"", "sense/turn", "anglesOf(turnOf(attitude(), 0)).xy"}}) {
			MemoryProjectFiles files = files().put("shader-project.json", "{}")
					.put("main.frag", use[0] + "#ifdef GL_ES\n" +
							"precision mediump float;\n#endif\n" +
							"#include <" + use[1] + ".glsl>\n" +
							"void main() { vec2 v = " + use[2] + "; }");
			String library = use[1].substring(0, use[1].indexOf('/'));
			File folder = new File(ExamplesTest.folder().getParentFile(),
					"libraries/" + library);
			for (File file : folder.listFiles()) {
				files.put("lib/" + library + "/" + file.getName(),
						Files.readAllBytes(file.toPath()));
			}
			Preparation preparation = Preparation.prepare(files,
					ProjectPath.of("main.frag"), ProjectLimits.DEFAULT,
					BuiltinNames.ALL);
			assertEquals(use[1], List.of(), preparation.diagnostics());
		}
	}

	private static MemoryProjectFiles files() {
		return new MemoryProjectFiles();
	}

	private static MemoryProjectFiles touch(MemoryProjectFiles files) {
		return files.put("shader-project.json", "{}")
				.put("lib/touch/touch.glsl", TOUCH)
				.put("lib/touch/touch.frag", MAIN);
	}

	private static PassGraph discover(MemoryProjectFiles files) {
		return PassGraph.discover(new CapturedFiles(files,
				ProjectLimits.DEFAULT),
				ProjectPath.of("main.frag"), ProjectLimits.DEFAULT,
				BuiltinNames.ALL);
	}

	private static List<String> paths(PassGraph graph) {
		List<String> paths = new ArrayList<>();
		for (PassGraph.Node node : graph.nodes) {
			paths.add(node.file.toString());
		}
		return paths;
	}

	private static void assertAt(ProjectDiagnostic problem, String file,
			int line) {
		assertEquals(problem.message(), file, String.valueOf(problem.file()));
		assertEquals(problem.message(), line, problem.line());
	}
}
