package de.markusfisch.android.shadereditor.git;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Looper;
import android.text.Layout;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowPausedLooper;

import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.managers.GitDrawer;
import de.markusfisch.android.shadereditor.activity.managers.ProjectHolds;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.project.Projects;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class RepoLineTest {
	@Rule
	public final Screens screens = new Screens();

	private boolean opened;

	// At large text the address takes more than one line: all of it shows,
	// the repository's name at its end too.
	@Test
	public void theAddressShowsWhole() {
		RuntimeEnvironment.setFontScale(2);
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		Projects projects = new Projects(activity);
		DrawerGit git = DrawerGit.attach(activity,
				new ProjectHolds(new ProjectHolds.Shared(projects, 0)), null);
		projects.openLibrary(library -> {
			library.project().close();
			opened = true;
		});
		ShadowPausedLooper main = (ShadowPausedLooper)
				shadowOf(Looper.getMainLooper());
		while (!opened) {
			main.poll(20_000);
			assertFalse("nothing comes any more", main.isIdle());
			main.runOneTask();
		}
		View drawer = LayoutInflater.from(activity)
				.inflate(R.layout.navigation_drawer, null);
		TextView line = drawer.findViewById(R.id.navigation_subtitle);

		RepoLines.put("sky", "https://github.com/AntonPieper/pocket-shaders");
		Listing listing = git.decorate(Level.folder(projects.libraryKey(),
				"sky"), new Listing("sky", null, false, false,
				Listing.Bar.NEW, null, List.of(), null), line);
		line.setText(listing.subtitle());
		int width = Math.round(280 * activity.getResources()
				.getDisplayMetrics().density);
		drawer.measure(View.MeasureSpec.makeMeasureSpec(width,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(width * 2,
						View.MeasureSpec.EXACTLY));
		drawer.layout(0, 0, width, width * 2);

		Layout shown = line.getLayout();
		int last = shown.getLineCount() - 1;
		assertTrue("it fits one line", last > 0);
		for (int i = 0; i <= last; ++i) {
			assertEquals("cut in line " + i, 0, shown.getEllipsisCount(i));
		}
		assertEquals(line.getText().length(), shown.getLineEnd(last));
		assertTrue(line.getText().toString().endsWith("pocket-shaders"));
	}
}
