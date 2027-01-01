package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import android.content.ContentValues;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowBitmapFactory;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.database.DataSource;
import de.markusfisch.android.shadereditor.database.DatabaseContract.TextureColumns;
import de.markusfisch.android.shadereditor.project.legacy.LegacyShaderConverter;

// The textures of a real database, moved with no shader that reads them,
// are the pictures a shader that reads them would have got.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class DatabaseTexturesTest {
	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();
	private final Context context = RuntimeEnvironment.getApplication();
	private DataSource database;

	@Before
	public void newDatabase() {
		ReflectionHelpers.setStaticField(Database.class, "instance", null);
		database = Database.getInstance(context).getDataSource();
	}

	@Test
	public void eachIsThePictureAShaderWouldRead() throws Exception {
		texture("photo", 16, 16);
		texture("sky", 16, 24);
		// In no list of the app, as of an old version.
		texture("wide", 20, 7);
		Library library = new Library(temp.newFolder("user"),
				temp.newFolder("files"));
		assertEquals(List.of(), move(library).failed());

		File folder = new File(library.folder(), "textures");
		assertEquals(new TreeSet<>(Set.of("noise.png", "photo.png",
				"rgba_noise.png", "sky.png", "wide.png")), new TreeSet<>(
				Arrays.asList(folder.list())));
		for (String statement : new String[]{"sampler2D photo",
				"samplerCube sky", "sampler2D wide", "sampler2D noise"}) {
			DatabaseProjectFiles files = DatabaseProjectFiles.convert(
					database.texture, "uniform " + statement + ";\n",
					ProjectLimits.DEFAULT, Set.of());
			ProjectPath path = files.conversion().textures().get(0).path();
			assertArrayEquals(statement,
					((ProjectFiles.Content) files.read(path)).bytes(),
					Files.readAllBytes(new File(library.folder(),
							path.toString()).toPath()));
		}
	}

	// The app that has a database keeps twigl's form out: no row, no fix.
	@Test
	public void aShaderOfTheDatabaseIsNeverTwigls() {
		String tweet = "void main(){gl_FragColor=texture2D(b," +
				"gl_FragCoord.xy/r)*.9+t;}";
		DatabaseProjectFiles files = DatabaseProjectFiles.convert(
				database.texture, tweet, ProjectLimits.DEFAULT, Set.of());
		for (ProjectDiagnostic told : Preparation.prepare(files,
				LegacyShaderConverter.SHADER, ProjectLimits.DEFAULT,
				BuiltinNames.ALL).diagnostics()) {
			assertFalse(ProjectDiagnostic.TWIGL_FORMS.contains(told.message()));
		}
	}

	@Test
	public void aBrokenRowFailsAlone() throws Exception {
		// Else any bytes are an image to Robolectric's Android 6.
		ShadowBitmapFactory.setAllowInvalidImageData(false);
		long broken = texture("broken", 16, 24);
		long empty = texture("empty", 8, 8);
		texture("sky", 16, 24);
		SQLiteDatabase db = SQLiteDatabase.openDatabase(
				context.getDatabasePath("shaders.db").getPath(), null,
				SQLiteDatabase.OPEN_READWRITE);
		ContentValues values = new ContentValues();
		values.put(TextureColumns.MATRIX, new byte[]{1, 2, 3});
		db.update(TextureColumns.TABLE_NAME, values, "_id = " + broken, null);
		values.putNull(TextureColumns.MATRIX);
		db.update(TextureColumns.TABLE_NAME, values, "_id = " + empty, null);
		db.close();
		Library library = new Library(temp.newFolder("user"),
				temp.newFolder("files"));
		List<LibraryMove.Failed> failed = move(library).failed();
		assertEquals(2, failed.size());
		assertEquals(-broken, failed.get(0).id());
		for (LibraryMove.Failed each : failed) {
			assertEquals(Said.of(Said.Kind.TEXTURE_UNREADABLE,
					each.title()).english(), each.reason().english());
		}
		assertEquals("empty", failed.get(1).title());
		assertEquals(Set.of("noise.png", "rgba_noise.png", "sky.png"),
				Set.of(new File(library.folder(), "textures").list()));
	}

	private LibraryMove.Result move(Library library) {
		return library.move(new DatabaseBackup(database,
						ProjectLimits.DEFAULT, Set.of()), "Untitled",
				new LibraryMove.Chosen(0, 0), null, null);
	}

	private long texture(String name, int width, int height) {
		Bitmap bitmap = Bitmap.createBitmap(width, height,
				Bitmap.Config.ARGB_8888);
		for (int i = 0; i < width * height; ++i) {
			bitmap.setPixel(i % width, i / width, 0xff000000 | i * 2999);
		}
		return database.texture.insertTexture(name, bitmap);
	}
}
