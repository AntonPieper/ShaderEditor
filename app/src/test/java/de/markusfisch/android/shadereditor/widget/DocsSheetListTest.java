package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.RecyclerView;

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
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;

// Look up of a file of many functions.
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application.class, qualifiers = "w360dp-h640dp")
public class DocsSheetListTest {
	@Rule
	public final Screens screens = new Screens();

	private static void idle() {
		Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
	}

	@Test
	public void onlyTheRowsInViewAreMadeAndTheLastIsReached() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		ShaderEditorApp.preferences.init(activity);
		List<DocsSheet.Function> functions = IntStream.range(0, 3000)
				.mapToObj(i -> new DocsSheet.Function("Function " + i + ".",
						"float f" + i + "(float x)"))
				.collect(Collectors.toList());

		new DocsSheet(activity, new DocsSheet.Content("a.glsl", "a.glsl",
				null, null, null, null, null, null, functions), null, null)
				.show();
		idle();
		View root = ShadowDialog.getLatestDialog().getWindow()
				.getDecorView();
		List<String> made = codes(root);
		assertTrue(made.toString(), made.size() > 1 && made.size() < 30);
		assertEquals("float f0(float x)", made.get(0));

		RecyclerView list = (RecyclerView) root.findViewById(
				R.id.docs_content).getParent();
		list.scrollToPosition(functions.size());
		idle();
		assertTrue(codes(root).contains("float f2999(float x)"));
	}

	// The code of every function row there is, top first.
	private static List<String> codes(View view) {
		List<String> codes = new ArrayList<>();
		if (view.getId() == R.id.docs_function_code) {
			codes.add(((TextView) view).getText().toString());
		} else if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				codes.addAll(codes(group.getChildAt(i)));
			}
		}
		return codes;
	}
}
