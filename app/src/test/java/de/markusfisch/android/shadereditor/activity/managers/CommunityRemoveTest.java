package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.os.Looper;
import android.text.format.Formatter;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.community.CommunityShaders;
import de.markusfisch.android.shadereditor.community.Index;

// Remove all of "On this phone".
@RunWith(RobolectricTestRunner.class)
public class CommunityRemoveTest {
	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;

	@Before
	public void start() {
		// Without it the drawer has no shaders of other people.
		Shadows.shadowOf(RuntimeEnvironment.getApplication())
				.grantPermissions(Manifest.permission.INTERNET);
		screen = screens.build(MainActivity.class).setup();
		idle();
	}

	private static void idle() {
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	private Object library() {
		return ReflectionHelpers.getField(screen.get(), "screen");
	}

	private NavigationDrawer drawer() {
		return ReflectionHelpers.getField(library(), "drawer");
	}

	private static CommunityShaders.Versions tide() {
		Index.Shader shader = new Index.Shader("mira/Tide", "Low tide", "",
				"mira", "MIT", null, List.of(), null, null, new Index.Zip(
				"https://a.test/z.zip", 1, "0".repeat(64)), 0, 0, null, "",
				"", "Tide", "", List.of(), "Tide/main.frag");
		return new CommunityShaders.Versions(shader, false, null, false,
				true, 2048, false, Map.of());
	}

	private static View find(Predicate<View> matches) {
		Object global = ReflectionHelpers.callStaticMethod(
				ReflectionHelpers.loadClass(
						CommunityRemoveTest.class.getClassLoader(),
						"android.view.WindowManagerGlobal"), "getInstance");
		List<View> roots = ReflectionHelpers.getField(global, "mViews");
		for (View root : roots) {
			View found = find(root, matches);
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	private static View find(View view, Predicate<View> matches) {
		if (matches.test(view)) {
			return view;
		} else if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				View found = find(group.getChildAt(i), matches);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	private static View text(Predicate<String> matches) {
		return find(v -> v instanceof TextView text && v.getVisibility() ==
				View.VISIBLE && matches.test(text.getText().toString()));
	}

	@Test
	public void removeAllSaysTheSizeAfterwardsNotInTheMenu() {
		ReflectionHelpers.callInstanceMethod(drawer(), "showLookMenu",
				ClassParameter.from(List.class, List.of(tide())));
		idle();
		assertNotNull(text("Remove all"::equals));

		ReflectionHelpers.callInstanceMethod(drawer(), "removeAll",
				ClassParameter.from(List.class, List.of(tide())));
		idle();
		String size = Formatter.formatShortFileSize(screen.get(), 2048);
		assertNotNull(text(said -> said.startsWith("1 shader removed.") &&
				said.contains(size)));
	}
}
