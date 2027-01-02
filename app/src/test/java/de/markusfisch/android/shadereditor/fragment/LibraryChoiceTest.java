package de.markusfisch.android.shadereditor.fragment;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.content.Context;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.database.DataRecords;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;

// Settings list the shaders of the library as the drawer does.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, application = Application.class)
public class LibraryChoiceTest {
	@Test
	public void theShadersGoFromAToZWhateverWasChangedLast()
			throws IOException {
		Context context = RuntimeEnvironment.getApplication();
		File library = UserFilesProvider.getUserFilesDir(context);
		long time = 1_700_000_000_000L;
		for (String name : new String[]{"Aurora 2.frag", "zebra.frag",
				"Moss.frag", "Aurora 10.frag"}) {
			File file = new File(library, name);
			file.getParentFile().mkdirs();
			Files.write(file.toPath(), "void main() {}\n".getBytes(
					StandardCharsets.UTF_8));
			file.setLastModified(time += 60_000L);
		}
		for (String key : new String[]{Preferences.DEFAULT_NEW_SHADER,
				Preferences.WALLPAPER_SHADER,
				Preferences.SCREENSAVER_SHADER}) {
			Object choice = ReflectionHelpers.callStaticMethod(
					LibraryChoice.class, "read",
					ClassParameter.from(Context.class, context),
					ClassParameter.from(Projects.class,
							new Projects(context)),
					ClassParameter.from(String.class, key),
					ClassParameter.from(long.class, 0L),
					ClassParameter.from(List.class, List.of()));
			List<String> names = new ArrayList<>();
			for (DataRecords.ShaderInfo row : ReflectionHelpers
					.<List<DataRecords.ShaderInfo>>getField(choice,
							"rows")) {
				names.add(row.name());
			}
			names.remove(context.getString(R.string.no_shader_selected));
			names.remove(context.getString(R.string.same_as_wallpaper));
			assertEquals(List.of("Aurora 2.frag", "Aurora 10.frag",
					"Moss.frag", "zebra.frag"), names);
		}
	}
}
