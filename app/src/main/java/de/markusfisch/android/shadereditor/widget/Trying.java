package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.text.format.DateFormat;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModel;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.Tried;

/**
 * What is tried with the shader that runs: another hour, a locked phone,
 * other weather. It lasts over a turn and is kept nowhere. Main thread.
 */
public final class Trying extends ViewModel {
	// Of the hour, each five minutes.
	static final int STEPS = 24 * 12;
	static final int NOW = -1;

	@Nullable
	private Object shader;
	@NonNull
	Set<String> reads = Set.of();
	// Where the hour was put; stepNow() is where it is.
	private int step = NOW;
	boolean locked;
	int kind;
	double[] values = WeatherRow.start(0);
	// The milliseconds from now to there.
	private long moved;
	// The step of the day it was put to, as the clock says it.
	private int put;
	// Brings back what Reset all took.
	@Nullable
	private Runnable back;

	/**
	 * Take which shader runs: what was tried with another one is over;
	 * false for the same one.
	 */
	public boolean of(@NonNull Object shader) {
		if (shader.equals(this.shader)) {
			return false;
		}
		this.shader = shader;
		back = null;
		end();
		return true;
	}

	/** Take which uniforms that can be tried it reads; false as before. */
	public boolean setReads(@NonNull Set<String> reads) {
		boolean other = !reads.equals(this.reads);
		this.reads = reads;
		return other;
	}

	/** Whether there is something to try. */
	public boolean isOffered() {
		return !reads.isEmpty();
	}

	boolean readsHour() {
		return reads.contains("date") || reads.contains("daytime") ||
				reads.contains("utcOffset");
	}

	boolean readsLock() {
		return reads.contains("screenLocked");
	}

	boolean readsWeather() {
		for (String name : reads) {
			if (name.startsWith("weather")) {
				return true;
			}
		}
		return false;
	}

	void end() {
		step = NOW;
		moved = 0;
		locked = false;
		setKind(0);
	}

	/** End it, as Reset all does, which {@link #undoReset} takes back. */
	void reset() {
		int wasStep = step;
		int wasPut = put;
		long wasMoved = moved;
		boolean wasLocked = locked;
		int wasKind = kind;
		// Not written to again: another kind has its own.
		double[] wasValues = values;
		back = () -> {
			step = wasStep;
			put = wasPut;
			moved = wasMoved;
			locked = wasLocked;
			kind = wasKind;
			values = wasValues;
		};
		end();
	}

	void undoReset() {
		if (back != null) {
			back.run();
			back = null;
		}
	}

	/** step: of today, at millis, or NOW. */
	void setHour(int step, long millis) {
		this.step = step;
		moved = step == NOW ? 0 : at(step, millis) - millis;
		put = stepAt(millis + moved);
	}

	/**
	 * Where the hour is at millis: it goes on from where it was put, also
	 * from one the clocks leave out. Or NOW.
	 */
	int stepNow(long millis) {
		return step == NOW ? NOW
				: (step + stepAt(millis + moved) - put + STEPS) % STEPS;
	}

	void setKind(int kind) {
		this.kind = kind;
		values = WeatherRow.start(kind);
	}

	/** Only what the shader reads, as an edit may have ended that. */
	@NonNull
	public Tried now() {
		return Tried.of(readsWeather() ? WeatherRow.weather(kind, values)
						: null, readsHour() ? moved : 0,
				readsLock() && locked);
	}

	public boolean isTried() {
		return now() != Tried.NONE;
	}

	/** Few words for it, or null while nothing is tried. */
	@Nullable
	public String said(@NonNull Context context) {
		var now = now();
		var words = new ArrayList<String>();
		if (now.moved() != 0) {
			long millis = System.currentTimeMillis();
			words.add(time(context, stepNow(millis), millis));
		}
		if (now.locked()) {
			words.add(context.getString(R.string.try_locked));
		}
		if (now.weather() != null) {
			words.add(context.getString(WeatherRow.name(kind)));
		}
		return words.isEmpty() ? null : words.size() == 1
				? context.getString(R.string.tried, words.get(0))
				: context.getString(R.string.tried_several, words.size());
	}

	/** The step of the day millis is in. */
	static int stepAt(long millis) {
		var calendar = Calendar.getInstance();
		calendar.setTimeInMillis(millis);
		return calendar.get(Calendar.HOUR_OF_DAY) * 12 +
				calendar.get(Calendar.MINUTE) / 5;
	}

	// By the calendar, as a day the clocks change has another length. An
	// hour it leaves out is the one after it.
	static long at(int step, long millis) {
		var calendar = Calendar.getInstance();
		calendar.setTimeInMillis(millis);
		calendar.set(Calendar.HOUR_OF_DAY, step / 12);
		calendar.set(Calendar.MINUTE, step % 12 * 5);
		return calendar.getTimeInMillis();
	}

	/** As the phone writes it, of the day of millis. */
	@NonNull
	static String time(@NonNull Context context, int step, long millis) {
		return DateFormat.getTimeFormat(context).format(at(step, millis));
	}
}
