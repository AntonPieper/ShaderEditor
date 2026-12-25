package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import android.opengl.GLES20;
import android.opengl.GLES30;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class ValuesTest {
	private static final List<GlUniform> MEMBERS = List.of(
			member(".alive", GLES20.GL_BOOL, 1),
			member(".at", GLES20.GL_FLOAT_VEC2, 1),
			member(".burnt[0]", GLES20.GL_FLOAT, 3),
			member(".balls[1].way", GLES20.GL_FLOAT_VEC3, 1),
			member(".room", GLES20.GL_INT, 1),
			member(".seed", GLES30.GL_UNSIGNED_INT_VEC4, 1));

	@Test
	public void everyNumberHasOnePlaceAndNoneCrosses() {
		var values = Values.of(MEMBERS, "se_value");
		assertEquals(4, values.vectors());
		assertEquals("uvec4(h.seed)", values.pack("h", 0));
		// One of three numbers leaves a gap that two do not fit into.
		assertEquals("uvec4(floatBitsToUint(h.balls[1].way), 0u)",
				values.pack("h", 1));
		assertEquals("uvec4(floatBitsToUint(h.at), uint(h.alive), " +
				"floatBitsToUint(h.burnt[0]))", values.pack("h", 2));
		assertEquals("uvec4(floatBitsToUint(h.burnt[1]), " +
				"floatBitsToUint(h.burnt[2]), uint(h.room), 0u)",
				values.pack("h", 3));
		assertEquals(List.of(
				"h.seed = w[0].xyzw;",
				"h.balls[1].way = uintBitsToFloat(w[1].xyz);",
				"h.at = uintBitsToFloat(w[2].xy);",
				"h.alive = w[2].z != 0u;",
				"h.burnt[0] = uintBitsToFloat(w[2].w);",
				"h.burnt[1] = uintBitsToFloat(w[3].x);",
				"h.burnt[2] = uintBitsToFloat(w[3].y);",
				"h.room = int(w[3].z);"), values.unpack("h", "w"));
		assertEquals("h.alive = bool(0);", values.clear("h").get(3));
		assertEquals("h.seed = uvec4(0);", values.clear("h").get(0));
	}

	// A driver lists them in any order; a state fits on another device.
	@Test
	public void theOrderOfTheDriverMeansNothing() {
		var turned = new ArrayList<>(MEMBERS);
		Collections.reverse(turned);
		assertEquals(Values.of(MEMBERS, "se_value"),
				Values.of(turned, "se_value"));
	}

	@Test
	public void aMatrixIsItsColumns() {
		var values = Values.of(List.of(member(".turn[0]",
				GLES20.GL_FLOAT_MAT3, 2)), "se_value");
		assertEquals(6, values.vectors());
		assertEquals("h.turn[1][2] = uintBitsToFloat(w[5].xyz);",
				values.unpack("h", "w").get(5));
	}

	@Test
	public void whatIsNoNumberIsNamed() {
		assertEquals("odd", assertThrows(IllegalArgumentException.class,
				() -> Values.of(List.of(member(".odd",
						GLES30.GL_FLOAT_MAT2x3, 1)), "se_value")).getMessage());
	}

	private static GlUniform member(String name, int type, int size) {
		return new GlUniform("se_value" + name, type, size, -1);
	}
}
