package de.markusfisch.android.shadereditor.activity;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.app.Dialog;
import android.content.res.Resources;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.KeyboardShortcutGroup;
import android.view.KeyboardShortcutInfo;
import android.view.View;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowResources;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.managers.ProjectFileManager;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.widget.CodeView;

// Android's list of keys (Meta+/) names those that do something now.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class KeyListTest {
	// The tests run the debug app, where the shaders are files.
	@Implements(Resources.class)
	public static class Release extends ShadowResources {
		@RealObject
		private Resources real;

		@Implementation
		protected boolean getBoolean(int id) {
			return id != R.bool.project_mode &&
					Shadow.<Boolean>directlyOn(real,
							"android.content.res.Resources", "getBoolean",
							ClassParameter.from(int.class, id));
		}
	}

	private static final String CODE = """
			float f(float x) { return x; }
			void main() {
				gl_FragColor = vec4(f(time));
			}
			""";

	@Rule
	public final Screens screens = new Screens();

	private MainActivity activity;
	private CodeView code;
	private File folder;

	@Test
	public void everyListedKeyDoesSomething() throws IOException {
		folder = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
		assertTrue(folder.isDirectory() || folder.mkdirs());
		write("main.frag", CODE);
		// A file without a main is no shader: it is in the row of the one
		// that runs.
		write("other.glsl", "float g() { return 1.0; }\n");
		start();
		prepare();

		List<KeyboardShortcutInfo> keys = keys();

		assertEquals(List.of("Save", "Back to other.glsl", "Find", "Replace",
				"Go to", "Undo", "Redo", "Comment out", "Move lines up",
				"Move lines down", "Definition", "Uses", "Rename", "Look up",
				"Back to line 4", "Add uniform float time"), labels(keys));
		for (KeyboardShortcutInfo key : keys) {
			prepare();
			if (key.getKeycode() == KeyEvent.KEYCODE_S) {
				// Not yet saved by itself.
				code.getDocument().replace(0, 0, Text.of("// save\n"));
			}
			if (key.getKeycode() == KeyEvent.KEYCODE_DPAD_LEFT) {
				// Away from where it goes back to.
				caretAt(0);
			}
			String before = state();
			press(key);
			Screens.settle(activity);
			until(key.getLabel() + " does something",
					() -> !before.equals(state()));
		}
	}

	// The keys the code takes itself need its focus, those the screen takes
	// do not, and Ctrl+H also shows the code again.
	@Test
	public void withoutTheFocusInTheCodeOnlyTheScreensKeysAreListed()
			throws IOException {
		folder = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
		assertTrue(folder.isDirectory() || folder.mkdirs());
		write("main.frag", CODE);
		write("other.glsl", "float g() { return 1.0; }\n");
		start();
		prepare();
		List<String> screens = List.of("Save", "Back to other.glsl", "Find",
				"Replace", "Go to");

		press(keys().get(2));
		Screens.settle(activity);
		assertTrue("in Find", !code.isFocused());
		assertEquals(screens, labels(keys()));

		ReflectionHelpers.callInstanceMethod(
				activity.findViewById(R.id.find_bar), "close");
		code.clearFocus();
		assertTrue(!code.isFocused());
		assertEquals(screens, labels(keys()));

		ReflectionHelpers.callInstanceMethod(ReflectionHelpers.getField(
				activity, "screen"), "toggleCode");
		Screens.settle(activity);
		assertTrue(!code.isShown());
		assertEquals(screens, labels(keys()));
		press(keys().get(3));
		Screens.settle(activity);
		View find = activity.findViewById(R.id.find_bar);
		assertTrue(code.isShown() && find.getVisibility() == View.VISIBLE);
		assertTrue(ReflectionHelpers.<Boolean>callInstanceMethod(
				ReflectionHelpers.getField(find, "state"), "replacing"));
	}

	@Test
	public void aTextThatCannotBeEditedListsNothingThatEdits()
			throws IOException {
		folder = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
		assertTrue(folder.isDirectory() || folder.mkdirs());
		write("main.frag", CODE);
		start();
		Document document = Document.readOnly(Text.of(CODE));
		code.setDocument(document, new LineStyles(document,
				GlslSyntax.INSTANCE, LineStyles.BUDGET), null);
		assertTrue(code.requestFocus());

		List<String> labels = labels(keys());

		for (String dead : List.of("Replace", "Undo", "Redo", "Comment out",
				"Move lines up", "Move lines down", "Rename")) {
			assertTrue(dead, !labels.contains(dead));
		}
		assertTrue(labels.contains("Definition"));
	}

	@Test
	@Config(shadows = Release.class)
	public void theReleaseListsWhatItHas() {
		start();
		code.getDocument().replace(0, 0, Text.of("// a\n"));
		code.getDocument().replace(0, 0, Text.of("// b\n"));
		code.getDocument().undo();
		code.getDocument().select(2, 2);
		Screens.settle(activity);

		assertEquals(List.of("Save", "Undo", "Redo", "Look up"),
				labels(keys()));
	}

	private void start() {
		var screen = screens.build(MainActivity.class).setup().visible();
		if (folder != null) {
			Screens.awaitFirstFile(screen);
		}
		activity = screen.get();
		Screens.settle(activity);
		code = activity.findViewById(R.id.code_view);
		assertTrue(code.requestFocus());
	}

	// One file looked at before, one step to undo and one to redo, a way
	// back, and the caret on a name in a line with a fix.
	private void prepare() {
		Dialog dialog = ShadowDialog.getLatestDialog();
		if (dialog != null) {
			dialog.dismiss();
		}
		ShadowDialog.reset();
		View find = activity.findViewById(R.id.find_bar);
		if (find != null) {
			ReflectionHelpers.callInstanceMethod(find, "close");
		}
		// The row is that of the shader that runs: it first.
		open("main.frag");
		open("other.glsl");
		open("main.frag");
		Document document = code.getDocument();
		document.replace(0, document.text().length(), Text.of(CODE));
		document.replace(0, 0, Text.of("// a\n"));
		document.replace(document.text().length(), document.text().length(),
				Text.of("// b\n"));
		document.undo();
		// Away from there and to the declaration: a way back to line 4.
		int use = document.text().toString().indexOf("f(time");
		caretAt(use);
		code.onKeyDown(KeyEvent.KEYCODE_F12,
				new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_F12));
		Screens.settle(activity);
		until("at the declaration",
				() -> document.selection().head() < use);
		caretAt(use);
		var editor = (EditorFragment) ReflectionHelpers.getField(activity,
				"editorFragment");
		editor.setErrors(List.of(new ProjectDiagnostic(
				ProjectDiagnostic.Severity.ERROR,
				"'time' : undeclared identifier", null,
				document.text().lineOf(use) + 1)));
		editor.highlightErrors();
		Screens.settle(activity);
		assertTrue(code.requestFocus());
	}

	private void caretAt(int at) {
		code.getDocument().select(at, at);
		// What the caret rests in is known once the text is analysed, a
		// while after it changed, by the looper's clock.
		Shadows.shadowOf(Looper.getMainLooper())
				.idleFor(Duration.ofSeconds(1));
		Screens.settle(activity);
		until("analysed", () -> code.getAnalysis().revision() ==
				code.getDocument().revision());
	}

	private void open(String name) {
		Object screen = ReflectionHelpers.getField(activity, "screen");
		ProjectFileManager files = ReflectionHelpers.getField(screen, "files");
		ProjectPath path = ProjectPath.of(name);
		ReflectionHelpers.callInstanceMethod(screen, "openFile",
				ClassParameter.from(String.class, files.key()),
				ClassParameter.from(ProjectPath.class, path),
				ClassParameter.from(boolean.class, false));
		until(name, () -> ReflectionHelpers.getField(files, "coming") == null &&
				path.equals(files.file().getPath()));
		Screens.settle(activity);
	}

	private List<KeyboardShortcutInfo> keys() {
		List<KeyboardShortcutGroup> groups = new ArrayList<>();
		activity.onProvideKeyboardShortcuts(groups, null, 0);
		List<KeyboardShortcutInfo> keys = new ArrayList<>();
		for (KeyboardShortcutGroup group : groups) {
			keys.addAll(group.getItems());
		}
		return keys;
	}

	private static List<String> labels(List<KeyboardShortcutInfo> keys) {
		List<String> labels = new ArrayList<>();
		for (KeyboardShortcutInfo key : keys) {
			labels.add(key.getLabel().toString());
		}
		return labels;
	}

	// As a window does it: the views first, then the shortcut.
	private void press(KeyboardShortcutInfo key) {
		int keyCode = key.getKeycode();
		if (keyCode == 0) {
			assertEquals('/', key.getBaseCharacter());
			keyCode = KeyEvent.KEYCODE_SLASH;
		}
		KeyEvent down = new KeyEvent(0, 0, KeyEvent.ACTION_DOWN, keyCode, 0,
				key.getModifiers());
		if (!activity.dispatchKeyEvent(down) && down.isCtrlPressed()) {
			activity.dispatchKeyShortcutEvent(down);
		}
	}

	// What a key can change.
	private String state() {
		Object screen = ReflectionHelpers.getField(activity, "screen");
		ProjectFileManager files = ReflectionHelpers.getField(screen, "files");
		Document document = code.getDocument();
		View find = activity.findViewById(R.id.find_bar);
		Dialog dialog = ShadowDialog.getLatestDialog();
		return files.file().getPath() + "|" + document.text() + "|" +
				document.selection() + "|" +
				(find != null && find.getVisibility() == View.VISIBLE) + "|" +
				(dialog != null && dialog.isShowing()) + "|" +
				read("main.frag");
	}

	private String read(String name) {
		try {
			return new String(Files.readAllBytes(new File(folder, name)
					.toPath()), StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	private void write(String name, String text) throws IOException {
		Files.write(new File(folder, name).toPath(),
				text.getBytes(StandardCharsets.UTF_8));
	}
}
