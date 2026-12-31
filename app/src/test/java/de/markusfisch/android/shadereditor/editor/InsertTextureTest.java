package de.markusfisch.android.shadereditor.editor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import de.markusfisch.android.shadereditor.fragment.UniformMicrophonePageFragment;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;

public class InsertTextureTest {
	private static final String NOTES = "#pragma se input " +
			"\"MicrophoneNotes.frag\"\nuniform sampler2D notes;";

	@Test
	public void whatAFileReadsAlreadyIsFoundWhereItIsRead() {
		var edited = ProjectPath.parse("Mic/N1.frag").value();
		String text = "precision mediump float;\n" +
				"#pragma se input \"MicrophoneNotes.frag\"\n" +
				"uniform sampler2D microphoneNotes;\n" +
				"// #pragma se input microphoneSamples filter=nearest\n" +
				"#pragma se input microphoneSamples filter=linear\n" +
				"uniform highp sampler2D samples;\n";
		assertEquals(2, InsertTexture.readAlready(NOTES, text, edited));
		assertEquals(5, InsertTexture.readAlready(UniformMicrophonePageFragment.samples("microphoneSamples"),
				text, edited));
		// The same file by another way to it, and not another file.
		assertEquals(2, InsertTexture.readAlready("#pragma se input " +
				"\"../Mic/MicrophoneNotes.frag\"\nuniform sampler2D a;",
				text, edited));
		assertEquals(0, InsertTexture.readAlready("#pragma se input " +
				"\"MicrophoneNotes 2.frag\"\nuniform sampler2D a;", text,
				edited));
		// A uniform of an engine's name reads it without a line.
		assertEquals(2, InsertTexture.readAlready(UniformMicrophonePageFragment.samples("microphoneSamples"),
				"precision mediump float;\nuniform sampler2D microphoneSamples;\n", edited));
		// A comment reads nothing.
		assertEquals(0, InsertTexture.readAlready(UniformMicrophonePageFragment.samples("microphoneSamples"),
				"// #pragma se input microphoneSamples filter=nearest\n" +
				"// uniform sampler2D microphoneSamples;\n", edited));
		assertEquals(0, InsertTexture.readAlready("uniform float time;",
				text, edited));
	}

	@Test
	public void onlyAWordNeedsNoFile() {
		assertTrue(InsertTexture.readsAWord(
				UniformMicrophonePageFragment.samples("microphoneSamples")));
		assertTrue(InsertTexture.readsAWord(UniformMicrophonePageFragment.samples("soundSamples")));
		assertFalse(InsertTexture.readsAWord(
				"#pragma se input \"noise.png\"\nuniform sampler2D a;"));
	}

	@Test
	public void thePathIsFromTheEditedFilesFolder() {
		assertEquals("textures/noise.png",
				InsertTexture.relative("Aurora.frag", "textures/noise.png"));
		assertEquals("../textures/noise.png",
				InsertTexture.relative("Ink/main.frag", "textures/noise.png"));
		assertEquals("noise.png",
				InsertTexture.relative("Ink/main.frag", "Ink/noise.png"));
		assertEquals("../../a.png",
				InsertTexture.relative("a/b/c.frag", "a.png"));
	}

	@Test
	public void theNameIsUnusedAndFromTheFile() {
		assertEquals("noise", InsertTexture.name("void main() {}",
				"textures/noise.png"));
		assertEquals("noise2", InsertTexture.name(
				"uniform sampler2D noise;", "noise.png"));
		assertEquals("noise3", InsertTexture.name(
				"uniform sampler2D noise; float noise2;", "noise.png"));
		// Part of another word is not a use.
		assertEquals("noise", InsertTexture.name("float noises;",
				"noise.png"));
		assertEquals("paperGrain", InsertTexture.name("", "paper-grain.jpg"));
		assertEquals("image16x16", InsertTexture.name("", "16x16.png"));
		assertEquals("texture2", InsertTexture.name("", "texture.png"));
		assertEquals("grE", InsertTexture.name("", "Grüße.png"));
	}

	@Test
	public void theTwoLinesOfUx4() {
		InsertTexture.Lines lines = InsertTexture.of("uniform vec2 resolution;",
				"Aurora.frag", "textures/noise.png");
		assertEquals("#pragma se input \"textures/noise.png\"\n" +
				"uniform sampler2D noise;", lines.statement());
		assertEquals("noise", lines.name());
	}

	// What would read the shader of the same frame reads its last one.
	@Test
	public void theLinesForAnotherShader() {
		assertEquals("#pragma se input \"../ripple.frag\"\n" +
				"uniform sampler2D ripple;", InsertTexture.of("",
				"Ink/main.frag", "ripple.frag", false).statement());
		assertEquals("#pragma se input \"ripple.frag\" frame=previous\n" +
				"uniform sampler2D ripple;", InsertTexture.of("",
				"main.frag", "ripple.frag", true).statement());
	}

	// A sampler named like a GLSL keyword or reserved word does not
	// compile; the name is the next free one.
	@Test
	public void theNameIsNoKeyword() {
		for (String image : new String[]{"highp.png", "lowp.png",
				"mediump.png", "uint.png", "layout.png", "samplerCube.png",
				"ivec2.png", "varying.png", "attribute.png", "sample.png",
				"texture.png", "main.png"}) {
			String stem = image.substring(0, image.indexOf('.'));
			assertEquals(stem + "2", InsertTexture.name("", image));
		}
	}

	// A name that is no identifier is made one.
	@Test
	public void theNameIsAnIdentifier() {
		assertEquals("image3d", InsertTexture.name("", "3d.png"));
		assertEquals("noise1", InsertTexture.name("", "noise(1).png"));
		assertEquals("image", InsertTexture.name("", "___.png"));
		assertEquals("glNoise", InsertTexture.name("", "gl_noise.png"));
	}

	// Offered only for a GLSL file that runs: no JSON, no Markdown, no
	// include, no file of another folder.
	@Test
	public void offeredOnlyForAShaderOfTheFolder() {
		assertEquals(InsertTexture.Offer.OFFERED, offer("main.frag",
				ShaderLanguage.GLSL, true));
		assertEquals(InsertTexture.Offer.OFFERED, offer("main.frag",
				ShaderLanguage.GLSL, null));
		assertEquals(InsertTexture.Offer.NO_SHADER_HERE,
				InsertTexture.offer(null, path("noise.png")));
		assertEquals(InsertTexture.Offer.NOT_A_SHADER, offer(
				"shader-project.json", ShaderLanguage.JSON, false));
		assertEquals(InsertTexture.Offer.NOT_A_SHADER, offer("README.md",
				ShaderLanguage.MARKDOWN, false));
		assertEquals(InsertTexture.Offer.NOT_A_SHADER, offer("blur.wgsl",
				ShaderLanguage.UNSUPPORTED, null));
		assertEquals(InsertTexture.Offer.NOT_A_SHADER, offer("sdf.glsl",
				ShaderLanguage.GLSL, false));
		assertEquals(InsertTexture.Offer.NOT_A_SHADER, offer("sdf.glsl",
				ShaderLanguage.GLSL, null));
		// An include that defines main runs, and may read a texture.
		assertEquals(InsertTexture.Offer.OFFERED, offer("pass.glsl",
				ShaderLanguage.GLSL, true));
	}

	// A file the running shader includes is never the target, also
	// when it defines main.
	@Test
	public void neverIntoAnInclude() {
		assertEquals(InsertTexture.Offer.NOT_A_SHADER, InsertTexture.offer(
				target(path("lib/noise.glsl"), "",
						ShaderLanguage.GLSL, true, true),
				path("textures/paper.png")));
		assertEquals(InsertTexture.Offer.NOT_A_SHADER, InsertTexture.offer(
				target(path("lib/noise.glsl"), "",
						ShaderLanguage.GLSL, null, true),
				path("textures/paper.png")));
	}

	// A shader that reads the image already is not offered it again;
	// a directive in a comment reads nothing.
	@Test
	public void notOfferedWhereTheImageIsReadAlready() {
		String reads = "#pragma se input \"../textures/paper.png\"\n" +
				"uniform sampler2D paper;\nvoid main() {}";
		assertEquals(InsertTexture.Offer.READS_ALREADY, InsertTexture.offer(
				target(path("Ink/main.frag"), reads,
						ShaderLanguage.GLSL, true, false),
				path("textures/paper.png")));
		assertEquals(InsertTexture.Offer.READS_ALREADY, InsertTexture.offer(
				target(path("Ink/main.frag"),
						"  #  pragma se input \"../textures/paper.png\" " +
								"filter=nearest\nuniform sampler2D p;",
						ShaderLanguage.GLSL, true, false),
				path("textures/paper.png")));
		assertEquals(InsertTexture.Offer.OFFERED, InsertTexture.offer(
				target(path("Ink/main.frag"), reads,
						ShaderLanguage.GLSL, true, false),
				path("textures/noise.png")));
		assertEquals(InsertTexture.Offer.OFFERED, InsertTexture.offer(
				target(path("Ink/main.frag"),
						"// #pragma se input \"../textures/paper.png\"\n" +
								"/* #pragma se input " +
								"\"../textures/paper.png\" */",
						ShaderLanguage.GLSL, true, false),
				path("textures/paper.png")));
	}

	// Comments are those the build reads: a "//" comment goes on
	// behind a backslash.
	@Test
	public void commentsAreThoseOfTheBuild() {
		assertEquals(InsertTexture.Offer.OFFERED, InsertTexture.offer(
				target(path("Ink/main.frag"),
						"// read below \\\n" +
								"#pragma se input \"../textures/paper.png\"",
						ShaderLanguage.GLSL, true, false),
				path("textures/paper.png")));
		assertEquals("noise", InsertTexture.name(
				"// old \\\nuniform sampler2D noise;", "noise.png"));
	}

	// A word in a comment or in a path is no use of a name: no noise2
	// where no noise is declared.
	@Test
	public void wordsInCommentsAndPathsAreNoUse() {
		assertEquals("noise", InsertTexture.name(
				"// noise from the old version\n" +
						"/* paper and noise */\n" +
						"#pragma se input \"lib/noise.png\"\n" +
						"uniform sampler2D grain;\n" +
						"#include \"noise.glsl\"\n" +
						"void main() {}", "textures/noise.png"));
		assertEquals("noise2", InsertTexture.name(
				"// a comment\nuniform sampler2D noise; // \"quoted\"",
				"textures/noise.png"));
		assertEquals("noise2", InsertTexture.name(
				"float a = 1.0; /* open\n close */ float noise;",
				"noise.png"));
	}

	// Insert adds to the file shown when it is pressed: not when the
	// editor shows another file than when the sheet opened (an import
	// opened its shader meanwhile), and not when its text now reads the
	// picture already; else the lines for its text now.
	@Test
	public void insertGoesOnlyToTheFileShownWhenPressed() {
		InsertTexture.Target opened = target(
				path("Aurora.frag"), "void main() {}", ShaderLanguage.GLSL,
				true, false);
		InsertTexture.Target imported = target(
				path("Clouds/main.frag"), "void main() {}",
				ShaderLanguage.GLSL, true, false);
		ProjectPath image = path("textures/noise.png");
		assertEquals(InsertTexture.Offer.OFFERED,
				InsertTexture.atInsert(opened, opened, image));
		assertEquals(InsertTexture.Offer.ANOTHER_FILE,
				InsertTexture.atInsert(opened, imported, image));
		assertEquals(InsertTexture.Offer.ANOTHER_FILE,
				InsertTexture.atInsert(opened, null, image));
		InsertTexture.Target typed = target(
				path("Aurora.frag"), "#pragma se input \"textures/noise.png\"\n" +
				"uniform sampler2D noise;\nvoid main() {}",
				ShaderLanguage.GLSL, true, false);
		assertEquals(InsertTexture.Offer.READS_ALREADY,
				InsertTexture.atInsert(opened, typed, image));
	}

	// The text of an update that waits and the file it is of: two files,
	// whose paths start at the same place.
	@Test
	public void aTextOfAnUpdateIsNotTheFileItIsOf() {
		InsertTexture.Target waits = target(ProjectPath.of(
				"lib/glow/.shadereditor-update/a.frag"),
				"#pragma se input \"b.png\"\nuniform sampler2D b;\n" +
						"void main() {}", ShaderLanguage.GLSL, true, false);
		InsertTexture.Target file = target(ProjectPath.of("lib/glow/a.frag"),
				"void main() {}", ShaderLanguage.GLSL, true, false);
		ProjectPath image = ProjectPath.of("lib/glow/b.png");
		assertEquals(InsertTexture.Offer.READS_ALREADY,
				InsertTexture.offer(waits, image));
		assertEquals(InsertTexture.Offer.ANOTHER_FILE,
				InsertTexture.atInsert(waits, file, image));
		assertEquals(InsertTexture.Offer.ANOTHER_FILE,
				InsertTexture.atInsert(file, waits, image));
	}

	private static InsertTexture.Offer offer(String name,
			ShaderLanguage language, Boolean runs) {
		return InsertTexture.offer(target(path(name), "",
				language, runs, false), path("noise.png"));
	}

	private static InsertTexture.Target target(ProjectPath path, String text,
			ShaderLanguage language, Boolean runs, boolean included) {
		return new InsertTexture.Target(path, Text.of(text), language, runs,
				included);
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}

	// A uniform of that name already there: the next free name.
	@Test
	public void anExistingUniformOfThatNameIsKept() {
		assertEquals("noise2", InsertTexture.of(
				"uniform sampler2D noise;\nvoid main() {}", "main.frag",
				"textures/noise.png").name());
	}

	private static final String BROUGHT =
			"#pragma se input \"../textures/noise.png\" min=nearest wrap=repeat\n" +
					"uniform sampler2D noise;";

	@Test
	public void aTextureOfTheAppIsNamedAsTheTextIs() {
		assertEquals("#pragma se input \"../textures/noise.png\" " +
						"min=nearest wrap=repeat\nuniform sampler2D noise2;",
				InsertTexture.named(BROUGHT,
						"float noise(vec2 p) { return 0.; }").statement());
		assertEquals("noise2", InsertTexture.named(BROUGHT,
				"float noise(vec2 p) { return 0.; }").name());
	}

	@Test
	public void theSameTextureTwiceIsTwoNamesOfOneFile() {
		String first = InsertTexture.named(BROUGHT, "void main() {}")
				.statement();
		InsertTexture.Lines second = InsertTexture.named(BROUGHT,
				first + "\nvoid main() {}");
		assertEquals("noise2", second.name());
		assertEquals("#pragma se input \"../textures/noise.png\" " +
				"min=nearest wrap=repeat\nuniform sampler2D noise2;",
				second.statement());
	}

	@Test
	public void aCubeMapKeepsItsType() {
		assertEquals("#pragma se input \"textures/sky 2.png\"\n" +
						"uniform samplerCube sky2;",
				InsertTexture.named("#pragma se input \"textures/sky 2.png\"\n" +
						"uniform samplerCube sky;", "void main() {}")
						.statement());
	}

	@Test
	public void aNameTheTextReadsButNeverDeclaresIsTheOneWanted() {
		String text = "void main() { gl_FragColor = texture2D(noise, uv); }";
		assertEquals("noise", InsertTexture.named(BROUGHT, text).name());
		assertEquals("noise2", InsertTexture.named(BROUGHT,
				"uniform sampler2D noise;\n" + text).name());
		assertEquals("noise2", InsertTexture.named(BROUGHT,
				"float noise(vec2 p) { return 0.; }\n" + text).name());
		assertEquals("noise2", InsertTexture.named(BROUGHT,
				"float speed, noise;\n" + text).name());
		assertEquals("noise2", InsertTexture.named(BROUGHT,
				"void main() { float a = 1., noise = a; a = noise; }").name());
		assertEquals("noise2", InsertTexture.named(BROUGHT,
				"#include \"lib.glsl\"\nvoid main() { float a = noise(uv); }")
				.name());
	}
}
