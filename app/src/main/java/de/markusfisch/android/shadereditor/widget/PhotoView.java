package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatImageView;

import java.util.Objects;

/**
 * A picture as wide as there is room, or as its maxHeight allows, so that its
 * background's round corners are its own. It keeps its place while it has none.
 */
public final class PhotoView extends AppCompatImageView {
	private int maxHeight = Integer.MAX_VALUE;
	// What its sheet has left for it.
	private int room = Integer.MAX_VALUE;
	private Bitmap photo;
	private int turn;
	private RectF cut;

	public PhotoView(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
		maxHeight = getMaxHeight();
		setClipToOutline(true);
	}

	/**
	 * Show photo turned clockwise by turn degrees, and of that the part cut,
	 * 0 to 1 of it, or all where it is null.
	 */
	public void show(@Nullable Bitmap photo, int turn, @Nullable RectF cut) {
		if (photo == this.photo && turn == this.turn && Objects.equals(cut, this.cut)) {
			return;
		}
		this.photo = photo;
		this.turn = turn;
		this.cut = cut;
		Bitmap turned = photo == null ? null : turned(photo, turn);
		setImageBitmap(turned == null || cut == null ? turned
				: part(turned, cut));
	}

	/** photo turned clockwise by turn degrees. */
	@NonNull
	public static Bitmap turned(@NonNull Bitmap photo, int turn) {
		Matrix matrix = new Matrix();
		matrix.setRotate(turn);
		return turn == 0 ? photo : Bitmap.createBitmap(photo, 0, 0,
				photo.getWidth(), photo.getHeight(), matrix, false);
	}

	private static Bitmap part(Bitmap photo, RectF cut) {
		int left = (int) (cut.left * photo.getWidth());
		int top = (int) (cut.top * photo.getHeight());
		return Bitmap.createBitmap(photo, left, top,
				Math.max(1, (int) (cut.right * photo.getWidth()) - left),
				Math.max(1, (int) (cut.bottom * photo.getHeight()) - top));
	}

	// Its parents up to column would else answer from what they measured.
	void setRoom(int room, @NonNull View column) {
		if (room != this.room) {
			this.room = room;
			for (View view = this; view != column;
					view = (View) view.getParent()) {
				view.forceLayout();
			}
		}
	}

	@Override
	protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
		int width = MeasureSpec.getSize(widthMeasureSpec);
		int most = Math.min(maxHeight, room);
		Drawable picture = getDrawable();
		if (picture == null || picture.getIntrinsicHeight() < 1) {
			setMeasuredDimension(width, most);
			return;
		}
		double ratio = (double) picture.getIntrinsicWidth() /
				picture.getIntrinsicHeight();
		width = (int) Math.max(1, Math.min(width, most * ratio));
		setMeasuredDimension(width, (int) Math.max(1, width / ratio));
	}
}
