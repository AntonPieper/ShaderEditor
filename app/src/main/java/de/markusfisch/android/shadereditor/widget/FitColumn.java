package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.R;

/**
 * The drawer's column. While a file is searched for, the path gives way
 * where the height left above the keyboard does not hold it, a row and
 * the bar with the field ({@link PathLayout#pathFits}). It is decided
 * here, in the measuring that gives the heights, from what the header
 * and the bar measure to however they show now, so the same pass lays
 * out what was decided and the decision cannot flip.
 */
public class FitColumn extends LinearLayout {
	@Nullable
	private View header;
	@Nullable
	private View bar;
	private boolean searching;

	public FitColumn(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
	}

	/**
	 * Whether a file is searched for: the path is one line, its beginning
	 * giving way, and may give way altogether.
	 */
	public void setSearching(boolean searching) {
		if (this.searching != searching) {
			this.searching = searching;
			Breadcrumbs path = findViewById(R.id.navigation_path);
			if (path != null) {
				path.setCompact(searching);
			}
			requestLayout();
		}
	}

	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		if (header == null) {
			header = findViewById(R.id.navigation_header);
			bar = findViewById(R.id.navigation_bar);
		}
		if (header != null && bar != null) {
			boolean shown = true;
			if (searching &&
					MeasureSpec.getMode(heightSpec) != MeasureSpec.UNSPECIFIED) {
				int width = MeasureSpec.makeMeasureSpec(
						MeasureSpec.getSize(widthSpec) - getPaddingLeft() -
								getPaddingRight(), MeasureSpec.EXACTLY);
				int available = MeasureSpec.getSize(heightSpec) -
						getPaddingTop() - getPaddingBottom();
				int atMost = MeasureSpec.makeMeasureSpec(available,
						MeasureSpec.AT_MOST);
				// A view that is gone measures as well.
				header.measure(width, atMost);
				bar.measure(width, atMost);
				shown = PathLayout.pathFits(available,
						header.getMeasuredHeight(),
						getResources().getDimensionPixelSize(
								R.dimen.se_row_height_two_line),
						bar.getMeasuredHeight());
			}
			int wanted = shown ? VISIBLE : GONE;
			if (header.getVisibility() != wanted) {
				header.setVisibility(wanted);
			}
		}
		super.onMeasure(widthSpec, heightSpec);
	}
}
