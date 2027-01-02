package de.markusfisch.android.shadereditor.widget;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.opengl.CompileHint;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.SourceLocation;
import de.markusfisch.android.shadereditor.project.SourceMap;
import de.markusfisch.android.shadereditor.syntax.WholeNumbers;
import de.markusfisch.android.shadereditor.tree.ShaderTree;

// What the syntax tree finds wrong at the first error and one trial compile
// of the cured text shows to be: a ';' that is missing before it, where the
// tree's first node is a MISSING ';', a '{' that is never closed, or whole numbers that stand where
// floats belong. Not in a line that is compiled twice, as of a file included
// twice: the trial cures it in one place, and an edit of the file in both.
final class ErrorHint implements CompileHint {
	@Nullable
	@Override
	public ProjectDiagnostic explain(@NonNull String source,
			@NonNull SourceMap sourceMap, int firstErrorLine,
			@NonNull Trial trial) {
		ShaderTree tree = ShaderTree.read(source);
		int[] token = tree.missingSemicolon();
		if (token != null && lineOf(source, token[1]) <= firstErrorLine) {
			SourceLocation at = place(sourceMap, lineOf(source, token[1]));
			return at != null && trial.firstErrorLine(
					source.substring(0, token[1]) + ";" +
							source.substring(token[1])) > firstErrorLine
					? ProjectDiagnostic.missingSemicolon(at.file(), at.line(),
							source.substring(token[0], token[1]))
					: null;
		}
		int[] brace = tree.openBrace();
		// What the driver refuses before the '}' belongs is something else.
		if (brace != null && lineOf(source, brace[1]) <= firstErrorLine) {
			SourceLocation at = place(sourceMap, lineOf(source, brace[0]));
			return at != null && trial.firstErrorLine(
					source.substring(0, brace[1]) + "}" +
							source.substring(brace[1])) > firstErrorLine
					? ProjectDiagnostic.openBrace(at.file(), at.line())
					: null;
		}
		return wholeNumbers(tree, source, sourceMap, firstErrorLine, trial);
	}

	@Nullable
	private static ProjectDiagnostic wholeNumbers(@NonNull ShaderTree tree,
			@NonNull String source, @NonNull SourceMap sourceMap,
			int firstErrorLine, @NonNull Trial trial) {
		int from = 0;
		for (int line = 1; line < firstErrorLine; ++line) {
			from = source.indexOf('\n', from) + 1;
			if (from == 0) {
				return null;
			}
		}
		int to = source.indexOf('\n', from);
		Map<Integer, String> numbers = WholeNumbers.of(tree, source, from,
				to < 0 ? source.length() : to);
		if (numbers.isEmpty() || firstErrorLine < 1) {
			return null;
		}
		List<Integer> columns = new ArrayList<>();
		StringBuilder cured = new StringBuilder();
		int done = 0;
		int line = 0;
		for (Map.Entry<Integer, String> number : numbers.entrySet()) {
			int start = number.getKey();
			int on = lineOf(source, start);
			if (line > 0 && on != line) {
				return null;
			}
			line = on;
			columns.add(start - source.lastIndexOf('\n', start) - 1);
			int end = start + number.getValue().length();
			cured.append(source, done, end).append(".0");
			done = end;
		}
		SourceLocation at = place(sourceMap, line);
		return at != null && trial.firstErrorLine(
				cured.append(source, done, source.length()).toString()) >
				firstErrorLine
				? ProjectDiagnostic.wholeNumbers(at.file(), at.line(),
						numbers.values(), columns)
				: null;
	}

	private static int lineOf(@NonNull String source, int offset) {
		int line = 1;
		for (int i = 0; i < offset; ++i) {
			line += source.charAt(i) == '\n' ? 1 : 0;
		}
		return line;
	}

	// Where line is written, or null if no file has it or it is compiled
	// more than once.
	@Nullable
	private static SourceLocation place(@NonNull SourceMap sourceMap,
			int line) {
		SourceLocation at = sourceMap.locate(line);
		if (at == null || at.isGenerated()) {
			return null;
		}
		int copies = 0;
		for (SourceLocation compiled : sourceMap.lines()) {
			copies += at.file().equals(compiled.file()) &&
					at.line() == compiled.line() ? 1 : 0;
		}
		return copies == 1 ? at : null;
	}
}
