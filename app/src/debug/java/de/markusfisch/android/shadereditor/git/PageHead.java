package de.markusfisch.android.shadereditor.git;

import android.content.Context;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.widget.ScrollView;
import android.widget.TextView;

import de.markusfisch.android.shadereditor.R;

/**
 * The words of a page's head, all of them: a long path or a commit's title
 * scrolls here instead of being cut. At the normal font size the head takes
 * two lines for each at most; larger letters may take two fifths of the screen.
 */
public final class PageHead extends ScrollView {
	public PageHead(Context context, AttributeSet attrs) {
		super(context, attrs);
	}

	@Override
	protected void onMeasure(int width, int height) {
		int most = getResources().getConfiguration().fontScale > 1
				? Math.round(TypedValue.applyDimension(
				TypedValue.COMPLEX_UNIT_DIP,
				getResources().getConfiguration().screenHeightDp * 0.4f,
				getResources().getDisplayMetrics()))
				: 2 * line(R.id.git_page_title) +
				2 * line(R.id.git_page_subtitle);
		super.onMeasure(width,
				MeasureSpec.makeMeasureSpec(most, MeasureSpec.AT_MOST));
	}

	private int line(int id) {
		return ((TextView) findViewById(id)).getLineHeight();
	}
}
