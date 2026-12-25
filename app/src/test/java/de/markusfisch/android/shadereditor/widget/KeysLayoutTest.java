package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;

import android.app.Activity;
import android.os.Looper;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

// A row of two keys: the left one stays, the right one changes. Android's
// time of a double tap is 300 ms.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class KeysLayoutTest {
	private static final int[] LEFT = {100, 50};
	private static final int[] RIGHT = {300, 50};
	private static final int SECOND =
			1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT;

	private final Button[] keys = new Button[2];
	private final int[] taps = new int[2];
	private KeysLayout row;
	private long time;

	@Before
	public void show() {
		Activity activity = Robolectric.setupActivity(Activity.class);
		row = new KeysLayout(activity, null);
		for (int i = 0; i < 2; ++i) {
			int key = i;
			keys[i] = new Button(activity);
			keys[i].setText("key " + i);
			keys[i].setOnClickListener(v -> ++taps[key]);
			row.addView(keys[i], new LinearLayout.LayoutParams(200, 100));
		}
		activity.setContentView(row);
		row.setSteady();
		layout();
		time = SystemClock.uptimeMillis() + 1000;
	}

	@Test
	public void theSecondOfTwoQuickTapsMeetsNoOtherKey() {
		tap(0, RIGHT);
		change();
		tap(299, RIGHT);
		assertEquals(1, taps[1]);
		// Nor does the third, however long after the change.
		tap(299, RIGHT);
		assertEquals(1, taps[1]);
		tap(301, RIGHT);
		assertEquals(2, taps[1]);
	}

	@Test
	public void aKeyThatStaysTakesEveryTap() {
		for (int i = 0; i < 5; ++i) {
			tap(1, LEFT);
			change();
		}
		assertEquals(5, taps[0]);
	}

	@Test
	public void theFirstTapIsTakenHoweverSoonAfterAChange() {
		change();
		tap(0, RIGHT);
		assertEquals(1, taps[1]);
	}

	@Test
	public void theSecondFingerMeetsNoOtherKeyEither() {
		touch(0, MotionEvent.ACTION_DOWN, LEFT);
		secondFinger(10);
		assertEquals(1, taps[1]);
		change();
		secondFinger(299);
		assertEquals(1, taps[1]);
		secondFinger(301);
		assertEquals(2, taps[1]);
		touch(10, MotionEvent.ACTION_UP, LEFT);
		assertEquals(1, taps[0]);
	}

	// The tap that brought the row back was on what stood in its place.
	@Test
	public void aRowShownAgainTakesNoSecondTap() {
		row.setVisibility(View.GONE);
		row.setVisibility(View.VISIBLE);
		time = SystemClock.uptimeMillis();
		tap(299, LEFT);
		tap(299, LEFT);
		assertEquals(0, taps[0]);
		tap(301, LEFT);
		assertEquals(1, taps[0]);
	}

	@Test
	public void aTouchAfterTheKeysWereScrolledIsTaken() {
		tap(0, RIGHT);
		change();
		row.onKeysScrolled();
		tap(10, RIGHT);
		assertEquals(2, taps[1]);
	}

	private void change() {
		keys[1].setText(keys[1].getText() + "+");
		layout();
	}

	private void layout() {
		row.measure(View.MeasureSpec.makeMeasureSpec(400,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(100,
						View.MeasureSpec.EXACTLY));
		row.layout(0, 0, 400, 100);
	}

	// Goes down after ms since the last touch went up.
	private void tap(int after, int[] at) {
		touch(after, MotionEvent.ACTION_DOWN, at);
		touch(120, MotionEvent.ACTION_UP, at);
	}

	private void secondFinger(int after) {
		touch(after, MotionEvent.ACTION_POINTER_DOWN | SECOND, LEFT, RIGHT);
		touch(120, MotionEvent.ACTION_POINTER_UP | SECOND, LEFT, RIGHT);
	}

	private void touch(int after, int action, int[]... fingers) {
		time += after;
		var ids = new MotionEvent.PointerProperties[fingers.length];
		var places = new MotionEvent.PointerCoords[fingers.length];
		for (int i = 0; i < fingers.length; ++i) {
			ids[i] = new MotionEvent.PointerProperties();
			ids[i].id = i;
			places[i] = new MotionEvent.PointerCoords();
			places[i].x = fingers[i][0];
			places[i].y = fingers[i][1];
		}
		MotionEvent event = MotionEvent.obtain(time, time, action,
				fingers.length, ids, places, 0, 0, 1, 1, 0, 0,
				InputDevice.SOURCE_TOUCHSCREEN, 0);
		row.dispatchTouchEvent(event);
		event.recycle();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}
}
