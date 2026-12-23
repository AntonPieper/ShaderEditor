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

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// The real row at phone width.
@RunWith(RobolectricTestRunner.class)
// Names have the width they have on a phone.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application.class, qualifiers = "w360dp-h640dp")
public class FileRowLayoutTest {
	@Rule
	public final Screens screens = new Screens();

	private static FileRow.Entry entry(String path, boolean selected) {
		return new FileRow.Entry(ProjectPath.of(path), path, selected, false);
	}

	private FrameLayout root;

	// The row laid out widthDp wide, with a jump's key back where back.
	private void lay(int widthDp, boolean back, FileRow.Entry... files) {
		// Created, so that a Button is the Material one, as in the app.
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		Context context = controller.create().get();
		root = new FrameLayout(context);
		LayoutInflater.from(context).inflate(R.layout.file_row, root);
		FileRow row = new FileRow(root);
		row.show(List.of(files), path -> {
		});
		row.setReading(true);
		if (back) {
			row.showBack("Line 25", "Line 25", () -> {
			});
		}
		int width = Math.round(widthDp * density());
		root.measure(View.MeasureSpec.makeMeasureSpec(width,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
		root.layout(0, 0, width, root.getMeasuredHeight());
	}

	private float density() {
		return root.getResources().getDisplayMetrics().density;
	}

	private TextView name(int group) {
		return (TextView) ((ViewGroup) root.findViewById(group)).getChildAt(0);
	}

	private View scroll() {
		return (View) root.findViewById(R.id.file_row_others).getParent();
	}

	// The first of the names that scroll has to show as a whole.
	private TextView second() {
		TextView name = name(R.id.file_row_others);
		Rect place = new Rect(0, 0, name.getWidth(), name.getHeight());
		root.offsetDescendantRectToMyCoords(name, place);
		View scroll = scroll();
		assertTrue("name has a width", name.getWidth() > 0);
		assertTrue("name ends at " + place.right + ", its place at " +
						scroll.getRight() + " of " + root.getWidth(),
				place.right <= scroll.getRight() &&
						scroll.getRight() <= root.getWidth());
		return name;
	}

	private static void assertCutInTheMiddle(TextView name) {
		Layout text = name.getLayout();
		assertEquals(1, text.getLineCount());
		assertTrue("cut", text.getEllipsisCount(0) > 0);
		assertTrue("in the middle", text.getEllipsisStart(0) > 0 &&
				text.getEllipsisStart(0) + text.getEllipsisCount(0) <
						text.getText().length());
	}

	@Test
	public void theSecondFileIsOnTheScreen() {
		lay(360, false, entry("main.frag", false), entry("fbm.glsl", true));
		second();
	}

	@Test
	public void aLongNameIsCutInTheMiddleAtALargeFont() {
		RuntimeEnvironment.setFontScale(2);
		lay(360, false, entry("Sunset/main.frag", false),
				entry("the_very_long_name_of_an_include.glsl", true));
		assertCutInTheMiddle(second());
	}

	// After a jump, the other files keep room to be read and tapped.
	private void othersKeepRoom(float font, String shader, int widthDp) {
		RuntimeEnvironment.setFontScale(font);
		lay(widthDp, true, entry(shader, true), entry("fbm.glsl", false),
				entry("noise.glsl", false));
		float shows = (scroll().getRight() - scroll().getLeft()) / density();
		assertTrue(shows + " dp", shows >= 48 &&
				scroll().getRight() <= root.getWidth());
		second();
	}

	@Test
	public void aLongShaderNameLeavesTheOthersRoom() {
		othersKeepRoom(1, "a_rather_long_shader_name.frag", 360);
		assertCutInTheMiddle(name(R.id.file_row_first));
	}

	@Test
	public void theShaderNameGivesWayAtALargeFont() {
		othersKeepRoom(2, "Sunset/main.frag", 360);
		assertCutInTheMiddle(name(R.id.file_row_first));
	}

	@Test
	public void theOthersKeepRoomInASplitScreen() {
		othersKeepRoom(1, "Sunset/main.frag", 220);
	}

	// A shader's name with room for it is whole.
	@Test
	public void aShaderNameWithRoomIsWhole() {
		lay(360, true, entry("Sunset/main.frag", true),
				entry("fbm.glsl", false));
		assertEquals(0, name(R.id.file_row_first).getLayout()
				.getEllipsisCount(0));
	}

	// On Android 6 a scroll view does not tell its child the width.
	@Test
	@Config(sdk = 23)
	@GraphicsMode(GraphicsMode.Mode.LEGACY)
	public void onAndroid6TheNamesAreNoWiderThanWhatShows() {
		lay(200, false, entry("main.frag", true), entry("fbm.glsl", false));
		assertTrue(scroll().getWidth() > 0);
		assertTrue(name(R.id.file_row_others).getMaxWidth() <=
				scroll().getWidth());
	}
}
