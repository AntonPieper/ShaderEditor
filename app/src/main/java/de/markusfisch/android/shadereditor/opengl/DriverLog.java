package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic.Severity;
import de.markusfisch.android.shadereditor.project.SourceLocation;
import de.markusfisch.android.shadereditor.project.SourceMap;
import de.markusfisch.android.shadereditor.project.Word;

// Turns a driver's info log into diagnostics, one per line. A line whose
// location cannot be read or mapped keeps its raw text as the message.
final class DriverLog {
	// More than anyone scrolls through. A long file can fail with one
	// error per line, and tens of thousands do not fit a small heap.
	static final int MAX_DIAGNOSTICS = 200;

	// "ERROR: 2 compilation errors.  No code generated.", the line
	// Adreno ends every failed compile with.
	private static final String SUMMARY = "No code generated.";
	// What stands for the token of a message that is about none.
	private static final String NO_TOKEN = "'' : ";

	private DriverLog() {
	}

	// The first error of a parsed log if it has a line, else null.
	@Nullable
	static ProjectDiagnostic firstError(
			@NonNull List<ProjectDiagnostic> diagnostics) {
		for (ProjectDiagnostic diagnostic : diagnostics) {
			if (diagnostic.severity() == Severity.ERROR) {
				return diagnostic.line() > 0 ? diagnostic : null;
			}
		}
		return null;
	}

	@NonNull
	static List<ProjectDiagnostic> parse(
			@NonNull String infoLog,
			@Nullable SourceMap sourceMap) {
		List<ProjectDiagnostic> diagnostics = parse(infoLog, sourceMap, false);
		// A log that is only the summary still says the build failed.
		return diagnostics.isEmpty()
				? parse(infoLog, sourceMap, true)
				: diagnostics;
	}

	// The first MAX_DIAGNOSTICS, and the first error if only warnings are
	// among them. Takes the lines String.split() would give, one by one.
	@NonNull
	private static List<ProjectDiagnostic> parse(
			@NonNull String infoLog,
			@Nullable SourceMap sourceMap,
			boolean withSummary) {
		List<ProjectDiagnostic> diagnostics = new ArrayList<>();
		int last = infoLog.length() - 1;
		while (last >= 0 && infoLog.charAt(last) == '\n') {
			--last;
		}
		boolean failed = false;
		// One missing precision line makes the driver say so for every
		// float: told once, as that one line is the cause of all.
		boolean precisionTold = false;
		int start = 0;
		while ((start <= last || (infoLog.isEmpty() && start == 0)) &&
				(!failed || diagnostics.size() < MAX_DIAGNOSTICS)) {
			int end = infoLog.indexOf('\n', start);
			String line = infoLog.substring(start,
					end < 0 ? infoLog.length() : end);
			start += line.length() + 1;
			if (!withSummary && line.startsWith("ERROR: ") &&
					line.stripTrailing().endsWith(SUMMARY)) {
				continue;
			}
			ProjectDiagnostic diagnostic = parseLine(line, sourceMap);
			if (ProjectDiagnostic.isNoPrecision(diagnostic.message())) {
				if (precisionTold) {
					continue;
				}
				precisionTold = true;
			}
			failed |= diagnostic.severity() == Severity.ERROR;
			if (failed || diagnostics.size() < MAX_DIAGNOSTICS) {
				diagnostics.add(diagnostic);
			}
		}
		return diagnostics;
	}

	@NonNull
	private static ProjectDiagnostic parseLine(
			@NonNull String text,
			@Nullable SourceMap sourceMap) {
		Located located = new Located(text);
		String message = located.message();
		Severity severity = located.severity;
		if (message == null) {
			return new ProjectDiagnostic(severity, text, null, 0);
		}
		if (message.startsWith(NO_TOKEN)) {
			message = message.substring(NO_TOKEN.length());
		}
		int line = located.line;
		if (sourceMap == null) {
			return new ProjectDiagnostic(severity, message, null,
					Math.max(line, 0), text);
		}
		SourceLocation location = sourceMap.locate(line);
		// A "}" missing at the end is reported on the line after the
		// last newline, one past the text: it belongs to the last line.
		if (location == null && line == sourceMap.lines().size() + 1) {
			location = sourceMap.locate(line - 1);
		}
		if (location == null || location.isGenerated()) {
			return new ProjectDiagnostic(severity, text, null, 0);
		}
		return new ProjectDiagnostic(severity, message, location.file(),
				location.line(), text);
	}

	// A line of a log, read from its front, in one of three forms:
	// "ERROR: 0:12: 'foo' : undeclared identifier", as most Android
	// drivers write it; severity is the word in front. Only a word may
	// stand there: in Mesa's "0:5(1): preprocessor error: #error see
	// 1:6: x" the 1:6 is part of the message.
	// "0:12(5): error: `foo' undeclared" or "0:4(1): preprocessor
	// error: #error ...", as Mesa writes it.
	// "0(12) : error C1008: undefined variable \"foo\"", as NVIDIA's
	// documentation shows it.
	private static final class Located {
		private final String text;
		private int at;
		private Severity severity = Severity.ERROR;
		private int line = -1;

		private Located(@NonNull String text) {
			this.text = text;
		}

		// What it says behind its place, or null when it names none.
		@Nullable
		private String message() {
			boolean front = level();
			if (!front) {
				at = Word.skipSpace(text, 0);
				front = Word.end(text, at) > at &&
						!Word.isDigit(text.charAt(at));
			}
			while (front && Word.end(text, at) > at) {
				at = Word.skipSpace(text, Word.end(text, at));
			}
			if ((front && !sign(':')) || number() < 0) {
				return null;
			}
			if (sign(':')) {
				line = number();
				if (line < 0) {
					return null;
				}
				if (sign(':')) {
					return Word.skipSpace(text, at) > at ? rest() : null;
				}
			}
			if (front || !sign('(')) {
				return null;
			}
			int inside = number();
			line = line < 0 ? inside : line;
			if (inside < 0 || !sign(')') || !sign(':')) {
				return null;
			}
			word("preprocessor");
			if (!level()) {
				return null;
			}
			// NVIDIA's number of the message.
			at = Word.end(text, at);
			return sign(':') ? rest() : null;
		}

		@NonNull
		private String rest() {
			return text.substring(Word.skipSpace(text, at));
		}

		// Each of these takes what is next, and the space before it.

		private boolean level() {
			boolean warning = word("warning");
			severity = warning ? Severity.WARNING : Severity.ERROR;
			return warning || word("error");
		}

		private boolean word(@NonNull String word) {
			int from = Word.skipSpace(text, at);
			int end = Word.end(text, from);
			if (!word.equalsIgnoreCase(text.substring(from, end))) {
				return false;
			}
			at = Word.skipSpace(text, end);
			return true;
		}

		private boolean sign(char sign) {
			int next = Word.skipSpace(text, at);
			if (next == text.length() || text.charAt(next) != sign) {
				return false;
			}
			at = next + 1;
			return true;
		}

		// Or -1, also for one that does not fit: it names no place.
		private int number() {
			int from = Word.skipSpace(text, at);
			at = from;
			while (at < text.length() && Word.isDigit(text.charAt(at))) {
				++at;
			}
			try {
				return Integer.parseInt(text.substring(from, at));
			} catch (NumberFormatException e) {
				return -1;
			}
		}
	}
}
