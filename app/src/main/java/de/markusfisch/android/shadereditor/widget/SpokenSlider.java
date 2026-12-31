package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.os.Build;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;

import com.google.android.material.slider.Slider;

/**
 * A slider whose name and value a screen reader hears, also before Android
 * 11. It is reached by its thumb; that Material calls the slider itself
 * not visible keeps it from being a second stop.
 */
public class SpokenSlider extends Slider {
	SpokenSlider(@NonNull Context context) {
		super(context);
	}

	public SpokenSlider(@NonNull Context context,
			@Nullable AttributeSet attributes) {
		super(context, attributes);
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
