package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Build;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.slider.Slider;

/**
 * A slider whose name and value a screen reader hears, also before Android
 * 11. It is reached by its thumb; that Material calls the slider itself
 * not visible keeps it from being a second stop.
 */
public class SpokenSlider extends Slider {
	private float ringAt;
	@Nullable
	private Paint ring;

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

	@Override
	protected void onDraw(@NonNull Canvas canvas) {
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
