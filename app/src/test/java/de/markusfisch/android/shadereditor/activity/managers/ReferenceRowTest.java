package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import de.markusfisch.android.shadereditor.project.IncludedNamesTest;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// The names of an include's file that the row shows (OneWordRowTest has the
// row itself).
public class ReferenceRowTest {
	@Test
	public void theFunctionsComeFirstAndNoGuard() {
		assertEquals("a, b, SIZE", names("#ifndef A_GLSL\n#define A_GLSL\n" +
				"#define SIZE 4\nfloat a() { return 1.0; }\n" +
				"float b() { return a(); }\n#endif\n"));
		assertNull(names("#ifndef A_GLSL\n#define A_GLSL\n#endif\n"));
	}

	private static String names(String library) {
		return ProjectLinks.names(IncludedNamesTest.read("main.frag",
				"main.frag", "#include \"a.glsl\"\nvoid main() {}\n",
				"a.glsl", library).declared(ProjectPath.of("a.glsl")));
	}
}
