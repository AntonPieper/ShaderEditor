package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import de.markusfisch.android.shadereditor.project.Copies;

// Why a wallpaper was not set is said in the reader's language.
@RunWith(RobolectricTestRunner.class)
public class WallpaperRefusalTest {
	@Rule
	public final StateWorld world = new StateWorld();

	@Test
	public void aShaderWithErrorsIsRefusedInGerman() throws IOException {
		RuntimeEnvironment.setQualifiers("+de");
		world.write("Grey/main.frag",
				"#include \"missing.glsl\"\nvoid main() { }\n");
		world.start("Grey/main.frag");
		LibraryLooks looks = ReflectionHelpers.getField(world.library(),
				"looks");
		ProjectFile file = ReflectionHelpers.getField(world.library(), "open");
		String[] told = new String[1];
		looks.setWallpaper(Copies.On.BOTH,
				(String) null, file.getProject(), 1f,
				problem -> told[0] = problem);
		until("the answer", () -> told[0] != null);
		assertEquals("der Shader hat Fehler; behebe sie zuerst", told[0]);
	}
}
