package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import android.app.Application;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.List;

import de.markusfisch.android.shadereditor.project.BuiltinNames;
import de.markusfisch.android.shadereditor.project.HostCompletion;
import de.markusfisch.android.shadereditor.project.ProjectOnDisk;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// The caret in the path of an include of a file the build has read, as
// where another line includes it too.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class IncludeBeingTypedTest {
	private static final ProjectPath MAIN = ProjectPath.of("main.frag");

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();
	private ExtraKeysManager.Reference shown;

	@Test
	public void anIncludeThatIsNotClosedHasNoLookUp()
			throws IOException, ReflectiveOperationException {
		ProjectOnDisk disk = new ProjectOnDisk(temp.getRoot(), "main.frag",
				"#include \"lib.glsl\"\nvoid main() {}\n",
				"lib.glsl", "float twice(float a) { return a + a; }\n");
		disk.build(MAIN);
		// As the editor reads what the file sees of the others.
		disk.project.scope(MAIN, BuiltinNames.ALL).read(() -> {
		});
		disk.settle();
		ProjectLinks links = new ProjectLinks(
				RuntimeEnvironment.getApplication(), null,
				(ProjectLinks.Host) Proxy.newProxyInstance(
						getClass().getClassLoader(),
						new Class<?>[]{ProjectLinks.Host.class},
						(proxy, method, args) -> {
							if (method.getName().equals("showReference")) {
								shown = (ExtraKeysManager.Reference) args[0];
							}
							return null;
						}));
		set(links, "project", disk.project);
		set(links, "file", MAIN);

		point(links, "#include \"lib.glsl\"");
		assertNotNull(shown.lookUp());
		point(links, "#include \"lib.glsl");
		assertNull(shown.lookUp());
		assertNotNull(shown.open());
		// Closed again, it has it again.
		point(links, "#include \"lib.glsl\"");
		assertNotNull(shown.lookUp());
	}

	private static void point(ProjectLinks links, String line) {
		links.point(HostCompletion.named(line, 12, MAIN, folder -> List.of(
				new HostCompletion.Entry("lib.glsl", false))), 0);
	}

	private static void set(Object of, String name, Object value)
			throws ReflectiveOperationException {
		Field field = of.getClass().getDeclaredField(name);
		field.setAccessible(true);
		field.set(of, value);
	}
}
