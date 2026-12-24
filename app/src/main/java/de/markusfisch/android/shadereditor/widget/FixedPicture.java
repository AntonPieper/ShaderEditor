package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatImageView;

/**
 * SPIKE. A picture whose place is as large with it as without: one that
 * comes later has nothing laid out, which would go up to the window.
 */
public class FixedPicture extends AppCompatImageView {
	private boolean fixed;

	public FixedPicture(@NonNull Context context,
			@Nullable AttributeSet attrs) {
		super(context, attrs);
	}

	/** Run change, which sets another picture and nothing else. */
	public void change(@NonNull Runnable change) {
		fixed = true;
		change.run();
		fixed = false;
	}

	@Override
	public void requestLayout() {
		if (!fixed) {
			super.requestLayout();
		}
	}
}
