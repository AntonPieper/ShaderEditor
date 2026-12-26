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
import de.markusfisch.android.shadereditor.project.ValueProbe;

@RunWith(RobolectricTestRunner.class)
public class ValueRowTest {
	private final Context context = RuntimeEnvironment.getApplication();
	private final ValueAsk ask =
			new ValueAsk(ProjectPath.of("a.vert"), 0, 0);

	@Test
	public void ofAllVerticesAndTheChosenOne() {
		var facts = new ValueFacts(ask, ValueFacts.Status.VALUE, "bend",
				ValueProbe.FLOAT, new double[]{.00219}, new double[]{-.4689},
				new double[]{.399}, 8280, true, 7, 412);
		assertEquals(List.of("bend = 0.0022",
						"all: \u22120.4689 to 0.3990 \u00b7 8,280 with NaN or \u221e",
						"gl_VertexID 7 \u00b7 gl_InstanceID 412"),
				ValueRow.lines(context, facts, "bend"));
	}

	@Test
	public void ofOnePixel() {
		var facts = new ValueFacts(ask, ValueFacts.Status.VALUE, "uv",
				ValueProbe.FLOAT, new double[]{.5, 1}, null, null, 0, false,
				270, 600);
		assertEquals(List.of("uv = 0.5000  1", "gl_FragCoord 270 600"),
				ValueRow.lines(context, facts, "uv"));
	}

	@Test
	public void theWordUnderTheCaret() {
		assertEquals(4, ValueRow.wordStart("a = bend;", 6));
		assertEquals(4, ValueRow.wordStart("a = bend;", 8));
		assertEquals(-1, ValueRow.wordStart("a = 1.0;", 5));
		assertEquals(-1, ValueRow.wordStart("a = bend;", 3));
	}
}
