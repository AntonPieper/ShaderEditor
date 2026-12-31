package de.markusfisch.android.shadereditor.fragment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.ActivityManager;
import android.content.Intent;
import android.content.pm.ConfigurationInfo;
import android.view.View;
import android.widget.ListView;

import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;

// The name of the page alone does not say what is played.
@RunWith(RobolectricTestRunner.class)
public class PlaybackPageTest {
	@Rule
	public final Screens screens = new Screens();

	@Test
	public void bothRowsSayThatItIsWhatThePhonePlays() {
		var gles = new ConfigurationInfo();
		gles.reqGlEsVersion = 0x30000;
		Shadows.shadowOf(RuntimeEnvironment.getApplication()
				.getSystemService(ActivityManager.class))
				.setDeviceConfigurationInfo(gles);
		var main = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(main);
		var projects = new Projects(main.get());
		Screens.until("the library", () -> projects.libraryKey() != null);
		String key = projects.libraryKey();
		boolean[] written = {false};
		projects.change(key, store -> {
			store.write(ProjectPath.of("rv/main.frag"), "void main() {}\n"
					.getBytes(StandardCharsets.UTF_8), null);
			return new ProjectStore.Done(null);
		}, done -> written[0] = true);
		Screens.until("the file", () -> written[0]);
		var controller = screens.build(FragmentActivity.class, new Intent()
				.putExtra(AddUniformActivity.PROJECT, key)
				.putExtra(AddUniformActivity.FILE, "rv/main.frag"));
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		FragmentActivity activity = controller.setup().get();
		Fragment page = UniformMicrophonePageFragment.of(
				HostDirective.PLAYBACK);
		activity.getSupportFragmentManager().beginTransaction()
				.add(android.R.id.content, page).commitNow();
		View view = page.requireView();
		ListView list = view.findViewById(R.id.uniforms);
		Screens.until("the rows", () -> list.getAdapter().getCount() > 0);
		assertEquals(2, list.getAdapter().getCount());
		for (int i = 0; i < 2; ++i) {
			String says = String.valueOf(((Map<?, ?>) list.getAdapter()
					.getItem(i)).get("rationale"));
			assertTrue(says, says.contains(
					"what the phone plays, from any app"));
		}
	}
}
