package de.markusfisch.android.shadereditor.widget;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.util.Consumer;
import androidx.lifecycle.ViewModel;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.slider.Slider;

import java.text.NumberFormat;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.Weather;

/**
 * Other weather than the one outside, to try a shader with, in the panel of
 * its controls: a chip for each kind and, but for Now, a slider for each
 * value the shader reads. Nothing of it is kept. Main thread.
 */
public final class WeatherRow {
	/** What is tried, also over a turn. */
	public static final class Tried extends ViewModel {
		@Nullable
		private Object shader;
		private int kind;
		private double[] values = KINDS[0];

		/**
		 * Take which shader runs: what was tried with another one is over,
		 * and this is true.
		 */
		public boolean of(@NonNull Object shader) {
			if (shader.equals(this.shader)) {
				return false;
			}
			this.shader = shader;
			choose(0);
			return true;
		}

		private void choose(int kind) {
			this.kind = kind;
			values = KINDS[kind].clone();
		}

		/** Null for the weather outside. */
		@Nullable
		public Weather.Now now() {
			double[] v = values;
			return kind == 0 ? null : new Weather.Now(0, (float) v[0],
					(float) v[1], (float) v[2], (float) v[3] / 100,
					// Out of the west, as it mostly blows.
					(float) v[4], 0, sight((float) v[5]) * 1000, v[6] > 0);
		}
	}

	// A value a shader may read, in the numbers a person knows, with as many
	// steps on its slider as it has between min and max.
	private record Value(String uniform, @StringRes int name,
			@StringRes int unit, float min, float max, float step) {
	}

	private static final Value[] VALUES = {
			new Value("weatherTemperature", R.string.weather_name_temperature,
					R.string.weather_unit_celsius, -20, 40, 1),
			new Value("weatherRain", R.string.weather_name_rain,
					R.string.weather_unit_mm, 0, 20, .5f),
			new Value("weatherSnow", R.string.weather_name_snow,
					R.string.weather_unit_mm, 0, 10, .5f),
			new Value("weatherCloudCover", R.string.weather_name_clouds,
					R.string.weather_unit_percent, 0, 100, 5),
			new Value("weatherWind", R.string.weather_name_wind,
					R.string.weather_unit_speed, 0, 30, 1),
			new Value("weatherVisibility", R.string.weather_name_sight,
					R.string.weather_unit_km, 0, 20, .5f),
			new Value("weatherThunder", R.string.weather_name_thunder,
					R.string.weather_unit_none, 0, 1, 1),
	};
	private static final int SIGHT = 5;
	// What each chip begins with, as VALUES.
	private static final double[][] KINDS = {
			{15, 0, 0, 0, 0, 20, 0},
			{10, 4, 0, 100, 6, 8, 0},
			{-2, 0, 1.5, 100, 2, 2, 0},
			{5, 0, 0, 100, 1, .5, 0},
			{18, 15, 0, 100, 18, 5, 1},
	};

	private final ControlPanel panel;
	private final LinearLayout view;
	private final ChipGroup chips;
	private final NumberFormat number = NumberFormat.getInstance();
	private Tried tried = new Tried();
	private Consumer<Weather.Now> shows = now -> {
	};
	private Set<String> reads = Set.of();

	WeatherRow(@NonNull ControlPanel panel) {
		this.panel = panel;
		view = panel.findViewById(R.id.control_weather);
		chips = panel.findViewById(R.id.control_weather_kinds);
		number.setMaximumFractionDigits(1);
		for (int i = 0; i < chips.getChildCount(); ++i) {
			int kind = i;
			chips.getChildAt(i).setOnClickListener(v -> {
				choose(kind);
				if (kind != 0) {
					panel.forgetReset();
				}
			});
		}
	}

	/** shows: draws with it, or for null with the weather outside. */
	void set(@NonNull Tried tried, @NonNull Consumer<Weather.Now> shows) {
		this.tried = tried;
		this.shows = shows;
	}

	/** Take which uniforms of the weather the shader reads, or none. */
	void setReads(@NonNull Set<String> reads) {
		this.reads = reads;
		show();
	}

	boolean isTried() {
		return !reads.isEmpty() && tried.kind != 0;
	}

	void choose(int kind) {
		tried.choose(kind);
		shows.accept(tried.now());
		show();
		panel.showValues();
	}

	/** Only dragged stays in sight, or all for null. */
	void drag(@Nullable View dragged) {
		for (int i = 0; i < view.getChildCount(); ++i) {
			View child = view.getChildAt(i);
			child.setVisibility(dragged == null || child == dragged
					? View.VISIBLE : View.INVISIBLE);
			child.setBackground(child == dragged ? panel.card() : null);
		}
	}

	void show() {
		view.setVisibility(reads.isEmpty() ? View.GONE : View.VISIBLE);
		((Chip) chips.getChildAt(tried.kind)).setChecked(true);
		// Below the heading and the chips.
		view.removeViews(2, view.getChildCount() - 2);
		for (int i = 0; i < VALUES.length && tried.kind != 0; ++i) {
			if (reads.contains(VALUES[i].uniform)) {
				view.addView(row(i));
			}
		}
	}

	private View row(int index) {
		Value value = VALUES[index];
		View row = LayoutInflater.from(view.getContext()).inflate(
				R.layout.row_weather, view, false);
		TextView name = row.findViewById(R.id.weather_name);
		TextView says = row.findViewById(R.id.weather_value);
		SpokenSlider slider = row.findViewById(R.id.weather_slider);
		if (panel.namesAbove()) {
			((LinearLayout) row.findViewById(R.id.weather_named))
					.setOrientation(LinearLayout.VERTICAL);
			name.getLayoutParams().width =
					ViewGroup.LayoutParams.MATCH_PARENT;
			slider.setLayoutParams(new LinearLayout.LayoutParams(
					ViewGroup.LayoutParams.MATCH_PARENT,
					ViewGroup.LayoutParams.WRAP_CONTENT));
		}
		name.setText(value.name);
		says.setMinWidth(widest(says));
		slider.setValueFrom(value.min);
		slider.setValueTo(value.max);
		slider.setStepSize(value.step);
		slider.setLabelFormatter(at -> said(value, at));
		slider.setValue((float) tried.values[index]);
		Runnable say = () -> {
			String now = said(value, slider.getValue());
			says.setText(now);
			slider.say(name.getText() + ", " + now, name.getText().toString());
		};
		say.run();
		slider.addOnChangeListener((s, at, fromUser) -> {
			if (fromUser) {
				tried.values[index] = at;
				say.run();
				shows.accept(tried.now());
			}
		});
		slider.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
			@Override
			public void onStartTrackingTouch(@NonNull Slider s) {
				panel.drag(row);
			}

			@Override
			public void onStopTrackingTouch(@NonNull Slider s) {
				panel.drag(null);
			}
		});
		return row;
	}

	// One for all, so that every slider ends at one place.
	private int widest(@NonNull TextView says) {
		float widest = 0;
		for (Value value : VALUES) {
			for (float at : new float[]{value.min, value.max - value.step,
					value.max}) {
				widest = Math.max(widest, says.getPaint().measureText(
						said(value, at)));
			}
		}
		return (int) Math.ceil(widest);
	}

	private String said(@NonNull Value value, float at) {
		return view.getContext().getString(value.unit, number.format(
				value == VALUES[SIGHT] ? sight(at) : at));
	}

	// Its end is the clear sight of a calm day (SPEC 3.2), which would leave
	// fog no room on the slider.
	private static float sight(float km) {
		return km < VALUES[SIGHT].max ? km : 100;
	}
}
