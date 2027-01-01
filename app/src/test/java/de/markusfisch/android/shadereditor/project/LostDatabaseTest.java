package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.graphics.Bitmap;
import android.net.Uri;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.managers.LibraryStart;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.database.DataSource;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.fragment.LibraryBackup;

// A backup that brought the library and its note but not the database,
// which was too large for it: the rows of the new one have the old ids.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LostDatabaseTest {
	private static final String MAIN = "void main() {}\n";

	private final Context context = RuntimeEnvironment.getApplication();
	private final Projects projects = new Projects(context);
	private final File folder = projects.library().folder();
	private DataSource database;

	@Before
	public void usedForAWhile() {
		ShaderEditorApp.preferences.setFirstStepsRow(0);
		open();
		start(0);
		texture("old");
		database.shader.insertShader(MAIN, "Old", null, 1f);
		start(2);
		assertEquals(new TreeSet<>(Set.of("First steps.frag", "Old.frag")),
				shaders());
		assertEquals(Set.of("old.png"), textures());
	}

	@Test
	public void aTextureOfTheNewDatabaseBecomesAFile() throws Exception {
		lose();
		start(0);
		long id = texture("fresh");
		assertEquals(1, leftBehind());
		start(0);
		assertEquals(new TreeSet<>(Set.of("old.png", "fresh.png")),
				textures());
		assertEquals("textures/fresh.png", projects.library().note()
				.texture(id).toString());
		assertEquals(0, leftBehind());
	}

	// A file renamed since is not the copy of the new database's texture.
	@Test
	public void theTexturesPageShowsATextureOfTheNewDatabase() {
		lose();
		start(0);
		texture("fresh");
		assertEquals(List.of("fresh"), AppTextures.uncopied(
				database.texture.getTextures(null).stream().filter(
						texture -> texture.name().equals("fresh")).toList(),
				List.of(ProjectPath.of("textures/old.png")),
				projects.library().files(), projects.library().note(),
				database.texture::getTextureData).stream().map(
				texture -> texture.name()).toList());
	}

	@Test
	public void anImportedShaderBecomesAFile() {
		File backup = new File(context.getFilesDir(), "import.db");
		database.shader.insertShader("void main() { /* 2 */ }\n", "Second",
				null, 1f);
		// Made in the same second, the new one's guide counts as this one.
		database.shader.removeShader(1);
		Database.getInstance(context).createSnapshot(backup);
		lose();
		// The preferences came back too and name a row of the old one.
		ProjectPath template = ProjectPath.of("Old.frag");
		assertEquals(template, projects.library().settings().template());
		start(2);
		assertNull(Database.getInstance(context).importDatabase("import.db",
				Uri.EMPTY));
		start(2);
		// The old one is there twice, as nothing says it is the same.
		assertEquals(new TreeSet<>(Set.of("First steps.frag", "Old.frag",
				"Old 2.frag", "Second.frag")), shaders());
		assertEquals(template, projects.library().settings().template());
	}

	// The database of an older build has no number, and its note no line
	// for it; a transfer to another phone takes both as they are.
	@Test
	public void aDatabaseAndNoteOfAnOlderBuildMoveNothingAgain()
			throws Exception {
		File note = new File(context.getFilesDir(), "library/moved");
		List<String> lines = new ArrayList<>(Files.readAllLines(
				note.toPath()));
		assertTrue(lines.remove("database\t" + database.id() + "\t-"));
		Files.write(note.toPath(), lines);
		SQLiteDatabase db = helper().getWritableDatabase();
		db.execSQL("PRAGMA application_id = 0");
		helper().close();
		assertTrue(new File(folder, "Old.frag").delete());
		assertTrue(new File(folder, "textures/old.png").delete());
		open();
		start(2);
		assertEquals(Set.of("First steps.frag"), shaders());
		assertEquals(Set.of(), textures());
		assertEquals(lines, Files.readAllLines(note.toPath()));
		// And when that one is lost.
		lose();
		texture("fresh");
		start(2);
		assertEquals(Set.of("fresh.png"), textures());
	}

	@Test
	public void anImportLeavesTheDatabaseTheSame() {
		long id = database.id();
		assertTrue(id != 0);
		Database.getInstance(context).createSnapshot(new File(
				context.getFilesDir(), "import.db"));
		assertNull(Database.getInstance(context).importDatabase("import.db",
				Uri.EMPTY));
		assertEquals(id, database.id());
		assertTrue(start(2).moved().isEmpty());
	}

	private SQLiteOpenHelper helper() {
		return ReflectionHelpers.getField(Database.getInstance(context),
				"dbHelper");
	}

	private void open() {
		ReflectionHelpers.setStaticField(Database.class, "instance", null);
		database = Database.getInstance(context).getDataSource();
	}

	private void lose() {
		helper().close();
		assertTrue(SQLiteDatabase.deleteDatabase(context.getDatabasePath(
				"shaders.db")));
		open();
	}

	// As LibraryStart does; template: what the preferences name.
	private LibraryMove.Result start(long template) {
		FirstSteps.install(context, projects, database);
		LibraryMove.Result[] moved = {null};
		LibraryStart.moveLibrary(projects, database, Set.of(), "Untitled",
				new LibraryMove.Chosen(template, 0), null,
				done -> moved[0] = done);
		Screens.until("the move", () -> moved[0] != null);
		assertNull(moved[0].problem());
		assertEquals(List.of(), moved[0].failed());
		return moved[0];
	}

	private long texture(String name) {
		Bitmap bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888);
		bitmap.eraseColor(0xff000000 | name.hashCode());
		return database.texture.insertTexture(name, bitmap);
	}

	// What an export says is still only in the database.
	private int leftBehind() throws ClassNotFoundException {
		Class<?> output = Class.forName(LibraryBackup.class.getName() +
				"$Output");
		Object[] told = {null};
		ReflectionHelpers.callStaticMethod(LibraryBackup.class,
				"exportLibrary", from(Projects.class, projects),
				from(DataSource.class, database), from(String.class, "1"),
				from(output, Proxy.newProxyInstance(output.getClassLoader(),
						new Class<?>[]{output}, (proxy, method, args) ->
								new ByteArrayOutputStream())),
				from(FileTexts.Callback.class,
						(FileTexts.Callback<Object>) done -> told[0] = done));
		Screens.until("the export", () -> told[0] != null);
		return ReflectionHelpers.<Integer>callInstanceMethod(told[0],
				"unmoved");
	}

	private Set<String> shaders() {
		return new TreeSet<>(Arrays.asList(folder.list((in, name) ->
				name.endsWith(".frag"))));
	}

	private Set<String> textures() {
		return new TreeSet<>(Arrays.asList(new File(folder, "textures")
				.list()));
	}
}
