package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.view.MotionEvent;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import de.markusfisch.android.shadereditor.opengl.Touch;

// Android reports a finger that lifts beside others one last time; the
// shader must not count it any more. Finger n is at (n, 100 + n), size
// 200 + n.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class ShaderViewTouchTest {
	@Test
	public void aLiftedFingerIsGoneWhicheverItIs() {
		assertFingers(lift(0, 3), 1, 2);
		assertFingers(lift(1, 3), 0, 2);
		assertFingers(lift(2, 3), 0, 1);
		// The one that left is told beside them.
		assertArrayEquals(new float[]{1, 101, 201}, lift(1, 3).lifted(), 0f);
	}

	@Test
	public void aFingerBeyondTheTenTakesTheFreePlace() {
		assertFingers(lift(0, 11), 1, 2, 3, 4, 5, 6, 7, 8, 9, 10);
		assertFingers(lift(10, 11), 0, 1, 2, 3, 4, 5, 6, 7, 8, 9);
	}

	@Test
	public void everyOtherEventKeepsAllFingers() {
		assertFingers(touch(MotionEvent.ACTION_POINTER_DOWN, 1, 2), 0, 1);
		assertFingers(touch(MotionEvent.ACTION_MOVE, 0, 2), 0, 1);
		assertFingers(touch(MotionEvent.ACTION_UP, 0, 1), 0);
		assertFingers(touch(MotionEvent.ACTION_CANCEL, 0, 2), 0, 1);
	}

	@Test
	@Config(sdk = 35)
	public void aRejectedPalmDidNotLift() {
		assertNull(touch(MotionEvent.ACTION_POINTER_UP, 1, 2,
				MotionEvent.FLAG_CANCELED).lifted());
	}

	private static Touch lift(int finger, int fingers) {
		return touch(MotionEvent.ACTION_POINTER_UP, finger, fingers);
	}

	private static Touch touch(int action, int index, int fingers) {
		return touch(action, index, fingers, 0);
	}

	private static Touch touch(int action, int index, int fingers,
			int flags) {
		var properties = new MotionEvent.PointerProperties[fingers];
		var coords = new MotionEvent.PointerCoords[fingers];
		for (int i = 0; i < fingers; ++i) {
			properties[i] = new MotionEvent.PointerProperties();
			properties[i].id = i;
			coords[i] = new MotionEvent.PointerCoords();
			coords[i].x = i;
			coords[i].y = 100 + i;
			coords[i].touchMajor = 200 + i;
		}
		var event = MotionEvent.obtain(0, 0,
				action | index << MotionEvent.ACTION_POINTER_INDEX_SHIFT,
				fingers, properties, coords, 0, 0, 1f, 1f, 0, 0, 0, flags);
		var touch = ShaderView.touch(event);
		assertEquals(event.getActionMasked(), touch.action());
		event.recycle();
		return touch;
	}

	private static void assertFingers(Touch touch, int... fingers) {
		var expected = new float[fingers.length * 3];
		for (int i = 0; i < fingers.length; ++i) {
			expected[i * 3] = fingers[i];
			expected[i * 3 + 1] = 100 + fingers[i];
			expected[i * 3 + 2] = 200 + fingers[i];
		}
		assertEquals(fingers.length, touch.count());
		assertArrayEquals(expected, touch.pointers(), 0f);
	}
}
