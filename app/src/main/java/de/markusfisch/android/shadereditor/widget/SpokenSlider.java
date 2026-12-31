package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.graphics.Rect;
import android.os.Build;
import android.util.AttributeSet;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;

import com.google.android.material.slider.Slider;

/** A slider that a screen reader reaches, and hears name and value of. */
public class SpokenSlider extends Slider {
	SpokenSlider(@NonNull Context context) {
		super(context);
	}

	public SpokenSlider(@NonNull Context context,
			@Nullable AttributeSet attributes) {
		super(context, attributes);
	}

	// Material says of its slider that it cannot be seen, which leaves its
	// thumb, a child of it, out of what Android 6 lists.
	@Override
	public void onInitializeAccessibilityNodeInfo(
			AccessibilityNodeInfo info) {
		super.onInitializeAccessibilityNodeInfo(info);
		info.setVisibleToUser(isShown() && getGlobalVisibleRect(new Rect()));
	}

	/**
	 * Say whole, the name, the value and more, of the slider. Before
	 * Android 11 that state is not read: there name, without the value,
	 * is the content description, after which the slider says its value
	 * itself.
	 */
	public void say(@NonNull String whole, @NonNull String name) {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
			// TalkBack reads a state before a name.
			ViewCompat.setStateDescription(this, whole);
		} else {
			setContentDescription(name);
		}
	}
}
