package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.slider.LabelFormatter;
import com.google.android.material.slider.Slider;

import java.text.NumberFormat;

import de.markusfisch.android.shadereditor.R;

/**
 * A colour to choose: its swatch, and under it, once the swatch is
 * tapped, colour, strength and brightness. Values are red, green and blue
 * from 0 to 1.
 */
public final class ColourControl extends LinearLayout {
	public interface Listener {
		/** A person set rgb; resting: not while a finger drags. */
		void onColour(@NonNull double[] rgb, boolean resting);

		/** A finger came down on a slider, or lifted. */
		void onDrag(boolean down);

		/** The swatch was tapped: the sliders show now, or no more. */
		void onOpen();
	}

	private static final int[] PARTS = {R.string.controls_hue,
			R.string.controls_strength, R.string.controls_brightness};

	// Strength and Brightness run over this, not over 1.
	private static final float HUNDRED = 100;

	private final MaterialButton swatch;
	private final LinearLayout parts;
	private final SpokenSlider[] sliders = new SpokenSlider[PARTS.length];
	private boolean dragging;

	public ColourControl(@NonNull Context context, @NonNull String name,
			@NonNull Listener listener) {
		super(context);
		setOrientation(VERTICAL);
		float density = getResources().getDisplayMetrics().density;
		swatch = new MaterialButton(context);
		swatch.setContentDescription(name);
		swatch.setInsetTop(0);
		swatch.setInsetBottom(0);
		swatch.setIconGravity(MaterialButton.ICON_GRAVITY_END);
		addView(swatch, new LayoutParams(LayoutParams.MATCH_PARENT,
				Math.round(40 * density)));
		parts = new LinearLayout(context);
		parts.setOrientation(VERTICAL);
		for (int i = 0; i < PARTS.length; ++i) {
			String part = context.getString(PARTS[i]);
			TextView label = new TextView(context);
			label.setText(part);
			label.setTextColor(MaterialColors.getColor(label,
					com.google.android.material.R.attr.colorOnSurfaceVariant));
			label.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
			label.setPadding(0, Math.round(8 * density), 0, 0);
			parts.addView(label);
			SpokenSlider slider = new SpokenSlider(context);
			// Without steps a screen reader's swipe goes a twentieth of the
			// way, but of a way of 1 or less all of it.
			slider.setValueTo(i == 0 ? 360 : HUNDRED);
			slider.setLabelBehavior(LabelFormatter.LABEL_GONE);
			slider.setTrackStopIndicatorSize(0);
			float max = slider.getValueTo();
			slider.setLabelFormatter(v -> NumberFormat.getPercentInstance()
					.format(v / max));
			say(slider, name + ", " + part, max);
			slider.addOnChangeListener((s, v, fromUser) -> {
				say(slider, name + ", " + part, max);
				showTracks();
				if (fromUser) {
					listener.onColour(rgb(), !dragging);
				}
			});
			slider.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
				@Override
				public void onStartTrackingTouch(@NonNull Slider s) {
					dragging = true;
					listener.onDrag(true);
				}

				@Override
				public void onStopTrackingTouch(@NonNull Slider s) {
					dragging = false;
					listener.onDrag(false);
				}
			});
			sliders[i] = slider;
			parts.addView(slider);
		}
		addView(parts);
		int[] hues = new int[7];
		for (int i = 0; i < hues.length; ++i) {
			hues[i] = Color.HSVToColor(new float[]{60 * i, 1, 1});
		}
		sliders[0].setColours(hues);
		showTracks();
		open(false);
		swatch.setOnClickListener(v -> {
			open(parts.getVisibility() != VISIBLE);
			listener.onOpen();
		});
	}

	private static void say(@NonNull SpokenSlider slider,
			@NonNull String name, float max) {
		slider.say(name + ", " + NumberFormat.getPercentInstance().format(
				slider.getValue() / max), name);
	}

	// Colour, Strength and Brightness show, and the swatch says so.
	private void open(boolean open) {
		parts.setVisibility(open ? VISIBLE : GONE);
		swatch.setIconResource(open
				? R.drawable.ic_keyboard_arrow_up
				: R.drawable.ic_keyboard_arrow_down);
		ViewCompat.setStateDescription(swatch, getContext().getString(open
				? R.string.a11y_expanded
				: R.string.a11y_collapsed));
	}

	/** Show rgb; sliders that give this colour already stay. */
	public void setColour(@NonNull double[] rgb) {
		int colour = Color.rgb((int) Math.round(rgb[0] * 255),
				(int) Math.round(rgb[1] * 255), (int) Math.round(rgb[2] * 255));
		swatch.setBackgroundTintList(ColorStateList.valueOf(colour));
		swatch.setIconTint(ColorStateList.valueOf(
				ColorUtils.calculateLuminance(colour) > .4
						? Color.BLACK
						: Color.WHITE));
		// Black has no strength, a grey no colour, and eight bits are fewer
		// than a slider's.
		if (colour == colour()) {
			return;
		}
		float[] hsv = new float[3];
		Color.colorToHSV(colour, hsv);
		for (int i = 0; i < hsv.length; ++i) {
			sliders[i].setValue(i == 0 ? hsv[i] : hsv[i] * HUNDRED);
		}
	}

	// Strength and Brightness show what each would make of the colour.
	private void showTracks() {
		float hue = sliders[0].getValue();
		float strength = sliders[1].getValue() / HUNDRED;
		float brightness = sliders[2].getValue() / HUNDRED;
		sliders[1].setColours(Color.HSVToColor(new float[]{hue, 0, brightness}),
				Color.HSVToColor(new float[]{hue, 1, brightness}));
		sliders[2].setColours(Color.BLACK,
				Color.HSVToColor(new float[]{hue, strength, 1}));
	}

	// What the sliders give.
	private int colour() {
		return Color.HSVToColor(new float[]{sliders[0].getValue(),
				sliders[1].getValue() / HUNDRED,
				sliders[2].getValue() / HUNDRED});
	}

	private double[] rgb() {
		int colour = colour();
		return new double[]{part(Color.red(colour)),
				part(Color.green(colour)), part(Color.blue(colour))};
	}

	// With the three digits that tell all 256 apart: a copy and a shared
	// text show the number.
	static double part(int of255) {
		return Math.round(of255 * 1000 / 255.0) / 1000.0;
	}
}
