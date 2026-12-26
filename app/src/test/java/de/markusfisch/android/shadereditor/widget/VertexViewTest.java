package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Rect;
import android.os.Looper;
import android.os.SystemClock;
import android.view.ContextThemeWrapper;
import android.view.MotionEvent;
import android.view.View;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.time.Duration;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.VertexFacts;

// Where the mesh lies in a view of 400 by 800, its upper half free.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class VertexViewTest {
	private final float[] at = new float[3];
	private VertexView view;

	@Before
	public void setUp() {
		view = new VertexView(new ContextThemeWrapper(
				RuntimeEnvironment.getApplication(),
				R.style.Theme_ShaderEditor), new VertexView.Target() {
			@Override
			public void setLookView(float scale, float x, float y) {
				at[0] = scale;
				at[1] = x;
				at[2] = y;
			}

			@Override
			public void pickVertex(float x, float y, float radiusX,
					float radiusY) {
			}

			@Override
			public void canFit(boolean can) {
			}
		});
		view.measure(View.MeasureSpec.makeMeasureSpec(400,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(
				800, View.MeasureSpec.EXACTLY));
		view.layout(0, 0, 400, 800);
		view.setFree(new Rect(0, 0, 400, 400));
	}

	@Test
	public void aTriangleOverThePictureIsSeenWhole() {
		choose(1, -1, -1, 3, -1, -1, 3);

		assertSeen(-1, -1);
		assertSeen(3, -1);
		assertSeen(-1, 3);
	}

	// One vertex is almost at the camera, so its x over w is huge.
	@Test
	public void theChosenOneIsSeenThoughItsCopyFitsNowhere() {
		choose(0, 5, 5, 1e30f, 0, 0, 1);
		assertSeen(5, 5);

		choose(0, -5, 5, 3e38f, 0, -3e38f, 1);
		assertSeen(-5, 5);
	}

	@Test
	public void aFingerThatRestedDragsAllTheSame() {
		float before = at[1];
		long now = SystemClock.uptimeMillis();
		touch(now, MotionEvent.ACTION_DOWN, 100);
		Shadows.shadowOf(Looper.getMainLooper()).idleFor(
				Duration.ofSeconds(2));
		touch(now, MotionEvent.ACTION_MOVE, 200);
		touch(now, MotionEvent.ACTION_MOVE, 300);

		assertTrue(at[1] > before);
	}

	private void touch(long down, int action, float x) {
		view.dispatchTouchEvent(MotionEvent.obtain(down,
				SystemClock.uptimeMillis(), action, x, 100, 0));
	}

	private int number;

	// The vertex at index of a copy of x and y each.
	private void choose(int index, float... copy) {
		view.setChosen(new VertexFacts.Vertex(++number, List.of(
				new VertexFacts.Value("gl_Position", "vec4", new double[]{
						copy[2 * index], copy[2 * index + 1], 0, 1})), copy));
	}

	private void assertSeen(float x, float y) {
		float px = (x * at[0] + at[1] + 1) / 2 * 400;
		float py = (1 - (y * at[0] + at[2])) / 2 * 800;
		assertEquals("x " + px, 200, px, 200);
		assertEquals("y " + py, 200, py, 200);
	}
}
