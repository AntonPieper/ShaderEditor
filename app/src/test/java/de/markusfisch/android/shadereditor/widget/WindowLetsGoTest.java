package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;

import android.Manifest;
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

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;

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

	// The listeners of observer with a field that is of.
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
					if (captured.get(listener) == of) {
						holding.add(field.getName() + " " +
								listener.getClass().getName());
					}
				}
			}
		}
		return holding;
	}
}
