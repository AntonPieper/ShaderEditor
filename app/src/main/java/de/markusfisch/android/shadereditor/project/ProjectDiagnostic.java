package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * A problem shown to the user. file may be null; line is from 1, 0 when
 * unknown; raw is the text it was made from.
 */
public record ProjectDiagnostic(
		Severity severity,
		String message,
		ProjectPath file,
		int line,
		String raw,
		Said said) {
	/** The error of a file that is Shadertoy's form: mainImage, no main. */
	public static final String SHADERTOY_FORM =
			Said.of(Said.Kind.SHADERTOY_FORM).english();
	private static final String NO_PRECISION =
			"No precision specified for (float)";
	/** The same in a pass that another file reads as an input. */
	public static final String SHADERTOY_PASS =
			Said.of(Said.Kind.SHADERTOY_PASS).english();
	/** The errors of a file in twigl's short form. */
	public static final List<String> TWIGL_FORMS = List.of(
			Said.of(Said.Kind.TWIGL_FORM).english(),
			Said.of(Said.Kind.TWIGL_SOUND).english());
	private static final String MISSING_SEMICOLON = "';' is missing after '";

	public enum Severity {
		ERROR,
		WARNING
	}

	public ProjectDiagnostic(
			Severity severity,
			String message,
			ProjectPath file,
			int line) {
		this(severity, message, file, line, message);
	}

	public ProjectDiagnostic(
			Severity severity,
			String message,
			ProjectPath file,
			int line,
			String raw) {
		this(severity, message, file, line, raw, Said.fixed(message));
	}

	public ProjectDiagnostic(
			Severity severity,
			Said said,
			ProjectPath file,
			int line) {
		this(severity, said.english(), file, line, said.english(), said);
	}

	/** What it says without its place: its kind, else its message as it is. */
	Said words() {
		return said != null ? said : Said.reason(message);
	}

	/** The same problem, told of another place. */
	public ProjectDiagnostic at(ProjectPath file, int line) {
		return new ProjectDiagnostic(severity, message, file, line, raw,
				said);
	}

	/** A compile showed that a ';' after token on line is missing. */
	public static ProjectDiagnostic missingSemicolon(ProjectPath file,
			int line, String token) {
		return new ProjectDiagnostic(Severity.WARNING,
				Said.of(Said.Kind.MISSING_SEMICOLON, token), file, line);
	}

	/** A compile showed that the '{' on line lacks its '}'. */
	public static ProjectDiagnostic openBrace(ProjectPath file, int line) {
		return new ProjectDiagnostic(Severity.WARNING,
				Said.of(Said.Kind.OPEN_BRACE), file, line);
	}

	public boolean isOpenBrace() {
		return said != null && said.kind() == Said.Kind.OPEN_BRACE;
	}

	/**
	 * A compile showed that these numbers on line have to be floats;
	 * columns: where each starts in the line, in characters of the
	 * compiled text.
	 */
	public static ProjectDiagnostic wholeNumbers(ProjectPath file, int line,
			Collection<String> numbers, List<Integer> columns) {
		var written = new ArrayList<>(new LinkedHashSet<>(numbers));
		String all = String.join(", ", written);
		return new ProjectDiagnostic(Severity.WARNING, Said.of(
				written.size() > 1 ? Said.Kind.WHOLE_NUMBERS
						: Said.Kind.WHOLE_NUMBER, all,
				all.replace(",", ".0,") + ".0", List.copyOf(columns)),
				file, line);
	}

	/** Where the numbers of wholeNumbers start; none for any other. */
	@SuppressWarnings("unchecked")
	public List<Integer> wholeNumberColumns() {
		return said != null && (said.kind() == Said.Kind.WHOLE_NUMBER ||
				said.kind() == Said.Kind.WHOLE_NUMBERS)
				? (List<Integer>) said.values().get(2) : List.of();
	}

	/** Whether it says of the error before it what a compile showed. */
	public boolean isHint() {
		return isMissingSemicolon() || isOpenBrace() ||
				!wholeNumberColumns().isEmpty();
	}

	// Read from a line of a compiler's log, which holds more than its
	// message; what the app itself refuses holds its message alone.
	public boolean fromCompiler() {
		return !raw.equals(message);
	}

	/** The driver's message for a float where no precision is set. */
	public static boolean isNoPrecision(String message) {
		return message.endsWith(NO_PRECISION);
	}

	public boolean isMissingSemicolon() {
		return severity == Severity.WARNING &&
				message.startsWith(MISSING_SEMICOLON);
	}

	public static ProjectDiagnostic error(String message) {
		return new ProjectDiagnostic(Severity.ERROR, message, null, 0);
	}

	// The same mistake of the same line says itself once, in the order of
	// its first report: every pass that includes a file reports its faults.
	public static List<ProjectDiagnostic> distinct(
			List<ProjectDiagnostic> diagnostics) {
		var seen = new HashSet<List<Object>>();
		var once = new ArrayList<ProjectDiagnostic>();
		for (ProjectDiagnostic diagnostic : diagnostics) {
			if (seen.add(Arrays.asList(diagnostic.severity, diagnostic.message,
					diagnostic.file, diagnostic.line))) {
				once.add(diagnostic);
			}
		}
		return once;
	}

	// Warnings alone leave the shader running.
	public static boolean anyError(Iterable<ProjectDiagnostic> diagnostics) {
		return errorCount(diagnostics) > 0;
	}

	/** How many of diagnostics are errors; warnings do not count. */
	public static int errorCount(Iterable<ProjectDiagnostic> diagnostics) {
		int errors = 0;
		for (ProjectDiagnostic diagnostic : diagnostics) {
			if (diagnostic.severity() == Severity.ERROR) {
				++errors;
			}
		}
		return errors;
	}

	// The warning a bar is made for: the first of reported that the last
	// report did not hold and that the code does not show marked. One that
	// had no bar does not get one later because something else changed.
	public static ProjectDiagnostic firstToTell(
			List<ProjectDiagnostic> reported, List<ProjectDiagnostic> known,
			Marked marked) {
		for (ProjectDiagnostic warning : reported) {
			if (!known.contains(warning) && !marked.isMarked(warning)) {
				return warning;
			}
		}
		return null;
	}

	/**
	 * Whether a warning is only marked, without a bar: in the released app
	 * many old shaders lack highp, as it writes them itself.
	 */
	public boolean isQuiet(boolean projectMode) {
		return !projectMode && said != null && said.lacksHighp();
	}

	// What is open: the file shown, the file that runs, or a file it
	// reads. With nothing running, only the manifest's problems are told;
	// anything else is of an earlier build of another file.
	public boolean isAbout(ProjectPath shown, ProjectPath running,
			Reads reads) {
		return file == null || running == null || file.equals(shown) ||
				file.equals(running) || reads.reads(file);
	}

	/** Whether the code shows a warning on its line, marked. */
	public interface Marked {
		boolean isMarked(ProjectDiagnostic warning);
	}

	/** Whether what runs is made of a file. */
	public interface Reads {
		boolean reads(ProjectPath path);
	}

	// "" when neither file nor line is known.
	public String location() {
		String lineNumber = line > 0
				? String.format(Locale.getDefault(), "%d", line)
				: null;
		if (file == null) {
			return lineNumber == null ? "" : lineNumber;
		}
		// A text of an update is called by its place in the library.
		ProjectPath named = HalfUpdate.copyOf(file) != null
				? HalfUpdate.target(file) : file;
		return lineNumber == null ? named.toString()
				: named + ":" + lineNumber;
	}

	// said is how message is worded, not what the problem is.
	@Override
	public boolean equals(Object other) {
		return other instanceof ProjectDiagnostic that &&
				severity == that.severity && line == that.line &&
				Objects.equals(message, that.message) &&
				Objects.equals(file, that.file) &&
				Objects.equals(raw, that.raw);
	}

	@Override
	public int hashCode() {
		return Objects.hash(severity, message, file, line, raw);
	}

	@Override
	public String toString() {
		String location = location();
		return location.isEmpty() ? message : location + ": " + message;
	}
}
