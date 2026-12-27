package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;

import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.project.ExamplesTest;
import de.markusfisch.android.shadereditor.project.ProjectPath;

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
