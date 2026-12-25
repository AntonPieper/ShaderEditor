package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.appcompat.widget.AppCompatTextView;
import androidx.core.widget.TextViewCompat;

import com.google.android.material.color.MaterialColors;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;

/**
 * The values of one setting side by side, one tap each, the chosen one
 * filled, and at their end the way to a value of one's own, which stands
 * there while it is chosen. They share the width; where they need more, the
 * row scrolls and has the chosen one in sight.
 */
public final class StepRow extends HorizontalScrollView {
	/** What a tap does. */
	public interface OnStep {
		void onStep(int step);
	}

	private final LinearLayout cells;
	private final float dp;
	private List<String> steps = List.of();
	@Nullable
	private String own;
	private int chosen = -1;
	private OnStep onStep = step -> {
	};
	private Runnable onOther = () -> {
	};
	// Whether the chosen one is brought into sight by the next layout.
	private boolean reveals;

	public StepRow(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
		dp = getResources().getDisplayMetrics().density;
		setFillViewport(true);
		setHorizontalScrollBarEnabled(false);
		setClipToPadding(false);
		cells = new LinearLayout(context) {
			@Override
			public void onInitializeAccessibilityNodeInfo(
					AccessibilityNodeInfo info) {
				super.onInitializeAccessibilityNodeInfo(info);
				info.setCollectionInfo(AccessibilityNodeInfo.CollectionInfo
						.obtain(1, getChildCount(), false, AccessibilityNodeInfo
								.CollectionInfo.SELECTION_MODE_SINGLE));
			}
		};
		addView(cells, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.WRAP_CONTENT));
	}

	/** Take what a tap on a step, and one on the last cell, does. */
	public void setOnStep(@NonNull OnStep onStep, @NonNull Runnable onOther) {
		this.onStep = onStep;
		this.onOther = onOther;
	}

	/**
	 * Show steps with the one at chosen, or own, a value that is none of
	 * them, in the last cell.
	 */
	public void show(@NonNull List<String> steps, int chosen,
			@Nullable String own) {
		boolean other = !steps.equals(this.steps);
		if (!other && chosen == this.chosen &&
				TextUtils.equals(own, this.own) &&
				cells.getChildCount() > 0) {
			return;
		}
		this.chosen = chosen;
		this.own = own;
		if (other || cells.getChildCount() == 0) {
			this.steps = new ArrayList<>(steps);
			cells.removeAllViews();
			for (int i = 0; i <= steps.size(); ++i) {
				cells.addView(cell(i), new LinearLayout.LayoutParams(
						ViewGroup.LayoutParams.WRAP_CONTENT,
						ViewGroup.LayoutParams.WRAP_CONTENT, 1));
			}
		}
		String word = getContext().getString(R.string.number_other);
		TextView last = (TextView) cells.getChildAt(steps.size());
		String text = own == null ? word : own + "\u2026";
		if (!text.contentEquals(last.getText())) {
			last.setText(text);
		}
		last.setContentDescription(own == null ? null : own + ", " + word);
		for (int i = 0; i <= steps.size(); ++i) {
			cells.getChildAt(i).setActivated(isChosen(i));
		}
		reveals = true;
		requestLayout();
	}

	private boolean isChosen(int cell) {
		return cell == (own != null ? steps.size() : chosen);
	}

	@Override
	public void setEnabled(boolean enabled) {
		if (enabled == isEnabled()) {
			return;
		}
		super.setEnabled(enabled);
		setAlpha(enabled ? 1f : .38f);
		for (int i = 0; i < cells.getChildCount(); ++i) {
			cells.getChildAt(i).setEnabled(enabled);
		}
	}

	@NonNull
	private TextView cell(int at) {
		boolean last = at == steps.size();
		TextView cell = new AppCompatTextView(getContext()) {
			@Override
			public void onInitializeAccessibilityNodeInfo(
					AccessibilityNodeInfo info) {
				super.onInitializeAccessibilityNodeInfo(info);
				info.setClassName((last ? Button.class : RadioButton.class)
						.getName());
				info.setCheckable(!last || own != null);
				info.setChecked(isChosen(at));
				info.setCollectionItemInfo(AccessibilityNodeInfo
						.CollectionItemInfo.obtain(0, 1, at, 1, false,
								isChosen(at)));
			}
		};
		TextViewCompat.setTextAppearance(cell, attribute(
				com.google.android.material.R.attr.textAppearanceLabelLarge));
		cell.setTextColor(new ColorStateList(new int[][]{
				{android.R.attr.state_activated}, {}}, new int[]{
				MaterialColors.getColor(this, com.google.android.material.R
						.attr.colorOnSecondaryContainer),
				MaterialColors.getColor(this, last
						? androidx.appcompat.R.attr.colorPrimary
						: com.google.android.material.R.attr.colorOnSurface)}));
		cell.setFontFeatureSettings("tnum");
		cell.setGravity(Gravity.CENTER);
		cell.setSingleLine();
		// A file's name may be long; its end tells it from others.
		cell.setEllipsize(TextUtils.TruncateAt.MIDDLE);
		cell.setMaxWidth(Math.round(160 * dp));
		cell.setMinWidth(Math.round(38 * dp));
		cell.setMinHeight(Math.round(48 * dp));
		int side = Math.round(4 * dp);
		cell.setBackground(ground());
		// After the ground, which brings its own.
		cell.setPadding(side, 0, side, 0);
		cell.setForeground(AppCompatResources.getDrawable(getContext(),
				R.drawable.ripple_button_wide));
		cell.setFocusable(true);
		cell.setEnabled(isEnabled());
		if (!last) {
			cell.setText(steps.get(at));
		}
		cell.setOnClickListener(v -> {
			if (last) {
				onOther.run();
			} else {
				onStep.onStep(at);
			}
		});
		return cell;
	}

	// Filled and outlined where chosen, so that not the colour alone says it.
	@NonNull
	private InsetDrawable ground() {
		var shape = new GradientDrawable();
		shape.setCornerRadius(getResources().getDimension(R.dimen.se_corner));
		int[][] states = {{android.R.attr.state_activated}, {}};
		shape.setColor(new ColorStateList(states, new int[]{
				MaterialColors.getColor(this, com.google.android.material.R
						.attr.colorSecondaryContainer),
				MaterialColors.getColor(this, com.google.android.material.R
						.attr.colorSurfaceContainerHighest)}));
		shape.setStroke(Math.round(1.5f * dp), new ColorStateList(states,
				new int[]{MaterialColors.getColor(this,
						androidx.appcompat.R.attr.colorPrimary), 0}));
		int side = Math.round(dp);
		int gap = Math.round(6 * dp);
		return new InsetDrawable(shape, side, gap, side, gap);
	}

	private int attribute(int attr) {
		var value = new android.util.TypedValue();
		getContext().getTheme().resolveAttribute(attr, value, true);
		return value.resourceId;
	}

	@Override
	protected void onLayout(boolean changed, int left, int top, int right,
			int bottom) {
		super.onLayout(changed, left, top, right, bottom);
		if (reveals || changed) {
			reveals = false;
			View cell = cells.getChildAt(own != null ? steps.size() : chosen);
			if (cell != null) {
				Reveal.middle(this, cell);
			}
		}
	}
}
