package de.markusfisch.android.shadereditor.fragment;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.provider.DocumentsContract;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.preference.Preference;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.BuildConfig;
import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.database.DataRecords;
import de.markusfisch.android.shadereditor.database.DataSource;
import de.markusfisch.android.shadereditor.navigation.Kept;
import de.markusfisch.android.shadereditor.project.FileTexts.Callback;
import de.markusfisch.android.shadereditor.project.Leftovers;
import de.markusfisch.android.shadereditor.project.Library;
import de.markusfisch.android.shadereditor.project.MoveNote;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectSessions;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Locator;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.SaidWords;

/**
 * Where the shaders are files, the settings export the library as one
 * zip and import such a zip, or a database backup of an older build,
 * told by what the file is and not by its name. While one runs, no
 * other is started, across screens. What it did is always told: by
 * the settings screen in front, with its lists, or by a notice of the
 * system when there is none.
 */
public final class LibraryBackup {
	/** The settings screen this is part of. */
	interface Host {
		/** Import uri, a database of an older build, as before. */
		void importDatabase(@NonNull Uri uri);

		/** Whether one runs has changed: see {@link #running}. */
		void onRunning();
	}

	private static final Executor READING =
			Executors.newSingleThreadExecutor();
	private static final Handler MAIN = new Handler(Looper.getMainLooper());
	// The system's provider of the Downloads folder.
	private static final String DOWNLOADS =
			"com.android.providers.downloads.documents";
	private static final byte[] SQLITE = "SQLite format 3\u0000".getBytes(
			StandardCharsets.US_ASCII);
	// Made off the main thread: making it reads the disk.
	private static Projects projects;
	private static boolean running;
	// The one of the settings screen in front.
	@Nullable
	private static LibraryBackup front;
	// The screen there is outside the settings.
	@NonNull
	private static WeakReference<Activity> screen = new WeakReference<>(null);
	// The dialog's words until it is answered: a screen that is turned
	// takes its dialog with it, and the next one shows them again.
	@Nullable
	private static Told untold;
	// What was last put on a screen, and on which.
	@Nullable
	private static Told onScreen;
	@NonNull
	private static WeakReference<Activity> askedOn = new WeakReference<>(null);

	// opens: what a button Open shows, or null.
	private record Told(@Nullable String title, @NonNull String message,
			@Nullable ProjectPath opens) {
	}

	// Told after an import, from wherever it was started: the drawer of
	// the screen there is.
	@Nullable
	private static Runnable imported;
	// Opens a file of the library on the screen that set it.
	@Nullable
	private static Callback<ProjectPath> opener;
	@NonNull
	private static WeakReference<Activity> opensOn = new WeakReference<>(null);

	private final Fragment fragment;
	// Of the app.
	private final Context context;
	private final DataSource database;
	private final Host host;
	private final ActivityResultLauncher<String> create;
	private final ActivityResultLauncher<Intent> pick;

	/** Make it in the fragment's onCreate: it asks for results. */
	LibraryBackup(@NonNull Fragment fragment, @NonNull DataSource database,
			@NonNull Host host) {
		this.fragment = fragment;
		this.context = fragment.requireContext().getApplicationContext();
		this.database = database;
		this.host = host;
		create = fragment.registerForActivityResult(
				new ActivityResultContracts.CreateDocument("application/zip") {
					// In Downloads, unless the user goes elsewhere: the
					// dialog opens where it was used last otherwise.
					@NonNull
					@Override
					public Intent createIntent(@NonNull Context context,
							@NonNull String input) {
						Intent intent = super.createIntent(context, input);
						if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
							intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI,
									DocumentsContract.buildDocumentUri(
											DOWNLOADS, "downloads"));
						}
						return intent;
					}
				},
				uri -> {
					if (uri != null) {
						export(uri);
					}
				});
		pick = fragment.registerForActivityResult(
				new ActivityResultContracts.StartActivityForResult(),
				result -> {
					Intent data = result.getData();
					if (result.getResultCode() == Activity.RESULT_OK &&
							data != null && data.getData() != null) {
						read(context, data.getData(), true);
					}
				});
		front = this;
		MAIN.post(LibraryBackup::showUntold);
	}

	void destroy() {
		if (front == this) {
			front = null;
		}
	}

	/**
	 * Tell listener from now on that the library has imported files, and
	 * on activity, the screen there is, what an import did, also one that
	 * was not answered on the screen before.
	 */
	public static void setOnImported(@NonNull Activity activity,
			@NonNull Runnable listener) {
		setOnImported(activity, listener, null);
	}

	/** The same, where open shows a file of the library there. */
	public static void setOnImported(@NonNull Activity activity,
			@NonNull Runnable listener, @Nullable Callback<ProjectPath> open) {
		imported = listener;
		opener = open;
		opensOn = new WeakReference<>(activity);
		screen = new WeakReference<>(activity);
		MAIN.post(LibraryBackup::showUntold);
	}

	/** No longer, unless another took its place. */
	public static void removeOnImported(@NonNull Runnable listener) {
		if (imported == listener) {
			imported = null;
			opener = null;
		}
	}

	/** Return whether an export or an import of the library runs. */
	static boolean running() {
		return running;
	}

	/** Make the two rows of the database those of the library. */
	void wire(@NonNull Preference importRow, @NonNull Preference exportRow) {
		exportRow.setTitle(R.string.export_library);
		exportRow.setSummary(R.string.export_library_summary);
		exportRow.setOnPreferenceClickListener(preference -> {
			try {
				create.launch("ShaderEditor-library-" + new SimpleDateFormat(
						"yyyy-MM-dd", Locale.US).format(new Date()) + ".zip");
			} catch (ActivityNotFoundException e) {
				tell(context, null,
						context.getString(R.string.library_no_chooser), null);
			}
			return true;
		});
		importRow.setTitle(R.string.import_library);
		importRow.setSummary(R.string.import_library_summary);
		importRow.setOnPreferenceClickListener(preference -> {
			pick.launch(chooser(context));
			return true;
		});
	}

	/** The system's chooser of a file to import. */
	@NonNull
	public static Intent chooser(@NonNull Context context) {
		Intent choose = new Intent(Intent.ACTION_GET_CONTENT);
		// A database is offered as application/octet-stream by
		// most apps, and a zip often is as well.
		choose.setType("*/*");
		choose.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
				"application/zip",
				"application/x-zip-compressed",
				"application/x-sqlite3",
				"application/vnd.sqlite3",
				"application/octet-stream"
		});
		choose.addCategory(Intent.CATEGORY_OPENABLE);
		return Intent.createChooser(choose,
				context.getString(R.string.import_library));
	}

	/**
	 * Import uri, picked in {@link #chooser}, as the settings do; what
	 * it did is told on activity while no settings screen is in front.
	 */
	public static void importFile(@NonNull Activity activity,
			@NonNull Uri uri) {
		screen = new WeakReference<>(activity);
		read(activity.getApplicationContext(), uri, false);
	}

	private void export(@NonNull Uri uri) {
		ContentResolver resolver = context.getContentResolver();
		begin(context, projects -> exportLibrary(projects, database,
				BuildConfig.VERSION_NAME,
				() -> resolver.openOutputStream(uri), exported -> {
					Library.Exported written = exported.written();
					if (written.problem() != null) {
						// What was begun is of no use.
						READING.execute(() -> {
							try {
								DocumentsContract.deleteDocument(resolver,
										uri);
							} catch (Exception e) {
								// It stays, as the reason says.
							}
						});
						end(context, context.getString(R.string.export_library),
								context.getString(
										R.string.library_not_exported,
										SaidWords.of(context,
												written.problem())), null);
						return;
					}
					StringBuilder more = new StringBuilder();
					count(context, more, R.string.library_exported_unmoved,
							exported.unmoved());
					count(context, more, R.string.library_exported_unsaved,
							exported.unsaved());
					count(context, more, R.string.library_hidden_left_out,
							written.hidden());
					end(context, context.getString(R.string.export_library),
							context.getString(R.string.library_exported,
									written.files()), more.toString());
				}));
	}

	// Tell what uri is by its first bytes, and import it as that. A
	// database is imported only by the settings, which ask for it.
	private static void read(@NonNull Context context, @NonNull Uri uri,
			boolean settings) {
		ContentResolver resolver = context.getContentResolver();
		READING.execute(() -> {
			byte[] head = new byte[SQLITE.length];
			int count = 0;
			String problem = null;
			try (InputStream in = resolver.openInputStream(uri)) {
				for (int n; in != null && count < head.length && (n =
						in.read(head, count, head.length - count)) > -1; ) {
					count += n;
				}
			} catch (IOException | RuntimeException e) {
				problem = SaidWords.of(context, Said.caught(e));
			}
			boolean zip = count > 1 && head[0] == 'P' && head[1] == 'K';
			boolean sqlite = count == SQLITE.length &&
					Arrays.equals(head, SQLITE);
			String unread = problem;
			// A ZIP of anything else is refused before it is unpacked.
			Said refused = zip ? Projects.refusal(resolver, uri) : null;
			String name = refused != null
					? Projects.displayName(resolver, uri) : null;
			MAIN.post(() -> {
				LibraryBackup shown = front;
				if (refused != null) {
					tell(context, context.getString(R.string.import_library),
							context.getString(R.string.nav_not_unpacked,
									name != null ? name
											: uri.getLastPathSegment(),
									SaidWords.of(context, refused)), null);
				} else if (zip) {
					take(context, uri);
				} else if (sqlite && !settings) {
					tell(context, context.getString(R.string.import_library),
							context.getString(
									R.string.library_database_in_settings),
							null);
				} else if (sqlite && shown != null &&
						shown.fragment.isAdded()) {
					shown.host.importDatabase(uri);
				} else {
					String reason = unread != null ? unread
							: context.getString(sqlite
									? R.string.library_left
									: R.string.library_unknown);
					tell(context, context.getString(R.string.import_library),
							context.getString(R.string.library_not_imported,
									reason), null);
				}
			});
		});
	}

	private static void take(@NonNull Context context, @NonNull Uri uri) {
		ContentResolver resolver = context.getContentResolver();
		String title = context.getString(R.string.import_library);
		begin(context, projects -> importLibrary(projects,
				new File(Leftovers.staging(context),
						Process.myPid() + "-library"),
				() -> resolver.openInputStream(uri), imported -> {
					if (imported.problem() != null) {
						end(context, title, context.getString(
								R.string.library_not_imported,
								SaidWords.of(context, imported.problem())),
								null);
						return;
					}
					if (LibraryBackup.imported != null) {
						LibraryBackup.imported.run();
					}
					StringBuilder more = new StringBuilder();
					if (!imported.renamed().isEmpty()) {
						StringBuilder list = new StringBuilder();
						for (Map.Entry<ProjectPath, ProjectPath> renamed :
								imported.renamed().entrySet()) {
							list.append('\n').append(renamed.getKey())
									.append(" → ")
									.append(renamed.getValue());
						}
						more.append("\n\n").append(context.getString(
								R.string.library_imported_renamed, list));
					}
					if (!imported.kept().isEmpty()) {
						StringBuilder list = new StringBuilder();
						for (ProjectPath kept : imported.kept()) {
							list.append('\n').append(kept);
						}
						more.append("\n\n").append(context.getString(
								R.string.library_imported_kept, list));
					}
					count(context, more, R.string.library_hidden_skipped,
							imported.hidden());
					if (imported.unkept()) {
						more.append("\n\n").append(context.getString(
								R.string.library_qualities_not_kept));
					}
					// A dialog also with nothing more to say: a line is
					// gone before one looks again after a long import.
					// One shader and nothing else is named, and offered.
					ProjectPath one = imported.files() == 0 &&
							imported.there() == 0 ? imported.shader() : null;
					String first = one != null
							? context.getString(
									R.string.library_imported_named,
									Kept.of(projects.libraryKey()).called(
											one.toString(), null))
							: context.getString(R.string.library_imported,
									imported.shaders(), imported.files(),
									imported.there());
					end(context, title, first,
							more.length() > 0 ? more.toString() : null, one);
				}));
	}

	private static void count(@NonNull Context context,
			@NonNull StringBuilder more, int text, int count) {
		if (count > 0) {
			more.append("\n\n").append(context.getString(text, count));
		}
	}

	private interface Work {
		void with(@NonNull Projects projects);
	}

	private static void begin(@NonNull Context context, @NonNull Work work) {
		if (running) {
			return;
		}
		running = true;
		LibraryBackup shown = front;
		if (shown != null) {
			shown.host.onRunning();
		}
		READING.execute(() -> {
			Projects made;
			synchronized (LibraryBackup.class) {
				if (projects == null) {
					projects = new Projects(context);
				}
				made = projects;
			}
			MAIN.post(() -> work.with(made));
		});
	}

	private static void end(@NonNull Context context, @NonNull String title,
			@NonNull String first, @Nullable String more) {
		end(context, title, first, more, null);
	}

	private static void end(@NonNull Context context, @NonNull String title,
			@NonNull String first, @Nullable String more,
			@Nullable ProjectPath opens) {
		running = false;
		LibraryBackup shown = front;
		if (shown != null) {
			shown.host.onRunning();
		}
		tell(context, title, first, more, opens);
	}

	// One plain sentence is a line at the bottom. A failure, which
	// names its reason, and a result with more to say are a dialog:
	// a line at the bottom is cut after its second line. Without a
	// screen, the first sentence as a notice of the system; a dialog's
	// words then wait for the next screen.
	private static void tell(@NonNull Context context, @Nullable String title,
			@NonNull String first, @Nullable String more) {
		tell(context, title, first, more, null);
	}

	private static void tell(@NonNull Context context, @Nullable String title,
			@NonNull String first, @Nullable String more,
			@Nullable ProjectPath opens) {
		if (opens == null && more != null && more.isEmpty()) {
			Activity activity = present();
			if (activity != null) {
				Message.show(activity, first);
				return;
			}
		} else {
			untold = new Told(title, first + (more != null ? more : ""),
					opens);
			if (showUntold()) {
				return;
			}
		}
		Toast.makeText(context, first, Toast.LENGTH_LONG).show();
	}

	// The screen something can be shown on now.
	@Nullable
	private static Activity present() {
		LibraryBackup shown = front;
		Activity activity = shown != null && shown.fragment.isAdded()
				? shown.fragment.requireActivity() : null;
		if (activity == null || activity.isFinishing() ||
				activity.isDestroyed()) {
			activity = screen.get();
		}
		return activity == null || activity.isFinishing() ||
				activity.isDestroyed() ? null : activity;
	}

	// Whether what waits to be answered is on a screen.
	private static boolean showUntold() {
		Told told = untold;
		Activity activity = told != null ? present() : null;
		if (activity == null) {
			return false;
		}
		if (told != onScreen || activity != askedOn.get()) {
			onScreen = told;
			askedOn = new WeakReference<>(activity);
			MaterialAlertDialogBuilder dialog = new MaterialAlertDialogBuilder(
					activity);
			Callback<ProjectPath> open = opener;
			if (told.opens() != null && open != null &&
					activity == opensOn.get()) {
				dialog.setNeutralButton(R.string.nav_open, (d, which) ->
						open.done(told.opens()));
			}
			dialog.setTitle(told.title())
					.setMessage(told.message())
					.setPositiveButton(android.R.string.ok, null)
					.setOnDismissListener(closed -> {
						if (untold == told) {
							untold = null;
						}
					})
					.show();
		}
		return true;
	}

	/** Where an export is written to, opened on the queue. */
	private interface Output {
		OutputStream open() throws IOException;
	}

	/** Where an import is read from, opened on the queue. */
	private interface Input {
		InputStream open() throws IOException;
	}

	/**
	 * What an export of the library did, see {@link Library.Exported},
	 * and what is not in it: how many of its files have text that is
	 * not saved, which were written as saved last, and how many
	 * shaders are still in the database.
	 */
	private record Exported(Library.Exported written, int unsaved,
			int unmoved) {
	}

	/**
	 * Write the library as one zip to output, on the queue, so that
	 * nothing changes a file between two that are written: see
	 * {@link Library#export}. The database is only read. With a
	 * problem, what output holds is of no use.
	 *
	 * @param app the version of the app
	 */
	private static void exportLibrary(@NonNull Projects projects,
			@NonNull DataSource database, @NonNull String app,
			@NonNull Output output, @NonNull Callback<Exported> done) {
		projects.onLibrary(library -> {
			Library.Exported written = null;
			try (OutputStream out = output.open()) {
				written = out != null
						? library.export(app, System.currentTimeMillis(),
								out)
						: new Library.Exported(0, 0,
								Said.of(Said.Kind.NOT_OPENED_FILE));
			} catch (IOException e) {
				written = new Library.Exported(0, 0, e.getMessage() != null
						? Said.of(Said.Kind.FILE_NOT_WRITTEN_SAYS,
								Said.words(e))
						: Said.of(Said.Kind.FILE_NOT_WRITTEN));
			}
			if (written.problem() != null) {
				return new Exported(written, 0, 0);
			}
			ProjectSessions sessions = projects.sessions();
			Locator locator = projects.libraryLocator();
			String id = locator != null ? sessions.find(locator) : null;
			MoveNote note = library.note();
			// The move could not note it where the storage is full.
			note.of(database.id());
			int unmoved = 0;
			for (DataRecords.ShaderRow row :
					database.shader.getShaderRows()) {
				unmoved += note.wasMoved(row.id()) ? 0 : 1;
			}
			for (DataRecords.TextureRow row :
					database.texture.getTextureRows()) {
				unmoved += note.hasTexture(row.id()) ? 0 : 1;
			}
			return new Exported(written, id != null
					? sessions.unsaved(id).size()
					: 0, unmoved);
		}, problem -> new Exported(new Library.Exported(0, 0,
				Said.told(problem)), 0, 0), done);
	}

	/**
	 * Add the files of the zip input gives to the library, on the
	 * queue: see {@link Library#take}. It only adds, and an archive
	 * that is not good as a whole adds nothing. The library's project
	 * sees the new files once it looks again, as with any change made
	 * elsewhere: {@link OpenProject#refresh}.
	 */
	private static void importLibrary(@NonNull Projects projects,
			@NonNull File staging, @NonNull Input input,
			@NonNull Callback<Library.Imported> done) {
		projects.onLibrary(library -> {
			Library.Imported taken = null;
			try (InputStream in = input.open()) {
				taken = in != null
						? library.take(in, staging)
						: Library.Imported.refused(
								Said.of(Said.Kind.NOT_OPENED_FILE));
			} catch (IOException e) {
				// What was read whole is not undone by its close.
				if (taken == null) {
					taken = Library.Imported.refused(e.getMessage() != null
							? Said.of(Said.Kind.NOT_READ_FILE, Said.words(e))
							: Said.of(Said.Kind.CANNOT_BE_READ));
				}
			}
			return taken;
		}, problem -> Library.Imported.refused(Said.told(problem)), done);
	}
}
