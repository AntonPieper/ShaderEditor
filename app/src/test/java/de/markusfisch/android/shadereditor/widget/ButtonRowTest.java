package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import de.markusfisch.android.shadereditor.R;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class ButtonRowTest {
	private final View row = LayoutInflater.from(new ContextThemeWrapper(
			RuntimeEnvironment.getApplication(), R.style.Theme_ShaderEditor))
			.inflate(R.layout.row_conflict, null);
	private final View yours = row.findViewById(R.id.conflict_yours_card);
	private final View theirs = row.findViewById(R.id.conflict_theirs_card);

	private void lay(String text) {
		for (int id : new int[]{R.id.conflict_yours, R.id.conflict_theirs}) {
			row.<TextView>findViewById(id).setText(text);
		}
		row.measure(View.MeasureSpec.makeMeasureSpec(400,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0,
				View.MeasureSpec.UNSPECIFIED));
		row.layout(0, 0, 400, row.getMeasuredHeight());
	}

	// The second had no width beside the first, and so could not be chosen.
	@Test
	public void twoThatFitShareTheRowAndElseHaveOneEach() {
		for (int again = 0; again < 2; ++again) {
			lay("Keep");
			assertEquals(yours.getWidth(), theirs.getWidth(), 1);
			assertTrue(yours.getWidth() > 150);
			assertEquals(yours.getTop(), theirs.getTop());
			lay("Keep it as it is, with all that you wrote into it");
			assertEquals(yours.getWidth(), theirs.getWidth());
			assertTrue(yours.getWidth() > 350);
			assertTrue(theirs.getTop() >= yours.getBottom());
		}
	}
}
