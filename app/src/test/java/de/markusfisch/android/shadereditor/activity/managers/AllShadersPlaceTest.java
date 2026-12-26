package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.view.View;

import androidx.recyclerview.widget.LinearLayoutManager;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import java.util.Map;

import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.navigation.Kept;
import de.markusfisch.android.shadereditor.navigation.Latest;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.Projects;

// All shaders shows a page at a time: a place beyond the first comes back
// after the end of the process, which takes what was read of the library.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "w411dp-h923dp-port-420dpi")
public class AllShadersPlaceTest extends DrawerOnScreen {
	private static final int PLACE = 75;

	@Test
	public void aPlaceBeyondTheFirstPageComesBack() throws IOException {
		start();
		for (int i = 0; i < 90; ++i) {
			file("s" + i + ".frag", "void main() {}\n", i + 1);
		}
		openDrawer();
		Level all = Level.root(new Projects(screen).libraryKey())
				.enter(Level.ALL);
		browser.go(all);
		work();
		browser.folder().more(all);
		work();
		lay();
		assertTrue(rows().size() > PLACE);
		list().scrollToPositionWithOffset(PLACE, 0);
		lay();
		// The first of the row that has it.
		int place = list().findFirstVisibleItemPosition();
		assertTrue(place > Latest.PAGE);
		// Ended again before the library is read again.
		for (int i = 0; i < 2; ++i) {
			Bundle state = new Bundle();
			controller.pause().stop().saveInstanceState(state).destroy();
			ReflectionHelpers.<Map<?, ?>>getStaticField(Kept.class,
					"PLACES").clear();
			on(screens.build(MainActivity.class).create(state).start()
					.restoreInstanceState(state).postCreate(state).resume()
					.visible());
		}
		openDrawer();
		lay();
		work();
		lay();
		assertEquals(all, browser.level());
		assertEquals(place, list().findFirstVisibleItemPosition());
		// Left and entered again it begins at its first page.
		browser.go(all.up());
		work();
		browser.go(all);
		work();
		assertTrue(rows().size() < PLACE);
	}

	private LinearLayoutManager list() {
		return (LinearLayoutManager) browser.list().getLayoutManager();
	}

	private void lay() {
		View root = screen.getWindow().getDecorView();
		root.measure(View.MeasureSpec.makeMeasureSpec(root.getWidth(),
				View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(
				root.getHeight(), View.MeasureSpec.EXACTLY));
		root.layout(0, 0, root.getWidth(), root.getHeight());
	}
}
