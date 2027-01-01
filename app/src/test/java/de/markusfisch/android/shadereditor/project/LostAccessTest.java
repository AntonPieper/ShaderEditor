package de.markusfisch.android.shadereditor.project;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.net.Uri;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import de.markusfisch.android.shadereditor.opengl.UniformTable;

// Said as a kind, which a screen words in the reader's language.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class LostAccessTest {
	private final Projects projects =
			new Projects(RuntimeEnvironment.getApplication());

	@Test
	public void aZipThatMayNotBeReadAnyMore() {
		Uri uri = Uri.parse("content://elsewhere/a.zip");
		Shadows.shadowOf(RuntimeEnvironment.getApplication()
				.getContentResolver()).registerInputStreamSupplier(uri, () -> {
			throw new SecurityException("Permission Denial: reading");
		});
		Said[] told = {null};
		Unzip unzip = projects.unzip(uri, "a.zip", "Untitled", name -> {
		}, state -> {
		}, problem -> told[0] = problem);
		until("what is told", () -> told[0] != null);
		projects.discard(unzip);
		assertEquals(Said.of(Said.Kind.NO_ACCESS), told[0]);
	}

	@Test
	public void aWallpaperThatMayNotBeChanged() throws Exception {
		ProjectPath main = ProjectPath.of("main.frag");
		var files = ZipProjectFiles.of(new Zips()
				.add("main.frag", "void main() {}").end());
		Said[] told = {null};
		projects.setWallpaper(Copies.On.BOTH,
				Preparation.prepare(files, main,
				ProjectLimits.DEFAULT, UniformTable.builtins()), main, 1f, 0,
				null, "a", (read, entry) -> {
					throw new SecurityException("Permission Denial");
				}, null, problem -> told[0] = problem);
		until("what is told", () -> told[0] != null);
		assertEquals(Said.of(Said.Kind.NO_ACCESS), told[0]);
	}
}
