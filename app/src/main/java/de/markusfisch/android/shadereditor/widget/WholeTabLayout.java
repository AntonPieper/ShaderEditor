package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.text.Layout;
import android.util.AttributeSet;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.tabs.TabLayout;

/** Tabs that fill the width, and scroll where a name would not be whole. */
public final class WholeTabLayout extends TabLayout {
	public WholeTabLayout(@NonNull Context context,
			@Nullable AttributeSet attrs) {
		super(context, attrs);
	}

	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		super.onMeasure(widthSpec, heightSpec);
		if (getTabMode() == MODE_FIXED && cutsAName()) {
			setTabMode(MODE_SCROLLABLE);
			super.onMeasure(widthSpec, heightSpec);
		}
	}

	private boolean cutsAName() {
		for (int i = 0; i < getTabCount(); ++i) {
			Tab tab = getTabAt(i);
			ViewGroup view = tab == null ? null : tab.view;
			for (int j = 0; view != null && j < view.getChildCount(); ++j) {
				if (view.getChildAt(j) instanceof TextView name) {
					Layout layout = name.getLayout();
					if (layout != null && (layout.getLineCount() > 1 ||
							layout.getEllipsisCount(0) > 0)) {
						return true;
					}
				}
			}
		}
		return false;
	}
}
