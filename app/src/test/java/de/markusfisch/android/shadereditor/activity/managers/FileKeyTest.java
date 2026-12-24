package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;

import android.app.Activity;
import android.app.Application;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.lang.reflect.Proxy;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.project.ProjectOnDisk;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// The strip's key to the file before, on the real strip.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class FileKeyTest {
	@Rule
	public final Screens screens = new Screens();

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private Activity activity;

	// The key of the strip once the files of a project were opened in turn,
	// with the keys always shown.
	private TextView key(String... files) throws IOException {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		activity = controller.create().get();
		PreferenceManager.getDefaultSharedPreferences(activity).edit()
				.putBoolean(Preferences.AUTO_HIDE_EXTRA_KEYS, false)
				.commit();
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
		return root.findViewById(R.id.back_to_file);
	}

	@Test
	public void whileNothingRunsItNamesTheFileBefore() throws Exception {
		TextView key = key("a.glsl", "b.glsl");
		assertEquals(View.VISIBLE, key.getVisibility());
		assertEquals("a.glsl", key.getText().toString());
	}

	@Test
	public void besideTheRowTheStripRepeatsNoName() throws Exception {
		TextView key = key("main.frag", "lib.glsl");
		assertEquals(View.VISIBLE, key.getRootView()
				.findViewById(R.id.file_row).getVisibility());
		assertEquals(View.GONE, key.getVisibility());
	}
}
