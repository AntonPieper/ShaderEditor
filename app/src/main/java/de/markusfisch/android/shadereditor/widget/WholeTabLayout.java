package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.text.Layout;
import android.util.AttributeSet;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.tabs.TabLayout;

/**
 * Tabs that fill the width, and scroll where a name would not be whole.
 * Where they scroll, the first that does not fit is cut through its name,
 * so that it is seen that there are more.
 */
public final class WholeTabLayout extends TabLayout {
	// In dp, what a tab may be widened by to cut the next one.
	private static final int MOST_WIDER = 96;

	// The least width of a tab as Material sets it; -1 until measured.
	private int least = -1;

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
		if (getTabMode() == MODE_FIXED) {
			return;
		}
		// From the widths as Material measures them.
		if (setLeastWidths(null, 0)) {
			super.onMeasure(widthSpec, heightSpec);
		}
		int[] widths = new int[getTabCount()];
		int wider = widerToCutOne(widths);
		if (wider > 0 && setLeastWidths(widths, wider)) {
			super.onMeasure(widthSpec, heightSpec);
		}
	}

	// Each tab's least width is widths' and wider more, or what Material
	// set where widths is null. Returns whether that changed one.
	private boolean setLeastWidths(int[] widths, int wider) {
		boolean changed = false;
		for (int i = 0; i < getTabCount(); ++i) {
			View tab = getTabAt(i).view;
			if (least < 0) {
				least = tab.getMinimumWidth();
			}
			int width = widths == null ? least : widths[i] + wider;
			if (tab.getMinimumWidth() != width) {
				tab.setMinimumWidth(width);
				changed = true;
			}
		}
		return changed;
	}

	// Fills widths with the tabs' and returns what wider says of them.
	private int widerToCutOne(int[] widths) {
		float[] names = new float[widths.length];
		for (int i = 0; i < widths.length; ++i) {
			widths[i] = getTabAt(i).view.getMeasuredWidth();
			Layout name = nameOf(getTabAt(i));
			names[i] = name == null ? 0 : name.getLineWidth(0);
		}
		return wider(widths, names, getMeasuredWidth() - getPaddingLeft() -
				getPaddingRight(), Math.round(MOST_WIDER *
				getResources().getDisplayMetrics().density));
	}

	/**
	 * How much wider each tab has to be so that the first one past width
	 * shows between a quarter and three quarters of its name; 0 when they
	 * all fit, or when up to most does not do it.
	 */
	static int wider(int[] widths, float[] names, int width, int most) {
		int all = 0;
		for (int tab : widths) {
			all += tab;
		}
		for (int more = 0; all > width && more <= most; ++more) {
			int left = 0;
			for (int i = 0; i < widths.length; ++i) {
				int tab = widths[i] + more;
				if (left + tab > width) {
					float seen = width - left - (tab - names[i]) / 2;
					if (seen >= names[i] / 4 && seen <= names[i] * 3 / 4) {
						return more;
					}
					break;
				}
				left += tab;
			}
		}
		return 0;
	}

	private static Layout nameOf(Tab tab) {
		for (int i = 0; i < tab.view.getChildCount(); ++i) {
			if (tab.view.getChildAt(i) instanceof TextView name) {
				return name.getLayout();
			}
		}
		return null;
	}

	private boolean cutsAName() {
		for (int i = 0; i < getTabCount(); ++i) {
			Tab tab = getTabAt(i);
			Layout layout = tab == null ? null : nameOf(tab);
			if (layout != null && (layout.getLineCount() > 1 ||
					layout.getEllipsisCount(0) > 0)) {
				return true;
			}
		}
		return false;
	}
}
