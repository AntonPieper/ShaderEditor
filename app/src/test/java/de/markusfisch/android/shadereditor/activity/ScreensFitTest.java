package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertEquals;

import android.Manifest;
import android.app.Activity;
import android.app.Application;
import android.graphics.Insets;
import android.graphics.Rect;
import android.os.Looper;
import android.text.TextUtils;
import android.text.Layout;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.ExtractedTextRequest;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.util.Consumer;
import androidx.core.view.ScrollingView;
import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.snackbar.Snackbar;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.ParameterizedRobolectricTestRunner;
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.Shadows;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.community.Index;
import de.markusfisch.android.shadereditor.community.CommunityShaders;
import de.markusfisch.android.shadereditor.activity.managers.NavigationDrawer;
import de.markusfisch.android.shadereditor.activity.managers.ShaderViewManager;
import de.markusfisch.android.shadereditor.activity.managers.Frame;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.fragment.WeatherSheet;
import de.markusfisch.android.shadereditor.hardware.SoundPlayer;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.PathPart;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.FileNameView;
import de.markusfisch.android.shadereditor.widget.FindBar;
import de.markusfisch.android.shadereditor.widget.TuningBar;

// Every screen in a real state: the app's own words are whole, every control
// is in the window or in something that scrolls, and the code keeps a line.
// A new state is one entry of State: a name and how a user gets there
// (tap, open, keyboard); it is then checked at every size, font and language.
@RunWith(ParameterizedRobolectricTestRunner.class)
@Config(sdk = 35, shadows = ScreensFitTest.Keyboard.class)
public class ScreensFitTest {
	@Rule
	public final Screens screens = new Screens();

	// Robolectric has none to be open.
	@Implements(SoftKeyboard.class)
	public static class Keyboard {
		static int height;

		@Implementation
		protected static boolean isOpen(View view) {
			return height > 0;
		}
	}

	// Another screen of the app, over the editor.
	private void open(Class<? extends Activity> type) {
		screens.build(type).setup();
		settle();
	}

	// What is checked at once, and again after each step down a list.
	private void checkEverything(Set<String> faults) {
		for (int step = 0; step < 500; ++step) {
			List<String> found = new ArrayList<>();
			for (View root : windows()) {
				check(root, root, false, found);
			}
			faults.addAll(found);
			View list = find(v -> (v instanceof RecyclerView &&
					v.getId() == androidx.preference.R.id.recycler_view ||
					v instanceof AbsListView) &&
					v.canScrollVertically(1) &&
					v.getGlobalVisibleRect(new Rect()));
			if (list instanceof RecyclerView rows) {
				rows.scrollBy(0, Math.max(1, rows.getHeight() / 2));
			} else if (list instanceof AbsListView menu) {
				menu.scrollListBy(Math.max(1, menu.getHeight() / 2));
			} else {
				return;
			}
			idle();
		}
		throw new AssertionError("a list without an end");
	}

	private interface Way {
		void go(ScreensFitTest at);
	}

	private enum State {
		SHEET(at -> {
			at.tapId(R.id.bar_names);
			at.await(() -> at.find(v -> v.getId() == R.id.sheet_more));
		}),
		SHEET_LIST(at -> {
			State.SHEET.way.go(at);
			at.tapId(R.id.sheet_more);
			at.await(() -> at.find(at.saying(at.string(
					R.string.nav_rename))));
		}),
		ONE_ERROR(at -> at.fails(1)),
		FIVE_ERRORS(at -> at.fails(5)),
		LONG_NAME(at -> {
			at.intoFolder();
			// A row cuts the name; what is said of it is whole.
			at.tap(v -> String.valueOf(v.getContentDescription())
					.contains(LONG));
			at.await(() -> at.find(v -> v.getId() == R.id.bar_name &&
					LONG.contentEquals(((FileNameView) v).getName())));
			at.fails(1);
		}),
		TYPING(at -> {
			at.fails(5);
			at.typing();
			at.await(() -> at.find(v -> v.getId() == R.id.tool_undo));
		}),
		SOUND_AND_LONG_NAME(at -> {
			State.LONG_NAME.way.go(at);
			at.sound(false);
		}),
		SOUND_LOST(at -> {
			at.sound(true);
			at.sound().onSilenced(SoundPlayer.Loss.FAILED);
			at.await(() -> at.find(at.saying(at.string(R.string.turn_on))));
		}),
		// Upright the list covers the shader, else the bar stands beside it.
		SOUND_AND_LIST(at -> {
			at.sound(true);
			at.drawer();
			at.settle();
		}),
		SOUND_AND_TYPING(at -> {
			State.TYPING.way.go(at);
			at.sound(true);
			at.await(() -> at.find(v -> v.getId() == R.id.tool_sound));
		}),
		FULL_SCREEN(at -> {
			// Its bar asks the window for Android's bars, of which
			// Robolectric knows none: there are none, then.
			at.bars = 0;
			at.insets();
			at.tapId(R.id.bar_code);
			at.await(() -> at.find(
					v -> v.getId() == R.id.full_screen_foot_hint));
			at.await(() -> at.find(
					v -> v.getId() == R.id.bar_adjust));
		}),
		FULL_SCREEN_ADJUST(at -> {
			State.FULL_SCREEN.way.go(at);
			at.tapId(R.id.bar_adjust);
			at.await(() -> at.find(at.saying("Lighthouse")));
		}),
		SOUND_AND_ADJUST(at -> {
			State.FULL_SCREEN_ADJUST.way.go(at);
			at.sound(true);
			at.await(() -> at.find(v -> v.getId() == R.id.control_sound));
		}),
		LOOK(at -> {
			at.definition("fbm(float");
			at.await(() -> at.find(v -> v.getId() == R.id.look_edit));
		}),
		KEYS_IN_INCLUDE(at -> {
			CodeView code = at.code();
			// To where fbm is, in the include, and on from there within it:
			// that is where the way back comes.
			State.LOOK.way.go(at);
			at.tapId(R.id.look_edit);
			at.await(() -> at.find(v -> v instanceof CodeView &&
					text((CodeView) v).contains("float fbm(")));
			at.settle();
			at.definition("quarter(x) +");
			at.typing();
			at.await(() -> at.find(v -> v.getId() == R.id.tool_more));
		}),
		LIST_OF_THE_KEYS(at -> {
			State.KEYS_IN_INCLUDE.way.go(at);
			at.tapId(R.id.tool_more);
			at.await(() -> at.find(at.saying(at.string(
					R.string.go_to))));
		}),
		INCLUDE_BEING_TYPED(at -> {
			State.KEYS_IN_INCLUDE.way.go(at);
			InputConnection keyboard = at.code()
					.onCreateInputConnection(new EditorInfo());
			keyboard.setSelection(0, 0);
			keyboard.commitText("\n", 1);
			keyboard.setSelection(0, 0);
			keyboard.commitText("#include <", 1);
			at.settle();
			at.await(() -> at.find(v -> v.getId() == R.id.add_library));
		}),
		REMOVE_QUESTION(at -> {
			// As "Remove from this phone" asks for one that was changed;
			// none comes without the site.
			NavigationDrawer drawer = ReflectionHelpers.getField(
					ReflectionHelpers.<Object>getField(at.screen.get(),
							"screen"), "drawer");
			ReflectionHelpers.callInstanceMethod(drawer, "remove",
					ReflectionHelpers.ClassParameter.from(
							CommunityShaders.Versions.class, changed()));
			at.await(() -> at.find(v -> v.getId() == android.R.id.button1));
		}),
		UNDO_MESSAGE(at -> {
			// A shader of its own, in the library's top folder.
			at.drawer();
			at.tap(v -> String.valueOf(v.getContentDescription())
					.startsWith("ShaderEditor, "));
			// A tile cuts the name; what is said of it is whole.
			at.longTap(v -> String.valueOf(v.getContentDescription())
					.contains(at.string(R.string.first_steps) +
							".frag"));
			View delete = at.await(() -> at.find(v ->
					v.getId() == R.id.choosing_delete && v.isEnabled()));
			// Not tapView, which lets time pass: an answer that takes half
			// a second brings a question, and the file is to go without one
			// however fast the machine is.
			delete.performClick();
			Screens.byFrames("the message", ROUNDS, at::work, () ->
					at.find(at.saying(at.string(R.string.undo))) != null, () -> {
			});
		}),
		CHOOSING(at -> {
			at.drawer();
			at.longTap(at.folder());
			at.await(() -> at.find(v -> v.getId() == R.id.choosing_copy &&
					v.isEnabled()));
		}),
		FIND_WITH_KEYBOARD(at -> {
			at.typing();
			at.screen.get().dispatchKeyShortcutEvent(new KeyEvent(0, 0,
					KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_F, 0,
					KeyEvent.META_CTRL_ON));
			at.await(() -> at.find(v -> v instanceof FindBar));
		}),
		FIND_MENU(at -> {
			State.FIND_WITH_KEYBOARD.way.go(at);
			at.tapId(R.id.find_menu);
			at.await(() -> at.find(at.saying(at.string(R.string.match_case))));
		}),
		REPLACE(at -> {
			State.FIND_WITH_KEYBOARD.way.go(at);
			at.tapId(R.id.find_menu);
			at.tap(R.string.replace);
			at.await(() -> at.find(v -> v.getId() == R.id.replace_field));
		}),
		RENAME(at -> {
			State.LOOK.way.go(at);
			at.tapId(R.id.look_edit);
			at.await(() -> at.find(v -> v instanceof CodeView &&
					text((CodeView) v).contains("float fbm(")));
			at.settle();
			// On a name where it is declared, the list has its uses.
			CodeView code = at.code();
			int caret = text(code).indexOf("quarter(float");
			code.onCreateInputConnection(new EditorInfo())
					.setSelection(caret, caret);
			at.typing();
			String uses = at.screen.get().getString(R.string.a11y_uses_of,
					"quarter");
			at.await(() -> {
				at.tapId(R.id.tool_more);
				return at.find(v -> v instanceof TextView &&
						uses.contentEquals(((TextView) v).getText()));
			}).performClick();
			at.settle();
			at.tapId(R.id.uses_start);
			((EditText) at.await(() -> at.find(v -> v instanceof EditText &&
					"quarter".contentEquals(((EditText) v).getText()))))
					.setText("fourth");
			at.await(() -> at.find(v -> v.getId() == R.id.uses_rename &&
					v.isEnabled()));
		}),
		// What a picture that stands still says instead of a frame rate.
		DRAWN_ON_CHANGE(at -> {
			((Frame) ReflectionHelpers.getField(at.screen.get(),
					"frame")).setFrameRate(
					at.string(R.string.passes_on_change));
		}),
		SETTINGS(at -> {
			at.open(PreferencesActivity.class);
			at.await(() -> at.find(v -> v instanceof RecyclerView &&
					v.getId() == androidx.preference.R.id.recycler_view));
		}),
		WEATHER_PLACE(at -> {
			Shadows.shadowOf(RuntimeEnvironment.getApplication())
					.grantPermissions(Manifest.permission.INTERNET);
			WeatherSheet.show(at.screen.get());
			at.await(() -> at.find(v -> v.getId() == R.id.weather_town));
			at.settle();
		}),
		// Beside the controls of a shader that reads all of it.
		WEATHER_TRIED(at -> {
			Consumer<Set<String>> reads = ReflectionHelpers.getField(
					ReflectionHelpers.getField(at.screen.get(),
							"shaderViewManager"), "triableListener");
			reads.accept(Set.of("date", "screenLocked",
					"weatherTemperature", "weatherRain",
					"weatherSnow", "weatherCloudCover", "weatherWind",
					"weatherVisibility", "weatherThunder"));
			State.FULL_SCREEN_ADJUST.way.go(at);
			at.tap(R.string.weather_name_storm);
			at.settle();
		}),
		// The tuning bar on a number, and with its value being typed.
		TUNING(at -> {
			CodeView code = at.code();
			at.typing();
			int caret = text(code).indexOf("0.50") + 1;
			code.onCreateInputConnection(new EditorInfo())
					.setSelection(caret, caret);
			at.settle();
			at.tapId(R.id.tune);
			Keyboard.height = 0;
			at.insets();
			at.await(() -> at.find(v -> v.getId() == R.id.tuning_done));
		}),
		TUNING_TYPED(at -> {
			State.TUNING.way.go(at);
			View value = at.find(v -> v.getId() == R.id.tuning_value);
			value.requestFocus();
			Keyboard.height = at.portrait ? 280 : 180;
			at.insets();
		}),
		ADD_UNIFORM(at -> {
			at.open(AddUniformActivity.class);
			at.await(() -> at.find(v -> v instanceof AbsListView));
		}),
		// The page of the list, or sideways the drawer, deep and with a menu.
		LIST(at -> {
			at.drawer();
			at.await(() -> at.find(v -> v.getId() == R.id.navigation_new));
		}),
		LIST_IN_A_FOLDER(at -> at.intoFolder()),
		LIST_MENU(at -> {
			at.drawer();
			at.tapId(R.id.navigation_menu);
			at.await(() -> at.listed(at.saying(at.string(R.string.settings))));
			// Back at its top, from where it is checked.
			at.await(() -> at.listed(at.saying(at.string(
					R.string.nav_choose))));
		}),
		LIST_SEARCH(at -> {
			at.drawer();
			Keyboard.height = at.portrait ? 280 : 180;
			at.tapId(R.id.navigation_search);
			at.insets();
			((EditText) at.await(() -> at.find(v -> v.getId() ==
					R.id.navigation_search_field))).setText("sun");
		}),
		EXPLORE_PLACES(at -> {
			// The top of the drawer, where Explore's places stand. One of
			// Community is the same row; it needs the site.
			at.drawer();
			at.tap(v -> String.valueOf(v.getContentDescription())
					.startsWith("ShaderEditor, "));
			at.await(() -> at.listed(v -> v.getId() == R.id.place_name));
		}),
		EXPLORE(at -> {
			at.drawer();
			// Into the examples, where the pictures and their names are.
			at.tap(R.string.nav_examples);
			// The level is whole once all their shaders stand in it, which
			// takes the count of what is below.
			at.await(() -> at.find(v -> v instanceof RecyclerView &&
					((RecyclerView) v).getAdapter().getItemCount() > 40));
		});

		private final Way way;

		State(Way way) {
			this.way = way;
		}
	}

	private ShaderViewManager.SoundListener sound() {
		return ReflectionHelpers.getField(ReflectionHelpers.getField(
				screen.get(), "shaderViewManager"), "soundListener");
	}

	// By the switch in the panel, where the bar has no room for it.
	private void sound(boolean heard) {
		sound().onSound(true);
		settle();
		if (heard) {
			screen.get().findViewById(R.id.control_sound).performClick();
		}
		settle();
	}

	private static final int ROUNDS = 20;
	private static final String[] SIZES = {"w360dp-h640dp-port",
			"w640dp-h360dp-land"};

	@Parameters(name = "{0} {1} x{2} {3}")
	public static List<Object[]> cases() {
		List<Object[]> cases = new ArrayList<>();
		for (State state : State.values()) {
			for (String size : SIZES) {
				for (float font : new float[]{1, 2}) {
					for (String language : new String[]{"en", "de", "ru"}) {
						cases.add(new Object[]{state, size, font, language});
					}
				}
			}
		}
		return cases;
	}

	private static final String LONG =
			"a-lighthouse-in-the-storm-with-a-very-long-name-to-read.frag";

	// The names of files, and of a shader as the row over the code shows
	// it; these may be cut.
	private static final String[] NAMES = {"Sunset", "main.frag",
			"fbm.glsl", "glow.frag", "fbm", "quarter",
			"README.md", LONG, Naming.shown(LONG)};

	private final State state;
	private final boolean portrait;
	private int bars = 24;
	private ActivityController<MainActivity> screen;

	public ScreensFitTest(State state, String size, float font,
			String language) {
		this.state = state;
		portrait = size.endsWith("port");
		RuntimeEnvironment.setQualifiers(language + "-" + size + "-mdpi");
		curves = Screens.growTextLinearly();
		RuntimeEnvironment.setFontScale(font);
	}

	private final Object curves;

	@After
	public void end() {
		Screens.growTextAsBefore(curves);
		Keyboard.height = 0;
	}

	@Test
	public void everythingFits() throws IOException {
		write("main.frag", """
				#include "fbm.glsl"
				#pragma se input "glow.frag"
				uniform sampler2D glow;
				#pragma se control choices="Lighthouse, Thunderstorm, Harbour, Sunrise"
				const int WEATHER = 0;
				uniform vec2 resolution;
				void main() {
					float a = 0.50;
					gl_FragColor = a * texture2D(glow, gl_FragCoord.xy /
							resolution) * fbm(float(WEATHER));
				}
				""");
		write("fbm.glsl", """
				float quarter(float x) {
					return x * 0.25;
				}
				float fbm(float x) {
					return quarter(x) + 0.5;
				}
				""");
		write("glow.frag", """
				uniform vec2 resolution;
				void main() {
					gl_FragColor = vec4(gl_FragCoord.xy / resolution, 0., 1.);
				}
				""");
		write(LONG, "void main() {}\n");
		// Robolectric reports no keyboard to the keys, so they stay without.
		Application app = RuntimeEnvironment.getApplication();
		PreferenceManager.getDefaultSharedPreferences(app).edit()
				.putBoolean(Preferences.AUTO_HIDE_EXTRA_KEYS, false).commit();
		ShaderEditorApp.preferences.update(app);
		screen = screens.build(MainActivity.class).setup();
		screen.windowFocusChanged(true);
		Screens.awaitFirstFile(screen);
		insets();
		// The shader of the folder Sunset, chosen as anyone would: in the
		// page by its tile, as Last opened has only what was opened there.
		drawer();
		tap("Sunset");
		await(() -> find(v -> v instanceof CodeView &&
				text((CodeView) v).contains("WEATHER")));
		awaitRunning("Sunset/main.frag");
		state.way.go(this);
		settle();
		// The screens as they stand once the picture is built.
		Screens.built(screen);
		settle();
		insets();
		Set<String> faults = new LinkedHashSet<>();
		checkEverything(faults);
		assertEquals("", String.join("\n", faults));
	}

	// The editor has a file's text before its picture is built. Until then
	// Adjust offers the controls of the shader before, here First steps',
	// whose panel the new build closes.
	private void awaitRunning(String path) {
		Object files = ReflectionHelpers.getField(ReflectionHelpers
				.<Object>getField(screen.get(), "screen"), "files");
		Screens.until(path + " runs", () -> {
			Object ran = ReflectionHelpers.getField(files, "ran");
			return ran != null && path.equals(String.valueOf(
					ReflectionHelpers.<Object>getField(ran, "entry")));
		});
	}

	private static void write(String name, String text) throws IOException {
		File folder = new File(UserFilesProvider.getUserFilesDir(
				RuntimeEnvironment.getApplication()), "Sunset");
		folder.mkdirs();
		Files.write(new File(folder, name).toPath(),
				text.getBytes(StandardCharsets.UTF_8));
	}

	private static CommunityShaders.Versions changed() {
		Index.Shader shader = new Index.Shader("mira/Tide", "Tinderbox", "",
				"mira", "MIT", null, List.of(), null, null, new Index.Zip(
				"https://a.test/z.zip", 1, "0".repeat(64)), 0, 0, null, "",
				"", "Tide", "", List.of(), "Tide/main.frag", List.of());
		return new CommunityShaders.Versions(shader, false, null, false,
				true, 2048, true, Map.of());
	}

	// As the picture tells it of what does not compile.
	private void fails(int count) {
		List<ProjectDiagnostic> errors = new ArrayList<>();
		for (int i = 0; i < count; ++i) {
			errors.add(new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
					"'glov' : undeclared identifier", null, 5 + i));
		}
		ShaderViewManager pictures = ReflectionHelpers.getField(screen.get(),
				"shaderViewManager");
		ReflectionHelpers.<ShaderViewManager.Listener>getField(pictures,
				"listener").onInfoLog(errors);
		settle();
	}

	private String string(int id) {
		return screen.get().getString(id);
	}

	private void typing() {
		code().requestFocus();
		Keyboard.height = portrait ? 280 : 180;
		insets();
	}

	// The row that leads there is up while one types.
	private void definition(String use) {
		CodeView code = code();
		typing();
		int caret = text(code).indexOf(use);
		code.onCreateInputConnection(new EditorInfo())
				.setSelection(caret, caret);
		settle();
		tapId(R.id.name_action);
	}

	// The drawer, in the folder of the four files.
	private void intoFolder() {
		drawer();
		tapView(await(() -> listed(folder())));
	}

	private Predicate<View> folder() {
		return v -> {
			String said = String.valueOf(v.getContentDescription());
			return said.contains("Sunset") && said.contains("4");
		};
	}

	// As the keyboard reads it.
	private static String text(CodeView code) {
		return String.valueOf(code.onCreateInputConnection(new EditorInfo())
				.getExtractedText(new ExtractedTextRequest(), 0).text);
	}

	private void drawer() {
		tapId(R.id.bar_shaders);
	}

	private CodeView code() {
		return (CodeView) find(v -> v instanceof CodeView);
	}

	private Predicate<View> saying(String text) {
		return v -> v instanceof TextView && !(v instanceof EditText) &&
				text.contentEquals(((TextView) v).getText()) ||
				text.contentEquals(String.valueOf(v.getContentDescription()));
	}

	private void tap(int id) {
		tap(string(id));
	}

	private void tap(Predicate<View> wanted) {
		tapView(await(() -> listed(wanted)));
	}

	private void tap(String text) {
		tapView(await(() -> listed(saying(text))));
	}

	// What is not in sight of a list or a menu is scrolled to, as a finger
	// does: down by half its height, and from its end back to its top.
	private View listed(Predicate<View> wanted) {
		View found = find(wanted);
		View list = find(v -> (v instanceof RecyclerView ||
				v instanceof AbsListView) &&
				(v.canScrollVertically(1) || v.canScrollVertically(-1)) &&
				v.getGlobalVisibleRect(new Rect()));
		if (found == null && list instanceof RecyclerView rows) {
			if (rows.canScrollVertically(1)) {
				rows.scrollBy(0, rows.getHeight() / 2);
			} else {
				rows.scrollToPosition(0);
			}
		} else if (found == null && list instanceof AbsListView menu) {
			if (menu.canScrollVertically(1)) {
				menu.scrollListBy(menu.getHeight() / 2);
			} else {
				menu.setSelection(0);
			}
		}
		return found;
	}

	private void longTap(String text) {
		longTap(saying(text));
	}

	private void longTap(Predicate<View> wanted) {
		View view = await(() -> listed(wanted));
		while (!view.isLongClickable()) {
			view = (View) view.getParent();
		}
		view.performLongClick();
		settle();
	}

	private void tapId(int id) {
		tapView(await(() -> find(v -> v.getId() == id)));
	}

	private void tapView(View view) {
		View target = view;
		while (!target.isClickable() && target.getParent() instanceof View &&
				!(target.getParent() instanceof AdapterView)) {
			target = (View) target.getParent();
		}
		if (target.getParent() instanceof AdapterView<?> list) {
			list.performItemClick(target, list.getPositionForView(target), 0);
		} else {
			target.performClick();
		}
		settle();
	}

	// Looked for after each round of the app's work, for as many rounds as no
	// chain of it is long; then it is never there.
	private <T> T await(Supplier<T> look) {
		// Each state of the messages in turn: one that came and went has left
		// none at the end.
		List<String> messages = new ArrayList<>();
		for (int round = 0; round < ROUNDS; ++round) {
			idle();
			T found = look.get();
			if (found != null) {
				return found;
			}
			String now = messages();
			if (messages.isEmpty() ||
					!messages.get(messages.size() - 1).endsWith(now)) {
				messages.add("round " + round + ": " + now);
			}
			work();
		}
		throw new AssertionError("never there, " + messages + ": " + dump());
	}

	// What tells why a message with Undo does not show: it was made and
	// waits behind another or is not shown, or it was not made; and whether
	// what was deleted is set aside, so that Undo could be had.
	private String messages() {
		Object manager = ReflectionHelpers.callStaticMethod(
				ReflectionHelpers.loadClass(getClass().getClassLoader(),
						"com.google.android.material.snackbar.SnackbarManager"),
				"getInstance");
		List<String> aside = new ArrayList<>();
		aside(screen.get().getFilesDir().getParentFile(), aside);
		return "message kept " + message(screen.get().getWindow()
				.getDecorView().getTag(R.id.message_kept)) +
				", current " + record(manager, "currentSnackbar") +
				", next " + record(manager, "nextSnackbar") +
				"; set aside: " + aside;
	}

	private static String record(Object manager, String name) {
		Object record = ReflectionHelpers.getField(manager, name);
		if (record == null) {
			return "none";
		}
		Object callback = ReflectionHelpers.<WeakReference<?>>getField(record,
				"callback").get();
		return callback == null ? "forgotten" : message(
				ReflectionHelpers.getField(callback, "this$0"));
	}

	private static String message(Object bar) {
		if (!(bar instanceof Snackbar snackbar)) {
			return "none";
		}
		View view = snackbar.getView();
		TextView text = view.findViewById(
				com.google.android.material.R.id.snackbar_text);
		return "'" + text.getText() + "' visibility " + view.getVisibility() +
				(view.isAttachedToWindow() ? " attached" : " detached") +
				(view.isLaidOut() ? " laid out" : " not laid out");
	}

	private static void aside(File folder, List<String> found) {
		File[] files = folder.listFiles();
		if (files == null) {
			return;
		}
		for (File file : files) {
			if (file.getName().startsWith(".shadereditor-deleted-")) {
				found.add(file.getName());
			}
			aside(file, found);
		}
	}

	// Until what the app's threads had to do is done and on the screen.
	private void settle() {
		for (int round = 0; round < 2; ++round) {
			work();
			idle();
		}
	}

	// What waits on each of the app's threads, done when this returns.
	private void work() {
		List<Object> roots = new ArrayList<>(windows());
		roots.add(screen.get());
		Screens.finishThreads(roots);
	}

	private String dump() {
		StringBuilder shown = new StringBuilder();
		find(v -> {
			if (v instanceof TextView text && text.length() > 0) {
				shown.append('[').append(text.getText()).append(']');
			}
			if (v.getContentDescription() != null) {
				shown.append('{').append(v.getContentDescription())
						.append('}');
			}
			return false;
		});
		return shown.toString();
	}

	// Half a second of the screen's own time, for what moves to arrive; the
	// drawer moves only as it is drawn, which nothing here does.
	private void idle() {
		for (int frame = 0; frame < 2; ++frame) {
			Shadows.shadowOf(Looper.getMainLooper())
					.idleFor(Duration.ofMillis(300));
			screen.get().findViewById(R.id.drawer_layout).computeScroll();
		}
	}

	private static List<View> windows() {
		Object global = ReflectionHelpers.callStaticMethod(
				ReflectionHelpers.loadClass(
						ScreensFitTest.class.getClassLoader(),
						"android.view.WindowManagerGlobal"), "getInstance");
		return new ArrayList<>(ReflectionHelpers.getField(global, "mViews"));
	}

	// The shown view that matches, in the newest window first.
	private View find(Predicate<View> matches) {
		List<View> roots = windows();
		for (int i = roots.size() - 1; i >= 0; --i) {
			View found = find(roots.get(i), matches);
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	private static View find(View view, Predicate<View> matches) {
		if (view.getVisibility() != View.VISIBLE) {
			return null;
		} else if (matches.test(view)) {
			return view;
		} else if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				View found = find(group.getChildAt(i), matches);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	// A phone's bars, and the keyboard where the state has one.
	private void insets() {
		idle();
		View decor = screen.get().getWindow().getDecorView();
		Insets status = Insets.of(0, bars, 0, 0);
		Insets navigation = Insets.of(0, 0, 0, bars);
		decor.dispatchApplyWindowInsets(new WindowInsets.Builder()
				.setInsets(WindowInsets.Type.statusBars(), status)
				.setInsetsIgnoringVisibility(WindowInsets.Type.statusBars(),
						status)
				.setInsets(WindowInsets.Type.navigationBars(), navigation)
				.setInsetsIgnoringVisibility(
						WindowInsets.Type.navigationBars(), navigation)
				.setInsets(WindowInsets.Type.ime(),
						Insets.of(0, 0, 0, Keyboard.height))
				.setVisible(WindowInsets.Type.ime(), Keyboard.height > 0)
				.build());
		decor.getViewTreeObserver().dispatchOnGlobalLayout();
		idle();
	}

	// The room of a window the bars and the keyboard leave free.
	private Rect room(View root) {
		Rect room = new Rect(0, 0, root.getWidth(), root.getHeight());
		if (root == screen.get().getWindow().getDecorView()) {
			room.top += bars;
			room.bottom -= Math.max(bars, Keyboard.height);
		}
		return room;
	}

	private void check(View root, View view, boolean scrolls,
			List<String> faults) {
		if (view.getVisibility() != View.VISIBLE || view.getAlpha() == 0 ||
				isAway(view)) {
			return;
		}
		if (view instanceof CodeView code) {
			Rect seen = new Rect();
			if (!code.getGlobalVisibleRect(seen) ||
					seen.height() < code.getLineHeight()) {
				faults.add("the code has " + seen.height() + " px, a line " +
						code.getLineHeight());
			}
			return;
		}
		if (view instanceof TextView text && !(view instanceof EditText)) {
			checkWords(text, faults);
		}
		// What an empty field says it takes.
		if (view instanceof EditText field && field.length() == 0 &&
				field.getHint() != null && field.getWidth() > 0 &&
				!besideInFind(field) &&
				field.getPaint().measureText(field.getHint().toString()) >
						field.getWidth() - field.getCompoundPaddingLeft() -
								field.getCompoundPaddingRight() + 1) {
			faults.add("cut (hint): \"" + field.getHint() + "\"");
		}
		if (view.getId() == R.id.tuning_value) {
			checkNumber((EditText) view, faults);
			if (state == State.TUNING && view.isFocused()) {
				faults.add("the number is focused unasked");
			}
		}
		if (view.isClickable() && isTuning(view) && !hasControls(view)) {
			checkTuningControl(root, view, faults);
		}
		// A control, not a bar that only takes the touches beside its own.
		if (view.isClickable() && !scrolls && !hasControls(view)) {
			Rect seen = new Rect();
			// Where it is drawn: the page moves its bars without a layout.
			int[] in = new int[2];
			int[] of = new int[2];
			view.getLocationInWindow(in);
			root.getLocationInWindow(of);
			Rect at = new Rect(0, 0, view.getWidth(), view.getHeight());
			at.offset(in[0] - of[0], in[1] - of[1]);
			// The shader above the sheet reaches behind Android's bars.
			Rect room = view.getId() == R.id.sheet_shader
					? new Rect(0, 0, root.getWidth(), root.getHeight())
					: room(root);
			if (at.isEmpty() || !room.contains(at) ||
					!view.getGlobalVisibleRect(seen) ||
					seen.width() < view.getWidth() ||
					seen.height() < view.getHeight()) {
				faults.add("out of reach: " + name(view) + " at " + at +
						" of " + room);
			}
		}
		if (view instanceof ViewGroup group) {
			scrolls |= view instanceof ScrollingView ||
					view instanceof ScrollView ||
					view instanceof HorizontalScrollView ||
					view instanceof AbsListView;
			for (int i = 0; i < group.getChildCount(); ++i) {
				check(root, group.getChildAt(i), scrolls, faults);
			}
		}
	}

	// A number that wraps reads as two.
	private static void checkNumber(EditText field, List<String> faults) {
		Layout text = field.getLayout();
		if (text != null && (text.getLineCount() > 1 || text.getLineMax(0) >
				field.getWidth() - field.getCompoundPaddingLeft() -
						field.getCompoundPaddingRight() + 1)) {
			faults.add("the number " + field.getText() + " is not whole on " +
					"one line");
		}
	}

	private static boolean isTuning(View view) {
		for (ViewParent up = view.getParent(); up != null;
				up = up.getParent()) {
			if (up instanceof TuningBar) {
				return true;
			}
		}
		return false;
	}

	// The bar scrolls up and down only, so what is past a side is lost; and
	// every control of it is large enough for a finger (mdpi: a px is a dp).
	private void checkTuningControl(View root, View view,
			List<String> faults) {
		Rect at = new Rect(0, 0, view.getWidth(), view.getHeight());
		// A field of one line is scrolled within itself.
		at.offset(view.getScrollX(), view.getScrollY());
		((ViewGroup) root).offsetDescendantRectToMyCoords(view, at);
		if (view.getWidth() <= 0 || at.left < 0 || at.right > root.getWidth()) {
			faults.add("cut at a side: " + name(view) + " at " + at);
		}
		if (view.getId() == R.id.tuning_ruler && view.getWidth() < 160) {
			faults.add("too narrow to drag: the ruler has " + view.getWidth());
		}
		if (view.getHeight() < 48) {
			faults.add("lower than 48 dp: " + name(view) + " has " +
					view.getHeight());
		}
	}

	// A sheet that is put away waits below the window.
	private static boolean isAway(View view) {
		return view.getLayoutParams() instanceof
				CoordinatorLayout.LayoutParams params &&
				params.getBehavior() instanceof BottomSheetBehavior<?> sheet &&
				sheet.getState() == BottomSheetBehavior.STATE_HIDDEN;
	}

	// Find's two rows stand beside each other only where the window has no
	// height for more: half the width cannot hold a long hint.
	private static boolean besideInFind(View view) {
		for (ViewParent up = view.getParent(); up != null;
				up = up.getParent()) {
			if (up instanceof FindBar find) {
				return find.getOrientation() == LinearLayout.HORIZONTAL;
			}
		}
		return false;
	}

	private static boolean hasControls(View view) {
		if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				View child = group.getChildAt(i);
				if (child.getVisibility() == View.VISIBLE &&
						(child.isClickable() || hasControls(child))) {
					return true;
				}
			}
		}
		return false;
	}

	// The line of a tile that is said to be a folder.
	private static boolean isFolderLine(View view) {
		return view.getId() == R.id.navigation_detail &&
				String.valueOf(((View) view.getParent())
						.getContentDescription()).startsWith(view
						.getResources().getString(R.string.nav_kind_folder) +
						", ");
	}

	private void checkWords(TextView view, List<String> faults) {
		String words = view.getText().toString();
		String onChange = string(R.string.passes_on_change);
		if (view.getId() == R.id.toolbar_subtitle && view.getLayout() != null &&
				words.startsWith(onChange) && view.getLayout()
				.getPaint().measureText(onChange) > view.getWidth() + 1) {
			faults.add("cut (no room): \"" + onChange + "\" in the toolbar");
		}
		Layout text = view.getLayout();
		// What a README says, first or of a folder, is the text of a file,
		// as the code is.
		if (view.getId() == R.id.navigation_intro || isFolderLine(view) ||
				words.isEmpty() ||
				text == null || view.getWidth() == 0 && view.getHeight() == 0) {
			return;
		}
		for (String name : NAMES) {
			if (words.contains(name)) {
				return;
			}
		}
		// The file a new install has, named in its language.
		if (words.contains(string(R.string.first_steps) + ".frag")) {
			return;
		}
		// The parent of the level shown, where the path's one line cannot
		// hold both even on its own.
		if (view instanceof PathPart part &&
				part.getEllipsize() == TextUtils.TruncateAt.MIDDLE) {
			return;
		}
		String cut = null;
		int lines = text.getLineCount();
		int room = view.getWidth() - view.getCompoundPaddingLeft() -
				view.getCompoundPaddingRight();
		for (int i = 0; i < lines; ++i) {
			int end = text.getLineEnd(i);
			if (text.getEllipsisCount(i) > 0) {
				cut = "ellipsis";
			// Without the space a line was wrapped at, which is not drawn.
			} else if (text.getLineMax(i) > room + 1) {
				cut = "wider than its " + room + " px";
			} else if (end > 0 && end < text.getText().length() &&
					Character.isLetter(text.getText().charAt(end - 1)) &&
					Character.isLetter(text.getText().charAt(end))) {
				cut = "a word broken";
			}
		}
		if (view.getMaxLines() >= 0 && lines > view.getMaxLines()) {
			cut = lines + " lines of " + view.getMaxLines();
		} else if (view.getHeight() < text.getHeight() &&
				view.getMovementMethod() == null) {
			cut = "higher than its " + view.getHeight() + " px";
		}
		if (cut != null) {
			faults.add("cut (" + cut + "): \"" + words + "\" in " +
					name(view.getParent() instanceof View row ? row : view));
		}
	}

	private static String name(View view) {
		if (view instanceof TextView text && text.length() > 0) {
			return "\"" + text.getText() + "\"";
		}
		String id = view.getId() == View.NO_ID ? ""
				: view.getResources().getResourceEntryName(view.getId());
		return view.getClass().getSimpleName() + " " + id;
	}
}
