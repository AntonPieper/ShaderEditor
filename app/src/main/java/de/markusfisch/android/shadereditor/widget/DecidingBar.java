package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;

/**
 * The room of the bar that decides: one row where all of it fits, else
 * its line above its buttons, and these one under another where they do
 * not fit side by side. Over a keyboard the line alone is left, and
 * sideways nothing.
 */
public final class DecidingBar extends LinearLayout {
	private View line;
	private LinearLayout buttons;
	// Whether a finger is on the bar, up to what its tap does.
	private boolean held;
	private Runnable released;

	public DecidingBar(@NonNull Context context,
			@Nullable AttributeSet attrs) {
		super(context, attrs);
	}

	/** Whether nothing of it may change what it says. */
	public boolean isHeld() {
		return held;
	}

	/** released runs once no finger is on it, behind its tap. */
	public void setOnReleased(@NonNull Runnable released) {
		this.released = released;
	}

	@Override
	public boolean dispatchTouchEvent(MotionEvent event) {
		int action = event.getActionMasked();
		held |= action == MotionEvent.ACTION_DOWN;
		boolean taken = super.dispatchTouchEvent(event);
		if (action == MotionEvent.ACTION_UP ||
				action == MotionEvent.ACTION_CANCEL) {
			// A button posts its click; this comes behind it.
			post(() -> {
				held = false;
				released.run();
			});
		}
		return taken;
	}

	@Override
	protected void onFinishInflate() {
		super.onFinishInflate();
		line = findViewById(R.id.merge_bar_line);
		buttons = findViewById(R.id.merge_bar_buttons);
	}

	@Override
	protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
		boolean types = SoftKeyboard.takesRoom(this);
		var screen = getResources().getConfiguration();
		if (types && screen.screenWidthDp > screen.screenHeightDp) {
			setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), 0);
			return;
		}
		buttons.setVisibility(types ? GONE : VISIBLE);
		int room = MeasureSpec.getSize(widthMeasureSpec) - getPaddingLeft() -
				getPaddingRight();
		int sum = buttons.getPaddingLeft() + buttons.getPaddingRight();
		for (int i = 0; i < buttons.getChildCount(); ++i) {
			View button = buttons.getChildAt(i);
			if (button.getVisibility() != GONE) {
				sum += wanted(button);
			}
		}
		boolean oneRow = !types && wanted(line) + sum <= room;
		boolean beside = sum <= room;
		setOrientation(oneRow ? HORIZONTAL : VERTICAL);
		size(line, oneRow ? 0 : LayoutParams.MATCH_PARENT, oneRow ? 1 : 0);
		size(buttons, oneRow
				? LayoutParams.WRAP_CONTENT
				: LayoutParams.MATCH_PARENT, 0);
		buttons.setOrientation(beside ? HORIZONTAL : VERTICAL);
		// Side by side they share the room that is left.
		for (int i = 0; i < buttons.getChildCount(); ++i) {
			size(buttons.getChildAt(i), beside
					? LayoutParams.WRAP_CONTENT
					: LayoutParams.MATCH_PARENT, beside && !oneRow ? 1 : 0);
		}
		super.onMeasure(widthMeasureSpec, heightMeasureSpec);
	}

	private static int wanted(View view) {
		int any = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
		view.measure(any, any);
		LayoutParams params = (LayoutParams) view.getLayoutParams();
		return view.getMeasuredWidth() + params.leftMargin +
				params.rightMargin;
	}

	private static void size(View view, int width, float weight) {
		LayoutParams params = (LayoutParams) view.getLayoutParams();
		params.width = width;
		params.weight = weight;
	}
}
