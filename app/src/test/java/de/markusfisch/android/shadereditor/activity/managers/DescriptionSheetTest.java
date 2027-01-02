package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.zip.ZipOutputStream;
import java.util.zip.ZipEntry;
import java.util.List;
import java.security.MessageDigest;
import java.io.ByteArrayOutputStream;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.community.CommunityShaders;
import de.markusfisch.android.shadereditor.community.Index;
import de.markusfisch.android.shadereditor.community.Shelf;
import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.MarkdownView;

// What the sheet of the bar says of the open file, and the sheet with all.
@RunWith(RobolectricTestRunner.class)
// Only natively drawn text has a width, so lines are counted on 35.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = {23, 35}, qualifiers = "w360dp-h800dp-xhdpi")
public class DescriptionSheetTest {
	private static final String CODE = "void main() {}\n";
	private static final String LONG = "/// " +
			"Drops run down the window past the lights. ".repeat(12) + "\n";

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;

	@Before
	public void start() throws IOException {
		File folder = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
		new File(folder, "Rain").mkdirs();
		write(folder, "none.frag", "// no doc comment\n" + CODE);
		write(folder, "word.frag", "/// Waves\n\n" + CODE);
		write(folder, "long.frag", "#version 100\n" + LONG + "///\n" +
				"/// more line\n".repeat(200) + "\n" + CODE);
		write(folder, "link.frag",
				"/// See [one word](word.frag).\n\n" + CODE);
		write(folder, "rtl.frag", "/// " + "\u05d2\u05dc\u05d9\u05dd "
				.repeat(60) + "\n\n" + CODE);
		write(folder, "Rain/main.frag", CODE);
		write(folder, "Rain/README.md", "# Rain\n\nA window at night.\n\n" +
				"By somebody.\n");
		// With it the app has the list of Community.
		Shadows.shadowOf(RuntimeEnvironment.getApplication())
				.grantPermissions(android.Manifest.permission.INTERNET);
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
	}

	@Test
	public void aFileThatSaysNothingHasNoLine() {
		openSheetOf("none.frag");
		assertEquals(View.GONE, about().getVisibility());
	}

	@Test
	public void oneWordStandsAloneAndOpensNothing() {
		openSheetOf("word.frag");
		assertEquals("Waves", shown());
		assertFalse(about().isClickable());
	}

	@Test
	@Config(sdk = 35)
	public void aLongOneIsCutToThreeLinesAndOpensAllOfIt() {
		openSheetOf("long.frag");
		assertTrue(shown(), shown().startsWith("Drops run down"));
		assertTrue(shown(), shown().endsWith("\u2026 " + more()));
		assertEquals(3, about().getLayout().getLineCount());
		about().performClick();
		settle();
		assertTrue(page().getAdapter().getItemCount() > 0);
		button().performClick();
		settle();
		assertFalse(sheet().isShowing());
		assertFalse("the page still covers the code", bar().isOpen());
		CodeView code = editor().findableCode();
		assertEquals(1, code.getDocument().text().lineOf(
				code.getDocument().selection().head()));
	}

	@Test
	@Config(sdk = 35)
	public void aRightToLeftOneIsCutToo() {
		openSheetOf("rtl.frag");
		assertTrue(about().getLayout().getLineCount() <= 3);
		assertTrue(shown(), shown().contains("\u2026"));
		assertEquals(android.text.Layout.DIR_RIGHT_TO_LEFT,
				about().getLayout().getParagraphDirection(0));
	}

	@Test
	public void theLineAndTheOpenSheetFollowTheFile() {
		openSheetOf("long.frag");
		about().performClick();
		settle();
		int rows = page().getAdapter().getItemCount();
		CodeView code = editor().findableCode();
		code.getDocument().replace(0, code.getDocument().text().length(),
				Text.of("/// Changed.\n\n" + CODE));
		settle();
		assertEquals("Changed.", shown());
		assertTrue(rows > 1);
		assertEquals(1, page().getAdapter().getItemCount());
		code.getDocument().replace(0, code.getDocument().text().length(),
				Text.of(CODE));
		settle();
		assertEquals(View.GONE, about().getVisibility());
		assertFalse(sheet().isShowing());
	}

	@Test
	public void aFolderWithoutACommentTellsItsReadmeAndOpensIt() {
		openSheetOf("Rain/main.frag");
		assertEquals("A window at night. " + more(), shown());
		about().performClick();
		settle();
		assertEquals("README.md", ((de.markusfisch.android.shadereditor
				.widget.FileNameView) sheet().findViewById(R.id.readme_name))
				.getName());
		assertEquals(3, page().getAdapter().getItemCount());
		button().performClick();
		settle();
		ProjectFileManager files = field(field(screen.get(), "screen"),
				"files");
		Screens.until("the README as text", () -> "Rain/README.md".equals(
				files.file().getPath().toString()));
		settle();
		assertFalse("the page still covers the text", bar().isOpen());
	}

	@Test
	public void aLinkInACommentOpensTheFile() {
		openSheetOf("link.frag");
		about().performClick();
		settle();
		// As a tap on the link does.
		MarkdownView.Files files = field(page(), "files");
		files.open("word.frag");
		settle();
		ProjectFileManager shown = field(field(screen.get(), "screen"),
				"files");
		Screens.until("the linked file", () -> "word.frag".equals(
				shown.file().getPath().toString()));
		settle();
		assertFalse(bar().isOpen());
	}

	@Test
	public void aCopySaysWhoseItWasAndLeadsThere() throws Exception {
		File folder = ReflectionHelpers.callInstanceMethod(new Projects(
				screen.get()).library(), "folder");
		write(folder, "Rain/ABOUT.txt", CommunityShaders.about("Coral",
				"ada/Coral", "MIT", "https://a.test/"));
		// A copy of a copy: the last one counts.
		write(folder, "Rain/ABOUT 2.txt", CommunityShaders.about("Low tide",
				"mira/Tide", "other", "https://a.test/"));
		openSheetOf("none.frag");
		TextView origin = screen.get().findViewById(R.id.sheet_origin);
		assertEquals(View.GONE, origin.getVisibility());
		openFile("Rain/main.frag");
		assertEquals(View.VISIBLE, origin.getVisibility());
		assertEquals("Copy of Low tide \u00b7 mira \u00b7 its own licence",
				plain(origin));
		origin.performClick();
		settle();
		assertFalse(bar().isOpen());
		OtherShaders others = field(field(field(screen.get(), "screen"),
				"drawer"), "others");
		CommunityHold hold = field(others, "hold");
		assertEquals("mira/Tide", field(hold.linked, "id"));
	}

	@Test
	public void theLineIsThereBeforeThePageOpens() {
		ProjectFileManager files = field(field(screen.get(), "screen"),
				"files");
		openFile(files.key(), "word.frag");
		assertEquals(View.VISIBLE, about().getVisibility());
		openFile(files.key(), "none.frag");
		assertEquals(View.GONE, about().getVisibility());
		// Typed with the page closed, once the typing rests.
		editor().findableCode().getDocument().replace(0, 0,
				Text.of("/// Typed.\n\n"));
		settle();
		assertEquals("Typed.", shown());
	}

	@Test
	public void theLineIsAButtonForKeysToo() {
		openSheetOf("Rain/main.frag");
		assertTrue(about().isFocusable());
		assertEquals(android.widget.Button.class.getName(),
				about().getAccessibilityClassName());
	}

	@Test
	public void noSheetComesAfterTheProcessEnded() {
		openSheetOf("long.frag");
		about().performClick();
		settle();
		Bundle state = new Bundle();
		screen.pause().stop().saveInstanceState(state).destroy();
		screen = screens.build(MainActivity.class).setup(state);
		Screens.awaitFirstFile(screen);
		settle();
		openSheetOf("word.frag");
		assertFalse(sheet() != null && sheet().isShowing());
	}

	@Test
	public void theSheetStaysOverATurn() {
		openSheetOf("long.frag");
		about().performClick();
		settle();
		BottomSheetDialog before = sheet();
		screen.recreate();
		settle();
		assertFalse(before.isShowing());
		assertTrue(sheet() != before && sheet().isShowing());
		assertTrue(page().getAdapter().getItemCount() > 0);
	}

	@Test
	@Config(qualifiers = "de-w360dp-h800dp-xhdpi")
	public void anExampleSaysItsLineInTheReadersLanguage() {
		NavigationDrawer drawer = field(field(screen.get(), "screen"),
				"drawer");
		Screens.until("the examples' key", () -> ReflectionHelpers.getField(
				drawer, "examplesKey") != null);
		openSheetOf(ReflectionHelpers.getField(drawer, "examplesKey"),
				"Patterns/Julia/main.frag");
		assertEquals("Beweg einen Finger; das Fraktal nimmt neue Formen an",
				shown());
		assertFalse(about().isClickable());
	}

	@Test
	public void aShaderOfCommunitySaysItsCommentElseTheSentenceOfItsList()
			throws Exception {
		Shelf shelf = new Projects(screen.get()).shelf();
		store(shelf, "index.json", "{\"version\":1}");
		store(shelf, "all.json", "{\"version\":1,\"fields\":[\"id\"," +
				"\"name\",\"author\",\"line\",\"zip\",\"bytes\"," +
				"\"sha256\",\"likes\",\"was\",\"entry\"],\"shaders\":[" +
				"[\"mira/Tide\",\"Low tide\",\"mira\",\"A slow sea.\"," +
				"\"zips/x.zip\",9,\"" + "0".repeat(64) + "\",1,[],\"Tide.frag\"]]}");
		Projects.Shown quiet = community("void main() {}\n");
		openSheetOf(quiet.id(), quiet.path().toString());
		Screens.until("the list read", () -> {
			settle();
			return about().getVisibility() == View.VISIBLE;
		});
		assertEquals("A slow sea.", shown());
		screen.get().getOnBackPressedDispatcher().onBackPressed();
		settle();
		Projects.Shown said = community("/// From its file.\n///\n" +
				"/// And more.\n\nvoid main() {}\n");
		openSheetOf(said.id(), said.path().toString());
		assertEquals("From its file. " + more(), shown());
		about().performClick();
		settle();
		assertEquals(2, page().getAdapter().getItemCount());
	}

	private Projects.Shown community(String code) throws Exception {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
			zip.putNextEntry(new ZipEntry("Tide.frag"));
			zip.write(code.getBytes(StandardCharsets.UTF_8));
		}
		StringBuilder sum = new StringBuilder();
		for (byte b : MessageDigest.getInstance("SHA-256")
				.digest(bytes.toByteArray())) {
			sum.append(String.format("%02x", b & 255));
		}
		Index.Shader shader = new Index.Shader("mira/Tide", "Low tide", "",
				"mira", "MIT", null, List.of(), null, null, new Index.Zip(
				"https://a.test/z.zip", bytes.size(), sum.toString()), 0, 0,
				null, "", "", "", "", List.of(), "Tide.frag", List.of());
		Projects.Shown[] shown = {null};
		new Projects(screen.get()).community(
				new Site.Fetched(shader, bytes.toByteArray()),
				(kept, failure) -> shown[0] = kept);
		Screens.until("the shader kept", () -> shown[0] != null);
		return shown[0];
	}

	private static void store(Shelf shelf, String file, String text)
			throws IOException {
		shelf.write(CommunityHold.HOME.resolve(file).toString(),
				text.getBytes(StandardCharsets.UTF_8), null);
	}

	private void openSheetOf(String name) {
		ProjectFileManager files = field(field(screen.get(), "screen"),
				"files");
		openSheetOf(files.key(), name);
	}

	private void openSheetOf(String key, String name) {
		openFile(key, name);
		screen.get().findViewById(R.id.bar_names).performClick();
		settle();
	}

	private ShaderSheet bar() {
		return field(field(screen.get(), "frame"), "sheet");
	}

	private void openFile(String name) {
		ProjectFileManager files = field(field(screen.get(), "screen"),
				"files");
		openFile(files.key(), name);
	}

	private void openFile(String key, String name) {
		ProjectFileManager files = field(field(screen.get(), "screen"),
				"files");
		ProjectPath path = ProjectPath.parse(name).value();
		files.open(key, path, false);
		Screens.until("the file opened", () -> key.equals(files.key()) &&
				path.equals(files.file().getPath()));
		settle();
	}

	// Until what is read and parsed elsewhere has arrived.
	private void settle() {
		for (int i = 0; i < 4; ++i) {
			Shadows.shadowOf(Looper.getMainLooper()).idleFor(
					Duration.ofSeconds(1));
			Screens.finish(ReflectionHelpers.<ExecutorService>getStaticField(
					Describing.class, "READING"));
			Screens.finish(ReflectionHelpers.<ExecutorService>getStaticField(
					de.markusfisch.android.shadereditor.widget.MarkdownView
							.class, "PARSING"));
		}
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	private TextView about() {
		return screen.get().findViewById(R.id.sheet_about);
	}

	private String shown() {
		assertEquals(View.VISIBLE, about().getVisibility());
		return plain(about());
	}

	// Without the marks that isolate a part.
	private static String plain(TextView view) {
		return view.getText().toString()
				.replaceAll("[\u200e\u200f\u202a-\u202e\u2066-\u2069]", "");
	}

	private String more() {
		return screen.get().getString(R.string.description_more);
	}

	private BottomSheetDialog sheet() {
		return (BottomSheetDialog) ShadowDialog.getLatestDialog();
	}

	private RecyclerView page() {
		return sheet().findViewById(R.id.readme_page);
	}

	private View button() {
		return sheet().findViewById(R.id.readme_open_as_text);
	}

	private EditorFragment editor() {
		return field(screen.get(), "editorFragment");
	}

	private static <T> T field(Object of, String name) {
		return ReflectionHelpers.getField(of, name);
	}

	private static void write(File folder, String name, String text)
			throws IOException {
		Files.write(new File(folder, name).toPath(),
				text.getBytes(StandardCharsets.UTF_8));
	}
}
