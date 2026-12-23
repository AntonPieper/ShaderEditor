package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

// A pass X.frag with a vertex shader, X.vert beside it: what the plan
// holds of it, and what is wrong with it.
public class PassVertexTest {
	private static final String FRAGMENT = lines(
			"#version 300 es",
			"precision highp float;",
			"in vec3 colour;",
			"out vec4 fragColor;",
			"void main() { fragColor = vec4(colour, 1.0); }");

	@Test
	public void theVertBesideAPassIsItsVertexShader() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", FRAGMENT)
				.put("main.vert", vertex("#pragma se draw points vertices=3000 " +
						"blend=add"));
		Preparation preparation = prepare(files, "main.frag");
		assertEquals(List.of(), messages(preparation));
		RenderPlan plan = preparation.plan();
		RenderPlan.Vertex vertex = plan.programs().get(0).vertex();
		assertEquals(path("main.vert"), vertex.file());
		// Its directive is blanked, as a pass's are.
		assertEquals("", vertex.lines().get(1));
		HostDirective.Draw draw = plan.passes().get(0).draw();
		assertEquals(HostDirective.Mode.POINTS, draw.mode());
		assertEquals(3000, draw.vertices());
		assertEquals(1, draw.copies());
		assertEquals(HostDirective.Blend.ADD, draw.blend());
		// It travels with the pass, as an include does.
		assertEquals(List.of(path("main.frag"), path("main.vert")),
				usedPaths(preparation));
		assertEquals(FileRole.Kind.VERTEX,
				preparation.roles().get(path("main.vert")).kind());
		// Run on the vertex shader runs the pass.
		assertEquals(plan, prepare(files, "main.vert").plan());
	}

	// The two endings are spelled so: any other file is no part of a pass.
	@Test
	public void aFileSpelledOtherwiseIsNoVertexShader() {
		String text = vertex("#pragma se draw points vertices=3 blend=add");
		RenderPlan plan = prepare(new MemoryProjectFiles()
				.put("main.frag", FRAGMENT).put("main.VERT", text),
				"main.frag").plan();
		assertNull(plan.programs().get(0).vertex());
		plan = prepare(new MemoryProjectFiles()
				.put("main.FRAG", FRAGMENT).put("main.vert", text),
				"main.FRAG").plan();
		assertNull(plan.programs().get(0).vertex());
		// Run or read, it is the file it is.
		plan = prepare(new MemoryProjectFiles().put("main.frag", FRAGMENT)
				.put("main.VERT", FRAGMENT), "main.VERT").plan();
		assertEquals(path("main.VERT"), plan.programs().get(0).file());
	}

	// Two passes share a vertex shader through an include in each .vert;
	// its inputs are the pass's.
	@Test
	public void passesShareAVertexShaderByAnInclude() {
		String shared = lines("#pragma se draw points vertices=10 blend=mix",
				"#include \"shapes/dots.glsl\"");
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines(
						"#version 300 es",
						"#pragma se input \"a.frag\"",
						"uniform sampler2D a;",
						FRAGMENT.substring(FRAGMENT.indexOf('\n') + 1)))
				.put("main.vert", lines("#version 300 es", shared))
				.put("a.frag", FRAGMENT)
				.put("a.vert", lines("#version 300 es",
						"#pragma se input \"main.frag\" frame=previous",
						"uniform sampler2D before;", shared))
				.put("shapes/dots.glsl", lines("out vec3 colour;",
						"void main() { colour = vec3(1.0); " +
								"gl_Position = vec4(0.0); }"));
		Preparation preparation = prepare(files, "main.frag");
		assertEquals(List.of(), messages(preparation));
		RenderPlan plan = preparation.plan();
		// a.frag first, as main.frag reads it.
		RenderPlan.Pass a = plan.passes().get(0);
		assertEquals(path("a.vert"),
				plan.programs().get(a.program()).vertex().file());
		assertEquals(HostDirective.Blend.MIX, a.draw().blend());
		assertEquals("before", a.inputs().get(0).uniform());
		assertEquals(1, a.inputs().get(0).source().pass());
		assertEquals(path("main.vert"),
				plan.programs().get(1).vertex().file());
		assertEquals(List.of(path("a.vert"), path("main.vert")),
				preparation.roles().get(path("shapes/dots.glsl")).of());
	}

	// A .vert that is there but cannot be read is an error of the pass, not
	// a pass that covers its target; one that can is read whole once.
	@Test
	public void aVertThatCannotBeReadIsAnErrorOfThePass() {
		MemoryProjectFiles memory = new MemoryProjectFiles()
				.put("main.frag", FRAGMENT)
				.put("main.vert", vertex("#pragma se draw points vertices=1 " +
						"blend=add"));
		assertEquals(List.of("ERROR main.frag:0 Could not read main.vert: " +
				"permission lost"), messages(Preparation.prepare(
				new Streamed(memory, "permission lost"), path("main.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL)));
		Streamed readable = new Streamed(memory, null);
		assertNotNull(Preparation.prepare(readable, path("main.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL).plan());
		assertEquals(1, java.util.Collections.frequency(readable.whole,
				path("main.vert")));
	}

	// A store that reads a stream, as on a device: up to a limit, a read
	// of the whole file only without one. main.vert fails with failure.
	private static final class Streamed implements ProjectFiles {
		final List<ProjectPath> whole = new ArrayList<>();
		private final MemoryProjectFiles files;
		private final String failure;

		Streamed(MemoryProjectFiles files, String failure) {
			this.files = files;
			this.failure = failure;
		}

		@Override
		public Read read(ProjectPath path) {
			whole.add(path);
			return read(path, Long.MAX_VALUE);
		}

		@Override
		public Read read(ProjectPath path, long limit) {
			Read read = files.read(path);
			return read == null ? null
					: failure != null &&
					path.getFileName().equals("main.vert")
					? new Failed(failure)
					: ((Content) read).bytes().length > limit
					? new Failed(TOO_LARGE)
					: read;
		}
	}

	@Test
	public void oneNameInBothFilesIsOneInput() {
		String read = lines("#pragma se input \"pic.png\"",
				"uniform sampler2D pic;");
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("pic.png", Pictures.png(1))
				.put("main.frag", lines("#version 300 es", read,
						FRAGMENT.substring(FRAGMENT.indexOf('\n') + 1)))
				.put("main.vert", vertex("#pragma se draw points vertices=1 " +
						"blend=add", read));
		Preparation preparation = prepare(files, "main.frag");
		assertEquals(List.of(), messages(preparation));
		assertEquals(1, preparation.plan().passes().get(0).inputs().size());
		// Written otherwise, read the same: the defaults count.
		files.put("main.vert", vertex("#pragma se draw points vertices=1 blend=add",
				"#pragma se input \"pic.png\" filter=linear wrap=clamp",
				"uniform sampler2D pic;"));
		assertEquals(List.of(), messages(prepare(files, "main.frag")));
		files.put("main.vert", vertex("#pragma se draw points vertices=1 blend=add",
				"#pragma se input \"pic.png\" filter=nearest",
				"uniform sampler2D pic;"));
		assertEquals(List.of("ERROR main.vert:3 pic is an input in " +
				"main.frag:2 already, which reads it otherwise; write it " +
				"once"), messages(prepare(files, "main.frag")));
		// Each is told on its own first.
		files.put("main.vert", vertex("#pragma se draw points vertices=1 blend=add",
				"#pragma se input \"pic.png\" frame=current",
				"uniform sampler2D pic;"));
		assertEquals(List.of("ERROR main.vert:3 frame= applies only to a " +
				"pass, pic.png is a picture; remove it"),
				messages(prepare(files, "main.frag")));
	}

	// A pass named by either of its files is the same pass.
	@Test
	public void aPassReadThroughEitherFileIsReadOnce() {
		String a = lines("#pragma se input \"a.frag\"",
				"uniform sampler2D a;");
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines("#version 300 es", a,
						FRAGMENT.substring(FRAGMENT.indexOf('\n') + 1)))
				.put("main.vert", vertex("#pragma se draw points vertices=1 " +
						"blend=add", a.replace("a.frag", "a.vert")))
				.put("a.frag", FRAGMENT)
				.put("a.vert", vertex("#pragma se draw points vertices=1 " +
						"blend=add"));
		Preparation preparation = prepare(files, "main.frag");
		assertEquals(List.of(), messages(preparation));
		assertEquals(1, preparation.plan().passes().get(1).inputs().size());
		files.put("main.vert", vertex("#pragma se draw points vertices=1 blend=add",
				"#pragma se input \"a.frag\" output=bogus",
				"uniform sampler2D a;"));
		List<String> said = messages(prepare(files, "main.frag"));
		assertEquals(said.toString(), 1, said.size());
		assertTrue(said.get(0), said.get(0).startsWith(
				"ERROR main.vert:3 output=bogus"));
	}

	// Another pass is another read, whatever else is told of it.
	@Test
	public void anotherPassIsAnotherReadWhateverIsToldOfIt() {
		String other = lines("#version 300 es", "#pragma once",
				FRAGMENT.substring(FRAGMENT.indexOf('\n') + 1));
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines("#version 300 es",
						"#pragma se input \"a.frag\"",
						"uniform sampler2D pic;",
						FRAGMENT.substring(FRAGMENT.indexOf('\n') + 1)))
				.put("main.vert", vertex("#pragma se draw points vertices=1 " +
						"blend=add", "#pragma se input \"b.frag\"",
						"uniform sampler2D pic;"))
				.put("a.frag", FRAGMENT)
				.put("b.frag", other);
		assertTrue(messages(prepare(files, "main.frag")).contains(
				"ERROR main.vert:3 pic is an input in main.frag:2 already, " +
						"which reads it otherwise; write it once"));
	}

	@Test
	public void whatIsMissingOrMisplacedIsSaid() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", FRAGMENT)
				.put("main.vert", vertex());
		assertEquals(List.of("ERROR main.vert:1 main.vert does not say " +
				"what it draws: add #pragma se draw points vertices=1000 blend=add"),
				messages(prepare(files, "main.frag")));
		files.put("main.vert", vertex("#pragma se draw points vertices=5"));
		assertEquals(List.of("ERROR main.vert:2 Without blend= a later " +
				"version draws what is nearer over what is behind; this " +
				"one needs blend=add or blend=mix"),
				messages(prepare(files, "main.frag")));
		files.put("main.vert", vertex("#pragma se draw points vertices=5 " +
				"blend=add", "#pragma se target scale=0.5"));
		files.put("main.frag", lines("#version 300 es",
				"#pragma se draw points vertices=5 blend=add",
				FRAGMENT.substring(FRAGMENT.indexOf('\n') + 1)));
		assertEquals(List.of("ERROR main.frag:2 #pragma se draw belongs " +
				"in the vertex shader of a pass, a file main.vert beside " +
				"main.frag", "ERROR main.vert:3 The target of a pass is set in its " +
				"fragment shader, move this line to main.frag"),
				messages(prepare(files, "main.frag")));
		files.put("main.vert", vertex("#pragma se draw triangles " +
				"model=\"cube.obj\""));
		files.put("main.frag", FRAGMENT);
		assertEquals(List.of("ERROR main.vert:2 model= comes in a " +
				"later version, this one draws vertices=N"),
				messages(prepare(files, "main.frag")));
		// What it draws comes first, by GL's name; points=N is not one.
		String first = "ERROR main.vert:2 #pragma se draw needs what it " +
				"draws first, one of points|lines|line_strip|line_loop|" +
				"triangles|triangle_strip|triangle_fan, for example " +
				"#pragma se draw points vertices=1000 blend=add";
		files.put("main.vert", vertex("#pragma se draw points=5 blend=add"));
		assertEquals(List.of(first), messages(prepare(files, "main.frag")));
		files.put("main.vert", vertex("#pragma se draw vertices=5 " +
				"triangles blend=add"));
		assertEquals(List.of(first), messages(prepare(files, "main.frag")));
		files.put("main.vert", vertex("#pragma se draw Lines vertices=5 " +
				"blend=add"));
		assertEquals(List.of(first), messages(prepare(files, "main.frag")));
		files.put("main.vert", vertex("#pragma se draw triangle_fan " +
				"blend=add"));
		assertEquals(List.of("ERROR main.vert:2 #pragma se draw needs how " +
				"many vertices it draws, for example #pragma se draw " +
				"triangle_fan vertices=1000 blend=add"),
				messages(prepare(files, "main.frag")));
		files.put("main.vert", vertex("#pragma se draw lines vertices=4 " +
				"copies=1.5 blend=add"));
		assertEquals(List.of("ERROR main.vert:2 Invalid copies=1.5, write " +
				"a whole number such as copies=64"),
				messages(prepare(files, "main.frag")));
		files.put("main.vert", vertex("#pragma se draw lines vertices=4 " +
				"copies=0 blend=add"));
		assertEquals(List.of("ERROR main.vert:2 copies=0 must be at least " +
				"1 and at most 1000000"),
				messages(prepare(files, "main.frag")));
	}

	// Each of GL's seven modes is read by its name, copies as written.
	@Test
	public void everyModeIsReadByGlsName() {
		for (HostDirective.Mode mode : HostDirective.Mode.values()) {
			String name = mode.name().toLowerCase(java.util.Locale.ROOT);
			MemoryProjectFiles files = new MemoryProjectFiles()
					.put("main.frag", FRAGMENT)
					.put("main.vert", vertex("#pragma se draw " + name +
							" vertices=12 copies=3 blend=mix"));
			Preparation preparation = prepare(files, "main.frag");
			assertEquals(name, List.of(), messages(preparation));
			HostDirective.Draw draw = preparation.plan().passes().get(0)
					.draw();
			assertEquals(mode, draw.mode());
			assertEquals(12, draw.vertices());
			assertEquals(3, draw.copies());
		}
	}

	// Vertices times copies times runs, of all passes, at most a million;
	// the pass that goes over is told.
	@Test
	public void aFrameDrawsAtMostAMillionVertices() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines("#version 300 es",
						"#pragma se target steps=2",
						"#pragma se input \"a.frag\"",
						"uniform sampler2D a;",
						FRAGMENT.substring(FRAGMENT.indexOf('\n') + 1)))
				.put("main.vert", vertex("#pragma se draw triangles " +
						"vertices=3000 copies=100 blend=add"))
				.put("a.frag", lines("#version 300 es",
						"#pragma se target steps=4",
						FRAGMENT.substring(FRAGMENT.indexOf('\n') + 1)))
				.put("a.vert", vertex("#pragma se draw lines " +
						"vertices=1000 copies=100 blend=add"));
		// 1000 * 100 * 4 + 3000 * 100 * 2 is a million.
		assertEquals(List.of(), messages(prepare(files, "main.frag")));
		files.put("main.vert", vertex("#pragma se draw triangles " +
				"vertices=3000 copies=101 blend=add"));
		// Counted in the order of the passes, a is the one that goes over.
		assertEquals(List.of("ERROR a.vert:2 The passes of this build " +
				"would draw more than 1000000 vertices a frame, copies " +
				"counted; lower vertices= or copies= here or in another " +
				"pass"), messages(prepare(files, "main.frag")));
		// And each level draws them.
		files.put("main.vert", vertex("#pragma se draw points " +
				"vertices=1 blend=add"));
		files.put("a.frag", files.text("a.frag").replace("steps=4",
				"steps=4 levels=3"));
		assertEquals(1, messages(prepare(files, "main.frag")).size());
		files.put("a.frag", files.text("a.frag").replace(" levels=3", ""));
		files.put("main.vert", vertex("#pragma se draw points " +
				"vertices=1000001 blend=add"));
		assertEquals(List.of("ERROR main.vert:2 vertices=1000001 must be " +
				"at least 1 and at most 1000000"),
				messages(prepare(files, "main.frag")));
		files.put("main.vert", vertex("#pragma se draw points " +
				"vertices=1 copies=1000001 blend=add"));
		assertEquals(List.of("ERROR main.vert:2 copies=1000001 must be " +
				"at least 1 and at most 1000000"),
				messages(prepare(files, "main.frag")));
	}

	// What a pass starts as is drawn in the first frame, beside all that
	// is drawn in every one.
	@Test
	public void aFirstFrameIsOfTheSameBudget() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines("#version 300 es",
						"#pragma se target initial=\"seed.frag\"",
						"uniform sampler2D backbuffer;",
						FRAGMENT.substring(FRAGMENT.indexOf('\n') + 1)))
				.put("main.vert", vertex("#pragma se draw points " +
						"vertices=400000 blend=add"))
				.put("seed.frag", FRAGMENT)
				.put("seed.vert", vertex("#pragma se draw points " +
						"vertices=1000 copies=600 blend=add"));
		assertEquals(List.of(), messages(prepare(files, "main.frag")));
		String over = " The passes of this build would draw more than " +
				"1000000 vertices a frame, copies counted; lower " +
				"vertices= or copies= here or in another pass";
		files.put("seed.vert", vertex("#pragma se draw points " +
				"vertices=1000 copies=601 blend=add"));
		assertEquals(List.of("ERROR seed.vert:2" + over),
				messages(prepare(files, "main.frag")));
		files.put("seed.vert", vertex("#pragma se draw points " +
				"vertices=1000000 copies=1000000 blend=add"));
		assertEquals(List.of("ERROR seed.vert:2" + over),
				messages(prepare(files, "main.frag")));
		// A pass of every frame that another starts as is drawn twice in
		// the first.
		files.put("main.frag", lines("#version 300 es",
				"#pragma se target initial=\"seed.frag\"",
				"#pragma se input \"seed.frag\"",
				"uniform sampler2D seed;",
				"uniform sampler2D backbuffer;",
				FRAGMENT.substring(FRAGMENT.indexOf('\n') + 1)));
		files.put("seed.vert", vertex("#pragma se draw points " +
				"vertices=300001 blend=add"));
		assertEquals(List.of("ERROR seed.vert:2" + over),
				messages(prepare(files, "main.frag")));
		files.put("seed.vert", vertex("#pragma se draw points " +
				"vertices=300000 blend=add"));
		assertEquals(List.of(), messages(prepare(files, "main.frag")));
	}

	// What a pass starts as is not drawn where nothing reads it: not in
	// the first frame, nor in the budget.
	@Test
	public void aFirstFrameNothingReadsIsNotCounted() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines("#version 300 es",
						"#pragma se target initial=\"seed.frag\"",
						FRAGMENT.substring(FRAGMENT.indexOf('\n') + 1)))
				.put("main.vert", vertex("#pragma se draw points " +
						"vertices=600000 blend=add"))
				.put("seed.frag", FRAGMENT)
				.put("seed.vert", vertex("#pragma se draw points " +
						"vertices=500000 blend=add"));
		assertEquals(List.of(unread("main.frag")),
				messages(prepare(files, "main.frag")));
		// Nor is what a shader reads that is itself not drawn for it.
		files.put("seed.frag", lines("#version 300 es",
				"#pragma se target initial=\"first.frag\"",
				"#pragma se input \"mid.frag\"",
				"uniform sampler2D mid;",
				FRAGMENT.substring(FRAGMENT.indexOf('\n') + 1)));
		files.put("mid.frag", lines("#version 300 es",
				"#pragma se target initial=\"first.frag\"",
				FRAGMENT.substring(FRAGMENT.indexOf('\n') + 1)));
		files.put("first.frag", FRAGMENT);
		files.put("first.vert", vertex("#pragma se draw points " +
				"vertices=500000 blend=add"));
		assertEquals(List.of(unread("main.frag"), unread("mid.frag"),
						unread("seed.frag")),
				messages(prepare(files, "main.frag")).stream().sorted()
						.toList());
	}

	private static String unread(String pass) {
		return "WARNING " + pass + ":2 initial has no effect because " +
				"nothing reads the previous frame of " + pass +
				", read it with frame=previous or remove initial";
	}

	// A 32-bit float target is never blended.
	@Test
	public void aFullFloatTargetIsNotBlended() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines("#version 300 es",
						"#pragma se target format=rg32f",
						FRAGMENT.substring(FRAGMENT.indexOf('\n') + 1)))
				.put("main.vert", vertex("#pragma se draw points vertices=5 " +
						"blend=add"));
		assertEquals(List.of("ERROR main.vert:2 blend=add into a 32-bit " +
				"float target is not possible; write format=rg16f in " +
				"main.frag"), messages(prepare(files, "main.frag")));
	}

	private static String vertex(String... head) {
		List<String> lines = new ArrayList<>();
		lines.add("#version 300 es");
		lines.addAll(List.of(head));
		lines.add("out vec3 colour;");
		lines.add("void main() { colour = vec3(1.0); " +
				"gl_Position = vec4(0.0); }");
		return lines(lines.toArray(new String[0]));
	}

	private static Preparation prepare(MemoryProjectFiles files,
			String entry) {
		return Preparation.prepare(files, path(entry), ProjectLimits.DEFAULT,
				BuiltinNames.ALL);
	}

	private static List<ProjectPath> usedPaths(Preparation preparation) {
		List<ProjectPath> paths = new ArrayList<>();
		for (SourceAssembly.Dependency used : preparation.uses()) {
			paths.add(used.path());
		}
		return paths;
	}

	private static List<String> messages(Preparation preparation) {
		List<String> messages = new ArrayList<>();
		for (ProjectDiagnostic d : preparation.diagnostics()) {
			messages.add(d.severity() + " " + d.file() + ":" + d.line() +
					" " + d.message());
		}
		return messages;
	}

	private static String lines(String... lines) {
		return String.join("\n", lines) + "\n";
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
