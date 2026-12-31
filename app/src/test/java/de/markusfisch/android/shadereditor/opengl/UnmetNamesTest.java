package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.project.ListWords;

// A released shader's own uniform of such a name: warned about and never
// written, as with every builtin's name (SPEC 3.2).
public class UnmetNamesTest {
	private void assertUnmet(String declared, String name, String right) {
		var fake = new FakeEngine(prepare("main.frag", lines("uniform " +
				declared + ";", "void main() { gl_FragColor = vec4(" + name +
				"); }")), 3);
		fake.resize(8, 4);
		fake.draw(0);
		assertEquals(declared, List.of("main.frag:1 " + name + " is not set " +
				"because its type does not fit; the builtin is " +
				right), fake.runtime.passes().get(0)
				.warnings.stream().map(d -> d.file() +
				":" + d.line() + " " + d.message()).toList());
		assertFalse(fake.device.draws.isEmpty());
		for (var draw : fake.device.draws) {
			for (var value : draw.uniforms().entrySet()) {
				// The program that shows the picture has its own.
				if (!value.getKey().startsWith("raw") &&
						!value.getKey().startsWith("notification")) {
					continue;
				}
				for (float zero : value.getValue()) {
					assertEquals(declared, 0, zero, 0);
				}
			}
		}
	}

	@Test
	public void itIsWarnedAboutAndReadsZero() {
		for (String name : ListWords.LISTS) {
			for (String declared : new String[]{"float " + name,
					"int " + name, "vec4 " + name, "vec3 " + name + "[2]"}) {
				assertUnmet(declared, name, "vec4 " + name + "[32]");
			}
			String count = ListWords.countOf(name);
			assertUnmet("float " + count, count, "int " + count);
		}
		for (String name : ListWords.SAMPLES) {
			for (String declared : new String[]{"float " + name,
					"vec4 " + name + "[2]"}) {
				assertUnmet(declared, name, "sampler2D " + name);
			}
		}
	}
}
