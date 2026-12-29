package de.markusfisch.android.shadereditor.fragment;

import static org.junit.Assert.assertEquals;
import static de.markusfisch.android.shadereditor.Screens.until;

import android.content.Intent;
import androidx.fragment.app.FragmentActivity;
import androidx.recyclerview.widget.RecyclerView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import java.nio.charset.StandardCharsets;
import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;

@RunWith(RobolectricTestRunner.class)
public class UniformShaderSearchTest {
	@Rule public final Screens screens = new Screens();

	@Test
	public void aSearchThatLeavesFewerRowsShowsThem() {
		var main = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(main);
		Projects projects = new Projects(main.get());
		until("library", () -> projects.libraryKey() != null);
		String key = projects.libraryKey();
		boolean[] written = {false};
		projects.change(key, store -> {
			for (String n : new String[]{"edited", "aa", "bb", "cc", "zebra"}) {
				store.write(ProjectPath.of("rv/" + n + ".frag"),
						"void main() {}\n".getBytes(StandardCharsets.UTF_8), null);
			}
			return new ProjectStore.Done(null);
		}, done -> written[0] = true);
		until("files", () -> written[0]);
		Intent intent = new Intent()
				.putExtra(AddUniformActivity.PROJECT, key)
				.putExtra(AddUniformActivity.FILE, "rv/edited.frag");
		var c = screens.build(FragmentActivity.class, intent);
		c.get().setTheme(R.style.Theme_ShaderEditor);
		FragmentActivity a = c.setup().get();
		UniformShaderPageFragment page = new UniformShaderPageFragment();
		a.getSupportFragmentManager().beginTransaction()
				.add(android.R.id.content, page).commitNow();
		RecyclerView list = page.getView().findViewById(R.id.shaders);
		until("rows", () -> list.getAdapter().getItemCount() >= 5);
		until("laid out", () -> list.getChildCount() >= 5);
		page.onSearch("zebra");
		until("found", () -> !list.isLayoutRequested());
		assertEquals(1, list.getAdapter().getItemCount());
	}

	// Of an update that waits, the paths start where the library's file is.
	@Test
	public void aTextOfAnUpdateNamesFilesFromItsLibrary() {
		assertEquals(ProjectPath.of("rv/lib/glow/a.frag"), new FolderInputs(
				RuntimeEnvironment.getApplication(), new Intent()
				.putExtra(AddUniformActivity.PROJECT, "key")
				.putExtra(AddUniformActivity.FILE,
						"rv/lib/glow/.shadereditor-update/a.frag")).edited());
	}
}
