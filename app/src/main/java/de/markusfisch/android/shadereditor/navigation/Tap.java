package de.markusfisch.android.shadereditor.navigation;

import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/** What a tap on a row does. */
public enum Tap {
	/** Goes into the level the row leads to; nothing else changes. */
	ENTER,
	/** Opens the file in the editor; what runs keeps running. */
	OPEN,
	/** Opens the file and runs it. */
	OPEN_AND_RUN,
	/** Shows the image. */
	SHOW_IMAGE,
	/** Shows the README the first words of which it is, rendered. */
	READ_README,
	/** Compares the folder, a copy of a library of one's own, with it. */
	COMPARE,
	/** Asks Community whether the folder, a copy of its library, is old. */
	UPDATE,
	/** Go on with the update of that library, which waits. */
	GO_ON,
	/** The same of a merge with a library of one's own. */
	MERGE_ON,
	/** Shows more rows of the level. */
	MORE,
	/** Says why the editor cannot open the file, or what it waits for. */
	SAY_WHY,
	/** Chooses a folder through the system's picker. */
	ELSEWHERE,
	/** Nothing: a heading, or a row that cannot be chosen. */
	NOTHING;

	/**
	 * A tap runs a file that can run, unless the running shader
	 * already uses it; then, like any other text, it only opens.
	 *
	 * @param inUse whether the running shader is this file or uses it
	 */
	public static Tap of(Row.Kind kind, boolean inUse) {
		return switch (kind) {
			case FOLDER -> ENTER;
			case SHADER -> inUse ? OPEN : OPEN_AND_RUN;
			case TEXT -> OPEN;
			case IMAGE -> SHOW_IMAGE;
			case OTHER -> SAY_WHY;
			case MORE -> MORE;
		};
	}

	/**
	 * What this tap, chosen from what a file's name hints at, does once
	 * its first bytes told whether it is a picture: a picture shows as
	 * one whatever its name, any other file opens as text does, also
	 * when its name looked like a picture's.
	 */
	public Tap read(boolean picture) {
		return picture ? SHOW_IMAGE : this == SHOW_IMAGE ? OPEN : this;
	}

	/**
	 * The same for the file at path of project, read on looks and told
	 * to done on main. Looks is never the queue projects save on, so that
	 * a slow provider holds up no save. A file the project holds as text
	 * is text. Call it on main.
	 */
	public void read(OpenProject project, ProjectPath path, Executor looks,
			Executor main, FileTexts.Callback<Tap> done) {
		if (project.document(path) != null ||
				project.unsaved().contains(path)) {
			main.execute(() -> done.done(read(false)));
			return;
		}
		looks.execute(() -> {
			byte[] head = project.files().head(path, FileKind.HEAD);
			boolean picture = head != null && FileKind.picture(head) != null;
			main.execute(() -> done.done(read(picture)));
		});
	}
}
