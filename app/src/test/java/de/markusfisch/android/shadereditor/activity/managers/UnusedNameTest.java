package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Dialog;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.EditorInfo;
import android.widget.TextView;

import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.RecyclerView;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import com.google.android.material.snackbar.Snackbar;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.PictureKey;
import de.markusfisch.android.shadereditor.widget.ShaderView;

// A name nothing uses, from the build to the message that takes it back.
@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w360dp-h780dp-port-xhdpi",
		shadows = TypingRowTest.Keyboard.class)
public class UnusedNameTest {
	private static final String AMBER = "const vec3 AMBER = vec3(1.0);\n";
	private static final String TEXT = "precision mediump float;\n" + AMBER +
			"float a = 1.0, b;\nvoid main() { gl_FragColor = vec4(a); }\n";

	@Rule
	public final StateWorld world = new StateWorld();

	@After
	public void end() {
		TypingRowTest.Keyboard.open = false;
	}

	@Test
	public void removeTakesItOutAndUndoBringsItBack() throws IOException {
		start();
		CodeView.Names names = names();
		caret(TEXT.indexOf("AMBER") + 2);
		assertTrue(names.unused());
		assertTrue(names.remove(true));
		assertEquals(TEXT.replace(AMBER, ""), text());
		TextView said = find(com.google.android.material.R.id.snackbar_text);
		assertEquals(world.activity().getString(R.string.unused_removed,
				"AMBER"), said.getText().toString());
		find(com.google.android.material.R.id.snackbar_action).performClick();
		assertEquals(TEXT, text());
		assertFalse(document().canUndo());
	}

	// Its Undo would take back the other edit.
	@Test
	public void theMessageGoesWithTheNextEdit() throws IOException {
		start();
		caret(TEXT.indexOf("AMBER") + 2);
		assertTrue(names().remove(true));
		Snackbar said = StateWorld.field(StateWorld.field(StateWorld.field(
				world.library(), "editorFragment"), "editor"), "removed");
		assertTrue(said.isShownOrQueued());
		document().replace(0, 0, Text.of("\n"));
		world.work();
		assertFalse(said.isShownOrQueued());
	}

	// While the message is still on its way: all of the text fits.
	@Test
	public void typingAtOnceMovesNothing() throws IOException {
		start();
		frame();
		caret(TEXT.indexOf("AMBER") + 2);
		ShadowChoreographer.setPaused(true);
		ShadowChoreographer.setFrameDelay(Duration.ofMillis(15));
		assertTrue(names().remove(true));
		frames(4);
		code().onCreateInputConnection(new EditorInfo()).commitText("a", 1);
		frames(40);
		assertEquals(0, code().getScrollY());
	}

	private static void frames(int count) {
		for (int i = 0; i < count; ++i) {
			ShadowLooper.idleMainLooper(15, TimeUnit.MILLISECONDS);
		}
	}

	// The caret stays in the line typed in, or that Undo brought back.
	@Test
	public void startSaysThatTheLineIsDone() throws IOException {
		start();
		int at = TEXT.indexOf("AMBER") + 2;
		caret(at);
		assertTrue(names().remove(true));
		document().undo();
		document().select(at, at);
		pause();
		settle();
		assertFalse(names().unused());
		world.library().run();
		world.work();
		settle();
		assertTrue(names().unused());
		assertTrue(names().remove(false));
	}

	// In the comment AMBER has a use, once the comment opens.
	@Test
	public void aUseOutOfACommentEndsIt() throws IOException {
		String text = TEXT.replace("main() { ",
				"main() {\n/*\na = AMBER.x;\n/**/\n");
		world.write("Grey/main.frag", text);
		start("Grey/main.frag");
		caret(text.indexOf("AMBER") + 2);
		assertTrue(names().remove(false));
		int at = text.indexOf("/*");
		document().replace(at, at + 2, Text.EMPTY);
		pause();
		assertFalse(names().unused());
		assertFalse(names().remove(true));
	}

	@Test
	public void itGoesOnlyFromTheTextAndTheFilesThatWereBuilt()
			throws IOException {
		start();
		caret(TEXT.indexOf("AMBER") + 2);
		assertTrue(names().remove(false));
		StateWorld.<EditorFragment>field(world.library(), "editorFragment")
				.forgetBuilt();
		assertTrue(names().unused());
		assertFalse(names().remove(true));
		// The next build tells it again.
		document().replace(TEXT.length(), TEXT.length(), Text.of("\n"));
		pause();
		assertTrue(names().unused());
		assertFalse(names().remove(true));
		settle();
		assertTrue(names().remove(false));
	}

	@Test
	public void oneThatSharesItsDeclarationStays() throws IOException {
		start();
		caret(TEXT.indexOf("b;"));
		assertTrue(names().unused());
		assertFalse(names().remove(true));
		assertEquals(TEXT, text());
	}

	@Test
	public void noneIsToldOfAFileAnotherIncludes() throws IOException {
		world.write("Grey/other.frag", "#include \"main.frag\"\n");
		start();
		caret(TEXT.indexOf("AMBER") + 2);
		assertFalse(names().unused());
	}

	@Test
	public void anInputOfAnotherMayBeTold() throws IOException {
		world.write("Grey/other.frag", "#pragma se input \"main.frag\"\n" +
				"uniform sampler2D main_;\nvoid main() {}\n");
		start();
		caret(TEXT.indexOf("AMBER") + 2);
		assertTrue(names().unused());
	}

	@Test
	public void theWordIsWholeInEnglish() throws IOException {
		theWordIsWhole("en", "Remove");
	}

	@Test
	public void theWordIsWholeInGerman() throws IOException {
		theWordIsWhole("de", "Entfernen");
	}

	@Test
	public void theWordIsWholeInRussian() throws IOException {
		theWordIsWhole("ru", "Убрать");
	}

	@Test
	public void theWordIsWholeInUkrainian() throws IOException {
		theWordIsWhole("uk", "Прибрати");
	}

	@Test
	public void theWordIsWholeInChinese() throws IOException {
		theWordIsWhole("zh-rCN", "移除");
	}

	@Test
	public void theWordIsWholeInTraditionalChinese() throws IOException {
		theWordIsWhole("zh-rTW", "移除");
	}

	// At the caret in an unused name it stands alone behind the signs, and
	// the picture keeps its key.
	private void theWordIsWhole(String language, String word)
			throws IOException {
		RuntimeEnvironment.setQualifiers("+" + language);
		start();
		// What says that it builds would take the room.
		world.built();
		caret(TEXT.indexOf("AMBER") + 2);
		this.<PictureKey>find(R.id.tool_picture).setWanted(true);
		frame();
		TextView action = find(R.id.name_action);
		assertTrue(action.isShown());
		assertEquals(word, action.getText().toString());
		assertEquals(1, action.getLineCount());
		assertEquals(0, action.getLayout().getEllipsisCount(0));
		assertTrue(action.getLayout().getLineWidth(0) <= action.getWidth() -
				action.getTotalPaddingLeft() - action.getTotalPaddingRight());
		assertTrue(find(R.id.tool_picture).isShown());
		ViewGroup row = find(R.id.extra_keys);
		Rect place = new Rect();
		assertTrue(action.getGlobalVisibleRect(place));
		assertEquals(action.getWidth(), place.width());
		assertTrue(place.right <= row.getWidth());
		RecyclerView signs = find(R.id.completions);
		assertTrue(signs.getWidth() * 2 >= signs.getChildAt(0).getWidth() * 3);
		// One that cannot go has the word of before.
		caret(TEXT.indexOf("b;"));
		frame();
		assertEquals(world.activity().getString(R.string.a11y_uses_of, "b"),
				action.getContentDescription().toString());
		// The message beside its Undo takes one line.
		caret(TEXT.indexOf("AMBER") + 2);
		assertTrue(names().remove(true));
		frame();
		assertEquals(1, this.<TextView>find(
				com.google.android.material.R.id.snackbar_text)
				.getLineCount());
	}

	@Test
	public void theSheetSaysThatNothingUsesIt() throws IOException {
		start();
		caret(TEXT.indexOf("b;"));
		assertEquals("b from main.frag is used nowhere", noteOfUses());
		caret(TEXT.indexOf("a = 1"));
		assertEquals("", noteOfUses());
	}

	private String noteOfUses() {
		names().uses(false);
		Dialog sheet = ShadowDialog.getLatestDialog();
		TextView count = sheet.findViewById(R.id.uses_count);
		String searching = world.activity().getString(R.string.uses_searching);
		world.until(() -> !searching.contentEquals(count.getText()));
		TextView note = sheet.findViewById(R.id.uses_note);
		sheet.dismiss();
		world.work();
		return note.getText().toString();
	}

	@Test
	public void talkBackHearsItAndHasBothActions() throws IOException {
		start();
		caret(TEXT.indexOf("AMBER") + 2);
		AccessibilityNodeInfo node = code().createAccessibilityNodeInfo();
		assertEquals("Line 2 of 5, AMBER, unused", said(node));
		assertEquals("Remove AMBER", action(node, R.id.name_remove));
		assertEquals("Uses of AMBER", action(node, R.id.name_uses));
		assertTrue(code().performAccessibilityAction(R.id.name_uses, null));
		assertTrue(ShadowDialog.getLatestDialog().isShowing());
		ShadowDialog.getLatestDialog().dismiss();
		assertTrue(code().performAccessibilityAction(R.id.name_remove, null));
		assertEquals(TEXT.replace(AMBER, ""), text());

		caret(text().indexOf("b;"));
		node = code().createAccessibilityNodeInfo();
		assertEquals("Line 2 of 4, b, unused", said(node));
		assertEquals("", action(node, R.id.name_remove));
		assertEquals("Uses of b", action(node, R.id.name_uses));
		caret(text().indexOf("a = 1"));
		assertFalse(said(code().createAccessibilityNodeInfo())
				.contains("unused"));
	}

	private static String said(AccessibilityNodeInfo node) {
		return String.valueOf(AccessibilityNodeInfoCompat.wrap(node)
				.getStateDescription());
	}

	private static String action(AccessibilityNodeInfo node, int id) {
		for (var action : node.getActionList()) {
			if (action.getId() == id) {
				return String.valueOf(action.getLabel());
			}
		}
		return "";
	}

	// Lays the screen out, with the keyboard up.
	private void frame() {
		TypingRowTest.Keyboard.open = true;
		code().requestFocus();
		View root = world.activity().getWindow().getDecorView();
		world.activity().findViewById(R.id.main_layout).requestLayout();
		var metrics = root.getResources().getDisplayMetrics();
		for (int i = 0; i < 3; ++i) {
			root.measure(View.MeasureSpec.makeMeasureSpec(metrics.widthPixels,
					View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(
					metrics.heightPixels, View.MeasureSpec.EXACTLY));
			root.layout(0, 0, root.getMeasuredWidth(),
					root.getMeasuredHeight());
			world.work();
		}
	}

	private void start() throws IOException {
		world.write("Grey/main.frag", TEXT);
		start("Grey/main.frag");
	}

	private void start(String path) {
		world.start(path);
		settle();
	}

	private void settle() {
		ReflectionHelpers.setField(world.library(), "firstPicture", false);
		ShaderViewManager manager = StateWorld.field(world.activity(),
				"shaderViewManager");
		ShaderView view = StateWorld.field(manager, "shaderView");
		ReflectionHelpers.setField(manager, "settledRequest",
				view.getEngine().requested());
		StateWorld.<ShaderViewManager.Listener>field(manager, "listener")
				.onShaderSettled(true);
		world.work();
	}

	// Behind an edit: the text is analysed and built, its names are told
	// once the picture has settled.
	private void pause() {
		ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);
		caret(document().selection().head());
		assertEquals("AMBER", names().name());
	}

	private void caret(int at) {
		document().select(at, at);
		world.until(() -> code().getAnalysis().revision() ==
				document().revision());
		world.work();
	}

	private CodeView code() {
		return StateWorld.<EditorFragment>field(world.library(),
				"editorFragment").findableCode();
	}

	private CodeView.Names names() {
		return StateWorld.field(code(), "names");
	}

	private Document document() {
		return world.file().getProject().document(world.file().getPath());
	}

	private String text() {
		return document().text().toString();
	}

	private <T extends View> T find(int id) {
		world.work();
		return world.activity().getWindow().getDecorView().findViewById(id);
	}
}
