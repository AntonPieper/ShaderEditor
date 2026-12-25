package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.os.Looper;
import android.view.View;

import androidx.drawerlayout.widget.DrawerLayout;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.util.ReflectionHelpers;

import de.markusfisch.android.shadereditor.R;

@RunWith(RobolectricTestRunner.class)
public class DrawerTurnPlaceTest extends DrawerOnScreen {
	// As after a turn: the level is restored, "Reading" is laid out, and
	// then the folder is read.
	@Test
	public void thePlaceComesBackOnceTheFolderIsRead() throws Exception {
		start();
		for (int i = 0; i < 90; ++i) {
			file("many/s" + (100 + i) + ".frag", "void main() {}\n", 1);
		}
		DrawerLayout layout = screen.findViewById(R.id.drawer_layout);
		layout.openDrawer((View) screen.findViewById(R.id.navigation_drawer),
				false);
		work();
		enter("many");
		RecyclerView list = ReflectionHelpers.getField(browser, "list");
		list.scrollBy(0, 2500);
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		GridLayoutManager grid = (GridLayoutManager) list.getLayoutManager();
		int first = grid.findFirstCompletelyVisibleItemPosition();
		assertTrue("scrolled " + first, first > 0);
		Bundle state = new Bundle();
		browser.save(state);
		browser.restore(state);
		browser.folder().forget();
		assertTrue(browser.isRestoring());
		list.measure(View.MeasureSpec.makeMeasureSpec(list.getWidth(),
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(list.getHeight(),
						View.MeasureSpec.EXACTLY));
		list.layout(list.getLeft(), list.getTop(), list.getRight(),
				list.getBottom());

		work();

		assertEquals(first, grid.findFirstCompletelyVisibleItemPosition());
	}
}
