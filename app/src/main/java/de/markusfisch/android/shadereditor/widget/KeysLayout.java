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
 * belongs there now, so a quick second tap may meet another key than the
 * first: once steady, a touch is ignored that goes down within the time of
 * a double tap after another key stood in its place. Keys that did not
 * change take every touch, however quick.
 */
public final class KeysLayout extends FittingLinearLayout {
	private record Key(@NonNull String what, @NonNull Rect place) {
	}

	private record Before(@NonNull List<Key> keys, long until) {
	}

	// More changes than come in that time. By number, as a touch may have
	// waited for a busy app: its own time is asked.
	private static final int KEPT = 16;

	private final List<Before> before = new ArrayList<>();
	private List<Key> now = List.of();
	private boolean steady;
	private boolean ignores;

	public KeysLayout(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
	}

	/** Ignore touches that were meant for another key. */
	public void setSteady() {
		steady = true;
	}

	/** Take where the keys are after the user scrolled them. */
	public void onKeysScrolled() {
		now = keys();
	}

	@Override
	protected void onLayout(boolean changed, int l, int t, int r, int b) {
		super.onLayout(changed, l, t, r, b);
		if (!steady) {
			return;
		}
		List<Key> keys = keys();
		if (!keys.equals(now)) {
			if (before.size() == KEPT) {
				before.remove(0);
			}
			before.add(new Before(now, SystemClock.uptimeMillis()));
			now = keys;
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
		}
		return ignores || super.dispatchTouchEvent(event);
	}

	private boolean isForAnother(@NonNull MotionEvent event) {
		int x = (int) event.getX(event.getActionIndex());
		int y = (int) event.getY(event.getActionIndex());
		String key = at(now, x, y);
		for (Before one : before) {
			String was = at(one.keys, x, y);
			if (key != null && was != null && !was.equals(key) &&
					event.getEventTime() - one.until <
							ViewConfiguration.getDoubleTapTimeout()) {
				return true;
			}
		}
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
