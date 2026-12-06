package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public record SourceMap(List<SourceLocation> lines) {
	public SourceMap {
		lines = List.copyOf(lines);
	}

	// preparedLine from 1; null outside the source.
	public SourceLocation locate(int preparedLine) {
		return preparedLine < 1 || preparedLine > lines.size()
				? null
				: lines.get(preparedLine - 1);
	}

	// afterLine from 1, 0 for the top.
	public SourceMap insertGenerated(int afterLine, int count) {
		List<SourceLocation> updated = new ArrayList<>(lines);
		updated.addAll(afterLine, Collections.nCopies(count,
				SourceLocation.GENERATED));
		return new SourceMap(updated);
	}
}
