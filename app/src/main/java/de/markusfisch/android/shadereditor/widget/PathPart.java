package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatTextView;

/**
 * A part of the path. Where it is the first or the last line, the
 * {@link FlowLayout} makes it taller into the room of the header's
 * padding, so that this room belongs to its tap target; its text stays
 * where it is, as the extra height is padding.
 */
public class PathPart extends AppCompatTextView implements FlowLayout.Edged {
	private int above;
	private int below;

	public PathPart(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
	}

	@Override
	public void setEdges(int above, int below) {
		if (this.above != above || this.below != below) {
			this.above = above;
			this.below = below;
			// A part as tall as before is not drawn anew by itself, and
			// its text would stand where the edges were.
			invalidate();
		}
	}

	@Override
	public int getCompoundPaddingTop() {
		return super.getCompoundPaddingTop() + above;
	}

	@Override
	public int getCompoundPaddingBottom() {
		return super.getCompoundPaddingBottom() + below;
	}
}
