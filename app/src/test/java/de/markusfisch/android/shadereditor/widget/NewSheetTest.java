package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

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

import java.lang.reflect.Proxy;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application.class, qualifiers = "w360dp-h640dp")
public class NewSheetTest {
	@Rule
	public final Screens screens = new Screens();

	// Each kind named by words, or as the app names it for none.
	private void assertWhole(List<String> words) {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		new NewSheet(controller.setup().get(), NewSheet.Kind.LIBRARY,
				(NewSheet.Listener) Proxy.newProxyInstance(
						NewSheetTest.class.getClassLoader(),
						new Class<?>[]{NewSheet.Listener.class},
						(proxy, method, args) -> null)).showFolder();
		ViewGroup kinds = ShadowDialog.getLatestDialog().findViewById(
				R.id.new_kind);
		for (int i = 0; i < words.size(); ++i) {
			((TextView) kinds.getChildAt(i)).setText(words.get(i));
		}
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		assertEquals(4, kinds.getChildCount());
		for (int i = 0; i < 4; ++i) {
			TextView kind = (TextView) kinds.getChildAt(i);
			String word = kind.getText().toString();
			assertTrue(word, kind.getWidth() >= kind.getPaint()
					.measureText(word) && kind.getLeft() >= 0 &&
					kind.getRight() <= kinds.getWidth());
			assertEquals(word, 0, kind.getLayout().getEllipsisCount(0));
			assertEquals(View.VISIBLE, kind.getVisibility());
		}
	}

	@Test
	@Config(qualifiers = "+ru")
	public void everyKindIsWholeInTheLongestLanguages() {
		assertWhole(List.of());
	}

	@Test
	public void everyKindIsWholeAtTheLargestFont() {
		RuntimeEnvironment.setFontScale(2);
		assertWhole(List.of("Шейдер", "Библиотека", "Пустой файл", "Папка"));
		assertWhole(List.of("Shader", "Bibliothek", "Leere Datei", "Ordner"));
	}
}
