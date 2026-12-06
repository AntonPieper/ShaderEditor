package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.SourceLocation;
import de.markusfisch.android.shadereditor.project.SourceMap;

public class MissingSemicolonHintTest {
	private static final ProjectPath MAIN = ProjectPath.parse("main.frag")
			.value();
	// The driver reports the missing ';' of line 3 at line 4.
	private static final String SOURCE = "precision mediump float;\n" +
			"void main() {\n" +
			"\tfloat a = 1.0\n" +
			"\tfloat b = a;\n" +
			"\tgl_FragColor = vec4(b);\n" +
			"}\n";

	private final List<String> trials = new ArrayList<>();

	@Test
	public void aSemicolonTheTrialAcceptsIsMissing() {
		assertEquals(ProjectDiagnostic.missingSemicolon(MAIN, 3, "1.0"),
				explain(map(1, 2, 3, 4, 5, 6), 4, Integer.MAX_VALUE));
		assertEquals(List.of(SOURCE.replace("1.0\n", "1.0;\n")), trials);
		// The trial fails later than the driver did.
		assertEquals(ProjectDiagnostic.missingSemicolon(MAIN, 3, "1.0"),
				explain(map(1, 2, 3, 4, 5, 6), 4, 5));
	}

	@Test
	public void noHintWhereTheTrialFailsAsEarly() {
		assertNull(explain(map(1, 2, 3, 4, 5, 6), 4, 4));
		assertNull(explain(map(1, 2, 3, 4, 5, 6), 4, 0));
	}

	// The driver failed before the place: no trial.
	@Test
	public void noTrialForAnEarlierError() {
		assertNull(explain(map(1, 2, 3, 4, 5, 6), 2, Integer.MAX_VALUE));
		assertEquals(List.of(), trials);
	}

	// A line compiled twice, as of a file included twice, or one the
	// engine generated.
	@Test
	public void noTrialForALineThatIsNotOneOfAFile() {
		assertNull(explain(map(1, 2, 3, 4, 5, 3), 4, Integer.MAX_VALUE));
		var generated = new ArrayList<>(map(1, 2, 3, 4, 5, 6).lines());
		generated.set(2, SourceLocation.GENERATED);
		assertNull(explain(new SourceMap(generated), 4, Integer.MAX_VALUE));
		assertEquals(List.of(), trials);
	}

	private ProjectDiagnostic explain(SourceMap map, int firstErrorLine,
			int trialLine) {
		return new MissingSemicolonHint().explain(SOURCE, map, firstErrorLine,
				text -> {
					trials.add(text);
					return trialLine;
				});
	}

	private static SourceMap map(int... lines) {
		var locations = new ArrayList<SourceLocation>();
		for (int line : lines) {
			locations.add(new SourceLocation(MAIN, line, null));
		}
		return new SourceMap(locations);
	}
}
