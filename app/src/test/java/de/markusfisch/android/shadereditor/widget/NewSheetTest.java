package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.app.Dialog;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.chip.ChipGroup;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.lang.reflect.Proxy;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.project.Naming;

@RunWith(RobolectricTestRunner.class)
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

	// What Create asks for when name is typed for a shader.
	private String created(String name) {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		Object[] asked = {null};
		NewSheet sheet = new NewSheet(controller.setup().get(),
				NewSheet.Kind.SHADER, (NewSheet.Listener) Proxy
				.newProxyInstance(NewSheetTest.class.getClassLoader(),
						new Class<?>[]{NewSheet.Listener.class},
						(proxy, method, args) -> {
							if ("onCreate".equals(method.getName())) {
								asked[0] = args[1];
							}
							return null;
						}));
		sheet.showFolder();
		sheet.setNames(new Naming(List.of("Taken.frag")));
		Dialog dialog = ShadowDialog.getLatestDialog();
		((TextView) dialog.findViewById(R.id.new_name)).setText(name);
		View create = dialog.findViewById(R.id.new_create);
		if (create.isEnabled()) {
			create.performClick();
		}
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		return (String) asked[0];
	}

	// A sheet typed into as a keyboard does it, at the caret.
	private final class Keyboard {
		private final EditText name;
		private final Dialog dialog;
		private Object made;

		private Keyboard(NewSheet.Kind kind) {
			var controller = screens.build(AppCompatActivity.class);
			controller.get().setTheme(R.style.Theme_ShaderEditor);
			NewSheet sheet = new NewSheet(controller.setup().get(), kind,
					(NewSheet.Listener) Proxy.newProxyInstance(
							NewSheetTest.class.getClassLoader(),
							new Class<?>[]{NewSheet.Listener.class},
							(proxy, method, args) -> {
								if ("onCreate".equals(method.getName())) {
									made = args[1];
								}
								return null;
							}));
			sheet.showFolder();
			sheet.setNames(new Naming(List.of()));
			dialog = ShadowDialog.getLatestDialog();
			name = dialog.findViewById(R.id.new_name);
		}

		private void type(String text) {
			for (char c : text.toCharArray()) {
				// As BaseInputConnection does: the caret to the end of
				// what is selected, which the replacement takes along.
				int start = name.getSelectionStart();
				int end = name.getSelectionEnd();
				name.setSelection(end);
				name.getText().replace(start, end, String.valueOf(c));
			}
		}

		private void back(int times) {
			for (int i = 0; i < times; ++i) {
				int at = name.getSelectionStart();
				name.getText().delete(at - 1, at);
			}
		}

		private void says(String field, int caret) {
			assertEquals(field, name.getText().toString());
			assertEquals(field, caret, name.getSelectionStart());
		}

		private Object create() {
			dialog.findViewById(R.id.new_create).performClick();
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			return made;
		}
	}

	// There, back, there again, back past the dot and there once more: the
	// kind's ending stands behind what was typed while that has none.
	@Test
	public void theFieldFollowsWhatIsTyped() {
		for (NewSheet.Kind kind : new NewSheet.Kind[]{NewSheet.Kind.SHADER,
				NewSheet.Kind.EMPTY}) {
			String ending = kind == NewSheet.Kind.SHADER ? ".frag" : ".glsl";
			Keyboard keys = new Keyboard(kind);
			keys.type("Form");
			keys.says("Form" + ending, 4);
			keys.type(".vert");
			keys.says("Form.vert", 9);
			keys.back(5);
			keys.says("Form" + ending, 4);
			keys.type(".vert");
			keys.says("Form.vert", 9);
			keys.back(4);
			keys.says("Form." + ending, 5);
			keys.back(1);
			keys.says("Form" + ending, 4);
			keys.type(".vert");
			keys.says("Form.vert", 9);
			assertEquals("Form.vert", keys.create());
		}
	}

	@Test
	public void theFieldFollowsTypingInTheMiddle() {
		Keyboard keys = new Keyboard(NewSheet.Kind.EMPTY);
		keys.type("Fm.vert");
		keys.name.setSelection(1);
		keys.type("or");
		keys.says("Form.vert", 3);
		// The dot goes, and comes back.
		keys.name.setSelection(5);
		keys.back(1);
		keys.says("Formvert.glsl", 4);
		keys.type(".");
		keys.says("Form.vert", 5);
	}

	@Test
	public void theFieldFollowsAKeyboardThatComposes() {
		Keyboard keys = new Keyboard(NewSheet.Kind.SHADER);
		InputConnection input = keys.name.onCreateInputConnection(
				new EditorInfo());
		for (String word : new String[]{"F", "Fo", "For", "Form", "Form.",
				"Form.v", "Form.vert", "Form.ver", "Form", "Form.vert"}) {
			input.setComposingText(word, 1);
		}
		input.finishComposingText();
		keys.says("Form.vert", 9);
		assertEquals("Form.vert", keys.create());
	}

	// What was done to the ending itself stays done.
	@Test
	public void anEndingChangedByHandIsLeftAlone() {
		Keyboard keys = new Keyboard(NewSheet.Kind.EMPTY);
		keys.type("Form");
		keys.name.setSelection(keys.name.length());
		keys.back(5);
		keys.says("Form", 4);
		keys.type("x");
		keys.says("Formx", 5);
	}

	@Test
	public void aShaderTypedWithoutAnEndingIsAFragmentShader() {
		assertEquals("Beta.frag", created("Beta"));
		assertEquals("v1.5.frag", created("v1.5"));
		assertEquals("Dr. No.frag", created("Dr. No"));
		for (String kept : new String[]{"a.glsl", "a.vert", "a.FRAG",
				"notes.txt"}) {
			assertEquals(kept, created(kept));
		}
		// Refused: the name it would get is there.
		assertNull(created("Taken"));
	}

	// The field after stem is typed over the suggested one and the kinds are
	// tapped in turn.
	private String field(String typed, int... kinds) {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		NewSheet sheet = new NewSheet(controller.setup().get(),
				NewSheet.Kind.SHADER, (NewSheet.Listener) Proxy
				.newProxyInstance(NewSheetTest.class.getClassLoader(),
						new Class<?>[]{NewSheet.Listener.class},
						(proxy, method, args) -> null));
		sheet.showFolder();
		sheet.setNames(new Naming(List.of()));
		Dialog dialog = ShadowDialog.getLatestDialog();
		EditText name = dialog.findViewById(R.id.new_name);
		name.getText().replace(name.getSelectionStart(),
				name.getSelectionEnd(), typed);
		ChipGroup group = dialog.findViewById(R.id.new_kind);
		for (int kind : kinds) {
			group.check(kind);
		}
		return name.getText().toString();
	}

	@Test
	public void theEndingFollowsTheKindOfATypedName() {
		assertEquals("Meins", field("Meins", R.id.new_folder));
		assertEquals("Meins", field("Meins", R.id.new_library));
		assertEquals("Meins.glsl", field("Meins", R.id.new_empty));
		assertEquals("Meins.frag",
				field("Meins", R.id.new_folder, R.id.new_shader));
		assertEquals("Version 1.5",
				field("Version 1.5", R.id.new_folder));
	}

	// What Create asks for when the suggested name is deleted, the kinds are
	// tapped in turn and typed is typed then.
	private String typedAfterDeleting(String typed, int... kinds) {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		Object[] made = {null};
		NewSheet sheet = new NewSheet(controller.setup().get(),
				NewSheet.Kind.SHADER, (NewSheet.Listener) Proxy
				.newProxyInstance(NewSheetTest.class.getClassLoader(),
						new Class<?>[]{NewSheet.Listener.class},
						(proxy, method, args) -> {
							if ("onCreate".equals(method.getName())) {
								made[0] = args[1];
							}
							return null;
						}));
		sheet.showFolder();
		sheet.setNames(new Naming(List.of()));
		Dialog dialog = ShadowDialog.getLatestDialog();
		EditText name = dialog.findViewById(R.id.new_name);
		name.getText().delete(name.getSelectionStart(),
				name.getSelectionEnd());
		ChipGroup group = dialog.findViewById(R.id.new_kind);
		for (int kind : kinds) {
			group.check(kind);
		}
		name.getText().insert(name.getSelectionStart(), typed);
		dialog.findViewById(R.id.new_create).performClick();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		return (String) made[0];
	}

	@Test
	public void aFolderTypedAfterTheSuggestedNameWasDeletedHasNoEnding() {
		assertEquals("Meins",
				typedAfterDeleting("Meins", R.id.new_folder));
	}

	@Test
	public void aFileAfterAFolderGetsItsEndingAgain() {
		assertEquals("wave.glsl", typedAfterDeleting("wave",
				R.id.new_folder, R.id.new_empty));
	}

	@Test
	public void aTypedEndingWinsOverTheOneThatStoodInTheField() {
		assertEquals("wave.txt",
				typedAfterDeleting("wave.txt", R.id.new_empty));
		assertEquals("wave.vert",
				typedAfterDeleting("wave.vert", R.id.new_shader));
		assertEquals("v1.5.frag",
				typedAfterDeleting("v1.5", R.id.new_shader));
	}

	@Test
	public void anEndingTypedOnPurposeStays() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		NewSheet sheet = new NewSheet(controller.setup().get(),
				NewSheet.Kind.SHADER, (NewSheet.Listener) Proxy
				.newProxyInstance(NewSheetTest.class.getClassLoader(),
						new Class<?>[]{NewSheet.Listener.class},
						(proxy, method, args) -> null));
		sheet.showFolder();
		sheet.setNames(new Naming(List.of()));
		Dialog dialog = ShadowDialog.getLatestDialog();
		TextView name = dialog.findViewById(R.id.new_name);
		name.setText("wave.vert");
		((ChipGroup) dialog.findViewById(R.id.new_kind)).check(
				R.id.new_empty);
		assertEquals("wave.vert", name.getText().toString());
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
