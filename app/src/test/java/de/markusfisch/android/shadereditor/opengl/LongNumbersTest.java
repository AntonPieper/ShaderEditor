package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Said;

// Uniforms that pass 32767, and whole numbers that need more than 16 bits,
// without highp.
public class LongNumbersTest {
	private static final String MAIN =
			"\nvoid main() { gl_FragColor = vec4(float(";

	private static List<ProjectDiagnostic> hints(String... texts) {
		return NarrowHints.of(path -> {
			for (int i = 0; i < texts.length; i += 2) {
				if (path.toString().equals(texts[i])) {
					return new ProjectFiles.Content(texts[i + 1].getBytes(
							StandardCharsets.UTF_8), "1");
				}
			}
			return null;
		}, ProjectPath.of("main.frag"));
	}

	// "line name file" of each, the file empty where no line cures it.
	private static String told(String head, String reads) {
		var told = new ArrayList<String>();
		for (var hint : hints("main.frag", head + MAIN + reads + ")); }")) {
			assertEquals(ProjectDiagnostic.Severity.WARNING, hint.severity());
			assertEquals(Said.Kind.LONG_HIGHP, hint.said().kind());
			told.add(hint.line() + " " + hint.said().values().get(0) + " " +
					hint.said().values().get(1));
		}
		return String.join(", ", told);
	}

	@Test
	public void eachUniformThatPasses32767IsToldAtItsDeclaration() {
		for (String name : new String[]{"frame", "second", "utcOffset",
				"soundPosition", "soundRate"}) {
			assertEquals("2 " + name + " main.frag", told("precision highp " +
					"float;\nuniform int " + name + ";", name));
			assertEquals("", told("uniform highp int " + name + ";", name));
			assertEquals("", told("precision highp int;\nuniform int " + name +
					";", name));
		}
		assertEquals("", told("uniform int pointerCount;", "pointerCount"));
	}

	@Test
	public void writtenMediumpByHandHasNoFile() {
		assertEquals("1 frame ", told("uniform mediump int frame;", "frame"));
		assertEquals("2 frame ", told("precision mediump int;\n" +
				"uniform int frame;", "frame"));
	}

	@Test
	public void whatIsNotReadOrNotCompiledIsNot() {
		assertEquals("", told("uniform int frame;", "1"));
		assertEquals("", told("#if 0\nuniform int frame;\n#else\n" +
				"uniform highp int frame;\n#endif", "frame"));
	}

	@Test
	public void aVertexShaderHasAllTheBits() {
		String fragment = "#version 300 es\n" +
				"precision highp float;\nout vec4 c;\n" +
				"void main() { c = vec4(1); }\n";
		assertEquals(List.of(), hints("main.frag", fragment, "main.vert",
				"#version 300 es\n#pragma se draw points vertices=3 blend=add\n" +
						"uniform int frame;\nvoid main() {\n" +
						"uint h = uint(frame) * 1664525u;\n" +
						"gl_Position = vec4(float(h ^ (h >> 16))); }\n"));
	}

	@Test
	public void anIncludedFileNamesTheOneThatIsBuilt() {
		var hints = hints("main.frag", "#version 300 es\n" +
						"precision highp float;\n#include \"hash.glsl\"\n" +
						"out vec4 c;\nvoid main() { c = vec4(hash(3u)); }\n",
				"hash.glsl", "uint hash(uint x) {\n\treturn x ^ (x >> 16);\n}\n");
		assertEquals("[hash.glsl:2: x needs more than 16 bits here, and " +
				"without highp it may have no more on a phone; declare it " +
				"highp]", hints.toString());
		assertEquals("main.frag", hints.get(0).said().highpFile());
	}

	@Test
	public void noShaderOfOursIsTold() throws IOException {
		for (String folder : new String[]{"src/debug/assets/examples",
				"src/debug/assets/library-demos", "src/debug/assets/libraries",
				"src/main/res/raw"}) {
			var files = new DirectoryProjectFiles(new File(folder));
			// A demo has its libraries once it is opened.
			var libraries = new DirectoryProjectFiles(
					new File("src/debug/assets/libraries"));
			assertEquals(folder, List.of(), NarrowHints.of(new File(folder),
					path -> {
						String at = path.toString();
						int lib = at.lastIndexOf("/lib/");
						return lib < 0 || !folder.endsWith("-demos")
								? files.read(path) : libraries.read(
								ProjectPath.of(at.substring(lib + 5)));
					}));
		}
	}
}
