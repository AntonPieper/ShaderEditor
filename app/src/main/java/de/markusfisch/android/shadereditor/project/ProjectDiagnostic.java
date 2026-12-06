package de.markusfisch.android.shadereditor.project;

import java.util.Locale;

/**
 * A problem shown to the user. file may be null; line is from 1, 0 when
 * unknown; raw is the text it was made from.
 */
public record ProjectDiagnostic(
		Severity severity,
		String message,
		ProjectPath file,
		int line,
		String raw) {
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

	/** A compile showed that a ';' after token on line is missing. */
	public static ProjectDiagnostic missingSemicolon(ProjectPath file,
			int line, String token) {
		return new ProjectDiagnostic(Severity.WARNING,
				MISSING_SEMICOLON + token + "'", file, line);
	}

	// Read from a line of a compiler's log, which holds more than its
	// message; what the app itself refuses holds its message alone.
	public boolean fromCompiler() {
		return !raw.equals(message);
	}

	public boolean isMissingSemicolon() {
		return severity == Severity.WARNING &&
				message.startsWith(MISSING_SEMICOLON);
	}

	public static ProjectDiagnostic error(String message) {
		return new ProjectDiagnostic(Severity.ERROR, message, null, 0);
	}

	// Warnings alone leave the shader running.
	public static boolean anyError(Iterable<ProjectDiagnostic> diagnostics) {
		for (ProjectDiagnostic diagnostic : diagnostics) {
			if (diagnostic.severity() == Severity.ERROR) {
				return true;
			}
		}
		return false;
	}

	// What is open: the file shown, the file that runs, or a file it
	// reads. With nothing running, only the manifest's problems are told;
	// anything else is of an earlier build of another file.
	public boolean isAbout(ProjectPath shown, ProjectPath running,
			Reads reads) {
		return file == null || running == null || file.equals(shown) ||
				file.equals(running) || reads.reads(file);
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
		return lineNumber == null ? file.toString() : file + ":" + lineNumber;
	}

	@Override
	public String toString() {
		String location = location();
		return location.isEmpty() ? message : location + ": " + message;
	}
}
