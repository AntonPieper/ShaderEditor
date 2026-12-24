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
import org.robolectric.shadows.ShadowPausedLooper;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.community.CommunityShaders;
import de.markusfisch.android.shadereditor.community.Index;
import de.markusfisch.android.shadereditor.navigation.Others;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;

// Remove and Remove all of "On this phone".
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

	// Runs what the queues post until done.
	private static void until(BooleanSupplier done) {
		ShadowPausedLooper main = (ShadowPausedLooper)
				Shadows.shadowOf(Looper.getMainLooper());
		for (main.idle(); !done.getAsBoolean(); main.idle()) {
			main.poll(0);
		}
	}

	private Object library() {
		return ReflectionHelpers.getField(screen.get(), "screen");
	}

	private NavigationDrawer drawer() {
		return ReflectionHelpers.getField(library(), "drawer");
	}

	private boolean isFileOpen() {
		return ReflectionHelpers.getField(library(), "open")
				instanceof ProjectFile;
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

	// A file of the library, open as a version of the shader.
	private void openTide() {
		Projects projects = new Projects(screen.get());
		until(() -> projects.libraryKey() != null);
		boolean[] written = {false};
		projects.change(projects.libraryKey(), store -> {
			store.write(ProjectPath.of("added.frag"), "void main() {}\n"
					.getBytes(StandardCharsets.UTF_8), null);
			return new ProjectStore.Done(null);
		}, done -> written[0] = true);
		until(() -> written[0]);
		NavigationDrawer.Host host =
				ReflectionHelpers.getField(drawer(), "host");
		host.onOpenFile(projects.libraryKey(), ProjectPath.of("added.frag"),
				false, null, null);
		// The drawer hears of the file too: what it is told stays.
		until(() -> isFileOpen() && ((ProjectFile) ReflectionHelpers
				.getField(library(), "open")).getPath().toString()
				.equals("added.frag"));
		idle();
		ReflectionHelpers.setField(drawer(), "shown",
				new Others.Shown(null, "mira/Tide", null));
	}

	@Test
	public void aTurnKeepsTheMessageAndItsUndoOpensTheShaderAgain() {
		openTide();
		ReflectionHelpers.callInstanceMethod(drawer(), "removeShader",
				ClassParameter.from(CommunityShaders.Versions.class, tide()));
		idle();
		assertTrue(!isFileOpen());
		String said = screen.get().getString(R.string.nav_removed_phone,
				"Low tide");
		assertNotNull(text(said::equals));

		screen.recreate();
		idle();
		assertNotNull(text(said::equals));

		String undo = screen.get().getString(R.string.undo);
		text(undo::equalsIgnoreCase).performClick();
		until(this::isFileOpen);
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
		// TMPDIAG
		Object manager = ReflectionHelpers.callStaticMethod(
				ReflectionHelpers.loadClass(getClass().getClassLoader(),
						"com.google.android.material.snackbar.SnackbarManager"),
				"getInstance");
		for (String field : new String[]{"currentSnackbar", "nextSnackbar"}) {
			Object record = ReflectionHelpers.getField(manager, field);
			Object callback = record == null ? null : ((java.lang.ref.Reference<?>)
					ReflectionHelpers.getField(record, "callback")).get();
			System.out.println("TMPDIAG " + field + " " + record + " " + callback);
		}
		find(v -> {
			if (v instanceof TextView shown) {
				System.out.println("TMPDIAG text " + v.isShown() + " " +
						v.getRootView().getContext() + " " + shown.getText());
			}
			return false;
		});
		System.out.println("TMPDIAG activity " + screen.get() + " size " + size);
		assertNotNull(text(said -> said.startsWith("1 shader removed.") &&
				said.contains(size)));
	}
}
