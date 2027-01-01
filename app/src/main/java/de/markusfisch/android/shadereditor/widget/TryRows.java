package de.markusfisch.android.shadereditor.widget;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.util.Consumer;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.color.MaterialColors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.Tried;

/**
 * The rows above a shader's own controls that are only to try it: the hour,
 * the lock and the weather, each where the shader reads it. Main thread.
 */
final class TryRows {
	// So many steps near now a slider under a finger stops at it: where
	// that of a control does.
	private static final int DETENT = 5;

	private final ControlPanel panel;
	private final ViewGroup view;
	private final WeatherRow weather;
	private final TextView hourName;
	private final View hour;
	private final SpokenSlider slider;
	private final TextView says;
	private final TextView lockName;
	private final View lock;
	private final ChipGroup locks;
	private Trying tried = new Trying();
	private Consumer<Tried> shows = now -> {
	};

	TryRows(@NonNull ControlPanel panel) {
		this.panel = panel;
		view = panel.findViewById(R.id.control_try);
		weather = new WeatherRow(panel, this);
		var inflater = LayoutInflater.from(view.getContext());
		View value = inflater.inflate(R.layout.control_hour, view, false);
		slider = value.findViewById(R.id.control_hour_slider);
		says = value.findViewById(R.id.control_hour_value);
		hourName = panel.name(R.string.try_hour, () -> setHour(Trying.NOW));
		hour = panel.row(hourName, value);
		// As high as the others where the rows are cut.
		hour.setId(R.id.weather_row);
		locks = (ChipGroup) inflater.inflate(R.layout.control_lock, view,
				false);
		lockName = panel.name(R.string.try_lock, () -> setLocked(false));
		lock = panel.row(lockName, locks);
		// Below the heading.
		view.addView(hour, 1);
		view.addView(lock, 2);
		slider.setValueTo(Trying.STEPS - 1);
		slider.setLabelFormatter(at -> said((int) at));
		slider.addOnChangeListener((s, at, fromUser) -> {
			if (fromUser) {
				int now = Trying.stepAt(System.currentTimeMillis());
				setHour(Math.abs(at - now) <= (panel.isDragging() ? DETENT : 0)
						? Trying.NOW : (int) at);
			}
		});
		slider.addOnSliderTouchListener(panel.drags(hour));
		for (int i = 0; i < 2; ++i) {
			boolean locked = i == 1;
			locks.getChildAt(i).setOnClickListener(v -> setLocked(locked));
		}
	}

	/** shows: draws with what is tried. */
	void set(@NonNull Trying tried, @NonNull Consumer<Tried> shows) {
		this.tried = tried;
		this.shows = shows;
		weather.set(tried);
	}

	boolean isTried() {
		return tried.isTried();
	}

	void reset() {
		// Also what is not read just now.
		tried.reset();
		tell();
		show();
	}

	void undoReset() {
		tried.undoReset();
		tell();
		show();
	}

	void tell() {
		shows.accept(tried.now());
	}

	/** Something else is tried, with other rows for it. */
	void chosen() {
		tell();
		show();
		panel.triedOther();
	}

	private void setHour(int step) {
		tried.setHour(step, System.currentTimeMillis());
		tell();
		showHour();
		panel.triedOther();
	}

	private void setLocked(boolean locked) {
		tried.locked = locked;
		chosen();
	}

	void show() {
		view.setVisibility(tried.isOffered() ? View.VISIBLE : View.GONE);
		hour.setVisibility(tried.readsHour() ? View.VISIBLE : View.GONE);
		lock.setVisibility(tried.readsLock() ? View.VISIBLE : View.GONE);
		showHour();
		((Chip) locks.getChildAt(tried.locked ? 1 : 0)).setChecked(true);
		panel.showReset(lockName, tried.locked);
		weather.show();
	}

	/** Show the hour as it is by now. */
	void showHour() {
		long millis = System.currentTimeMillis();
		int now = Trying.stepAt(millis);
		int step = tried.stepNow(millis);
		boolean moved = step != Trying.NOW;
		int at = moved ? step : now;
		slider.setRing(now);
		slider.setValue(at);
		String said = said(at);
		says.setMinWidth(widest());
		says.setText(said);
		says.setTextColor(MaterialColors.getColor(says, moved
				? androidx.appcompat.R.attr.colorPrimary
				: com.google.android.material.R.attr.colorOnSurface));
		slider.say(hourName.getText() + ", " + said,
				hourName.getText().toString());
		panel.showReset(hourName, moved);
	}

	private String said(int step) {
		long now = System.currentTimeMillis();
		return tried.stepNow(now) == Trying.NOW
				? view.getContext().getString(R.string.weather_now)
				: Trying.time(view.getContext(), step, now);
	}

	// So that the slider keeps its length: digits are of one width.
	private int widest() {
		var context = view.getContext();
		long now = System.currentTimeMillis();
		float widest = 0;
		for (String said : new String[]{
				context.getString(R.string.weather_now),
				Trying.time(context, 10 * 12, now),
				Trying.time(context, 22 * 12, now)}) {
			widest = Math.max(widest, says.getPaint().measureText(said));
		}
		return (int) Math.ceil(widest);
	}
}
