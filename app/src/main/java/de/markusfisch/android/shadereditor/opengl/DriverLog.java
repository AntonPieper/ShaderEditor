package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic.Severity;
import de.markusfisch.android.shadereditor.project.SourceLocation;
import de.markusfisch.android.shadereditor.project.SourceMap;

// Turns a driver's info log into diagnostics, one per line. A line whose
// location cannot be read or mapped keeps its raw text as the message.
final class DriverLog {
	// More than anyone scrolls through. A long file can fail with one
	// error per line, and tens of thousands do not fit a small heap.
	static final int MAX_DIAGNOSTICS = 200;

	// "ERROR: 0:12: 'foo' : undeclared identifier", as most Android
	// drivers write it; severity is the word in front. Only a word may
	// stand there: in Mesa's "0:5(1): preprocessor error: #error see
	// 1:6: x" the 1:6 is part of the message.
	private static final Pattern LOCATED = Pattern.compile(
			"^\\s*(?:[A-Za-z][\\w ]*:\\s*)?(\\d+):(\\d+):\\s+(.*)$");
	// "0:12(5): error: `foo' undeclared" or "0:4(1): preprocessor
	// error: #error ...", as Mesa writes it.
	private static final Pattern MESA = Pattern.compile(
			"^\\s*\\d+:(\\d+)\\(\\d+\\):\\s*(?:preprocessor\\s+)?" +
					"(error|warning):\\s*(.*)$",
			Pattern.CASE_INSENSITIVE);
	// "0(12) : error C1008: undefined variable \"foo\"", as NVIDIA's
	// documentation shows it.
	private static final Pattern NVIDIA = Pattern.compile(
			"^\\s*\\d+\\((\\d+)\\)\\s*:\\s*(error|warning)\\s*\\w*:\\s*(.*)$",
			Pattern.CASE_INSENSITIVE);
	// "ERROR: 2 compilation errors.  No code generated.", the line
	// Adreno ends every failed compile with.
	private static final Pattern SUMMARY = Pattern.compile(
			"^ERROR: \\d+ compilation errors?\\.\\s+No code generated\\.\\s*$");
	private static final Pattern WARNING = Pattern.compile(
			"^\\s*WARNING\\b",
			Pattern.CASE_INSENSITIVE);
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
			if (!withSummary && SUMMARY.matcher(line).matches()) {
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
		Severity severity = WARNING.matcher(text).find()
				? Severity.WARNING
				: Severity.ERROR;
		Matcher matcher = LOCATED.matcher(text);
		String lineText;
		if (matcher.matches()) {
			lineText = matcher.group(2);
		} else if ((matcher = MESA.matcher(text)).matches() ||
				(matcher = NVIDIA.matcher(text)).matches()) {
			lineText = matcher.group(1);
			severity = "warning".equalsIgnoreCase(matcher.group(2))
					? Severity.WARNING
					: Severity.ERROR;
		} else {
			return new ProjectDiagnostic(severity, text, null, 0);
		}
		String message = Objects.requireNonNull(matcher.group(3));
		if (message.startsWith(NO_TOKEN)) {
			message = message.substring(NO_TOKEN.length());
		}
		int line = Integer.parseInt(Objects.requireNonNull(lineText));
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
}
