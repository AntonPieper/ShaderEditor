package de.markusfisch.android.shadereditor.widget;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.MotionEvent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Supplier;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;

/**
 * Required to get touches through DrawerLayout
 */
public class TouchThruDrawerLayout extends DrawerLayout {
	private Supplier<Boolean> touchThru = () -> false;
	private boolean keepsTouchesWhileOpen = false;

	public TouchThruDrawerLayout(Context context) {
		super(context);
	}

	public TouchThruDrawerLayout(Context context, AttributeSet attr) {
		super(context, attr);
	}

	/** Take what says, at every touch, whether it goes through. */
	public void setTouchThru(@NonNull Supplier<Boolean> touchThru) {
		this.touchThru = touchThru;
	}

	/**
	 * Whether an open drawer and its scrim take touches even while
	 * touches go through otherwise.
	 */
	public void setKeepsTouchesWhileOpen(boolean keepsTouchesWhileOpen) {
		this.keepsTouchesWhileOpen = keepsTouchesWhileOpen;
	}

	@Override
	public boolean onInterceptTouchEvent(MotionEvent event) {
		return !passesTouches() && super.onInterceptTouchEvent(event);
	}

	// Click is handled in super class.
	@SuppressLint("ClickableViewAccessibility")
	@Override
	public boolean onTouchEvent(MotionEvent event) {
		return !passesTouches() && super.onTouchEvent(event);
	}

	// Where a finger comes down while a button has the focus of the keys,
	// Android gives it to this layout, and that to its first child: the
	// content, which an open drawer hides.
	@Override
	protected boolean onRequestFocusInDescendants(int direction,
			@Nullable Rect previouslyFocusedRect) {
		return isInTouchMode() && isDrawerVisible(GravityCompat.START) &&
				getChildAt(getChildCount() - 1).requestFocus(direction,
						previouslyFocusedRect) ||
				super.onRequestFocusInDescendants(direction,
						previouslyFocusedRect);
	}

	private boolean passesTouches() {
		return touchThru.get() && !(keepsTouchesWhileOpen &&
				isDrawerVisible(GravityCompat.START));
	}
}
