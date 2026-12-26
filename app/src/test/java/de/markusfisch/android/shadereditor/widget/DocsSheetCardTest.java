package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;

import androidx.appcompat.app.AppCompatActivity;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;

import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;

// Look up of a name: what one came for before what can be done with it.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "w360dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class DocsSheetCardTest {
	@Rule
	public final Screens screens = new Screens();

	@Test
	public void theSignatureAndTheCommentStandBeforeTheButtons() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		ShaderEditorApp.preferences.init(activity);
		DocsSheet sheet = new DocsSheet(activity, new DocsSheet.Content("fbm",
				"Function", "Four octaves of value noise.",
				"float fbm(vec2 p)", null, null, null, null), null, null);
		sheet.setActions("Definition", () -> {
		}, () -> {
		}, () -> {
		}, null);
		sheet.show();
		Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
		ViewGroup content = ShadowDialog.getLatestDialog()
				.findViewById(R.id.docs_content);

		int top = -1;
		for (int id : List.of(R.id.docs_word, R.id.docs_kind, R.id.docs_code,
				R.id.docs_text, R.id.docs_actions)) {
			View part = content.findViewById(id);
			assertTrue(activity.getResources().getResourceEntryName(id),
					top(content, part) > top);
			top = top(content, part);
		}
		// Side by side as far as they fit, not all under each other.
		assertEquals(top(content, content.findViewById(R.id.docs_go_to)),
				top(content, content.findViewById(R.id.docs_uses)));
	}

	private static int top(ViewGroup content, View view) {
		Rect rect = new Rect(0, 0, view.getWidth(), view.getHeight());
		content.offsetDescendantRectToMyCoords(view, rect);
		return rect.top;
	}
}
