package de.markusfisch.android.shadereditor;

import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;

import org.robolectric.Shadows;

// What a screen reader would be told of a view's text.
public final class RateEvents extends View.AccessibilityDelegate {
	public int count;

	public static RateEvents of(View view) {
		var manager = view.getContext()
				.getSystemService(AccessibilityManager.class);
		Shadows.shadowOf(manager).setEnabled(true);
		Shadows.shadowOf(manager).setTouchExplorationEnabled(true);
		var events = new RateEvents();
		view.setAccessibilityDelegate(events);
		return events;
	}

	// Whether view would tell of a change of its text now. Put to it by
	// hand: changes of several views at once reach a reader as one of
	// their parent, so those of one view cannot be counted on.
	public boolean told(View view) {
		var event = AccessibilityEvent.obtain(
				AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
		event.setContentChangeTypes(
				AccessibilityEvent.CONTENT_CHANGE_TYPE_TEXT);
		int before = count;
		view.sendAccessibilityEventUnchecked(event);
		return count > before;
	}

	@Override
	public void sendAccessibilityEventUnchecked(View host,
			AccessibilityEvent event) {
		if (event.getEventType() ==
				AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
			++count;
		}
		super.sendAccessibilityEventUnchecked(host, event);
	}
}
