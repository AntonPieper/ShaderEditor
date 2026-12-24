package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.widget.NestedScrollView;

import de.markusfisch.android.shadereditor.R;

/**
 * What the open sheet scrolls. Its first screen, up to Last opened, is as
 * high as it is: what stands below makes it longer and never higher. Grown,
 * it reaches up to the signs, with room above the first screen through
 * which nothing is seen or touched but the shader; what is scrolled moves
 * up through it, and its ground comes along.
 */
public class SheetScrollView extends NestedScrollView {
	private Drawable under;
	private Drawable ground;
	// What a grown one leaves free above it, less than 0 for not grown, and
	// the most its first screen may take.
	private int free = -1;
	private int most;
	private int foot;
	private boolean held;
	private Runnable letGo;

	public SheetScrollView(@NonNull Context context,
			@Nullable AttributeSet attrs) {
		super(context, attrs);
	}

	/** Take what is drawn behind it, and, null for none, behind that. */
	public void setGround(@NonNull Drawable ground, @Nullable Drawable under) {
		this.ground = ground;
		this.under = under;
		invalidate();
	}

	/** Take how much of the ground is there, 0 to 255. */
	public void setGroundAlpha(int alpha) {
		ground.setAlpha(alpha);
		invalidate();
	}

	/**
	 * Reach up to free pixels below the upper end of the window, with a
	 * first screen of at most most; free is less than 0 to end that.
	 */
	public void setGrown(int free, int most) {
		if (this.free != free || this.most != most) {
			this.free = free;
			this.most = most;
			requestLayout();
		}
	}

	/** Take what runs once no finger is on it any more. */
	public void setOnLetGo(@NonNull Runnable letGo) {
		this.letGo = letGo;
	}

	/** Return whether a finger is on it: its box must not change then. */
	public boolean isHeld() {
		return held;
	}

	/** Take how high Android's buttons stand over its lower end. */
	public void setFoot(int foot) {
		this.foot = foot;
		invalidate();
	}

	/** Return how much room there is above the first screen. */
	public int getRoom() {
		return getChildAt(0).getPaddingTop();
	}

	/** Return how much of that room what is scrolled leaves. */
	public int getRoomLeft() {
		return Math.max(0, getRoom() - getScrollY());
	}

	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		super.onMeasure(widthSpec, heightSpec);
		boolean rests = findViewById(R.id.sheet_rest).getVisibility() != GONE;
		if (MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY) {
			return;
		}
		View content = getChildAt(0);
		int first = content.getMeasuredHeight() - getRoom() +
				getPaddingTop() + getPaddingBottom() -
				findViewById(R.id.sheet_more_shaders).getMeasuredHeight();
		int room = 0;
		int height = rests ? first : getMeasuredHeight();
		if (free >= 0 && rests) {
			int whole = MeasureSpec.getSize(heightSpec) - free;
			height = Math.min(first, most);
			room = Math.max(0, whole - height);
		}
		if (room != getRoom()) {
			content.setPadding(0, room, 0, 0);
			super.onMeasure(widthSpec, heightSpec);
		}
		height += room;
		if (height < getMeasuredHeight()) {
			setMeasuredDimension(getMeasuredWidth(), height);
		}
	}

	// The ground begins where the first screen does and goes up with it. It
	// is as high as the first screen, and what is under it goes on below.
	@Override
	public void draw(@NonNull Canvas canvas) {
		drawGround(canvas);
		super.draw(canvas);
	}

	private void drawGround(@NonNull Canvas canvas) {
		int top = getScrollY() + getRoomLeft();
		int end = getScrollY() + getHeight();
		if (under != null) {
			under.setBounds(0, top, getWidth(), end);
			under.draw(canvas);
		}
		if (ground != null) {
			ground.setBounds(0, top, getWidth(),
					top + getHeight() - getRoom());
			ground.draw(canvas);
		}
	}

	// The sheet clips nothing, as the name grows out of the bar: what is
	// scrolled away must not stand over the shader, nor under the signs,
	// for which sideways the padding leaves room. The ground stays whole.
	@Override
	protected void dispatchDraw(@NonNull Canvas canvas) {
		int saved = canvas.save();
		if (getScrollY() > 0) {
			canvas.clipRect(getScrollX(), getScrollY() + getPaddingTop(),
					getScrollX() + getWidth(), getScrollY() + getHeight());
		}
		super.dispatchDraw(canvas);
		canvas.restoreToCount(saved);
		if (foot > 0) {
			// The same again over what lies under Android's buttons.
			int end = getScrollY() + getHeight();
			canvas.save();
			canvas.clipRect(0, end - foot, getWidth(), end);
			drawGround(canvas);
			canvas.restoreToCount(saved);
		}
	}

	// Above what it shows lies the shader, which gets what is meant for it.
	@Override
	public boolean dispatchTouchEvent(@NonNull MotionEvent event) {
		int action = event.getActionMasked();
		if (action == MotionEvent.ACTION_DOWN) {
			if (event.getY() < getRoomLeft()) {
				return false;
			}
			held = true;
		}
		boolean taken = super.dispatchTouchEvent(event);
		if (action == MotionEvent.ACTION_UP ||
				action == MotionEvent.ACTION_CANCEL) {
			held = false;
			if (letGo != null) {
				letGo.run();
			}
		}
		return taken;
	}

	@Override
	protected boolean dispatchHoverEvent(@NonNull MotionEvent event) {
		return (event.getActionMasked() == MotionEvent.ACTION_HOVER_EXIT ||
				event.getY() >= getRoomLeft()) &&
				super.dispatchHoverEvent(event);
	}

	// It fades where it goes under the upper end, not at the foot, where
	// the next heading looks in.
	@Override
	protected float getBottomFadingEdgeStrength() {
		return 0;
	}
}
