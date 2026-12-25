package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Build;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsAnimationCompat;
import androidx.core.view.WindowInsetsCompat;

import java.util.List;

import de.markusfisch.android.shadereditor.R;

/**
 * Grey behind Android's bars, only as far as a bar is there: none behind a
 * gesture line or a cutout. A bar at the side goes before the others in the
 * corner they share, as Android's own do. It moves as the bars do and only
 * draws: androidx's ProtectionLayout has views for this that come and go as
 * the insets are handed on, which Android 6 to 10 do between measuring and
 * layout. What they ask for then is lost, and the whole screen stands still.
 */
public final class BarsGround extends View {
	private final Paint paint = new Paint();
	private Insets there = Insets.NONE;
	private boolean below;
	// Until the bars stand, what the animation says counts.
	private boolean moving;

	public BarsGround(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
		paint.setColor(ContextCompat.getColor(context, R.color.se_bars_ground));
		ViewCompat.setOnApplyWindowInsetsListener(this, (v, insets) -> {
			if (!moving) {
				take(insets);
			}
			return insets;
		});
		// Before, the bars are there or gone at once.
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
			followBars();
		}
	}

	/** Take whether the bar at the foot has a ground as well. */
	public void setBelow(boolean below) {
		this.below = below;
		invalidate();
	}

	private void followBars() {
		ViewCompat.setWindowInsetsAnimationCallback(this,
				new WindowInsetsAnimationCompat.Callback(
						WindowInsetsAnimationCompat.Callback
								.DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
					@Override
					public void onPrepare(
							@NonNull WindowInsetsAnimationCompat animation) {
						moving |= ofBars(animation);
					}

					@NonNull
					@Override
					public WindowInsetsCompat onProgress(
							@NonNull WindowInsetsCompat insets,
							@NonNull List<WindowInsetsAnimationCompat> running) {
						if (moving) {
							take(insets);
						}
						return insets;
					}

					@Override
					public void onEnd(
							@NonNull WindowInsetsAnimationCompat animation) {
						if (!ofBars(animation)) {
							return;
						}
						moving = false;
						WindowInsetsCompat insets =
								ViewCompat.getRootWindowInsets(BarsGround.this);
						if (insets != null) {
							take(insets);
						}
					}
				});
	}

	private static boolean ofBars(
			@NonNull WindowInsetsAnimationCompat animation) {
		return (animation.getTypeMask() &
				WindowInsetsCompat.Type.systemBars()) != 0;
	}

	private void take(@NonNull WindowInsetsCompat insets) {
		Insets now = Insets.min(
				insets.getInsets(WindowInsetsCompat.Type.systemBars()),
				insets.getInsets(WindowInsetsCompat.Type.tappableElement()));
		if (!now.equals(there)) {
			there = now;
			invalidate();
		}
	}

	@Override
	protected void onDraw(@NonNull Canvas canvas) {
		int width = getWidth();
		int height = getHeight();
		int right = width - there.right;
		strip(canvas, 0, 0, there.left, height);
		strip(canvas, right, 0, width, height);
		strip(canvas, there.left, 0, right, there.top);
		if (below) {
			strip(canvas, there.left, height - there.bottom, right, height);
		}
	}

	private void strip(@NonNull Canvas canvas, int left, int top, int right,
			int bottom) {
		if (left < right && top < bottom) {
			canvas.drawRect(left, top, right, bottom, paint);
		}
	}
}
