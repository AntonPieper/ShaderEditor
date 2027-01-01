package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.app.Dialog;
import android.graphics.Typeface;
import android.os.Looper;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.RecyclerView;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.editor.Text;

// Go to beside the keyboard, in the large text and the smallest window.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = {23, 35},
		qualifiers = "w360dp-h640dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class GoToSheetFitTest {
	// The status bar, and a keyboard with its row of words.
	private static final int BAR = 24;
	private static final int UPRIGHT = 290;
	private static final int SIDEWAYS = 200;
	private static final String LONG =
			"(position, octaves, lacunarity, gain)";

	@Rule
	public final Screens screens = new Screens();

	private final List<GoToSheet.Row> gone = new ArrayList<>();
	private float font = 1.3f;
	private RecyclerView list;
	private EditText field;
	private View container;

	@Test
	public void threeNamesShowOverTheKeyboardAndTheListGoesToItsEnd() {
		show(360, 640 - UPRIGHT);
		assertEquals("Functions", said(0));
		assertTrue(whole() + " names in " + list.getHeight() + " under " +
				field.getHeight(), whole() >= 3);
		assertTheEndIsReached();
	}

	@Test
	@Config(qualifiers = "w640dp-h360dp-land-mdpi")
	public void sidewaysTooWhereTheHeadingsGiveWay() {
		show(640, 360 - SIDEWAYS);
		assertEquals("call0", said(0));
		assertTrue(whole() + " names in " + list.getHeight() + " under " +
				field.getHeight(), whole() >= 3);
		assertTheEndIsReached();
		// No heading says where these are from.
		assertEquals(List.of("noise()", "lib/noise.glsl"), lines(last()));
		// The keyboard goes: they are back.
		layout(640, 360);
		list.scrollToPosition(0);
		layout(640, 360);
		assertEquals("Functions", said(0));
	}

	@Test
	public void typingShowsTheBestMatchFirstAndTheKeyGoesThere() {
		show(360, 640 - UPRIGHT);
		list.scrollToPosition(last());
		layout(360, 640 - UPRIGHT);
		field.setText("noise");
		layout(360, 640 - UPRIGHT);
		assertEquals(List.of("noise()", "lib/noise.glsl"), lines(0));
		assertEquals("noise(), Line 7, lib/noise.glsl", list
				.findViewHolderForAdapterPosition(0).itemView
				.getContentDescription().toString());
		field.onEditorAction(EditorInfo.IME_ACTION_GO);
		assertEquals("noise", gone.get(0).name());
		assertFalse(ShadowDialog.getLatestDialog().isShowing());
	}

	// Text has no real width on the 23 of the JVM.
	@Test
	@Config(sdk = 35)
	public void aLongSignatureLeavesItsFileInSight() {
		assertTheFileIsSeen(1);
	}

	@Test
	@Config(sdk = 35)
	public void aLongSignatureLeavesItsFileInSightInLargeText() {
		assertTheFileIsSeen(1.3f);
	}

	private void assertTheFileIsSeen(float font) {
		this.font = font;
		show(360, 640 - UPRIGHT);
		field.setText("fbm");
		layout(360, 640 - UPRIGHT);
		// Of the open file the signature has both lines.
		List<String> own = lines(0);
		assertEquals(own.toString(), 2, own.size());
		assertTrue(own.toString(), own.get(0).startsWith("fbmWarped(pos"));
		List<String> included = lines(1);
		assertEquals(included.toString(), 2, included.size());
		assertTrue(included.toString(), included.get(0).startsWith(
				"fbmRidged(pos") && included.get(0).endsWith("\u2026"));
		assertEquals("lib/noise.glsl", included.get(1));
	}

	// What is seen of a row's name and file, line by line.
	private List<String> lines(int position) {
		ViewGroup row = (ViewGroup) list.findViewHolderForAdapterPosition(
				position).itemView;
		List<String> lines = new ArrayList<>();
		for (TextView text : texts(row)) {
			if (!text.isShown() || text.getId() == R.id.go_to_line) {
				continue;
			}
			Layout layout = text.getLayout();
			for (int i = 0; i < Math.min(layout.getLineCount(),
					text.getMaxLines()); ++i) {
				lines.add(layout.getText().subSequence(layout.getLineStart(i),
						layout.getLineEnd(i)).toString()
						.replace("\uFEFF", "").trim());
			}
		}
		return lines;
	}

	private static List<TextView> texts(ViewGroup group) {
		List<TextView> texts = new ArrayList<>();
		for (int i = 0; i < group.getChildCount(); ++i) {
			if (group.getChildAt(i) instanceof TextView text) {
				texts.add(text);
			} else if (group.getChildAt(i) instanceof ViewGroup inner) {
				texts.addAll(texts(inner));
			}
		}
		return texts;
	}

	private void show(int width, int height) {
		RuntimeEnvironment.setFontScale(font);
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		List<GoToSheet.Row> rows = new ArrayList<>();
		rows.add(row(GoToSheet.Row.Kind.HEADING, null, "Functions", "", -1));
		for (int i = 0; i < 20; ++i) {
			rows.add(row(GoToSheet.Row.Kind.DECLARATION, null, "call" + i,
					"", i));
		}
		rows.add(row(GoToSheet.Row.Kind.DECLARATION, null, "fbmWarped",
				LONG, 20));
		rows.add(row(GoToSheet.Row.Kind.HEADING, null, "Values", "", -1));
		rows.add(row(GoToSheet.Row.Kind.DECLARATION, null, "noises", "", 30));
		rows.add(row(GoToSheet.Row.Kind.HEADING, "a/lib/noise.glsl",
				"lib/noise.glsl", "", -1));
		rows.add(row(GoToSheet.Row.Kind.DECLARATION, "a/lib/noise.glsl",
				"fbmRidged", LONG, 2));
		rows.add(row(GoToSheet.Row.Kind.DECLARATION, "a/lib/noise.glsl",
				"noise", "()", 6));
		new GoToSheet(activity, rows, "a/", Text.of("void main() {}\n"),
				Typeface.MONOSPACE, gone::add).show();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		Dialog dialog = ShadowDialog.getLatestDialog();
		list = dialog.findViewById(R.id.go_to_list);
		field = dialog.findViewById(R.id.go_to_field);
		container = (View) dialog.findViewById(com.google.android.material.R
				.id.design_bottom_sheet).getParent();
		layout(width, height);
	}

	private static GoToSheet.Row row(GoToSheet.Row.Kind kind, String file,
			String name, String parameters, int line) {
		return new GoToSheet.Row(kind, file, name, parameters, line);
	}

	// The window as the keyboard leaves it, below the status bar. The sheet
	// asks for another height and look by what it got, which the window
	// gives it as it does on a device.
	private void layout(int width, int height) {
		container.getLayoutParams().width = width;
		container.getLayoutParams().height = height - BAR;
		container.requestLayout();
		Shadows.shadowOf(Looper.getMainLooper()).runToEndOfTasks();
		assertEquals(height - BAR, container.getHeight());
		assertTrue(((View) list.getParent()).getHeight() <= height - BAR);
	}

	private int last() {
		return list.getAdapter().getItemCount() - 1;
	}

	// The names that are wholly in sight.
	private int whole() {
		int whole = 0;
		for (int i = list.getChildCount(); i-- > 0; ) {
			View row = list.getChildAt(i);
			if (row.findViewById(R.id.go_to_name) != null &&
					row.getTop() >= 0 && row.getBottom() <= list.getHeight()) {
				++whole;
			}
		}
		return whole;
	}

	private void assertTheEndIsReached() {
		int height = container.getHeight();
		list.scrollBy(0, 100000);
		assertFalse(list.canScrollVertically(1));
		View row = list.findViewHolderForAdapterPosition(last()).itemView;
		int[] at = new int[2];
		int[] top = new int[2];
		row.getLocationInWindow(at);
		container.getLocationInWindow(top);
		assertTrue(at[1] - top[1] + row.getHeight() <= height);
	}

	private String said(int position) {
		View row = list.findViewHolderForAdapterPosition(position).itemView;
		TextView name = row.findViewById(R.id.go_to_name);
		return (name != null ? name : (TextView) row).getText().toString();
	}
}
