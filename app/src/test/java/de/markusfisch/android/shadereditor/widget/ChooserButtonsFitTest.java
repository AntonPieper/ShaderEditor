package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.text.Layout;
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

// "Add <folder>" of the folder chooser keeps its words whole with large
// text on a narrow screen.
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w360dp-h640dp-xxhdpi", fontScale = 2f)
public class ChooserButtonsFitTest {
	@Test
	public void noWordOfTheButtonsBreaks() {
		Context context = new ContextThemeWrapper(
				RuntimeEnvironment.getApplication(),
				R.style.Theme_ShaderEditor);
		View sheet = LayoutInflater.from(context)
				.inflate(R.layout.sheet_folder_chooser, null);
		Button use = sheet.findViewById(R.id.chooser_use);
		use.setText(context.getString(R.string.library_add_named,
				"ShaderEditor"));
		sheet.measure(View.MeasureSpec.makeMeasureSpec(1080,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(1700,
						View.MeasureSpec.EXACTLY));
		for (int id : new int[]{R.id.chooser_use, R.id.chooser_cancel}) {
			Button button = sheet.findViewById(id);
			Layout layout = button.getLayout();
			CharSequence text = layout.getText();
			for (int line = 1; line < layout.getLineCount(); ++line) {
				int start = layout.getLineStart(line);
				assertTrue("broken inside a word: " + text + " at " + start,
						Character.isWhitespace(text.charAt(start - 1)));
			}
		}
	}
}
