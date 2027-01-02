package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertNotNull;

import android.app.Activity;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ListView;
import android.widget.TextView;

import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.util.List;
import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;

// The menu of the tuning bar, as a finger has it.
final class TuningMenu {
	private TuningMenu() {
	}

	static void choose(Activity screen, int words, Object... values) {
		ListView list = open(screen);
		int at = find(screen, list, words, values);
		((AdapterView<?>) list).performItemClick(list.getChildAt(at), at,
				list.getItemIdAtPosition(at));
		idle();
	}

	// Once what the screen asked is answered; the menu is closed again.
	static boolean offers(Activity screen, int words, Object... values) {
		ListView list = open(screen);
		boolean on = list.getChildAt(find(screen, list, words, values))
				.isEnabled();
		list.dispatchKeyEvent(new android.view.KeyEvent(
				android.view.KeyEvent.ACTION_DOWN,
				android.view.KeyEvent.KEYCODE_MENU));
		list.dispatchKeyEvent(new android.view.KeyEvent(
				android.view.KeyEvent.ACTION_UP,
				android.view.KeyEvent.KEYCODE_MENU));
		idle();
		return on;
	}

	private static ListView open(Activity screen) {
		screen.findViewById(R.id.tuning_more).performClick();
		idle();
		Screens.settle(screen);
		ListView list = null;
		for (View root : windows()) {
			list = list(root) != null ? list(root) : list;
		}
		assertNotNull("no menu", list);
		return list;
	}

	private static int find(Activity screen, ListView list, int words,
			Object... values) {
		String wanted = screen.getString(words, values);
		for (int i = 0; i < list.getChildCount(); ++i) {
			TextView title = list.getChildAt(i).findViewById(
					androidx.appcompat.R.id.title);
			if (wanted.contentEquals(title.getText())) {
				return i;
			}
		}
		throw new AssertionError("not in the menu: " + wanted);
	}

	private static ListView list(View view) {
		if (view instanceof ListView found && found.isShown()) {
			return found;
		}
		for (int i = 0; view instanceof android.view.ViewGroup group &&
				i < group.getChildCount(); ++i) {
			ListView found = list(group.getChildAt(i));
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	private static List<View> windows() {
		Object global = ReflectionHelpers.callStaticMethod(
				ReflectionHelpers.loadClass(
						TuningMenu.class.getClassLoader(),
						"android.view.WindowManagerGlobal"), "getInstance");
		return new java.util.ArrayList<>(ReflectionHelpers.getField(global,
				"mViews"));
	}

	private static void idle() {
		ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
	}
}
