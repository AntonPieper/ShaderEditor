package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;

import android.Manifest;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;

// The window outlives a screen made again: nothing on it may hold the one
// that ended.
@RunWith(RobolectricTestRunner.class)
public class WindowLetsGoTest {
	@Rule
	public final Screens screens = new Screens();

	@Test
	public void theEndedScreenIsNotHeld() throws ReflectiveOperationException {
		var screen = screens.build(MainActivity.class).setup().visible();
		Screens.awaitFirstFile(screen);
		MainActivity activity = screen.get();
		// As after the engine's permission was refused.
		ReflectionHelpers.callStaticMethod(ContextEngineHost.class, "refused",
				ReflectionHelpers.ClassParameter.from(
						androidx.activity.ComponentActivity.class, activity),
				ReflectionHelpers.ClassParameter.from(String.class,
						Manifest.permission.CAMERA),
				ReflectionHelpers.ClassParameter.from(Runnable.class,
						(Runnable) () -> {
						}),
				ReflectionHelpers.ClassParameter.from(Runnable.class,
						(Runnable) () -> {
						}));
		ViewTreeObserver observer =
				activity.getWindow().getDecorView().getViewTreeObserver();

		screen.pause().stop().destroy();

		assertEquals(List.of(), holding(observer, activity));
	}

	@Test
	public void whatWaitsForTheFocusGoesWithItsViews() {
		var screen = screens.build(MainActivity.class).setup().visible();
		Screens.awaitFirstFile(screen);
		MainActivity activity = screen.get();
		ViewGroup content = activity.findViewById(android.R.id.content);
		ViewTreeObserver observer = content.getViewTreeObserver();
		View view = new View(activity);
		content.addView(view);
		int before = waiting(observer);
		SoftKeyboard.whenWindowFocused(view, () -> {
		});
		SoftKeyboard.keepClosed(activity.getWindow(),
				activity.findViewById(R.id.main_layout));
		assertEquals(before + 2, waiting(observer));

		// As the window kept for the next screen is cleared by it, after
		// this one ended.
		screen.pause().stop().destroy();
		content.removeAllViews();

		assertEquals(before, waiting(observer));
	}

	private static int waiting(ViewTreeObserver observer) {
		Iterable<?> listeners = ReflectionHelpers.getField(observer,
				"mOnWindowFocusListeners");
		int count = 0;
		for (Object ignored : listeners == null ? List.of() : listeners) {
			++count;
		}
		return count;
	}

	// The listeners of observer with a field that is of, or that is
	// something with such a field, as a sheet of the screen is.
	private static List<String> holding(ViewTreeObserver observer, Object of)
			throws ReflectiveOperationException {
		List<String> holding = new ArrayList<>();
		for (Field field : ViewTreeObserver.class.getDeclaredFields()) {
			field.setAccessible(true);
			Object listeners = Modifier.isStatic(field.getModifiers()) ? null
					: field.get(observer);
			if (listeners != null && !(listeners instanceof Iterable<?>) &&
					listeners.getClass().getName().contains("CopyOnWrite")) {
				listeners = ReflectionHelpers.getField(listeners, "mData");
			}
			if (!(listeners instanceof Iterable<?> all)) {
				continue;
			}
			for (Object listener : all) {
				for (Field captured : listener.getClass().getDeclaredFields()) {
					captured.setAccessible(true);
					if (holds(captured.get(listener), of)) {
						holding.add(field.getName() + " " +
								listener.getClass().getName());
					}
				}
			}
		}
		return holding;
	}

	private static boolean holds(Object held, Object of)
			throws ReflectiveOperationException {
		if (held == of) {
			return true;
		}
		if (held == null || !held.getClass().getName().startsWith(
				"de.markusfisch.")) {
			return false;
		}
		for (Field field : held.getClass().getDeclaredFields()) {
			field.setAccessible(true);
			if (field.get(held) == of) {
				return true;
			}
		}
		return false;
	}
}
