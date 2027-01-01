package de.markusfisch.android.shadereditor.fragment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.database.sqlite.SQLiteDatabase;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Proxy;
import java.util.Set;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.managers.LibraryStart;
import de.markusfisch.android.shadereditor.database.DataSource;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.Library;
import de.markusfisch.android.shadereditor.project.LibraryMove;
import de.markusfisch.android.shadereditor.project.Projects;

// An export says that a texture is not in it.
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ExportCountsTexturesTest {
	@Test
	public void anExportCountsATextureLeftBehind() throws Exception {
		Context context = RuntimeEnvironment.getApplication();
		ReflectionHelpers.setStaticField(Database.class, "instance", null);
		DataSource database = Database.getInstance(context).getDataSource();
		long id = database.texture.insertTexture("grain",
				Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888));
		SQLiteDatabase db = SQLiteDatabase.openDatabase(context
						.getDatabasePath("shaders.db").getPath(), null,
				SQLiteDatabase.OPEN_READWRITE);
		ContentValues values = new ContentValues();
		values.put("matrix", new byte[]{1, 2, 3});
		db.update("textures", values, "_id = " + id, null);
		db.close();
		Projects projects = new Projects(context);
		LibraryMove.Result[] moved = {null};
		LibraryStart.moveLibrary(projects, database, Set.of(), "Untitled",
				new LibraryMove.Chosen(0, 0), null, done -> moved[0] = done);
		Screens.until("the move", () -> moved[0] != null);
		assertEquals(1, moved[0].failed().size());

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
		Library.Exported written =
				ReflectionHelpers.callInstanceMethod(told[0], "written");
		assertNull(written.problem());
		assertEquals(1, (int) ReflectionHelpers.<Integer>callInstanceMethod(
				told[0], "unmoved"));
	}
}
