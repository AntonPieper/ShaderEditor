package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.os.Build;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.slider.Slider;

import java.util.Arrays;

/**
 * A slider whose name and value a screen reader hears, also before Android
 * 11. It is reached by its thumb; that Material calls the slider itself
 * not visible keeps it from being a second stop.
 */
public class SpokenSlider extends Slider {
	private float ringAt;
	@Nullable
	private Paint ring;
	// The colours the track shows instead of Material's, if any, and what
	// they are drawn with.
	@Nullable
	private int[] colours;
	@Nullable
	private Paint track;
	@Nullable
	private Path piece;
	private final float[] radii = new float[8];
	private float shadedFrom;
	private float shadedWidth;

	SpokenSlider(@NonNull Context context) {
		super(context);
	}

	public SpokenSlider(@NonNull Context context,
			@Nullable AttributeSet attributes) {
		super(context, attributes);
	}

	/**
	 * Say whole, the name, the value and more, of the slider. Before
	 * Android 11 that state is not read: there name, without the value,
	 * is the content description, after which the slider says its value
	 * itself.
	 */
	public void say(@NonNull String whole, @NonNull String name) {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
			// TalkBack reads a state before a name.
			ViewCompat.setStateDescription(this, whole);
		} else {
			setContentDescription(name);
		}
	}

	/** Have a ring above at, where the value is that one goes back to. */
	void setRing(float at) {
		ringAt = at;
		if (ring == null) {
			ring = new Paint(Paint.ANTI_ALIAS_FLAG);
			ring.setStyle(Paint.Style.STROKE);
			ring.setStrokeWidth(1.5f * getResources().getDisplayMetrics()
					.density);
			ring.setColor(MaterialColors.getColor(this,
					com.google.android.material.R.attr.colorOnSurface));
		}
		invalidate();
	}

	/** Have the track show colours, from its start to its end. */
	void setColours(@NonNull int... colours) {
		if (track == null) {
			track = new Paint(Paint.ANTI_ALIAS_FLAG);
			piece = new Path();
			setTrackTintList(ColorStateList.valueOf(Color.TRANSPARENT));
			setThumbTintList(ColorStateList.valueOf(MaterialColors.getColor(
					this, com.google.android.material.R.attr.colorOnSurface)));
		} else if (Arrays.equals(colours, this.colours)) {
			return;
		}
		this.colours = colours.clone();
		track.setShader(null);
		invalidate();
	}

	// On either side of the thumb, where Material's own would be.
	private void drawTrack(@NonNull Canvas canvas, @NonNull Paint track,
			@NonNull int[] colours) {
		float start = getTrackSidePadding();
		float width = getTrackWidth();
		// Made anew, not moved by a matrix: Android 6 keeps the paint's
		// shader as it was when set.
		if (track.getShader() == null || start != shadedFrom
				|| width != shadedWidth) {
			shadedFrom = start;
			shadedWidth = width;
			track.setShader(new LinearGradient(start, 0, start + width, 0,
					colours, null, Shader.TileMode.CLAMP));
		}
		float thumb = getValue() / getValueTo() * width;
		// Material measures the gap from the middle of the thumb; a held
		// thumb is half as wide and its gap that much smaller.
		float gap = getThumbTrackGapSize()
				- (isPressed() ? getThumbWidth() / 4f : 0);
		// The ends are round beyond the track, less so near the thumb.
		float end = getTrackCornerSize();
		float inside = getTrackInsideCornerSize();
		float left = thumb < end ? Math.max(thumb, inside) : end;
		float right = width - thumb < end
				? Math.max(width - thumb, inside)
				: end;
		if (thumb > 0 && thumb - gap > -end) {
			drawPiece(canvas, track, start - end, start + thumb - gap,
					left, inside);
		}
		if (thumb < width) {
			drawPiece(canvas, track, start + thumb + gap, start + width + end,
					inside, right);
		}
	}

	private void drawPiece(@NonNull Canvas canvas, @NonNull Paint track,
			float from, float to, float left, float right) {
		float half = getTrackHeight() / 2f;
		float middle = getHeight() / 2f;
		// Top left, top right, bottom right, bottom left.
		Arrays.fill(radii, 0, 2, left);
		Arrays.fill(radii, 2, 6, right);
		Arrays.fill(radii, 6, 8, left);
		piece.rewind();
		piece.addRoundRect(from, middle - half, to, middle + half, radii,
				Path.Direction.CW);
		canvas.drawPath(piece, track);
	}

	@Override
	protected void onDraw(@NonNull Canvas canvas) {
		if (track != null && colours != null) {
			drawTrack(canvas, track, colours);
		}
		super.onDraw(canvas);
		if (ring != null) {
			float density = getResources().getDisplayMetrics().density;
			canvas.drawCircle(getTrackSidePadding() + ringAt / getValueTo() *
							getTrackWidth(),
					getHeight() / 2f - getTrackHeight() / 2f - 8 * density,
					3 * density, ring);
		}
	}
}
