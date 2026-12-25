package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.util.TypedValue;
import android.view.View;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

@RunWith(RobolectricTestRunner.class)
public class FileNameViewTest {
	private static final float SIZE = 28;

	private static FileNameView twoLines(String name, int width) {
		FileNameView view = new FileNameView(
				RuntimeEnvironment.getApplication());
		view.setTextSize(TypedValue.COMPLEX_UNIT_PX, SIZE);
		view.setMaxLines(2);
		view.setTwoLines(true);
		view.setName(name);
		view.measure(View.MeasureSpec.makeMeasureSpec(width,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(0,
						View.MeasureSpec.UNSPECIFIED));
		return view;
	}

	private static int widthOf(String text) {
		FileNameView view = twoLines(text, 2000);
		return (int) Math.ceil(view.getPaint().measureText(text)) + 1;
	}

	@Test
	public void aNameALittleTooWideIsSetSmallerAndNotBroken() {
		String name = "Slowlymovingclouds";
		FileNameView view = twoLines(name, widthOf(name) * 9 / 10);
		assertEquals(name, view.getText().toString());
		assertTrue(view.getTextSize() < SIZE);
	}

	@Test
	public void aNameFarTooWideTakesBothLines() {
		String name = "Slowlymovingcloudsoverthesleepingcityatnight.frag";
		FileNameView view = twoLines(name, widthOf(name) / 4);
		String[] lines = view.getText().toString().split("\n");
		assertEquals(2, lines.length);
		assertTrue(lines[1], lines[1].contains("\u2026"));
		assertTrue(lines[1], lines[1].endsWith(".frag"));
		assertEquals(SIZE, view.getTextSize(), 0);
	}
}
