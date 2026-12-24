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

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;
import java.util.Collections;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.project.IncludedNamesTest;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// The strip while the caret rests in the path of an include.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "w360dp-h640dp")
public class ReferenceRowTest {
	@Rule
	public final Screens screens = new Screens();

	private FrameLayout root;
	private ExtraKeysManager keys;

	private void lay(float font, String back) {
		RuntimeEnvironment.setFontScale(font);
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		PreferenceManager.getDefaultSharedPreferences(activity).edit()
				.putBoolean(Preferences.AUTO_HIDE_EXTRA_KEYS, false)
				.commit();
		ShaderEditorApp.preferences.init(activity);
		root = new FrameLayout(activity);
		activity.getLayoutInflater().inflate(R.layout.file_row, root);
		activity.getLayoutInflater().inflate(R.layout.extra_keys, root);
		activity.setContentView(root);
		keys = new ExtraKeysManager(activity, root,
				(ExtraKeysManager.Editor) Proxy.newProxyInstance(
						getClass().getClassLoader(),
						new Class<?>[]{ExtraKeysManager.Editor.class},
						(proxy, method, args) -> null));
		keys.setHasText(true);
		Runnable nothing = () -> {
		};
		keys.showBack(back, 0, back != null ? nothing : null);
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
		assertEquals(0, view.getLayout().getEllipsisCount(0));
		assertEquals(1, view.getLayout().getLineCount());
		assertTrue(view.getLayout().getLineWidth(0) <= view.getWidth() -
				view.getTotalPaddingLeft() - view.getTotalPaddingRight());
		assertTrue(view.getRight() <=
				((View) view.getParent()).getWidth());
	}

	@Test
	public void atALargeFontTheActionsKeepTheirWordsBesideTheKeyBack() {
		lay(2, "glow.glsl");
		assertWhole(R.id.reference_look_up);
		assertWhole(R.id.reference_open);
		assertNull(button(R.id.reference_open).getIcon());
		MaterialButton back = button(R.id.back_to_file);
		assertTrue(back.getIcon() != null &&
				back.getLayout().getEllipsisStart(0) > 0);
	}

	@Test
	public void leavingTheIncludeTheKeyBackHasItsRoomAtOnce() {
		String name = "a_rather_long_file_name.glsl";
		lay(2, name);
		MaterialButton back = button(R.id.back_to_file);
		int most = root.getResources().getDimensionPixelSize(
				R.dimen.strip_back_max_width);
		assertTrue(back.getMaxWidth() < most);
		keys.showReference(null);
		assertEquals(most, back.getMaxWidth());
	}

	@Test
	public void withRoomNothingGivesWay() {
		lay(1, "glow.glsl");
		assertWhole(R.id.back_to_file);
		assertWhole(R.id.reference_look_up);
		assertWhole(R.id.reference_open);
		assertTrue(button(R.id.reference_open).getIcon() != null);
	}

	// An include of a library without its closing sign shows both the
	// file's actions and Add library.
	@Test
	public void addLibraryHasItsRoomInTheStrip() {
		lay(1, "glow.glsl");
		MaterialButton back = button(R.id.back_to_file);
		int alone = back.getMaxWidth();
		keys.showAddLibrary(() -> {
		});
		assertTrue(back.getMaxWidth() < alone);
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		assertWhole(R.id.reference_look_up);
		assertWhole(R.id.reference_open);
		assertWhole(R.id.add_library);
		keys.showAddLibrary(null);
		assertEquals(alone, back.getMaxWidth());
		keys.showAddLibrary(() -> {
		});
		// Alone among the completions it has its icon again.
		keys.showReference(null);
		assertTrue(button(R.id.add_library).getIcon() != null);
	}

	// As above at the largest text on a narrow screen, where an include
	// still being typed shows the key back, Open and Add library, in each
	// language the app has. Where the words do not fit, Add library is its
	// plus sign; Open keeps its word.
	@Test
	public void theThreeOfAnIncludeBeingTypedFitInEveryLanguage() {
		for (String language : new String[]{"en", "de", "ru", "uk", "zh-rCN",
				"zh-rTW"}) {
			RuntimeEnvironment.setQualifiers("+" + language);
			lay(2, "glow.glsl");
			keys.showAddLibrary(() -> {
			});
			keys.showReference(new ExtraKeysManager.Reference("noise.glsl",
					null, ExtraKeysManager.Reference.Kind.CODE, "hash21",
					null, null, () -> {
			}, null));
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			assertWhole(R.id.reference_open);
			MaterialButton add = button(R.id.add_library);
			assertEquals(language, View.VISIBLE, add.getVisibility());
			assertTrue(language, add.getRight() <=
					((View) add.getParent()).getWidth());
			if (add.getText().length() > 0) {
				assertWhole(R.id.add_library);
			} else {
				assertTrue(language, add.getIcon() != null &&
						add.getContentDescription().length() > 0);
			}
			// Only the Chinese words are short enough.
			assertEquals(language, language.startsWith("zh"),
					add.getText().length() > 0);
		}
	}

	// Open is never lost, at any width, text size, language or name on the
	// key back, nor beside Add library; Look up goes only where the rest
	// does not fit. On Android 6 a
	// row filled to the last pixel gave the names their whole width and
	// pushed the actions out of the strip.
	@Test
	@Config(sdk = {23, 35}, qualifiers = "w411dp-h640dp-xxhdpi")
	public void openStaysWhateverTheRoom() {
		// Long enough to be cut also where text is not measured, on 23.
		String longName = String.join("", Collections.nCopies(40, "noise_"));
		for (String language : new String[]{"en", "de", "ru", "zh-rCN"}) {
			RuntimeEnvironment.setQualifiers("+" + language);
			for (float font : new float[]{1, 1.3f, 2}) {
				// One screen for all widths and keys back: a screen stays in
				// memory until its test ends.
				lay(font, null);
				for (int width : new int[]{320, 360, 411}) {
					root.getLayoutParams().width = Math.round(width *
							root.getResources().getDisplayMetrics().density);
					root.requestLayout();
					Shadows.shadowOf(Looper.getMainLooper()).idle();
					for (String back : new String[]{null, "a.glsl", longName}) {
						for (boolean add : new boolean[]{false, true}) {
							keys.showBack(back, 0, back != null ? () -> {
							} : null);
							keys.showAddLibrary(add ? () -> {
							} : null);
							Shadows.shadowOf(Looper.getMainLooper()).idle();
							String at = language + " " + width + " " + font +
									" " + (back == null ? 0 : back.length()) +
									" " + add;
							assertInStrip(at, R.id.reference_open);
							MaterialButton lookUp =
									button(R.id.reference_look_up);
							if (lookUp.getVisibility() == View.VISIBLE) {
								assertInStrip(at, R.id.reference_look_up);
							} else {
								assertTrue(at, back != null && (add
										? font == 2 || width == 320 && font > 1
										: width == 320 && font == 2)
										// Russian words are wider.
										|| language.equals("ru") && add &&
												width == 320);
							}
							if (back != null) {
								assertInStrip(at, R.id.back_to_file);
							}
							if (add) {
								View plus = root.findViewById(R.id.add_library);
								assertTrue(at, plus.getWidth() > 0 &&
										plus.getRight() <= ((View) plus
												.getParent()).getWidth());
							}
						}
					}
				}
			}
		}
	}

	// The row Android 6 got wrong: filled to the last pixel. Text is about
	// a pixel a letter there, so the strip is narrower than a phone's.
	@Test
	@Config(sdk = 23, qualifiers = "w220dp-h640dp-xxhdpi")
	public void onAndroid6AFullRowKeepsItsActions() {
		lay(2, String.join("", Collections.nCopies(200, "noise_")));
		assertInStrip("open", R.id.reference_open);
		assertInStrip("look up", R.id.reference_look_up);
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
		if (id != R.id.back_to_file) {
			assertWhole(id);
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
