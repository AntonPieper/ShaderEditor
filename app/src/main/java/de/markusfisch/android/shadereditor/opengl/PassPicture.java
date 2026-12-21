package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;

import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * A small picture of a pass as the screen would show it, values cut to
 * 0..1: its longer side 96 pixels, in the pass's own proportions.
 *
 * @param location of the out variable it is of, 0 for a pass with one
 * @param argb   colour ints, the top row first, with alpha as the pass
 *               drew it; filled again by the next round of pictures, so
 *               a host copies what it keeps
 */
public record PassPicture(
		@NonNull ProjectPath file,
		int location,
		int width,
		int height,
		@NonNull int[] argb) {
}
