package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.tree.ValueProbe;

public class ValueLookTest {
	// Records of se_bits and se_kind: two floats each, kind 0 unreached.
	private static ByteBuffer records(float[]... values) {
		var data = ByteBuffer.allocate(values.length * 20)
				.order(ByteOrder.nativeOrder());
		for (var value : values) {
			for (int k = 0; k < 4; ++k) {
				data.putInt(value != null && k < value.length
						? Float.floatToRawIntBits(value[k]) : 0);
			}
			// Reached twice.
			data.putInt(value != null ? 512 + value.length : 0);
		}
		return data;
	}

	private static ValueFacts read(int chosen, float[]... values) {
		return ValueLook.vertices(records(values), values.length,
				new HostDirective.Draw(ProjectPath.of("a.vert"), 1,
						HostDirective.Mode.TRIANGLES, 2, 2,
						HostDirective.Blend.MIX),
				chosen, new ValueAsk(ProjectPath.of("a.vert"), 0, "", "v"), "v");
	}

	@Test
	public void theRangeLeavesOutWhatIsNoNumber() {
		var facts = read(3, new float[]{1f, -2f}, new float[]{Float.NaN, 5f},
				null, new float[]{3f, 0f});
		assertEquals(ValueFacts.Status.VALUE, facts.status());
		assertEquals(ValueProbe.FLOAT, facts.kind());
		assertArrayEquals(new double[]{3, 0}, facts.value(), 0);
		assertArrayEquals(new double[]{1, -2}, facts.low(), 0);
		assertArrayEquals(new double[]{3, 5}, facts.high(), 0);
		assertEquals(1, facts.nan());
		assertEquals(1, facts.first());
		assertEquals(1, facts.second());
		assertEquals(2, facts.times());
		assertEquals(4, facts.seen());
	}

	@Test
	public void aVertexThatNeverGotThereHasNoValue() {
		var facts = read(1, new float[]{1f}, null);
		assertEquals(ValueFacts.Status.NOT_REACHED, facts.status());
		assertArrayEquals(new double[]{1}, facts.low(), 0);
		assertEquals(ValueFacts.Status.NOT_REACHED,
				read(0, null, null).status());
	}
}
