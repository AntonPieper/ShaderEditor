package de.markusfisch.android.shadereditor;

import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;

import org.robolectric.Shadows;

import java.util.ArrayList;
import java.util.List;

// What a screen reader is told of a view: what was replaced in its text, as
// "removed>added", where its selection went, and what is announced.
public final class TextEvents extends View.AccessibilityDelegate {
	public final List<String> changes = new ArrayList<>();
	public final List<String> announced = new ArrayList<>();
	// What TalkBack reads of moves: the text of a selection event between the
	// index of the one before and its own. It takes no index from an event
	// without text or item count.
	public String passed = "";
	private int last;

	public static TextEvents of(View view) {
		Shadows.shadowOf(view.getContext().getSystemService(
				AccessibilityManager.class)).setEnabled(true);
		TextEvents events = new TextEvents();
		((View) view.getParent()).setAccessibilityDelegate(events);
		return events;
	}

	private void passed(String text, AccessibilityEvent event) {
		if (text.isEmpty() || event.getItemCount() <= 0) {
			return;
		}
		int to = event.getToIndex();
		if (Math.max(last, to) <= text.length()) {
			passed += text.substring(Math.min(last, to), Math.max(last, to));
		}
		last = to;
	}

	@Override
	public boolean onRequestSendAccessibilityEvent(ViewGroup host, View child,
			AccessibilityEvent event) {
		int from = event.getFromIndex();
		String text = String.join("", event.getText());
		switch (event.getEventType()) {
			case AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> changes.add(
					event.getBeforeText().toString().substring(from,
							from + event.getRemovedCount()) + ">" +
							text.substring(from, from + event.getAddedCount()));
			case AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED ->
					passed(text, event);
			case AccessibilityEvent.TYPE_ANNOUNCEMENT -> announced.add(text);
			default -> {
			}
		}
		return super.onRequestSendAccessibilityEvent(host, child, event);
	}
}
