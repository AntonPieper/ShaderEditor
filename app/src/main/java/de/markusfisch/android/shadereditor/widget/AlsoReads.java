package de.markusfisch.android.shadereditor.widget;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.FileRole;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * What the passes sheet lists under the passes, as "Also reads": the
 * files the running shader's last build read that are not passes, its
 * sound, includes and textures, in the order it read them, each with what it
 * is to the shader. Six, then Show all.
 */
final class AlsoReads {
	/** Shown before Show all, which stands only for two or more more. */
	static final int SHOWN = 6;

	/** What a file is to the shader, in the user's language. */
	interface Words {
		/** "Included by ink.frag, seed.frag", of the names given. */
		@NonNull
		String role(@NonNull FileRole.Kind kind, @NonNull String of);
	}

	/** A file listed, by its path from the root, and its role or null. */
	record File(@NonNull ProjectPath path, boolean image,
			@Nullable FileRole.Kind kind, @Nullable String role) {
	}

	private AlsoReads() {
	}

	/** The files of used to list, as the class says. */
	@NonNull
	static List<File> of(@NonNull List<OpenProject.Used> used,
			@NonNull Words words) {
		List<File> files = new ArrayList<>();
		for (OpenProject.Used file : used) {
			FileRole role = file.role();
			if (role != null && isPass(role.kind(), file.image())) {
				continue;
			}
			String said = null;
			if (role != null) {
				List<String> names = new ArrayList<>();
				for (ProjectPath to : role.of()) {
					names.add(to.getFileName());
				}
				said = words.role(role.kind(), String.join(", ", names));
			}
			files.add(new File(file.path(), file.image(),
					role != null ? role.kind() : null, said));
		}
		return files;
	}

	/** How many of count files are shown, all of them when all. */
	static int shown(int count, boolean all) {
		return all || count <= SHOWN + 1 ? count : SHOWN;
	}

	// A row of the sheet's own: what runs, a pass, or the shader a pass
	// starts from; a picture it starts from is not a row.
	private static boolean isPass(@NonNull FileRole.Kind kind,
			boolean image) {
		return switch (kind) {
			case RUNS, PASS -> true;
			case FIRST_FRAME -> !image;
			case SOUND, SONG, VERTEX, INCLUDE, TEXTURE, TEXT -> false;
		};
	}
}
