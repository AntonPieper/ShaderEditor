package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;

import java.util.ArrayList;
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

	// Code in the comment a file starts with is no part of its sentences.
	@Test
	public void codeInAFilesCommentStandsOnItsOwn() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		ShaderEditorApp.preferences.init(activity);
		new DocsSheet(activity, new DocsSheet.Content("noise.glsl",
				"noise.glsl", "Call it so:\n```\nfloat n = noise(p);\n```",
				null, null, null, null, null), null, null).show();
		Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
		ViewGroup content = ShadowDialog.getLatestDialog()
				.findViewById(R.id.docs_content);
		List<String> texts = new ArrayList<>();
		collect(content, texts);
		assertTrue(texts.toString(), texts.contains("Call it so:") &&
				texts.contains("float n = noise(p);"));
	}

	private static void collect(View view, List<String> texts) {
		if (view.getVisibility() != View.VISIBLE) {
			return;
		} else if (view instanceof TextView text) {
			texts.add(text.getText().toString().trim());
		} else if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				collect(group.getChildAt(i), texts);
			}
		}
	}

	private static int top(ViewGroup content, View view) {
		Rect rect = new Rect(0, 0, view.getWidth(), view.getHeight());
		content.offsetDescendantRectToMyCoords(view, rect);
		return rect.top;
	}
}
