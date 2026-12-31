package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;

import androidx.core.widget.NestedScrollView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

import java.time.Duration;

// A sheet that gets lower, as when the keyboard comes over a turned
// screen: the field stays in view, also once all scrolling is done.
@RunWith(RobolectricTestRunner.class)
public class SheetColumnTurnTest {
	@Test
	public void theFocusedFieldStaysInViewAsTheSheetGetsLower() {
		var activity = Robolectric.buildActivity(Activity.class).setup().get();
		var content = new LinearLayout(activity);
		content.setOrientation(LinearLayout.VERTICAL);
		content.addView(new View(activity), size(200));
		var field = new EditText(activity);
		content.addView(field, size(100));
		content.addView(new View(activity), size(300));
		var scroll = new NestedScrollView(activity);
		scroll.addView(content);
		var column = new SheetColumn(activity);
		column.addView(scroll, new LinearLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
		column.addView(new View(activity), size(50));
		activity.setContentView(column);
		field.requestFocus();
		// The screen's own layouts first.
		shadowOf(Looper.getMainLooper()).idle();

		layOut(column, 600);
		// A scroll view animates only a while after its last scroll.
		shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
		layOut(column, 170);
		for (int frame = 0; frame < 30; ++frame) {
			shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
			scroll.computeScroll();
		}

		// Where the scroll view stands over the field's lower end.
		assertEquals(field.getBottom() - scroll.getHeight(),
				scroll.getScrollY());
	}

	// As when the keyboard goes again.
	@Test
	public void aPictureMadeLowerIsAsHighAsBeforeOnceTheSheetIs() {
		var activity = Robolectric.buildActivity(Activity.class).setup().get();
		var content = new LinearLayout(activity);
		content.setOrientation(LinearLayout.VERTICAL);
		content.addView(new View(activity), size(100));
		var picture = new PhotoView(activity, null);
		picture.setTag("fits");
		picture.show(Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888),
				0, null);
		content.addView(picture, size(ViewGroup.LayoutParams.WRAP_CONTENT));
		var scroll = new NestedScrollView(activity);
		scroll.addView(content);
		var column = new SheetColumn(activity);
		column.addView(scroll, new LinearLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
		column.addView(new View(activity), size(50));

		layOut(column, 600);
		int before = picture.getHeight();
		layOut(column, 300);
		assertEquals(150, picture.getHeight());
		layOut(column, 600);
		assertEquals(before, picture.getHeight());
	}

	private static LinearLayout.LayoutParams size(int height) {
		return new LinearLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT, height);
	}

	private static void layOut(View view, int height) {
		view.measure(View.MeasureSpec.makeMeasureSpec(400,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(height,
						View.MeasureSpec.EXACTLY));
		view.layout(0, 0, 400, height);
	}
}
