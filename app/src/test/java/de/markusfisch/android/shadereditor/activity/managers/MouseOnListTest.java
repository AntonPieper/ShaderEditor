package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.PointerIcon;
import android.view.View;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Explore;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Tap;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// The mouse over the list of all shaders, which lies over the code.
@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w411dp-h891dp-xhdpi")
public class MouseOnListTest extends DrawerOnScreen {
	// Android asks the views under the pointer from the top one down until
	// one has a sign: the code is asked wherever what covers it has none.
	@Test
	@Config(sdk = 35)
	public void underTheListTheCodeClaimsNoTextSign() throws IOException {
		twoShaders();
		View code = screen.findViewById(R.id.code_view);
		int[] middle = at(code, code.getWidth() / 2, code.getHeight() / 2);
		assertEquals("over the code", icon(PointerIcon.TYPE_TEXT),
				asked(code, middle[0], middle[1]));
		openDrawer();
		View root = screen.getWindow().getDecorView();
		for (int y = 0; y < root.getHeight(); y += 8) {
			assertNull("over the open sheet at " + y,
					asked(code, root.getWidth() / 2, y));
		}
		View tile = shown("b.frag");
		assertEquals("a tile", icon(PointerIcon.TYPE_HAND),
				tile.getPointerIcon());
	}

	@Test
	@Config(sdk = 35)
	public void aLinkRowIsAHandToo() throws IOException {
		twoShaders();
		openDrawer();
		assertEquals(icon(PointerIcon.TYPE_HAND),
				link("Examples").getPointerIcon());
	}

	// The row of a place is used again for the heading over results, which
	// the mouse does not tint.
	@Test
	@Config(sdk = {23, 35})
	public void aPlaceUsedAsAHeadingIsNotHovered() throws IOException {
		twoShaders();
		openDrawer();
		RecyclerView list = ReflectionHelpers.getField(browser, "list");
		View place = link("Examples");
		assertTrue(place.isContextClickable());
		Object holder = list.getChildViewHolder(place);
		Row heading = Explore.heading("x", "Examples", "found");
		ReflectionHelpers.callInstanceMethod(holder, "bind",
				ReflectionHelpers.ClassParameter.from(Item.class,
						new Item(null, -1, false, heading, false, false,
								heading.marks(), Tap.ENTER)));
		assertFalse(place.isClickable());
		assertFalse(place.isContextClickable());
	}

	@Test
	@Config(sdk = {23, 35})
	public void aRightClickOnATileIsHoldingIt() throws IOException {
		twoShaders();
		openDrawer();
		View tile = shown("b.frag");
		assertTrue(tile.performContextClick());
		work();
		assertTrue("choosing",
				screen.findViewById(R.id.choosing_end).isShown());
	}

	// The row in view that leads to the place named name.
	private View link(String name) {
		RecyclerView list = ReflectionHelpers.getField(browser, "list");
		for (int i = 0; i < list.getChildCount(); ++i) {
			TextView said = list.getChildAt(i).findViewById(R.id.place_name);
			if (said != null && name.contentEquals(said.getText())) {
				return list.getChildAt(i);
			}
		}
		throw new AssertionError(name + " is not among " + names());
	}

	private void twoShaders() throws IOException {
		start();
		file("a.frag", "void main() {}\n", 1);
		file("b.frag", "void main() {}\n", 2);
		drawer.openFile(browser.folder().key(),
				ProjectPath.of("a.frag"), null);
		work();
	}

	private PointerIcon icon(int type) {
		return PointerIcon.getSystemIcon(screen, type);
	}

	private static int[] at(View view, int x, int y) {
		int[] at = new int[2];
		view.getLocationInWindow(at);
		return new int[]{at[0] + x, at[1] + y};
	}

	// What view answers with the mouse at x, y of the window.
	private static PointerIcon asked(View view, int x, int y) {
		int[] from = at(view, 0, 0);
		MotionEvent event = MotionEvent.obtain(0, 0,
				MotionEvent.ACTION_HOVER_MOVE, x - from[0], y - from[1], 0);
		event.setSource(InputDevice.SOURCE_MOUSE);
		PointerIcon icon = view.onResolvePointerIcon(event, 0);
		event.recycle();
		return icon;
	}
}
