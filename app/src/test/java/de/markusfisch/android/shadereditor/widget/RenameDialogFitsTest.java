package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.DialogInterface;
import android.graphics.Rect;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;

// A phone held sideways has no height to spare, less with large letters.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class,
		qualifiers = "w800dp-h336dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class RenameDialogFitsTest {
	@Rule
	public final Screens screens = new Screens();

	@Test
	public void theButtonsStayWithAMessageAboveTheName() {
		RuntimeEnvironment.setFontScale(2);
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		RenameDialog.Shown shown = RenameDialog.show(activity,
				R.string.nav_rename, R.string.nav_rename, "surf.frag",
				name -> null, activity.getString(R.string.nav_reading_by),
				null, name -> {
				});
		shown.holdRoom();
		shown.note(R.string.nav_name_becomes, "surf.frag", null);
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
		for (int which : new int[]{DialogInterface.BUTTON_NEGATIVE,
				DialogInterface.BUTTON_POSITIVE}) {
			View button = dialog.getButton(which);
			Rect seen = new Rect();
			// A button wholly cut away leaves the rect as it would lie.
			assertTrue(button.getGlobalVisibleRect(seen));
			assertEquals(button.getHeight(), seen.height());
		}
	}

	// The added ending and what the older shader needs, both whole.
	@Test
	@Config(qualifiers = "w360dp-h640dp-xhdpi")
	public void twoNotesUnderTheNameAreRead() {
		RuntimeEnvironment.setFontScale(1.3f);
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		RenameDialog.Shown shown = RenameDialog.show(activity,
				R.string.nav_rename, R.string.nav_rename, "dots.vert",
				name -> null, null, null, name -> {
				});
		shown.note(R.string.nav_new_vertex_needs, "other.frag",
				activity.getString(R.string.nav_name_becomes, "other.vert"));
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
		TextView line = dialog.findViewById(
				com.google.android.material.R.id.textinput_helper_text);
		Rect seen = new Rect();
		assertTrue(line.getGlobalVisibleRect(seen));
		assertEquals(line.getHeight(), seen.height());
		assertTrue(line.getLineCount() > 1);
		for (int i = 0; i < line.getLineCount(); ++i) {
			assertEquals(0, line.getLayout().getEllipsisCount(i));
		}
		assertTrue(line.getLayout().getHeight() <= line.getHeight());
	}
}
