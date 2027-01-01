package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.app.Dialog;
import android.graphics.Typeface;
import android.os.Looper;
import android.view.View;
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

	@Rule
	public final Screens screens = new Screens();

	private final List<GoToSheet.Row> gone = new ArrayList<>();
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
		assertEquals("noise()\nlib/noise.glsl", said(last()));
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
		assertEquals("noise()\nlib/noise.glsl", said(0));
		assertEquals("noise(), Line 7, lib/noise.glsl", list
				.findViewHolderForAdapterPosition(0).itemView
				.getContentDescription().toString());
		field.onEditorAction(EditorInfo.IME_ACTION_GO);
		assertEquals("noise", gone.get(0).name());
		assertFalse(ShadowDialog.getLatestDialog().isShowing());
	}

	private void show(int width, int height) {
		RuntimeEnvironment.setFontScale(1.3f);
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		List<GoToSheet.Row> rows = new ArrayList<>();
		rows.add(row(GoToSheet.Row.Kind.HEADING, null, "Functions", "", -1));
		for (int i = 0; i < 20; ++i) {
			rows.add(row(GoToSheet.Row.Kind.DECLARATION, null, "call" + i,
					"", i));
		}
		rows.add(row(GoToSheet.Row.Kind.HEADING, null, "Values", "", -1));
		rows.add(row(GoToSheet.Row.Kind.DECLARATION, null, "noises", "", 30));
		rows.add(row(GoToSheet.Row.Kind.HEADING, "a/lib/noise.glsl",
				"lib/noise.glsl", "", -1));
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
