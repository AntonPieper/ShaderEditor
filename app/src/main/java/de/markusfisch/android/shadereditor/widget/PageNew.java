package de.markusfisch.android.shadereditor.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityManager;

import androidx.annotation.NonNull;

import de.markusfisch.android.shadereditor.view.Motion;

/**
 * Where "New" stands over the lower end of the page's list. It gives way
 * while one scrolls down, so that it hides no shader one looks at, and comes
 * back with the way up and at either end. It stays for keys and for touch
 * exploration, which would not find it again.
 */
final class PageNew {
	private static final long MOVES_MILLIS = 150;

	private final View button;
	private final int margin;
	private final ValueAnimator moving = new ValueAnimator();
	private boolean away;
	// How far it is gone, how much of it the page shows, and where its
	// lower edge is.
	private float gone;
	private float there;
	private int floor;

	PageNew(@NonNull View button) {
		this.button = button;
		margin = Math.round(16 * button.getResources().getDisplayMetrics()
				.density);
		// Who takes the keys, or a screen reader, now has not scrolled yet.
		button.addOnAttachStateChangeListener(
				new View.OnAttachStateChangeListener() {
			private final ViewTreeObserver.OnTouchModeChangeListener keys =
					touches -> stay(!touches);
			private final AccessibilityManager
					.TouchExplorationStateChangeListener reader =
					PageNew.this::stay;

			@Override
			public void onViewAttachedToWindow(@NonNull View view) {
				view.getViewTreeObserver().addOnTouchModeChangeListener(keys);
				manager().addTouchExplorationStateChangeListener(reader);
			}

			@Override
			public void onViewDetachedFromWindow(@NonNull View view) {
				view.getViewTreeObserver().removeOnTouchModeChangeListener(
						keys);
				manager().removeTouchExplorationStateChangeListener(reader);
			}
		});
		moving.setDuration(MOVES_MILLIS);
		moving.addUpdateListener(at -> {
			gone = (float) at.getAnimatedValue();
			lay();
		});
	}

	void measure(int width) {
		button.measure(View.MeasureSpec.makeMeasureSpec(width - 2 * margin,
				View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(
				0, View.MeasureSpec.UNSPECIFIED));
	}

	/** Lay it out on floor, from where place() moves it. */
	void layout(int right, int floor) {
		int end = right - margin;
		int bottom = floor - margin;
		button.layout(end - button.getMeasuredWidth(),
				bottom - button.getMeasuredHeight(), end, bottom);
	}

	/** How much of the list's end it needs, so that nothing stays under. */
	int height() {
		return button.getVisibility() == View.GONE ? 0
				: button.getMeasuredHeight() + 2 * margin;
	}

	/** Take how much of it is there, 0 to 1, and what it stands on. */
	void place(float there, int floor) {
		this.there = there;
		this.floor = floor;
		lay();
	}

	private void lay() {
		// It fades where it stands: a message stands on it, seen or not.
		button.setTranslationY(floor - margin - button.getBottom());
		float seen = there * (1 - gone);
		button.setAlpha(seen);
		int shown = seen > 0 ? View.VISIBLE : View.INVISIBLE;
		// Gone it is where nothing can be made.
		if (button.getVisibility() != View.GONE &&
				button.getVisibility() != shown) {
			button.setVisibility(shown);
		}
	}

	/** Take that somebody scrolled down, or up or to an end. */
	void setAway(boolean away) {
		boolean goes = away && button.isInTouchMode() && !isExplored();
		if (goes == this.away) {
			return;
		}
		this.away = goes;
		moving.cancel();
		float to = goes ? 1 : 0;
		if (Motion.animates(button)) {
			moving.setFloatValues(gone, to);
			moving.start();
		} else {
			gone = to;
			lay();
		}
	}

	private void stay(boolean stays) {
		if (stays) {
			setAway(false);
		}
	}

	private boolean isExplored() {
		return manager().isTouchExplorationEnabled();
	}

	@NonNull
	private AccessibilityManager manager() {
		return (AccessibilityManager) button.getContext().getSystemService(
				Context.ACCESSIBILITY_SERVICE);
	}
}
