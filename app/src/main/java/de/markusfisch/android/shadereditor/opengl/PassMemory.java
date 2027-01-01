package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;

import java.util.Map;

import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * The bytes the textures of the running shader take.
 *
 * @param files by the file of a pass, or of an image read
 * @param sum   of all while nobody looks at the passes: textures that
 *              passes draw into in turn count once, so files may add up to
 *              more
 */
public record PassMemory(@NonNull Map<ProjectPath, Long> files, long sum) {
	public static final PassMemory NONE = new PassMemory(Map.of(), 0);

	public PassMemory {
		files = Map.copyOf(files);
	}

	// Of a texture with at most so many mip levels, which end at one texel.
	static long bytes(int width, int height, int levels, int texel) {
		long sum = 0;
		for (int l = 0; l < levels && Math.max(width, height) >> l > 0; ++l) {
			sum += (long) Math.max(1, width >> l) * Math.max(1, height >> l) *
					texel;
		}
		return sum;
	}
}
