package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.graphics.Rect;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * A row whose keys come and go with what is typed. It always shows what
 * belongs there now, so the second of two quick taps may meet another key
 * than the first: once steady, a touch is ignored that goes down within the
 * time of a double tap after the last one, where another key stood then, or
 * after the row was shown. What a letter of the keyboard changes takes no
 * first tap away.
 */
public final class KeysLayout extends FittingLinearLayout {
	private record Key(@NonNull String what, @NonNull Rect place) {
	}

	// What stood here as the last touch it took went down, null for a row
	// that was not there, and when the last one, taken or not, ended.
	@Nullable
	private List<Key> before = List.of();
	private long touched;
	private boolean steady;
	private boolean ignores;

	public KeysLayout(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
	}

	/** Ignore a second tap that was meant for another key. */
	public void setSteady() {
		steady = true;
	}

	/** The last touch scrolled the keys, so the next is no second tap. */
	public void onKeysScrolled() {
		before = List.of();
	}

	@Override
	protected void onVisibilityChanged(@NonNull View changed,
			int visibility) {
		super.onVisibilityChanged(changed, visibility);
		if (visibility == VISIBLE) {
			before = null;
			touched = SystemClock.uptimeMillis();
		}
	}

	@Override
	public boolean dispatchTouchEvent(MotionEvent event) {
		int action = event.getActionMasked();
		if (action == MotionEvent.ACTION_DOWN) {
			ignores = isForAnother(event);
		} else if (action == MotionEvent.ACTION_POINTER_DOWN && !ignores &&
				isForAnother(event)) {
			// No child takes this finger; the others go on.
			return true;
		} else if (action != MotionEvent.ACTION_MOVE) {
			touched = event.getEventTime();
		}
		return ignores || super.dispatchTouchEvent(event);
	}

	private boolean isForAnother(@NonNull MotionEvent event) {
		if (!steady) {
			return false;
		}
		int x = (int) event.getX(event.getActionIndex());
		int y = (int) event.getY(event.getActionIndex());
		List<Key> now = keys();
		if (event.getEventTime() - touched <
				ViewConfiguration.getDoubleTapTimeout()) {
			if (before == null) {
				return true;
			}
			String key = at(now, x, y);
			String was = at(before, x, y);
			if (key != null && was != null && !was.equals(key)) {
				return true;
			}
		}
		before = now;
		return false;
	}

	@Nullable
	private static String at(@NonNull List<Key> keys, int x, int y) {
		for (Key key : keys) {
			if (key.place.contains(x, y)) {
				return key.what;
			}
		}
		return null;
	}

	@NonNull
	private List<Key> keys() {
		List<Key> keys = new ArrayList<>();
		collect(this, new Rect(0, 0, getWidth(), getHeight()), keys);
		return keys;
	}

	private void collect(@NonNull ViewGroup group, @NonNull Rect seen,
			@NonNull List<Key> keys) {
		for (int i = 0; i < group.getChildCount(); ++i) {
			View child = group.getChildAt(i);
			Rect place = new Rect(0, 0, child.getWidth(), child.getHeight());
			offsetDescendantRectToMyCoords(child, place);
			if (child.getVisibility() != VISIBLE || !place.intersect(seen)) {
				continue;
			}
			if (child.isClickable()) {
				CharSequence says = child.getContentDescription();
				if (says == null && child instanceof TextView text) {
					says = text.getText();
				}
				keys.add(new Key(child.getId() + ":" + says, place));
			} else if (child instanceof ViewGroup inner) {
				collect(inner, place, keys);
			}
		}
	}
}
