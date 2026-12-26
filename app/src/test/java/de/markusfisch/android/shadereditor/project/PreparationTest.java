package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.HostDirective.Filter;
import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.HostDirective.Frame;
import de.markusfisch.android.shadereditor.project.HostDirective.Mipmap;
import de.markusfisch.android.shadereditor.project.HostDirective.Order;
import de.markusfisch.android.shadereditor.project.HostDirective.TextureKind;
import de.markusfisch.android.shadereditor.project.HostDirective.Wrap;
import de.markusfisch.android.shadereditor.project.RenderPlan.Pass;
import de.markusfisch.android.shadereditor.project.RenderPlan.Program;
import de.markusfisch.android.shadereditor.project.RenderPlan.Sampling;
import de.markusfisch.android.shadereditor.project.RenderPlan.Source;

public class PreparationTest {
	private static final String MAIN = "void main() {}";
	private static final Sampling NEAREST = new Sampling(Filter.NEAREST,
			Filter.NEAREST, Mipmap.NONE, Wrap.CLAMP, Wrap.CLAMP);

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	@Test
	public void plansDiamondWithResolvedInputs() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines(
						"#version 300 es",
						"#pragma se input \"pass/c.glsl\"",
						"uniform sampler2D c;",
						"#pragma se input \"pass/b.glsl\" filter=linear",
						"uniform sampler2D b;",
						"#pragma se input \"noise.png\" wrap=repeat",
						"uniform sampler2D noise;",
						"#pragma se pass scale=0.5 present=linear",
						MAIN))
				.put("pass/b.glsl", lines(input("d.glsl", "d"), MAIN))
				.put("pass/c.glsl", lines(input("d.glsl", "d"), MAIN))
				.put("pass/d.glsl", MAIN)
				.put("noise.png", Pictures.png(1, 2));
		Preparation preparation = prepare(files);
		assertTrue(preparation.diagnostics().isEmpty());
		RenderPlan plan = preparation.plan();
		assertEquals(List.of("pass/d.glsl", "pass/b.glsl", "pass/c.glsl",
				"main.frag"), programFiles(plan));
		assertEquals(3, plan.output());
		assertTrue(plan.reset().isEmpty());

		Pass main = plan.passes().get(3);
		assertEquals(3, main.program());
		assertEquals(List.of(
						new RenderPlan.Input("c", TextureKind.FLAT, Source.pass(2),
								Frame.CURRENT, NEAREST, path("main.frag"), 2),
						new RenderPlan.Input("b", TextureKind.FLAT, Source.pass(1),
								Frame.CURRENT, new Sampling(Filter.LINEAR,
								Filter.LINEAR, Mipmap.NONE, Wrap.CLAMP,
								Wrap.CLAMP), path("main.frag"), 4),
						new RenderPlan.Input("noise", TextureKind.FLAT,
								Source.image(path("noise.png")), Frame.CURRENT,
								new Sampling(Filter.LINEAR, Filter.LINEAR,
										Mipmap.NONE, Wrap.REPEAT, Wrap.REPEAT),
								path("main.frag"), 6)),
				main.inputs());
		assertEquals(new RenderPlan.Target(0.5, 0, 0, Format.RGBA8, 0,
				Filter.LINEAR, 0, 1, 1, Order.DOWN, path("main.frag"), 8), main.target());
		assertEquals(Source.pass(0),
				plan.passes().get(1).inputs().get(0).source());
		assertEquals(Source.pass(0),
				plan.passes().get(2).inputs().get(0).source());
		assertEquals(new RenderPlan.Target(1, 0, 0, Format.RGBA8, 0,
				Filter.NEAREST, 0, 1, 1, Order.DOWN, path("pass/d.glsl"), 0),
				plan.passes().get(0).target());
		for (Pass pass : plan.passes()) {
			assertTrue(pass.perFrame());
			assertFalse(pass.history());
			assertEquals(List.of(), pass.starts());
		}

		Program program = plan.programs().get(3);
		assertEquals(1, program.head());
		assertTrue(program.text().startsWith("#version 300 es\n\n" +
				"uniform sampler2D c;\n\n"));
		assertEquals(9, program.sourceMap().locate(9).line());
		assertEquals(List.of(ProjectManifest.FILE, path("main.frag"),
				path("pass/c.glsl"), path("pass/d.glsl"), path("pass/b.glsl"),
				path("noise.png")), files.readPaths);
		assertEquals(List.of("main.frag", "pass/c.glsl", "pass/d.glsl",
				"pass/b.glsl", "noise.png"), filePaths(preparation));
	}

	@Test
	public void plansHistoryAndPreviousReads() {
		RenderPlan plan = prepare(new MemoryProjectFiles()
				.put("main.frag", lines(
						"#pragma se input \"state.glsl\" frame=previous",
						"uniform sampler2D state;",
						MAIN))
				.put("state.glsl", lines(
						"#pragma se input mag=linear",
						"uniform sampler2D backbuffer;",
						MAIN))).plan();
		assertNotNull(plan);
		assertEquals(List.of("main.frag", "state.glsl"), programFiles(plan));
		RenderPlan.Input state = plan.passes().get(0).inputs().get(0);
		assertEquals(Source.pass(1), state.source());
		assertEquals(Frame.PREVIOUS, state.frame());
		RenderPlan.Input backbuffer = plan.passes().get(1).inputs().get(0);
		assertEquals(Source.pass(1), backbuffer.source());
		assertEquals(Frame.PREVIOUS, backbuffer.frame());
		assertEquals(new Sampling(Filter.NEAREST, Filter.LINEAR, Mipmap.NONE,
				Wrap.CLAMP, Wrap.CLAMP), backbuffer.sampling());
		assertFalse(plan.passes().get(0).history());
		assertTrue(plan.passes().get(1).history());
	}

	@Test
	public void plansCameraAsEngineSampler() {
		RenderPlan plan = prepare(new MemoryProjectFiles()
				.put("main.frag", lines(
						"#pragma se input filter=linear",
						"uniform samplerExternalOES cameraBack;",
						MAIN))).plan();
		assertNotNull(plan);
		RenderPlan.Input camera = plan.passes().get(0).inputs().get(0);
		assertEquals(Source.ENGINE, camera.source());
		assertEquals(new Sampling(Filter.LINEAR, Filter.LINEAR, Mipmap.NONE,
				Wrap.CLAMP, Wrap.CLAMP), camera.sampling());
	}

	// Nothing smooths samples: nearest and clamp, unless the line says.
	@Test
	public void plansTheMicrophoneAsAWordWithItsOwnSampling() {
		RenderPlan plan = prepare(new MemoryProjectFiles()
				.put("main.frag", lines(
						"#pragma se input microphone",
						"uniform highp sampler2D heard;",
						"#pragma se input microphone filter=linear wrap=repeat",
						"uniform highp sampler2D room;",
						MAIN))).plan();
		assertNotNull(plan);
		var inputs = plan.passes().get(0).inputs();
		assertEquals(Source.word("microphone"), inputs.get(0).source());
		assertEquals(Sampling.PASS, inputs.get(0).sampling());
		assertEquals(new Sampling(Filter.LINEAR, Filter.LINEAR, Mipmap.NONE,
				Wrap.REPEAT, Wrap.REPEAT), inputs.get(1).sampling());
		assertEquals(1, plan.passes().size());
	}

	@Test
	public void theMicrophoneInQuotesIsAFile() {
		var quoted = prepare(new MemoryProjectFiles()
				.put("main.frag", lines(
						"#pragma se input \"microphone\"",
						"uniform sampler2D heard;",
						MAIN)));
		assertNull(quoted.plan());
		assertEquals(List.of("ERROR main.frag:1 File not found: microphone " +
				"(the microphone is read without quotes)"), messages(quoted));
	}

	// An #include or a sound cannot be written without them.
	@Test
	public void onlyAnInputIsToldToLeaveTheQuotes() {
		for (String line : List.of("#include <sound>", "#include \"sound\"",
				"#pragma se sound \"sound\"")) {
			String message = messages(prepare(new MemoryProjectFiles()
					.put("main.frag", lines(line, MAIN)))).get(0);
			assertFalse(message, message.contains("without quotes"));
		}
	}

	@Test
	public void cameraWrapIsAnErrorWithoutPlan() {
		Preparation preparation = prepare(new MemoryProjectFiles()
				.put("main.frag", lines(
						"#pragma se input wrap=repeat",
						"uniform samplerExternalOES cameraFront;",
						MAIN)));
		assertNull(preparation.plan());
		assertEquals(List.of("ERROR main.frag:1 Camera images can only be " +
				"read with wrap=clamp, remove wrap="), messages(preparation));
	}

	// A pass and the backbuffer are read with mipmaps as asked; the
	// engine makes them after every draw.
	@Test
	public void passesAndTheBackbufferKeepTheirMipmapFilter() {
		RenderPlan plan = prepare(new MemoryProjectFiles()
				.put("main.frag", lines(
						"#pragma se input \"a.frag\" mipmap=linear",
						"uniform sampler2D a;",
						"#pragma se input filter=linear mipmap=nearest",
						"uniform sampler2D backbuffer;",
						MAIN))
				.put("a.frag", MAIN + "\n")).plan();
		var inputs = plan.passes().get(plan.output()).inputs();
		assertEquals(Mipmap.LINEAR, inputs.get(0).sampling().mipmap());
		assertEquals(new Sampling(Filter.LINEAR, Filter.LINEAR,
				Mipmap.NEAREST, Wrap.CLAMP, Wrap.CLAMP),
				inputs.get(1).sampling());
	}

	@Test
	public void cameraMipmapIsAnError() {
		Preparation preparation = prepare(new MemoryProjectFiles()
				.put("main.frag", lines(
						"#pragma se input mipmap=linear",
						"uniform samplerExternalOES cameraFront;",
						MAIN)));
		assertNull(preparation.plan());
		assertEquals(List.of("ERROR main.frag:1 Camera images have no " +
				"mipmaps, remove mipmap="), messages(preparation));
	}

	@Test
	public void plansInitialSourcesInResetOrder() {
		RenderPlan plan = prepare(new MemoryProjectFiles()
				.put("main.frag", lines(
						"#pragma se output initial=\"i.glsl\"",
						"uniform sampler2D backbuffer;",
						"#pragma se input \"p.glsl\"",
						"uniform sampler2D p;",
						MAIN))
				.put("i.glsl", lines(
						"#pragma se input \"p.glsl\"",
						"uniform sampler2D p;",
						MAIN))
				.put("p.glsl", lines(
						"#pragma se output initial=\"seed.png\"",
						"uniform sampler2D backbuffer;",
						MAIN))
				.put("seed.png", Pictures.png(1))).plan();
		assertNotNull(plan);
		assertEquals(List.of("p.glsl", "i.glsl", "main.frag"),
				programFiles(plan));
		assertEquals(List.of(0, 2), plan.reset());
		assertEquals(Source.image(path("seed.png")),
				plan.passes().get(0).starts().get(0).source());
		assertEquals(Source.pass(1),
				plan.passes().get(2).starts().get(0).source());
		assertFalse(plan.passes().get(1).perFrame());
		assertTrue(plan.passes().get(0).perFrame());
	}

	@Test
	public void readsValidManifestAsDependency() {
		Preparation preparation = prepare(new MemoryProjectFiles()
				.put("main.frag", MAIN)
				.put("shader-project.json", "{\"projectVersion\": 1}"));
		assertNotNull(preparation.plan());
		assertTrue(preparation.diagnostics().isEmpty());
		assertEquals(List.of("shader-project.json", "main.frag"),
				filePaths(preparation));
		assertEquals("r1",
				preparation.files().get(ProjectManifest.FILE).revision());
		assertEquals("r0",
				preparation.files().get(path("main.frag")).revision());
	}

	@Test
	public void continuedMacroLineIncludesNothing() {
		String main = lines("#define A \\", "#include \"lib.glsl\"", MAIN);
		Preparation preparation = prepare(new MemoryProjectFiles()
				.put("main.frag", main)
				.put("lib.glsl", "float f;\n"));
		assertTrue(preparation.diagnostics().isEmpty());
		assertEquals(List.of("main.frag"), filePaths(preparation));
		assertEquals(main, preparation.plan().programs().get(0).text());
	}

	@Test
	public void continuedLineCommentHidesHostDirective() {
		String main = lines("// c \\", "#pragma se input \"a.png\"",
				"uniform sampler2D a;", MAIN);
		Preparation preparation = prepare(new MemoryProjectFiles()
				.put("main.frag", main)
				.put("a.png", Pictures.png(1)));
		assertTrue(preparation.diagnostics().isEmpty());
		assertTrue(preparation.plan().passes().get(0).inputs().isEmpty());
		assertEquals(main, preparation.plan().programs().get(0).text());
	}

	@Test
	public void planSaysHowATextureIsReadNotHowItIsDeclared() {
		Preparation preparation = prepare(new MemoryProjectFiles()
				.put("main.frag", lines(
						"#pragma se input \"sky.png\"", "uniform samplerCube sky;",
						"#pragma se input filter=linear",
						"uniform samplerExternalOES cameraBack;", MAIN))
				.put("sky.png", Pictures.png(1)));
		assertTrue(preparation.diagnostics().isEmpty());
		List<RenderPlan.Input> inputs =
				preparation.plan().passes().get(0).inputs();
		assertEquals(TextureKind.CUBE, inputs.get(0).texture());
		assertEquals(TextureKind.EXTERNAL, inputs.get(1).texture());
	}

	@Test
	public void invalidManifestIsAnErrorButDependenciesAreComplete() {
		Preparation preparation = prepare(new MemoryProjectFiles()
				.put("main.frag", lines(
						"#pragma se input \"a.png\"",
						"uniform sampler2D a;",
						MAIN))
				.put("a.png", Pictures.png(1))
				.put("shader-project.json",
						"{\n\"projectVersion\": 2\n}"));
		assertNull(preparation.plan());
		assertEquals(List.of("ERROR shader-project.json:2 Unsupported " +
				"projectVersion 2, this app reads version 1"),
				messages(preparation));
		assertEquals(List.of("shader-project.json", "main.frag", "a.png"),
				filePaths(preparation));
	}

	@Test
	public void missingManifestEntryIsAnError() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", MAIN)
				.put("shader-project.json", "{\"entry\": \"missing.glsl\"}");
		Preparation preparation = prepare(files);
		assertNull(preparation.plan());
		assertEquals(List.of("ERROR shader-project.json:0 Entry " +
				"missing.glsl in shader-project.json does not exist"),
				messages(preparation));
		assertEquals(List.of(ProjectManifest.FILE, path("main.frag"),
				path("missing.glsl")), files.readPaths);
		assertNotNull(prepare(new MemoryProjectFiles()
				.put("main.frag", MAIN)
				.put("other.glsl", MAIN)
				.put("shader-project.json", "{\"entry\": \"other.glsl\"}"))
				.plan());
	}

	@Test
	public void versionControlFoldersAreNotDependencies() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines("#include \"sub/../.git/config\"",
						MAIN));
		Preparation preparation = prepare(files);
		assertNull(preparation.plan());
		assertEquals(List.of("ERROR main.frag:1 Path is inside a " +
				"version-control folder: sub/../.git/config"),
				messages(preparation));
		assertEquals(List.of(ProjectManifest.FILE, path("main.frag")),
				files.readPaths);
	}

	@Test
	public void invalidDirectivesKeepTheirPathsAsDependencies() {
		Preparation preparation = prepare(new MemoryProjectFiles()
				.put("main.frag", lines(
						"#pragma se input \"a.png\" filter=garbage",
						"uniform sampler2D a;",
						"#pragma se input \"b.png\" wrap=clamp wrap=clamp",
						"uniform sampler2D b;",
						"#pragma se input \"c.glsl\"",
						"float notADeclaration;",
						"#pragma se output bogus=1 initial=\"seed.png\"",
						MAIN))
				.put("a.png", Pictures.png(1))
				.put("b.png", Pictures.png(1))
				.put("c.glsl", lines("#include \"lib.glsl\"", MAIN))
				.put("lib.glsl", "#pragma se input \"d.png\"\n")
				.put("d.png", Pictures.png(1))
				.put("seed.png", Pictures.png(1)));
		assertNull(preparation.plan());
		assertEquals(5, preparation.diagnostics().size());
		assertEquals(List.of("main.frag", "a.png", "b.png", "c.glsl",
				"lib.glsl", "d.png", "seed.png"), filePaths(preparation));
	}

	@Test
	public void manifestThatIsNotTextIsAnError() {
		Preparation preparation = prepare(new MemoryProjectFiles()
				.put("main.frag", MAIN)
				.put("shader-project.json", new byte[]{(byte) 0xc3}));
		assertNull(preparation.plan());
		assertEquals(List.of("ERROR shader-project.json:0 " +
				"shader-project.json is not UTF-8 text"), messages(preparation));
	}

	// Equality ignores the words, so they are asked for themselves.
	@Test
	public void aManifestBelowTheTopKeepsItsWords() {
		var warnings = prepare(new MemoryProjectFiles()
				.put("Fire/main.frag", MAIN)
				.put("Fire/shader-project.json", new byte[]{(byte) 0xc3}),
				"Fire/main.frag").diagnostics();
		assertEquals(1, warnings.size());
		assertEquals(Said.Kind.NOT_UTF8, warnings.get(0).said().kind());
	}

	@Test
	public void manifestBelowTheRootIsAnOrdinaryFile() {
		Preparation preparation = Preparation.prepare(new MemoryProjectFiles()
						.put("sub/main.frag", MAIN)
						.put("sub/shader-project.json", "nonsense"),
				path("sub/main.frag"), ProjectLimits.DEFAULT, BuiltinNames.ALL);
		assertNotNull(preparation.plan());
		assertEquals(List.of("sub/main.frag"), filePaths(preparation));
	}

	@Test
	public void aBrokenManifestBelowTheRootIsSaid() {
		Preparation preparation = Preparation.prepare(new MemoryProjectFiles()
						.put("sub/main.frag", MAIN)
						.put("sub/shader-project.json", "nonsense"),
				path("sub/main.frag"), ProjectLimits.DEFAULT, BuiltinNames.ALL);
		assertNotNull(preparation.plan());
		assertEquals(1, preparation.diagnostics().size());
		ProjectDiagnostic said = preparation.diagnostics().get(0);
		assertEquals(ProjectDiagnostic.Severity.WARNING, said.severity());
		assertEquals(path("sub/shader-project.json"), said.file());
	}

	@Test
	public void cycleKeepsEveryDependency() {
		Preparation preparation = prepare(new MemoryProjectFiles()
				.put("main.frag", lines(
						"#pragma se input \"a.glsl\"",
						"uniform sampler2D a;",
						MAIN))
				.put("a.glsl", lines(
						"#include \"lib.glsl\"",
						"#pragma se input \"main.frag\"",
						"uniform sampler2D m;",
						"#pragma se input \"a.png\"",
						"uniform sampler2D img;",
						MAIN))
				.put("lib.glsl", "float f;\n")
				.put("a.png", Pictures.png(1)));
		assertNull(preparation.plan());
		assertEquals(1, preparation.diagnostics().size());
		assertEquals(List.of("main.frag", "a.glsl", "lib.glsl", "a.png"),
				filePaths(preparation));
	}

	@Test
	public void sharedIncludeIsReadOnce() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines(
						"#include \"lib.glsl\"",
						"#pragma se input \"a.glsl\"",
						"uniform sampler2D a;",
						MAIN))
				.put("a.glsl", lines("#include \"lib.glsl\"", MAIN))
				.put("lib.glsl", "float f;\n");
		Preparation preparation = prepare(files);
		assertNotNull(preparation.plan());
		assertEquals(4, files.reads);
		assertEquals(3, preparation.files().size());
	}

	@Test
	public void aFileNamedAsAnotherLanguageIsNotRunAsGlsl() {
		String refused = " is named as a shader in another language " +
				"than GLSL, which ShaderEditor does not run; rename it if " +
				"it is GLSL";
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.wgsl", MAIN + "\n")
				.put("reads.frag", lines("#pragma se input \"fx/blur.wgsl\"",
						"uniform sampler2D blur;", MAIN))
				.put("fx/blur.wgsl", MAIN + "\n")
				.put("includes.frag", lines("#include \"lib.agsl\"", MAIN))
				.put("lib.agsl", "float one() { return 1.0; }\n")
				.put("picture.frag", lines("#pragma se input \"noise.wgsl\"",
						"uniform sampler2D noise;", MAIN))
				.put("noise.wgsl", Pictures.png(1));

		assertEquals(List.of("ERROR main.wgsl:0" + refused),
				messages(prepare(files, "main.wgsl")));
		assertEquals(List.of("ERROR reads.frag:1 fx/blur.wgsl is named as " +
						"another shading language: write as=text, or as=glsl " +
						"if it is GLSL"),
				messages(prepare(files, "reads.frag")));
		// Included text is in the language of the file that includes it.
		Preparation including = prepare(files, "includes.frag");
		assertNotNull(including.plan());
		assertEquals("lib.agsl",
				including.uses().get(1).path().toString());
		// Kind comes first: a picture is a texture whatever its name.
		assertNotNull(prepare(files, "picture.frag").plan());
	}

	// A file is the user's text. What a compiler cannot read of it is
	// seen to where it is compiled, not by refusing the file.
	@Test
	public void aShaderWithMoreThanAsciiIsPreparedAsItIs() {
		String text = lines("// Gr\u00fc\u00dfe \u4e16\u754c",
				"void main() {\u00a0", "}");
		Preparation preparation = prepare(new MemoryProjectFiles()
				.put("main.frag", text));
		assertNotNull(preparation.plan());
		assertEquals(List.of("WARNING main.frag:2 Character \u00a0 " +
				"(U+00A0) outside a comment is read as a space: shader " +
				"compilers read only ASCII code; replace it"),
				messages(preparation));
		assertEquals(text, preparation.plan().programs().get(0).text());
	}

	@Test
	public void entryMustBeTextWithAMainWhateverItIsCalled() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("shader.frag", Pictures.png(1))
				.put("data.frag", new byte[]{(byte) 0xff, (byte) 0xfe})
				.put("lib.frag", "float one() { return 1.0; }\n")
				.put("picture.png", MAIN + "\n")
				.put("notes", MAIN + "\n");

		assertEquals(List.of("ERROR shader.frag:0 is a picture, not " +
				"a shader"), messages(prepare(files,
				"shader.frag")));
		assertEquals(List.of("ERROR data.frag:0 is not text"),
				messages(prepare(files, "data.frag")));
		assertEquals(List.of("ERROR lib.frag:0 defines no main, so it " +
				"cannot run"), messages(prepare(files, "lib.frag")));
		// The name says nothing: these two run.
		assertNotNull(prepare(files, "picture.png").plan());
		assertNotNull(prepare(files, "notes").plan());
		assertEquals(List.of("notes"), filePaths(prepare(files, "notes")));
	}

	@Test
	public void whatAnInputNamesIsToldFromItsBytes() {
		Preparation preparation = prepare(new MemoryProjectFiles()
				.put("main.frag", lines(
						input("texture.frag", "a"),
						input("pass.png", "b"),
						"#pragma se output initial=\"seed\"",
						MAIN))
				// A picture named like a shader, a shader named like a
				// picture, and a picture without an ending.
				.put("texture.frag", Pictures.png(1))
				.put("pass.png", MAIN + "\n")
				.put("seed", Pictures.jpeg()));

		RenderPlan plan = preparation.plan();
		assertNotNull(messages(preparation).toString(), plan);
		assertEquals(List.of("pass.png", "main.frag"), programFiles(plan));
		Pass main = plan.passes().get(1);
		assertEquals(Source.image(path("texture.frag")),
				main.inputs().get(0).source());
		assertEquals(Sampling.IMAGE, main.inputs().get(0).sampling());
		assertEquals(Source.pass(0), main.inputs().get(1).source());
		assertEquals(NEAREST, main.inputs().get(1).sampling());
		assertEquals(Source.image(path("seed")), main.starts().get(0).source());
		assertEquals(List.of("main.frag", "texture.frag", "pass.png", "seed"),
				filePaths(preparation));
	}

	@Test
	public void anInputThatIsNeitherPictureNorTextIsAnErrorOnItsLine() {
		Preparation preparation = prepare(new MemoryProjectFiles()
				.put("main.frag", lines(input("data.bin", "a"), MAIN))
				.put("data.bin", new byte[]{(byte) 0xff, (byte) 0xfe, 0}));

		assertNull(preparation.plan());
		assertEquals(List.of("ERROR main.frag:1 data.bin is neither a " +
				"picture (PNG, JPEG) nor text"), messages(preparation));
	}

	@Test
	public void anInputNamingTextWithoutMainIsAnErrorThatNamesTheFile() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines(input("lib/noise.glsl", "a"), MAIN))
				.put("lib/noise.glsl", "float noise(vec2 p) { return 0.0; }\n");

		assertEquals(List.of("ERROR main.frag:1 lib/noise.glsl defines no " +
				"main, so it draws nothing; include it, or write as=text to " +
				"read its text"),
				messages(prepare(files)));

		// Text that mentions main is the compiler's to judge.
		files.put("lib/noise.glsl", "#define ENTRY main\nvoid ENTRY() {}\n");
		assertNotNull(prepare(files).plan());
	}

	private static final String TOY = "void mainImage(out vec4 c, " +
			"in vec2 p) { c = vec4(p, 0.0, 1.0); }";
	private static final String FORM = "ERROR %s:%d " +
			ProjectDiagnostic.SHADERTOY_FORM;
	private static final String PASS = "ERROR %s:%d " +
			ProjectDiagnostic.SHADERTOY_PASS;

	@Test
	public void shadertoyFormIsTheErrorOfTheLineOfMainImage() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines("// ported", "float k = 1.0;", TOY));

		assertEquals(List.of(String.format(FORM, "main.frag", 3)),
				messages(prepare(files)));
		// Where the same text sits in a folder, whatever the ending.
		files.put("toys/a.fs", lines("float k;", "", "", TOY));
		assertEquals(List.of(String.format(FORM, "toys/a.fs", 4)),
				messages(prepare(files, "toys/a.fs")));
	}

	@Test
	public void noOfferWhereThereIsAMainOrMainImageIsNoCode() {
		MemoryProjectFiles files = new MemoryProjectFiles();
		// Both, a main in an include, and the words in comments.
		files.put("main.frag", lines(TOY, MAIN));
		assertTrue(prepare(files).diagnostics().isEmpty());
		files.put("main.frag", lines("#include \"main.glsl\"", TOY))
				.put("main.glsl", MAIN + "\n");
		assertTrue(prepare(files).diagnostics().isEmpty());
		files.put("main.frag", lines("// " + TOY, "/* " + TOY + " */",
				"float k;"));
		assertEquals(List.of("ERROR main.frag:0 defines no main, so it " +
				"cannot run"), messages(prepare(files)));
		// A file that only includes mainImage does not define it.
		files.put("main.frag", lines("#include \"toy.glsl\""))
				.put("toy.glsl", TOY + "\n");
		assertEquals(List.of("ERROR main.frag:0 defines no main, so it " +
				"cannot run"), messages(prepare(files)));
		// And a file that is only included is not told about at all.
		files.put("main.frag", lines("#include \"toy.glsl\"", MAIN));
		assertTrue(prepare(files).diagnostics().isEmpty());
	}

	@Test
	public void aPassWithOnlyMainImageIsTheErrorOfItsOwnLineToo() {
		Preparation preparation = prepare(new MemoryProjectFiles()
				.put("main.frag", lines(input("toy.frag", "a"), MAIN))
				.put("toy.frag", lines("", TOY)));

		assertEquals(List.of("ERROR main.frag:1 toy.frag is " +
						"Shadertoy's form; open it to convert it",
				String.format(PASS, "toy.frag", 2)), messages(preparation));
	}

	@Test
	public void optionsAreCheckedAgainstWhatTheFileIs() {
		Preparation preparation = prepare(new MemoryProjectFiles()
				.put("main.frag", lines(
						"#pragma se input \"picture.frag\" frame=previous",
						"uniform sampler2D a;",
						"#pragma se input \"pass.png\" mipmap=linear",
						"uniform sampler2D b;",
						"#pragma se input \"pass.png\"",
						"uniform samplerCube c;",
						MAIN))
				.put("picture.frag", Pictures.png())
				.put("pass.png", MAIN + "\n"));

		assertEquals(List.of(
				"ERROR main.frag:1 frame= applies only to a pass, " +
						"picture.frag is a picture; remove it",
				"ERROR main.frag:5 A pass is read as uniform sampler2D c, " +
						"not samplerCube"), messages(preparation));
	}

	@Test
	public void blockCommentEndingOnConsumedLineIsAnError() {
		Preparation preparation = prepare(new MemoryProjectFiles()
				.put("main.frag", lines(
						"/* hello",
						"*/ #pragma se input \"a.png\"",
						"uniform sampler2D tex;",
						MAIN))
				.put("a.png", Pictures.png(1)));
		assertNull(preparation.plan());
		assertEquals(List.of("ERROR main.frag:2 Block comments are not " +
				"allowed on a line with a host directive, use a trailing " +
				"// comment"), messages(preparation));
	}

	@Test
	public void failedReadIsAnErrorWithItsReason() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines(
						"#include \"lib.glsl\"",
						"#pragma se input \"pass.glsl\"",
						"uniform sampler2D pass;",
						"#pragma se input \"noise.png\"",
						"uniform sampler2D noise;",
						MAIN))
				.put("lib.glsl", "float x;\n")
				.put("pass.glsl", MAIN)
				.put("noise.png", Pictures.png(1));
		ProjectFiles failing = new ProjectFiles() {
			@Override
			public Read read(ProjectPath path) {
				Read read = files.read(path);
				return path.equals(ProjectManifest.FILE) ||
						path.getFileName().equals("main.frag")
						? read
						: new ProjectFiles.Failed("permission lost");
			}

			@Override
			public boolean exists(ProjectPath path) {
				return files.exists(path);
			}
		};
		Preparation preparation = Preparation.prepare(failing,
				path("main.frag"), ProjectLimits.DEFAULT, BuiltinNames.ALL);
		assertNull(preparation.plan());
		assertEquals(List.of(
				"ERROR main.frag:1 Could not read lib.glsl: permission lost",
				"ERROR main.frag:2 Could not read pass.glsl: permission lost",
				"ERROR main.frag:4 Could not read noise.png: permission lost"),
				messages(preparation));
		assertEquals(List.of(ProjectManifest.FILE, path("main.frag"),
				path("lib.glsl"), path("pass.glsl"), path("noise.png")),
				files.readPaths);
		assertEquals(List.of("ERROR shader-project.json:0 Could not read " +
						"shader-project.json: permission lost",
				"ERROR main.frag:0 Could not read main.frag: permission lost"),
				messages(Preparation.prepare(path -> new ProjectFiles.Failed(
						"permission lost"), path("main.frag"),
						ProjectLimits.DEFAULT, BuiltinNames.ALL)));
	}

	// Each file once: a picture may be many megabytes.
	@Test
	public void holdsTheBytesItRead() {
		byte[] image = Pictures.png(1, 2, 3);
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines(input("a.png", "a"), MAIN))
				.put("a.png", image);
		Preparation preparation = prepare(files);
		assertNotNull(preparation.plan());
		assertEquals(List.of(path("main.frag"), path("a.png")),
				new ArrayList<>(preparation.files().keySet()));
		ProjectFiles.Content kept = preparation.files().get(path("a.png"));
		assertSame(image, kept.bytes());
		assertEquals("r1", kept.revision());
		assertEquals(1, files.readPaths.stream()
				.filter(path("a.png")::equals).count());
	}

	@Test
	public void rejectsMoreFilesThanTheLimit() {
		Preparation preparation = Preparation.prepare(new MemoryProjectFiles()
						.put("main.frag", lines(input("a.glsl", "a"), MAIN))
						.put("a.glsl", lines(input("b.glsl", "b"), MAIN))
						.put("b.glsl", MAIN),
				path("main.frag"), new ProjectLimits(16, 1000, 100, 3, 100),
				BuiltinNames.ALL);
		assertNull(preparation.plan());
		assertEquals(List.of("ERROR a.glsl:1 Could not read b.glsl: the " +
				"build reads more than the limit of 3 files"),
				messages(preparation));
	}

	@Test
	public void fileLimitIsCheckedBeforeReading() {
		StringBuilder main = new StringBuilder();
		for (int i = 0; i < 6; ++i) {
			main.append(input("a" + i + ".png", "a" + i)).append('\n');
		}
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", main + MAIN);
		for (int i = 0; i < 6; ++i) {
			files.put("a" + i + ".png", Pictures.png(1));
		}
		Preparation preparation = Preparation.prepare(files,
				path("main.frag"),
				new ProjectLimits(16, 10000, 100, 2, 100), BuiltinNames.ALL);
		assertNull(preparation.plan());
		assertEquals(List.of(ProjectManifest.FILE, path("main.frag")),
				files.readPaths);
		assertEquals(6, preparation.diagnostics().size());
		assertEquals("ERROR main.frag:1 Could not read a0.png: the build " +
				"reads more than the limit of 2 files",
				messages(preparation).get(0));
	}

	@Test
	public void zeroLimitsAreErrorsNotCrashes() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines("#include \"lib.glsl\"",
						input("a.png", "a"), MAIN))
				.put("lib.glsl", "float x;\n")
				.put("a.png", Pictures.png(1));
		List<ProjectLimits> zeros = List.of(
				new ProjectLimits(0, 1000, 100, 64, 100),
				new ProjectLimits(16, 0, 100, 64, 100),
				new ProjectLimits(16, 1000, 0, 64, 100),
				new ProjectLimits(16, 1000, 100, 0, 100));
		for (ProjectLimits limits : zeros) {
			Preparation preparation = Preparation.prepare(files,
					path("main.frag"), limits, BuiltinNames.ALL);
			assertNull(limits.toString(), preparation.plan());
			assertTrue(messages(preparation).toString(),
					messages(preparation).get(0).contains("limit of 0"));
		}
		assertNotNull(Preparation.prepare(files, path("main.frag"),
				new ProjectLimits(16, 1000, 100, 64, 0),
				BuiltinNames.ALL).plan());
	}

	@Test
	public void plansTheSameFromADirectory() throws IOException {
		Map<String, byte[]> project = new LinkedHashMap<>();
		project.put("shader-project.json", bytes(
				"{\"projectVersion\": 1, \"entry\": \"main.frag\"}"));
		project.put("main.frag", bytes(lines(
				"#include \"lib/common.glsl\"",
				"#pragma se input \"passes/blur.glsl\" filter=linear",
				"uniform sampler2D blur;",
				"#pragma se input \"textures/caf\u00e9.png\" wrap=repeat",
				"uniform sampler2D noise;",
				MAIN)));
		project.put("lib/common.glsl", bytes("float shared;\n"));
		project.put("passes/blur.glsl", bytes(lines(
				"#include \"../lib/common.glsl\"",
				input("../textures/caf\u00e9.png", "noise"),
				MAIN)));
		project.put("textures/caf\u00e9.png", Pictures.png(0, 1, 2));
		project.put("unrelated.txt", bytes("not read"));
		MemoryProjectFiles memory = new MemoryProjectFiles();
		for (Map.Entry<String, byte[]> file : project.entrySet()) {
			memory.put(file.getKey(), file.getValue());
			// Stored decomposed, as archives made on macOS do.
			File disk = new File(temp.getRoot(), file.getKey()
					.replace("\u00e9", "e\u0301"));
			File parent = disk.getParentFile();
			assertTrue(parent.isDirectory() || parent.mkdirs());
			Files.write(disk.toPath(), file.getValue());
		}

		Preparation expected = prepare(memory);
		Preparation actual = prepare(
				new DirectoryProjectFiles(temp.getRoot()));
		assertTrue(messages(expected).toString(),
				expected.diagnostics().isEmpty());
		assertNotNull(expected.plan());
		assertEquals(messages(expected), messages(actual));
		assertEquals(expected.plan(), actual.plan());
		assertEquals(List.of("shader-project.json", "main.frag",
				"lib/common.glsl", "passes/blur.glsl",
				"textures/caf\u00e9.png"), filePaths(actual));
		assertEquals(expected.files().keySet(), actual.files().keySet());
		for (ProjectPath path : expected.files().keySet()) {
			assertArrayEquals(expected.files().get(path).bytes(),
					actual.files().get(path).bytes());
		}
	}

	@Test
	public void plansTheSoundBesideThePicture() {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", lines("#pragma se sound \"Song.frag\"", MAIN))
				.put("Song.frag", lines("#include \"lib/osc.glsl\"",
						input("wave.png", "wave"),
						"#pragma se input filter=linear",
						"uniform sampler2D backbuffer;", MAIN))
				.put("lib/osc.glsl", "float osc;")
				.put("wave.png", Pictures.png(1, 2));
		Preparation preparation = prepare(files);
		assertEquals(List.of(), messages(preparation));
		RenderPlan plan = preparation.plan();
		// The picture is what it is without the line.
		assertEquals(List.of("main.frag"), programFiles(plan));
		assertEquals(1, plan.passes().size());
		RenderPlan.Sound sound = plan.sound();
		assertEquals(path("main.frag"), sound.file());
		assertEquals(1, sound.line());
		assertEquals(List.of("Song.frag"), programFiles(sound.plan()));
		Pass pass = sound.plan().passes().get(0);
		assertEquals(new RenderPlan.Target(1, 256, 1, Format.RGBA16F, 0,
				Filter.NEAREST, 0, 1, 1, Order.DOWN, path("Song.frag"), 0), pass.target());
		assertTrue(pass.history());
		assertEquals(Source.image(path("wave.png")),
				pass.inputs().get(0).source());
		assertEquals(Source.pass(0), pass.inputs().get(1).source());
		assertEquals(Frame.PREVIOUS, pass.inputs().get(1).frame());
		assertEquals(2, plan.allPrograms().size());

		Map<ProjectPath, FileRole> roles = preparation.roles();
		assertEquals(new FileRole(FileRole.Kind.SOUND,
				List.of(path("main.frag"))), roles.get(path("Song.frag")));
		assertEquals(new FileRole(FileRole.Kind.INCLUDE,
				List.of(path("Song.frag"))), roles.get(path("lib/osc.glsl")));
		assertEquals(new FileRole(FileRole.Kind.TEXTURE,
				List.of(path("Song.frag"))), roles.get(path("wave.png")));
		// What is shared, copied and renamed with it.
		assertTrue(filePaths(preparation).containsAll(List.of("main.frag",
				"Song.frag", "lib/osc.glsl", "wave.png")));
	}

	@Test
	public void aShaderWithoutTheLineHasNoSound() {
		assertNull(prepare(new MemoryProjectFiles().put("main.frag", MAIN))
				.plan().sound());
	}

	@Test
	public void aFileMayBeAPassAndTheSoundAndIsToldOnce() {
		Preparation preparation = prepare(new MemoryProjectFiles()
				.put("main.frag", lines("#pragma se sound \"a.frag\"",
						input("a.frag", "a"), MAIN))
				.put("a.frag", MAIN));
		assertEquals(List.of(), messages(preparation));
		assertEquals(2, preparation.plan().allPrograms().size());
		assertNotNull(preparation.plan().sound());
	}

	// The passes sheet shows each output of what runs, but no sound: an
	// output nothing reads would only change its target.
	@Test
	public void aSoundKeepsItsFirstOutputOnly() {
		var files = new MemoryProjectFiles()
				.put("main.frag", lines("#pragma se sound \"a.frag\"",
						"#pragma se input \"a.frag\" output=heard",
						"uniform sampler2D a;", MAIN))
				.put("a.frag", lines("#version 300 es",
						"layout(location = 0) out vec4 heard;",
						"layout(location = 1) out vec4 unused;", MAIN));
		var plan = prepare(files).plan();
		assertEquals(2, plan.programs().get(0).outputs().size());
		assertEquals(1, plan.sound().plan().programs().get(0).outputs()
				.size());
		// Still told once.
		assertEquals(plan.programs(), plan.allPrograms());
	}

	@Test
	public void aVertexShaderNamesNoSound() {
		var files = new MemoryProjectFiles()
				.put("main.frag", MAIN)
				.put("main.vert", lines(
						"#pragma se draw points vertices=3 blend=add",
						"#pragma se sound \"a.frag\"", MAIN))
				.put("a.frag", MAIN);
		var errors = prepare(files).diagnostics();
		assertEquals(errors.toString(), 1, errors.size());
		assertEquals(2, errors.get(0).line());
		assertTrue(errors.get(0).message().endsWith("move this line to " +
				"main.frag"));
	}

	@Test
	public void aVertexShaderBesideASoundIsToldAsNotUsed() {
		var files = new MemoryProjectFiles()
				.put("main.frag", lines("#pragma se sound \"a.frag\"", MAIN))
				.put("a.frag", MAIN)
				.put("a.vert", MAIN);
		var preparation = prepare(files);
		var warnings = preparation.diagnostics();
		assertEquals(warnings.toString(), 1, warnings.size());
		assertEquals(ProjectDiagnostic.Severity.WARNING,
				warnings.get(0).severity());
		assertEquals(1, warnings.get(0).line());
		assertTrue(warnings.get(0).message().startsWith("a.vert is not used"));
		assertNotNull(preparation.plan());
	}

	@Test
	public void aSoundRefusesWhatItCannotReadAndNamesTheFix() {
		assertSoundError("Song.frag", 1, "read it in a pass of the picture",
				"#pragma se input microphone", "uniform sampler2D heard;");
		assertSoundError("Song.frag", 1, "self frame=previous",
				"#pragma se input sound", "uniform sampler2D heard;");
		assertSoundError("Song.frag", 1, "remove se pass",
				"#pragma se pass scale=0.5");
		// Not drawn per frame, it has no runs a frame either.
		assertSoundError("Song.frag", 1, "remove se pass",
				"#pragma se pass steps=4");
		assertSoundError("Song.frag", 1, "remove frame=",
				"#pragma se input \"b.frag\" frame=previous",
				"uniform sampler2D b;");
		assertSoundError("Song.frag", 1, "self frame=previous",
				"#pragma se input \"Song.frag\"", "uniform sampler2D b;");
		assertSoundError("Song.frag", 1, "A sound has no sound itself",
				"#pragma se sound \"b.frag\"");
	}

	// What only the sound reads is drawn in every frame like any other pass,
	// and what that reads with it.
	@Test
	public void aSoundReadsPassesOfThePicture() {
		var preparation = prepare(new MemoryProjectFiles()
				.put("main.frag", lines("#pragma se sound \"Song.frag\"",
						MAIN))
				.put("Song.frag", lines("#pragma se input \"heat.frag\"",
						"uniform sampler2D heat;",
						"#pragma se input \"heat.frag\" mipmap=linear",
						"uniform sampler2D all;",
						"#pragma se input self frame=previous",
						"uniform sampler2D before;", MAIN))
				.put("heat.frag", lines("#pragma se input \"fire.frag\"",
						"uniform sampler2D fire;", MAIN))
				.put("fire.frag", MAIN));
		assertEquals(List.of(), messages(preparation));
		var plan = preparation.plan();
		assertEquals(3, plan.passes().size());
		for (var pass : plan.passes()) {
			assertTrue(pass.perFrame());
		}
		var inputs = plan.sound().plan().passes().get(0).inputs();
		var heat = inputs.get(0).source();
		assertEquals(RenderPlan.Source.Kind.DRAWN, heat.kind());
		assertEquals("heat.frag", heat.image().toString());
		assertEquals("heat.frag", plan.programs().get(plan.passes()
				.get(heat.pass()).program()).file().toString());
		assertEquals(RenderPlan.Source.pass(0), inputs.get(2).source());
		assertEquals(List.of(new RenderPlan.Drawn(heat.pass(), 0, true)),
				plan.sound().reads());
	}

	// Whether a sound reads micAmplitude or the camera is what GL says
	// once it is linked; the text alone does not refuse it.
	@Test
	public void aSoundIsNotRefusedForWhatItsTextNamesOutsideTheCode() {
		assertEquals(List.of(), messages(prepare(sound("#if 0",
				"uniform float micAmplitude;",
				"float a() { return micAmplitude; }", "#endif"))));
	}

	@Test
	public void aSoundThatIsNoShaderIsAnErrorAtItsLine() {
		for (String name : List.of("gone.frag", "wave.png", "lib/mic.glsl")) {
			Preparation preparation = prepare(sound("")
					.put("wave.png", Pictures.png(1, 2))
					.put("main.frag", lines("", "#pragma se sound \"" + name +
							"\"", MAIN)));
			assertNull(preparation.plan());
			assertEquals(name, 1, preparation.diagnostics().size());
			ProjectDiagnostic error = preparation.diagnostics().get(0);
			assertEquals(path("main.frag"), error.file());
			assertEquals(2, error.line());
			assertTrue(error.message(), error.message().contains(name));
		}
	}

	// The sound has no sound, also where it is a pass of the picture too.
	@Test
	public void aSoundThatIsAlsoAPassHasNoSoundItself() {
		Preparation preparation = prepare(new MemoryProjectFiles()
				.put("main.frag", lines("#pragma se sound \"a.frag\"",
						input("a.frag", "a"), MAIN))
				.put("a.frag", lines("#pragma se sound \"b.frag\"", MAIN))
				.put("b.frag", MAIN));
		assertNull(preparation.plan());
		assertEquals(messages(preparation).toString(), 1,
				preparation.diagnostics().size());
		ProjectDiagnostic error = preparation.diagnostics().get(0);
		assertTrue(error.message(), error.message().contains(
				"A sound has no sound itself"));
		assertEquals(path("a.frag"), error.file());
		assertEquals(1, error.line());
	}

	// A pass that another reads keeps its line for when it runs itself.
	@Test
	public void onlyTheShaderThatRunsIsHeard() {
		Preparation preparation = prepare(sound("")
				.put("main.frag", lines(input("b.frag", "b"), MAIN))
				.put("b.frag", lines("#pragma se sound \"Song.frag\"", MAIN)));
		assertEquals(List.of(), messages(preparation));
		assertNull(preparation.plan().sound());
		// Its own sound is one error, not two.
		assertEquals(1, prepare(new MemoryProjectFiles().put("main.frag",
				lines("#pragma se sound \"main.frag\"", MAIN)))
				.diagnostics().size());
	}

	@Test
	public void theSoundOfAShaderWithoutOneIsSilenceAndAWarning() {
		String reads = lines("#pragma se input sound",
				"uniform sampler2D heard;", MAIN);
		Preparation preparation = prepare(new MemoryProjectFiles()
				.put("main.frag", reads));
		assertNotNull(preparation.plan());
		assertEquals(1, preparation.diagnostics().size());
		ProjectDiagnostic warning = preparation.diagnostics().get(0);
		assertEquals(ProjectDiagnostic.Severity.WARNING, warning.severity());
		assertEquals(1, warning.line());
		assertEquals(List.of(), messages(prepare(sound("").put("main.frag",
				"#pragma se sound \"Song.frag\"\n" + reads))));
	}

	private static MemoryProjectFiles sound(String... song) {
		return new MemoryProjectFiles()
				.put("main.frag", lines("#pragma se sound \"Song.frag\"", MAIN))
				.put("Song.frag", lines(String.join("\n", song), MAIN))
				.put("b.frag", MAIN)
				.put("lib/mic.glsl", "uniform float micAmplitude;");
	}

	private static void assertSoundError(String file, int line,
			String expected, String... song) {
		Preparation preparation = prepare(sound(song));
		assertNull(preparation.plan());
		assertEquals(messages(preparation).toString(), 1,
				preparation.diagnostics().size());
		ProjectDiagnostic error = preparation.diagnostics().get(0);
		assertTrue(error.message(), error.message().contains(expected));
		assertEquals(path(file), error.file());
		assertEquals(line, error.line());
	}

	// GL reads a level past the first only with a mipmap filter; what a
	// pass reads of itself is one level.
	@Test
	public void aPassOfLevelsIsReadWithMipmapsUnlessTheLineSaysOtherwise() {
		RenderPlan plan = prepare(new MemoryProjectFiles()
				.put("main.frag", lines(input("a.frag", "a"),
						"#pragma se input \"a.frag\" mipmap=none",
						"uniform sampler2D b;", MAIN))
				.put("a.frag", lines("#pragma se pass levels=3",
						"#pragma se input self", "uniform sampler2D before;", MAIN))).plan();
		assertEquals(Mipmap.NONE,
				plan.passes().get(0).inputs().get(0).sampling().mipmap());
		assertEquals(Mipmap.NEAREST,
				plan.passes().get(1).inputs().get(0).sampling().mipmap());
		assertEquals(Mipmap.NONE,
				plan.passes().get(1).inputs().get(1).sampling().mipmap());
	}

	private static final String ONE_PIXEL = "#pragma se pass size=1x1";

	@Test
	public void thePassSeAskNamesRunsThoughNothingReadsIt() {
		Preparation preparation = prepare(new MemoryProjectFiles()
				.put("main.frag", lines("#pragma se ask \"ask.frag\"", MAIN))
				.put("ask.frag", lines(ONE_PIXEL, MAIN)));
		assertEquals(List.of(), preparation.diagnostics());
		assertEquals(2, preparation.plan().passes().size());
		assertEquals(path("ask.frag"), preparation.plan().programs()
				.get(preparation.plan().passes()
						.get(preparation.plan().ask()).program()).file());
	}

	@Test
	public void anAskFileThatIsMissingIsAWarning() {
		Preparation preparation = prepare(new MemoryProjectFiles()
				.put("main.frag", lines("#pragma se ask \"ask.frag\"", MAIN)));
		assertAskWarning(Said.Kind.ASK_NO_PASS, preparation);
	}

	@Test
	public void anAskPassThatDoesNotDrawOnePixelIsAWarning() {
		for (String said : new String[]{"", "#pragma se pass size=2x1",
				"#pragma se pass scale=0.5",
				"#pragma se pass size=1x1 fps=5",
				"#pragma se output format=rgba16f\n" + ONE_PIXEL}) {
			assertAskWarning(Said.Kind.ASK_SIZE, prepare(
					new MemoryProjectFiles()
							.put("main.frag", lines(
									"#pragma se ask \"ask.frag\"", MAIN))
							.put("ask.frag", lines(said,
									"#ifdef GL_ES", "#endif", MAIN))));
		}
	}

	@Test
	public void anAskFileThatIsNoShaderIsAWarning() {
		for (String[] file : new String[][]{
				{"ask.frag", lines(ONE_PIXEL, "float half_ = 0.5;")},
				{"notes.txt", "Buttons, to do"},
				{"ship.obj", "v 0 0 0"}}) {
			assertAskWarning(Said.Kind.ASK_NO_PASS, prepare(
					new MemoryProjectFiles()
							.put("main.frag", lines("#pragma se ask \"" +
									file[0] + "\"", MAIN))
							.put(file[0], file[1])));
		}
	}

	@Test
	public void anAskPassThatIsNotAskedIsNotDrawnNorTurned() {
		Preparation preparation = prepare(new MemoryProjectFiles()
				.put("main.frag", lines("#pragma se ask \"ask.frag\"", MAIN))
				.put("ask.frag", lines("#pragma se control min=0 max=1",
						"const float size = 0.5;", MAIN)));
		assertAskWarning(Said.Kind.ASK_SIZE, preparation);
		assertEquals(1, preparation.plan().passes().size());
		assertEquals(List.of(), preparation.plan().controls());
	}

	@Test
	public void anAskLineInAVertexShaderOrASoundIsAnError() {
		String ask = "#pragma se ask \"ask.frag\"";
		assertAskError(new MemoryProjectFiles()
				.put("main.frag", MAIN)
				.put("main.vert", lines(ask,
						"#pragma se draw points vertices=10 blend=add",
						"void main() { gl_Position = vec4(0.0); }"))
				.put("ask.frag", lines(ONE_PIXEL, MAIN)), "main.vert");
		assertAskError(new MemoryProjectFiles()
				.put("main.frag", lines("#pragma se sound \"song.frag\"", MAIN))
				.put("song.frag", lines(ask, MAIN))
				.put("ask.frag", lines(ONE_PIXEL, MAIN)), "song.frag");
	}

	private static void assertAskError(MemoryProjectFiles files,
			String in) {
		Preparation preparation = prepare(files);
		assertNull(preparation.plan());
		assertEquals(preparation.diagnostics().toString(), 1,
				preparation.diagnostics().size());
		ProjectDiagnostic error = preparation.diagnostics().get(0);
		assertEquals(path(in), error.file());
		assertEquals(1, error.line());
	}

	@Test
	public void twoAskLinesAreAnError() {
		Preparation preparation = prepare(new MemoryProjectFiles()
				.put("main.frag", lines("#pragma se ask \"ask.frag\"",
						"#pragma se ask \"ask.frag\"", MAIN))
				.put("ask.frag", lines(ONE_PIXEL, MAIN)));
		assertNull(preparation.plan());
		assertTrue(preparation.diagnostics().toString(), preparation
				.diagnostics().get(0).message()
				.startsWith("Only one #pragma se ask"));
	}

	private static void assertAskWarning(Said.Kind kind,
			Preparation preparation) {
		assertEquals(preparation.diagnostics().toString(), 1,
				preparation.diagnostics().size());
		ProjectDiagnostic warning = preparation.diagnostics().get(0);
		assertEquals(ProjectDiagnostic.Severity.WARNING, warning.severity());
		assertEquals(kind, warning.said().kind());
		assertEquals(path("main.frag"), warning.file());
		assertEquals(1, warning.line());
		assertEquals(-1, preparation.plan().ask());
	}

	private static Preparation prepare(ProjectFiles files, String entry) {
		return Preparation.prepare(files, path(entry),
				ProjectLimits.DEFAULT, BuiltinNames.ALL);
	}

	private static Preparation prepare(ProjectFiles files) {
		return Preparation.prepare(files, path("main.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL);
	}

	private static byte[] bytes(String text) {
		return text.getBytes(StandardCharsets.UTF_8);
	}

	private static String input(String source, String name) {
		return "#pragma se input \"" + source + "\"\nuniform sampler2D " +
				name + ";";
	}

	private static String lines(String... lines) {
		return String.join("\n", lines) + "\n";
	}

	private static List<String> programFiles(RenderPlan plan) {
		List<String> files = new ArrayList<>();
		for (Pass pass : plan.passes()) {
			files.add(plan.programs().get(pass.program()).file().toString());
		}
		return files;
	}

	private static List<String> filePaths(Preparation preparation) {
		List<String> paths = new ArrayList<>();
		for (ProjectPath path : preparation.files().keySet()) {
			paths.add(path.toString());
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

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
