package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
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
import de.markusfisch.android.shadereditor.widget.ButtonRow;

/**
 * The sheet "go back": a knob over the last seconds, under it the earlier
 * pictures. The picture stands while it is open and shows what the knob or
 * a tapped one says, one upload at a time, so that a fast finger never
 * queues more. Nothing changes until "go on from here"; the sheet goes as
 * the app is left or the screen turns. Main thread only.
 */
final class GoBackSheet {
	// From here on a picture is one where somebody stopped.
	private static final long STOOD_MS = 5 * 60 * 1000;

	/** Shows a picture, and ends showing any. */
	interface Picture {
		/** done once it is on the way to the screen, ended if the engine
		 *  stops showing it. */
		void show(@NonNull Map<String, byte[]> picture,
				@NonNull Runnable done, @NonNull Runnable ended);

		void end();
	}

	/** What "go on from here" was asked for; said names it. */
	interface Choice {
		void earlier(int id, @NonNull String said);

		void seconds(int place, @NonNull String said);
	}

	private final Context context;
	private final Keep keep;
	private final Keep.Way way;
	private final Picture picture;
	private final Handler main = new Handler(Looper.getMainLooper());
	private final Executor worker;
	private final BottomSheetDialog dialog;
	private final TextView shownWhen;
	private final Slider knob;
	private final View confirm;
	private final List<View> tiles = new ArrayList<>();
	private final int present;
	// What is chosen: an earlier picture, -1 for none, else the place.
	private int chosen = -1;
	private int place;
	// What the screen shows, or is about to.
	private int shownChosen = -1;
	private int shownPlace;
	private boolean busy;
	private boolean closed;
	private boolean confirmed;

	private GoBackSheet(@NonNull Context context, @NonNull Keep keep,
			@NonNull Keep.Way way, @NonNull Picture picture,
			@NonNull Choice choice, @NonNull Runnable gone,
			@NonNull Executor worker) {
		this.worker = worker;
		this.context = context;
		this.keep = keep;
		this.way = way;
		this.picture = picture;
		present = way.walk() != null ? way.walk().count() : 0;
		place = present;
		shownPlace = present;
		dialog = new BottomSheetDialog(context);
		dialog.setContentView(R.layout.sheet_go_back);
		shownWhen = find(R.id.go_back_shown);
		knob = find(R.id.go_back_knob);
		confirm = find(R.id.go_back_confirm);
		long now = System.currentTimeMillis();
		((ButtonRow) find(R.id.go_back_buttons)).setGravity(Gravity.CENTER);

		View seconds = find(R.id.go_back_seconds);
		if (way.walk() == null) {
			seconds.setVisibility(View.GONE);
		} else {
			knob.setValueTo(present);
			knob.setStepSize(1);
			knob.setValue(present);
			knob.setLabelFormatter(value -> placeSaid((int) value,
					System.currentTimeMillis()));
			((TextView) find(R.id.go_back_oldest))
					.setText(ago(way.walk().when(0), now));
			knob.addOnChangeListener((slider, value, fromUser) -> {
				place = (int) value;
				chosen = -1;
				changed();
			});
		}

		ViewGroup row = find(R.id.go_back_pictures);
		for (var earlier : way.earlier()) {
			row.addView(tile(row, earlier, now));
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
			if (chosen >= 0) {
				var earlier = way.earlier().get(chosen);
				choice.earlier(earlier.id(),
						at(earlier.when(), System.currentTimeMillis()));
			} else {
				choice.seconds(place, ago(way.walk().when(place),
						System.currentTimeMillis()));
			}
		});
		// As the app is left, or the screen turns.
		DefaultLifecycleObserver leaving = new DefaultLifecycleObserver() {
			@Override
			public void onPause(@NonNull LifecycleOwner owner) {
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
		update();
		// Also so that the engine says when it can no longer show one.
		busy = true;
		picture.show(way.present(), this::showNext, this::ended);
	}

	/** gone: the sheet was closed without going back. */
	@NonNull
	static BottomSheetDialog show(@NonNull Context context,
			@NonNull Keep keep, @NonNull Keep.Way way,
			@NonNull Picture picture, @NonNull Choice choice,
			@NonNull Runnable gone) {
		return show(context, keep, way, picture, choice, gone,
				Executors.newSingleThreadExecutor());
	}

	@NonNull
	static BottomSheetDialog show(@NonNull Context context,
			@NonNull Keep keep, @NonNull Keep.Way way,
			@NonNull Picture picture, @NonNull Choice choice,
			@NonNull Runnable gone, @NonNull Executor worker) {
		var sheet = new GoBackSheet(context, keep, way, picture, choice,
				gone, worker);
		sheet.dialog.show();
		return sheet.dialog;
	}

	@NonNull
	@SuppressWarnings("ConstantConditions")
	private <T extends View> T find(int id) {
		return dialog.findViewById(id);
	}

	@NonNull
	private View tile(@NonNull ViewGroup row, @NonNull Keep.Earlier earlier,
			long now) {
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
		String when = earlier.left()
				? "\u21a9 " + context.getString(R.string.go_back_left,
						at(earlier.when(), now))
				: now - earlier.when() < 60 * 60 * 1000
				? ago(earlier.when(), now) : at(earlier.when(), now);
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
		int index = tiles.size();
		tiles.add(tile);
		tile.setOnClickListener(v -> {
			chosen = index;
			place = present;
			if (way.walk() != null) {
				knob.setValue(present);
				// Setting it took the choice back.
				chosen = index;
			}
			changed();
		});
		return tile;
	}

	private void changed() {
		update();
		if (!busy) {
			showNext();
		}
	}

	private void update() {
		long now = System.currentTimeMillis();
		String said;
		if (chosen >= 0) {
			var earlier = way.earlier().get(chosen);
			String at = at(earlier.when(), now);
			said = earlier.left()
					? context.getString(R.string.go_back_left_at, at) : at;
		} else {
			said = placeSaid(place, now);
		}
		shownWhen.setText(said);
		ViewCompat.setStateDescription(knob, said);
		for (int i = 0; i < tiles.size(); ++i) {
			tiles.get(i).setBackgroundResource(i == chosen
					? R.drawable.state_running : 0);
			tiles.get(i).setSelected(i == chosen);
		}
		confirm.setEnabled(chosen >= 0 || place < present);
	}

	@NonNull
	private String placeSaid(int place, long now) {
		return place >= present ? context.getString(R.string.go_back_now)
				: ago(way.walk().when(place), now);
	}

	// The next upload once the one before is done; what was chosen meanwhile
	// but the last is left out.
	private void showNext() {
		busy = false;
		if (closed || chosen == shownChosen && place == shownPlace) {
			return;
		}
		busy = true;
		int chosen = this.chosen;
		int place = this.place;
		shownChosen = chosen;
		shownPlace = place;
		worker.execute(() -> {
			Map<String, byte[]> next;
			try {
				if (chosen >= 0) {
					next = keep.picture(way,
							way.earlier().get(chosen).id());
				} else if (place >= present) {
					next = way.present();
				} else {
					next = new LinkedHashMap<>(way.present());
					next.putAll(way.walk().to(place));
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

	/** "9 s ago" within a minute, then as the app says ages. */
	@NonNull
	private String ago(long when, long now) {
		long seconds = Math.max(1, (now - when) / 1000);
		return seconds < 60
				? context.getString(R.string.go_back_seconds_ago, seconds)
				: seconds < 60 * 60
				? ChangeTimes.ago(context, when, now).toString()
				: at(when, now);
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
