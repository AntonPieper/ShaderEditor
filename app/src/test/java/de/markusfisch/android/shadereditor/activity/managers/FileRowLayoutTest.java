package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.graphics.Rect;
import android.text.Layout;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// The real row at phone width.
@RunWith(RobolectricTestRunner.class)
// Names have the width they have on a phone.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, application = Application.class, qualifiers = "w360dp-h640dp")
public class FileRowLayoutTest {
	private static FileRow.Entry entry(String path, boolean selected) {
		return new FileRow.Entry(ProjectPath.of(path), path, selected, false);
	}

	// The first of the names that scroll, the row laid out; it has to show
	// as a whole.
	private static TextView second(String first, String second) {
		// Created, so that a Button is the Material one, as in the app.
		var controller = Robolectric.buildActivity(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		Context context = controller.create().get();
		FrameLayout root = new FrameLayout(context);
		LayoutInflater.from(context).inflate(R.layout.file_row, root);
		FileRow row = new FileRow(root);
		row.show(List.of(entry(first, false), entry(second, true)),
				path -> {
				});
		row.setReading(true);

		int width = context.getResources().getDisplayMetrics().widthPixels;
		root.measure(View.MeasureSpec.makeMeasureSpec(width,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
		root.layout(0, 0, width, root.getMeasuredHeight());

		ViewGroup others = root.findViewById(R.id.file_row_others);
		TextView name = (TextView) others.getChildAt(0);
		Rect place = new Rect(0, 0, name.getWidth(), name.getHeight());
		root.offsetDescendantRectToMyCoords(name, place);
		View scroll = (View) others.getParent();
		assertTrue("name has a width", name.getWidth() > 0);
		assertTrue("name ends at " + place.right + ", its place at " +
						scroll.getRight() + " of " + width,
				place.right <= scroll.getRight() && scroll.getRight() <= width);
		return name;
	}

	@Test
	public void theSecondFileIsOnTheScreen() {
		second("main.frag", "fbm.glsl");
	}

	@Test
	public void aLongNameIsCutInTheMiddleAtALargeFont() {
		RuntimeEnvironment.setFontScale(2);
		Layout text = second("Sunset/main.frag",
				"the_very_long_name_of_an_include.glsl").getLayout();
		assertEquals(1, text.getLineCount());
		assertTrue("cut", text.getEllipsisCount(0) > 0);
		assertTrue("in the middle", text.getEllipsisStart(0) > 0 &&
				text.getEllipsisStart(0) + text.getEllipsisCount(0) <
						text.getText().length());
	}
}
