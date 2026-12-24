package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import androidx.annotation.AttrRes;
import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat;

import com.google.android.material.color.MaterialColors;

import de.markusfisch.android.shadereditor.R;

/**
 * Whether the code is shown over the shader: the sign with its word, lit
 * while it is, hollow while it is away. All that this control says, and how
 * it looks, is here; who has it says what a tap does. The word is the
 * layout's android:text: without one, as at the keyboard, the sign stands
 * alone.
 */
public final class CodeSwitch extends LinearLayout {
	private final GradientDrawable tile = new GradientDrawable();
	private final ImageView sign;
	private final int stroke;
	private final int lit;
	private final int onLit;
	private final int outline;
	private final int onBar;
	private boolean checked = true;

	public CodeSwitch(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
		setOrientation(VERTICAL);
		setGravity(Gravity.CENTER);
		setFocusable(true);
		float dp = getResources().getDisplayMetrics().density;
		stroke = Math.round(1.5f * dp);
		lit = color(com.google.android.material.R.attr.colorPrimaryContainer);
		onLit = color(com.google.android.material.R.attr
				.colorOnPrimaryContainer);
		outline = color(com.google.android.material.R.attr.colorOutline);
		onBar = color(com.google.android.material.R.attr.colorOnSurface);
		TypedValue touched = new TypedValue();
		context.getTheme().resolveAttribute(androidx.appcompat.R.attr
				.selectableItemBackgroundBorderless, touched, true);
		setBackgroundResource(touched.resourceId);
		boolean words = attrs != null && attrs.getAttributeValue(
				"http://schemas.android.com/apk/res/android", "text") != null;
		tile.setCornerRadius((words ? 10 : 9) * dp);
		sign = new ImageView(context);
		sign.setImageResource(R.drawable.ic_code);
		sign.setScaleType(ImageView.ScaleType.CENTER);
		sign.setBackground(tile);
		addView(sign, words ? new LayoutParams(
				getResources().getDimensionPixelSize(R.dimen.code_tile_width),
				getResources().getDimensionPixelSize(
						R.dimen.code_tile_height))
				: new LayoutParams(Math.round(36 * dp), Math.round(36 * dp)));
		setContentDescription(context.getText(R.string.code));
		if (words) {
			addWord(context, dp);
		}
		ViewCompat.setAccessibilityDelegate(this,
				new AccessibilityDelegateCompat() {
			@Override
			public void onInitializeAccessibilityNodeInfo(@NonNull View host,
					@NonNull AccessibilityNodeInfoCompat info) {
				super.onInitializeAccessibilityNodeInfo(host, info);
				info.setClassName(Switch.class.getName());
				info.setCheckable(true);
				info.setChecked(checked);
				info.addAction(new AccessibilityActionCompat(
						AccessibilityNodeInfoCompat.ACTION_CLICK,
						context.getText(checked ? R.string.hide_code
								: R.string.show_code)));
			}
		});
		setLit(1);
	}

	private void addWord(@NonNull Context context, float dp) {
		TextView word = new TextView(context);
		word.setText(R.string.code);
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

	/** Take whether the code is shown, as it is said. */
	public void setChecked(boolean checked) {
		if (checked != this.checked) {
			this.checked = checked;
			sendAccessibilityEvent(
					AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
		}
	}

	public boolean isChecked() {
		return checked;
	}

	/** Take how much of the code is there, 0 to 1, as it is seen. */
	public void setLit(float part) {
		tile.setColor(fade(lit, part));
		tile.setStroke(stroke, fade(outline, 1 - part));
		sign.setImageTintList(ColorStateList.valueOf(
				ColorUtils.blendARGB(onBar, onLit, part)));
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
	private int color(@AttrRes int attribute) {
		return MaterialColors.getColor(this, attribute);
	}
}
