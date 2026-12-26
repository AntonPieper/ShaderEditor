package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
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
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;

import com.google.android.material.color.MaterialColors;

import de.markusfisch.android.shadereditor.R;

/**
 * A place the bar leads to: its sign with its word, lit while one is there
 * and with nothing around it else.
 * The sign is the layout's android:src, the word its android:text: without
 * one, as at the keyboard, the sign stands alone.
 */
public class BarSign extends LinearLayout {
	private final GradientDrawable tile = new GradientDrawable();
	private final ImageView sign;
	private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final int lit;
	private final int onLit;
	private final int onBar;
	private float part = -1;
	@Nullable
	private TextView word;
	private boolean marked;
	private boolean heard;
	// Whether it is heard, of a shader with a sound.
	@Nullable
	private Drawable speaker;

	public BarSign(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
		setOrientation(VERTICAL);
		setGravity(Gravity.CENTER);
		setFocusable(true);
		float dp = getResources().getDisplayMetrics().density;
		lit = color(com.google.android.material.R.attr.colorPrimaryContainer);
		onLit = color(com.google.android.material.R.attr
				.colorOnPrimaryContainer);
		onBar = color(com.google.android.material.R.attr.colorOnSurface);
		dot.setColor(color(androidx.appcompat.R.attr.colorPrimary));
		setBackgroundResource(R.drawable.ripple_button_wide);
		TypedArray set = context.obtainStyledAttributes(attrs,
				R.styleable.BarSign);
		Drawable picture = set.getDrawable(
				R.styleable.BarSign_android_src);
		CharSequence text = set.getText(
				R.styleable.BarSign_android_text);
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

	/** Take whether a dot says that something is changed there, and said. */
	public void setMarked(boolean marked, @NonNull CharSequence said) {
		setContentDescription(said);
		if (marked != this.marked) {
			this.marked = marked;
			invalidate();
		}
	}

	/**
	 * Take whether the shader has a sound, and whether it is heard: a small
	 * speaker, crossed out while it is silent, which is also said.
	 */
	public void setSound(boolean there, boolean heard) {
		if (there == (speaker != null) && heard == this.heard) {
			return;
		}
		this.heard = heard;
		speaker = there ? AppCompatResources.getDrawable(getContext(), heard
				? R.drawable.ic_volume_up : R.drawable.ic_volume_off) : null;
		if (speaker != null) {
			speaker = speaker.mutate();
			speaker.setTint(heard ? dot.getColor() : onBar);
		}
		ViewCompat.setStateDescription(this, there
				? getContext().getString(R.string.passes_sound) + " " +
						getContext().getString(heard ? R.string.state_on
								: R.string.state_off)
				: null);
		invalidate();
	}

	@Override
	protected void dispatchDraw(@NonNull Canvas canvas) {
		super.dispatchDraw(canvas);
		float dp = getResources().getDisplayMetrics().density;
		if (speaker != null) {
			// At the start of the tile, clear of the sign and the dot.
			int left = Math.round(sign.getLeft() + 3 * dp);
			int top = Math.round(sign.getTop() + 1 * dp);
			int size = Math.round(12 * dp);
			speaker.setBounds(left, top, left + size, top + size);
			speaker.draw(canvas);
		}
		if (marked) {
			canvas.drawCircle(sign.getLeft() + sign.getWidth() / 2f + 13 * dp,
					sign.getTop() + 5 * dp, 3 * dp, dot);
		}
	}

	/** Take another sign for the same place. */
	void setSign(@DrawableRes int picture) {
		sign.setImageResource(picture);
	}

	private void addWord(@NonNull Context context,
			@NonNull CharSequence text, float dp) {
		word = new TextView(context);
		word.setText(text);
		setWordGrows(true);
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
	 * Take whether the word grows with the font, or the name needs that;
	 * returns whether that changed its size.
	 */
	public boolean setWordGrows(boolean grows) {
		if (word == null) {
			return false;
		}
		float size = grows ? wordSize(getResources())
				: Math.min(wordSize(getResources()),
						11 * getResources().getDisplayMetrics().density);
		if (word.getTextSize() == size) {
			return false;
		}
		word.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
		return true;
	}

	/**
	 * Return the size of a word under a sign of the bar, in pixels: it grows
	 * with the font only so far, as the name needs the width.
	 */
	private static float wordSize(@NonNull Resources resources) {
		DisplayMetrics metrics = resources.getDisplayMetrics();
		return Math.min(TypedValue.applyDimension(
				TypedValue.COMPLEX_UNIT_SP, 11, metrics),
				11 * 1.3f * metrics.density);
	}

	/** Take how far one is there, 0 to 1, as it is seen. */
	public void setLit(float part) {
		if (part == this.part) {
			return;
		}
		this.part = part;
		tile.setColor(fade(lit, part));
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
	private int color(@AttrRes int attribute) {
		return MaterialColors.getColor(this, attribute);
	}
}
