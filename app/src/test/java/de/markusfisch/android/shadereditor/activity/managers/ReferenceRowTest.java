package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;

import com.google.android.material.button.MaterialButton;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

import java.lang.reflect.Proxy;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.project.IncludedNamesTest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;

// The strip while the caret rests in the path of an include.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "w360dp-h640dp",
		shadows = ReferenceRowTest.Keyboard.class)
public class ReferenceRowTest {
	// Robolectric has none to be open.
	@Implements(SoftKeyboard.class)
	public static class Keyboard {
		static boolean open;

		@Implementation
		protected static boolean isOpen(View view) {
			return open;
		}
	}

	@Rule
	public final Screens screens = new Screens();

	private FrameLayout root;
	private ExtraKeysManager keys;

	private void lay(float font) {
		RuntimeEnvironment.setFontScale(font);
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		PreferenceManager.getDefaultSharedPreferences(activity).edit()
				.putBoolean(Preferences.SHOW_EXTRA_KEYS, true).commit();
		ShaderEditorApp.preferences.init(activity);
		root = new FrameLayout(activity);
		activity.getLayoutInflater().inflate(R.layout.file_row, root);
		activity.getLayoutInflater().inflate(R.layout.extra_keys, root);
		activity.setContentView(root);
		keys = new ExtraKeysManager(activity, root,
				(ExtraKeysManager.Editor) Proxy.newProxyInstance(
						getClass().getClassLoader(),
						new Class<?>[]{ExtraKeysManager.Editor.class},
						(proxy, method, args) ->
								method.getReturnType() == boolean.class
										? false : null));
		keys.setHasText(true);
		Keyboard.open = true;
		keys.setCodeShown(() -> true);
		Runnable nothing = () -> {
		};
		keys.showReference(new ExtraKeysManager.Reference("noise.glsl", null,
				ExtraKeysManager.Reference.Kind.CODE, "hash21, valueNoise",
				null, nothing, nothing, null));
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	private MaterialButton button(int id) {
		return root.findViewById(id);
	}

	// Inside of the strip, and no word cut.
	private void assertWhole(int id) {
		TextView view = root.findViewById(id);
		assertEquals(View.VISIBLE, view.getVisibility());
		assertEquals(view.getText().toString(), 0,
				view.getLayout().getEllipsisCount(0));
		assertEquals(view.getText().toString(), 1,
				view.getLayout().getLineCount());
		assertTrue(view.getText() + " in " + view.getWidth(),
				view.getLayout().getLineWidth(0) <= view.getWidth() -
						view.getTotalPaddingLeft() -
						view.getTotalPaddingRight());
		assertTrue(view.getText() + " to " + view.getRight(),
				view.getRight() <=
						((View) view.getParent()).getWidth());
	}

	@After
	public void end() {
		Keyboard.open = false;
	}

	@Test
	public void withRoomNothingGivesWay() {
		RuntimeEnvironment.setQualifiers("w600dp-h640dp");
		lay(1);
		assertWhole(R.id.reference_look_up);
		assertWhole(R.id.reference_open);
		assertTrue(button(R.id.reference_open).getIcon() != null);
	}

	// An include of a library without its closing sign shows both the
	// file's actions and Add library.
	@Test
	public void addLibraryHasItsRoomAndGivesItBack() {
		// At 360 dp the icon gives way to Undo and Redo.
		RuntimeEnvironment.setQualifiers("w411dp-h640dp");
		lay(1);
		keys.showAddLibrary(() -> {
		});
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		assertWhole(R.id.reference_open);
		assertInStrip("add", R.id.add_library);
		keys.showReference(null);
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		assertTrue(button(R.id.add_library).getIcon() != null);
	}

	// Open is never lost, at any width, text size or language, nor beside
	// Add library; Look up goes only where the rest does not fit.
	@Test
	@Config(sdk = {23, 35}, qualifiers = "w411dp-h640dp-xxhdpi")
	public void openStaysWhateverTheRoom() {
		for (String language : new String[]{"en", "de", "ru", "uk", "zh-rCN",
				"zh-rTW"}) {
			RuntimeEnvironment.setQualifiers("+" + language);
			for (float font : new float[]{1, 1.3f, 2}) {
				// One screen for all widths: a screen stays in memory until
				// its test ends.
				lay(font);
				for (int width : new int[]{320, 360, 411}) {
					root.getLayoutParams().width = Math.round(width *
							root.getResources().getDisplayMetrics().density);
					root.requestLayout();
					for (boolean add : new boolean[]{false, true}) {
						keys.showAddLibrary(add ? () -> {
						} : null);
						Shadows.shadowOf(Looper.getMainLooper()).idle();
						String at = language + " " + width + " " + font +
								" " + add;
						assertInStrip(at, R.id.reference_open);
						if (button(R.id.reference_look_up).getVisibility() ==
								View.VISIBLE) {
							assertInStrip(at, R.id.reference_look_up);
						}
						if (add) {
							assertInStrip(at, R.id.add_library);
						}
					}
				}
			}
		}
	}

	private void assertInStrip(String at, int id) {
		View view = root.findViewById(id);
		View strip = root.findViewById(R.id.extra_keys);
		assertEquals(at, View.VISIBLE, view.getVisibility());
		int right = view.getRight();
		for (View parent = (View) view.getParent(); parent != strip;
				parent = (View) parent.getParent()) {
			right += parent.getLeft();
		}
		assertTrue(at + ": " + right, view.getWidth() > 0 &&
				right <= strip.getWidth() - strip.getPaddingRight());
		// Its word whole, or its sign alone.
		if (button(id).getText().length() > 0) {
			assertWhole(id);
		} else {
			assertTrue(at, button(id).getIcon() != null &&
					button(id).getContentDescription().length() > 0);
		}
	}

	@Test
	public void theFunctionsComeFirstAndNoGuard() {
		assertEquals("a, b, SIZE", names("#ifndef A_GLSL\n#define A_GLSL\n" +
				"#define SIZE 4\nfloat a() { return 1.0; }\n" +
				"float b() { return a(); }\n#endif\n"));
		assertNull(names("#ifndef A_GLSL\n#define A_GLSL\n#endif\n"));
	}

	private static String names(String library) {
		return ProjectLinks.names(IncludedNamesTest.read("main.frag",
				"main.frag", "#include \"a.glsl\"\nvoid main() {}\n",
				"a.glsl", library).declared(ProjectPath.of("a.glsl")));
	}
}
