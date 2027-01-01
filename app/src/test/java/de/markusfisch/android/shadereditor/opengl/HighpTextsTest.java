package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.editor.NewText;
import de.markusfisch.android.shadereditor.project.PreprocessorScan;
import de.markusfisch.android.shadereditor.widget.ShaderToySource;

// A fragment shader's int may have 16 bits, and these pass 32767: second
// after nine hours, as of a wallpaper or a screensaver.
public class HighpTextsTest {
	private static final String[] WIDE = {
			"utcOffset", "soundRate", "soundPosition", "frame",
			"second"};
	// In a text for reading, no precision line stands before.
	private static final Pattern IN_PROSE = Pattern.compile(
			"uniform\\s+(?:(?:mediump|lowp)\\s+)?int\\s+(?:utcOffset|" +
					"soundRate|soundPosition|frame|second)\\b");

	@Test
	public void uniformsTheAppWritesAreHighp() {
		List<String> found = new ArrayList<>();
		for (UniformDef uniform : UniformTable.BUILTINS) {
			for (String name : WIDE) {
				if (name.equals(uniform.getName()) &&
						!uniform.getTypeWords().equals("highp int")) {
					found.add(uniform.getTypeWords() + " " + name);
				}
			}
		}
		assertEquals(List.of(), found);
	}

	@Test
	public void noShaderOfOursDeclaresThemWithout() throws IOException {
		List<String> found = new ArrayList<>();
		check("NewText.SOUND", NewText.SOUND, found);
		// Not library-old: those texts are what an update merges from.
		for (String folder : new String[]{"src/debug/assets/examples",
				"src/debug/assets/libraries", "src/main/res/raw"}) {
			walk(new File(folder), found);
		}
		assertEquals(List.of(), found);
	}

	@Test
	public void noTextForReadingDeclaresThemWithout() throws IOException {
		List<String> found = new ArrayList<>();
		for (String path : new String[]{"../FAQ.md",
				"../docs/project-mode/SPEC.md"}) {
			var m = IN_PROSE.matcher(read(new File(path)));
			while (m.find()) {
				found.add(path + ": " + m.group());
			}
		}
		assertEquals(List.of(), found);
	}

	// A Shadertoy paste, in the database shader and in the project.
	@Test
	public void aShaderToyPasteDeclaresThemHighp() {
		String paste = "void mainImage(out vec4 c, in vec2 p) {\n" +
				"\tc = vec4(float(iFrame));\n}\n";
		List<String> found = new ArrayList<>();
		check("paste", ShaderToySource.convert(paste), found);
		check("import", ShaderToySource.tab(paste).text(), found);
		assertEquals(List.of(), found);
	}

	// What Java writes of GLSL, also behind no precision line of its own.
	@Test
	public void noTextInTheCodeDeclaresThemWithout() throws IOException {
		List<String> found = new ArrayList<>();
		inProse(new File("src/main/java"), found);
		assertEquals(List.of(), found);
	}

	private static void inProse(File file, List<String> found)
			throws IOException {
		File[] files = file.listFiles();
		if (files != null) {
			for (File child : files) {
				inProse(child, found);
			}
		} else if (!file.getName().equals("NewText.java")) {
			// NewText has a precision line, and is checked by its value.
			var m = IN_PROSE.matcher(read(file));
			while (m.find()) {
				found.add(file.getName() + ": " + m.group());
			}
		}
	}

	private static void walk(File file, List<String> found)
			throws IOException {
		File[] files = file.listFiles();
		if (files != null) {
			for (File child : files) {
				walk(child, found);
			}
		} else if (file.getName().matches(".*\\.(glsl|frag|vert|md)")) {
			check(file.getPath(), read(file), found);
		}
	}

	private static void check(String path, String text, List<String> found) {
		String code = PreprocessorScan.code(text);
		for (String name : WIDE) {
			if (UniformWarnings.lacksHighp(code, name)) {
				found.add(path + ": " + name);
			}
		}
	}

	private static String read(File file) throws IOException {
		return new String(Files.readAllBytes(file.toPath()),
				StandardCharsets.UTF_8);
	}
}
