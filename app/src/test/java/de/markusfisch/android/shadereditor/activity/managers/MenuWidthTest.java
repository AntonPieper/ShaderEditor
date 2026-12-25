package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertTrue;

import android.view.View;
import android.widget.PopupWindow;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;

// Large text makes a row of the menu taller, not wider than its words.
@RunWith(RobolectricTestRunner.class)
public class MenuWidthTest {
	@Rule
	public final Screens screens = new Screens();

	private final Object curves = Screens.growTextLinearly();

	@After
	public void end() {
		Screens.growTextAsBefore(curves);
	}

	@Test
	@Config(qualifiers = "en-w1280dp-h800dp-mdpi")
	public void entriesOfOneLineLeaveTheMenuNarrow() {
		RuntimeEnvironment.setFontScale(2);
		var screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		MainActivity activity = screen.get();
		// Only the release's frame opens it: made here as MainActivity does.
		ExtraKeysManager keys =
				ReflectionHelpers.getField(activity, "extraKeysManager");
		MainMenuManager menu = new MainMenuManager(activity,
				ReflectionHelpers.callInstanceMethod(activity,
						"createEditorActions"),
				ReflectionHelpers.callInstanceMethod(activity,
						"createShaderActions",
						ReflectionHelpers.ClassParameter.from(
								ExtraKeysManager.class, keys)),
				ReflectionHelpers.callInstanceMethod(activity,
						"createNavigationActions"),
				ReflectionHelpers.createNullProxy(
						MainMenuManager.Away.class));
		menu.show(activity.findViewById(R.id.menu_btn));
		PopupWindow popup = ReflectionHelpers.getField(menu, "popupWindow");
		View content = popup.getContentView();
		assertTrue(popup.getWidth() + " px for " + content, popup.getWidth() <
				activity.getWindow().getDecorView().getWidth() / 2);
	}
}
