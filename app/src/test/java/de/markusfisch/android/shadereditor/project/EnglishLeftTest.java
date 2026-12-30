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
		assertEquals("der Ordner wird noch geladen, versuche es " +
				"noch einmal", words(assertThrows(IOException.class,
				() -> resolver.children("root")), Said.Kind.LOST_FOLDER));
	}

	@Test
	@Config(sdk = 23)
	public void aMoveOnAndroid6IsSaidInGerman() {
		ContentDocumentResolver resolver = ContentDocumentResolver.forTree(
				RuntimeEnvironment.getApplication().getContentResolver(),
				TREE);
		assertEquals("zum Verschieben braucht es Android 7",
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

	@Test
	public void whatTheManifestSaysWrongIsSaidInGerman() {
		assertManifest("Nicht unterstützte projectVersion 2, diese App liest " +
				"Version 1; aktualisiere die App; hat keine neuere App " +
				"das geschrieben, schreibe 1",
				"{\"projectVersion\": 2}");
		assertManifest("Ungültiges entry: Der Pfad ist absolut: /a.frag",
				"{\"entry\": \"/a.frag\"}");
		assertManifest("\"a/b\" ist nicht der Name eines Ordners in lib/; " +
				"nimm einen einfachen, nicht versteckten " +
				"Ordnernamen",
				"{\"libraries\": {\"a/b\": \"../b\"}}");
		assertManifest("Die Bibliothek \"A\" steht doppelt da; lösche einen " +
				"der beiden Einträge",
				"{\"libraries\": {\"a\": \"../a\", \"A\": \"../a\"}}");
		assertManifest("Der Schlüssel \"entry\" steht doppelt da; lösche " +
				"einen der beiden",
				"{\"entry\": \"a\", \"entry\": \"b\"}");
		assertManifest("Zu tief verschachtelt; entferne einige Klammern",
				"{\"libraries\": " + "[".repeat(40));
		assertManifest("Ein Steuerzeichen im Text; entferne es oder " +
				"schließe die Anführungszeichen", "{\"entry\": \"a\n\"}");
		assertManifest("Eine ungültige Escape-Folge im Text; schreibe \\\\ " +
				"für einen Backslash", "{\"entry\": \"a\\x\"}");
		assertManifest("',' oder ']' erwartet",
				"{\"libraries\": {\"a\": [1 2]}}");
		assertManifest("Die Datei endet zu früh; ergänze, was fehlt",
				"{\"entry\":");
	}

	// The braces alone are not enough between them.
	@Test
	public void whatGoesBetweenTheBracesOfLibrariesIsSaid() {
		assertManifest("\"libraries\" muss ein Objekt sein, gefunden: \"x\"; " +
				"schreibe Paare \"Name\": \"Quelle\" zwischen { und }",
				"{\"libraries\": \"x\"}");
	}

	@Test
	public void aManifestCutOffAnywhereBetweenItsPartsEndsTooEarly() {
		for (String cut : new String[]{"{", "{\"entry\"", "{\"entry\":",
				"{\"entry\": \"a\"", "{\"entry\": \"a\",\n",
				"{\"libraries\": [", "{\"libraries\": [1",
				"{\"projectVersion\": 1"}) {
			assertManifest("Die Datei endet zu früh; ergänze, was fehlt", cut);
		}
	}

	// As the Problems list and the dialog of a library show them.
	@Test
	public void theManifestOfAProjectIsSaidInGermanWhereItIsShown()
			throws IOException {
		File files = folder.newFolder();
		ProjectOnDisk disk = new ProjectOnDisk(files,
				"main.frag", "void main() {}\n",
				"shader-project.json", "{\"projectVersion\": 2}");
		File project = new File(files, "project");
		OpenProject.Build[] built = {null};
		disk.project.prepare(BuiltinNames.ALL, Map.of(), false,
				build -> built[0] = build);
		disk.settle();
		assertEquals("Nicht unterstützte projectVersion 2, diese App liest " +
				"Version 1; aktualisiere die App; hat keine neuere App " +
				"das geschrieben, schreibe 1",
				words(built[0].preparation().diagnostics().get(0).words()));
		assertEquals("shader-project.json, Zeile 1: Nicht unterstützte " +
				"projectVersion 2, diese App liest Version 1; aktualisiere " +
				"die App; hat keine neuere App das geschrieben, " +
				"schreibe 1",
				words(assertThrows(LibraryAdding.Refused.class, () ->
						LibraryAdding.add(new DirectoryProjectFiles(project),
								ProjectPath.of("main.frag"), path -> null,
								LibraryAdding.Source.bundled(
										new DirectoryProjectFiles(project),
										"noise"),
								List.of("noise.glsl"))).said()));
	}

	private static void assertManifest(String german, String text) {
		ProjectParseResult<ProjectManifest> read = ProjectManifest.parse(text);
		assertEquals(german, words((read.isSuccess()
				? read.value().problem() : read.diagnostic()).words()));
	}

	// A storage that answers with no document.
	@Test
	public void whatTheStorageDoesNotMakeIsSaidInGerman() {
		Robolectric.buildContentProvider(
				ContentDocumentResolverTest.Loading.class).create("loading");
		ContentDocumentResolver resolver = ContentDocumentResolver.forTree(
				RuntimeEnvironment.getApplication().getContentResolver(),
				TREE);
		assertEquals("der Speicher kann a.frag hier nicht erstellen",
				words(assertThrows(IOException.class,
						() -> resolver.create("root", "a.frag", false)),
						Said.Kind.LOST_FOLDER));
		assertEquals("der Speicher hat es nicht verschoben",
				words(assertThrows(IOException.class,
						() -> resolver.move("a", "root", "b")),
						Said.Kind.LOST_FOLDER));
	}

	// Android 6 gives no document where the storage failed; later ones
	// throw what it threw.
	@Test
	@Config(sdk = 23)
	public void aRenameTheStorageDoesNotMakeIsSaidInGerman() {
		Robolectric.buildContentProvider(
				ContentDocumentResolverTest.Loading.class).create("loading");
		ContentDocumentResolver resolver = ContentDocumentResolver.forTree(
				RuntimeEnvironment.getApplication().getContentResolver(),
				TREE);
		assertEquals("der Speicher hat es nicht in b.frag umbenannt",
				words(assertThrows(IOException.class,
						() -> resolver.rename("a", "b.frag")),
						Said.Kind.LOST_FOLDER));
	}

	private static String words(IOException e, Said.Kind lost) {
		return words(SafProjectFiles.said(e, Said.of(lost)));
	}

	private static String words(Said said) {
		return SaidWords.of(RuntimeEnvironment.getApplication(), said);
	}
}
