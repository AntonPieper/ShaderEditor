package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.content.res.Configuration;
import android.util.AttributeSet;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Tiles;

/**
 * The place of a tile's picture, as high as its width asks: a shader's
 * 4 wide and 5 high, as a phone holds it, and square where large text
 * leaves two to a line; a folder's always square, with a frame.
 */
public class TilePlace extends FrameLayout {
	private final boolean square;
	private boolean folder;
	// The shorter picture of the row under the toolbar's name.
	private boolean wide;

	public TilePlace(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
		square = Tiles.perLine(getResources().getConfiguration()
				.fontScale) < 3;
	}

	public void setWide(boolean wide) {
		if (this.wide != wide) {
			this.wide = wide;
			requestLayout();
		}
	}

	public void setFolder(boolean folder) {
		this.folder = folder;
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
				: folder || square ? width : width * 5 / 4,
				MeasureSpec.EXACTLY));
	}
}
