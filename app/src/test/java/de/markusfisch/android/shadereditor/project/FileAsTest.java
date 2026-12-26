package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The place that names a file says whether it is a shader or a text
 * (SPEC 2.1): as= on an input, else the ending; every other place takes
 * GLSL; the content never decides.
 */
public class FileAsTest {
	private static final String MAIN = "void main() {}";
	private static final String[] TEXTS = {"a.txt", "a.md", "a.markdown",
			"a.json", "a.csv", "A.TXT"};
	private static final String[] OTHERS = {"a.wgsl", "a.agsl", "a.sksl",
			"a.hlsl", "a.slang"};

	@Test
	public void asGlslMakesAShaderOfAnyName() {
		for (String[] files : new String[][]{TEXTS, OTHERS}) {
			for (String name : files) {
				assertEquals(name, List.of(), errors(new MemoryProjectFiles()
						.put("main.frag", main(input(name, "as=glsl")))
						.put(name, MAIN)));
			}
		}
	}

	@Test
	public void aTextEndingAloneIsText() {
		for (String name : TEXTS) {
			assertEquals(List.of(notYet(name)), errors(new MemoryProjectFiles()
					.put("main.frag", main(input(name, "")))
					.put(name, MAIN)));
		}
	}

	@Test
	public void asTextIsNotThereYet() {
		assertEquals(List.of(notYet("b.frag")), errors(new MemoryProjectFiles()
				.put("main.frag", main(input("b.frag", "as=text")))
				.put("b.frag", MAIN)));
		assertEquals(List.of(notYet("main.frag")), errors(
				new MemoryProjectFiles().put("main.frag",
						main(lines("#pragma se input self as=text",
								"uniform sampler2D source;")))));
	}

	@Test
	public void asGlslDoesNotMakeSizeOrLoopTakeAnotherLanguage() {
		String sized = main(lines("#pragma se input \"b.wgsl\" as=glsl",
				"uniform sampler2D source;",
				"#pragma se pass size=\"b.wgsl\""));
		assertEquals(1, errors(new MemoryProjectFiles().put("main.frag", sized)
				.put("b.wgsl", MAIN)).size());
	}

	@Test
	public void anInvalidLineThatSaysAsMakesNoPass() {
		assertEquals(1, errors(new MemoryProjectFiles()
				.put("main.frag", main(input("b.frag", "as=text wrap=no")))
				.put("b.frag", "words")).size());
	}

	@Test
	public void aTextReadAsWholeNumbersIsNoPicture() {
		assertEquals(List.of(notYet("menu.txt")), errors(
				new MemoryProjectFiles().put("main.frag", main(lines(
						"#pragma se input \"menu.txt\"",
						"uniform highp usampler2D menu;")))
						.put("menu.txt", "words")));
	}

	@Test
	public void anInvalidLineOfAnotherLanguageOrAfterATabMakesNoPass() {
		assertEquals(1, errors(new MemoryProjectFiles()
				.put("main.frag", main(input("b.wgsl", "filter=soft")))
				.put("b.wgsl", "words")).size());
		assertEquals(1, errors(new MemoryProjectFiles()
				.put("main.frag", main(input("b.frag", "\tas=text wrap=no")))
				.put("b.frag", "words")).size());
	}

	@Test
	public void theContentNeverDecides() {
		assertEquals(List.of("b.frag defines no main, so it cannot be an " +
				"input; include it instead"), errors(new MemoryProjectFiles()
				.put("main.frag", main(input("b.frag", "")))
				.put("b.frag", "void mai() {}")));
		assertEquals(List.of(), errors(new MemoryProjectFiles()
				.put("main.frag", main(input("b.frag", "")))
				.put("b.frag", "")
				.put("b.frag", "void main() {} // words, more words")));
	}

	@Test
	public void everyOtherPlaceTakesGlsl() {
		for (String name : TEXTS) {
			// Run this file and the manifest's entry.
			assertNotNull(name, prepare(new MemoryProjectFiles()
					.put(name, MAIN), name).plan());
			// initial=, se sound, se ask and size=.
			assertEquals(name, List.of(), errors(new MemoryProjectFiles()
					.put("main.frag", lines("#pragma se sound \"" + name +
									"\"", "#version 300 es",
							"precision mediump float;",
							"#pragma se output initial=\"" + name + "\"",
							"out vec4 c;",
							"#pragma se input self frame=previous",
							"uniform sampler2D last;", MAIN))
					.put(name, MAIN)));
			assertEquals(name, List.of(), errors(new MemoryProjectFiles()
					.put("main.frag", lines("#pragma se pass size=\"" + name +
							"\"", MAIN))
					.put(name, lines("#pragma se pass size=4x4", MAIN))));
		}
	}

	@Test
	public void anIncludeTakesAnyName() {
		for (String[] files : new String[][]{TEXTS, OTHERS}) {
			for (String name : files) {
				assertEquals(name, List.of(), errors(new MemoryProjectFiles()
						.put("main.frag", lines("#include \"" + name + "\"",
								MAIN))
						.put(name, "float f() { return 1.0; }")));
			}
		}
	}

	@Test
	public void anotherShadingLanguageHasNoDefault() {
		for (String name : OTHERS) {
			assertEquals(List.of(name + " is named as another shading " +
							"language: write as=text, or as=glsl if it is GLSL"),
					errors(new MemoryProjectFiles()
							.put("main.frag", main(input(name, "")))
							.put(name, MAIN)));
			// Of the file that runs, the message does not name it again.
			assertEquals(List.of(refused(name).substring(name.length() + 1)),
					errors(new MemoryProjectFiles().put(name, MAIN), name));
		}
	}

	@Test
	public void aPlaceThatDrawsAnotherLanguageRefusesIt() {
		for (String line : new String[]{"#pragma se sound \"b.wgsl\"",
				"#pragma se pass size=\"b.wgsl\""}) {
			assertEquals(line, List.of(refused("b.wgsl")), errors(
					new MemoryProjectFiles()
							.put("main.frag", lines(line, MAIN))
							.put("b.wgsl", MAIN)));
		}
		// Also where an input that says it is GLSL has read it before.
		assertEquals(List.of(refused("b.wgsl")), errors(
				new MemoryProjectFiles()
						.put("main.frag", lines("#version 300 es",
								"precision mediump float;",
								input("b.wgsl", "as=glsl"),
								"#pragma se output initial=\"b.wgsl\"",
								"out vec4 c;",
								"#pragma se input self frame=previous",
								"uniform sampler2D last;", MAIN))
						.put("b.wgsl", MAIN)));
	}

	@Test
	public void aPictureIsKnownByItsBytes() {
		byte[] picture = Pictures.png(1);
		assertEquals(List.of(), errors(new MemoryProjectFiles()
				.put("main.frag", main(input("a.txt", "")))
				.put("a.txt", picture)));
		assertEquals(List.of("a.png is a picture, not a text; remove as=text"),
				errors(new MemoryProjectFiles()
						.put("main.frag", main(input("a.png", "as=text")))
						.put("a.png", picture)));
		assertEquals(List.of("a.png is a picture, not a shader; remove " +
				"as=glsl"), errors(new MemoryProjectFiles()
				.put("main.frag", main(input("a.png", "as=glsl")))
				.put("a.png", picture)));
	}

	@Test
	public void asIsGlslOrTextOfAFile() {
		assertEquals(List.of("as= is glsl or text"), errors(
				new MemoryProjectFiles()
						.put("main.frag", main(input("b.frag", "as=shader")))
						.put("b.frag", MAIN)));
		assertEquals(List.of("as= does not apply to the microphone, remove " +
				"it"), errors(new MemoryProjectFiles().put("main.frag", main(
				lines("#pragma se input microphone as=text",
						"uniform sampler2D heard;")))));
		assertEquals(List.of("as= says what a file is, write the file in " +
				"quotes or remove it"), errors(new MemoryProjectFiles()
				.put("main.frag", main(lines("#pragma se input as=glsl",
						"uniform sampler2D backbuffer;")))));
	}

	@Test
	public void aLineThatIsWrongAlreadySaysNoMoreOfItsText() {
		assertEquals(1, errors(new MemoryProjectFiles()
				.put("main.frag", main(input("menu.txt", "filter=soft")))
				.put("menu.txt", "Save\nOpen\n")).size());
	}

	private static String notYet(String name) {
		return name + " is read as text, which this version does not do " +
				"yet; write as=glsl if it is a shader";
	}

	private static String refused(String name) {
		return name + " is named as a shader in another language than GLSL, " +
				"which ShaderEditor does not run; rename it if it is GLSL";
	}

	private static String input(String file, String said) {
		return lines("#pragma se input \"" + file + "\" " + said,
				"uniform sampler2D a;");
	}

	private static String main(String input) {
		return lines("precision mediump float;", input, MAIN);
	}

	private static String lines(String... lines) {
		return String.join("\n", lines) + "\n";
	}

	private static Preparation prepare(MemoryProjectFiles files, String entry) {
		return Preparation.prepare(files, ProjectPath.parse(entry).value(),
				ProjectLimits.DEFAULT, new Builtins(Set.of(), Map.of()));
	}

	private static List<String> errors(MemoryProjectFiles files) {
		return errors(files, "main.frag");
	}

	// A file named twice by the lines of one says one thing once.
	private static List<String> errors(MemoryProjectFiles files,
			String entry) {
		List<String> errors = new ArrayList<>();
		for (ProjectDiagnostic diagnostic : ProjectDiagnostic.distinct(
				prepare(files, entry).diagnostics())) {
			if (diagnostic.severity() == ProjectDiagnostic.Severity.ERROR &&
					!errors.contains(diagnostic.message())) {
				errors.add(diagnostic.message());
			}
		}
		return errors;
	}
}
