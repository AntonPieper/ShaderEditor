package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.text.TextUtils;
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
	// What say() was told of running.
	private boolean running;
	@Nullable
	private CharSequence head;
	@Nullable
	private String said;
	@Nullable
	private String after;
	@Nullable
	private String tried;
	// The width last offered to the text, 0 before any.
	private int room;

	public RateText(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
	}

	/** Show text; running, that it is the rate of the picture just now. */
	public void say(@Nullable CharSequence text, boolean running) {
		say(text, null, null, running);
	}

	/**
	 * Show text, and after it what is shown only where both fit whole; said
	 * is what a screen reader says in place of text, null for the text
	 * itself. running, that it is the rate of the picture just now.
	 */
	public void say(@Nullable CharSequence text, @Nullable String said,
			@Nullable String after, boolean running) {
		this.running = running;
		head = text != null ? text : "";
		this.said = said;
		this.after = after;
		fit();
	}

	/**
	 * Show after the next text what is tried, null for nothing. Where both
	 * do not fit whole it stands alone: nothing else says it. Only a text
	 * that is said otherwise, as it names a file, is cut instead.
	 */
	public void setTried(@Nullable String tried) {
		this.tried = tried;
	}

	@Override
	protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
		room = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED
				? 0 : MeasureSpec.getSize(widthMeasureSpec) -
				getCompoundPaddingLeft() - getCompoundPaddingRight();
		if (head != null) {
			fit();
		}
		super.onMeasure(widthMeasureSpec, heightMeasureSpec);
	}

	private void fit() {
		String after = tried != null ? tried : this.after;
		CharSequence head = this.head;
		if (tried != null && said != null && room > 0) {
			head = TextUtils.ellipsize(head, getPaint(), room - 1 -
							getPaint().measureText(" \u00b7 " + tried),
					TextUtils.TruncateAt.END);
		}
		String both = after != null && head.length() > 0 ? head + " \u00b7 " + after : null;
		boolean fits = both != null &&
				(room == 0 || getPaint().measureText(both) <= room);
		// A rate left out changes nothing that is read.
		rate = running && (after == null || fits);
		CharSequence text = fits ? both : tried != null ? tried : head;
		if (!text.toString().contentEquals(getText())) {
			setText(text);
		}
		String spoken = said != null && (fits || tried != null) ? said + ", " + after : said;
		if (!TextUtils.equals(spoken, getContentDescription())) {
			setContentDescription(spoken);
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
