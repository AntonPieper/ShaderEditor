package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.AttrRes;
import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import com.google.android.material.color.MaterialColors;

import de.markusfisch.android.shadereditor.R;

/**
 * A place the bar leads to: its sign with its word, lit while one is there.
 * The sign is the layout's android:src, the word its android:text: without
 * one, as at the keyboard, the sign stands alone.
 */
public class BarSign extends LinearLayout {
	// Sorted, as Android asks for it.
	private static final int[] SET = {android.R.attr.src,
			android.R.attr.text};

	private final GradientDrawable tile = new GradientDrawable();
	private final ImageView sign;
	private final int stroke;
	private final int lit;
	private final int onLit;
	private final int onBar;
	private float part = -1;

	public BarSign(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
		setOrientation(VERTICAL);
		setGravity(Gravity.CENTER);
		setFocusable(true);
		float dp = getResources().getDisplayMetrics().density;
		stroke = Math.round(1.5f * dp);
		lit = color(com.google.android.material.R.attr.colorPrimaryContainer);
		onLit = color(com.google.android.material.R.attr
				.colorOnPrimaryContainer);
		onBar = color(com.google.android.material.R.attr.colorOnSurface);
		TypedValue touched = new TypedValue();
		context.getTheme().resolveAttribute(androidx.appcompat.R.attr
				.selectableItemBackgroundBorderless, touched, true);
		setBackgroundResource(touched.resourceId);
		TypedArray set = context.obtainStyledAttributes(attrs, SET);
		Drawable picture = set.getDrawable(0);
		CharSequence text = set.getText(1);
		set.recycle();
		boolean words = text != null;
		tile.setCornerRadius((words ? 10 : 9) * dp);
		sign = new ImageView(context);
		sign.setImageDrawable(picture);
		sign.setScaleType(ImageView.ScaleType.CENTER);
		sign.setBackground(tile);
		addView(sign, words ? new LayoutParams(
				getResources().getDimensionPixelSize(R.dimen.code_tile_width),
				getResources().getDimensionPixelSize(
						R.dimen.code_tile_height))
				: new LayoutParams(Math.round(36 * dp), Math.round(36 * dp)));
		if (words) {
			setContentDescription(text);
			addWord(context, text, dp);
		}
		setLit(0);
	}

	private void addWord(@NonNull Context context,
			@NonNull CharSequence text, float dp) {
		TextView word = new TextView(context);
		word.setText(text);
		word.setTextSize(TypedValue.COMPLEX_UNIT_PX,
				wordSize(getResources()));
		word.setTextColor(color(com.google.android.material.R.attr
				.colorOnSurfaceVariant));
		word.setMaxLines(1);
		word.setIncludeFontPadding(false);
		var under = new LayoutParams(LayoutParams.WRAP_CONTENT,
				LayoutParams.WRAP_CONTENT);
		under.topMargin = Math.round(3 * dp);
		addView(word, under);
	}

	/**
	 * Return the size of a word under a sign of the bar, in pixels: it grows
	 * with the font only so far, as the name needs the width.
	 */
	public static float wordSize(@NonNull Resources resources) {
		DisplayMetrics metrics = resources.getDisplayMetrics();
		return Math.min(TypedValue.applyDimension(
				TypedValue.COMPLEX_UNIT_SP, 11, metrics),
				11 * 1.3f * metrics.density);
	}

	/** What the tile has around it while it is not lit, 0 for nothing. */
	@ColorInt
	int outline() {
		return Color.TRANSPARENT;
	}

	/** Take how far one is there, 0 to 1, as it is seen. */
	public void setLit(float part) {
		if (part == this.part) {
			return;
		}
		this.part = part;
		tile.setColor(fade(lit, part));
		tile.setStroke(stroke, fade(outline(), 1 - part));
		sign.setImageTintList(ColorStateList.valueOf(
				ColorUtils.blendARGB(onBar, onLit, part)));
	}

	@NonNull
	@Override
	public CharSequence getAccessibilityClassName() {
		return Button.class.getName();
	}

	@Override
	public void setEnabled(boolean enabled) {
		super.setEnabled(enabled);
		for (int i = getChildCount(); i-- > 0; ) {
			getChildAt(i).setAlpha(enabled ? 1 : .38f);
		}
	}

	@ColorInt
	private static int fade(@ColorInt int color, float part) {
		return ColorUtils.setAlphaComponent(color,
				Math.round(Color.alpha(color) * part));
	}

	@ColorInt
	final int color(@AttrRes int attribute) {
		return MaterialColors.getColor(this, attribute);
	}
}
