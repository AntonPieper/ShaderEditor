package de.markusfisch.android.shadereditor.fragment;

import static org.junit.Assert.assertEquals;

import android.content.Context;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.util.List;

import de.markusfisch.android.shadereditor.opengl.ValueAsk;
import de.markusfisch.android.shadereditor.opengl.ValueFacts;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.tree.ValueProbe;

@RunWith(RobolectricTestRunner.class)
public class ValueRowTest {
	private final Context context = RuntimeEnvironment.getApplication();
	private final ValueAsk ask =
			new ValueAsk(ProjectPath.of("a.vert"), 0, "", "bend");

	@Test
	public void ofAllVerticesAndTheChosenOne() {
		var facts = new ValueFacts(ask, ValueFacts.Status.VALUE, "bend",
				ValueProbe.FLOAT, new double[]{.00219}, new double[]{-.4689},
				new double[]{.399}, 8280, true, 7, 412, 1, 18432, 18432);
		assertEquals(List.of("bend = 0.0022",
						"gl_VertexID\u00a07\u00a0\u00b7 gl_InstanceID\u00a0412",
						"All vertices: \u22120.4689\u00a0to\u00a00.3990",
						"8,280 with NaN or \u221e"),
				ValueRow.lines(context, facts));
	}

	@Test
	public void ofOnePixel() {
		var facts = new ValueFacts(ask, ValueFacts.Status.VALUE, "uv",
				ValueProbe.FLOAT, new double[]{.5, 1}, null, null, 0, false,
				270, 600, 96, 0, 0);
		assertEquals(List.of("uv = 0.5000  1", "The last of 96 times",
						"Pixel 270, 600 from the bottom left"),
				ValueRow.lines(context, facts));
	}

	@Test
	public void theWordUnderTheCaret() {
		assertEquals(4, ValueRow.wordStart("a = bend;", 6));
		assertEquals(4, ValueRow.wordStart("a = bend;", 8));
		assertEquals(-1, ValueRow.wordStart("a = 1.0;", 5));
		assertEquals(-1, ValueRow.wordStart("a = bend;", 3));
		assertEquals(-1, ValueRow.wordStart("sin(a)", 1));
		assertEquals(-1, ValueRow.wordStart("float a", 1));
	}
}
