package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Switch;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat;

/**
 * A sign of the bar that is a switch for a screen reader: named, on or off,
 * and with what a tap does. Who has it says what that is.
 */
abstract class BarSwitch extends BarSign {
	BarSwitch(@NonNull Context context, @Nullable AttributeSet attrs,
			@StringRes int name, @StringRes int turnsOn,
			@StringRes int turnsOff) {
		super(context, attrs);
		setContentDescription(context.getText(name));
		ViewCompat.setAccessibilityDelegate(this,
				new AccessibilityDelegateCompat() {
			@Override
			public void onInitializeAccessibilityNodeInfo(@NonNull View host,
					@NonNull AccessibilityNodeInfoCompat info) {
				super.onInitializeAccessibilityNodeInfo(host, info);
				info.setClassName(Switch.class.getName());
				info.setCheckable(true);
				info.setChecked(isChecked());
				info.addAction(new AccessibilityActionCompat(
						AccessibilityNodeInfoCompat.ACTION_CLICK,
						context.getText(isChecked() ? turnsOff : turnsOn)));
			}
		});
	}

	public abstract boolean isChecked();

	/** Have a screen reader hear a change from said. */
	void tell(boolean said) {
		if (said != isChecked()) {
			sendAccessibilityEvent(
					AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
		}
	}
}
