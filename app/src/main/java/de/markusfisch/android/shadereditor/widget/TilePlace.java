package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.color.MaterialColors;

import de.markusfisch.android.shadereditor.R;

/**
 * The place of a tile's picture, a little less high than wide, so that
 * many are seen at once; a folder's has a frame, and one that is chosen
 * another around it.
 */
public class TilePlace extends FrameLayout {
	private final Paint frame = new Paint(Paint.ANTI_ALIAS_FLAG);
	private boolean chosen;

	public TilePlace(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
		// Quieter than the tick on it.
		frame.setColor(MaterialColors.layer(this, com.google.android.material
						.R.attr.colorSurface,
				androidx.appcompat.R.attr.colorPrimary, .75f));
	}

	/** Show whether it is chosen. Only drawn, so that nothing moves. */
	public void setChosen(boolean chosen) {
		if (chosen != this.chosen) {
			this.chosen = chosen;
			setWillNotDraw(!chosen);
			invalidate();
		}
	}

	@Override
	public void draw(@NonNull Canvas canvas) {
		if (!chosen) {
			super.draw(canvas);
			return;
		}
		float corner = getResources().getDimension(R.dimen.se_corner);
		float in = .75f * corner;
		canvas.drawRoundRect(0, 0, getWidth(), getHeight(), corner, corner,
				frame);
		int saved = canvas.save();
		canvas.translate(in, in);
		canvas.scale(1 - 2 * in / getWidth(), 1 - 2 * in / getHeight());
		super.draw(canvas);
		canvas.restoreToCount(saved);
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
		if (MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY) {
			super.onMeasure(widthSpec, heightSpec);
			return;
		}
		int width = MeasureSpec.getSize(widthSpec);
		super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(width * 43 / 50,
				MeasureSpec.EXACTLY));
	}
}
