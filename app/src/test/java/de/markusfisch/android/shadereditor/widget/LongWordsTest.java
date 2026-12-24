package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import de.markusfisch.android.shadereditor.R;

@RunWith(RobolectricTestRunner.class)
public class LongWordsTest {
	private static View inflate(int layout) {
		Context context = new ContextThemeWrapper(
				RuntimeEnvironment.getApplication(),
				R.style.Theme_ShaderEditor);
		return LayoutInflater.from(context).inflate(layout, null);
	}

	private static void measure(View view, int width) {
		view.measure(View.MeasureSpec.makeMeasureSpec(width,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(0,
						View.MeasureSpec.UNSPECIFIED));
		view.layout(0, 0, width, view.getMeasuredHeight());
	}

	private static FindBar replacing(int width, String typed) {
		FindBar bar = (FindBar) inflate(R.layout.find_bar);
		bar.findViewById(R.id.replace_row).setVisibility(View.VISIBLE);
		((EditText) bar.findViewById(R.id.replace_field)).setText(typed);
		measure(bar, width);
		return bar;
	}

	// What UIManager decides by; were it another once the rows stand beside
	// each other, they would change places on every layout.
	@Test
	@Config(qualifiers = "en-w360dp-h640dp-mdpi")
	public void findSaysTheSameStackedHeightBesideAndUnder() {
		FindBar bar = replacing(360, "");
		int under = bar.stackedHeight();
		bar.setOneRow(true);
		measure(bar, 360);
		assertEquals(under, bar.stackedHeight());
	}

	@Test
	@Config(qualifiers = "en-w411dp-h800dp-mdpi")
	public void theHintDecidesTheReplaceRowNotWhatWasTyped() {
		assertEquals(replacing(411, "").getMeasuredHeight(), replacing(411,
				"vec3(0.5, 0.25, 0.125) * brightness + offset")
				.getMeasuredHeight());
	}

	@Test
	@Config(qualifiers = "zh-w360dp-h640dp-mdpi")
	public void textThatBreaksAnywhereWrapsAtItsSize() {
		View row = inflate(R.layout.row_preset);
		TextView name = row.findViewById(R.id.name);
		float size = name.getTextSize();
		name.setText("一二三四五六七八九十".repeat(3));
		measure(row, 360);
		assertEquals(size, name.getTextSize(), 0);
		assertEquals(2, name.getLineCount());
	}
}
