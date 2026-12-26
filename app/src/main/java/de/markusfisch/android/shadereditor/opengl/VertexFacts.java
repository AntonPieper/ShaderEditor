package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * What a look at a vertex shader can say that no picture shows. Each vertex
 * counts once, in the first of nan, behind, depth and outside that holds.
 * The vertex at index i is gl_VertexID i % vertices of gl_InstanceID
 * i / vertices.
 *
 * @param refused  the device refused the program, the memory or the capture:
 *                 nothing is shown, and all else is empty
 * @param captured how many of vertices × copies were looked at, the first
 * @param nan      with a NaN or an infinity in anything handed on
 * @param behind   with w of 0 or less
 * @param depth    cut by depth: z beyond w
 * @param outside  beside the picture: x or y beyond w
 * @param first    the index of the first of nan, behind, depth and
 *                 outside, -1 for none
 * @param onePlace all gl_Position are one
 * @param overlaps whether the net's brightness says how much lies on one
 *                 another; else this device cannot count it
 * @param hidden   outs that are declared and not shown
 * @param chosen   the vertex asked for, or null
 */
public record VertexFacts(
		@NonNull ProjectPath file,
		boolean refused,
		int vertices,
		int copies,
		int captured,
		int nan,
		int behind,
		int depth,
		int outside,
		@NonNull int[] first,
		boolean onePlace,
		boolean overlaps,
		@NonNull List<String> hidden,
		@Nullable Vertex chosen) {
	/** number is the index among all. */
	public record Vertex(int number, @NonNull List<Value> values) {
	}

	/** values in GL's order, of a matrix by columns. */
	public record Value(
			@NonNull String name,
			@NonNull String type,
			@NonNull double[] values) {
	}

	static VertexFacts refusal(@NonNull ProjectPath file) {
		return new VertexFacts(file, true, 0, 0, 0, 0, 0, 0, 0,
				new int[]{-1, -1, -1, -1}, false, false, List.of(), null);
	}
}
