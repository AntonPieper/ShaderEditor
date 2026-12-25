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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.stream.Stream;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// Why unsaved text is not saved is said in the reader's language, whoever
// found it out: the file's record, its texts or its journal.
@RunWith(RobolectricTestRunner.class)
public class UnsavedRefusalTest {
	private static final String NOT_SAVED =
			"Pond/main.frag wurde nicht gespeichert: ";

	@Rule
	public final StateWorld world = new StateWorld();

	private String told;

	@Test
	public void aConflictFoundBeforeIsSaidInGerman() throws IOException {
		ProjectFile file = start("Pond/main.frag");
		type(file, "// x\n");
		world.write("Pond/main.frag", new byte[]{
				(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 0});
		// The first save finds it out.
		save(file);

		assertEquals(NOT_SAVED + "die Datei ist kein Text mehr", save(file));
	}

	@Test
	public void aTextNoFileHoldsIsSaidInGerman() throws IOException {
		ProjectFile file = start("Pond/main.frag");
		type(file, "\0");

		assertEquals(NOT_SAVED + "in Zeile 1 steht an Stelle 1 ein Zeichen, " +
				"das eine Datei nicht speichern kann", save(file));
	}

	@Test
	public void aDamagedJournalIsSaidInGerman() throws IOException {
		ProjectFile file = start("Sea/main.frag");
		type(file, "// x\n");
		file.getProject().flush(() -> {
		});
		world.work();
		// Beside the journal just written, one of the other file.
		File written;
		try (Stream<java.nio.file.Path> all = Files.walk(RuntimeEnvironment
				.getApplication().getFilesDir().getParentFile().toPath())) {
			written = all.filter(path -> path.toString().endsWith(".journal"))
					.findFirst().orElseThrow(AssertionError::new).toFile();
		}
		String digest = ProjectFiles.revision("Pond/main.frag"
				.getBytes(StandardCharsets.UTF_8));
		Files.write(new File(written.getParentFile(), digest.substring(
						digest.indexOf(':') + 1) + ".journal").toPath(),
				"torn".getBytes(StandardCharsets.UTF_8));
		world.open("Pond/main.frag");

		assertEquals(NOT_SAVED + "der ungespeicherte Text von " +
				"Pond/main.frag lässt sich nicht wiederherstellen: der Kopf " +
				"der Sicherungskopie ist beschädigt", save(world.file()));
	}

	private ProjectFile start(String path) {
		RuntimeEnvironment.setQualifiers("+de");
		world.start(path);
		return world.file();
	}

	private void type(ProjectFile file, String text) {
		ProjectPath path = file.getPath();
		until("its text", () -> file.getProject().document(path) != null);
		Document document = file.getProject().document(path);
		document.replace(0, 0, Text.of(text));
	}

	// What the screen says of a save.
	private String save(ProjectFile file) {
		ReflectionHelpers.setField(file, "listener", Proxy.newProxyInstance(
				getClass().getClassLoader(),
				new Class<?>[]{ProjectFile.Listener.class},
				(proxy, method, args) -> {
					if (method.getName().equals("onFailed")) {
						told = (String) args[0];
					}
					return null;
				}));
		told = null;
		file.save(true);
		until("the answer", () -> told != null);
		return told;
	}
}
