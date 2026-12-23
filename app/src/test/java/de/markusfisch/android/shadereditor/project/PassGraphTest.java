package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class PassGraphTest {
	private static final String MAIN = "void main() {}";
	private static final String SELF = "#pragma se input self " +
			"frame=previous\nuniform sampler2D last;";

	@Test
	public void g01ReadsOnlyEntryDependencies() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", MAIN)
				.put("broken.glsl", "#pragma se nonsense\n#include <x>\n")
				.put("empty.glsl", "")
				.put("notes.txt", new byte[]{(byte) 0xff});
		PassGraph graph = discover(files);
		assertTrue(graph.diagnostics.isEmpty());
		assertEquals(List.of("main.frag"), paths(graph.nodes));
		assertEquals(List.of(path("main.frag")), files.readPaths);
	}

	@Test
	public void g01KeepsDuplicateBasenamesApart() {
		PassGraph graph = discover(new MemoryProjectFiles()
				.put("main.frag", lines(
						input("b/blur.glsl", "later"),
						input("a/blur.glsl", "earlier"),
						MAIN))
				.put("a/blur.glsl", MAIN)
				.put("b/blur.glsl", MAIN));
		assertTrue(graph.diagnostics.isEmpty());
		assertEquals(List.of("a/blur.glsl", "b/blur.glsl", "main.frag"),
				paths(graph.nodes));
		assertEquals("b/blur.glsl",
				graph.entry.inputs.get(0).producer().file.toString());
		assertEquals("a/blur.glsl",
				graph.entry.inputs.get(1).producer().file.toString());
	}

	@Test
	public void g02DiamondRunsSharedProducerOnceInPathOrder() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines(
						input("c.glsl", "c"),
						input("b.glsl", "b"),
						input("d.glsl", "d"),
						MAIN))
				.put("b.glsl", lines(input("d.glsl", "d"), MAIN))
				.put("c.glsl", lines(input("d.glsl", "d"), MAIN))
				.put("d.glsl", MAIN);
		PassGraph graph = discover(files);
		assertTrue(graph.diagnostics.isEmpty());
		assertEquals(List.of("d.glsl", "b.glsl", "c.glsl", "main.frag"),
				paths(graph.nodes));
		PassGraph.Node d = graph.nodes.get(0);
		assertSame(d, graph.entry.inputs.get(2).producer());
		assertSame(d, graph.nodes.get(1).inputs.get(0).producer());
		assertEquals(4, files.reads);
	}

	@Test
	public void g02SameProducerReferencedTwiceIsOnePass() {
		PassGraph graph = discover(new MemoryProjectFiles()
				.put("main.frag", lines(
						input("p.glsl", "now"),
						previous("./sub/../p.glsl", "then"),
						MAIN))
				.put("p.glsl", MAIN));
		assertTrue(graph.diagnostics.isEmpty());
		assertEquals(List.of("p.glsl", "main.frag"), paths(graph.nodes));
		assertSame(graph.entry.inputs.get(0).producer(),
				graph.entry.inputs.get(1).producer());
	}

	@Test
	public void g03RejectsCurrentSelfRead() {
		PassGraph graph = discover(new MemoryProjectFiles()
				.put("main.frag", lines(
						"precision mediump float;",
						"#pragma se input self",
						"uniform sampler2D before;",
						MAIN)));
		assertEquals(List.of("ERROR main.frag:2 self is what the run just " +
						"before drew in this frame, and this pass runs " +
						"once: write self frame=previous"),
				messages(graph));
	}

	@Test
	public void g03RejectsMultiNodeCycleWithItsInputs() {
		PassGraph graph = discover(new MemoryProjectFiles()
				.put("main.frag", lines(input("pass/a.glsl", "a"), MAIN))
				.put("pass/a.glsl", lines(
						"// a",
						input("b.glsl", "b"),
						MAIN))
				.put("pass/b.glsl", lines(
						input("c.glsl", "c"),
						MAIN))
				.put("pass/c.glsl", lines(input("a.glsl", "a"), MAIN)));
		assertEquals(List.of("ERROR pass/a.glsl:2 Current-frame cycle, read " +
						"one of them with frame=previous: " +
						"pass/a.glsl -> pass/b.glsl -> pass/c.glsl -> " +
						"pass/a.glsl (pass/a.glsl:2 reads pass/b.glsl, " +
						"pass/b.glsl:1 reads pass/c.glsl, pass/c.glsl:1 " +
						"reads pass/a.glsl)"),
				messages(graph));
	}

	@Test
	public void g04SelfPreviousIsValidHistory() {
		PassGraph graph = discover(new MemoryProjectFiles()
				.put("main.frag", lines(
						SELF,
						MAIN)));
		assertTrue(graph.diagnostics.isEmpty());
		assertTrue(graph.entry.history);
		assertEquals(List.of("main.frag"), paths(graph.nodes));
	}

	@Test
	public void g04TwoPassPreviousCycleTerminates() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines(input("a.glsl", "a"), MAIN))
				.put("a.glsl", lines(previous("b.glsl", "b"), MAIN))
				.put("b.glsl", lines(previous("a.glsl", "a"), MAIN));
		PassGraph graph = discover(files);
		assertTrue(graph.diagnostics.isEmpty());
		assertEquals(List.of("a.glsl", "b.glsl", "main.frag"),
				paths(graph.nodes));
		assertTrue(graph.nodes.get(0).history);
		assertTrue(graph.nodes.get(1).history);
		assertFalse(graph.entry.history);
		assertEquals(3, files.reads);
	}

	@Test
	public void g05ProducerReachedOnlyThroughPreviousRunsEveryFrame() {
		PassGraph graph = discover(new MemoryProjectFiles()
				.put("main.frag", lines(previous("state.glsl", "s"), MAIN))
				.put("state.glsl", MAIN));
		assertTrue(graph.diagnostics.isEmpty());
		assertEquals(List.of("main.frag", "state.glsl"), paths(graph.nodes));
		PassGraph.Node state = graph.nodes.get(1);
		assertTrue(state.perFrame);
		assertTrue(state.history);
	}

	@Test
	public void g06PreviousReadGivesProducerHistoryWithoutBackbuffer() {
		PassGraph graph = discover(new MemoryProjectFiles()
				.put("main.frag", lines(
						input("now.glsl", "now"),
						previous("then.glsl", "then"),
						MAIN))
				.put("now.glsl", MAIN)
				.put("then.glsl", MAIN));
		assertTrue(graph.diagnostics.isEmpty());
		assertEquals(List.of("main.frag", "now.glsl", "then.glsl"),
				paths(sorted(graph.nodes)));
		assertFalse(graph.entry.inputs.get(0).producer().history);
		assertTrue(graph.entry.inputs.get(1).producer().history);
	}

	@Test
	public void annotatedBackbufferGivesOwnHistory() {
		PassGraph graph = discover(new MemoryProjectFiles()
				.put("main.frag", lines(
						"#pragma se input filter=linear",
						"uniform sampler2D backbuffer;",
						MAIN)));
		assertTrue(graph.diagnostics.isEmpty());
		assertTrue(graph.entry.history);
	}

	@Test
	public void itselfLastFrameBesideBackbufferIsNoError() {
		PassGraph graph = discover(new MemoryProjectFiles()
				.put("main.frag", lines(
						SELF,
						"uniform sampler2D backbuffer;",
						MAIN)));
		assertTrue(graph.diagnostics.isEmpty());
	}

	@Test
	public void g07UnusedInputWithMissingSourceIsAnError() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines(
						input("gone.glsl", "unused"),
						input("gone.png", "alsoUnused"),
						MAIN));
		PassGraph graph = discover(files);
		assertEquals(List.of(
						"ERROR main.frag:1 File not found: gone.glsl",
						"ERROR main.frag:3 File not found: gone.png"),
				messages(graph));
		assertEquals(List.of(path("main.frag"), path("gone.glsl"),
				path("gone.png")), files.readPaths);
	}

	@Test
	public void g07UnusedInputInCurrentCycleIsAnError() {
		PassGraph graph = discover(new MemoryProjectFiles()
				.put("main.frag", lines(input("a.glsl", "unused"), MAIN))
				.put("a.glsl", lines(input("main.frag", "unusedToo"), MAIN)));
		assertEquals(1, graph.diagnostics.size());
		assertTrue(graph.diagnostics.get(0).message().startsWith(
				"Current-frame cycle, read one of them with frame=previous: " +
						"a.glsl -> main.frag -> a.glsl"));
	}

	@Test
	public void reportsMissingEntry() {
		PassGraph graph = discover(new MemoryProjectFiles());
		assertEquals(List.of("ERROR main.frag:0 File not found: main.frag"),
				messages(graph));
	}

	@Test
	public void g09InitialImageIsReadAndReset() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines(
						"#pragma se output initial=\"seed.png\"",
						"uniform sampler2D backbuffer;",
						MAIN))
				.put("seed.png", Pictures.png(1, 2, 3));
		PassGraph graph = discover(files);
		assertTrue(graph.diagnostics.isEmpty());
		assertEquals(path("seed.png"), graph.entry.starts.get(0).image());
		assertEquals(List.of("main.frag"), paths(graph.reset));
		assertEquals(List.of(path("main.frag"), path("seed.png")),
				files.readPaths);
	}

	@Test
	public void g09InitialShaderIsDrawnOnlyOnReset() {
		PassGraph graph = discover(new MemoryProjectFiles()
				.put("main.frag", lines(
						"#pragma se output initial=\"seed.glsl\"",
						SELF,
						MAIN))
				.put("seed.glsl", MAIN));
		assertTrue(graph.diagnostics.isEmpty());
		PassGraph.Node seed = graph.entry.starts.get(0).pass();
		assertEquals(path("seed.glsl"), seed.file);
		assertFalse(seed.perFrame);
		assertTrue(graph.entry.perFrame);
		assertEquals(List.of("main.frag"), paths(graph.reset));
	}

	@Test
	public void g09InitialShaderReadingPassWithInitialShaderResetsItFirst() {
		PassGraph graph = discover(new MemoryProjectFiles()
				.put("main.frag", lines(
						"#pragma se output initial=\"i.glsl\"",
						SELF,
						input("p.glsl", "p"),
						MAIN))
				.put("i.glsl", lines(input("p.glsl", "p"), MAIN))
				.put("p.glsl", lines(
						"#pragma se output initial=\"j.glsl\"",
						SELF,
						MAIN))
				.put("j.glsl", MAIN));
		assertTrue(graph.diagnostics.isEmpty());
		assertEquals(List.of("p.glsl", "main.frag"), paths(graph.reset));
		assertEquals(List.of("i.glsl", "j.glsl"), perFrame(graph, false));
	}

	@Test
	public void g09PassesThatAreEachOthersInitialSourceAreACycle() {
		PassGraph graph = discover(new MemoryProjectFiles()
				.put("main.frag", lines(input("a.glsl", "a"), MAIN))
				.put("a.glsl", lines(
						"#pragma se output initial=\"b.glsl\"",
						SELF,
						MAIN))
				.put("b.glsl", lines(
						SELF,
						"#pragma se output initial=\"a.glsl\"",
						MAIN)));
		assertEquals(List.of("ERROR a.glsl:1 Initial source cycle, start one " +
						"of them from an image or from black: " +
						"a.glsl -> b.glsl -> a.glsl (a.glsl:1 starts as " +
						"b.glsl, b.glsl:3 starts as a.glsl)"),
				messages(graph));
		assertTrue(graph.reset.isEmpty());
	}

	@Test
	public void g09InitialWithoutHistoryReadersWarns() {
		PassGraph graph = discover(new MemoryProjectFiles()
				.put("main.frag", lines(
						"// seed",
						"#pragma se output initial=\"seed.png\"",
						MAIN))
				.put("seed.png", Pictures.png(1)));
		assertEquals(List.of("WARNING main.frag:2 initial has no effect " +
						"because nothing reads the previous frame of " +
						"main.frag, read it with frame=previous or remove " +
						"initial"),
				messages(graph));
	}

	@Test
	public void g09InitialReadByAnInitialShaderDoesNotWarn() {
		PassGraph graph = discover(new MemoryProjectFiles()
				.put("main.frag", lines(
						"#pragma se output initial=\"i.glsl\"",
						"uniform sampler2D backbuffer;",
						input("p.glsl", "p"),
						MAIN))
				.put("i.glsl", lines(input("p.glsl", "p"), MAIN))
				.put("p.glsl", lines(
						"#pragma se output initial=\"seed.png\"",
						MAIN))
				.put("seed.png", Pictures.png(1)));
		assertTrue(graph.diagnostics.isEmpty());
		assertEquals(List.of("p.glsl", "main.frag"), paths(graph.reset));
	}

	@Test
	public void missingInitialSourceIsAnError() {
		PassGraph graph = discover(new MemoryProjectFiles()
				.put("main.frag", lines(
						"uniform sampler2D backbuffer;",
						"#pragma se output initial=\"seed.glsl\"",
						MAIN)));
		assertEquals(List.of("ERROR main.frag:2 File not found: seed.glsl"),
				messages(graph));
	}

	@Test
	public void rejectsMorePassesThanTheLimit() {
		ProjectLimits limits = new ProjectLimits(16, 1000, 100, 64, 2, 100);
		PassGraph graph = PassGraph.discover(new CapturedFiles(
						new MemoryProjectFiles()
								.put("main.frag", lines(input("a.glsl", "a"),
										MAIN))
								.put("a.glsl", lines(input("b.glsl", "b"), MAIN))
								.put("b.glsl", MAIN), limits),
				path("main.frag"), limits, BuiltinNames.ALL);
		assertEquals(List.of("ERROR a.glsl:1 Project has more than the " +
				"limit of 2 passes"), messages(graph));
	}

	// A build draws at most 256 runs a frame; the pass that goes over
	// it is told, at its own line, with the number.
	@Test
	public void rejectsMoreRunsThanTheLimit() {
		String steps = "#pragma se pass steps=64\n";
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines(steps, input("a.glsl", "a"),
						input("b.glsl", "b"), input("c.glsl", "c"), MAIN))
				.put("a.glsl", lines(steps, MAIN))
				.put("b.glsl", lines(steps, MAIN))
				.put("c.glsl", lines(steps, MAIN));
		assertEquals(List.of(), messages(discover(files)));
		files.put("d.glsl", lines(steps, MAIN));
		files.put("c.glsl", lines(steps, input("d.glsl", "d"), MAIN));
		assertEquals(List.of("ERROR d.glsl:1 The passes of this build would " +
				"run more than 256 times a frame; lower steps=, levels= " +
				"or the turns of a loop, here or in another pass"), messages(discover(files)));
		// Also one without a line of its own that says steps=.
		files.put("d.glsl", MAIN);
		assertEquals(List.of("ERROR d.glsl:0 The passes of this build would " +
				"run more than 256 times a frame; lower steps=, levels= " +
				"or the turns of a loop, here or in another pass"), messages(discover(files)));
	}

	@Test
	public void everyLevelIsARun() {
		String levels = "#pragma se pass levels=8 steps=16\n";
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines(levels, input("a.glsl", "a"), MAIN))
				.put("a.glsl", lines("#pragma se pass levels=8 steps=16",
						MAIN));
		assertEquals(List.of(), messages(discover(files)));
		files.put("a.glsl", lines("#pragma se pass levels=9 steps=16",
				MAIN));
		assertEquals(1, discover(files).diagnostics.size());
	}

	// With levels= it reads what it drew just before, no cycle; through
	// another pass it still is one.
	@Test
	public void aPassOfLevelsReadsItself() {
		String self = lines("#pragma se input self",
				"uniform sampler2D before;");
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines(input("a.glsl", "a"), MAIN))
				.put("a.glsl", lines("#pragma se pass levels=2", self,
						MAIN));
		PassGraph graph = discover(files);
		assertEquals(List.of(), messages(graph));
		assertFalse(graph.nodes.get(0).history);
		// One rule for whatever runs more than once, and for what does not.
		for (String runs : List.of("steps=4", "levels=1 steps=4")) {
			files.put("a.glsl", lines("#pragma se pass " + runs, self,
					MAIN));
			assertEquals(List.of(), messages(discover(files)));
		}
		for (String once : List.of("levels=1", "steps=1", "scale=0.5")) {
			files.put("a.glsl", lines("#pragma se pass " + once, self,
					MAIN));
			assertEquals(1, messages(discover(files)).size());
		}
		files.put("a.glsl", lines("#pragma se pass levels=4",
				input("main.frag", "main"), MAIN));
		assertEquals(1, discover(files).diagnostics.size());
	}

	// A name kept free for a later version: a model.
	@Test
	public void aModelNamedByAnInputIsNotThereYet() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines(input("fish.obj", "fish"), MAIN))
				.put("fish.obj", "v 0 0 0\n");
		String expected = "ERROR main.frag:1 fish.obj is a model, which " +
				"this version does not use yet; it cannot be an input";
		assertEquals(List.of(expected), messages(discover(files)));
		// Whatever is in it, or nothing.
		files.put("fish.obj", MAIN);
		assertEquals(List.of(expected), messages(discover(files)));
		assertEquals(List.of(expected), messages(discover(
				new MemoryProjectFiles().put("main.frag",
						lines(input("fish.obj", "fish"), MAIN)))));
	}

	private static String input(String source, String name) {
		return "#pragma se input \"" + source + "\"\nuniform sampler2D " +
				name + ";";
	}

	private static String previous(String source, String name) {
		return "#pragma se input \"" + source + "\" frame=previous\n" +
				"uniform sampler2D " + name + ";";
	}

	private static String lines(String... lines) {
		return String.join("\n", lines) + "\n";
	}

	private static PassGraph discover(MemoryProjectFiles files) {
		return PassGraph.discover(new CapturedFiles(files,
				ProjectLimits.DEFAULT), path("main.frag"), ProjectLimits.DEFAULT,
				BuiltinNames.ALL);
	}

	private static List<String> messages(PassGraph graph) {
		List<String> messages = new ArrayList<>();
		for (ProjectDiagnostic d : graph.diagnostics) {
			messages.add(d.severity() + " " + d.file() + ":" + d.line() +
					" " + d.message());
		}
		return messages;
	}

	private static List<String> paths(List<PassGraph.Node> nodes) {
		List<String> paths = new ArrayList<>();
		for (PassGraph.Node node : nodes) {
			paths.add(node.file.toString());
		}
		return paths;
	}

	private static List<PassGraph.Node> sorted(List<PassGraph.Node> nodes) {
		List<PassGraph.Node> sorted = new ArrayList<>(nodes);
		sorted.sort((a, b) -> a.file.toString().compareTo(b.file.toString()));
		return sorted;
	}

	private static List<String> perFrame(PassGraph graph, boolean perFrame) {
		List<PassGraph.Node> matching = new ArrayList<>();
		for (PassGraph.Node node : sorted(graph.nodes)) {
			if (node.perFrame == perFrame) {
				matching.add(node);
			}
		}
		return paths(matching);
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
