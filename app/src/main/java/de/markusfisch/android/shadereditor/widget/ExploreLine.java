package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.R;

/**
 * The line of Explore: its name, then its pictures. The name is the
 * last thing to give way: where it does not stand whole on one line,
 * the pictures go, the last first, until it does.
 */
public class ExploreLine extends LinearLayout {
	private int wanted;

	public ExploreLine(@NonNull Context context) {
		super(context);
	}

	public ExploreLine(@NonNull Context context,
			@Nullable AttributeSet attrs) {
		super(context, attrs);
	}

	public ExploreLine(@NonNull Context context,
			@Nullable AttributeSet attrs, int defStyleAttr) {
		super(context, attrs, defStyleAttr);
	}

	/** How many of the pictures are wanted, from the first. */
	public void setPictures(int count) {
		if (wanted != count) {
			wanted = count;
			requestLayout();
		}
	}

	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		TextView name = findViewById(R.id.explore_name);
		ViewGroup pictures = findViewById(R.id.explore_pictures);
		int shown = wanted;
		show(pictures, shown);
		super.onMeasure(widthSpec, heightSpec);
		while (shown > 0 && name != null && !fits(name)) {
			show(pictures, --shown);
			super.onMeasure(widthSpec, heightSpec);
		}
	}

	private static void show(@Nullable ViewGroup pictures, int count) {
		if (pictures == null) {
			return;
		}
		for (int i = 0; i < pictures.getChildCount(); ++i) {
			pictures.getChildAt(i).setVisibility(i < count ? VISIBLE : GONE);
		}
	}

	private static boolean fits(@NonNull TextView name) {
		CharSequence text = name.getText();
		return text.length() == 0 || name.getPaint().measureText(
				text.toString()) <= name.getMeasuredWidth()
				- name.getCompoundPaddingLeft()
				- name.getCompoundPaddingRight();
	}
}
