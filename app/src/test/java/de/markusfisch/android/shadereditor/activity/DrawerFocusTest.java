package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Activity;
import android.os.Parcelable;
import android.util.SparseArray;
import android.view.Gravity;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.fragment.app.Fragment;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.widget.TouchThruDrawerLayout;

// Keys in use: whose the focus and the place are on a screen made again.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class DrawerFocusTest {
	private ActivityController<? extends Activity> screen;

	@Before
	public void start() {
		InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
	}

	@After
	public void end() {
		screen.pause().stop().destroy();
	}

	private DrawerLayout layout;
	private View drawer;
	private EditorFragment editor;

	// The editor beside a drawer, and nothing that opens files.
	private void editorMadeAgainWithTheCodeFocused() {
		var controller = Robolectric.buildActivity(AppCompatActivity.class);
		screen = controller;
		AppCompatActivity activity = controller.get();
		activity.setTheme(R.style.Theme_ShaderEditor);
		controller.setup();
		layout = new DrawerLayout(activity);
		layout.setId(R.id.drawer_layout);
		drawer = new View(activity);
		drawer.setFocusable(true);
		layout.addView(drawer, new DrawerLayout.LayoutParams(100,
				DrawerLayout.LayoutParams.MATCH_PARENT, Gravity.START));
		activity.setContentView(layout);
		show(activity, null);
		editor.focusCode();
		assertTrue(code().isFocused());
		show(activity, activity.getSupportFragmentManager()
				.saveFragmentInstanceState(editor));
		// Until its file is open again.
		editor.setCovered(true);
		layout.clearFocus();
		assertFalse(code().isFocused());
	}

	private void show(AppCompatActivity activity, Fragment.SavedState state) {
		editor = new EditorFragment();
		editor.setInitialSavedState(state);
		activity.getSupportFragmentManager().beginTransaction()
				.replace(R.id.drawer_layout, editor).commitNow();
	}

	private View code() {
		return editor.requireView().findViewById(R.id.code_view);
	}

	@Test
	public void theCodeGetsItBackWithItsFile() {
		editorMadeAgainWithTheCodeFocused();
		editor.setCovered(false);
		assertTrue(code().isFocused());
	}

	@Test
	public void theCodeTakesNothingFromTheOpenDrawer() {
		editorMadeAgainWithTheCodeFocused();
		layout.openDrawer(drawer, false);
		assertTrue(drawer.requestFocus());
		editor.setCovered(false);
		assertTrue(drawer.isFocused());
	}

	// As Android asks where a finger comes down beside what had it.
	@Test
	public void theOpenDrawerGetsItBeforeTheContentItHides() {
		InstrumentationRegistry.getInstrumentation().setInTouchMode(true);
		var controller = Robolectric.buildActivity(Activity.class).setup();
		screen = controller;
		var main = new TouchThruDrawerLayout(controller.get());
		View content = new View(controller.get());
		content.setFocusableInTouchMode(true);
		main.addView(content);
		View opened = new View(controller.get());
		opened.setFocusableInTouchMode(true);
		main.addView(opened, new DrawerLayout.LayoutParams(100,
				DrawerLayout.LayoutParams.MATCH_PARENT, Gravity.START));
		controller.get().setContentView(main);
		assertTrue(main.requestFocus());
		assertTrue(content.isFocused());
		main.openDrawer(opened, false);
		assertTrue(main.requestFocus());
		assertTrue(opened.isFocused());
	}

	// The two lists change roles, so by its id one would get the other's.
	@Test
	public void theDrawerAloneKeepsThePlaceOfItsLists() {
		screen = Robolectric.buildActivity(MainActivity.class).setup();
		for (int id : new int[]{R.id.navigation_list,
				R.id.navigation_list_next}) {
			SparseArray<Parcelable> saved = new SparseArray<>();
			screen.get().findViewById(id).saveHierarchyState(saved);
			assertEquals(0, saved.size());
		}
	}
}
