package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.text.Layout;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.RecyclerView;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// The real row at phone width.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, application = Application.class, qualifiers = "w360dp-h640dp")
public class FileRowLayoutTest {
	@Rule
	public final Screens screens = new Screens();

	private static FileRow.Entry entry(String path, boolean selected) {
		return new FileRow.Entry(ProjectPath.of(path), path, selected, false, false);
	}

	// A row that has nothing to read and offers no "+".
	static RowFiles files() {
		return new RowFiles(new RowFiles.Host() {
			@Override
			public void showImage(@NonNull ProjectPath path) {
			}

			@Override
			public void add(@NonNull String path) {
			}
		});
	}

	private FrameLayout root;
	private FileRow row;

	// The row laid out widthDp wide, with a jump's key back where back.
	private void lay(int widthDp, boolean back, boolean adds,
			FileRow.Entry... files) {
		// Created, so that a Button is the Material one, as in the app.
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		Context context = controller.create().get();
		root = new FrameLayout(context);
		LayoutInflater.from(context).inflate(R.layout.file_row, root);
		row = new FileRow(root);
		RowFiles of = files();
		ReflectionHelpers.setField(of, "adds", adds);
		row.show(List.of(files), of);
		row.setReading(true);
		if (back) {
			row.showBack("Line 25", "Line 25", () -> {
			});
		}
		layout(widthDp);
	}

	private void layout(int widthDp) {
		int width = Math.round(widthDp * density());
		root.measure(View.MeasureSpec.makeMeasureSpec(width,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
		root.layout(0, 0, width, root.getMeasuredHeight());
	}

	private float density() {
		return root.getResources().getDisplayMetrics().density;
	}

	private RecyclerView list() {
		return root.findViewById(R.id.file_row_files);
	}

	private List<String> onScreen() {
		List<String> names = new ArrayList<>();
		for (int i = 0; i < list().getChildCount(); ++i) {
			names.add(((TextView) list().getChildAt(i)).getText().toString());
		}
		return names;
	}

	@Test
	public void theFilesAndPlusAreOnTheScreen() {
		lay(360, false, true, entry("main.frag", false),
				entry("fbm.glsl", true));
		// A shader needs no ending, and "+" is a sign with its word spoken.
		assertEquals(List.of("main", "fbm.glsl", ""), onScreen());
		View add = list().getChildAt(2);
		assertEquals("New file here", add.getContentDescription());
		assertTrue(add.getWidth() >= 48 * density() &&
				add.getHeight() >= 40 * density() &&
				add.getRight() <= list().getWidth());
		assertEquals("main.frag", list().getChildAt(0)
				.getContentDescription());
		assertTrue(list().getChildAt(1).isSelected());
	}

	// One file is no row, but one with "+" beside it is.
	@Test
	public void aProjectOfOneFileOffersPlus() {
		lay(360, false, false, entry("main.frag", true));
		assertFalse(row.shows());
		lay(360, false, true, entry("main.frag", true));
		assertTrue(row.shows());
	}

	// Only what shows has views, and the file in the editor shows.
	@Test
	public void fiveThousandFilesHaveTheViewsOfAFew() {
		FileRow.Entry[] files = new FileRow.Entry[5000];
		for (int i = 0; i < files.length; ++i) {
			files[i] = entry("s" + i + ".frag", i == 4000);
		}
		lay(360, false, true, files);
		assertTrue(onScreen().size() < 20);
		assertTrue(onScreen().contains("s4000"));
	}

	// Robolectric cuts no text on Android 6.
	@Test
	@Config(sdk = 35)
	public void aLongNameIsCutInTheMiddleAtALargeFont() {
		RuntimeEnvironment.setFontScale(2);
		lay(360, false, false, entry("main.frag", false),
				entry("the_very_long_name_of_an_include_file.glsl", true));
		TextView name = (TextView) list().getChildAt(
				list().getChildCount() - 1);
		Layout text = name.getLayout();
		assertEquals(1, text.getLineCount());
		assertTrue("in the middle", text.getEllipsisStart(0) > 0 &&
				text.getEllipsisStart(0) + text.getEllipsisCount(0) <
						text.getText().length());
	}

	// A view newly selected tells a screen reader so, and it says the name
	// again: the file that stays the open one keeps its view.
	@Test
	public void theOpenFileStaysOnItsViewAsFilesComeAndGo() {
		lay(360, false, false, entry("a.frag", false), entry("b.frag", false),
				entry("main.frag", true));
		View open = list().getChildAt(2);
		RowFiles of = ReflectionHelpers.getField(row, "files");
		row.show(List.of(entry("main.frag", true)), of);
		layout(360);
		row.show(List.of(entry("a.frag", false), entry("b.frag", false),
				entry("c.frag", false), entry("main.frag", true)), of);
		layout(360);
		assertSame(open, list().getChildAt(3));
	}

	// After a jump, the files keep room to be read and tapped.
	@Test
	public void theFilesKeepRoomBesideTheKeyBack() {
		for (int widthDp : new int[]{360, 220}) {
			lay(widthDp, true, true, entry("Sunset/main.frag", true),
					entry("fbm.glsl", false));
			assertTrue(list().getWidth() >= 96 * density() &&
					list().getRight() <= root.getWidth());
		}
	}
}
