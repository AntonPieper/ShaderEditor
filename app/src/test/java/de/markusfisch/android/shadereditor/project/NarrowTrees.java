package de.markusfisch.android.shadereditor.project;

import java.util.List;

/** The warnings the trees of a plan tell, for tests of other packages. */
public final class NarrowTrees {
	private NarrowTrees() {
	}

	public static List<ProjectDiagnostic> warnings(RenderPlan plan) {
		return BuiltTrees.of(plan, null).warnings("%1$s %2$s", () -> true);
	}
}
