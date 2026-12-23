package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.SourceLocation;
import de.markusfisch.android.shadereditor.project.SourceMap;

public class EqualNamesTest {
	// Each as a driver words it; all name the second definition only.
	private static final String[] WORDINGS = {
			"ERROR: 0:%d: 'hash' : function already has a body",
			"0:%d(1): error: function `hash' redefined",
			"ERROR: 0:%d: 'hash' : redefinition"};

	private final StringBuilder source = new StringBuilder();
	private final List<SourceLocation> map = new ArrayList<>();

	@Test
	public void aLibraryAndTheShader() {
		lines("lib/noise/noise.glsl", 14, at("main.frag", 2, null),
				"float hash(highp vec2 p) { return p.x; }");
		lines("main.frag", 8, null, "float hash(const in vec2 q) // mine",
				"{", "return q.y; }");

		for (String wording : WORDINGS) {
			assertEquals("main.frag:8: hash is there twice: " +
					"lib/noise/noise.glsl:14 and main.frag:8",
					tell(wording, 2));
		}
		// Some name the line of the brace.
		assertEquals("main.frag:9: hash is there twice: " +
				"lib/noise/noise.glsl:14 and main.frag:8",
				tell(WORDINGS[0], 3));
	}

	@Test
	public void twoLibraries() {
		lines("lib/noise/noise.glsl", 14, at("main.frag", 6, null),
				"float hash(vec2 p) { return p.x; }");
		lines("lib/cells/cells.glsl", 9, at("main.frag", 7, null),
				"float hash(vec2 p)", "{ return p.y; }");

		assertEquals("lib/cells/cells.glsl:9: hash is there twice: " +
				"lib/noise/noise.glsl:14 and lib/cells/cells.glsl:9",
				tell(WORDINGS[0], 2));
	}

	@Test
	public void oneFileTwiceWithoutAGuard() {
		lines("a.glsl", 1, at("main.frag", 2, null),
				"float hash(float x) { return x; }");
		lines("a.glsl", 1, at("main.frag", 5, null),
				"float hash(float x) { return x; }");

		assertEquals("a.glsl:1: hash is there twice: a.glsl:1 (included " +
				"from main.frag:2) and a.glsl:1 (included from main.frag:5)",
				tell(WORDINGS[0], 2));
	}

	// Other parameters are another function, a prototype, a call and an
	// arm that is off are no definition, and an error about something else
	// on such a line stays as it is.
	@Test
	public void whatIsNoSecondDefinitionStaysAsTheDriverSaysIt() {
		lines("main.frag", 1, null, "float hash(float x);",
				"#if 0", "float hash(float x) { return x; }", "#endif",
				"float hash(float x) { return x; }",
				"float hash(vec2 x) { return x.x; }",
				"void main() { if (hash(1.) > 0.) {} }",
				"float hash(float x) { return y; }");

		for (int line : new int[]{5, 6, 7}) {
			assertEquals("main.frag:" + line +
					": 'hash' : function already has a body",
					tell(WORDINGS[0], line));
		}
		assertEquals("main.frag:8: 'y' : undeclared identifier",
				tell("ERROR: 0:%d: 'y' : undeclared identifier", 8));
		// The prototype and the arm that is off are not the first.
		assertEquals("main.frag:8: hash is there twice: main.frag:5 and " +
				"main.frag:8", tell(WORDINGS[0], 8));
	}

	private String tell(String wording, int line) {
		SourceMap sources = new SourceMap(map);
		List<ProjectDiagnostic> log = EqualNames.tell(DriverLog.parse(
				String.format(wording, line), sources), source.toString(),
				sources);
		assertEquals(1, log.size());
		return log.get(0).file() + ":" + log.get(0).line() + ": " +
				log.get(0).message();
	}

	private void lines(String file, int first, SourceLocation from,
			String... lines) {
		for (String line : lines) {
			source.append(line).append('\n');
			map.add(at(file, first++, from));
		}
	}

	private static SourceLocation at(String file, int line,
			SourceLocation from) {
		return new SourceLocation(ProjectPath.parse(file).value(), line,
				from);
	}
}
