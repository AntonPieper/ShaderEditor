package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.project.HostDirective.Filter;
import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.HostDirective.Frame;
import de.markusfisch.android.shadereditor.project.HostDirective.Input;
import de.markusfisch.android.shadereditor.project.HostDirective.Mipmap;
import de.markusfisch.android.shadereditor.project.HostDirective.TextureKind;
import de.markusfisch.android.shadereditor.project.HostDirective.Target;
import de.markusfisch.android.shadereditor.project.HostDirective.Wrap;

public class HostDirectivesTest {
	private static final String TEX = "uniform sampler2D tex;";

	@Test
	public void attachesToMultilineDeclarationWithPrecisionAndComments() {
		HostDirectives result = parse(
				"precision mediump float;",
				"  #  pragma se input \"assets/noise.png\" // noise",
				"/* a comment",
				"   spanning lines */",
				"",
				"uniform // why",
				"\thighp sampler2D",
				"  noise /* name */ ;",
				"uniform sampler2D other;");
		assertTrue(result.diagnostics().isEmpty());
		Input input = single(result.inputs());
		assertEquals("noise", input.uniform());
		assertEquals(TextureKind.FLAT, input.texture());
		assertEquals(path("shaders/assets/noise.png"), input.source());
		assertEquals(path("shaders/main.frag"), input.file());
		assertEquals(2, input.line());
		assertNull(input.frame());
		assertNull(input.min());
		assertNull(input.mag());
		assertNull(input.mipmap());
		assertNull(input.wrapS());
		assertNull(input.wrapT());
		assertNull(result.target());
	}

	@Test
	public void blanksDirectiveLinesAndKeepsSourceMap() {
		HostDirectives result = parse(
				"#version 300 es",
				"#pragma se input \"a.png\"",
				TEX,
				"#pragma se pass scale=0.5",
				"#pragma sequence",
				"#pragma optimize(off)");
		assertTrue(result.diagnostics().isEmpty());
		assertEquals("#version 300 es\n\n" + TEX + "\n\n" +
				"#pragma sequence\n#pragma optimize(off)\n", result.text());
		assertEquals(6, result.lines().size());
		assertEquals(4, result.sourceMap().locate(4).line());
	}

	@Test
	public void parsesFrameValues() {
		assertEquals(Frame.CURRENT, input("\"pass.glsl\" frame=current").frame());
		assertEquals(Frame.PREVIOUS,
				input("\"pass.glsl\" frame=previous").frame());
	}

	@Test
	public void parsesFilterValues() {
		Input nearest = input("\"a.png\" filter=nearest");
		assertEquals(Filter.NEAREST, nearest.min());
		assertEquals(Filter.NEAREST, nearest.mag());
		assertEquals(Filter.LINEAR, input("\"a.png\" filter=linear").mag());
	}

	@Test
	public void parsesMinAndMagSeparately() {
		Input input = input("\"a.png\" min=linear mag=nearest");
		assertEquals(Filter.LINEAR, input.min());
		assertEquals(Filter.NEAREST, input.mag());
		Input onlyMag = input("\"a.png\" mag=linear");
		assertNull(onlyMag.min());
		assertEquals(Filter.LINEAR, onlyMag.mag());
		assertEquals(Filter.NEAREST, input("\"a.png\" min=nearest").min());
	}

	@Test
	public void parsesMipmapValues() {
		assertEquals(Mipmap.NONE, input("\"a.png\" mipmap=none").mipmap());
		assertEquals(Mipmap.NEAREST,
				input("\"a.jpg\" mipmap=nearest").mipmap());
		assertEquals(Mipmap.LINEAR,
				input("\"a.JPEG\" mipmap=linear").mipmap());
	}

	@Test
	public void parsesWrapWithOneOrTwoValues() {
		Input one = input("\"a.png\" wrap=repeat");
		assertEquals(Wrap.REPEAT, one.wrapS());
		assertEquals(Wrap.REPEAT, one.wrapT());
		Input two = input("\"a.png\" wrap=clamp,mirror");
		assertEquals(Wrap.CLAMP, two.wrapS());
		assertEquals(Wrap.MIRROR, two.wrapT());
	}

	@Test
	public void acceptsEngineSamplerWithOptionsOnly() {
		HostDirectives result = parse(
				"#pragma se input filter=linear",
				"uniform sampler2D backbuffer;",
				"#pragma se input wrap=repeat",
				"uniform samplerExternalOES cameraBack;");
		assertTrue(result.diagnostics().isEmpty());
		assertNull(result.inputs().get(0).source());
		assertEquals("cameraBack", result.inputs().get(1).uniform());
		assertEquals(TextureKind.EXTERNAL, result.inputs().get(1).texture());
	}

	@Test
	public void theMicrophoneIsReadAsAnyNamedSampler2d() {
		HostDirectives result = parse(
				"#pragma se input microphone wrap=repeat",
				"uniform highp sampler2D whatIHear;");
		assertTrue(result.diagnostics().isEmpty());
		Input input = single(result.inputs());
		assertEquals("whatIHear", input.uniform());
		assertEquals("microphone", input.word());
		assertEquals(TextureKind.FLAT, input.texture());
		assertNull(input.source());
	}

	@Test
	public void theMicrophoneIsNoCubeNoCameraAndNoBuiltinsName() {
		assertError("read as sampler2D, not samplerCube",
				"#pragma se input microphone",
				"uniform samplerCube heard;");
		assertError("read as sampler2D, not samplerExternalOES",
				"#pragma se input microphone",
				"uniform samplerExternalOES heard;");
		assertError("is an engine sampler, rename the uniform",
				"#pragma se input microphone",
				"uniform sampler2D backbuffer;");
	}

	// A sampler is never the value of that name, which has another type.
	@Test
	public void anInputMayHaveTheNameOfABuiltinValue() {
		for (String input : new String[]{"\"time.png\"", "microphone"}) {
			HostDirectives result = parse("#pragma se input " + input,
					"uniform sampler2D time;");
			assertTrue(result.diagnostics().isEmpty());
			assertEquals("time", single(result.inputs()).uniform());
		}
	}

	@Test
	public void acceptsCubemapImage() {
		HostDirectives result = parse(
				"#pragma se input \"sky.png\" mipmap=linear",
				"uniform samplerCube sky;");
		assertTrue(result.diagnostics().isEmpty());
		assertEquals(TextureKind.CUBE, single(result.inputs()).texture());
	}

	@Test
	public void acceptsPathWithSpacesAndParentSegments() {
		assertEquals(path("my assets/a b.png"),
				input("\"../my assets/a b.png\"").source());
	}

	@Test
	public void parsesEveryTargetProperty() {
		Target scaled = target("scale=0.5 present=linear");
		assertEquals(0.5, scaled.scale(), 0);
		assertNull(scaled.width());
		assertEquals(Filter.LINEAR, scaled.present());
		Target sized = target("size=320x200 present=nearest");
		assertNull(sized.scale());
		assertEquals(320, (int) sized.width());
		assertEquals(200, (int) sized.height());
		assertEquals(Filter.NEAREST, sized.present());
		assertEquals(1.0, target("scale=1").scale(), 0);
		assertEquals(0.25, target("scale=.25").scale(), 0);
	}

	@Test
	public void ignoresDirectivesInsideComments() {
		HostDirectives result = parse(
				"// #pragma se input \"a.png\"",
				"/*",
				"#pragma se pass scale=2",
				"*/",
				TEX);
		assertTrue(result.diagnostics().isEmpty());
		assertTrue(result.inputs().isEmpty());
		assertNull(result.target());
		assertEquals("#pragma se pass scale=2", result.lines().get(2));
	}

	@Test
	public void passesUnrelatedPragmasThrough() {
		HostDirectives result = parse(
				"#pragma sequence",
				"#pragma seinput",
				"#pragma STDGL invariant(all)");
		assertTrue(result.diagnostics().isEmpty());
		assertEquals("#pragma seinput", result.lines().get(1));
	}

	@Test
	public void rejectsMisspelledNamespace() {
		assertError("#pragma se input", "#pragma se.input \"a.png\"", TEX);
		assertError("#pragma se input", "#pragma se::input \"a.png\"", TEX);
		assertError("#pragma se input", "#pragma se_input \"a.png\"", TEX);
		assertError("#pragma se pass", "#pragma se.pass scale=1");
		assertError("#pragma se pass", "#pragma se::pass scale=1");
		assertError("#pragma se pass", "#pragma se_pass scale=1");
		// A comment behind it: se_input is not se.
		assertError("#pragma se input", "#pragma se_input \"a.png\" // b");
		assertError("#pragma se input",
				"#pragma se_input \"a.png\" // b\u2028c");
	}

	@Test
	public void rejectsUnknownCommandsAndNamedTargets() {
		assertError("Unknown command se bind", "#pragma se bind tex");
		assertError("Unknown command se sampler", "#pragma se sampler tex");
		assertError("needs a command", "#pragma se");
		assertError("Unknown key 'name'",
				"#pragma se pass name=foo scale=1");
		assertError("Unknown key 'uniform'",
				"#pragma se input \"a.png\" uniform=tex", TEX);
	}

	@Test
	public void rejectsUnknownAndRepeatedKeys() {
		assertError("Unknown key 'Filter'",
				"#pragma se input \"a.png\" Filter=linear", TEX);
		assertError("Repeated key wrap",
				"#pragma se input \"a.png\" wrap=clamp wrap=repeat", TEX);
		assertError("Repeated key scale",
				"#pragma se pass scale=1 scale=1");
	}

	@Test
	public void rejectsMalformedValues() {
		assertError("filter=nearest|linear",
				"#pragma se input \"a.png\" filter=cubic",
				TEX);
		assertError("Invalid wrap", "#pragma se input \"a.png\" wrap=clamp,",
				TEX);
		assertError("Invalid wrap",
				"#pragma se input \"a.png\" wrap=clamp,clamp,clamp", TEX);
		assertError("format=r8|rg8|rgba8|r16f|rg16f|rgba16f|r32f|rg32f|rgba32f", "#pragma se output format=rgb8");
		assertError("Invalid scale", "#pragma se pass scale=1e-1");
		assertError("Invalid size", "#pragma se pass size=12");
		assertError("double quotes", "#pragma se output initial=start.png");
		assertError("closing quote", "#pragma se input \"a.png", TEX);
	}

	@Test
	public void rejectsTrailingTokensButAllowsTrailingComment() {
		assertError("Unexpected 'extra'",
				"#pragma se input \"a.png\" filter=linear extra", TEX);
		assertError("before any option",
				"#pragma se input filter=linear \"a.png\"", TEX);
		assertError("Unexpected 'assets/a.png'",
				"#pragma se input assets/a.png", TEX);
		assertError("Block comments",
				"#pragma se input \"a.png\" /* c */ filter=linear", TEX);
		assertEquals(Filter.LINEAR,
				input("\"a.png\" filter=linear// comment").min());
	}

	@Test
	public void rejectsBlockCommentAnywhereOnHostDirectiveLine() {
		assertError("Block comments", "/* hello",
				"*/ #pragma se input \"a.png\"", TEX);
		assertError("Block comments", "#/**/pragma se input \"a.png\"", TEX);
		assertError("Block comments", "#pragma se pass scale=0.5 /* a",
				"b */");
		assertEquals(Filter.LINEAR,
				input("\"a.png\" filter=linear // a /* b").min());
	}

	// Mesa reads such a line as an unknown pragma.
	@Test
	public void rejectsAHostDirectiveBehindOtherText() {
		assertError("right after #pragma",
				"#pragma x se pass scale=0.5");
		assertError("Block comments", "#pragma /**/se input \"a.png\"",
				TEX);
		assertError("one line", "#pragma \\", "/* x */ se input \"a.png\"",
				TEX);
	}

	@Test
	public void rejectsPragmaContinuedIntoHostDirective() {
		assertError("one line", "#pragma \\", "se pass scale=0.5",
				"void main() {}");
		assertError("one line", "#pragma s\\", "e input \"a.png\"", TEX);
		assertError("one line", "#pragma se pass scale=0.5 \\", "");
		HostDirectives unrelated = parse("#pragma optimize(on) \\",
				"debug(off)");
		assertTrue(unrelated.diagnostics().isEmpty());
		assertEquals("#pragma optimize(on) \\", unrelated.lines().get(0));
	}

	@Test
	public void rejectsFilterWithMinOrMag() {
		assertError("filter sets min and mag",
				"#pragma se input \"a.png\" filter=linear min=nearest", TEX);
		assertError("filter sets min and mag",
				"#pragma se input \"a.png\" mag=nearest filter=linear", TEX);
	}

	@Test
	public void rejectsBareInput() {
		assertError("needs a path or an option", "#pragma se input",
				"uniform sampler2D backbuffer;");
	}

	@Test
	public void rejectsTwoInputsForOneDeclaration() {
		ProjectDiagnostic error = singleError(parse(
				"#pragma se input \"a.png\"",
				"#pragma se input \"b.png\"",
				TEX));
		assertEquals(1, error.line());
		assertTrue(error.message().contains("Only one #pragma se input"));
	}

	@Test
	public void rejectsOtherDirectiveBetweenInputAndDeclaration() {
		HostDirectives result = parse(
				"#pragma se input \"a.png\"",
				"#pragma se pass scale=0.5",
				TEX);
		ProjectDiagnostic error = singleError(result);
		assertEquals(1, error.line());
		assertTrue(error.message().contains("found #pragma on line 2"));
		assertTrue(result.inputs().isEmpty());
		assertError("found #define", "#pragma se input \"a.png\"",
				"#define X", TEX);
		assertError("found #ifdef", "#pragma se input \"a.png\"",
				"#ifdef X", TEX, "#endif");
	}

	@Test
	public void rejectsMissingDeclaration() {
		assertError("needs a declaration", "#pragma se input \"a.png\"");
		assertError("not 'float'", "#pragma se input \"a.png\"",
				"float x;", TEX);
		assertError("not 'vec4'", "#pragma se input \"a.png\"",
				"uniform vec4 color;");
	}

	@Test
	public void rejectsUnsupportedDeclarationShapes() {
		assertError("comma-separated", "#pragma se input \"a.png\"",
				"uniform sampler2D a, b;");
		assertError("Array", "#pragma se input \"a.png\"",
				"uniform sampler2D a[2];");
		assertError("Struct", "#pragma se input \"a.png\"",
				"uniform struct S { sampler2D s; } a;");
		assertError("Layout", "#pragma se input \"a.png\"",
				"layout(binding = 0) uniform sampler2D a;");
		assertError("macro-generated", "#pragma se input \"a.png\"",
				"DECLARE_SAMPLER(a);");
		assertError("Expected ';'", "#pragma se input \"a.png\"",
				"uniform sampler2D a");
	}

	@Test
	public void doesNotCaptureLaterUniforms() {
		HostDirectives result = parse(
				"#pragma se input \"a.png\"",
				"float x;",
				TEX);
		assertEquals(1, result.diagnostics().size());
		assertTrue(result.inputs().isEmpty());
	}

	@Test
	public void keepsPathsOfInvalidDirectivesAsReferences() {
		HostDirectives result = parse(
				"#pragma se input \"a.png\"",
				TEX,
				"#pragma se input \"b.png\" mag=cubic",
				"uniform sampler2D b;",
				"#pragma se output initial=\"seed.png\" format=rgb8",
				"#pragma se target initial=\"old.png\"");
		assertEquals(3, result.diagnostics().size());
		assertEquals(path("shaders/a.png"), single(result.inputs()).source());
		assertEquals(List.of(
				new HostDirectives.Reference(path("shaders/b.png"),
						path("shaders/main.frag"), 3),
				new HostDirectives.Reference(path("shaders/seed.png"),
						path("shaders/main.frag"), 5),
				new HostDirectives.Reference(path("shaders/old.png"),
						path("shaders/main.frag"), 6)),
				result.references());
	}

	@Test
	public void rejectsMoreThanOneTarget() {
		ProjectDiagnostic error = singleError(parse(
				"#pragma se pass scale=0.5",
				"#pragma se pass fps=30"));
		assertEquals(2, error.line());
		assertTrue(error.message().contains("line 1"));
	}

	@Test
	public void namesTheShaderOfItsSound() {
		HostDirectives result = parse("#pragma se sound \"a/Song.frag\" // x",
				"void main() {}");
		assertEquals(List.of(), result.diagnostics());
		assertEquals(new HostDirectives.Reference(path("shaders/a/Song.frag"),
				path("shaders/main.frag"), 1), result.sound());
		assertEquals("", result.lines().get(0).trim());
		assertNull(parse("void main() {}").sound());
	}

	@Test
	public void rejectsASoundItCannotRead() {
		assertError("needs the shader that makes the sound",
				"#pragma se sound");
		assertError("takes only a path, remove fps=30",
				"#pragma se sound \"Song.frag\" fps=30");
		assertError("#pragma se sound", "#pragma se.sound \"Song.frag\"");
		ProjectDiagnostic second = singleError(parse(
				"#pragma se sound \"Song.frag\"",
				"#pragma se sound \"Other.frag\""));
		assertEquals(2, second.line());
		assertTrue(second.message(), second.message().contains("line 1"));
	}

	@Test
	public void rejectsInvalidTargetSizes() {
		assertError("cannot be combined",
				"#pragma se pass scale=0.5 size=2x2");
		assertError("greater than 0", "#pragma se pass scale=0");
		assertError("at most 1", "#pragma se pass scale=1.5");
		assertError("six digits",
				"#pragma se pass scale=0.99999999999999999");
		assertError("six digits",
				"#pragma se pass scale=1.00000000000000001");
		assertError("at most 1", "#pragma se pass scale=1.000001");
		assertEquals(0.000001, target("scale=0.000001").scale(), 0);
		assertEquals(0.999999, target("scale=0.999999").scale(), 0);
		assertError("positive", "#pragma se pass size=0x10");
		assertError("too large", "#pragma se pass size=99999999999x1");
		assertError("at least one property", "#pragma se pass // empty");
	}

	@Test
	public void rejectsDirectiveInConditionalBlock() {
		ProjectDiagnostic error = singleError(parse(
				"#ifdef GL_ES",
				"#pragma se pass scale=0.5",
				"#endif"));
		assertEquals(2, error.line());
		assertTrue(error.message().contains("#if"));
	}

	@Test
	public void rejectsDirectiveFromIncludedFile() {
		HostDirectives result = HostDirectives.parse(SourceAssembly.assemble(
				new MemoryProjectFiles()
						.put("shaders/main.frag", "#include \"lib.glsl\"\n")
						.put("shaders/lib.glsl", lines(
								"float a;",
								"#pragma se pass size=4x4",
								TEX)),
				path("shaders/main.frag"), ProjectLimits.DEFAULT), BuiltinNames.ALL);
		ProjectDiagnostic error = singleError(result);
		assertEquals(path("shaders/lib.glsl"), error.file());
		assertEquals(2, error.line());
		assertTrue(error.message().contains("included from " +
				"shaders/main.frag:1"));
		assertEquals("", result.lines().get(1));
	}

	@Test
	public void rejectsDeclarationInIncludedFile() {
		HostDirectives result = HostDirectives.parse(SourceAssembly.assemble(
				new MemoryProjectFiles()
						.put("main.frag", lines(
								"#pragma se input \"a.png\"",
								"#include \"decl.glsl\""))
						.put("decl.glsl", TEX + "\n"),
				path("main.frag"), ProjectLimits.DEFAULT), BuiltinNames.ALL);
		assertTrue(singleError(result).message().contains("same file"));
	}

	@Test
	public void emptyIncludeSeparatesInputFromDeclaration() {
		HostDirectives result = HostDirectives.parse(SourceAssembly.assemble(
				new MemoryProjectFiles()
						.put("main.frag", lines(
								"#pragma se input \"a.png\"",
								"#include \"empty.glsl\"",
								TEX))
						.put("empty.glsl", ""),
				path("main.frag"), ProjectLimits.DEFAULT), BuiltinNames.ALL);
		ProjectDiagnostic error = singleError(result);
		assertEquals(1, error.line());
		assertTrue(error.message().contains("#include"));
		assertTrue(result.inputs().isEmpty());
	}

	@Test
	public void keepsAssemblyDiagnostics() {
		HostDirectives result = HostDirectives.parse(SourceAssembly.assemble(
				new MemoryProjectFiles().put("main.frag", lines(
						"#include \"missing.glsl\"",
						"#pragma se pass size=0x0")),
				path("main.frag"), ProjectLimits.DEFAULT), BuiltinNames.ALL);
		assertEquals(2, result.diagnostics().size());
		assertTrue(result.diagnostics().get(0).message()
				.contains("missing.glsl"));
	}

	@Test
	public void rejectsFrameOnTheBackbuffer() {
		assertError("self for this one: #pragma se input self", "#pragma se input frame=current",
				"uniform sampler2D backbuffer;");
	}

	@Test
	public void rejectsWrapOnCubemap() {
		assertError("wrap= does not apply to samplerCube",
				"#pragma se input \"sky.png\" wrap=repeat",
				"uniform samplerCube sky;");
	}

	@Test
	public void rejectsAFileReadAsASamplerNoFileCanBe() {
		assertError("A file is read as sampler2D, samplerCube or",
				"#pragma se input \"a.png\"",
				"uniform samplerExternalOES camera;");
	}

	@Test
	public void rejectsPathOutsideRoot() {
		assertEquals(1, parse("#pragma se input \"../../a.png\"", TEX)
				.diagnostics().size());
	}

	@Test
	public void rejectsSourcelessNonEngineSampler() {
		assertError("Say what tex reads: a file, ",
				"#pragma se input filter=linear", TEX);
	}

	// The stored text stays as it is; the compiler is handed a space,
	// so a full-width plus cannot vanish and turn 1+2 into 12, and
	// the author is told where.
	@Test
	public void nonAsciiCharacterInCodeIsAWarningAtItsLine() {
		HostDirectives result = parse("float a;",
				"float v = 1\uff0b2;");
		assertEquals(1, result.diagnostics().size());
		ProjectDiagnostic warning = result.diagnostics().get(0);
		assertEquals(ProjectDiagnostic.Severity.WARNING, warning.severity());
		assertEquals(2, warning.line());
		assertEquals(path("shaders/main.frag"), warning.file());
		assertEquals("Character \uff0b (U+FF0B) outside a comment is read " +
				"as a space: shader compilers read only ASCII code; " +
				"replace it", warning.message());
		assertEquals("float v = 1\uff0b2;", result.lines().get(1));
		assertEquals(List.of(), parse("// caf\u00e9",
				"/* \u2603 */ float a;").diagnostics());
		assertEquals(List.of(), parse("float a;\u000c").diagnostics());
	}

	@Test
	public void aCharacterBehindAContinuationBackslashIsToldAsLeftOut() {
		HostDirectives result = parse("#define A 1.0 + \\\u00e9", " 2.0",
				"float b = 1.0 \\ \u00e9", "// c \\\u00e9");
		assertEquals(List.of("WARNING 1 Character \u00e9 (U+00E9) outside " +
						"a comment is left out, so that the line goes on " +
						"behind its backslash: shader compilers read only " +
						"ASCII code; replace it",
				"WARNING 3 Character \u00e9 (U+00E9) outside a comment is " +
						"read as a space: shader compilers read only ASCII " +
						"code; replace it"), told(result));
		// Also where the rest of a pragma is no code.
		assertEquals(List.of("WARNING 1 Character \u00a0 (U+00A0) outside " +
						"a comment is left out, so that the line goes on " +
						"behind its backslash: shader compilers read only " +
						"ASCII code; replace it"),
				told(parse("#pragma optimize(on) \\\u00a0", "float a;")));
	}

	@Test
	public void nonAsciiPathOfAnInputIsNoCodeCharacter() {
		HostDirectives result = parse("#pragma se input \"caf\u00e9.png\"",
				"uniform sampler2D tex;");
		assertEquals(List.of(), result.diagnostics());
		assertEquals(1, result.inputs().size());
	}

	// Only an engine sampler of its own type has a provider.
	@Test
	public void rejectsSourcelessInputOnABuiltinThatIsNoSamplerOfItsType() {
		assertError("Say what time reads: a file, ",
				"#pragma se input filter=linear",
				"uniform sampler2D time;");
		assertError("backbuffer is an engine sampler of type sampler2D, " +
						"declare it as uniform sampler2D backbuffer",
				"#pragma se input filter=linear",
				"uniform samplerCube backbuffer;");
		assertError("of type samplerExternalOES",
				"#pragma se input filter=linear",
				"uniform sampler2D cameraBack;");
		assertEquals(1, parse("#pragma se input filter=linear",
				"uniform samplerExternalOES cameraBack;").inputs().size());
		assertEquals(1, parse("#pragma se input filter=linear",
				"uniform sampler2D backbuffer;").inputs().size());
	}

	@Test
	public void rejectsPathOnAnEngineSampler() {
		assertError("engine sampler", "#pragma se input \"a.png\"",
				"uniform sampler2D backbuffer;");
		assertError("engine sampler", "#pragma se input \"a.glsl\"",
				"uniform sampler2D cameraFront;");
	}

	@Test
	public void asksAndroidForAListedName() {
		var result = parse("#pragma se input android \"audio.getStreamVolume(3)\"",
				"uniform mediump float volume;");
		assertEquals(List.of(), result.diagnostics());
		assertEquals("android audio.getStreamVolume(3)",
				result.asks().get(0).what());
		assertEquals("volumeCount", result.asks().get(0).count());
		assertEquals(List.of(), result.inputs());
	}

	@Test
	public void refusesAndroidAtTheLine() {
		String uniform = "uniform float a;";
		assertError("may not ask Android for clipboard.getPrimaryClip()",
				"#pragma se input android \"clipboard.getPrimaryClip()\"", uniform);
		assertError("neither a getter",
				"#pragma se input android \"nonsense\"", uniform);
		assertError("needs one name in quotes",
				"#pragma se input android", uniform);
		assertError("needs one name in quotes",
				"#pragma se input android audio.getRingerMode()", uniform);
		assertError("needs one name in quotes",
				"#pragma se input android \"audio.getRingerMode()\" filter=linear",
				uniform);
		assertError("needs one name in quotes",
				"#pragma se input android \"a\"\"b\"", uniform);
		assertError("needs a uniform float",
				"#pragma se input android \"audio.getRingerMode()\"",
				"uniform vec4 a;");
		assertError("needs a uniform float",
				"#pragma se input android \"audio.getRingerMode()\"",
				"uniform float a[4];");
		assertError("name of a built-in uniform",
				"#pragma se input android \"audio.getRingerMode()\"",
				"uniform float time;");
	}

	private static Input input(String arguments) {
		HostDirectives result = parse("#pragma se input " + arguments, TEX);
		assertEquals(List.of(), result.diagnostics());
		return single(result.inputs());
	}

	private static Target target(String arguments) {
		HostDirectives result = parse("#pragma se pass " + arguments);
		assertEquals(List.of(), result.diagnostics());
		return result.target();
	}

	private static void assertError(String expected, String... source) {
		HostDirectives result = parse(source);
		ProjectDiagnostic error = singleError(result);
		assertTrue(error.message(), error.message().contains(expected));
		assertEquals(path("shaders/main.frag"), error.file());
		assertTrue(result.inputs().isEmpty());
		assertNull(result.target());
	}

	private static ProjectDiagnostic singleError(HostDirectives result) {
		ProjectDiagnostic error = single(result.diagnostics());
		assertEquals(ProjectDiagnostic.Severity.ERROR, error.severity());
		return error;
	}

	private static <T> T single(List<T> list) {
		assertEquals(list.toString(), 1, list.size());
		return list.get(0);
	}

	private static List<String> told(HostDirectives result) {
		List<String> told = new java.util.ArrayList<>();
		for (ProjectDiagnostic d : result.diagnostics()) {
			told.add(d.severity() + " " + d.line() + " " + d.message());
		}
		return told;
	}

	private static HostDirectives parse(String... source) {
		return HostDirectives.parse(SourceAssembly.assemble(
				new MemoryProjectFiles().put("shaders/main.frag",
						lines(source)),
				path("shaders/main.frag"), ProjectLimits.DEFAULT), BuiltinNames.ALL);
	}

	private static String lines(String... lines) {
		return String.join("\n", lines) + "\n";
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
