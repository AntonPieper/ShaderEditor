package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

// What GLSL ES 3.10 added is a free name in an older text.
public class Words310Test {
	private static final ProjectPath MAIN = ProjectPath.parse("main.frag")
			.value();

	@Test
	public void aPersonsOwnFunctionIsRenamedBefore310() {
		for (String name : new String[]{"bitCount", "ldexp", "packUnorm4x8",
				"textureGather"}) {
			String code = "float " + name + "(float x) { return x; }\n";
			assertEquals(name, 2, renamed("precision highp float;\n" + code +
					"void main() { gl_FragColor = vec4(" + name +
					"(3.0)); }\n", name));
			String main = "out vec4 o;\n" + code + "void main() { o = vec4(" +
					name + "(3.0)); }\n";
			assertEquals(name, 2, renamed("#version 300 es\n" +
					"precision highp float;\n" + main, name));
			assertEquals(name, 0, renamed("#version 310 es\n" +
					"precision highp float;\n" + main, name));
		}
	}

	// How many of the places of name a rename of its second one changes.
	private static int renamed(String text, String name) {
		MemoryProjectFiles files = new MemoryProjectFiles()
				.put("main.frag", text);
		BuiltTrees built = BuiltTrees.of(Preparation.prepare(files, MAIN,
				ProjectLimits.DEFAULT, BuiltinNames.ALL).plan(), null);
		List<BuiltTrees.Place> places = new ArrayList<>();
		String[] lines = text.split("\n");
		for (int n = 0; n < lines.length; ++n) {
			for (int at = -1; (at = lines[n].indexOf(name, at + 1)) >= 0; ) {
				places.add(new BuiltTrees.Place(MAIN, n, at,
						at + name.length(), lines[n]));
			}
		}
		return BuiltTrees.uses(List.of(built), places, 0, Set.of()).renamed()
				.size();
	}
}
