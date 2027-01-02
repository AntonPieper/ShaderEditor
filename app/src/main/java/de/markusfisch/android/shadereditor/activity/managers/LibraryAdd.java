package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.database.DataSource;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.navigation.Kept;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.DatabaseProjectFiles;
import de.markusfisch.android.shadereditor.project.FileTexts.Callback;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.Library;
import de.markusfisch.android.shadereditor.project.LibraryMove;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.PreprocessorScan;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.SourceText;
import de.markusfisch.android.shadereditor.project.legacy.KeptText;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyJson;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyProject;
import de.markusfisch.android.shadereditor.widget.SaidWords;
import de.markusfisch.android.shadereditor.widget.ShaderToySource;

/**
 * Makes a shader in the library from a text the app did not read from
 * a file of it: text another app shared, stored as it came when it
 * holds a host directive, else converted as the move converts, with its
 * textures, as is a copy of a shader that is still in the database, a
 * shader from ShaderToy as JSON, which becomes a folder with its
 * passes, and copies of files of a read-only folder, such as an
 * example. Call it on the main thread. What it hears after
 * it was destroyed goes to the one made after it, of the screen that
 * is made again: the shader asked for is shown and told there.
 */
public final class LibraryAdd {
	/** What becomes of a shader asked for. */
	public interface Listener {
		/** It is the file at path of the library, known by key. */
		void onAdded(@NonNull String key, @NonNull ProjectPath path);

		/**
		 * It is the copy at path of the library, known by key, of the file
		 * in the editor: shown, as the file it showed last, not tapped. What
		 * ran there runs already. Once it is shown, the text of the files
		 * copied is let go where it was at moment.
		 */
		void onCopied(@NonNull String key, @NonNull ProjectPath path,
				@NonNull OpenProject.Moment moment,
				@NonNull List<ProjectPath> copied);

		/** Tell message: it was not made, or what to know of it. */
		void onFailed(@NonNull String message);
	}

	private final Context context;
	// The screen, for a dialog.
	private final Context screen;
	private final Projects projects;
	private final DataSource database;
	private final Listener listener;
	// Copies made before that of the open shader, told with it.
	private int before;
	@Nullable
	private String beforeFailed;
	private boolean destroyed;
	// For a copy, what was copied, what runs and where the file in the
	// editor was.
	private record Place(@NonNull OpenProject.Moment moment,
			@NonNull List<ProjectPath> copied, @Nullable ProjectPath runs,
			@NonNull Document.Selection selection, @Nullable int[] state) {
	}

	// How a copy is made; done gets what became of it.
	private interface Copier {
		void copy(@NonNull Callback<Library.Copied> done);
	}

	// What a dialog says of a shader that was made.
	private record Notice(@NonNull String title, @NonNull String message) {
	}

	// The one of the screen in front, and what became of a shader
	// while there was none: the file made, what to say of it in a
	// dialog, or why there is none.
	@Nullable
	private static LibraryAdd current;
	// How many shaders asked for are not made yet, and whether one of
	// them is a copy: across screens, as they are made behind them.
	private static int asking;
	private static boolean copying;
	@Nullable
	private static ProjectPath lateAdded;
	@Nullable
	private static Notice lateNotice;
	@Nullable
	private static String lateFailed;

	public LibraryAdd(@NonNull Context context, @NonNull Projects projects,
			@NonNull DataSource database, @NonNull Listener listener) {
		this.context = context.getApplicationContext();
		this.screen = context;
		this.projects = projects;
		this.database = database;
		this.listener = listener;
		current = this;
	}

	/**
	 * Return whether a shader the screen before this one asked for is
	 * still to be shown: the start then shows no other file.
	 */
	public boolean awaits() {
		return asking > 0 || lateAdded != null;
	}

	/**
	 * Hear what became of a shader the screen before this one asked
	 * for, once this screen can show it.
	 */
	public void resume() {
		String failed = lateFailed;
		ProjectPath added = lateAdded;
		Notice notice = lateNotice;
		lateFailed = null;
		lateAdded = null;
		lateNotice = null;
		if (failed != null) {
			listener.onFailed(failed);
		}
		if (added != null) {
			show(added, null);
		}
		if (notice != null) {
			show(notice);
		}
	}

	/**
	 * Save a copy of paths of a read-only folder, with their texts at
	 * moment, in the library; entry, the file that runs, runs there as its
	 * copy, and shown, the file in the editor, is shown with the selection
	 * and editor state it had; see {@link Projects#saveCopy}. Files the
	 * library has already with other bytes are named. While a copy is
	 * made, another is not, and that is told. The file that runs keeps
	 * looks. Where entry is not to run, what ran goes on.
	 */
	public void saveCopy(@NonNull OpenProject.Moment moment,
			@NonNull ProjectPath entry, @NonNull ProjectPath shown,
			@NonNull List<ProjectPath> paths, @NonNull Projects.Looks looks,
			@NonNull Document.Selection selection, @Nullable int[] state,
			boolean run) {
		copy(moment, selection, state, run, done -> projects.saveCopy(moment,
				entry, shown, paths, looks, UniformTable.builtins(), done));
	}

	/**
	 * Save a copy of a shader somebody else made, in a folder of its own,
	 * see {@link Projects#saveWhole}: every file of its ZIP; about says who
	 * made it, name names it. Else as {@link #saveCopy}.
	 */
	public void saveCopy(@NonNull OpenProject.Moment moment,
			@NonNull ProjectPath entry, @NonNull ProjectPath shown,
			@NonNull String about, @NonNull String name,
			@NonNull Projects.Looks looks,
			@NonNull Document.Selection selection, @Nullable int[] state) {
		copy(moment, selection, state, true, done -> projects.saveWhole(moment,
				entry, shown, about, name, looks, UniformTable.builtins(),
				done));
	}

	/**
	 * Tell of the next copy together with copies made just before it, and
	 * why one of those was not made, or null.
	 */
	void alsoSaved(int copies, @Nullable String failed) {
		before = copies;
		beforeFailed = failed;
	}

	void notCopied(@NonNull Said problem) {
		tellCopies(0, null, context.getString(R.string.copy_not_saved,
				SaidWords.of(context, problem)));
	}

	// Once: a second message would take the place of the first. name is
	// that of the copy made now, problem what went wrong with it.
	private void tellCopies(int made, @Nullable String name,
			@Nullable String problem) {
		int copies = before + made;
		String said = copies == 0 ? "" : copies == 1 && name != null
				? context.getString(R.string.copy_saved_named, name)
				: context.getString(R.string.nav_copies_saved, copies);
		for (String why : new String[]{beforeFailed, problem}) {
			if (why != null) {
				said = said.isEmpty() ? why : said + ". " + why;
			}
		}
		before = 0;
		beforeFailed = null;
		if (!said.isEmpty()) {
			tell(said);
		}
	}

	// What becomes of it is told and shown by the screen in front, or the
	// next; its place in the editor only on this one.
	private void copy(@NonNull OpenProject.Moment moment,
			@NonNull Document.Selection selection, @Nullable int[] state,
			boolean run, @NonNull Copier start) {
		if (copying) {
			tellCopies(0, null, context.getString(R.string.copy_busy));
			return;
		}
		copying = true;
		start.copy(made -> {
			copying = false;
			if (made.runs() == null) {
				notCopied(made.problem());
				return;
			} else if (made.problem() != null) {
				// The copy is there; its quality or limit not.
				tellCopies(before > 0 ? 1 : 0, null, context.getString(
						R.string.library_not_kept,
						SaidWords.of(context, made.problem())));
			}
			// The copy is opened as it is made.
			if (run) {
				projects.noteOpened(projects.libraryKey(), made.runs(), null);
			}
			show(made.shown(), new Place(moment, made.copied(),
					run ? made.runs() : null, selection, state));
			if (made.problem() == null) {
				saved(made.runs());
			}
			if (!made.kept().isEmpty()) {
				kept(made.kept());
			}
		});
	}

	/**
	 * Save a copy of whole, a shader somebody else made or an example, in
	 * the library, see {@link Projects#copy}, and show it running. While a
	 * copy is made, another is not, and that is told.
	 */
	public void saveWhole(@NonNull Projects.Whole whole) {
		if (copying) {
			listener.onFailed(context.getString(R.string.copy_busy));
			return;
		}
		copying = true;
		projects.copy(whole, UniformTable.builtins(), made -> {
			copying = false;
			if (made.path() == null) {
				notCopied(made.problem());
			} else {
				if (made.problem() != null) {
					tell(context.getString(R.string.library_not_kept,
							SaidWords.of(context, made.problem())));
				}
				projects.noteOpened(projects.libraryKey(), made.path(), null);
				show(made.path(), null);
				if (made.problem() == null) {
					saved(made.path());
				}
			}
		});
	}

	private void saved(@NonNull ProjectPath copy) {
		tellCopies(1, Kept.of(projects.libraryKey()).called(copy.toString(),
				null), null);
	}

	/**
	 * Make a shader of text another app shared or opened, named after
	 * name when there is one. A shader from ShaderToy as JSON, told by
	 * what the text is and not by its name, becomes a folder with its
	 * passes. ShaderToy's form of one tab is wrapped in a main(). A text
	 * with a host directive is a shader of today and is stored as it is;
	 * one without is of the database's form and converted. A text with a
	 * name came from a link: opened again, the file or folder it made is
	 * shown while that still holds the same.
	 */
	public void addShared(@Nullable String name, @NonNull String text) {
		if (ShaderToyJson.recognizes(text)) {
			importShaderToy(text, name != null);
			return;
		}
		ShaderToyProject.Tab tab = ShaderToySource.tab(text);
		String shader = tab != null ? tab.text() : text;
		if (tab == null && !holdsHostDirective(shader)) {
			add(name, shader, 1f, null, name != null);
			return;
		}
		++asking;
		String untitled = context.getString(R.string.nav_untitled);
		projects.onLibrary(library -> {
			Library.Created there = name != null
					? library.same(name, untitled, shader)
					: null;
			return there != null
					? there
					: library.addAsIs(name, untitled, shader);
		}, problem -> new Library.Created(null, problem), this::made);
	}

	// One in a comment or in a macro's text is none.
	private static boolean holdsHostDirective(String text) {
		List<String> lines = SourceText.lines(
				text.replace("\r\n", "\n").replace('\r', '\n'));
		for (PreprocessorScan.Directive d :
				PreprocessorScan.scan(lines, null).directives()) {
			if (d.kind() == PreprocessorScan.Kind.PRAGMA &&
					HostDirective.readsAsHost(d.argument())) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Make a folder of the shader that text is in ShaderToy's JSON,
	 * see {@link #importShaderToy(String, String, Callback)}, and show
	 * its running shader. What was not carried over is listed in a
	 * dialog; a text that is no shader makes nothing, and why is told.
	 */
	public void importShaderToy(@NonNull String text) {
		importShaderToy(text, false);
	}

	private void importShaderToy(@NonNull String text, boolean linked) {
		++asking;
		importShaderToy(text,
				context.getString(R.string.shadertoy_untitled), linked, made -> {
					--asking;
					if (made.path() == null) {
						tell(context.getString(
								R.string.shadertoy_not_imported,
								SaidWords.of(context, made.problem())));
						return;
					}
					added(made.path());
					if (!made.warnings().isEmpty()) {
						StringBuilder list = new StringBuilder();
						for (Said warning : made.warnings()) {
							list.append("\n\n\u2022 ")
									.append(SaidWords.of(context, warning));
						}
						notice(new Notice(context.getString(
								R.string.shadertoy_imported),
								context.getString(
										R.string.shadertoy_not_carried_over,
										list)));
					}
				});
	}

	/**
	 * Make a shader of text, titled title, null for none, with quality
	 * and picture, a PNG or null.
	 */
	public void add(@Nullable String title, @NonNull String text,
			float quality, @Nullable byte[] picture) {
		add(title, text, quality, picture, false);
	}

	private void add(@Nullable String title, @NonNull String text,
			float quality, @Nullable byte[] picture, boolean linked) {
		++asking;
		addShader(database, UniformTable.builtins().names(), title,
				context.getString(R.string.nav_untitled), text, quality,
				picture, linked, this::made);
	}

	/** As {@link #add}, of one Save a copy is asked for: said as such. */
	void addCopy(@Nullable String title, @NonNull String text,
			float quality) {
		++asking;
		addShader(database, UniformTable.builtins().names(), title,
				context.getString(R.string.nav_untitled), text, quality,
				null, false, this::madeCopy);
	}

	private void madeCopy(@NonNull Library.Created made) {
		--asking;
		if (made.path() == null) {
			failed(made.problem());
			return;
		}
		tellCopies(1, made.path().getFileName(), made.problem() != null
				? context.getString(R.string.library_not_kept,
						SaidWords.of(context, made.problem()))
				: null);
		added(made.path());
	}

	private void made(@NonNull Library.Created made) {
		--asking;
		if (made.path() == null) {
			failed(made.problem());
			return;
		}
		if (made.problem() != null) {
			// The file is there; its quality or picture not.
			tell(context.getString(
					R.string.library_not_kept,
					SaidWords.of(context, made.problem())));
		}
		added(made.path());
	}

	// The library learns of the file as of one made elsewhere, then
	// shows it; once this screen is gone, the next one does.
	private void show(@NonNull ProjectPath path, @Nullable Place place) {
		projects.openLibrary(opened -> {
			OpenProject project = opened.project();
			String key = opened.id();
			if (destroyed) {
				added(path);
				return;
			} else if (project == null || key == null) {
				failed(opened.problem());
				return;
			}
			// The screen before may let it go meanwhile.
			project.hold();
			project.refresh(reread -> {
				if (destroyed) {
					added(path);
					project.close();
				} else if (place != null) {
					project.takeCopy(place.runs(), path, place.selection(),
							place.state(), () -> {
								if (destroyed) {
									added(path);
								} else {
									listener.onCopied(key, path, place.moment(),
											place.copied());
								}
								project.close();
							});
				} else {
					listener.onAdded(key, path);
					project.close();
				}
			});
		});
	}

	public void destroy() {
		destroyed = true;
		if (current == this) {
			current = null;
		}
	}

	// The file was made: the screen in front shows it, or the next.
	void added(@NonNull ProjectPath path) {
		LibraryAdd front = destroyed ? current : this;
		if (front != null) {
			front.show(path, null);
		} else {
			lateAdded = path;
		}
	}

	// A dialog, not a bottom message: the copy may fail to compile
	// against a kept file right away, and that message must not hide
	// why.
	private void kept(@NonNull List<ProjectPath> kept) {
		StringBuilder files = new StringBuilder();
		for (ProjectPath path : kept) {
			files.append("\n").append(path);
		}
		notice(new Notice(context.getString(R.string.copy_saved),
				context.getString(R.string.copy_kept, files)));
	}

	private void show(@NonNull Notice notice) {
		new MaterialAlertDialogBuilder(screen)
				.setTitle(notice.title())
				.setMessage(notice.message())
				.setPositiveButton(android.R.string.ok, null)
				.show();
	}

	// What is to be said of a shader is said by the screen in front,
	// or the next.
	private void notice(@NonNull Notice notice) {
		LibraryAdd front = destroyed ? current : this;
		if (front != null) {
			front.show(notice);
		} else {
			lateNotice = notice;
		}
	}

	private void failed(@Nullable Said problem) {
		tell(context.getString(R.string.library_not_added,
				problem != null ? SaidWords.of(context, problem) : ""));
	}

	// Never dropped: the screen in front says it, or the next.
	private void tell(@NonNull String message) {
		LibraryAdd front = destroyed ? current : this;
		if (front != null) {
			front.listener.onFailed(message);
		} else {
			lateFailed = message;
		}
	}

	/**
	 * Make a new shader in the library from the text of a shader as the
	 * database held it, on the queue: a copy of a shader that is still
	 * in the database, or text another app shared that has no host
	 * directive. It
	 * is converted as the move converts, with the textures it reads
	 * from the database's textures: see {@link Library#add}. done gets
	 * its path, or why it was not made, and what of its quality and
	 * picture could not be kept. To show it, as for
	 * {@link Projects#newShader}.
	 *
	 * @param reserved the names of the builtin uniforms
	 * @param title    its title, null for none
	 * @param untitled the stem of the name of a shader without a title
	 * @param picture  its picture as a PNG, or null
	 */
	private void addShader(@NonNull DataSource database,
			@NonNull Set<String> reserved, @Nullable String title,
			@NonNull String untitled, @NonNull String text, float quality,
			@Nullable byte[] picture, boolean linked,
			@NonNull Callback<Library.Created> done) {
		projects.onLibrary(library -> {
			DatabaseProjectFiles files = DatabaseProjectFiles.convert(
					database.texture, text, ProjectLimits.DEFAULT,
					reserved);
			KeptText.Kept kept = KeptText.of(text, files.conversion());
			LibraryMove.Converted converted = new LibraryMove.Converted(
					files.conversion(), kept.shader(), kept.loss(), files,
					picture);
			Library.Created there = linked && converted.text() != null
					? library.same(title, untitled, converted)
					: null;
			return there != null
					? there
					: library.add(title, untitled, converted, quality);
		}, problem -> new Library.Created(null, problem), done);
	}

	/**
	 * What became of a shader from ShaderToy: the path of its running
	 * shader in the library, or null with why it was not imported,
	 * its title, and what the import did not carry over.
	 */
	private record Imported(ProjectPath path, String name,
			List<Said> warnings, Said problem) {
	}

	/**
	 * Make a folder in the library from text, a shader in ShaderToy's
	 * JSON, on the queue, where it is read, converted and written: see
	 * {@link ShaderToyProject} and {@link Library#addFolder}. To show
	 * it, as for {@link Projects#newShader}.
	 *
	 * @param untitled the name of the folder of a shader without a title
	 */
	private void importShaderToy(@NonNull String text,
			@NonNull String untitled, boolean linked,
			@NonNull Callback<Imported> done) {
		projects.onLibrary(library -> {
			ShaderToyProject.Converted converted =
					ShaderToyProject.ofJson(text);
			if (converted.refusal() != null) {
				return new Imported(null, converted.name(), List.of(),
						converted.refusal());
			}
			Library.Created there = linked
					? library.sameFolder(converted.name(), untitled,
							converted.files(), ShaderToyProject.ENTRY)
					: null;
			Library.Created created = there != null
					? there
					: library.addFolder(converted.name(), untitled,
							converted.files(), ShaderToyProject.ENTRY);
			return new Imported(created.path(), converted.name(),
					converted.warnings(), created.problem());
		}, problem -> new Imported(null, null, List.of(),
				Said.told(problem)), done);
	}
}
