package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.TooltipCompat;

import com.google.android.material.button.MaterialButton;

import de.markusfisch.android.shadereditor.R;

/**
 * The head of {@link LookSheet}: the name is why one looks. Where it is not
 * whole beside Edit with its word, Edit keeps its pencil alone, and where
 * it still is not, it takes a second line.
 */
public final class LookHeadRow extends LinearLayout {
	private FileNameView name;
	private MaterialButton edit;
	// Edit as the layout has it, with its word.
	private CharSequence word;
	private int gap;
	private int start;
	private int end;

	public LookHeadRow(@NonNull Context context,
			@Nullable AttributeSet attrs) {
		super(context, attrs);
	}

	@Override
	protected void onFinishInflate() {
		super.onFinishInflate();
		name = findViewById(R.id.look_name);
		edit = findViewById(R.id.look_edit);
		word = edit.getText();
		gap = edit.getIconPadding();
		start = edit.getPaddingStart();
		end = edit.getPaddingEnd();
	}

	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		String whole = name.getName();
		if (whole != null) {
			// What the title and Edit share.
			int room = MeasureSpec.getSize(widthSpec) - getPaddingLeft() -
					getPaddingRight();
			for (int i = 0; i < getChildCount(); ++i) {
				View child = getChildAt(i);
				if (child != edit && child.getId() != R.id.look_title &&
						child.getVisibility() != GONE) {
					measureChild(child, MeasureSpec.UNSPECIFIED, heightSpec);
					MarginLayoutParams at =
							(MarginLayoutParams) child.getLayoutParams();
					room -= child.getMeasuredWidth() + at.leftMargin +
							at.rightMargin;
				}
			}
			float needs = name.getPaint().measureText(whole) +
					name.getCompoundPaddingLeft() +
					name.getCompoundPaddingRight() + 1;
			boolean worded = needs <= room - (edit.getPaint().measureText(
					word.toString()) + edit.getIconSize() + gap + start + end);
			showWord(worded);
			boolean wraps = !worded && needs > room -
					getResources().getDimensionPixelSize(
							R.dimen.se_tap_target);
			name.setMaxLines(wraps ? 2 : 1);
			name.setWraps(wraps);
		}
		super.onMeasure(widthSpec, heightSpec);
	}

	private void showWord(boolean show) {
		if (show == (edit.getText().length() > 0)) {
			return;
		}
		int tap = getResources().getDimensionPixelSize(R.dimen.se_tap_target);
		int side = Math.max(0, (tap - edit.getIconSize()) / 2);
		edit.setText(show ? word : "");
		edit.setIconPadding(show ? gap : 0);
		edit.setPaddingRelative(show ? start : side, edit.getPaddingTop(),
				show ? end : side, edit.getPaddingBottom());
		edit.setMinWidth(show ? 0 : tap);
		edit.setMinimumWidth(show ? 0 : tap);
		edit.setContentDescription(show ? null : word);
		TooltipCompat.setTooltipText(edit, show ? null : word);
	}
}
