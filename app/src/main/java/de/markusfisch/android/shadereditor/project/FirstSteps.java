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

	// The most columns of a comment line: more are cut off at font size
	// 2.0 on a 360 dp screen, see FirstStepsFitTest.
	static final int COLUMNS = 21;

	private FirstSteps() {
	}

	/** Its file's name without the ending. */
	@NonNull
	public static String title(@NonNull Context context) {
		return context.getString(R.string.first_steps);
	}

	@NonNull
	public static String text(@NonNull Context context) throws IOException {
		StringBuilder comment = new StringBuilder();
		wrap(comment, "/// # ", "/// ", title(context), false);
		wrap(comment, "/// ", "/// ",
				context.getString(R.string.first_steps_intro), false);
		step(comment, 1, context.getString(R.string.first_steps_number),
				null, context.getString(R.string.tune_offer));
		step(comment, 2, context.getString(R.string.first_steps_camera),
				context.getString(R.string.first_steps_more),
				context.getString(R.string.add_uniform));
		step(comment, 3, context.getString(R.string.first_steps_name),
				null, context.getString(R.string.wallpaper));
		comment.append('\n');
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
			return new Library.Created(null, e.getMessage());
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
				if (path != null && note.load() && (note.moved(id) != null ||
						!isAsMade(app, database.shader.getShader(id)) ||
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

	private static boolean isAsMade(Context context,
			DataRecords.Shader shader) {
		try {
			return shader != null &&
					shader.fragmentShader().equals(text(context));
		} catch (IOException e) {
			return false;
		}
	}

	// An item of the list: the deed, the way there where it is not on
	// the screen, and the button's own name in bold.
	private static void step(StringBuilder to, int number, String what,
			String way, String button) {
		String next = "///    ";
		wrap(to, "/// " + number + ". ", next, what, false);
		if (way != null) {
			wrap(to, next, next, way, false);
		}
		wrap(to, next, next, button, true);
	}

	// Broken between words; a word longer than a line stays whole. Bold
	// is closed on each line, which colours it line by line. A bold word
	// that leaves no room for the indent goes without it, which Markdown
	// reads the same, and only its closing marks may end past the edge.
	private static void wrap(StringBuilder to, String first, String next,
			String words, boolean bold) {
		String mark = bold ? "**" : "";
		String start = first;
		StringBuilder line = new StringBuilder();
		for (String word : words.split(" ")) {
			if (line.length() > 0 && start.length() + 2 * mark.length() +
					columns(line + " " + word) > COLUMNS) {
				to.append(start).append(mark).append(line).append(mark)
						.append('\n');
				start = next;
				line.setLength(0);
			}
			if (line.length() > 0) {
				line.append(' ');
			} else if (bold &&
					start.length() + mark.length() + columns(word) > COLUMNS) {
				start = "/// ";
			}
			line.append(word);
		}
		to.append(start).append(mark).append(line).append(mark).append('\n');
	}

	// Chinese characters and their punctuation take two columns.
	static int columns(String text) {
		int columns = 0;
		for (int i = 0; i < text.length(); ++i) {
			columns += text.charAt(i) >= 0x2e80 ? 2 : 1;
		}
		return columns;
	}
}
