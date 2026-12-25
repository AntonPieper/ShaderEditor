package de.markusfisch.android.shadereditor.widget;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import de.markusfisch.android.shadereditor.opengl.Touch;

/**
 * Keeps a touch from a side strip of gesture navigation back from the
 * shader while Android may still take it for Back, so that a Back stroke
 * leaves no mark. When Android gives up is as its EdgeBackGestureHandler
 * (SystemUI, navigationbar/gestural, Android 16) says: at a second finger,
 * at a move that is mostly vertical and past three quarters of the slop,
 * and for a finger that has not moved sideways past that within 250 ms or
 * the long press time, whichever is less. One that has waits a moment more
 * for Android's cancel. A lift or a cancel ends it. One touch at a time,
 * from down on.
 */
final class EdgeHold {
	// "gestures.back_timeout" and BACK_GESTURE_SLOP_MULTIPLIER, as Android
	// sets them where a maker does not.
	static final long BACK_TIMEOUT = 250;
	static final float SLOP_SHARE = .75f;
	// What the cancel of a stroke that Android took late may need.
	static final long CANCEL_GRACE = 100;

	private final List<Touch> held = new ArrayList<>();
	private boolean holding;
	private boolean sideways;
	private long sidewaysAt;
	private float slop;
	private float downX;
	private float downY;

	/**
	 * Whether x, y is in a strip left or right wide at a side of width and
	 * height, above the bottom wide where Android takes no Back.
	 */
	static boolean inStrip(float x, float y, int width, int height,
			int left, int right, int bottom) {
		return y < height - bottom &&
				(x < left || right > 0 && x >= width - right);
	}

	/**
	 * Hold the touch that begins in a strip.
	 *
	 * @param slop the slop of Android's Back, in pixels
	 */
	void down(@NonNull Touch touch, float slop) {
		held.clear();
		held.add(touch);
		holding = true;
		sideways = false;
		this.slop = slop;
		downX = touch.pointers()[0];
		downY = touch.pointers()[1];
	}

	/**
	 * Take what the held touch does next.
	 *
	 * @param age     milliseconds since it went down
	 * @param timeout after which Android takes no stroke any more
	 * @return what to hand on, in order
	 */
	@NonNull
	List<Touch> next(@NonNull Touch touch, long age, long timeout) {
		if (touch.action() == Touch.CANCEL) {
			drop();
			return Collections.emptyList();
		}
		held.add(touch);
		boolean vertical = false;
		// Which way it goes Android decides only within its time.
		if (!sideways && age <= timeout) {
			float dx = Math.abs(touch.pointers()[0] - downX);
			float dy = Math.abs(touch.pointers()[1] - downY);
			vertical = dy > dx && dy > slop;
			if (dx > dy && dx > slop) {
				sideways = true;
				sidewaysAt = age;
			}
		}
		if (vertical || touch.action() == Touch.UP || touch.count() > 1 ||
				age > until(timeout)) {
			return handOn();
		}
		return Collections.emptyList();
	}

	/** @return how old the touch held gets before it is handed on */
	long until(long timeout) {
		return sideways
				? Math.max(timeout, sidewaysAt + CANCEL_GRACE)
				: timeout;
	}

	/** Forget the touch held. */
	void drop() {
		holding = false;
		held.clear();
	}

	/** @return what to hand on once Android's time is over */
	@NonNull
	List<Touch> timeUp() {
		return holding ? handOn() : Collections.emptyList();
	}

	boolean isHolding() {
		return holding;
	}

	/** Whether the touch held last went sideways first, as Back does. */
	boolean isSideways() {
		return sideways;
	}

	@NonNull
	private List<Touch> handOn() {
		holding = false;
		List<Touch> touches = new ArrayList<>(held);
		held.clear();
		return touches;
	}
}
