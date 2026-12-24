package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.content.res.Configuration;
import android.util.AttributeSet;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.R;

/**
 * The place of a tile's picture, a little less high than wide, so that
 * many are seen at once; a folder's has a frame.
 */
public class TilePlace extends FrameLayout {
	// The shorter picture of the row under the toolbar's name.
	private boolean wide;

	public TilePlace(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
	}

	public void setWide(boolean wide) {
		if (this.wide != wide) {
			this.wide = wide;
			requestLayout();
		}
	}

	public void setFolder(boolean folder) {
		int frame = folder
				? getResources().getDimensionPixelSize(R.dimen.tile_frame)
				: 0;
		setBackgroundResource(folder ? R.drawable.tile_frame : 0);
		setPadding(frame, frame, frame, frame);
		requestLayout();
	}

	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		int width = MeasureSpec.getSize(widthSpec);
		super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(
				wide ? getResources().getDimensionPixelSize(
						getResources().getConfiguration().orientation ==
								Configuration.ORIENTATION_LANDSCAPE
								? R.dimen.step_picture_landscape
								: R.dimen.step_picture)
				: width * 43 / 50,
				MeasureSpec.EXACTLY));
	}
}
