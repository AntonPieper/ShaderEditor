package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;

import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.List;

/**
 * What can be done with the shaders chosen: two large buttons over the
 * smaller ones, the last of which, that deletes, stands apart. Where that
 * is too high all are in one line, and where the words are too large for
 * it two by two. No word is ever cut. One that does nothing now is dimmed and
 * says why, to a tap and to a screen reader.
 */
public final class ChoosingFoot extends ViewGroup {
	private enum Way {LINE, LARGE, PAIRS}

	// How many are large.
	private static final int LARGE = 2;
	// The words under an icon, in parts of the others': as they are meant,
	// and as small as they can be to stand in one line.
	private static final float SMALL = .86f;
	private static final float LEAST = .78f;

	private final List<List<MaterialButton>> rows = new ArrayList<>();
	private final int gap;
	private final int apart;
	private final boolean low;
	private float textSize;
	private float smaller;
	private Way way;
	private Consumer<CharSequence> tell;
	// The dimmed one under the finger, or null.
	@Nullable
	private View asked;

	public ChoosingFoot(@NonNull Context context,
			@Nullable AttributeSet attrs) {
		super(context, attrs);
		gap = dp(8);
		apart = dp(20);
		var window = getResources().getConfiguration();
		low = window.screenWidthDp > window.screenHeightDp;
	}

	@Override
	protected void onFinishInflate() {
		super.onFinishInflate();
		textSize = button(0).getTextSize();
	}

	/** Takes what is told why the dimmed one that is tapped does nothing. */
	public void setTell(@NonNull Consumer<CharSequence> tell) {
		this.tell = tell;
	}

	/** Take why the button at a place does nothing now, or null. */
	public void setWhy(int at, @Nullable String why) {
		MaterialButton button = button(at);
		button.setEnabled(why == null);
		button.setAlpha(why == null ? 1 : .38f);
		button.setTag(why);
		// "Disabled" is added by who reads it out.
		button.setContentDescription(why == null ? null
				: button.getText() + ". " + why);
	}

	// A disabled button takes the finger and does nothing with it.
	@Override
	public boolean onInterceptTouchEvent(@NonNull MotionEvent event) {
		if (event.getActionMasked() != MotionEvent.ACTION_DOWN) {
			return false;
		}
		asked = null;
		for (View button : shown()) {
			if (!button.isEnabled() && event.getX() >= button.getLeft() &&
					event.getX() < button.getRight() &&
					event.getY() >= button.getTop() &&
					event.getY() < button.getBottom()) {
				asked = button;
			}
		}
		return asked != null;
	}

	@Override
	public boolean performClick() {
		if (asked != null && tell != null) {
			tell.accept((CharSequence) asked.getTag());
		}
		asked = null;
		return super.performClick();
	}

	private MaterialButton button(int at) {
		return (MaterialButton) getChildAt(at);
	}

	@NonNull
	private List<MaterialButton> shown() {
		List<MaterialButton> shown = new ArrayList<>();
		for (int i = 0; i < getChildCount(); ++i) {
			if (button(i).getVisibility() != GONE) {
				shown.add(button(i));
			}
		}
		return shown;
	}

	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		int width = MeasureSpec.getSize(widthSpec);
		int within = width - getPaddingLeft() - getPaddingRight();
		List<MaterialButton> shown = shown();
		float small = SMALL;
		float before = smaller;
		Way fits = low && fitUnder(shown, within, small) ? Way.LINE : null;
		for (; fits == null && small >= LEAST; small -= .02f) {
			fits = fitUnder(shown.subList(LARGE, shown.size()), within, small)
					&& fitBeside(shown.subList(0, LARGE), within)
					? Way.LARGE : null;
			smaller = small;
		}
		fits = fits != null ? fits : Way.PAIRS;
		if (fits != way || way == Way.LARGE && smaller != before) {
			way = fits;
			for (int i = 0; i < getChildCount(); ++i) {
				boolean under = way == Way.LINE ||
						way == Way.LARGE && i >= LARGE;
				style(button(i), under);
				button(i).setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize *
						(!under ? 1 : way == Way.LINE ? SMALL : smaller));
			}
		}
		rows.clear();
		if (way == Way.LINE) {
			rows.add(shown);
		} else if (way == Way.LARGE) {
			rows.add(shown.subList(0, LARGE));
			rows.add(shown.subList(LARGE, shown.size()));
		} else {
			for (int i = 0; i < shown.size(); i += 2) {
				rows.add(shown.subList(i, Math.min(i + 2, shown.size())));
			}
			// The longest word says how large all of them can be.
			float needs = 1;
			for (MaterialButton button : shown) {
				button.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize);
				needs = Math.max(needs, word(button) /
						((within - gap) / 2f - beside(button)));
			}
			for (MaterialButton button : shown) {
				button.setTextSize(TypedValue.COMPLEX_UNIT_PX,
						textSize / needs);
			}
		}
		// Material puts the icon in its place only once a button was laid out,
		// too late for its word: those not there are laid out as well, so
		// that they are right when they come.
		for (int i = 0; i < getChildCount(); ++i) {
			if (button(i).getVisibility() == GONE) {
				measureChild(button(i), widthSpec, heightSpec);
			}
		}
		int height = getPaddingTop() + getPaddingBottom();
		for (int r = 0; r < rows.size(); ++r) {
			int least = dp((way == Way.LINE || way == Way.LARGE && r > 0
					? 62 : 52) - (low ? 8 : 0));
			height += (r > 0 ? gap : 0) + measureRow(rows.get(r), within,
					least);
		}
		setMeasuredDimension(width, height);
	}

	// All as high as the highest.
	private int measureRow(@NonNull List<MaterialButton> row, int within,
			int least) {
		int each = MeasureSpec.makeMeasureSpec(each(row, within),
				MeasureSpec.EXACTLY);
		int height = least;
		for (View button : row) {
			button.measure(each, MeasureSpec.makeMeasureSpec(0,
					MeasureSpec.UNSPECIFIED));
			height = Math.max(height, button.getMeasuredHeight());
		}
		for (View button : row) {
			button.measure(each, MeasureSpec.makeMeasureSpec(height,
					MeasureSpec.EXACTLY));
		}
		return height;
	}

	private int each(@NonNull List<MaterialButton> row, int within) {
		int gaps = 0;
		for (int i = 1; i < row.size(); ++i) {
			gaps += gap(row, i);
		}
		return (within - gaps) / Math.max(1, row.size());
	}

	// Before the button at i of row. What deletes is not hit by mistake.
	private int gap(@NonNull List<MaterialButton> row, int i) {
		return row.size() > 2 && i == row.size() - 1 ? apart : gap;
	}

	private static void style(@NonNull MaterialButton button,
			boolean under) {
		float density = button.getResources().getDisplayMetrics().density;
		int side = Math.round((under ? 2 : 12) * density);
		int above = Math.round(6 * density);
		button.setIconGravity(under ? MaterialButton.ICON_GRAVITY_TOP
				: MaterialButton.ICON_GRAVITY_TEXT_START);
		button.setIconPadding(Math.round((under ? 4 : 8) * density));
		button.setPadding(side, above, side, above);
	}

	private boolean fitUnder(@NonNull List<MaterialButton> row, int within,
			float small) {
		int room = each(row, within) - dp(4);
		for (MaterialButton button : row) {
			if (word(button) * small > room ||
					words(button) * small > 2 * room) {
				return false;
			}
		}
		return true;
	}

	private boolean fitBeside(@NonNull List<MaterialButton> row, int within) {
		for (MaterialButton button : row) {
			if (words(button) > each(row, within) - beside(button)) {
				return false;
			}
		}
		return true;
	}

	// What an icon beside the word takes with the paddings.
	private int beside(@NonNull MaterialButton button) {
		return button.getIconSize() + dp(8 + 2 * 12);
	}

	private float words(@NonNull MaterialButton button) {
		return measure(button, button.getText().toString());
	}

	private float word(@NonNull MaterialButton button) {
		float longest = 0;
		for (String word : button.getText().toString().split(" ")) {
			longest = Math.max(longest, measure(button, word));
		}
		return longest;
	}

	// In the size it is meant to have, whichever it has now.
	private float measure(@NonNull MaterialButton button,
			@NonNull String text) {
		return (float) Math.ceil(button.getPaint().measureText(text) *
				textSize / button.getTextSize()) + 1;
	}

	@Override
	protected void onLayout(boolean changed, int l, int t, int r, int b) {
		int top = getPaddingTop();
		boolean mirrored = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
		for (List<MaterialButton> row : rows) {
			int at = getPaddingLeft();
			for (int i = 0; i < row.size(); ++i) {
				View button = row.get(i);
				int width = button.getMeasuredWidth();
				at += i > 0 ? gap(row, i) : 0;
				int left = mirrored ? r - l - at - width : at;
				button.layout(left, top, left + width,
						top + button.getMeasuredHeight());
				at += width;
			}
			top += row.get(0).getMeasuredHeight() + gap;
		}
		for (int i = 0; i < getChildCount(); ++i) {
			View button = getChildAt(i);
			if (button.getVisibility() == GONE) {
				button.layout(0, 0, button.getMeasuredWidth(),
						button.getMeasuredHeight());
			}
		}
	}

	private int dp(int value) {
		return Math.round(value * getResources().getDisplayMetrics().density);
	}
}
