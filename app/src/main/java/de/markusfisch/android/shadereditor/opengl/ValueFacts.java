package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.tree.ValueProbe;

/**
 * The value of an asked name, as the shader wrote it down last.
 *
 * @param expression what was asked, as "swim.zw"; null for NONE
 * @param kind       of ValueProbe: what value, low and high are
 * @param value      its components: of the chosen vertex, or of the pixel;
 *                   null unless status is VALUE
 * @param low        the least of each component over all vertices, NaN
 *                   where none is a number; null for a pixel
 * @param high       the most, as low
 * @param nan        how many vertices have a NaN or an infinity in it
 * @param stage      whether it is a vertex shader's value
 * @param first      gl_VertexID, or gl_FragCoord's x
 * @param second     gl_InstanceID or -1 for one copy, or gl_FragCoord's y
 * @param times      how often the chosen vertex, or the pixel, got there:
 *                   value is that of the last time
 * @param seen       how many vertices low, high and nan are of
 * @param all        how many are drawn
 */
public record ValueFacts(
		@NonNull ValueAsk ask,
		@NonNull Status status,
		@Nullable String expression,
		int kind,
		@Nullable double[] value,
		@Nullable double[] low,
		@Nullable double[] high,
		int nan,
		boolean stage,
		int first,
		int second,
		int times,
		int seen,
		long all) {
	public enum Status {
		VALUE,
		// The line was not reached, or the pixel was discarded.
		NOT_REACHED,
		// Nothing of this name has a value that can be asked there.
		NONE,
		// The shader is before GLSL ES 3.
		OLD
	}

	static ValueFacts none(@NonNull ValueAsk ask) {
		return none(ask, Status.NONE);
	}

	static ValueFacts none(@NonNull ValueAsk ask, @NonNull Status status) {
		return new ValueFacts(ask, status, null, ValueProbe.FLOAT, null,
				null, null, 0, false, 0, -1, 0, 0, 0);
	}

	static double decode(int kind, int bits) {
		return switch (kind) {
			case ValueProbe.FLOAT -> Float.intBitsToFloat(bits);
			case ValueProbe.UINT -> bits & 0xffffffffL;
			default -> bits;
		};
	}
}
