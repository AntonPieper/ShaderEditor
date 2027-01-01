package de.markusfisch.android.shadereditor.project;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import androidx.annotation.NonNull;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.database.DataRecords;
import de.markusfisch.android.shadereditor.database.DataSource;
import de.markusfisch.android.shadereditor.resource.Resources;

/**
 * The shader a new user starts with: its first lines are a doc comment
 * that says in Markdown what the app can do, in the language of context
 * and with the strings of the buttons it names. The text is made once, when it is written; it is
 * the user's from then on.
 */
public final class FirstSteps {
	/** The action of an intent that asks the main screen to open it. */
	public static final String ACTION =
			"de.markusfisch.android.shadereditor.action.FIRST_STEPS";

	// Where an item of the list goes on.
	private static final String ITEM = "///    ";

	private FirstSteps() {
	}

	/** Its file's name without the ending. */
	@NonNull
	public static String title(@NonNull Context context) {
		return context.getString(R.string.first_steps);
	}

	@NonNull
	public static String text(@NonNull Context context) throws IOException {
		StringBuilder comment = new StringBuilder("/// # ")
				.append(title(context)).append('\n');
		lines(comment, "/// ", "/// ",
				context.getString(R.string.first_steps_intro));
		lines(comment, "/// 1. ", ITEM, context.getString(
				R.string.first_steps_play,
				bold(context.getString(R.string.code))));
		lines(comment, "/// 2. ", ITEM, context.getString(
				R.string.first_steps_tune, bold("5"),
				bold(context.getString(R.string.tune_offer))));
		lines(comment, "/// 3. ", ITEM, context.getString(
				R.string.first_steps_wallpaper,
				bold(title(context) + ".frag"),
				bold(context.getString(R.string.wallpaper))));
		return comment + Resources.loadRawResource(context,
				R.raw.first_steps)
				.replace("%RINGS%", context.getString(
						R.string.first_steps_rings))
				.replace("%SIZE%", context.getString(
						R.string.first_steps_size));
	}

	/** Write it into library where no file of its name is. */
	@NonNull
	public static Library.Created write(@NonNull Context context,
			@NonNull Library library) {
		try {
			Bitmap picture = BitmapFactory.decodeResource(
					context.getResources(), R.drawable.thumbnail_first_steps);
			ByteArrayOutputStream png = new ByteArrayOutputStream();
			picture.compress(Bitmap.CompressFormat.PNG, 100, png);
			return library.keep(title(context), text(context),
					png.toByteArray());
		} catch (IOException e) {
			return new Library.Created(null, StoreProblem.said(e));
		}
	}

	/**
	 * On a new install, make the file of the shader the database was
	 * made with, and note that shader as moved. The database holds it for
	 * a wallpaper that is set before the app was ever opened; the move
	 * would take the sliders out of its text, as it does with every text
	 * of the database. Where that shader was changed meanwhile, after a
	 * first write failed, it is the user's and moves as theirs do. Asked
	 * before the move; does nothing otherwise.
	 */
	public static void install(@NonNull Context context,
			@NonNull Projects projects, @NonNull DataSource database) {
		Context app = context.getApplicationContext();
		projects.onLibrary(library -> {
			// The first read makes the database, which says that it is new.
			database.shader.getFirstShaderId();
			long id = ShaderEditorApp.preferences.getFirstStepsRow();
			if (id != 0) {
				ProjectPath path = write(app, library).path();
				MoveNote note = library.note();
				if (path != null && note.load() &&
						note.of(database.id()) && (note.wasMoved(id) ||
						!isAsMade(app, database.shader.getShader(id)) ||
						leaveTextures(app, database, note) &&
								note.noteMoved(id, path.toString()))) {
					ShaderEditorApp.preferences.setFirstStepsRow(0);
				}
			}
			return null;
			// What failed is tried again at the next start; the move
			// tells why the library cannot be written.
		}, reason -> null, done -> {
		});
	}

	// The textures a new database is made with come with the app, not from
	// the user: they stay where the app offers them, and are no files.
	private static boolean leaveTextures(Context context,
			DataSource database, MoveNote note) {
		for (int name : new int[]{R.string.texture_name_noise,
				R.string.texture_name_rgba_noise}) {
			DataRecords.TextureInfo texture = database.texture.getTextureInfo(
					context.getString(name));
			if (texture != null && !note.noteTexture(texture.id(), null)) {
				return false;
			}
		}
		return true;
	}

	private static boolean isAsMade(Context context,
			DataRecords.Shader shader) {
		try {
			return shader != null &&
					shader.fragmentShader().equals(text(context));
		} catch (IOException e) {
			return false;
		}
	}

	private static String bold(String words) {
		return "**" + words + "**";
	}

	// The strings break their own lines, so that each translation reads
	// well as source.
	private static void lines(StringBuilder to, String first, String next,
			String words) {
		String start = first;
		for (String line : words.split("\n")) {
			to.append(start).append(line).append('\n');
			start = next;
		}
	}
}
