package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Switch;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat;

import de.markusfisch.android.shadereditor.R;

/**
 * Whether the code is shown over the shader: lit while it is, hollow while
 * it is away or the list of all shaders lies over it. Who has it says what a
 * tap does.
 */
public final class CodeSwitch extends BarSign {
	private boolean checked = true;
	// How much of the code is there by the switch, and of the list over it.
	private float there = 1;
	private float under;

	public CodeSwitch(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
		setContentDescription(context.getText(R.string.code));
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
						context.getText(isChecked() ? R.string.hide_code
								: R.string.show_code)));
			}
		});
		super.setLit(1);
	}

	@Override
	int outline() {
		return color(com.google.android.material.R.attr.colorOutline);
	}

	/** Take whether the code is shown, as it is said. */
	public void setChecked(boolean checked) {
		boolean said = isChecked();
		this.checked = checked;
		tell(said);
	}

	/** Whether the code is what one sees. */
	public boolean isChecked() {
		return checked && under == 0;
	}

	/** Take how much of the code is there, 0 to 1, as it is seen. */
	@Override
	public void setLit(float part) {
		there = part;
		super.setLit(there * (1 - under));
	}

	/** Take how far the list of all shaders lies over it, 0 to 1. */
	public void setUnder(float under) {
		boolean said = isChecked();
		this.under = under;
		super.setLit(there * (1 - under));
		tell(said);
	}

	private void tell(boolean said) {
		if (said != isChecked()) {
			sendAccessibilityEvent(
					AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
		}
	}
}
