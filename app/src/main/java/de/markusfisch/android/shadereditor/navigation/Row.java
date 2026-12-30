package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.Shot;

/**
 * One entry of a level as its source lists it: a key the source knows
 * it by, what it is, its picture, its name and an optional second
 * line, when it was last changed in milliseconds since the epoch (0
 * when not known), the level a folder leads into, its marks and what
 * its menu offers. A search says by placeAt that its detail names the
 * folder the file is in, which starts there (0 for any other detail): the
 * folder nearest to the file gives way last.
 */
public record Row(String key, Kind kind, Picture picture, String name,
		String detail, long changed, Level enters, Set<Mark> marks,
		Set<Action> actions, int placeAt) {
	/**
	 * The placeAt of a row of a line of code, marked for the query as a
	 * whole.
	 */
	public static final int CODE = -1;

	public Row(String key, Kind kind, Picture picture, String name,
			String detail, long changed, Level enters, Set<Mark> marks,
			Set<Action> actions) {
		this(key, kind, picture, name, detail, changed, enters, marks,
				actions, 0);
	}

	/** The same, saying what a README says of it. */
	Row says(String sentence) {
		return new Row(key, kind, picture.says(sentence), name, sentence,
				changed, enters, marks, actions, placeAt);
	}

	/** The same with that key. */
	public Row keyed(String key) {
		return new Row(key, kind, picture, name, detail, changed, enters,
				marks, actions, placeAt);
	}

	/** The same, called name. */
	public Row called(String name) {
		return new Row(key, kind, picture, name, detail, changed, enters,
				marks, actions, placeAt);
	}

	/** The same with that picture and line. */
	Row with(Picture picture, String detail) {
		return new Row(key, kind, picture, name, detail, changed, enters,
				marks, actions);
	}

	/** The same without the pictures it and its files have. */
	Row unpictured() {
		Inside inside = picture.inside();
		if (inside != null) {
			List<Row> shown = new ArrayList<>(inside.shown().size());
			for (Row file : inside.shown()) {
				shown.add(file.unpictured());
			}
			inside = new Inside(inside.tile(), inside.known(), inside.main(),
					shown);
		}
		return new Row(key, kind, new Picture(picture.icon(), null,
				picture.resource(), picture.own(), picture.frame(),
				picture.dim(), picture.spoken(), picture.under(),
				picture.said(), inside), name, detail, changed, enters, marks,
				actions, placeAt);
	}

	/** The same with that menu. */
	Row offering(Set<Action> actions) {
		return new Row(key, kind, picture, name, detail, changed, enters,
				marks, actions, placeAt);
	}

	/** The same with mark besides its own. */
	Row marked(Mark mark) {
		Set<Mark> all = EnumSet.of(mark);
		all.addAll(marks);
		return new Row(key, kind, picture, name, detail, changed, enters, all,
				actions, placeAt);
	}

	/** What a row stands for, which decides what a tap does. */
	public enum Kind {
		/** Leads into another level. */
		FOLDER,
		/** A file that can run: its text defines main. */
		SHADER,
		/** A text file that cannot run by itself, like an include. */
		TEXT,
		/** An image. */
		IMAGE,
		/** A file the editor cannot open. */
		OTHER,
		/**
		 * Shows more rows of the level, or, with a key, opens and closes
		 * what stands under it.
		 */
		MORE
	}

	/** Whether it opens and closes what stands under it. */
	public boolean opens() {
		return picture.icon() == Picture.Icon.OPENED ||
				picture.icon() == Picture.Icon.CLOSED;
	}

	/** What a level lists together, in this order. */
	public enum Group {
		FOLDER,
		/** A file named as a shader is, whether it ran or not. */
		SHADER,
		/** Whatever is neither. */
		FILE
	}

	public Group group() {
		return kind == Kind.FOLDER
				? Group.FOLDER
				: kind == Kind.SHADER ||
						kind == Kind.TEXT && Naming.namesShader(name)
				? Group.SHADER
				: Group.FILE;
	}

	/** Marks at the end of a row, in the order they are shown. */
	public enum Mark {
		UNSAVED,
		/** Changed or deleted by another app while it has unsaved text. */
		CHANGED_OUTSIDE,
		WALLPAPER,
		READ_ONLY,
		RUNNING,
		/** One of Community that is on the phone. */
		KEPT,
		/** Its line says that there is an update; no icon of its own. */
		UPDATE
	}

	/** Entries of a row's menu. */
	public enum Action {
		/** Goes into the folder of a project, whose tile runs it. */
		SHOW_FILES,
		/** Runs the file from now on. */
		RUN,
		RENAME,
		/** Lists what of the folder can be shared. */
		SHARE,
		/** Moves the file to another folder of its project. */
		MOVE,
		/** Puts a copy beside it. */
		SAVE_COPY,
		DELETE,
		/** Removes it from the top; its files stay. */
		REMOVE,
		/** Who made it and what can be done with it, all in one menu. */
		ABOUT
	}

	/**
	 * What a folder shows of what it holds: whether it stands as a tile
	 * among tiles, whether it was read, the path of the main shader where
	 * it is one shader, which has that one's face, else null, and the
	 * files whose pictures are shown.
	 */
	public record Inside(boolean tile, boolean known, String main,
			List<Row> shown) {
	}

	/** The main shader of a folder that is one shader, or null. */
	public String main() {
		return picture.inside() != null ? picture.inside().main() : null;
	}

	/** The file a tap opens: that shader, else what the row is of. */
	public String file() {
		return main() != null ? main() : key;
	}

	/**
	 * What stands at the start of a row, as {@link Face} decides it: a
	 * picture edge to edge; the file itself, an image read small while
	 * its row is shown and framed on a mat, with its icon until then;
	 * an empty frame where a shader's picture will be; or an icon
	 * without a tile. dim says that the row cannot be opened, and
	 * spoken what the row is, for TalkBack. under is what a tile says
	 * under its name, or null, said that this is a sentence, shown whole,
	 * and inside what the folder it is of holds, or null where that is not
	 * shown.
	 */
	public record Picture(Icon icon, Shot shot, int resource, boolean own,
			boolean frame, boolean dim, Spoken spoken, String under,
			boolean said, Inside inside) {
		public Picture(Icon icon, Shot shot, int resource, boolean own,
				boolean frame, boolean dim, Spoken spoken) {
			this(icon, shot, resource, own, frame, dim, spoken, null, null);
		}

		/** One that says no sentence. */
		public Picture(Icon icon, Shot shot, int resource, boolean own,
				boolean frame, boolean dim, Spoken spoken, String under,
				Inside inside) {
			this(icon, shot, resource, own, frame, dim, spoken, under, false,
					inside);
		}

		/** Icons for rows without a picture, without a tile. */
		public enum Icon {
			FOLDER,
			/** A folder that is a library, also its mark on a picture. */
			LIBRARY,
			/** What of Community is on the phone. */
			KEPT,
			/** A folder the system's picker finds. */
			ELSEWHERE,
			IMAGE,
			/** GLSL to include, or another shading language. */
			CODE,
			/** The project's manifest. */
			SETTINGS,
			/** Other JSON. */
			DATA,
			/** Markdown. */
			NOTES,
			/** Any other file. */
			FILE,
			/** A shader that ran and failed. */
			WARNING,
			/** The place of the examples. */
			EXAMPLES,
			/** And that of what other people made. */
			COMMUNITY,
			/** A line that what stands under it is shown by, or not. */
			OPENED,
			CLOSED
		}

		/** What a row is, as TalkBack says it. */
		public enum Spoken {
			NONE,
			FOLDER,
			SHADER,
			SHADER_NOT_RUN,
			SHADER_FAILED,
			PASS,
			IMAGE,
			INCLUDE,
			SETTINGS,
			JSON,
			MARKDOWN,
			OTHER_LANGUAGE,
			FILE,
			CANNOT_OPEN
		}

		/** The same, dimmed. */
		public Picture dimmed() {
			return new Picture(icon, shot, resource, own, frame, true, spoken,
					under, said, inside);
		}

		/** The same, with what stands under a tile's name. */
		public Picture with(String under, Inside inside) {
			return new Picture(icon, shot, resource, own, frame, dim, spoken,
					under, inside);
		}

		/** The same, with a sentence there. */
		public Picture says(String sentence) {
			return new Picture(icon, shot, resource, own, frame, dim, spoken,
					sentence, true, inside);
		}

		/** The same, of a folder that is a library. */
		Picture ofLibrary() {
			return new Picture(Icon.LIBRARY, shot, resource, own, frame, dim,
					spoken, under, said, inside);
		}

		public static Picture of(Icon icon) {
			return new Picture(icon, null, 0, false, false, false,
					Spoken.NONE);
		}

		/** A PNG image; a shader without one shows the file icon. */
		public static Picture png(Shot shot) {
			return new Picture(Icon.FILE, shot, 0, false, false, false,
					Spoken.SHADER);
		}

		/** A picture that comes with the app, by its resource id. */
		public static Picture resource(int resource) {
			return new Picture(Icon.FILE, null, resource, false, false,
					false, Spoken.SHADER);
		}
	}
}
