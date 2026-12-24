package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;

import android.content.Intent;
import android.net.Uri;
import android.provider.OpenableColumns;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.fakes.RoboCursor;
import org.robolectric.shadows.ShadowContentResolver;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.util.List;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;

/** The name of the file made of one another app opens. */
@RunWith(RobolectricTestRunner.class)
public class SharedNameTest {
	@Rule
	public final Screens screens = new Screens();

	private final Uri uri = Uri.parse("content://files/external/file/1563");

	@Test
	public void itIsTheNameItsProviderGives() {
		assertMade(new Object[]{"tide.glsl", null}, "tide.frag");
	}

	// MediaStore on Android 6: a display name of null, the path alone.
	@Test
	public void withoutOneItIsTheNameOfItsPath() {
		assertMade(new Object[]{null, "/storage/emulated/0/Download/ebb.glsl"},
				"ebb.frag");
	}

	@Test
	public void withoutEitherItIsTheEndOfTheAddress() {
		assertMade(null, "1563.frag");
	}

	private void assertMade(Object[] row, String file) {
		ActivityController<MainActivity> screen =
				screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		// The screen's own, which a cursor is set for.
		ShadowContentResolver resolver = Shadows.shadowOf(
				screen.get().getContentResolver());
		if (row != null) {
			RoboCursor told = new RoboCursor();
			told.setColumnNames(List.of(OpenableColumns.DISPLAY_NAME, "_data"));
			told.setResults(new Object[][]{row});
			resolver.setCursor(uri, told);
		}
		resolver.registerInputStreamSupplier(uri, () ->
				new ByteArrayInputStream("void main() {}\n".getBytes()));

		screen.newIntent(new Intent(Intent.ACTION_VIEW)
				.setDataAndType(uri, "text/plain"));

		File library = UserFilesProvider.getUserFilesDir(
				RuntimeEnvironment.getApplication());
		until("the library has " + file,
				() -> new File(library, file).isFile());
	}
}
