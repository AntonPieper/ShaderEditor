package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.RenderPlan;

// The textures that passes of a frame draw into in turn: one is free again
// once the last pass that reads it has drawn. It is all decided as the
// targets are made, in the order they are drawn; the targets own them, and
// go together.
final class TurnTextures {
	record Kind(@NonNull RenderPlan.Size size,
			@NonNull HostDirective.Format format, int levels,
			boolean mipmaps) {
	}

	private record Loan(@NonNull Kind kind, @NonNull GlTexture2D texture,
			int until) {
	}

	private final List<Loan> loans = new ArrayList<>();
	private int at;
	@Nullable
	private int[] until;

	// Before the target of the pass at is made, whose locations are read
	// last by those of until.
	void next(int at, @Nullable int[] until) {
		this.at = at;
		this.until = until;
	}

	// For what is drawn at location, or -1 for what only the pass itself
	// reads. Null when none of this kind is free.
	@Nullable
	GlTexture2D take(@NonNull Kind kind, int location) {
		for (int i = 0; i < loans.size(); ++i) {
			var loan = loans.get(i);
			if (loan.until < at && loan.kind.equals(kind)) {
				loans.set(i, new Loan(kind, loan.texture,
						last(location)));
				return loan.texture;
			}
		}
		return null;
	}

	void add(@NonNull Kind kind, int location,
			@NonNull GlTexture2D texture) {
		loans.add(new Loan(kind, texture, last(location)));
	}

	private int last(int location) {
		return location < 0 || until == null ? at : until[location];
	}
}
