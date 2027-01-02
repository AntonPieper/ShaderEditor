package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.slider.Slider;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;

// A track of colours lies where Material's own would: the same ends, the
// same gap beside the thumb, held or not.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "w360dp-h640dp-xxhdpi",
		sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ColourTrackTest {
	@Rule
	public final Screens screens = new Screens();

	@Test
	public void paintedWhereMaterialPaintsIts() {
		LinearLayout column = column();
		Slider plain = new Slider(column.getContext());
		SpokenSlider coloured = new SpokenSlider(column.getContext());
		coloured.setColours(Color.RED, Color.BLUE);
		for (Slider slider : new Slider[]{plain, coloured}) {
			slider.setValueTo(100);
			slider.setTrackStopIndicatorSize(0);
			column.addView(slider);
		}
		idle();

		for (float value : new float[]{0, 1, 2, 35, 98, 99, 100}) {
			plain.setValue(value);
			coloured.setValue(value);
			assertEquals("at " + value, painted(plain), painted(coloured));
		}
		plain.setValue(50);
		coloured.setValue(50);
		hold(plain);
		hold(coloured);
		assertEquals("held", painted(plain), painted(coloured));
	}

	@Test
	public void theColoursRunFromEndToEnd() {
		LinearLayout column = column();
		SpokenSlider slider = new SpokenSlider(column.getContext());
		slider.setValueTo(100);
		slider.setTrackStopIndicatorSize(0);
		slider.setColours(Color.RED, Color.BLUE);
		column.addView(slider);
		idle();
		slider.setValue(50);

		Bitmap picture = draw(slider);
		int y = slider.getHeight() / 2;
		int start = slider.getTrackSidePadding();
		int end = start + slider.getTrackWidth() - 1;
		assertNear(Color.RED, picture.getPixel(start, y));
		assertNear(Color.BLUE, picture.getPixel(end, y));

		slider.setColours(Color.GREEN, Color.GREEN);
		assertNear(Color.GREEN, draw(slider).getPixel(end, y));
	}

	private LinearLayout column() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		LinearLayout column = new LinearLayout(activity);
		column.setOrientation(LinearLayout.VERTICAL);
		activity.setContentView(column);
		return column;
	}

	private static void hold(View view) {
		long now = SystemClock.uptimeMillis();
		MotionEvent down = MotionEvent.obtain(now, now,
				MotionEvent.ACTION_DOWN, view.getWidth() / 2f,
				view.getHeight() / 2f, 0);
		view.onTouchEvent(down);
		down.recycle();
		idle();
	}

	// The middle row, a mark for each painted point.
	private static String painted(Slider slider) {
		Bitmap picture = draw(slider);
		StringBuilder row = new StringBuilder();
		for (int x = 0; x < picture.getWidth(); ++x) {
			row.append(Color.alpha(picture.getPixel(x,
					picture.getHeight() / 2)) > 127 ? '#' : '.');
		}
		return row.toString();
	}

	private static Bitmap draw(View view) {
		Bitmap picture = Bitmap.createBitmap(view.getWidth(), view.getHeight(),
				Bitmap.Config.ARGB_8888);
		view.draw(new Canvas(picture));
		return picture;
	}

	private static void assertNear(int expected, int actual) {
		assertEquals(Color.red(expected), Color.red(actual), 4);
		assertEquals(Color.green(expected), Color.green(actual), 4);
		assertEquals(Color.blue(expected), Color.blue(actual), 4);
	}

	private static void idle() {
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}
}
