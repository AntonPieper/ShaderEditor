package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic.Severity;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.SourceLocation;
import de.markusfisch.android.shadereditor.project.SourceMap;

public class DriverLogTest {
	private static final String DRIVER_LINE =
			"ERROR: 0:12: 'foo' : undeclared identifier";
	private static final String SUMMARY =
			"ERROR: 2 compilation errors.  No code generated.\n";

	@Test
	public void parseExtractsLineAndMessage() {
		ProjectDiagnostic error = single(DRIVER_LINE,
				null);
		assertEquals(Severity.ERROR, error.severity());
		assertNull(error.file());
		assertEquals(12, error.line());
		assertEquals("'foo' : undeclared identifier", error.message());
		assertEquals(DRIVER_LINE, error.raw());
		assertEquals("12: 'foo' : undeclared identifier", error.toString());
	}

	@Test
	public void warningKeepsItsSeverity() {
		ProjectDiagnostic warning = single(
				"WARNING: 0:3: 'x' : variable is unused",
				null);
		assertEquals(Severity.WARNING, warning.severity());
		assertEquals(3, warning.line());
		assertEquals("'x' : variable is unused", warning.message());
	}

	@Test
	public void mesaFormatGivesLineAndSeverity() {
		// Lines from Mesa's glsl_compiler on the typo corpus.
		ProjectDiagnostic error = single("0:24(2): error: syntax error, " +
				"unexpected BASIC_TYPE_TOK, expecting ',' or ';'", null);
		assertEquals(Severity.ERROR, error.severity());
		assertEquals(24, error.line());
		assertEquals("syntax error, unexpected BASIC_TYPE_TOK, " +
				"expecting ',' or ';'", error.message());
		ProjectDiagnostic warning = single(
				"0:31(20): warning: `d' used uninitialized", null);
		assertEquals(Severity.WARNING, warning.severity());
		assertEquals(31, warning.line());
		assertEquals("`d' used uninitialized", warning.message());
	}

	@Test
	public void mesaPreprocessorFormatGivesLineAndSeverity() {
		// Lines from Mesa's glsl_compiler: a compiled #error, and a
		// macro name with "__".
		ProjectDiagnostic error = single(
				"0:4(1): preprocessor error: #error no colour yet", null);
		assertEquals(Severity.ERROR, error.severity());
		assertEquals(4, error.line());
		assertEquals("#error no colour yet", error.message());
		ProjectDiagnostic warning = single("0:4(9): preprocessor warning: " +
				"Macro names containing \"__\" are reserved for use by the " +
				"implementation.", null);
		assertEquals(Severity.WARNING, warning.severity());
		assertEquals(4, warning.line());
	}

	@Test
	public void adrenoSummaryIsDropped() {
		// A failed compile on an Adreno 830.
		List<ProjectDiagnostic> errors = DriverLog.parse(
				"ERROR: 0:27: 'iTime' : Syntax error:  syntax error\n" +
						"INTERNAL ERROR: no main() function!\n" +
						"ERROR: 1 compilation errors.  No code generated.\n\n",
				null);
		assertEquals(2, errors.size());
		assertEquals(27, errors.get(0).line());
		assertEquals("INTERNAL ERROR: no main() function!",
				errors.get(1).message());
	}

	@Test
	public void adrenoSummaryAloneIsKept() {
		String log = "ERROR: 2 compilation errors.  No code generated.";
		ProjectDiagnostic error = single(log + "\n\n", null);
		assertEquals(Severity.ERROR, error.severity());
		assertEquals(0, error.line());
		assertEquals(log, error.message());
	}

	@Test
	public void mesaFormatIsMapped() {
		SourceMap mapping = nestedIncludeMap().insertGenerated(0, 1);
		ProjectDiagnostic error = single("0:4(9): error: `noise' undeclared",
				mapping);
		assertEquals(path("lib/b.glsl"), error.file());
		assertEquals(2, error.line());
		assertEquals("`noise' undeclared", error.message());
		assertTrue(error.fromCompiler());
	}

	@Test
	public void nvidiaFormatGivesLineAndSeverity() {
		// From NVIDIA's documentation; not seen on an Android device.
		ProjectDiagnostic error = single(
				"0(12) : error C1008: undefined variable \"foo\"", null);
		assertEquals(Severity.ERROR, error.severity());
		assertEquals(12, error.line());
		assertEquals("undefined variable \"foo\"", error.message());
		ProjectDiagnostic warning = single("0(7) : warning C7050: \"c\" " +
				"might be used before being initialized", null);
		assertEquals(Severity.WARNING, warning.severity());
		assertEquals(7, warning.line());
	}

	@Test
	public void aNumberThatFitsNoIntIsNoPlace() {
		for (String log : List.of(
				"Internal error: 4294967295 in pass",
				"ERROR: 0:99999999999: 'foo' : undeclared identifier",
				"ERROR: 99999999999:5: 'foo' : undeclared identifier",
				"0:99999999999: x",
				"0:99999999999(5): error: `foo' undeclared",
				"0(99999999999) : error C1008: undefined variable \"foo\"")) {
			ProjectDiagnostic error = single(log, null);
			assertEquals(log, Severity.ERROR, error.severity());
			assertEquals(log, 0, error.line());
			assertEquals(log, error.message());
		}
	}

	@Test
	public void aLineInTheMessageStaysInTheMessage() {
		// A compiled "#error see 1:6: x" on line 5, in each format read.
		for (String log : List.of(
				"ERROR: 0:5: #error see 1:6: x",
				"WARNING: 0:5: #error see 1:6: x",
				"0:5(1): preprocessor error: #error see 1:6: x",
				"0:5(1): error: #error see 1:6: x",
				"0(5) : error C0000: #error see 1:6: x")) {
			ProjectDiagnostic diagnostic = single(log, null);
			assertEquals(log, 5, diagnostic.line());
			assertEquals(log, "#error see 1:6: x", diagnostic.message());
		}
	}

	@Test
	public void unfamiliarFormatIsKeptRaw() {
		String log = "Info log for /tmp/typo.frag:";
		ProjectDiagnostic error = single(log, null);
		assertEquals(Severity.ERROR, error.severity());
		assertNull(error.file());
		assertEquals(0, error.line());
		assertEquals(log, error.message());
		assertEquals(log, error.raw());
	}

	@Test
	public void parseKeepsEveryLine() {
		List<ProjectDiagnostic> errors = DriverLog.parse(
				DRIVER_LINE + "\nERROR: 1 compilation errors.",
				null);
		assertEquals(2, errors.size());
		assertEquals(12, errors.get(0).line());
		assertEquals(0, errors.get(1).line());
		assertEquals("ERROR: 1 compilation errors.", errors.get(1).message());
	}

	@Test
	public void sourceMapNamesTheNestedInclude() {
		// The engine adds one line on top of the assembled source.
		SourceMap mapping = nestedIncludeMap().insertGenerated(0, 1);
		String log = "ERROR: 0:4: 'noise' : no matching overloaded function";
		ProjectDiagnostic error = single(log, mapping);
		assertEquals(path("lib/b.glsl"), error.file());
		assertEquals(2, error.line());
		assertEquals("'noise' : no matching overloaded function",
				error.message());
		assertEquals(log, error.raw());
		assertEquals("lib/b.glsl:2: 'noise' : no matching overloaded function",
				error.toString());
	}

	@Test
	public void unmappableLinesAreKeptRaw() {
		SourceMap mapping = nestedIncludeMap().insertGenerated(0, 1);
		for (String log : List.of(
				"ERROR: 0:1: in an engine line",
				"ERROR: 0:8: generated by the assembly",
				"ERROR: 0:9: after a generated last line",
				"ERROR: 0:40: past the end")) {
			ProjectDiagnostic error = single(log, mapping);
			assertNull(error.file());
			assertEquals(0, error.line());
			assertEquals(log, error.message());
			assertEquals(log, error.raw());
		}
	}

	@Test
	public void lineAfterTheTextIsTheLastLine() {
		// A "}" missing at the end of a 75-line main.frag with one
		// engine line on top: every device said 0:77.
		List<SourceLocation> lines = new ArrayList<>();
		for (int line = 1; line <= 75; ++line) {
			lines.add(new SourceLocation(path("main.frag"), line, null));
		}
		SourceMap mapping = new SourceMap(lines).insertGenerated(1, 1);
		String log = "ERROR: 0:77: '' : syntax error";
		ProjectDiagnostic error = single(log, mapping);
		assertEquals(path("main.frag"), error.file());
		assertEquals(75, error.line());
		assertEquals("syntax error", error.message());
		assertEquals(log, error.raw());
	}

	@Test
	public void firstErrorIsTheFirstLocatedError() {
		ProjectDiagnostic first = DriverLog.firstError(DriverLog.parse(
				"WARNING: 0:3: 'x' : variable is unused\n" +
						"ERROR: 0:24: 'float' : Syntax error:  syntax error\n" +
						"ERROR: 1 compilation errors.  No code generated.\n",
				null));
		assertEquals(24, first.line());
		assertEquals("'float' : Syntax error:  syntax error", first.message());
		assertNull(DriverLog.firstError(DriverLog.parse(
				"INTERNAL ERROR: no main() function!\nERROR: 0:2: 'x' : y",
				null)));
	}

	@Test
	public void aLongLogIsCutAtTheBound() {
		int max = DriverLog.MAX_DIAGNOSTICS;
		List<ProjectDiagnostic> all = DriverLog.parse(
				lines("ERROR", 1, max), null);
		assertEquals(max, all.size());
		assertEquals(max, all.get(max - 1).line());
		assertEquals(all, DriverLog.parse(
				lines("ERROR", 1, 40000) + SUMMARY, null));
	}

	@Test
	public void nothingIsReadPastTheBound() {
		// A line number no int holds: reading that line would throw.
		List<ProjectDiagnostic> errors = DriverLog.parse(
				lines("ERROR", 1, DriverLog.MAX_DIAGNOSTICS) +
						"ERROR: 0:99999999999: 'x' : redefinition\n", null);
		assertEquals(DriverLog.MAX_DIAGNOSTICS, errors.size());
	}

	@Test
	public void theFirstErrorIsKeptBehindAnyNumberOfWarnings() {
		int max = DriverLog.MAX_DIAGNOSTICS;
		List<ProjectDiagnostic> diagnostics = DriverLog.parse(
				lines("WARNING", 1, 40000) + lines("ERROR", 40001, 40002) +
						SUMMARY, null);
		assertEquals(max + 1, diagnostics.size());
		assertEquals(max, diagnostics.get(max - 1).line());
		assertEquals(40001, DriverLog.firstError(diagnostics).line());
	}

	@Test
	public void theSummaryTakesNoPlaceOfTheBound() {
		int max = DriverLog.MAX_DIAGNOSTICS;
		List<ProjectDiagnostic> errors = DriverLog.parse(
				SUMMARY + lines("ERROR", 1, max), null);
		assertEquals(max, errors.size());
		assertEquals(max, errors.get(max - 1).line());
	}

	@Test
	public void aShortLogGivesTheLinesSplitGives() {
		for (String log : List.of("", "\n", "\n\n", "a", "a\n", "a\n\n\n",
				"a\n\nb", "\na\nb", "\n\na\n\nb\n\n", "a\r\nb\r\n", "\r\n",
				SUMMARY, SUMMARY + SUMMARY, "\n" + SUMMARY)) {
			List<String> expected = new ArrayList<>(
					List.of(log.split("\n")));
			String summary = SUMMARY.trim();
			if (!expected.stream().allMatch(summary::equals)) {
				expected.removeIf(summary::equals);
			}
			List<String> messages = new ArrayList<>();
			for (ProjectDiagnostic line : DriverLog.parse(log, null)) {
				messages.add(line.message());
			}
			assertEquals(log, expected, messages);
		}
	}

	// A line of severity for each line of the source from first to last.
	private static String lines(String severity, int first, int last) {
		StringBuilder log = new StringBuilder();
		for (int line = first; line <= last; ++line) {
			log.append(severity).append(": 0:").append(line)
					.append(": 'x' : redefinition\n");
		}
		return log.toString();
	}

	private static SourceMap nestedIncludeMap() {
		SourceLocation includeA = new SourceLocation(path("main.frag"), 2, null);
		SourceLocation includeB = new SourceLocation(path("lib/a.glsl"), 1,
				includeA);
		return new SourceMap(List.of(
				new SourceLocation(path("main.frag"), 1, null),
				new SourceLocation(path("lib/b.glsl"), 1, includeB),
				new SourceLocation(path("lib/b.glsl"), 2, includeB),
				new SourceLocation(path("lib/a.glsl"), 2, includeA),
				new SourceLocation(path("main.frag"), 3, null),
				new SourceLocation(path("main.frag"), 4, null),
				SourceLocation.GENERATED));
	}

	private static ProjectDiagnostic single(String log,
			SourceMap mapping) {
		List<ProjectDiagnostic> diagnostics = DriverLog.parse(log, mapping);
		assertEquals(1, diagnostics.size());
		return diagnostics.get(0);
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}

	// One missing precision line: the driver says it for every float; a
	// row tells it once, the other messages stand.
	@Test
	public void equalMessagesOfAMissingPrecisionAreToldOnce() {
		List<ProjectDiagnostic> log = DriverLog.parse(
				"ERROR: 0:8: '' : No precision specified for (float)\n" +
						"ERROR: 0:8: '' : No precision specified for (float)\n" +
						"ERROR: 0:13: '' : No precision specified for (float)\n" +
						"ERROR: 0:15: 'foo' : undeclared identifier\n" +
						"ERROR: 0:21: '' : No precision specified for (float)\n",
				null);
		assertEquals(2, log.size());
		assertEquals(8, log.get(0).line());
		assertTrue(ProjectDiagnostic.isNoPrecision(log.get(0).message()));
		assertEquals("'foo' : undeclared identifier", log.get(1).message());
	}
}
