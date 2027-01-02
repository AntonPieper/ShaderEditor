package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.ConfigurationInfo;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.viewpager2.widget.ViewPager2;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Tap;
import de.markusfisch.android.shadereditor.project.AppTextures;
import de.markusfisch.android.shadereditor.project.ExamplesTest;
import de.markusfisch.android.shadereditor.project.LibraryMove;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyProject;
import de.markusfisch.android.shadereditor.widget.SaidWords;

// Add to shader with a picture of the app, from the screen to the page and
// back as Android hands the result over: the copy, and the line that reads it.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "en-rUS-w360dp-h1000dp")
public class AddTextureTest extends DrawerOnScreen {
	private static final String SHADER = "void main() {\n}\n";
	private static final String DECLARED = "uniform sampler2D tex;\n" + SHADER;
	private static final String AUTHORITY = "de.markusfisch.test.documents";

	@Test
	public void aShaderOfTheLibrarysRoot() throws Exception {
		open("Meins.frag", SHADER);
		add(2, "noise");
		assertReads("textures/noise.png");
		assertTrue(new File(library, "textures/noise.png").isFile());
		editor().undo();
		work();
		assertEquals(SHADER, text());
	}

	@Test
	public void aShaderInAFolder() throws Exception {
		open("Art/Meins.frag", SHADER);
		add(2, "noise");
		assertReads("../textures/noise.png");
		assertTrue(new File(library, "textures/noise.png").isFile());
	}

	@Test
	public void aProjectWithAManifest() throws Exception {
		start();
		file("Sun/shader-project.json", "{}\n", 0);
		show("Sun/main.frag", SHADER);
		add(2, "noise");
		assertReads("../textures/noise.png");
		assertTrue(new File(library, "textures/noise.png").isFile());
	}

	// Too large for a picture in the list, so its first bytes are asked.
	@Test
	public void aLargeFileOfWholeNumbersIsDeclaredSo() throws Exception {
		start();
		byte[] some = de.markusfisch.android.shadereditor.opengl.ExrFileTest
				.library().get("zip-uint-R");
		File file = new File(library, "ids.exr");
		java.nio.file.Files.write(file.toPath(),
				java.util.Arrays.copyOf(some, (16 << 20) + 1));
		show("Meins.frag", SHADER);
		add(2, "ids.exr");
		assertReads("ids.exr");
		assertTrue(text(), text().contains("uniform highp usampler2D ids;"));
	}

	// Nor does it need more to say its size, which its file is not read for.
	@Test
	public void aLargeFileSaysItsSizeWithoutAPicture() throws Exception {
		start();
		File file = new File(library, "ids.exr");
		Files.write(file.toPath(), java.util.Arrays.copyOf(
				de.markusfisch.android.shadereditor.opengl.ExrFileTest
						.library().get("zip-uint-R"), 400));
		try (var all = new java.io.RandomAccessFile(file, "rw")) {
			all.setLength((16 << 20) + 1);
		}
		show("Meins.frag", SHADER);
		ActivityController<AddUniformActivity> page = page(request(), 2);
		Screens.until("its size", () -> {
			ListView list = list(page.get().findViewById(
					android.R.id.content));
			return list != null && rows(list).contains("21 x 37");
		});
	}

	@Test
	public void textNotYetSaved() throws Exception {
		open("Meins.frag", SHADER);
		open().getProject().document(open().getPath())
				.replace(0, 0, de.markusfisch.android.shadereditor.editor
						.Text.of("// new\n"));
		add(2, "noise");
		assertReads("textures/noise.png");
		assertTrue(text(), text().contains("// new\n"));
	}

	@Test
	public void aCubeMap() throws Exception {
		start();
		Database.getInstance(RuntimeEnvironment.getApplication())
				.getDataSource().texture.insertTexture("sky",
						Bitmap.createBitmap(16, 24, Bitmap.Config.ARGB_8888));
		show("Meins.frag", SHADER);
		add(3, "sky");
		assertReads("textures/sky.png");
		assertTrue(text(), text().contains("uniform samplerCube sky;"));
		assertTrue(new File(library, "textures/sky.png").isFile());
	}

	// The copy of a cube map is a strip of six faces, no 2D texture.
	@Test
	public void aCopiedCubeMapIsNotOfferedAsATexture() throws Exception {
		start();
		Database.getInstance(RuntimeEnvironment.getApplication())
				.getDataSource().texture.insertTexture("sky",
						Bitmap.createBitmap(16, 24, Bitmap.Config.ARGB_8888));
		show("Meins.frag", SHADER);
		add(3, "sky");
		assertTrue(new File(library, "textures/sky.png").isFile());
		show("Other.frag", SHADER);
		ActivityController<AddUniformActivity> page = page(request(), 2);
		ListView[] list = {null};
		// The files are listed once the page has walked the folder.
		Screens.until("the textures", () -> {
			list[0] = list(page.get().findViewById(android.R.id.content));
			return list[0] != null && rows(list[0]).contains("noise");
		});
		assertFalse(rows(list[0]), rows(list[0]).contains("sky.png"));
	}

	// One made in the app and used is a file the move has nothing to do
	// with any more.
	@Test
	public void aTextureUsedThenRenamedDoesNotComeBack() throws Exception {
		start();
		var database = Database.getInstance(
				RuntimeEnvironment.getApplication()).getDataSource();
		database.texture.insertTexture("sky",
				Bitmap.createBitmap(16, 24, Bitmap.Config.ARGB_8888));
		show("Meins.frag", SHADER);
		add(3, "sky");
		assertReads("textures/sky.png");
		boolean[] done = {false};
		open().getProject().rename(ProjectPath.of("textures/sky.png"),
				ProjectPath.of("textures/dusk.png"), renamed -> done[0] = true);
		Screens.until("the rename", () -> done[0]);
		done[0] = false;
		LibraryStart.moveLibrary(new Projects(screen), database,
				java.util.Set.of(), "Untitled",
				new LibraryMove.Chosen(0, 0), null, result -> done[0] = true);
		Screens.until("the move", () -> done[0]);
		assertEquals(List.of("dusk.png"), List.of(
				new File(library, "textures").list()));
	}

	// Its row says why, and a tap has no shader to open.
	@Test
	public void aTextureThatWasNotMovedIsListedWithItsReason()
			throws Exception {
		open("Meins.frag", SHADER);
		drawer.setNotMoved(List.of(new LibraryMove.Failed(-5, "grain",
				Said.of(Said.Kind.IS_GONE))));
		openDrawer();
		browser.go(Level.root(new Projects(screen).libraryKey()));
		work();
		Row row = null;
		for (Listing.Section section : browser.listing().sections()) {
			for (Row each : section.rows()) {
				row = each.name().equals("grain") ? each : row;
			}
		}
		assertTrue(names().toString(), row != null);
		assertEquals(Row.Kind.OTHER, row.kind());
		assertEquals(SaidWords.of(screen, Said.of(Said.Kind.IS_GONE)),
				row.detail());
		assertEquals(Tap.SAY_WHY, Tap.of(row.kind(), false));
		assertTrue(LibraryRoot.shader(row.key()) < 0);
	}

	// What the move wrote is the file in the library, painted over or not,
	// and no row of the app's beside it.
	@Test
	public void aTextureTheMoveWroteIsListedOnce() throws Exception {
		start();
		assertFalse("a new install has none of the app's own",
				new File(library, "textures").exists());
		var database = Database.getInstance(
				RuntimeEnvironment.getApplication()).getDataSource();
		database.texture.insertTexture("grain",
				Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888));
		boolean[] moved = {false};
		LibraryStart.moveLibrary(new Projects(screen), database,
				java.util.Set.of(), "Untitled",
				new LibraryMove.Chosen(0, 0), null, result -> {
					assertEquals(List.of(), result.failed());
					moved[0] = true;
				});
		Screens.until("the move", () -> moved[0]);
		assertEquals(List.of("grain.png"), List.of(
				new File(library, "textures").list()));
		Files.write(new File(library, "textures/grain.png").toPath(),
				header(8, 8));
		show("Meins.frag", SHADER);
		ActivityController<AddUniformActivity> page = page(request(), 2);
		ListView[] list = {null};
		Screens.until("the textures", () -> {
			list[0] = list(page.get().findViewById(android.R.id.content));
			return list[0] != null && rows(list[0]).contains("noise");
		});
		assertEquals(rows(list[0]), 2, rows(list[0]).split("grain").length);
	}

	private static String rows(ListView list) {
		StringBuilder rows = new StringBuilder();
		for (int i = 0; i < list.getAdapter().getCount(); ++i) {
			rows.append(said(list.getAdapter().getView(i, null, list)));
		}
		return rows.toString();
	}

	// The button of "Nothing supplies tex": the declaration stays.
	@Test
	public void theMessagesButtonSuppliesTheDeclaredSampler()
			throws Exception {
		open("Meins.frag", DECLARED);
		ReflectionHelpers.<ProjectLinks>getField(library(), "links")
				.attachInput("tex", false);
		add(0, "noise", request(false));
		assertEquals("#pragma se input \"textures/noise.png\"\n" + DECLARED,
				text().replaceAll("(\\.png\")[^\n]*", "$1"));
		assertTrue(new File(library, "textures/noise.png").isFile());
		editor().undo();
		work();
		assertEquals(DECLARED, text());
	}

	private static final String TAB = ShaderToyProject.tab(
			"void mainImage(out vec4 c, in vec2 p) {\n" +
					"\tc = texture(iChannel0, p);\n}\n", false, null).text();

	// From the page Sound of the channel to the files, and back.
	@Test
	public void aChannelHearsByOneTap() throws Exception {
		var gles = new ConfigurationInfo();
		gles.reqGlEsVersion = 0x30000;
		Shadows.shadowOf(RuntimeEnvironment.getApplication()
				.getSystemService(ActivityManager.class))
				.setDeviceConfigurationInfo(gles);
		start();
		file("Sun/shader-project.json", "{}\n", 0);
		show("Sun/main.frag", TAB);
		ReflectionHelpers.<ProjectLinks>getField(library(), "links")
				.attachInput("iChannel0", false);
		add(2, "Playback", request(false));
		String heard = TAB.replace("uniform sampler2D iChannel0;",
				"#pragma se input \"playback.frag\" output=sound " +
						"filter=linear\nuniform sampler2D iChannel0;");
		Screens.until("the line", () -> text().equals(heard));
		File playback = new File(library, "Sun/playback.frag");
		assertTrue(playback.isFile());
		assertTrue(new File(library, "Sun/lib/spectrum/fft-playback.frag")
				.isFile());
		work();
		editor().undo();
		Screens.until("the undo", () -> text().equals(TAB) &&
				!playback.exists() &&
				!new File(library, "Sun/lib").exists());
	}

	// An example cannot be changed: the write says why, nothing is left.
	@Test
	public void anExampleRefusesAndSaysSo() throws Exception {
		start();
		ProjectPath example = ExamplesTest.shaders().get(0);
		String key = ReflectionHelpers.getField(drawer, "examplesKey");
		openFile(key, example);
		String before = text();
		Database.getInstance(RuntimeEnvironment.getApplication())
				.getDataSource().texture.insertTexture("photo",
						Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888));
		ActivityController<AddUniformActivity> page = page(request(), 0);
		page.get().answer(new Intent().putExtra(AddUniformActivity.STATEMENT,
				"uniform sampler2D photo;"));
		page.get().finish();
		answer(page);
		work();
		Screens.until("why", () -> said().contains("photo cannot be created"));
		assertEquals(before, text());
	}

	// The screen is made again while the copy is being written: the line
	// still goes into the shader.
	@Test
	public void turnedWhileTheCopyIsMade() throws Exception {
		open("Meins.frag", SHADER);
		turnWhileCopying();
		assertReads("textures/noise.png");
	}

	// The same, and the copy fails: the new screen says why.
	@Test
	public void turnedWhileTheCopyFails() throws Exception {
		open("Meins.frag", SHADER);
		file("textures", "a file", 0);
		turnWhileCopying();
		Screens.until("why", () -> said().contains("cannot be created"));
		assertEquals(SHADER, text());
	}

	// Add to shader with noise, and the screen made again before the copy
	// is done.
	private void turnWhileCopying() {
		CountDownLatch copying = new CountDownLatch(1);
		ReflectionHelpers.<Executor>getStaticField(Projects.class, "QUEUE")
				.execute(() -> {
					try {
						copying.await();
					} catch (InterruptedException e) {
						throw new AssertionError(e);
					}
				});
		// The page's answer as it gives it: the page lists the folder's
		// files on the held queue, so it cannot be tapped here.
		ShadowActivity.IntentForResult asked = request();
		Shadows.shadowOf(screen).receiveResult(asked.intent,
				Activity.RESULT_OK, new Intent()
						.putExtra(AddUniformActivity.STATEMENT,
								"uniform sampler2D noise;")
						.putExtra(AddUniformActivity.PROJECT, asked.intent
								.getStringExtra(AddUniformActivity.PROJECT))
						.putExtra(AddUniformActivity.FILE, asked.intent
								.getStringExtra(AddUniformActivity.FILE)));
		controller.recreate();
		copying.countDown();
		on(controller);
		Screens.until("Meins", () -> open() != null &&
				open().getPath().equals(ProjectPath.of("Meins.frag")));
		work();
	}

	// A copy is told by its name and the size of its strip, read from the
	// header alone.
	@Test
	public void aCubeMapsCopyIsToldByItsSize() throws Exception {
		start();
		var textures = Database.getInstance(
				RuntimeEnvironment.getApplication()).getDataSource().texture;
		textures.insertTexture("sky",
				Bitmap.createBitmap(16, 24, Bitmap.Config.ARGB_8888));
		ProjectPath copy = ProjectPath.of("textures/sky.png");
		ProjectPath other = ProjectPath.of("textures/sky 2.png");
		assertEquals(List.of(other), AppTextures.withoutCubes(textures,
				List.of(copy, other), path -> new ProjectFiles.Content(
						header(path.equals(copy) ? 48 : 24, 8), "r")));
	}

	private static byte[] header(int width, int height) {
		return ByteBuffer.allocate(24)
				.put(new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 26,
						'\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R'})
				.putInt(width).putInt(height).array();
	}

	// The answer comes while another file is shown: the line goes into the
	// file it was asked for.
	@Test
	public void anotherFileIsShownWhenTheAnswerComes() throws Exception {
		open("Meins.frag", SHADER);
		ShadowActivity.IntentForResult asked = request();
		show("Other.frag", "// other\n");
		add(2, "noise", asked);
		Screens.until("Meins", () -> open() != null &&
				open().getPath().equals(ProjectPath.of("Meins.frag")));
		work();
		assertReads("textures/noise.png");
		openFile(new Projects(screen).libraryKey(),
				ProjectPath.of("Other.frag"));
		assertEquals("// other\n", text());
	}

	@Test
	public void aShaderOfAPickedFolder() throws Exception {
		File folder = pick(SHADER);
		add(2, "noise");
		assertReads("textures/noise.png");
		assertTrue(new File(folder, "textures/noise.png").isFile());
	}

	// The drawer had the folder listed before there was a textures folder.
	@Test
	public void theDrawerListsTheCopy() throws Exception {
		open("Meins.frag", SHADER);
		openDrawer();
		browser.go(Level.root(new Projects(screen).libraryKey()));
		work();
		assertTrue(names().toString(), names().contains("Meins.frag"));
		assertFalse(names().toString(), names().contains("textures"));
		add(2, "noise");
		assertTrue(names().toString(), names().contains("textures"));
	}

	// A folder picked with the system, holding main.frag of text.
	private File pick(String text) throws Exception {
		start();
		File folder = new File(library.getParentFile(), "picked");
		assertTrue(folder.mkdirs());
		Files.write(new File(folder, "main.frag").toPath(),
				text.getBytes(StandardCharsets.UTF_8));
		ProviderInfo info = new ProviderInfo();
		info.authority = AUTHORITY;
		info.exported = true;
		info.grantUriPermissions = true;
		info.readPermission = android.Manifest.permission.MANAGE_DOCUMENTS;
		info.writePermission = android.Manifest.permission.MANAGE_DOCUMENTS;
		Folder.root = folder;
		Robolectric.buildContentProvider(Folder.class).create(info);
		String[] key = {null};
		new Projects(screen).openTree(DocumentsContract.buildTreeDocumentUri(
						AUTHORITY, "/"),
				Intent.FLAG_GRANT_READ_URI_PERMISSION |
						Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
				opened -> key[0] = opened.id());
		Screens.until("the folder", () -> key[0] != null);
		openFile(key[0], ProjectPath.of("main.frag"));
		return folder;
	}

	private void open(String path, String text) throws IOException {
		start();
		show(path, text);
	}

	private void show(String path, String text) throws IOException {
		file(path, text, 0);
		openFile(new Projects(screen).libraryKey(), ProjectPath.of(path));
	}

	private void openFile(String key, ProjectPath path) {
		drawer.openFile(key, path, null);
		Screens.until(path + " open", () -> open() != null &&
				open().getProject().id().equals(key) &&
				open().getPath().equals(path));
		work();
	}

	private Object library() {
		return ReflectionHelpers.getField(screen, "screen");
	}

	private ProjectFile open() {
		return ReflectionHelpers.<Object>getField(library(), "open")
				instanceof ProjectFile file ? file : null;
	}

	private EditorFragment editor() {
		return ReflectionHelpers.getField(library(), "editorFragment");
	}

	private String text() {
		return editor().getText();
	}

	private void assertReads(String path) {
		Screens.until("the line", () -> text().contains("#pragma se input"));
		assertTrue(text(), text().contains("#pragma se input \"" + path +
				"\""));
	}

	// Add to shader as the screen starts it.
	private ShadowActivity.IntentForResult request() {
		return request(true);
	}

	private ShadowActivity.IntentForResult request(boolean press) {
		if (press) {
			((ShaderScreen) library()).addUniform();
		}
		return Shadows.shadowOf(screen).getNextStartedActivityForResult();
	}

	private void add(int tab, String name) {
		add(tab, name, request());
	}

	// The row named name of the page at tab, tapped.
	private void add(int tab, String name,
			ShadowActivity.IntentForResult request) {
		ActivityController<AddUniformActivity> page = page(request, tab);
		ListView[] list = {null};
		int[] at = {-1};
		Screens.until("the textures", () -> {
			list[0] = list(page.get().findViewById(android.R.id.content));
			Adapter adapter = list[0] != null ? list[0].getAdapter() : null;
			for (int i = 0; adapter != null && i < adapter.getCount(); ++i) {
				if (said(adapter.getView(i, null, list[0])).contains(name)) {
					at[0] = i;
					return true;
				}
			}
			return false;
		});
		list[0].performItemClick(null, at[0], 0);
		// One of the folder is asked for its first bytes.
		Screens.until("the answer", () -> page.get().isFinishing());
		this.request = request;
		answer(page);
		work();
	}

	private ShadowActivity.IntentForResult request;

	private ActivityController<AddUniformActivity> page(
			ShadowActivity.IntentForResult request, int tab) {
		this.request = request;
		ActivityController<AddUniformActivity> page = screens.build(
				AddUniformActivity.class, request.intent).setup();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		ViewPager2 pager = page.get().findViewById(R.id.pager);
		pager.setCurrentItem(tab, false);
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		return page;
	}

	// The page's result, as the screen gets it.
	private void answer(ActivityController<AddUniformActivity> page) {
		ShadowActivity shadow = Shadows.shadowOf(page.get());
		assertTrue(page.get().isFinishing());
		Shadows.shadowOf(screen).receiveResult(request.intent,
				shadow.getResultCode(), shadow.getResultIntent());
	}

	// The list of the page in view.
	private static ListView list(View view) {
		if (view instanceof ListView list) {
			return list.getAdapter() != null && view.isShown() ? list : null;
		} else if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				ListView found = list(group.getChildAt(i));
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	private String said() {
		return said(screen.getWindow().getDecorView());
	}

	private static String said(View view) {
		StringBuilder said = new StringBuilder();
		if (view instanceof TextView text) {
			said.append(text.getText()).append('\n');
		} else if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				said.append(said(group.getChildAt(i)));
			}
		}
		return said.toString();
	}

	/**
	 * A picked folder: the files of a directory. Not a DocumentsProvider,
	 * which Robolectric cannot query.
	 */
	public static final class Folder extends ContentProvider {
		static File root;

		@Override
		public boolean onCreate() {
			return true;
		}

		@Override
		public Cursor query(Uri uri, String[] projection, String selection,
				String[] arguments, String order) {
			MatrixCursor cursor = new MatrixCursor(projection);
			String id = DocumentsContract.getDocumentId(uri);
			if (!"children".equals(uri.getLastPathSegment())) {
				addRow(cursor, id);
				return cursor;
			}
			String[] names = file(id).list();
			for (String name : names != null ? names : new String[0]) {
				addRow(cursor, child(id, name));
			}
			return cursor;
		}

		// DocumentsContract.createDocument.
		@Override
		public Bundle call(String method, String argument, Bundle extras) {
			if (!"android:createDocument".equals(method)) {
				return null;
			}
			Uri parent = extras.getParcelable("uri");
			String id = child(DocumentsContract.getDocumentId(parent),
					extras.getString(Document.COLUMN_DISPLAY_NAME));
			try {
				assertTrue(Document.MIME_TYPE_DIR.equals(
						extras.getString(Document.COLUMN_MIME_TYPE))
						? file(id).mkdir() : file(id).createNewFile());
			} catch (IOException e) {
				throw new AssertionError(e);
			}
			Bundle made = new Bundle();
			made.putParcelable("uri", DocumentsContract
					.buildDocumentUriUsingTree(parent, id));
			return made;
		}

		@Override
		public ParcelFileDescriptor openFile(Uri uri, String mode)
				throws FileNotFoundException {
			return ParcelFileDescriptor.open(
					file(DocumentsContract.getDocumentId(uri)),
					ParcelFileDescriptor.parseMode(mode));
		}

		@Override
		public String getType(Uri uri) {
			return null;
		}

		@Override
		public Uri insert(Uri uri, ContentValues values) {
			return null;
		}

		@Override
		public int delete(Uri uri, String selection, String[] arguments) {
			return 0;
		}

		@Override
		public int update(Uri uri, ContentValues values, String selection,
				String[] arguments) {
			return 0;
		}

		private static File file(String id) {
			return new File(root, id);
		}

		private static String child(String parent, String name) {
			return parent.equals("/") ? "/" + name : parent + "/" + name;
		}

		private static void addRow(MatrixCursor cursor, String id) {
			File file = file(id);
			if (!file.exists()) {
				return;
			}
			MatrixCursor.RowBuilder row = cursor.newRow();
			row.add(Document.COLUMN_DOCUMENT_ID, id);
			row.add(Document.COLUMN_DISPLAY_NAME,
					id.equals("/") ? "picked" : file.getName());
			row.add(Document.COLUMN_MIME_TYPE, file.isDirectory()
					? Document.MIME_TYPE_DIR : "application/octet-stream");
			row.add(Document.COLUMN_SIZE, file.length());
			row.add(Document.COLUMN_LAST_MODIFIED, file.lastModified());
			row.add(Document.COLUMN_FLAGS, Document.FLAG_SUPPORTS_WRITE |
					Document.FLAG_DIR_SUPPORTS_CREATE);
		}
	}
}
