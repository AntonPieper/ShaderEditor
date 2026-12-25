package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertEquals;

import android.app.Activity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;

// A drag on the ruler writes a longer number into the field: the ruler must
// stay where the finger is.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "en-w800dp-h360dp-land-mdpi")
public class TuningDragTest {
	@Test
	public void aLongerNumberLeavesTheRulerUnderTheFinger() {
		RuntimeEnvironment.setFontScale(2);
		Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
		activity.setTheme(R.style.Theme_ShaderEditor);
		FrameLayout frame = new FrameLayout(activity);
		activity.setContentView(frame);
		LayoutInflater.from(activity).inflate(R.layout.tuning_bar, frame);
		View bar = frame.findViewById(R.id.tuning_bar);
		bar.setVisibility(View.VISIBLE);
		View ruler = bar.findViewById(R.id.tuning_ruler);
		EditText value = bar.findViewById(R.id.tuning_value);
		List<String> moved = new ArrayList<>();
		for (int width = 480; width <= 1280; ++width) {
			value.setText("0.50");
			layout(frame, width);
			Object row = ruler.getParent();
			List<Integer> got = new ArrayList<>();
			ruler.setOnTouchListener((v, e) -> {
				got.add(e.getActionMasked());
				return true;
			});
			long t = android.os.SystemClock.uptimeMillis();
			int[] at = new int[2];
			int[] origin = new int[2];
			ruler.getLocationInWindow(at);
			frame.getLocationInWindow(origin);
			frame.dispatchTouchEvent(MotionEvent.obtain(t, t,
					MotionEvent.ACTION_DOWN, at[0] - origin[0] + 5,
					at[1] - origin[1] + 5, 0));
			value.setText("-1000.55");
			layout(frame, width);
			if (ruler.getParent() != row) {
				moved.add(width + (got.contains(MotionEvent.ACTION_CANCEL)
						? "(cancelled)" : ""));
			}
			frame.dispatchTouchEvent(MotionEvent.obtain(t, t,
					MotionEvent.ACTION_CANCEL, 0, 0, 0));
		}
		assertEquals("widths where the ruler jumps rows mid-drag", "[]",
				moved.toString());
	}

	private static void layout(View frame, int width) {
		frame.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY));
		frame.layout(0, 0, width, 360);
	}
}
