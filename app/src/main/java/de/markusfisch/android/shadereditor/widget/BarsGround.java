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

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;

/**
 * Grey behind Android's bars, only as far as a bar is there: none behind a
 * gesture line or a cutout. A bar at the side goes before the others in the
 * corner they share, as Android's own do. It moves as the bars do and only
 * draws: androidx's ProtectionLayout has views for this that come and go as
 * the insets are handed on, which Android 6 and 9 do between measuring and
 * layout. What they ask for then is lost, and the whole screen stands still.
 */
public final class BarsGround extends View {
	private final Paint paint = new Paint();
	// The animations of the bars there are. While one runs it says how far
	// the bars are, else the window does.
	private final List<WindowInsetsAnimationCompat> running =
			new ArrayList<>();
	private Insets moved = Insets.NONE;
	private boolean below;
	private Runnable onInsets = () -> {
	};

	public BarsGround(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
		paint.setColor(ContextCompat.getColor(context, R.color.se_bars_ground));
		ViewCompat.setOnApplyWindowInsetsListener(this, (v, insets) -> {
			invalidate();
			onInsets.run();
			return insets;
		});
		// Before, the bars are there or gone at once.
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
			followBars();
		}
	}

	/** Take what hears that the window has insets to hand on. */
	public void setOnInsets(@NonNull Runnable heard) {
		onInsets = heard;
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
					// The window has the insets of the end from here on, so
					// this is where the bars start. One that is cancelled
					// before it starts may not be heard of again.
					@Override
					public void onPrepare(
							@NonNull WindowInsetsAnimationCompat animation) {
						if (ofBars(animation) && running.isEmpty()) {
							moved = standing();
						}
					}

					@NonNull
					@Override
					public WindowInsetsAnimationCompat.BoundsCompat onStart(
							@NonNull WindowInsetsAnimationCompat animation,
							@NonNull WindowInsetsAnimationCompat.BoundsCompat
									bounds) {
						if (ofBars(animation)) {
							running.add(animation);
							invalidate();
						}
						return bounds;
					}

					@NonNull
					@Override
					public WindowInsetsCompat onProgress(
							@NonNull WindowInsetsCompat insets,
							@NonNull List<WindowInsetsAnimationCompat> all) {
						if (!running.isEmpty()) {
							moved = bars(insets);
							invalidate();
						}
						return insets;
					}

					@Override
					public void onEnd(
							@NonNull WindowInsetsAnimationCompat animation) {
						running.remove(animation);
						invalidate();
					}
				});
	}

	private static boolean ofBars(
			@NonNull WindowInsetsAnimationCompat animation) {
		return (animation.getTypeMask() &
				WindowInsetsCompat.Type.systemBars()) != 0;
	}

	// Of the window, not those handed on: a view before this one may keep
	// them, as the code does under a sheet while the keyboard is away.
	// Before Android 11 these miss hidden bars; FullScreen hides the ground too.
	private Insets standing() {
		WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(this);
		return insets == null ? Insets.NONE : bars(insets);
	}

	private static Insets bars(@NonNull WindowInsetsCompat insets) {
		return Insets.min(
				insets.getInsets(WindowInsetsCompat.Type.systemBars()),
				insets.getInsets(WindowInsetsCompat.Type.tappableElement()));
	}

	@Override
	protected void onDraw(@NonNull Canvas canvas) {
		Insets there = running.isEmpty() ? standing() : moved;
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
