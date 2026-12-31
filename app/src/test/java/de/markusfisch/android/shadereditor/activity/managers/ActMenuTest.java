package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.ListPopupWindow;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.util.List;

import de.markusfisch.android.shadereditor.R;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class ActMenuTest {
	// Android ends no exit transition that had no frame before its window
	// went, and the menu's window then keeps the screen for good.
	@Test
	public void aMenuDismissedAsItsScreenGoesIsGoneWithIt() {
		ActivityController<AppCompatActivity> controller =
				Robolectric.buildActivity(AppCompatActivity.class);
		AppCompatActivity activity = controller.get();
		activity.setTheme(R.style.Theme_ShaderEditor);
		controller.setup();
		View anchor = new View(activity);
		activity.setContentView(anchor, new FrameLayout.LayoutParams(100, 100));
		idle();
		ListPopupWindow menu = ActMenu.show(anchor, List.of(List.of(
				new Act("Rename", R.drawable.ic_edit, () -> {
				}))),
				() -> {
				});
		idle();
		View window = menu.getListView().getRootView();
		assertTrue(window.isAttachedToWindow());

		menu.dismiss();
		controller.pause().stop().destroy();
		idle();

		assertFalse(window.isAttachedToWindow());
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}
}
