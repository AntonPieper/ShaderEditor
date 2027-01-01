package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;


import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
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
			// Without a main: nothing of it is compiled.
			assertEquals(name, List.of(), errors(new MemoryProjectFiles()
					.put("main.frag", text(name, ""))
					.put(name, "Save\nOpen\n")));
		}
	}

	@Test
	public void anyFileIsReadAsText() {
		for (String name : new String[]{"b.frag", "b.vert", "lib.glsl",
				"ship.obj", "b.wgsl", "main.frag"}) {
			MemoryProjectFiles files = new MemoryProjectFiles()
					.put("main.frag", text(name, "as=text"));
			if (!name.equals("main.frag")) {
				files.put(name, "words");
			}
			assertEquals(name, List.of(), errors(files));
		}
		// The file the line is in, by its name or as self.
		assertEquals(List.of(), errors(new MemoryProjectFiles()
				.put("main.frag", text("self", "as=text"))));
		// X.vert is the file, not the pass X.frag.
		Preparation preparation = prepare(new MemoryProjectFiles()
				.put("main.frag", text("b.vert", "as=text"))
				.put("b.vert", "words")
				.put("b.frag", MAIN), "main.frag");
		assertEquals(Set.of("main.frag", "b.vert"),
				names(preparation.files().keySet()));
		assertEquals(1, preparation.plan().passes().size());
	}

	@Test
	public void aFileIsReadAsTextAndDrawnAtOnce() {
		Preparation preparation = prepare(new MemoryProjectFiles()
				.put("main.frag", lines("#version 300 es",
						"precision mediump float;",
						"#pragma se input \"b.frag\"",
						"uniform sampler2D picture;",
						"#pragma se input \"b.frag\" as=text",
						"uniform highp usampler2D source;", "out vec4 c;",
						MAIN))
				.put("b.frag", MAIN), "main.frag");
		assertEquals(List.of(), preparation.diagnostics());
		assertEquals(2, preparation.plan().passes().size());
	}

	@Test
	public void aTextIsDeclaredAsWholeNumbers() {
		for (String type : new String[]{"sampler2D", "samplerCube"}) {
			assertEquals(List.of("a.txt is read as text: declare uniform highp " +
					"usampler2D a, or write as=glsl if it is a shader"),
					errors(new MemoryProjectFiles()
							.put("main.frag", text("a.txt", "", type))
							.put("a.txt", "x")));
		}
		assertEquals(List.of("a.txt is read as text: declare uniform highp " +
				"usampler2D a"), errors(new MemoryProjectFiles()
				.put("main.frag", text("a.txt", "as=text", "sampler2D"))
				.put("a.txt", "x")));
		assertEquals(List.of("b.frag draws colours: declare uniform " +
				"sampler2D a, or write as=text to read its text"),
				errors(new MemoryProjectFiles()
						.put("main.frag", text("b.frag", ""))
						.put("b.frag", MAIN)));
	}

	@Test
	public void aTextHasNoFramesAndNoSampling() {
		for (String[] option : new String[][]{{"frame=previous", "frame"},
				{"output=ink", "output"}, {"filter=linear", "filter"},
				{"min=linear", "min"}, {"mag=nearest", "mag"},
				{"mipmap=linear", "mipmap"}, {"wrap=repeat", "wrap"}}) {
			assertEquals(option[0], List.of("A text has no " + option[1] +
							"=; remove it, or write as=glsl if a.txt is a shader"),
					errors(new MemoryProjectFiles()
							.put("main.frag", text("a.txt", option[0]))
							.put("a.txt", "x")));
		}
	}

	@Test
	public void anOlderShaderIsToldThatFirst() {
		for (String version : new String[]{"", "#version 100"}) {
			assertEquals(List.of("a.txt is read as text, which needs " +
					"#version 300 es"), errors(new MemoryProjectFiles()
					.put("main.frag", lines(version,
							"precision mediump float;", input("a.txt", ""),
							MAIN))
					.put("a.txt", "x")));
		}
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
		assertEquals(List.of(), errors(
				new MemoryProjectFiles().put("main.frag", lines(
						"#version 300 es", "precision mediump float;",
						"#pragma se input \"menu.txt\"",
						"uniform highp usampler2D menu;", MAIN))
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
		assertEquals(List.of("b.frag defines no main, so it draws nothing; " +
				"include it, or write as=text to read its text"),
				errors(new MemoryProjectFiles()
						.put("main.frag", main(input("b.frag", "")))
						.put("b.frag", "void mai() {}")));
		assertEquals(List.of(), errors(new MemoryProjectFiles()
				.put("main.frag", main(input("b.frag", "")))
				.put("b.frag", "void main() {} // words, more words")));
	}

	@Test
	public void aTextMustBeUtf8AndThere() {
		assertEquals(List.of("a.txt is neither a picture (PNG, JPEG, OpenEXR) nor text"),
				errors(new MemoryProjectFiles()
						.put("main.frag", text("a.txt", ""))
						.put("a.txt", new byte[]{'a', (byte) 0xff})));
		assertEquals(List.of("File not found: a.txt"), errors(
				new MemoryProjectFiles().put("main.frag", text("a.txt", ""))));
	}

	@Test
	public void aSoundReadsATextToo() {
		assertEquals(List.of(), errors(new MemoryProjectFiles()
				.put("main.frag", lines("#pragma se sound \"song.frag\"", MAIN))
				.put("song.frag", text("notes.csv", ""))
				.put("notes.csv", "440,1")));
	}

	@Test
	public void everyOtherPlaceTakesGlsl() {
		for (String name : TEXTS) {
			// Run this file and the manifest's entry.
			assertNotNull(name, prepare(new MemoryProjectFiles()
					.put(name, MAIN), name).plan());
			// initial=, se sound and size=.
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
		assertEquals(List.of("as= does not apply to the microphoneSamples, remove " +
				"it"), errors(new MemoryProjectFiles().put("main.frag", main(
				lines("#pragma se input microphoneSamples as=text",
						"uniform sampler2D heard;")))));
		assertEquals(List.of("as= says what a file is, write the file in " +
				"quotes or remove as="), errors(new MemoryProjectFiles()
				.put("main.frag", main(lines("#pragma se input as=glsl",
						"uniform sampler2D backbuffer;")))));
	}

	@Test
	public void aLineThatIsWrongAlreadySaysNoMoreOfItsText() {
		assertEquals(1, errors(new MemoryProjectFiles()
				.put("main.frag", main(input("menu.txt", "filter=soft")))
				.put("menu.txt", "Save\nOpen\n")).size());
	}

	private static String refused(String name) {
		return name + " is named as a shader in another language than GLSL, " +
				"which ShaderEditor does not run; rename it if it is GLSL";
	}

	private static String input(String file, String said) {
		return lines("#pragma se input \"" + file + "\" " + said,
				"uniform sampler2D a;");
	}

	// A shader of GLSL ES 3.00 that reads file as a text.
	private static String text(String file, String said) {
		return text(file, said, "usampler2D");
	}

	private static String text(String file, String said, String type) {
		return lines("#version 300 es", "precision mediump float;",
				file.equals("self")
						? "#pragma se input self " + said
						: "#pragma se input \"" + file + "\" " + said,
				"uniform highp " + type + " a;", "out vec4 c;", MAIN);
	}

	private static Set<String> names(Set<ProjectPath> paths) {
		Set<String> names = new HashSet<>();
		for (ProjectPath path : paths) {
			names.add(path.toString());
		}
		return names;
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
