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

public class ErrorHintTest {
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

	@Test
	public void wholeNumbersTheTrialAcceptsAsFloatsAreNamed() {
		String source = SOURCE.replace("1.0\n", "2 * 1.5 + max(0, 2);\n");
		// What only the driver may take, as max(0, 2) is no float.
		assertEquals(ProjectDiagnostic.wholeNumbers(MAIN, 3, List.of("2"),
				List.of(11)), explain(source, map(1, 2, 3, 4, 5, 6), 3, 4));
		assertEquals(List.of(source.replace("2 *", "2.0 *")), trials);
		trials.clear();
		source = SOURCE.replace("1.0\n", "b * 3 + 0 - 3 * 0.5;\n")
				.replace("void main() {", "void main() { float b;");
		ProjectDiagnostic hint = explain(source, map(1, 2, 3, 4, 5, 6), 3,
				Integer.MAX_VALUE);
		assertEquals("3, 0 are whole numbers here, write 3.0, 0.0",
				hint.message());
		assertEquals(List.of(15, 19, 23), hint.wholeNumberColumns());
		assertEquals(1, trials.size());
		// The trial fails as early; or no file has the line once.
		assertNull(explain(source, map(1, 2, 3, 4, 5, 6), 3, 3));
		assertNull(explain(source, map(1, 2, 3, 4, 5, 3), 3,
				Integer.MAX_VALUE));
		// The driver names no line, or one that is not there.
		assertNull(explain(source, map(1, 2, 3, 4, 5, 6), 0,
				Integer.MAX_VALUE));
		assertNull(explain(source, map(1, 2, 3, 4, 5, 6), 99,
				Integer.MAX_VALUE));
	}

	@Test
	public void aBraceTheTrialClosesIsNamedAtItsLine() {
		String source = "void main() {\n\tfor (;;) {\n\t\tdiscard;\n" +
				"\tfloat a = 1;\n}\n";
		var map = map(1, 2, 3, 4, 5, 6);
		assertEquals(ProjectDiagnostic.openBrace(MAIN, 2),
				explain(source, map, 6, Integer.MAX_VALUE));
		assertEquals(List.of(source.replace("float", "}float")), trials);
		assertNull(explain(source, map, 6, 6));
		// An error before the place is another one, and has the one trial.
		trials.clear();
		source = source.replace("discard;", "float b = 2;");
		assertEquals(ProjectDiagnostic.wholeNumbers(MAIN, 3, List.of("2"),
				List.of(12)), explain(source, map, 3, 6));
		assertEquals(1, trials.size());
	}

	private ProjectDiagnostic explain(String source, SourceMap map,
			int firstErrorLine, int trialLine) {
		return new ErrorHint().explain(source, map, firstErrorLine,
				text -> {
					trials.add(text);
					return trialLine;
				});
	}

	private ProjectDiagnostic explain(SourceMap map, int firstErrorLine,
			int trialLine) {
		return explain(SOURCE, map, firstErrorLine, trialLine);
	}

	private static SourceMap map(int... lines) {
		var locations = new ArrayList<SourceLocation>();
		for (int line : lines) {
			locations.add(new SourceLocation(MAIN, line, null));
		}
		return new SourceMap(locations);
	}
}
