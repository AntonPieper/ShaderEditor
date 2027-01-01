package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.editor.Text;

// What BuiltTrees.unusedNames says can be taken out of a file is, and what
// is left is the same shader without it.
public class TakeOutUnusedTest {
	private static final String HEAD = "#version 300 es\n" +
			"precision highp float;\nout vec4 c;\n";

	// The text without name, "stays" where it cannot go.
	private static String without(String name, String text) {
		ProjectPath path = ProjectPath.of("main.frag");
		for (BuiltTrees.Unused unused : read(new MemoryProjectFiles(), path,
				text, null).unusedNames(path, Text.of(text))) {
			if (unused.at().spelled().equals(name)) {
				return unused.from() < 0 ? "stays" : text.substring(0,
						unused.from()) + text.substring(unused.to());
			}
		}
		return "used";
	}

	// gone goes out of the text between HEAD and main, or of main.
	private static void goes(String name, String before, String gone,
			String behind) {
		String main = "void main() {\n\tc = vec4(0);\n}\n";
		assertEquals(HEAD + before + behind + main,
				without(name, HEAD + before + gone + behind + main));
		assertEquals(HEAD + main.replace("\tc", before + behind + "\tc"),
				without(name, HEAD + main.replace("\tc", before + gone +
						behind + "\tc")));
	}

	private static void stays(String name, String globals, String main) {
		assertEquals("stays", without(name, HEAD + globals +
				"\nvoid main() {\n" + main + "\nc = vec4(0);\n}\n"));
	}

	@Test
	public void aDeclarationGoesWithItsLines() {
		goes("a", "", "const vec3 a = vec3(1.00, 0.58, 0.14);\n", "");
		goes("a", "// Kept.\n", "  float a = 1.0; // one\n", "// Kept.\n");
		goes("a", "", "const float a[2] = float[2](\n\t1.,\n\t2.\n); /* x */\n",
				"\n");
		// Beside other code only itself.
		goes("a", "const float b = 1.; ", "float a;", " const float d = b;\n");
		goes("a", "/* of b */ ", "float a;", " /* to\nhere */\n");
		goes("a", "", "float a;", " /* to\nhere */\n");
		goes("a", "\n", "float a;\n\n", "const float b = 1.;\n");
	}

	@Test
	public void aFunctionGoesWithWhatIsSaidOfIt() {
		String f = "// Half.\nfloat f(float x) {\n\treturn x / 2.;\n}\n\n";
		String main = "void main() { c = vec4(0); }";
		assertEquals(HEAD + "\n" + main, without("f", HEAD + "\n" + f + main));
		assertEquals(HEAD + main, without("S", HEAD +
				"struct S {\n\tfloat x;\n};\n" + main));
		assertEquals(HEAD + main, without("D", HEAD +
				"#define D(x) (x + \\\n\t1.)\n" + main));
		assertEquals(HEAD + main, without("u", HEAD +
				"uniform highp vec2 u[3];\n" + main));
		// The head of the file is not the function's.
		assertEquals("// Glow, by me.\nvoid main() {}", without("f",
				"// Glow, by me.\nfloat f() { return 1.; }\nvoid main() {}"));
	}

	// Half of a comment taken out would make one of the rest of the file.
	@Test
	public void aCommentGoesWholeOrNotAtAll() {
		String f = "float f() { return 1.; }\n";
		String main = "void main() { c = vec4(0); }";
		for (String above : new String[]{"/* Noise.\n\n   by me */\n",
				"const float k = 1.; /* k\n is one */\n"}) {
			assertEquals(HEAD + "\n" + above + main, without("f",
					HEAD + "\n" + above + f + main));
		}
		assertEquals(HEAD + "const float k = 1.;\n" + main, without("f",
				HEAD + "const float k = 1.;\n/* f\n is one */\n" + f + main));
		assertEquals("stays", without("A", HEAD +
				"/* x\n y */ #define A 1\n" + main));
	}

	@Test
	public void whatDoesMoreStays() {
		stays("a", "float a, b;", "");
		stays("s", "struct S { float x; } s;", "");
		stays("b", "uniform B { float x; } b;", "");
		stays("f", "float f(float x);\nfloat f(float x) { return x; }", "");
		stays("f", "float f() {\n#if 1\nreturn 1.;\n#endif\n}", "");
		stays("a", "#define HP highp\nHP float a;", "");
		stays("a", "const float b = 1.; \\\nfloat a;", "");
		stays("a", "float g;\nfloat f() { return ++g; }", "float a = f();");
		stays("a", "float g;\nfloat f() { return ++g; }\n#define F f()",
				"float a = 1. + F;");
		stays("a", "", "float x = 1.; float a = x++;");
		stays("a", "", "float x = 1.; float a = (x = 2.);");
		stays("a", "", "float x = 1.; float a = x += 2.;");
		stays("a", "", "float x; float a = modf(1.5, x);");
		// The statement behind it would move in, or a place be empty.
		stays("a", "", "if (c.x > 0.) float a = 1.;");
		stays("a", "", "if (c.x > 0.) c.x = 0.; else float a = 1.;");
		stays("a", "", "while (bool a = c.x > 1.) { }");
		stays("a", "", "for (float a = 1.; c.x > 1.; ) { }");
		stays("a", "", "for (; bool a = c.x > 1.; ) { }");
		stays("a", "", "switch (1) { case 1: float a = 1.; }");
	}

	// Every shader of the app and the docs as it is, and with nothing in its
	// main, where nearly all it declares has no use.
	@Test
	public void whatIsLeftOfARealShaderIsWhole() {
		int[] gone = {0, 0};
		for (String root : new String[]{"src/debug/assets",
				"../docs/project-mode/examples"}) {
			File folder = new File(new File("app").isDirectory() ? "app" : ".",
					root);
			List<String> shaders = new ArrayList<>();
			collect(folder, "", shaders);
			for (String shader : shaders) {
				takeOut(new DirectoryProjectFiles(folder), shader, gone);
			}
		}
		assertTrue(gone[0] + " of " + gone[1], gone[0] > 150);
	}

	private static void collect(File folder, String prefix, List<String> to) {
		File[] files = folder.listFiles();
		Arrays.sort(files);
		for (File file : files) {
			if (file.isDirectory()) {
				collect(file, prefix + file.getName() + "/", to);
			} else if (file.getName().endsWith(".frag")) {
				to.add(prefix + file.getName());
			}
		}
	}

	private static void takeOut(ProjectFiles files, String shader, int[] gone) {
		ProjectPath path = ProjectPath.of(shader);
		String text = OpenProject.textOf(files.read(path)).toString();
		int main = text.indexOf("void main()");
		int end = text.indexOf("\n}", main);
		if (main < 0 || end < 0) {
			return;
		}
		for (String whole : new String[]{text, text.substring(0, main) +
				"void main() {" + text.substring(end)}) {
			BuiltTrees before = read(files, path, whole, null);
			List<BuiltTrees.Unused> unused = before.unusedNames(path,
					Text.of(whole));
			for (BuiltTrees.Unused one : unused) {
				++gone[1];
				if (one.from() < 0) {
					continue;
				}
				++gone[0];
				String taken = whole.substring(one.from(), one.to());
				String left = whole.substring(0, one.from()) +
						whole.substring(one.to());
				String what = shader + " without " + taken;
				BuiltTrees after = read(files, path, left, before);
				for (BuiltTrees.Program program : after.programs) {
					assertNull(what, program.error());
				}
				List<String> names = names(after.unusedNames(path,
						Text.of(left)));
				List<String> was = names(unused);
				was.remove(one.at().spelled());
				// Those of before are all there; a new one was used in taken.
				for (String name : was) {
					assertTrue(what + ": " + name, names.remove(name));
				}
				for (String name : names) {
					assertTrue(what + ": " + name, Word.find(taken, name, 0) >= 0);
				}
			}
		}
	}

	private static List<String> names(List<BuiltTrees.Unused> unused) {
		List<String> names = new ArrayList<>();
		for (BuiltTrees.Unused one : unused) {
			names.add(one.at().spelled());
		}
		return names;
	}

	private static BuiltTrees read(ProjectFiles files, ProjectPath path,
			String text, BuiltTrees before) {
		return BuiltTrees.of(Preparation.programs(new FilesOver(Set.of(path),
				Set.of(), p -> new ProjectFiles.Content(text.getBytes(
						java.nio.charset.StandardCharsets.UTF_8), text), files),
				path, ProjectLimits.DEFAULT, BuiltinNames.ALL), before);
	}
}
