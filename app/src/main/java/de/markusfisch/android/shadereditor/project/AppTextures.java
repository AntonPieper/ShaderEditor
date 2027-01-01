package de.markusfisch.android.shadereditor.project;

import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.database.DataRecords.TextureInfo;
import de.markusfisch.android.shadereditor.database.DataRecords.TextureRow;
import de.markusfisch.android.shadereditor.database.dao.TextureDao;
import de.markusfisch.android.shadereditor.editor.InsertTexture;
import de.markusfisch.android.shadereditor.project.ProjectFiles.Content;
import de.markusfisch.android.shadereditor.project.ProjectFiles.Failed;
import de.markusfisch.android.shadereditor.project.ProjectStore.Entries;
import de.markusfisch.android.shadereditor.project.ProjectStore.Entry;
import de.markusfisch.android.shadereditor.project.ProjectStore.Refused;
import de.markusfisch.android.shadereditor.project.ProjectStore.Unlisted;
import de.markusfisch.android.shadereditor.project.legacy.CubemapAtlas;
import de.markusfisch.android.shadereditor.project.legacy.LegacySamplerSettings;
import de.markusfisch.android.shadereditor.project.legacy.LegacyShaderConverter;
import de.markusfisch.android.shadereditor.project.legacy.LegacyShaderConverter.TextureFile;
import de.markusfisch.android.shadereditor.project.legacy.StoredFiles;
import de.markusfisch.android.shadereditor.project.legacy.StoredFiles.Stored;

/**
 * Brings the textures of the app that the statement of Add uniform
 * reads into the folder: each is copied once into textures/ at the
 * root, and the text the conversion made of the statement, the
 * directive and its sampler, then names the copy as the file edited
 * reaches it. A copy whose bytes are there already is used as it is,
 * other bytes are never written over: the copy takes the next free
 * name of Naming.unused.
 */
public final class AppTextures {
	/** Where the copies are, from the root. */
	public static final ProjectPath FOLDER =
			ProjectPath.parse("textures").value();

	/**
	 * The text to place, or the file whose copy failed and why: then
	 * nothing is placed.
	 */
	public record Brought(@Nullable String text, @Nullable String name,
			@Nullable Said problem) {
	}

	/** The image of a texture of the app as stored, null for none. */
	public interface Images {
		byte[] of(long id);
	}

	// revision: of what was written, null where the bytes were there, and for
	// a song.
	public record Placed(ProjectPath path, String revision, Said problem) {
	}

	private static final String BACKBUFFER = "uniform sampler2D backbuffer;";

	private AppTextures() {
	}

	/**
	 * As {@link #bring(LegacyShaderConverter.Result, ProjectFiles,
	 * ProjectStore, ProjectPath, TextureDao, MoveNote)} for statement, the text of Add
	 * uniform; it is returned as it is when it reads no texture of the
	 * app, except that one of the pass itself says so. Reads the database: use it off the main thread.
	 *
	 * @param note where target is the library: no start makes the copy again
	 */
	@NonNull
	public static Brought bring(@NonNull TextureDao textures,
			@NonNull String statement, @NonNull Set<String> reserved,
			@NonNull ProjectStore target, @NonNull ProjectPath edited,
			@Nullable MoveNote note) {
		if (statement.startsWith(BACKBUFFER) &&
				!statement.contains("p:")) {
			String options = LegacySamplerSettings.BACKBUFFER.parse(
							statement.substring(BACKBUFFER.length()), true)
					.options(RenderPlan.Sampling.PASS, true);
			return new Brought(("#pragma se input self frame=previous " +
					options).trim() + "\n" + BACKBUFFER, null, null);
		}
		DatabaseProjectFiles files = DatabaseProjectFiles.convert(textures,
				statement, ProjectLimits.DEFAULT, reserved);
		return files.conversion().textures().isEmpty()
				? new Brought(statement, null, null)
				: bring(files.conversion(), files, target, edited,
						textures, note);
	}

	/**
	 * @param conversion the conversion of the statement
	 * @param source     serves the pictures of conversion's textures
	 * @param target     the folder's store
	 * @param edited     the file the statement is for
	 */
	@NonNull
	static Brought bring(
			@NonNull LegacyShaderConverter.Result conversion,
			@NonNull ProjectFiles source, @NonNull ProjectStore target,
			@NonNull ProjectPath edited, @Nullable TextureDao textures,
			@Nullable MoveNote note) {
		String text = conversion.shader();
		for (TextureFile file : conversion.textures()) {
			ProjectFiles.Read read = source.read(file.path());
			if (!(read instanceof Content picture)) {
				return new Brought(null, file.name(),
						read instanceof Failed failed
								? failed.said()
								: Said.of(Said.Kind.IS_GONE));
			}
			Placed placed = place(target, FOLDER.toString(),
					file.path().getFileName(), picture.bytes());
			if (placed.path() == null) {
				return new Brought(null, file.name(), placed.problem());
			}
			if (note != null) {
				note(note, textures, file, placed.path(), picture.bytes());
			}
			text = text.replace("\"" + file.path() + "\"", "\"" +
					InsertTexture.relative(edited.toString(),
							placed.path().toString()) + "\"");
		}
		// The options are in the directive: the old comment is not kept.
		return new Brought(text.replaceAll(";[ \\t]*///.*", ";"), null,
				null);
	}

	// As the move does. What cannot be noted costs a second copy at most.
	private static void note(MoveNote note, TextureDao textures,
			TextureFile file, ProjectPath path, byte[] bytes) {
		for (TextureRow row : textures.getTextureRows()) {
			if (row.name().equals(file.name()) &&
					row.cubeMap() == file.cubemap() &&
					!path.equals(note.texture(row.id())) &&
					note.noteFile(ProjectFiles.revision(bytes), path)) {
				note.noteTexture(row.id(), path);
			}
		}
	}

	/**
	 * The pictures but the copies of cube maps of the app, which no
	 * sampler2D shows as one picture. A copy is named as its cube map,
	 * maybe numbered, and is a PNG of the size of its strip. Reads the
	 * database and files: off the main thread.
	 */
	@NonNull
	public static List<ProjectPath> withoutCubes(@NonNull TextureDao textures,
			@NonNull List<ProjectPath> pictures,
			@NonNull ProjectFiles files) {
		List<TextureInfo> cubes = textures.getSamplerCubeTextures(null);
		List<ProjectPath> left = new ArrayList<>(pictures);
		for (ProjectPath picture : pictures) {
			String name = picture.getFileName();
			for (TextureInfo cube : cubes) {
				if ((name.equals(cube.name() + ".png") ||
						name.startsWith(cube.name() + " ")) &&
						isStripOf(cube, files.read(picture))) {
					left.remove(picture);
					break;
				}
			}
		}
		return left;
	}

	// By the header: making the strip to compare takes too long for a
	// page that waits for it.
	private static boolean isStripOf(TextureInfo cube,
			ProjectFiles.Read picture) {
		int side = CubemapAtlas.faceSize(cube.width(), cube.height());
		return side > 0 && picture instanceof Content content &&
				StoredFiles.png(new Stored(cube.id(), cube.name(), side * 6,
						side, true), content.bytes());
	}

	/**
	 * The textures of the app that no picture of the folder is a copy
	 * of: a picture is the copy of a texture when its name without the
	 * extension is the texture's and its bytes are the stored ones, so
	 * the same name with other bytes is another picture. A copy that
	 * was renamed or deleted is none, and its texture is listed again.
	 * Reads files: off the main thread.
	 *
	 * @param note  in the library, which file a texture became: renamed
	 *              or painted over, it is its copy still; null elsewhere
	 * @param bytes the image of a texture as stored, by its id
	 */
	@NonNull
	public static List<TextureInfo> uncopied(
			@NonNull List<TextureInfo> textures,
			@NonNull List<ProjectPath> pictures,
			@NonNull ProjectFiles files, @Nullable MoveNote note,
			@NonNull Images bytes) {
		List<TextureInfo> left = new ArrayList<>();
		for (TextureInfo texture : textures) {
			ProjectPath moved = note != null
					? note.texture(texture.id()) : null;
			boolean copied = false;
			byte[] stored = null;
			for (ProjectPath picture : pictures) {
				if (copied || (copied = picture.equals(moved))) {
					break;
				}
				String name = picture.getFileName();
				int dot = name.lastIndexOf('.');
				if (!texture.name().equals(dot > 0
						? name.substring(0, dot)
						: name)) {
					continue;
				}
				stored = stored != null ? stored : bytes.of(texture.id());
				copied = stored != null && files.read(picture) instanceof
						Content content &&
						Arrays.equals(content.bytes(), stored);
			}
			if (!copied) {
				left.add(texture);
			}
		}
		return left;
	}

	// The path written or found with the same bytes in folder, "" for the
	// root, or why none.
	static Placed place(ProjectStore target, String folder, String name,
			byte[] bytes) {
		return place(target, folder, name, " ", bytes);
	}

	// gap: what stands between the name and the number of a taken one.
	static Placed place(ProjectStore target, String folder, String name,
			String gap, byte[] bytes) {
		return place(target, folder, name, gap, bytes, path ->
				target.write(path, bytes, null));
	}

	/**
	 * As for a texture, for a file as large as a song: it appears whole or
	 * not at all, also when the process ends or cancel is asked meanwhile.
	 */
	@NonNull
	public static Placed place(@NonNull ProjectStore target,
			@NonNull String folder, @NonNull String name,
			@NonNull byte[] bytes, @NonNull CancellationSignal cancel) {
		return place(target, folder, name, " ", bytes, path -> {
			ProjectPath unfinished = Asides.unfinished(path);
			target.delete(unfinished);
			ProjectStore.Change made = target.write(unfinished, bytes, null);
			if (made instanceof Refused) {
				return made;
			}
			made = cancel.isCanceled()
					? new Refused(ProjectStore.Refusal.FAILED,
							Said.of(Said.Kind.IO_ERROR))
					: target.rename(unfinished, path);
			if (made instanceof Refused refused) {
				target.delete(unfinished);
				if (refused.refusal() == ProjectStore.Refusal.UNSUPPORTED) {
					// Not every provider can rename.
					return target.write(path, bytes, null);
				}
			}
			return made;
		});
	}

	private interface Writer {
		ProjectStore.Change write(ProjectPath path);
	}

	private static Placed place(ProjectStore target, String folder,
			String name, String gap, byte[] bytes, Writer writer) {
		ProjectPath in = folder.isEmpty()
				? null
				: ProjectPath.parse(folder).value();
		int dot = name.lastIndexOf('.');
		String stem = name.substring(0, dot);
		String extension = name.substring(dot);
		List<String> taken = new ArrayList<>();
		ProjectStore.Listing listing = target.list(in);
		if (listing instanceof Unlisted unlisted) {
			return new Placed(null, null, unlisted.said());
		} else if (listing instanceof Entries entries) {
			for (Entry entry : entries.entries()) {
				taken.add(entry.name());
			}
		}
		Naming naming = new Naming(taken);
		for (int n = 1; ; ++n) {
			String base = n == 1 ? stem : stem + gap + n;
			ProjectPath path = ProjectPath.parse((in == null ? "" : folder + "/") +
					base + extension).value();
			boolean free = naming.unused(base, extension)
					.equals(base + extension);
			ProjectFiles.Read read = target.read(path);
			if (read instanceof Content content &&
					Arrays.equals(content.bytes(), bytes)) {
				return new Placed(path, null, null);
			} else if (read instanceof Failed failed && free) {
				// A name the listing does not hold that cannot be read:
				// no other will do better.
				return new Placed(null, null, failed.said());
			} else if (read == null && free) {
				ProjectStore.Change made = writer.write(path);
				return made instanceof Refused refused
						? new Placed(null, null, refused.said())
						: new Placed(path, ((ProjectStore.Done) made)
								.revision(), null);
			}
		}
	}
}
