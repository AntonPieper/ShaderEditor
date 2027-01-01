package de.markusfisch.android.shadereditor.project;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.project.ProjectFiles.Content;
import de.markusfisch.android.shadereditor.project.ProjectStore.Refused;
import de.markusfisch.android.shadereditor.project.legacy.LegacyShaderConverter;
import de.markusfisch.android.shadereditor.project.legacy.LegacyShaderConverter.TextureFile;

/**
 * Moves the shaders of the database into the library: each becomes a
 * file in the library's root that holds the text the user wrote, with
 * the textures it reads beside it, its picture and its settings. The
 * database is only read. A file is created and never written over, a
 * shader is moved once, and the note says how far a run came, so that
 * running it again after it died, or at any later time, makes no
 * second copy and loses nothing. Run it on the queue the projects
 * work on; nothing it meets is thrown.
 */
public final class LibraryMove {
	/** The database as the move reads it. Nothing here writes. */
	public interface Source {
		/** Return which database it is, see {@link MoveNote#of}. */
		long id();

		/**
		 * Return the shaders, in the order of their ids, without their
		 * text and pictures.
		 */
		List<Shader> shaders();

		/**
		 * Return the shader id converted to project files, or null
		 * when there is no such shader anymore.
		 */
		Converted convert(long id);

		/** Return every texture, in the order of their ids. */
		List<Texture> textures();

		/** Return the image a shader that reads texture would get. */
		ProjectFiles.Read read(Texture texture);
	}

	/** A texture of the database; cube: stored as a cube map. */
	public record Texture(long id, String name, boolean cube) {
	}

	/**
	 * A shader of the database: its title, null or empty when it has
	 * none, its quality, when it was last modified in milliseconds
	 * since the epoch, 0 when that is not known, and how many bytes
	 * its text has, -1 when that is not known.
	 */
	public record Shader(long id, String title, float quality,
			long modified, long size) {
	}

	/**
	 * A converted shader.
	 *
	 * @param conversion the conversion, for the files it generated and
	 *                   the textures it reads
	 * @param text       the text of the shader's file: the converted
	 *                   shader with everything the user wrote, or null
	 *                   when there is no such text
	 * @param loss       why there is none
	 * @param files      the files the conversion names, with the images
	 *                   of its textures
	 * @param thumbnail  its picture as a PNG, or null
	 */
	public record Converted(LegacyShaderConverter.Result conversion,
			String text, Said loss, ProjectFiles files,
			byte[] thumbnail) {
	}

	/**
	 * The ids the preferences hold of shaders of the database: the one
	 * new shaders are copied from and the one opened last, 0 for none.
	 */
	public record Chosen(long template, long lastOpened) {
	}

	/** Sets when a file of the library was last modified. */
	public interface Stamp {
		void modified(ProjectPath path, long time);
	}

	/** Makes a file what the library shows and runs when it opens. */
	public interface Selector {
		/** Return whether path is that now. */
		boolean select(ProjectPath path);

		/**
		 * Return whether the library shows a file already: then
		 * someone chose it, and it stays.
		 */
		default boolean shows() {
			return false;
		}
	}

	/**
	 * A shader that this run moved to path; changes are what the
	 * conversion could not keep exactly, at lines of the old text.
	 */
	public record Moved(long id, String title, ProjectPath path,
			List<ProjectDiagnostic> changes) {
		public Moved {
			changes = List.copyOf(changes);
		}
	}

	/**
	 * A shader an earlier run moved, to path, which follows the renames
	 * made in the app; null when the file was deleted since.
	 */
	public record Skipped(long id, ProjectPath path) {
	}

	/**
	 * A shader that is still only in the database, and why; a texture has
	 * its id below 0.
	 */
	public record Failed(long id, String title, Said reason) {
	}

	/**
	 * What a run did with every shader of the database, or, when it
	 * could not run at all, why: then problem is not null and nothing
	 * was looked at.
	 */
	public record Result(List<Moved> moved, List<Skipped> skipped,
			List<Failed> failed, Said problem) {
		public Result {
			moved = List.copyOf(moved);
			skipped = List.copyOf(skipped);
			failed = List.copyOf(failed);
		}

		/** A run that could not begin. */
		public static Result blocked(Said problem) {
			return new Result(List.of(), List.of(), List.of(), problem);
		}
	}

	private static final Said NOTE_FAILED =
			Said.of(Said.Kind.NOTE_NOT_WRITTEN);
	private static final Said TOO_LARGE = Said.of(Said.Kind.TOO_LARGE_TEXT,
			String.valueOf(Document.MAX_BYTES >> 20));

	private final Source source;
	private final ProjectStore files;
	private final MoveNote note;
	private final LibrarySettings settings;
	private final Previews previews;
	private final Stamp stamp;
	private final Selector selector;
	private final String untitled;
	private final Chosen chosen;
	private final Runnable found;
	// What this run found at a path of a texture or generated shader.
	private final Map<ProjectPath, String> written = new HashMap<>();
	private final Map<String, Texture> textures = new HashMap<>();
	// Why the store took no texture, whatever its name: none does better.
	private Said refused;
	// Runs between two steps; a test dies there.
	Runnable between = () -> {
	};

	/**
	 * @param files    the library's store
	 * @param stamp    sets a file's time, or null
	 * @param selector makes a file what the library shows, or null
	 * @param untitled the stem of the name of a shader without a title
	 * @param found    runs once, before the first shader is moved, when
	 *                 one is left to move, or null
	 */
	LibraryMove(Source source, ProjectStore files, MoveNote note,
			LibrarySettings settings, Previews previews, Stamp stamp,
			Selector selector, String untitled, Chosen chosen,
			Runnable found) {
		this.source = source;
		this.files = files;
		this.note = note;
		this.settings = settings;
		this.previews = previews;
		this.stamp = stamp;
		this.selector = selector;
		this.untitled = untitled;
		this.chosen = chosen;
		this.found = found;
	}

	Result run() {
		// Read now, by the one who moves: what the note said when
		// this was made may be older than what another run wrote.
		if (!note.load()) {
			return Result.blocked(Said.of(Said.Kind.NOTE_NOT_READ));
		}
		List<Shader> shaders;
		List<Texture> images;
		try {
			if (!note.of(source.id())) {
				return Result.blocked(NOTE_FAILED);
			}
			shaders = source.shaders();
			images = source.textures();
		} catch (RuntimeException | OutOfMemoryError e) {
			return Result.blocked(Said.of(Said.Kind.DATABASE_NOT_READ,
					reason(e)));
		}
		List<Moved> moved = new ArrayList<>();
		List<Skipped> skipped = new ArrayList<>();
		List<Failed> failed = new ArrayList<>();
		for (Texture texture : images) {
			textures.put(texture.name(), texture);
			// A preset names one by its id where none is called so.
			String id = String.valueOf(texture.id());
			textures.put(id, textures.containsKey(id)
					? textures.get(id) : texture);
		}
		Naming names = null;
		Said stopped = null;
		for (Shader shader : shaders) {
			if (note.wasMoved(shader.id())) {
				skipped.add(new Skipped(shader.id(), note.moved(shader.id())));
				continue;
			}
			if (names == null && stopped == null) {
				if (found != null) {
					found.run();
				}
				ProjectStore.Listing listing = files.list(null);
				if (listing instanceof ProjectStore.Unlisted problem) {
					stopped = Said.of(Said.Kind.LIBRARY_NOT_LISTED_SAYS,
							problem.said());
				} else {
					names = names(listing);
				}
			}
			if (stopped != null) {
				failed.add(new Failed(shader.id(), shader.title(), stopped));
				continue;
			}
			Moved done = null;
			Said problem;
			try {
				done = move(shader, names);
				problem = done == null ? NOTE_FAILED : null;
			} catch (Stop stop) {
				problem = stop.said;
			} catch (RuntimeException | OutOfMemoryError e) {
				// What reading the database or converting threw is
				// this shader's failure and nobody else's.
				problem = Said.of(Said.Kind.NOT_READABLE, reason(e));
			}
			if (done != null) {
				moved.add(done);
			} else {
				failed.add(new Failed(shader.id(), shader.title(), problem));
				// Without the note a second run could not tell what
				// this one did.
				stopped = NOTE_FAILED.equals(problem) ? problem : null;
			}
		}
		if (stopped == null) {
			select();
		}
		for (Texture texture : images) {
			if (note.hasTexture(texture.id())) {
				continue;
			}
			Said problem = stopped != null ? stopped : keep(texture);
			if (problem != null) {
				failed.add(new Failed(-texture.id(), texture.name(),
						problem));
				stopped = NOTE_FAILED.equals(problem) ? problem
						: stopped != null ? stopped : refused;
			}
		}
		return new Result(moved, skipped, failed, null);
	}

	// Write a texture no moved shader reads. Return why not, or null.
	private Said keep(Texture texture) {
		try {
			ProjectFiles.Read read = source.read(texture);
			if (read instanceof ProjectFiles.Failed failed) {
				return failed.said();
			}
			byte[] bytes = ((Content) read).bytes();
			String name = fileName(texture.name());
			between.run();
			AppTextures.Placed placed = AppTextures.place(files,
					AppTextures.FOLDER.toString(), name, bytes);
			if (placed.path() == null) {
				refused = placed.problem();
				return Said.of(Said.Kind.NOT_WRITTEN, name, placed.problem());
			}
			between.run();
			return note.noteFile(ProjectFiles.revision(bytes), placed.path()) &&
					note.noteTexture(texture.id(), placed.path()) ? null : NOTE_FAILED;
		} catch (RuntimeException | OutOfMemoryError e) {
			return Said.of(Said.Kind.NOT_READABLE, reason(e));
		}
	}

	// As the converter names it, but for what no file can be called: that
	// would stop an export of the whole library.
	private static String fileName(String name) {
		return (new Naming(List.of()).check(name) == Naming.Problem.NONE &&
				name.getBytes(StandardCharsets.UTF_8).length <= 200
				? name
				: Naming.stem(name.replaceAll("[^a-zA-Z0-9_]", "_"), "_")) +
				".png";
	}

	// Why a step failed; the shader is left for the next run.
	private static final class Stop extends RuntimeException {
		private final Said said;

		private Stop(Said said) {
			super(said.english());
			this.said = said;
		}
	}

	private static Said reason(Throwable e) {
		Said system = Said.system(e);
		return e instanceof OutOfMemoryError
				? Said.of(Said.Kind.OUT_OF_MEMORY)
				: system != null ? system : Said.reason(e.getMessage() != null
						? e.getMessage()
						: e.getClass().getSimpleName());
	}

	// The names of the root and the names noted, also of files that
	// are gone: a name is given once.
	private Naming names(ProjectStore.Listing listing) {
		List<String> taken = new ArrayList<>(note.names());
		if (listing instanceof ProjectStore.Entries entries) {
			for (ProjectStore.Entry entry : entries.entries()) {
				taken.add(entry.name());
			}
		}
		return new Naming(taken);
	}

	// Move one shader; null when the note cannot be written.
	private Moved move(Shader shader, Naming names) {
		if (shader.size() > Document.MAX_BYTES) {
			throw new Stop(TOO_LARGE);
		}
		Converted converted = source.convert(shader.id());
		if (converted == null) {
			throw new Stop(Said.of(Said.Kind.GONE_FROM_DATABASE));
		} else if (converted.text() == null) {
			throw new Stop(converted.loss() != null
					? converted.loss()
					: Said.of(Said.Kind.NO_TEXT));
		}
		byte[] bytes = converted.text().getBytes(StandardCharsets.UTF_8);
		if (bytes.length > Document.MAX_BYTES) {
			throw new Stop(TOO_LARGE);
		}
		// Named first, so that a shader that fails keeps its place
		// among the names.
		String name = name(shader, names);
		if (name == null) {
			return null;
		}
		Said problem = dependencies(converted);
		if (problem != null) {
			throw new Stop(problem);
		}
		ProjectPath path = shader(shader, converted, bytes, name, names);
		return path != null
				? new Moved(shader.id(), shader.title(), path,
						converted.conversion().diagnostics())
				: null;
	}

	// The textures and generated shaders, each once. Return why one
	// could not be written, or null.
	private Said dependencies(Converted converted) {
		LegacyShaderConverter.Result conversion = converted.conversion();
		for (Map.Entry<ProjectPath, String> file :
				conversion.files().entrySet()) {
			ProjectPath path = file.getKey();
			if (path.equals(LegacyShaderConverter.SHADER) ||
					file.getValue().equals(written.get(path))) {
				continue;
			}
			Said problem = dependency(path, file.getValue().getBytes(
					StandardCharsets.UTF_8));
			if (problem != null) {
				return problem;
			}
			written.put(path, file.getValue());
		}
		for (TextureFile texture : conversion.textures()) {
			String identity = texture.cubemap() + " " + texture.name();
			ProjectPath path = texture.path();
			if (identity.equals(written.get(path))) {
				continue;
			}
			ProjectFiles.Read read = converted.files().read(path);
			if (!(read instanceof Content content)) {
				return read instanceof ProjectFiles.Failed failed
						? failed.said()
						: Said.of(Said.Kind.TEXTURE_GONE_FROM_LIBRARY,
								texture.name());
			}
			Said problem = dependency(path, content.bytes());
			if (problem != null) {
				return problem;
			}
			Texture row = textures.get(texture.name());
			// One read as the other kind has another picture.
			if (row != null && row.cube() == texture.cubemap() &&
					!note.hasTexture(row.id())) {
				between.run();
				if (!note.noteTexture(row.id(), path)) {
					return NOTE_FAILED;
				}
			}
			written.put(path, identity);
		}
		return null;
	}

	private Said dependency(ProjectPath path, byte[] bytes) {
		String revision = ProjectFiles.revision(bytes);
		between.run();
		ProjectStore.Change change = files.write(path, bytes, null);
		if (change instanceof Refused refused) {
			if (!exists(refused)) {
				return Said.of(Said.Kind.NOT_WRITTEN, path.toString(),
						refused.said());
			}
			// Kept as it is: the move's own, also when the user
			// changed it since, or another file with those bytes.
			if (revision.equals(note.file(path))) {
				return null;
			} else if (!holds(path, bytes)) {
				return Said.of(Said.Kind.OTHER_FILE_MOVE, path.toString());
			}
		}
		between.run();
		return revision.equals(note.file(path)) ||
				note.noteFile(revision, path) ? null : NOTE_FAILED;
	}

	// The name noted for the shader, or a new one noted now; null
	// when it cannot be noted.
	private String name(Shader shader, Naming names) {
		String name = note.name(shader.id());
		if (name == null) {
			name = names.unused(Naming.stem(shader.title(), untitled),
					ShaderLanguage.PASS);
			ProjectParseResult<ProjectPath> path = ProjectPath.parse(name);
			if (!path.isSuccess() || !path.value().toString().equals(name)) {
				name = names.unused(untitled, ShaderLanguage.PASS);
			}
			between.run();
			if (!note.noteName(shader.id(), name)) {
				return null;
			}
		}
		names.take(name);
		return name;
	}

	// Write the shader's file, picture and settings, and note it as
	// moved. Return its path, or null when that cannot be noted.
	private ProjectPath shader(Shader shader, Converted converted,
			byte[] bytes, String name, Naming names) {
		ProjectParseResult<ProjectPath> parsed = ProjectPath.parse(name);
		if (!parsed.isSuccess()) {
			throw new Stop(Said.of(Said.Kind.NOT_A_FILE_NAME, name));
		}
		ProjectPath path = parsed.value();
		between.run();
		ProjectStore.Change change = files.write(path, bytes, null);
		String revision = ProjectFiles.revision(bytes);
		if (change instanceof Refused refused) {
			if (!exists(refused)) {
				throw new Stop(Said.of(Said.Kind.NOT_WRITTEN,
						path.toString(), refused.said()));
			} else if (!holds(path, bytes)) {
				// A noted name is no proof that the file under it is
				// this shader: only its text is. Another file stays as
				// it is, and the shader gets another name.
				String next = names.unused(Naming.stem(shader.title(),
						untitled), ShaderLanguage.PASS);
				between.run();
				throw new Stop(note.noteName(shader.id(), next)
						? Said.of(Said.Kind.OTHER_SHADER, path.toString(), next)
						: NOTE_FAILED);
			}
		}
		between.run();
		if (stamp != null && shader.modified() > 0) {
			stamp.modified(path, shader.modified());
		}
		between.run();
		if (converted.thumbnail() != null && !previews.put(path,
				Previews.NOT_CAPTURED, converted.thumbnail())) {
			throw new Stop(Said.of(Said.Kind.PICTURE_OF_NOT_KEPT,
					path.toString()));
		}
		between.run();
		if (!settings.setQuality(path, shader.quality()) ||
				// One the library has stays: an id the preferences hold
				// may be of a database that is gone.
				(shader.id() == chosen.template() &&
						settings.template() == null &&
						!settings.setTemplate(path))) {
			throw new Stop(Said.of(Said.Kind.SETTINGS_OF_NOT_KEPT,
					path.toString()));
		}
		between.run();
		return note.noteMoved(shader.id(), name) ? path : null;
	}

	// What the library shows when it is first opened: the file of the
	// shader that was open last. Settled once, by the first run that
	// came this far; later ones leave the library as the user has it.
	private void select() {
		if (note.selected()) {
			return;
		} else if (selector != null && selector.shows()) {
			// The user was first, or an earlier run that died before
			// it could note this.
			between.run();
			note.noteSelected(0);
			return;
		}
		ProjectPath path = chosen.lastOpened() > 0
				? note.moved(chosen.lastOpened())
				: null;
		between.run();
		if (path == null || selector == null || selector.select(path)) {
			between.run();
			note.noteSelected(path != null ? chosen.lastOpened() : 0);
		}
	}

	private boolean holds(ProjectPath path, byte[] bytes) {
		return files.read(path) instanceof Content content &&
				Arrays.equals(content.bytes(), bytes);
	}

	private static boolean exists(Refused refused) {
		return refused.refusal() == ProjectStore.Refusal.EXISTS ||
				refused.refusal() == ProjectStore.Refusal.CONFLICT;
	}
}
