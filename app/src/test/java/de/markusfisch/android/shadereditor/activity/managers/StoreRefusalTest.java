package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.ProjectPath;


// Why a change to a file was refused is said in the reader's language.
@RunWith(RobolectricTestRunner.class)
public class StoreRefusalTest {
	@Rule
	public final StateWorld world = new StateWorld();

	@Test
	public void aRefusedSaveIsSaidInGerman() throws IOException {
		RuntimeEnvironment.setQualifiers("+de");
		world.start("Pond/main.frag");
		ProjectFile file = world.file();
		String[] told = new String[1];
		ReflectionHelpers.setField(file, "listener", Proxy.newProxyInstance(
				getClass().getClassLoader(),
				new Class<?>[]{ProjectFile.Listener.class},
				(proxy, method, args) -> {
					if (method.getName().equals("onFailed")) {
						told[0] = (String) args[0];
					}
					return null;
				}));
		ProjectPath main = file.getPath();
		until("its text", () -> file.getProject().document(main) != null);
		file.getProject().document(main).replace(0, 0, Text.of("// x\n"));
		File stored = new File(world.library, "Pond/main.frag");
		Files.delete(stored.toPath());
		Files.createSymbolicLink(stored.toPath(),
				new File(world.library, "Sea/main.frag").toPath());
		file.save(true);
		until("the answer", () -> told[0] != null);
		assertEquals("Pond/main.frag wurde nicht gespeichert: " +
				"main.frag ist eine Verknüpfung", told[0]);
	}
}
