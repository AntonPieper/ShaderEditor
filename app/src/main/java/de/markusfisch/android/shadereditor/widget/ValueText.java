package de.markusfisch.android.shadereditor.widget;

import androidx.annotation.NonNull;

import de.markusfisch.android.shadereditor.project.ValueProbe;

/** A component of a value as the editor writes it. */
public final class ValueText {
	private ValueText() {
	}

	@NonNull
	public static String of(int kind, double value) {
		return kind == ValueProbe.BOOL
				? value != 0 ? "true" : "false"
				: VertexPanel.number(value);
	}
}
