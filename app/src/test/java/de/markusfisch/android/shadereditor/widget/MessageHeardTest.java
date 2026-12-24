package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.core.view.ViewCompat;

import com.google.android.material.snackbar.Snackbar;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import de.markusfisch.android.shadereditor.R;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = {23, 35},
		qualifiers = "w360dp-h640dp")
public class MessageHeardTest {
	private int hoveredBelow;

	@Test
	public void theTextIsNotReadThroughAndItIsSaidAtOnce() {
		ActivityController<Activity> controller =
				Robolectric.buildActivity(Activity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		Activity activity = controller.setup().get();
		// A plain screen: the message goes into its content.
		ViewGroup root = activity.findViewById(android.R.id.content);
		// As the code lies under the message.
		View code = new View(activity);
		code.setClickable(true);
		code.setOnHoverListener((view, event) -> {
			++hoveredBelow;
			return true;
		});
		root.addView(code);

		Snackbar bar = Message.make(activity, "a.frag deleted",
				Snackbar.LENGTH_INDEFINITE);
		bar.show();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		TextView text = bar.getView().findViewById(
				com.google.android.material.R.id.snackbar_text);
		float x = text.getWidth() / 2f;
		float y = text.getHeight() / 2f;
		for (View view = text; view != root;
				view = (View) view.getParent()) {
			x += view.getX();
			y += view.getY();
		}
		MotionEvent hover = MotionEvent.obtain(0, 0,
				MotionEvent.ACTION_HOVER_ENTER, x, y, 0);
		hover.setSource(InputDevice.SOURCE_TOUCHSCREEN);
		root.dispatchGenericMotionEvent(hover);
		hover.recycle();

		assertEquals(0, hoveredBelow);
		assertEquals(ViewCompat.ACCESSIBILITY_LIVE_REGION_ASSERTIVE,
				ViewCompat.getAccessibilityLiveRegion(bar.getView()));
	}
}
