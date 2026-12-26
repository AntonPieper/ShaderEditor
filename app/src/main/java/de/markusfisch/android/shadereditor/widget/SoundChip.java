package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.Switch;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.appcompat.widget.AppCompatCheckBox;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat;

import com.google.android.material.color.MaterialColors;

import de.markusfisch.android.shadereditor.R;

/**
 * The switch of a shader's sound, which says in words whether it is heard:
 * filled while it is, else an outline. It takes touches on 48 dp, more than
 * it draws.
 */
public final class SoundChip extends AppCompatCheckBox {
	/** How the switch stands in the room there is. */
	public enum Form {WORDS, SIGN, NONE}

	private final float dp = getResources().getDisplayMetrics().density;
	private final float grown;
	private final GradientDrawable tile = new GradientDrawable();
	private boolean wanted;
	private boolean atZero;
	@NonNull
	private Form form = Form.WORDS;

	public SoundChip(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
		grown = getTextSize();
		setButtonDrawable(null);
		setGravity(Gravity.CENTER_VERTICAL);
		setMaxLines(1);
		setMinimumWidth(0);
		setMinWidth(0);
		int touch = getResources().getDimensionPixelSize(
				R.dimen.se_tap_target);
		setMinimumHeight(touch);
		setMinHeight(touch);
		tile.setCornerRadius(100 * dp);
		setBackground(new InsetDrawable(new RippleDrawable(
				ColorStateList.valueOf(color(androidx.appcompat.R.attr
						.colorControlHighlight)), tile, null),
				Math.round(2 * dp), Math.round(8 * dp),
				Math.round(2 * dp), Math.round(8 * dp)));
		setContentDescription(context.getText(R.string.passes_sound));
		dress();
	}

	private int color(int attr) {
		return MaterialColors.getColor(this, attr);
	}

	/** Take whether there is a sound to let out or to silence. */
	public void setWanted(boolean wanted) {
		this.wanted = wanted;
		setVisibility(wanted && form != Form.NONE ? VISIBLE : GONE);
	}

	public boolean isWanted() {
		return wanted;
	}

	/**
	 * Take whether the shader is heard, or would be but for the volume at 0.
	 */
	public void show(boolean heard, boolean atZero) {
		if (atZero != this.atZero || heard != isChecked()) {
			this.atZero = atZero;
			setChecked(heard);
			dress();
		}
	}

	/** Take how it stands; returns whether that is new. */
	public boolean setForm(@NonNull Form form) {
		if (form == this.form) {
			return false;
		}
		this.form = form;
		setWanted(wanted);
		dress();
		return wanted;
	}

	/**
	 * Take whether the words grow with the font, or the name needs that
	 * room; returns whether that changed their size.
	 */
	public boolean setWordsGrow(boolean grow) {
		float size = grow ? grown : Math.min(grown, 12 * dp);
		if (getTextSize() == size) {
			return false;
		}
		setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
		dress();
		return wanted;
	}

	/** Return the width with its words, or of the sign alone. */
	public float widthOf(@NonNull Form form) {
		return form == Form.NONE ? 0
				: form == Form.SIGN ? 48 * dp
				: getPaint().measureText(words().toString()) + sign() +
						28 * dp;
	}

	private float sign() {
		return Math.max(16 * dp, 1.15f * getTextSize());
	}

	@NonNull
	private CharSequence words() {
		return getContext().getText(isChecked() ? R.string.sound_on
				: atZero ? R.string.sound_no_volume : R.string.sound_off);
	}

	private void dress() {
		boolean heard = isChecked();
		int ink = color(heard
				? com.google.android.material.R.attr.colorOnSecondaryContainer
				: com.google.android.material.R.attr.colorOnSurface);
		tile.setColor(heard ? color(com.google.android.material.R.attr
				.colorSecondaryContainer) : 0);
		tile.setStroke(Math.round((heard ? 2 : 1) * dp),
				new ColorStateList(new int[][]{
						{android.R.attr.state_focused}, {}}, new int[]{
						color(androidx.appcompat.R.attr.colorPrimary),
						heard ? 0 : color(com.google.android.material.R.attr
								.colorOutline)}));
		boolean words = form != Form.SIGN;
		int size = Math.round(sign());
		Drawable speaker = AppCompatResources.getDrawable(getContext(), heard
				? R.drawable.ic_volume_up : R.drawable.ic_volume_off).mutate();
		speaker.setTint(ink);
		speaker.setBounds(0, 0, size, size);
		setCompoundDrawablesRelative(speaker, null, null, null);
		setCompoundDrawablePadding(words ? Math.round(4 * dp) : 0);
		int side = words ? Math.round(12 * dp)
				: Math.round((48 * dp - size) / 2);
		setPaddingRelative(side, 0, side, 0);
		setTextColor(ink);
		setText(words ? words() : "");
		ViewCompat.setStateDescription(this, getContext().getText(
				heard ? R.string.state_on : atZero ? R.string.sound_no_volume
						: R.string.state_off));
		ViewCompat.replaceAccessibilityAction(this,
				AccessibilityActionCompat.ACTION_CLICK,
				getContext().getText(heard ? R.string.sound_turn_off
						: R.string.sound_turn_on), null);
	}

	@Override
	public void setChecked(boolean checked) {
		boolean changed = checked != isChecked();
		super.setChecked(checked);
		// Also as the constructor of the view it extends calls it.
		if (changed && tile != null) {
			dress();
		}
	}

	@Override
	public CharSequence getAccessibilityClassName() {
		return Switch.class.getName();
	}
}
