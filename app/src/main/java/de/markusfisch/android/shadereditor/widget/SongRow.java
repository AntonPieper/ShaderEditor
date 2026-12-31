package de.markusfisch.android.shadereditor.widget;

import android.view.View;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.slider.LabelFormatter;
import com.google.android.material.slider.Slider;

import java.util.Locale;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.SongPlace;

/**
 * The song of a shader in the panel of its controls: its name, a tap on
 * which swaps it or takes it out, and where in it one is. Main thread.
 */
public final class SongRow {
	public interface Host {
		/** The song of what runs, null for none. */
		@Nullable
		SongPlace song();

		/** As the drawer names it. */
		@NonNull
		String shader();

		/** Go on from there, in microseconds. */
		void playFrom(double micros);

		void another();

		void remove();
	}

	private static final int TICK_MILLIS = 500;

	private final TextView name;
	private final View row;
	private final TextView at;
	private final SpokenSlider slider;
	private final TextView length;
	private final Runnable tick = this::update;
	@Nullable
	private Host host;
	@Nullable
	private SongPlace shown;
	private boolean open;
	private boolean dragging;

	SongRow(@NonNull View panel) {
		name = panel.findViewById(R.id.control_song);
		row = panel.findViewById(R.id.control_song_row);
		at = panel.findViewById(R.id.control_song_at);
		slider = panel.findViewById(R.id.control_song_slider);
		length = panel.findViewById(R.id.control_song_length);
		name.setOnClickListener(v -> openMenu());
		slider.setLabelBehavior(LabelFormatter.LABEL_GONE);
		slider.setTrackStopIndicatorSize(0);
		slider.setLabelFormatter(v -> time(seconds(v)));
		slider.addOnChangeListener((s, value, fromUser) -> {
			if (fromUser) {
				at.setText(time(seconds(value)));
				// A finger that drags is heard where it lifts.
				if (!dragging) {
					jump();
				}
			}
		});
		slider.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
			@Override
			public void onStartTrackingTouch(@NonNull Slider s) {
				dragging = true;
			}

			@Override
			public void onStopTrackingTouch(@NonNull Slider s) {
				dragging = false;
				jump();
			}
		});
	}

	void setHost(@NonNull Host host) {
		this.host = host;
	}

	void setOpen(boolean open) {
		this.open = open;
		shown = null;
		dragging = false;
		update();
	}

	/** Out of sight, in its place, while another row is dragged. */
	void setAside(boolean aside) {
		if (row.getVisibility() != View.GONE) {
			row.setVisibility(aside ? View.INVISIBLE : View.VISIBLE);
		}
	}

	void update() {
		name.removeCallbacks(tick);
		var song = open && host != null ? host.song() : null;
		name.setVisibility(song != null ? View.VISIBLE : View.GONE);
		boolean has = song != null && song.micros() > 0;
		if (!has) {
			row.setVisibility(View.GONE);
		} else if (row.getVisibility() == View.GONE) {
			row.setVisibility(View.VISIBLE);
		}
		if (song != null) {
			boolean other = shown == null ||
					!shown.file().equals(song.file()) ||
					shown.micros() != song.micros();
			shown = song;
			if (other) {
				name.setText(stem(song.file().getFileName()));
				String whole = time((long) (song.micros() / 1e6));
				length.setText(whole);
				// The slider keeps its place while the seconds go.
				at.setMinWidth((int) Math.ceil(
						at.getPaint().measureText(whole)));
			}
			if (has && !dragging) {
				slider.setValue((float) Math.min(1,
						song.at() / song.micros()));
				at.setText(time((long) (song.at() / 1e6)));
			}
			// Not at every tick, which a screen reader would speak.
			if (other && has) {
				say();
			}
			name.postDelayed(tick, TICK_MILLIS);
		}
	}

	private void jump() {
		if (shown != null && host != null) {
			host.playFrom(slider.getValue() * shown.micros());
			say();
		}
	}

	private void say() {
		String place = slider.getResources().getString(R.string.song_place,
				name.getText());
		slider.say(place + ", " + at.getText() + " / " + length.getText(),
				place);
	}

	private void openMenu() {
		var of = host;
		if (of == null) {
			return;
		}
		var menu = new PopupMenu(name.getContext(), name);
		menu.getMenu().add(R.string.song_another)
				.setOnMenuItemClickListener(item -> {
					of.another();
					return true;
				});
		menu.getMenu().add(name.getResources().getString(
				R.string.song_remove, of.shader()))
				.setOnMenuItemClickListener(item -> {
					of.remove();
					return true;
				});
		menu.show();
	}

	private long seconds(float value) {
		return shown != null ? (long) (value * shown.micros() / 1e6) : 0;
	}

	/** A song as one calls it: without the ending of its file. */
	@NonNull
	public static String stem(@NonNull String file) {
		int dot = file.lastIndexOf('.');
		return dot > 0 ? file.substring(0, dot) : file;
	}

	/** 1:12 or 1:58:04. */
	@NonNull
	public static String time(long seconds) {
		return seconds < 3600
				? String.format(Locale.getDefault(), "%d:%02d",
						seconds / 60, seconds % 60)
				: String.format(Locale.getDefault(), "%d:%02d:%02d",
						seconds / 3600, seconds / 60 % 60, seconds % 60);
	}
}
