package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateFormat;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.slider.Slider;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.Keep;
import de.markusfisch.android.shadereditor.widget.SpokenSlider;

/**
 * The sheet "go back": a knob over the last seconds, under it the earlier
 * pictures. The picture stands while it is open and shows what the knob or
 * a tapped one says, one upload at a time, so that a fast finger never
 * queues more. Nothing changes until "go on from here"; the sheet goes as
 * the app is left or the screen is made again, which hears the time that was
 * chosen. Main thread only.
 */
final class GoBackSheet {
	// Younger places say their seconds too: they are told apart by them.
	private static final long EXACT_S = 10 * 60;
	// From here on a picture is one where somebody stopped.
	private static final long STOOD_MS = 5 * 60 * 1000;

	/** Shows a picture, and ends showing any. */
	interface Picture {
		/** null for what runs. done once it is on the way to the screen,
		 *  ended if the engine stops showing it. */
		void show(@Nullable Map<String, byte[]> picture,
				@NonNull Runnable done, @NonNull Runnable ended);

		void end();
	}

	/** A chosen time: of an earlier picture, or else of the knob. */
	record Time(long when, boolean tile) {
	}

	/** What "go on from here" was asked for; said names it. */
	interface Choice {
		void earlier(int id, @NonNull String said);

		void seconds(int place, @NonNull String said);

		/** The screen is made again with the sheet open; null for now. */
		default void turned(@Nullable Time chosen) {
		}
	}

	private final Context context;
	private final Keep keep;
	private final Keep.Way way;
	private final Picture picture;
	private final Handler main = new Handler(Looper.getMainLooper());
	private final Executor worker;
	private final BottomSheetDialog dialog;
	private final TextView shownWhen;
	private final SpokenSlider knob;
	private final View confirm;
	private final ColorStateList knobColour;
	private final ColorStateList trackColour;
	private final List<View> tiles = new ArrayList<>();
	// What each tile says of its time, which is also the header for it.
	private final List<String> times = new ArrayList<>();
	// All times are told as of when the sheet opened: the picture stands.
	private final long opened = System.currentTimeMillis();
	private final int present;
	// The one choice: a place of the knob from 0 on, or below 0 the earlier
	// picture ~chosen.
	private int chosen;
	// What the screen shows, or is about to.
	private int shown;
	private boolean busy;
	// While the knob goes to its end as a picture is chosen.
	private boolean resting;
	private boolean closed;
	private boolean confirmed;

	private GoBackSheet(@NonNull Context context, @NonNull Keep keep,
			@NonNull Keep.Way way, @NonNull Picture picture,
			@NonNull Choice choice, @NonNull Runnable gone,
			@Nullable Time wanted, @NonNull Executor worker) {
		this.worker = worker;
		this.context = context;
		this.keep = keep;
		this.way = way;
		this.picture = picture;
		present = way.walk() != null ? way.walk().count() : 0;
		chosen = present;
		shown = present;
		dialog = new BottomSheetDialog(context);
		dialog.setContentView(R.layout.sheet_go_back);
		// The picture above the sheet is what one looks at.
		dialog.getWindow().clearFlags(
				WindowManager.LayoutParams.FLAG_DIM_BEHIND);
		shownWhen = find(R.id.go_back_shown);
		knob = find(R.id.go_back_knob);
		knobColour = knob.getThumbTintList();
		trackColour = knob.getTrackActiveTintList();
		confirm = find(R.id.go_back_confirm);

		View seconds = find(R.id.go_back_seconds);
		if (way.walk() == null) {
			seconds.setVisibility(View.GONE);
		} else {
			knob.setValueTo(present);
			knob.setStepSize(1);
			knob.setValue(present);
			knob.setLabelFormatter(value -> placeSaid((int) value));
			// Short, under the knob's end.
			((TextView) find(R.id.go_back_oldest))
					.setText(ago(way.walk().when(0), false));
			knob.addOnChangeListener((slider, value, fromUser) -> {
				if (!resting) {
					choose((int) value);
				}
			});
			// Also where it stands already, as at its end.
			knob.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
				@Override
				public void onStartTrackingTouch(@NonNull Slider slider) {
				}

				@Override
				public void onStopTrackingTouch(@NonNull Slider slider) {
					choose((int) slider.getValue());
				}
			});
		}

		ViewGroup row = find(R.id.go_back_pictures);
		for (var earlier : way.earlier()) {
			row.addView(tile(row, earlier));
		}
		int rowSeen = way.earlier().isEmpty() ? View.GONE : View.VISIBLE;
		find(R.id.go_back_before).setVisibility(rowSeen);
		find(R.id.go_back_row).setVisibility(rowSeen);
		if (way.isEmpty()) {
			find(R.id.go_back_none).setVisibility(View.VISIBLE);
			confirm.setVisibility(View.GONE);
		}
		find(R.id.go_back_cancel).setOnClickListener(v -> dialog.dismiss());
		confirm.setOnClickListener(v -> {
			confirmed = true;
			dialog.dismiss();
			long then = System.currentTimeMillis();
			if (chosen < 0) {
				var earlier = way.earlier().get(~chosen);
				choice.earlier(earlier.id(), at(earlier.when(), then));
			} else {
				choice.seconds(chosen, at(way.walk().when(chosen), then));
			}
		});
		// As the app is left, or the screen is made again.
		DefaultLifecycleObserver leaving = new DefaultLifecycleObserver() {
			@Override
			public void onPause(@NonNull LifecycleOwner owner) {
				// Not one that was closed and has yet to hear of it.
				if (dialog.isShowing() && context instanceof Activity a &&
						a.isChangingConfigurations()) {
					choice.turned(chosenTime());
				}
				dialog.dismiss();
			}
		};
		var owner = context instanceof LifecycleOwner o ? o : null;
		if (owner != null) {
			owner.getLifecycle().addObserver(leaving);
		}
		dialog.setOnDismissListener(d -> {
			closed = true;
			if (worker instanceof ExecutorService own) {
				own.shutdown();
			}
			if (owner != null) {
				owner.getLifecycle().removeObserver(leaving);
			}
			if (!confirmed) {
				picture.end();
				gone.run();
			}
		});
		dialog.getBehavior().setSkipCollapsed(true);
		dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
		if (wanted != null) {
			chosen = nearest(wanted);
			if (chosen >= 0 && way.walk() != null) {
				resting = true;
				knob.setValue(chosen);
				resting = false;
			}
		}
		update();
		// Also so that the engine says when it can no longer show one.
		busy = true;
		picture.show(null, this::showNext, this::ended);
	}

	@Nullable
	private Time chosenTime() {
		if (chosen < 0) {
			return new Time(way.earlier().get(~chosen).when(), true);
		}
		return chosen == present ? null
				: new Time(way.walk().when(chosen), false);
	}

	// The choice closest in time to wanted, which may be gone; one of its own
	// kind where two are as close.
	private int nearest(@NonNull Time wanted) {
		int best = present;
		long least = Long.MAX_VALUE;
		for (int i = ~(way.earlier().size() - 1); i < present; ++i) {
			long off = Math.abs(wanted.when() - (i < 0
					? way.earlier().get(~i).when() : way.walk().when(i)));
			if (off < least || off == least && i < 0 == wanted.tile()) {
				best = i;
				least = off;
			}
		}
		return best;
	}

	/** gone: the sheet was closed without going back. */
	@NonNull
	static BottomSheetDialog show(@NonNull Context context,
			@NonNull Keep keep, @NonNull Keep.Way way,
			@NonNull Picture picture, @NonNull Choice choice,
			@NonNull Runnable gone) {
		return show(context, keep, way, picture, choice, gone, (Time) null);
	}

	/** As above, open at the choice closest to wanted, or at now for null. */
	@NonNull
	static BottomSheetDialog show(@NonNull Context context,
			@NonNull Keep keep, @NonNull Keep.Way way,
			@NonNull Picture picture, @NonNull Choice choice,
			@NonNull Runnable gone, @Nullable Time wanted) {
		return open(context, keep, way, picture, choice, gone, wanted,
				Executors.newSingleThreadExecutor());
	}

	@NonNull
	static BottomSheetDialog show(@NonNull Context context,
			@NonNull Keep keep, @NonNull Keep.Way way,
			@NonNull Picture picture, @NonNull Choice choice,
			@NonNull Runnable gone, @NonNull Executor worker) {
		return open(context, keep, way, picture, choice, gone, null, worker);
	}

	@NonNull
	private static BottomSheetDialog open(@NonNull Context context,
			@NonNull Keep keep, @NonNull Keep.Way way,
			@NonNull Picture picture, @NonNull Choice choice,
			@NonNull Runnable gone, @Nullable Time wanted,
			@NonNull Executor worker) {
		var sheet = new GoBackSheet(context, keep, way, picture, choice,
				gone, wanted, worker);
		sheet.dialog.show();
		return sheet.dialog;
	}

	@NonNull
	@SuppressWarnings("ConstantConditions")
	private <T extends View> T find(int id) {
		return dialog.findViewById(id);
	}

	@NonNull
	private View tile(@NonNull ViewGroup row, @NonNull Keep.Earlier earlier) {
		View tile = LayoutInflater.from(row.getContext())
				.inflate(R.layout.row_go_back, row, false);
		// Wider with larger text, so that no word of the time is split.
		float scale = Math.max(1f,
				context.getResources().getConfiguration().fontScale * .9f);
		tile.getLayoutParams().width = Math.round(
				tile.getLayoutParams().width * scale);
		View shot = tile.findViewById(R.id.earlier_picture);
		shot.getLayoutParams().height = Math.round(
				shot.getLayoutParams().height * scale);
		boolean stood = earlier.stood() >= STOOD_MS;
		tile.findViewById(R.id.earlier_stood)
				.setVisibility(stood ? View.VISIBLE : View.INVISIBLE);
		String time = opened - earlier.when() < 60 * 60 * 1000
				? ago(earlier.when(), true) : at(earlier.when(), opened);
		String when = earlier.left() ? "\u21a9 " +
				context.getString(R.string.go_back_left, time) : time;
		times.add(earlier.left() ? context.getString(R.string.go_back_left,
				time).replace('\n', ' ') : time);
		if (stood && !earlier.left()) {
			long minutes = earlier.stood() / 60000;
			when += "\n" + (minutes < 60
					? context.getString(R.string.go_back_stood_minutes,
							minutes)
					: context.getString(R.string.go_back_stood_hours,
							minutes / 60));
		}
		((TextView) tile.findViewById(R.id.earlier_when)).setText(when);
		tile.setContentDescription(when.replace("\u21a9 ", "")
				.replace('\n', ' '));
		if (earlier.thumb() != null) {
			Bitmap bitmap = BitmapFactory.decodeByteArray(earlier.thumb(), 0,
					earlier.thumb().length);
			((ImageView) tile.findViewById(R.id.earlier_picture))
					.setImageBitmap(bitmap);
		}
		int index = ~tiles.size();
		tiles.add(tile);
		tile.setOnClickListener(v -> {
			if (way.walk() != null) {
				resting = true;
				knob.setValue(present);
				resting = false;
			}
			choose(index);
		});
		return tile;
	}

	private void choose(int choice) {
		chosen = choice;
		update();
		if (!busy) {
			showNext();
		}
	}

	private void update() {
		boolean ofKnob = chosen >= 0;
		String said = ofKnob ? placeSaid(chosen) : times.get(~chosen);
		shownWhen.setText(said);
		// The one that is chosen has the accent, the others none.
		String name = context.getString(R.string.go_back_knob);
		String rests = context.getString(R.string.go_back_knob_rests);
		knob.say(ofKnob ? said : rests,
				ofKnob ? name : name + ", " + rests);
		knob.setThumbTintList(ofKnob ? knobColour : ColorStateList.valueOf(
				MaterialColors.getColor(knob,
						com.google.android.material.R.attr.colorOutline)));
		knob.setTrackActiveTintList(ofKnob ? trackColour
				: knob.getTrackInactiveTintList());
		for (int i = 0; i < tiles.size(); ++i) {
			tiles.get(i).setSelected(i == ~chosen);
		}
		confirm.setEnabled(chosen != present);
	}

	@NonNull
	private String placeSaid(int place) {
		return place >= present ? context.getString(R.string.go_back_now)
				: ago(way.walk().when(place), true);
	}

	// The next upload once the one before is done; what was chosen meanwhile
	// but the last is left out.
	private void showNext() {
		busy = false;
		if (closed || chosen == shown) {
			return;
		}
		busy = true;
		int chosen = this.chosen;
		shown = chosen;
		if (chosen == present) {
			picture.show(null, this::showNext, this::ended);
			return;
		}
		worker.execute(() -> {
			Map<String, byte[]> next;
			try {
				if (chosen < 0) {
					next = keep.picture(way,
							way.earlier().get(~chosen).id());
				} else {
					next = new LinkedHashMap<>(way.present());
					next.putAll(way.walk().to(chosen));
				}
			} catch (IOException | OutOfMemoryError e) {
				main.post(this::showNext);
				return;
			}
			main.post(() -> {
				if (!closed) {
					picture.show(next, this::showNext, this::ended);
				}
			});
		});
	}

	private void ended() {
		dialog.dismiss();
	}

	/**
	 * "9 s ago" within a minute, "2 min 5 s ago" within ten if exact,
	 * "12 min ago" within the hour.
	 */
	@NonNull
	private String ago(long when, boolean exact) {
		long seconds = Math.max(1, (opened - when) / 1000);
		if (seconds < 60) {
			return context.getString(R.string.go_back_seconds_ago, seconds);
		}
		if (seconds < EXACT_S && exact) {
			return context.getString(R.string.go_back_minutes_seconds_ago,
					seconds / 60, seconds % 60);
		}
		return seconds < 60 * 60
				? context.getString(R.string.go_back_minutes_ago,
						seconds / 60)
				: at(when, opened);
	}

	/** The time, with the day where it is not today's. */
	@NonNull
	private String at(long when, long now) {
		return at(context, when, now);
	}

	@NonNull
	static String at(@NonNull Context context, long when, long now) {
		var then = Calendar.getInstance();
		then.setTimeInMillis(when);
		var today = Calendar.getInstance();
		today.setTimeInMillis(now);
		String time = DateFormat.getTimeFormat(context).format(new Date(when));
		if (sameDay(then, today)) {
			return time;
		}
		today.add(Calendar.DAY_OF_YEAR, -1);
		if (sameDay(then, today)) {
			return context.getString(R.string.go_back_yesterday, time);
		}
		today.add(Calendar.DAY_OF_YEAR, -5);
		Locale locale = context.getResources().getConfiguration().locale;
		String day = then.after(today)
				? new SimpleDateFormat("EEE", locale).format(new Date(when))
				: DateFormat.getDateFormat(context).format(new Date(when));
		return day + " " + time;
	}

	private static boolean sameDay(@NonNull Calendar a, @NonNull Calendar b) {
		return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
				a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
	}
}
