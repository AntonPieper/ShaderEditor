package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;

import android.graphics.Rect;
import android.view.View;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import de.markusfisch.android.shadereditor.R;

// The rows behind the three dots, scrolled, stay in their sheet: above it
// stand the arrow and the folder. The page clips none of its children, and
// what a phone draws then, the JVM does not: so the clip is asked for.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w320dp-h480dp-xhdpi", fontScale = 2f)
public class SheetRowsClippedTest extends DrawerOnScreen {
	@Test
	public void theScrolledRowsAreClippedToTheirView() {
		start();
		screen.findViewById(R.id.bar_names).performClick();
		work();
		screen.findViewById(R.id.sheet_more).performClick();
		work();
		View scroll = screen.findViewById(R.id.sheet_scroll);
		assertEquals(new Rect(0, 0, scroll.getWidth(), scroll.getHeight()),
				scroll.getClipBounds());
	}
}
