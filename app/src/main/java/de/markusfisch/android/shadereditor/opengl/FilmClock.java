package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.core.util.Supplier;

// The time pictures are drawn at, in nanoseconds: the host's, less what was
// cut off of it while a film was made. In a film no picture is later than
// MOST after the one before, counted from when it was wanted, as one that
// rests comes as late as it likes. What was cut off stays so: time never
// jumps, nor goes back. Any thread asks; the one that draws goes on.
final class FilmClock {
	private static final long SECOND = 1000000000L;
	private static final long MOST = SECOND / 30;
	// Under this share of the real speed it is slow.
	private static final float SLOW = .8f;

	private final Supplier<Float> refreshRate;
	private int limit;
	private long cut;
	// What was cut off before this film.
	private long cutBefore;
	// When the last picture was drawn, by the host's clock.
	private long last;
	// The time of the last picture in the film, and what rested since.
	private long taken;
	private boolean starts;
	private boolean films;
	// When the next picture was asked for first, and when it is due anyway.
	private long asked = Change.NEVER;
	private long due = Long.MIN_VALUE;
	// The one of these for the picture that is being drawn.
	private boolean draws;
	private long wanted;
	private float pace = 1;
	private long lag;
	// Over a second or more, how slow it is.
	private boolean slow;
	private long real;
	private long filmed;

	// refreshRate: that of the screen now. Any thread.
	FilmClock(@NonNull Supplier<Float> refreshRate) {
		this.refreshRate = refreshRate;
	}

	// A film of what is drawn begins with the next picture it takes.
	synchronized void start() {
		starts = true;
	}

	synchronized void end() {
		starts = films = slow = false;
		pace = 1;
		lag = real = filmed = 0;
	}

	// The most pictures a second, 0 for any.
	synchronized void setLimit(int limit) {
		this.limit = limit;
	}

	// The longest step. A limit waits for a picture of the screen, whose own
	// rate Android changes as it likes.
	private long most() {
		if (limit == 0) {
			return MOST;
		}
		float rate = refreshRate.get();
		return Math.max(MOST, (long) (SECOND *
				Math.ceil(rate / limit - .1) / rate));
	}

	// Something changed at now: a picture is wanted from then on.
	synchronized void ask(long now) {
		asked = Math.min(asked, now);
	}

	// The picture drawn last stands until due, if nothing is asked for.
	synchronized void rest(long due) {
		this.due = due;
	}

	// Before anything is read for a picture.
	synchronized void begin() {
		wanted = Math.min(asked, due);
		asked = Change.NEVER;
		draws = true;
	}

	// The time at now, which is not before the last picture.
	synchronized long at(long now) {
		return films ? Math.min(now - cut, Math.max(last - cut,
				taken + rested(now) + most())) : now - cut;
	}

	private long rested(long now) {
		return Math.max(last, Math.min(now,
				draws ? wanted : Math.min(asked, due))) - last;
	}

	// The picture is drawn at now; it moves until rest() says other.
	synchronized void draw(long now) {
		long at = at(now);
		lag = now - cut - at;
		if (films) {
			taken += rested(now);
			long step = now - last;
			pace = step > 0 ? (step - lag) / (float) step : 1;
			real += step;
			filmed += step - lag;
			if (real >= SECOND) {
				slow = filmed < SLOW * real;
				real = filmed = 0;
			}
		}
		cut += lag;
		last = now;
		draws = false;
		due = Long.MIN_VALUE;
	}

	// The picture drawn last is in the film.
	synchronized void take() {
		taken = last - cut;
		if (starts) {
			starts = false;
			films = true;
			cutBefore = cut;
		}
	}

	// That of the picture drawn last.
	synchronized long last() {
		return last - cut;
	}

	// What was cut off before the picture drawn last, since the one before.
	synchronized long lag() {
		return lag;
	}

	// How much of the time since then the film has, 1 where nothing is cut.
	synchronized float pace() {
		return pace;
	}

	// What was cut off since the film began; 0 without one.
	synchronized long late() {
		return films ? cut - cutBefore : 0;
	}

	synchronized boolean isSlow() {
		return slow;
	}
}
