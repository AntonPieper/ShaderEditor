package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.widget.SaidWords;

import android.app.Application;
import android.net.Uri;

// What was told in English in every language, from the failure itself.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "de")
public class EnglishLeftTest {
	private static final Uri TREE = Uri.parse("content://loading/tree/root");

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	@Test
	public void aBuildOfTextThatIsNotOpenIsSaidInGerman() throws IOException {
		ProjectOnDisk disk = new ProjectOnDisk(folder.newFolder(),
				"main.frag", "void main() {}\n");
		OpenProject.Build[] built = {null};
		disk.project.prepare(BuiltinNames.ALL,
				Map.of(ProjectPath.of("other.frag"),
						Text.of("")),
				false, build -> built[0] = build);
		disk.settle();
		assertEquals("nicht im Editor geöffnet",
				words(built[0].nothingRuns().get(0).words()));
	}

	@Test
	public void whyNoLibraryIsAddedIsSaidInGerman() throws IOException {
		File project = folder.newFolder();
		Files.write(new File(project, "main.frag").toPath(), new byte[0]);
		Files.write(new File(project, "notes.md").toPath(), new byte[0]);
		File libraries = folder.newFolder();
		File noise = new File(libraries, "noise");
		noise.mkdir();
		Files.write(new File(noise, "noise.glsl").toPath(), new byte[0]);
		LibraryAdding.Source source = LibraryAdding.Source.bundled(
				new DirectoryProjectFiles(libraries), "noise");

		assertEquals("Diese Datei gehört zu keinem Projekt: Eine main.frag " +
				"oder shader-project.json macht ihren Ordner zu einem",
				words(assertThrows(LibraryAdding.Refused.class, () ->
						LibraryAdding.add(DirectoryProjectFiles.own(project),
								ProjectPath.of("main.frag"), path -> null,
								source, List.of("noise.glsl"))).said()));
		assertEquals("notes.md ist kein Shader", words(assertThrows(
				LibraryAdding.Refused.class, () -> LibraryAdding.add(
						new DirectoryProjectFiles(project),
						ProjectPath.of("notes.md"), path -> null, source,
						List.of("noise.glsl"))).said()));
	}

	@Test
	public void whatTheStorageCannotDoIsSaidInGerman() {
		Robolectric.buildContentProvider(
				ContentDocumentResolverTest.Loading.class).create("loading");
		ContentDocumentResolver resolver = ContentDocumentResolver.forTree(
				RuntimeEnvironment.getApplication().getContentResolver(),
				TREE);
		assertEquals("Lese- oder Schreibfehler: der Ordner wird noch geladen, versuche es " +
				"noch einmal", words(assertThrows(IOException.class,
				() -> resolver.children("root")), Said.Kind.LOST_FOLDER));
	}

	@Test
	@Config(sdk = 23)
	public void aMoveOnAndroid6IsSaidInGerman() {
		ContentDocumentResolver resolver = ContentDocumentResolver.forTree(
				RuntimeEnvironment.getApplication().getContentResolver(),
				TREE);
		assertEquals("Lese- oder Schreibfehler: zum Verschieben braucht es Android 7",
				words(assertThrows(IOException.class,
						() -> resolver.move("a", "root", "b")),
						Said.Kind.LOST_FOLDER));
	}

	@Test
	public void aFullPhoneUnderAnUpdateIsSaidInGerman() throws IOException {
		FaultyDisk full = new FaultyDisk();
		full.full = true;
		WaitingUpdates updates = new WaitingUpdates(folder.newFolder(), full);
		IOException e = assertThrows(IOException.class, () -> updates.write(
				ProjectPath.of("a/lib/b"), "c", new byte[1]));
		assertEquals("der Speicher der App lässt sich nicht beschreiben",
				words(StoreProblem.said(e)));
	}

	private static String words(IOException e, Said.Kind lost) {
		return words(SafProjectFiles.said(e, Said.of(lost)));
	}

	private static String words(Said said) {
		return SaidWords.of(RuntimeEnvironment.getApplication(), said);
	}
}
