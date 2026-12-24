package de.markusfisch.android.shadereditor.spike;

import android.app.Activity;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.InputDevice;
import android.view.MotionEvent;

import java.util.ArrayDeque;

// A finger moved by the display's frames, through the activity's own touch
// dispatch, so every run is the same and none lands in another app.
final class Finger {
	// A path in parts of the way from the bar (0) to the top (1): where to,
	// in how many ms.
	private record Gesture(String name, float from, float[] way) {
	}

	private static final Gesture[] ALL = {
			new Gesture("up", 0, new float[]{.8f, 600}),
			new Gesture("back", .85f, new float[]{.05f, 600}),
			new Gesture("half", 0, new float[]{.4f, 400, .4f, 300, .02f, 500}),
			new Gesture("fling", 0, new float[]{.25f, 90}),
			new Gesture("flingback", .85f, new float[]{.6f, 90}),
	};

	private final Activity activity;
	private final SheetSpike sheet;
	private final FrameLog log;
	private final ArrayDeque<Gesture> left = new ArrayDeque<>();
	private String label;

	Finger(Activity activity, SheetSpike sheet, FrameLog log) {
		this.activity = activity;
		this.sheet = sheet;
		this.log = log;
	}

	void run(int rounds, String label) {
		this.label = label;
		for (int i = 0; i < rounds; ++i) {
			left.addAll(java.util.List.of(ALL));
		}
		next();
	}

	private void next() {
		var gesture = left.poll();
		if (gesture == null) {
			log.write(label);
			SheetSpike.log("done " + label);
			return;
		}
		log.start(gesture.name(), sheet.layouts());
		pull(gesture);
	}

	private float y(float part) {
		return sheet.barY() * (1 - part) + sheet.barY() * .08f * part;
	}

	private void pull(Gesture gesture) {
		long down = SystemClock.uptimeMillis();
		send(MotionEvent.ACTION_DOWN, down, down, gesture.from());
		Choreographer.getInstance().postFrameCallback(
				new Choreographer.FrameCallback() {
			@Override
			public void doFrame(long nanos) {
				long now = Math.max(down, nanos / 1000000L);
				float since = now - down;
				float from = gesture.from();
				float[] way = gesture.way();
				for (int i = 0; i < way.length; i += 2) {
					if (since < way[i + 1]) {
						float t = since / way[i + 1];
						// A fling leaves at full speed.
						float eased = way[i + 1] < 200 ? t
								: t * t * (3 - 2 * t);
						send(MotionEvent.ACTION_MOVE, down, now,
								from + (way[i] - from) * eased);
						Choreographer.getInstance().postFrameCallback(this);
						return;
					}
					since -= way[i + 1];
					from = way[i];
				}
				send(MotionEvent.ACTION_UP, down, now, from);
				rest(0);
			}
		});
	}

	// Measured until 15 display frames after it rests: the change to live
	// is in it.
	private void rest(int resting) {
		Choreographer.getInstance().postFrameCallback(nanos -> {
			if (resting < 15) {
				rest(sheet.rests() ? resting + 1 : 0);
				return;
			}
			log.end(sheet.layouts(), sheet.isOpen());
			pause(30);
		});
	}

	private void pause(int count) {
		Choreographer.getInstance().postFrameCallback(nanos -> {
			if (count > 0) {
				pause(count - 1);
			} else {
				next();
			}
		});
	}

	private void send(int action, long down, long now, float part) {
		var event = MotionEvent.obtain(down, now, action,
				activity.getWindow().getDecorView().getWidth() * .3f,
				y(part), 0);
		event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
		activity.dispatchTouchEvent(event);
		event.recycle();
	}
}
