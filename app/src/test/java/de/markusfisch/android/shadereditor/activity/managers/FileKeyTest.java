package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.app.Activity;
import android.app.Application;
import android.view.View;
import android.widget.LinearLayout;

import androidx.appcompat.app.AppCompatActivity;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import java.lang.reflect.Proxy;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.project.ProjectOnDisk;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// The way back to the file before, in the list of the row at the keyboard.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class FileKeyTest {
	@Rule
	public final Screens screens = new Screens();

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private Activity activity;
	private View row;

	// Where the list leads back to once the files of a project were opened in
	// turn, null for nowhere.
	private String key(String... files) throws IOException {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		activity = controller.create().get();
		ShaderEditorApp.preferences.init(activity);
		LinearLayout root = new LinearLayout(activity);
		activity.getLayoutInflater().inflate(R.layout.file_row, root);
		activity.getLayoutInflater().inflate(R.layout.extra_keys, root);
		ExtraKeysManager keys = new ExtraKeysManager(activity, root,
				(ExtraKeysManager.Editor) Proxy.newProxyInstance(
						getClass().getClassLoader(),
						new Class<?>[]{ExtraKeysManager.Editor.class},
						(proxy, method, args) -> null));
		keys.setHasText(true);
		keys.setCodeShown(() -> true);

		String[] texts = new String[files.length * 2];
		for (int i = 0; i < files.length; ++i) {
			texts[i * 2] = files[i];
			texts[i * 2 + 1] = "void main() {}\n";
		}
		ProjectOnDisk disk = new ProjectOnDisk(temp.getRoot(), texts);
		ProjectPath shown = null;
		for (String file : files) {
			shown = ProjectPath.parse(file).value();
			disk.project.load(shown, -1, problem -> {
			});
			disk.settle();
			disk.project.show(shown);
			disk.project.look(shown);
		}
		keys.showFiles(disk.project, shown, FileRowLayoutTest.files());
		row = root.findViewById(R.id.file_row);
		Act back = ReflectionHelpers.getField(keys.tools(), "back");
		return back == null ? null : back.title().toString();
	}

	@Test
	public void itNamesTheFileBefore() throws Exception {
		assertEquals("Back to a.glsl", key("a.glsl", "b.glsl"));
	}

	@Test
	public void ofOneFileItNamesNone() throws Exception {
		assertNull(key("a.glsl"));
	}

	@Test
	public void theRowOfFilesDoesNotStandInItsWay() throws Exception {
		assertEquals("Back to main.frag", key("main.frag", "lib.glsl"));
		assertEquals(View.VISIBLE, row.getVisibility());
	}
}
