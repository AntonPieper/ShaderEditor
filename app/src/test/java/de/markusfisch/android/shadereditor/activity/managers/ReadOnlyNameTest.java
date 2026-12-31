package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Rect;
import android.view.View;

import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.project.ExamplesTest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.CodeView;

// What the app says of a shader it only reads names that shader.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w360dp-h1000dp-xxhdpi")
public class ReadOnlyNameTest extends DrawerOnScreen {
	@Test
	public void theBannerNamesTheShaderNotExplore() {
		start();
		ProjectPath example = example();
		String key = ReflectionHelpers.getField(drawer, "examplesKey");
		drawer.openFile(key, example, null);
		Screens.until(example + " open", () -> open() != null &&
				open().getPath().equals(example) &&
				example.equals(open().getProject().running()));
		work();
		ReflectionHelpers.callInstanceMethod(
				ReflectionHelpers.<Object>getField(screen, "screen"),
				"tellReadOnly", ReflectionHelpers.ClassParameter.from(
						ProjectFile.class, open()));
		work();
		String name = example.getFolder().substring(
				example.getFolder().lastIndexOf('/') + 1);
		assertEquals(screen.getString(R.string.file_read_only, name),
				((TextView) screen.findViewById(
						com.google.android.material.R.id.snackbar_text))
						.getText().toString());
	}

	// With the caret on the last line in sight, as when typing low on the
	// screen, the message leaves that line to be seen.
	@Test
	public void theMessageLeavesTheLineTypedInToBeSeen() {
		start();
		ProjectPath example = example();
		String key = ReflectionHelpers.getField(drawer, "examplesKey");
		drawer.openFile(key, example, null);
		Screens.until(example + " open", () -> open() != null &&
				open().getPath().equals(example) &&
				example.equals(open().getProject().running()));
		work();
		Object library = ReflectionHelpers.getField(screen, "screen");
		CodeView code = ((EditorFragment) ReflectionHelpers.getField(library,
				"editorFragment")).findableCode();
		// Long enough to reach below the screen.
		Document document = code.getDocument();
		document.replace(0, 0, Text.of(new String(new char[200])
				.replace('\0', '\n')));
		work();
		int line = code.scroll()[1] / code.getLineHeight() +
				code.getHeight() / code.getLineHeight() - 1;
		int at = document.text().lineStart(line);
		document.select(at, at);
		work();
		ReflectionHelpers.callInstanceMethod(library, "tellReadOnly",
				ReflectionHelpers.ClassParameter.from(ProjectFile.class,
						open()));
		work();
		View message = (View) screen.findViewById(
				com.google.android.material.R.id.snackbar_text).getParent()
				.getParent();
		Rect caret = new Rect();
		ReflectionHelpers.callInstanceMethod(code, "selectionRect",
				ReflectionHelpers.ClassParameter.from(Rect.class, caret));
		int[] of = new int[2];
		code.getLocationInWindow(of);
		int[] bar = new int[2];
		message.getLocationInWindow(bar);
		assertTrue("caret " + (of[1] + caret.bottom) + ", message " + bar[1],
				of[1] + caret.bottom <= bar[1]);
	}

	private ProjectFile open() {
		return ReflectionHelpers.<Object>getField(ReflectionHelpers
				.<Object>getField(screen, "screen"), "open")
				instanceof ProjectFile file ? file : null;
	}

	private static ProjectPath example() {
		for (ProjectPath path : ExamplesTest.shaders()) {
			String[] files = new File(ExamplesTest.folder(),
					path.getFolder()).list();
			if (path.getFileName().equals("main.frag") && files != null &&
					files.length > 1) {
				return path;
			}
		}
		throw new AssertionError("no example of several files");
	}
}
