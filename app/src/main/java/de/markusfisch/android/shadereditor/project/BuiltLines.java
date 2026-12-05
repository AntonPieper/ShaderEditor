package de.markusfisch.android.shadereditor.project;

import java.util.List;

/**
 * What the trees of a build tell of its lines, which any thread may ask:
 * see {@link BuiltTrees#off} and {@link BuiltTrees#located}.
 */
public interface BuiltLines {
	List<Integer> off(ProjectPath file, int glesVersion);

	BuiltTrees.Place located(ProjectPath file, int line, int glesVersion,
			boolean semicolon);
}
