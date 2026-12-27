package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.text.LineBreaker;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;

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

	// As the text styles of the app break lines: the name is cut once, in
	// its middle, and the view has nothing left to cut.
	@Test
	public void aNameThatRunsOnKeepsItsEndAtEveryWidth() {
		for (String name : new String[]{
				"Slowlymovingcloudsoverthesleepingcityatnightandmore.frag",
				"a-lighthouse-in-the-storm-with-a-very-long-name.frag",
				"\u05e9\u05dc\u05d5\u05dd\u05e2\u05d5\u05dc\u05dd"
						.repeat(6) + ".frag",
				"\u5f69\u8272\u7684\u6ce2\u6d6a".repeat(8) + ".frag",
				"\ud83c\udf0a sea ".repeat(8) + ".frag"}) {
			FileNameView view = new FileNameView(
					RuntimeEnvironment.getApplication());
			view.setTextSize(TypedValue.COMPLEX_UNIT_PX, SIZE);
			view.setBreakStrategy(LineBreaker.BREAK_STRATEGY_HIGH_QUALITY);
			view.setEllipsize(TextUtils.TruncateAt.END);
			view.setMaxLines(2);
			view.setWraps(true);
			view.setLayoutParams(new ViewGroup.LayoutParams(
					ViewGroup.LayoutParams.MATCH_PARENT,
					ViewGroup.LayoutParams.WRAP_CONTENT));
			for (int width = 150; width < widthOf(name); width += 5) {
				view.setName(name);
				view.measure(View.MeasureSpec.makeMeasureSpec(width,
								View.MeasureSpec.EXACTLY),
						View.MeasureSpec.makeMeasureSpec(0,
								View.MeasureSpec.UNSPECIFIED));
				String at = width + ": " + view.getText();
				assertTrue(at, view.getLineCount() <= 2);
				assertEquals(at, 0, view.getLayout().getEllipsisCount(
						view.getLineCount() - 1));
				assertTrue(at, view.getText().toString().endsWith(".frag"));
			}
		}
	}
}
