package de.markusfisch.android.shadereditor.widget;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.opengl.CompileHint;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.SourceLocation;
import de.markusfisch.android.shadereditor.project.SourceMap;
import de.markusfisch.android.shadereditor.tree.ShaderTree;

// A ';' that a trial compile shows missing before the first error,
// where the syntax tree's first node is a MISSING ';'. Not in a line
// that is compiled twice, as of a file included twice: the trial puts
// it in one, and an edit of the file in both.
final class MissingSemicolonHint implements CompileHint {
	@Nullable
	@Override
	public ProjectDiagnostic explain(@NonNull String source,
			@NonNull SourceMap sourceMap, int firstErrorLine,
			@NonNull Trial trial) {
		int[] token = ShaderTree.read(source).missingSemicolon();
		int place = token != null ? token[1] : 0;
		int line = source.substring(0, place).split("\n", -1).length;
		SourceLocation at = sourceMap.locate(line);
		int copies = 0;
		for (SourceLocation compiled : sourceMap.lines()) {
			copies += at != null && !at.isGenerated() &&
					at.file().equals(compiled.file()) &&
					at.line() == compiled.line() ? 1 : 0;
		}
		if (token == null || line > firstErrorLine || copies != 1) {
			return null;
		}
		return trial.firstErrorLine(source.substring(0, place) + ";" +
				source.substring(place)) > firstErrorLine
				? ProjectDiagnostic.missingSemicolon(at.file(), at.line(),
						source.substring(token[0], place))
				: null;
	}
}
