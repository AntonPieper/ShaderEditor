package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.text.Layout;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import de.markusfisch.android.shadereditor.R;

// The buttons at the end of a sheet keep their words whole with large text
// on a narrow screen.
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w360dp-h640dp-xxhdpi", fontScale = 2f)
public class SheetButtonsFitTest {
	private final Context context = new ContextThemeWrapper(
			RuntimeEnvironment.getApplication(), R.style.Theme_ShaderEditor);

	@Test
	public void theFolderChooser() {
		View sheet = inflate(R.layout.sheet_folder_chooser);
		((Button) sheet.findViewById(R.id.chooser_use)).setText(
				context.getString(R.string.library_add_named, "ShaderEditor"));
		assertWhole(sheet, R.id.chooser_use, R.id.chooser_cancel);
	}

	@Test
	public void theNewSheet() {
		assertWhole(inflate(R.layout.sheet_new), R.id.new_create,
				R.id.new_cancel);
	}

	@Test
	public void theImageSheet() {
		assertWhole(inflate(R.layout.sheet_image), R.id.image_rename,
				R.id.image_delete, R.id.image_insert);
	}

	@Test
	public void theSheetOfANewerZip() {
		for (String language : new String[]{"en", "de", "ru", "uk", "zh-rCN",
				"zh-rTW"}) {
			RuntimeEnvironment.setQualifiers("+" + language);
			for (int word : new int[]{R.string.library_update_now,
					R.string.zip_take_older, R.string.zip_new_folder}) {
				View sheet = inflate(R.layout.sheet_zip_update);
				((Button) sheet.findViewById(R.id.library_apply)).setText(
						RuntimeEnvironment.getApplication().getString(word));
				assertWhole(sheet, R.id.library_apply, R.id.library_cancel);
			}
		}
	}

	// The open shader's two buttons, at the narrowest screen.
	@Test
	public void shareAndUpdateWallpaper() throws Exception {
		var fit = Class.forName("de.markusfisch.android.shadereditor" +
				".activity.managers.SheetPath").getDeclaredMethod("fitLarge",
				FittingLinearLayout.class);
		fit.setAccessible(true);
		for (String language : new String[]{"en", "de", "ru", "uk", "zh-rCN",
				"zh-rTW"}) {
			RuntimeEnvironment.setQualifiers(
					language + "-w320dp-h640dp-xxhdpi");
			View sheet = LayoutInflater.from(new ContextThemeWrapper(
					RuntimeEnvironment.getApplication(),
					R.style.Theme_ShaderEditor))
					.inflate(R.layout.sheet_rest, null);
			sheet.<FittingLinearLayout>findViewById(R.id.sheet_large)
					.setFits(row -> {
						try {
							return (Boolean) fit.invoke(null, row);
						} catch (ReflectiveOperationException e) {
							throw new AssertionError(e);
						}
					});
			for (int word : new int[]{R.string.update_wallpaper,
					R.string.update_lock_screen}) {
				((Button) sheet.findViewById(R.id.sheet_wallpaper))
						.setText(word);
				assertWholeIn(sheet, 960, R.id.sheet_share,
						R.id.sheet_wallpaper);
			}
		}
	}

	private View inflate(int layout) {
		return LayoutInflater.from(context).inflate(layout, null);
	}

	private static void assertWhole(View sheet, int... ids) {
		assertWholeIn(sheet, 1080, ids);
	}

	private static void assertWholeIn(View sheet, int width, int... ids) {
		// Android 6 doubles the 14 sp of a button; the Android the test
		// runs on would grow large text by less.
		float doubled = 2 * 14 * 3;
		for (int id : ids) {
			((Button) sheet.findViewById(id))
					.setTextSize(TypedValue.COMPLEX_UNIT_PX, doubled);
		}
		sheet.measure(View.MeasureSpec.makeMeasureSpec(width,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(1700,
						View.MeasureSpec.EXACTLY));
		for (int id : ids) {
			Layout layout = ((Button) sheet.findViewById(id)).getLayout();
			CharSequence text = layout.getText();
			for (int line = 1; line < layout.getLineCount(); ++line) {
				int start = layout.getLineStart(line);
				assertTrue("broken inside a word: " + text + " at " + start,
						Character.isWhitespace(text.charAt(start - 1)));
			}
		}
	}
}
