package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewParent;
import android.view.accessibility.AccessibilityEvent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatTextView;

/**
 * A line that at times shows the frame rate, which changes about every
 * second. A screen reader speaks each change of what its focus is on, so
 * while it is on this line, or on what the line is read with, a new rate is
 * not told: the rate is read as the focus comes. Any other text is.
 */
public final class RateText extends AppCompatTextView {
	private boolean rate;

	public RateText(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
	}

	/** Show text; running, that it is the rate of the picture just now. */
	public void say(@Nullable CharSequence text, boolean running) {
		rate = running;
		if (!(text != null ? text : "").toString()
				.contentEquals(getText())) {
			setText(text);
		}
	}

	@Override
	public void sendAccessibilityEventUnchecked(AccessibilityEvent event) {
		// A change of a whole subtree is not spoken, and tells the reader
		// to look again.
		if (!rate || event.getEventType() !=
				AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
				(event.getContentChangeTypes() & AccessibilityEvent
						.CONTENT_CHANGE_TYPE_SUBTREE) != 0 || !isRead()) {
			super.sendAccessibilityEventUnchecked(event);
		}
	}

	// Whether the screen reader's focus is on this line or around it.
	private boolean isRead() {
		if (isAccessibilityFocused()) {
			return true;
		}
		for (ViewParent at = getParent(); at instanceof View view;
				at = at.getParent()) {
			if (view.isAccessibilityFocused()) {
				return true;
			}
		}
		return false;
	}
}
