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
	public int selections;

	public static TextEvents of(View view) {
		Shadows.shadowOf(view.getContext().getSystemService(
				AccessibilityManager.class)).setEnabled(true);
		TextEvents events = new TextEvents();
		((View) view.getParent()).setAccessibilityDelegate(events);
		return events;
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
					++selections;
			case AccessibilityEvent.TYPE_ANNOUNCEMENT -> announced.add(text);
			default -> {
			}
		}
		return super.onRequestSendAccessibilityEvent(host, child, event);
	}
}
