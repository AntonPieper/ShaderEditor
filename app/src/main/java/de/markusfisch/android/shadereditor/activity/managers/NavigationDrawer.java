package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.Menu;
import android.view.View;

import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.util.Consumer;
import androidx.core.util.Supplier;
import androidx.core.view.MenuCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.git.GitFeature;
import de.markusfisch.android.shadereditor.adapter.NavigationAdapter;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.fragment.LibraryBackup;
import de.markusfisch.android.shadereditor.markdown.MarkdownRender;
import de.markusfisch.android.shadereditor.community.Catalog;
import de.markusfisch.android.shadereditor.community.CommunityShaders;
import de.markusfisch.android.shadereditor.community.Index;
import de.markusfisch.android.shadereditor.navigation.Aligned;
import de.markusfisch.android.shadereditor.navigation.Chosen;
import de.markusfisch.android.shadereditor.navigation.CodeSearch;
import de.markusfisch.android.shadereditor.navigation.Contents;
import de.markusfisch.android.shadereditor.navigation.Crumb;
import de.markusfisch.android.shadereditor.navigation.Face;
import de.markusfisch.android.shadereditor.navigation.Explore;
import de.markusfisch.android.shadereditor.navigation.FolderChoice;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.LastOpened;
import de.markusfisch.android.shadereditor.navigation.Kept;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.Notice;
import de.markusfisch.android.shadereditor.navigation.OpenedFrom;
import de.markusfisch.android.shadereditor.navigation.Others;
import de.markusfisch.android.shadereditor.navigation.Readme;
import de.markusfisch.android.shadereditor.navigation.Recent;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Source;
import de.markusfisch.android.shadereditor.navigation.Tap;
import de.markusfisch.android.shadereditor.project.LibraryMove;
import de.markusfisch.android.shadereditor.project.HalfUpdate;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.Previews;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectSessions;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;
import de.markusfisch.android.shadereditor.project.Unzip;
import de.markusfisch.android.shadereditor.project.ZipFound;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.Shot;
import de.markusfisch.android.shadereditor.view.MenuFocus;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.MarkdownView;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.NewSheet;
import de.markusfisch.android.shadereditor.widget.ReadmeSheet;
import de.markusfisch.android.shadereditor.widget.SaidWords;

/**
 * The list of all shaders as one column of levels, with what its rows and
 * folders do. It shows what a source lists and hands taps back to that
 * source. {@link PagePanel} holds it on the screen.
 */
public class NavigationDrawer implements ShaderList {
	// The message that offers to undo and what ends with it, and the one
	// watcher that sees to it while the screen is left.
	@Nullable
	private Snackbar offerBar;
	private Snackbar.Callback offerEnds;
	private boolean offerUnseen;
	private DefaultLifecycleObserver offerWatcher;
	public interface Host extends ImageSheets.Editor {
		/** Goes to where word stands in the file just opened, to find on. */
		void onLand(@NonNull String key, @NonNull ProjectPath path, int line,
				int column, @NonNull String word);

		/**
		 * Open the file at path of the folder or single file opened
		 * before with key in the editor; return whether it is being
		 * opened.
		 */
		boolean onOpenFile(@NonNull String key, @NonNull ProjectPath path,
				boolean single, @Nullable Bundle from,
				@Nullable OpenedFrom list);

		/** What was opened was read again. */
		void onOpenedRead();

		/**
		 * What the folders hold was read: a file may be called as its
		 * folder now, or no longer.
		 */
		void onNamesRead();

		/** Open a file, as one just made in a folder, to write in. */
		void onOpenMade(@NonNull String key, @NonNull ProjectPath path);

		/** Show the file at path of key; what runs stays. */
		void onShowFile(@NonNull String key, @NonNull ProjectPath path);

		/** A conflict is to be seen in the code: what lies over it goes. */
		void onDecide();

		/** The picture reads other files than before. */
		void onPicture();

		/** Compare the folder at path of key, a copy, with its library. */
		void onCompareLibrary(@NonNull String key, @NonNull String path);

		/** Open the shader of the database with id, which was not moved. */
		void onOpenShader(long id);

		/** See {@link FolderActions.Host#written}. */
		void written(@NonNull Runnable then);

		/** The drawer begins to open over what the editor shows. */
		void onOpening();

		/** The drawer has closed: the editor is seen again. */
		void onClosed();

		/**
		 * Shows no file in place of the one open; returns that one, or
		 * null where no file of a folder is open.
		 */
		@Nullable
		Closed onCloseOpen();

		/** Try once more to open the library. */
		void onOpenLibrary();

		/** See ZipOpening.Host.onState(). */
		void onTakeState(@NonNull Unzip zip, @NonNull Runnable done);

		/** Choose what to share of folder of key, null for all of it. */
		void onShareFolder(@NonNull String key,
				@Nullable ProjectPath folder);

		/** Share what is at paths of key, called name. */
		void onShare(@NonNull String key, @NonNull List<ProjectPath> paths,
				@NonNull String name);

		/** What runs is to be built again, though no text changed. */
		void onReadOtherwise();

		/** Whether something lies over the code and what is at its foot. */
		boolean isCodeCovered();

		void onSettings();

		/** Save a copy of the shader open, of what the editor shows. */
		void onSaveCopyOfOpen(int before, @Nullable String failed);

		/**
		 * Save a copy of the open shader, with the file at path, among
		 * the own shaders.
		 */
		void onCopyElsewhere(@NonNull ProjectPath path);

		/** List where to go in the file in the editor. */
		void onGoTo();

		/** What folds the file in the editor, or null without functions. */
		@Nullable
		Act folds();

		/** As Choosing.Host.wallpaper. */
		void onWallpaper(@NonNull View button, @NonNull Projects.Whole whole,
				@NonNull Runnable taken);

		/** Save a copy of whole or share it, never the shader open. */
		void onWhole(@NonNull OpenItem.Action action,
				@NonNull Projects.Whole whole);
	}

	/** A file that was closed: the one at path of key. */
	public record Closed(@NonNull String key, @NonNull ProjectPath path) {
	}

	private static final String STATE = "navigation_drawer";
	private boolean destroyed;
	private static final String NEW = "new";
	private static final String NEW_IN = "new_in";
	private static final String NEW_READS = "new_reads";
	private static final String CHOOSER = "chooser";
	private static final String ZIP = "zip";
	private static final String README = "readme";
	private static final String ALIGNED_IN = "aligned_in";
	private static final String ALIGNED = "aligned";
	private static final String README_PATH = "readme_path";
	private static final String README_IN = "readme_in";

	private final AppCompatActivity activity;
	private final Host host;
	private final PagePanel panel;
	private final FolderBrowser browser;
	private final Choosing choosing;
	private final AboutShader about;
	@Nullable
	private final GitDrawer git;
	private final UpdateMerge updateMerge;
	private final StorageRoot storageRoot;
	private final Projects projects;
	private final ProjectHolds holds;
	private final ActivityResultLauncher<Intent> pickFolder;
	private final ActivityResultLauncher<Intent> pickFile;
	private final ActivityResultLauncher<Intent> pickLocation;
	private final ActivityResultLauncher<Intent> pickZip;
	private final NewFile newFile;
	private final RowFiles rowFiles;
	private final Runnable onImported = this::rereadLibrary;
	private final ZipOpening zips;
	// Whether the drawer opened on a folder just unpacked, until it closes.
	private boolean showsUnpacked;
	private final FolderActions folderActions;
	private final ExecutorService executor = Executors.newSingleThreadExecutor();
	// Folders are read on their own, so a slow one holds up no other
	// work.
	private final ExecutorService listings =
			Executors.newSingleThreadExecutor();
	private final Handler handler = new Handler(Looper.getMainLooper());
	// What the library's root lists besides its files.
	private final LibraryRoot libraryRoot;

	// The shaders of other people in Explore, or null where none are.
	@Nullable
	private final OtherShaders others;

	// The file in the editor, the file that runs and the files it uses.
	private Item.Place open;
	// The list the file in the editor was opened from, and with it the
	// level it was tapped on: the drawer comes back to that level while
	// the file is the one in the editor.
	@Nullable
	private OpenedFrom cameFrom;
	// The list the shader tapped last stands in, until it is opened.
	@Nullable
	private OpenedFrom tappedIn;
	// The file the level shown was last set for: the drawer opens where it
	// was left, until another file comes into the editor.
	private final Aligned aligned = new Aligned();
	// Whether the list was in sight since the start.
	private boolean seen;
	// Whether the level shown was set for that file before it was known
	// which folders are projects, and nobody has gone elsewhere since.
	private boolean guessed;
	// What Community knows the one in the editor by, or null when it is
	// not somebody else's: its row and its way back are in Explore.
	@Nullable
	private String openOther;
	// The file in the editor, as About asks whether its row is open.
	@Nullable
	private Others.Shown shown;
	// Whether the person has no shader of their own yet: the drawer
	// opens in Explore then.
	private boolean first;
	private Item.Place running;
	private Set<Item.Place> used = Collections.emptySet();
	// Whether what the rows show changed while the drawer was closed;
	// they are made when it opens.
	private boolean unlisted;
	// The library's session, or null until the start opened it.
	@Nullable
	private String libraryKey;
	// The session of the examples, a read-only folder listed like any
	// other, or null until it is known.
	@Nullable
	private String examplesKey;
	// Whether the examples were asked for before they were known, and
	// why they cannot be opened, or null.
	private boolean examplesAsked;
	@Nullable
	private String examplesFailed;
	// Whether New shader was asked for before the library was known.
	private boolean newShaderAsked;
	@Nullable
	private NewSheet sheet;
	// Over the New sheet, while another folder is chosen for it, or over
	// the drawer, while one is chosen to move a file to.
	@Nullable
	private FolderChooser chooser;
	private final ImageSheets imageSheets;
	@Nullable
	private ReadmeSheet readmeSheet;
	private int linkAsked;
	// The README in its sheet, or null.
	@Nullable
	private Item.Place readme;
	// The sheet as it was before the screen was made again, until the
	// README's folder is open.
	@Nullable
	private Bundle pendingReadme;
	// The README a file being opened was linked from, until it opens.
	@Nullable
	private Bundle following;

	public NavigationDrawer(@NonNull AppCompatActivity activity,
			@NonNull ProjectHolds holds, @NonNull PagePanel panel,
			@NonNull Host host) {
		this.activity = activity;
		this.panel = panel;
		this.host = host;
		storageRoot = new StorageRoot(activity);
		storageRoot.setWaiting(moving());
		libraryRoot = new LibraryRoot(activity, storageRoot, executor,
				handler, this::refreshLibraryRoot);
		this.holds = holds;
		projects = holds.projects();
		projects.examples(activity.getString(R.string.nav_explore), key -> {
			examplesKey = key;
			examplesFailed = key == null
					? activity.getString(R.string.nav_examples_failed)
					: null;
			examplesKnown(key);
			if (examplesAsked) {
				// The menu asked for them before: they open now, or it is
				// said why they cannot.
				showExamples();
			}
		});
		pickFolder = activity.registerForActivityResult(
				new ActivityResultContracts.StartActivityForResult(),
				result -> onPicked(result, true));
		pickFile = activity.registerForActivityResult(
				new ActivityResultContracts.StartActivityForResult(),
				result -> onPicked(result, false));
		pickLocation = activity.registerForActivityResult(
				new ActivityResultContracts.StartActivityForResult(),
				this::onLocationPicked);
		// The same import as the settings', which may end after they closed.
		LibraryBackup.setOnImported(activity, onImported, path -> {
			String library = projects.libraryKey();
			if (!destroyed && library != null) {
				openFile(library, path, null);
			}
		});
		pickZip = activity.registerForActivityResult(
				new ActivityResultContracts.StartActivityForResult(),
				result -> {
					Intent data = result.getData();
					if (result.getResultCode() == Activity.RESULT_OK &&
							data != null && data.getData() != null) {
						LibraryBackup.importFile(activity, data.getData());
					}
				});
		folderActions = new FolderActions(activity, holds,
				new FolderActions.Host() {
					@Override
					public void changed(@NonNull String key,
							@NonNull ProjectPath path) {
						reread(key, path);
					}

					@Override
					public void changed(@NonNull String key) {
						reread(key);
					}

					@Override
					public void awaits() {
						browser.awaits();
					}

					@Override
					public void comes(@NonNull ProjectPath path) {
						browser.comes(path.toString());
					}

					@Override
					public void show(@NonNull String key,
							@NonNull ProjectPath path) {
						host.onShowFile(key, path);
					}

					@Override
					public void chooseFolder(@NonNull Level from,
							@NonNull FolderChoice.Moving moving,
							@NonNull String name,
							@NonNull FolderActions.ChosenFolder chosen) {
						choose(from, moving, name, null, level -> {
							List<String> names = Crumb.names(
									chooser.browser().path(level));
							chosen.use(chooser, level,
									names.get(names.size() - 1));
						});
					}

					@Override
					public void tell(@NonNull String message,
							@Nullable Runnable undo,
							@Nullable Runnable gone) {
						NavigationDrawer.this.tell(message, undo, gone);
					}

					@Override
					public void written(@NonNull Runnable then) {
						host.written(then);
					}

					@Override
					@Nullable
					public String where(@NonNull String key,
							@NonNull ProjectPath path, @NonNull String name) {
						return NavigationDrawer.this.where(key, path, name);
					}
				});
		imageSheets = new ImageSheets(activity, host, folderActions,
				this::delete,
				this::close);
		newFile = new NewFile(activity, holds, listings, handler,
				new NewFile.Created() {
					@Override
					public void onFile(@NonNull String key,
							@NonNull ProjectPath path) {
						reread(key, path);
						host.onOpenMade(key, path);
						close();
					}

					@Override
					public void onHere(@NonNull String key,
							@NonNull ProjectPath path,
							@Nullable String unkept) {
						String made = activity.getString(
								R.string.nav_file_created, path.getFileName());
						offer(unkept == null ? made : made + ". " + unkept,
								R.string.nav_rename, () -> {
							OpenProject project = holds.held(key);
							if (project != null) {
								renameRead(key, project, path);
							}
						});
					}

					@Override
					public void onFolder(@NonNull String key,
							@NonNull ProjectPath path) {
						reread(key, path);
						browser.go(Level.folder(key, path.toString()));
						panel.open();
					}

					@Override
					public void onFailed(@NonNull String message) {
						if (isActivityAlive()) {
							tell(message);
						}
					}
				});

		rowFiles = new RowFiles(new RowFiles.Host() {
			@Override
			public void onTap() {
				browser.forgetTap();
			}

			@Override
			public void showImage(@NonNull ProjectPath path) {
				NavigationDrawer.this.showImage(path);
			}

			@Override
			public void add(@NonNull String path) {
				if (open != null) {
					showNew(Level.folder(open.level().key(), path),
							NewSheet.Kind.SHADER);
				}
			}

			@NonNull
			@Override
			public List<List<Act>> acts(@NonNull OpenProject project,
					@NonNull ProjectPath path, @NonNull RowFiles.Can can,
					boolean isOpen, boolean alone) {
				return fileActs(project, path, can, isOpen, alone);
			}
		});

		zips = new ZipOpening(activity, projects, new ZipOpening.Host() {
			@NonNull
			@Override
			public FolderChooser choose(@Nullable Bundle state,
					@NonNull Consumer<Level> chosen,
					@NonNull Runnable dismissed) {
				if (sheet != null) {
					sheet.dismiss();
				}
				if (chooser != null) {
					chooser.dismiss();
				}
				NavigationDrawer.this.choose(unpackIn(), null, null, state,
						chosen, dismissed);
				return chooser;
			}

			@Override
			public void onUnpacked(@NonNull String key,
					@NonNull ProjectPath path) {
				reread(key, path);
				browser.go(Level.folder(key, path.toString()));
				panel.open();
				showsUnpacked = true;
			}

			@Override
			public void onState(@NonNull Unzip zip, @NonNull Runnable done) {
				host.onTakeState(zip, done);
			}

			@Override
			public void settle(@NonNull String key,
					@NonNull ProjectPath folder,
					@NonNull Consumer<Said> then) {
				holds.look(key, opened -> {
					OpenProject project = opened.project();
					if (project == null) {
						then.accept(opened.problem());
						return;
					}
					UpdatingLibrary.save(project, folder, folder, why -> {
						holds.release(project);
						then.accept(why);
					});
				});
			}

			@Override
			public void onFound() {
				updateMerge.look();
			}

			@Override
			public void onDecide(@NonNull ZipFound found,
					@NonNull ProjectPath text) {
				String key = found.key();
				holds.look(key, opened -> {
					OpenProject project = opened.project();
					if (project == null) {
						return;
					}
					List<ProjectPath> texts = new ArrayList<>();
					for (HalfUpdate.Clash clash : found.clashes()) {
						if (clash.isText()) {
							texts.add(found.text(clash));
						}
					}
					if (found.runs() != null) {
						project.runThisFile(found.runs());
					}
					UpdatingLibrary.reload(project, texts, () -> {
						holds.release(project);
						reread(key);
						decide(key, text);
					});
				});
			}

			@Override
			public void onUpdated(@NonNull String key,
					@NonNull ProjectPath folder, @Nullable ProjectPath runs,
					boolean open) {
				holds.look(key, opened -> {
					OpenProject project = opened.project();
					if (project == null) {
						return;
					}
					// What was decided in the editor is over.
					project.forgetUpdate(folder);
					if (!open) {
						leaveUpdate(key, folder);
					}
					project.refresh(read -> {
						holds.release(project);
						host.onPicture();
						lookAgain();
						reread(key);
						if (open && runs == null) {
							onUnpacked(key, folder);
						} else if (open) {
							host.onOpenFile(key, runs, false, null, null);
							close();
						}
					});
				});
			}
		});

		panel.hold(this);
		panel.strip().setPlaces(this::placeOf);
		browser = new FolderBrowser(panel.view(), holds, listings, handler,
				storageRoot, libraryRoot, opener(), browserHost());
		others = OtherShaders.of(activity, projects, this::tell, this::offer, () -> {
			if (browser.listing() != null) {
				browser.refresh();
			}
		});
		browser.setOthers(others);
		storageRoot.setOthers(others);
		if (others != null && others.left() != null) {
			// Once the screen is made, with its views to stand on.
			handler.post(() -> sayLeft(others.left()));
		}
		handler.post(() -> holds.onOffer(folderActions::sayOffered));
		git = GitFeature.of(activity, holds, gitHost());
		updateMerge = new UpdateMerge(activity, holds, updateHost());
		browser.setGit(git);
		choosing = new Choosing(activity, panel, browser, holds, folderActions,
				others, git, choosingHost());
		about = new AboutShader(activity, others, aboutHost());

		Bundle state = activity.getSavedStateRegistry()
				.consumeRestoredStateForKey(STATE);
		if (state != null) {
			seen = true;
			browser.restore(state);
			Level in = Level.of(state.getString(ALIGNED_IN));
			String file = state.getString(ALIGNED);
			if (in != null && file != null) {
				aligned.restore(new Item.Place(in, file));
			}
			pendingReadme = state.getBundle(README);
			// A screen made again in the same process knows the library
			// at once; then its level is a place to go to before the
			// start told it.
			String key = browser.level().key();
			if (key != null && projects.isLibrary(key)) {
				libraryKey = key;
			}
		}
		activity.getSavedStateRegistry().registerSavedStateProvider(STATE,
				() -> {
					Bundle bundle = new Bundle();
					browser.save(bundle);
					if (aligned.file() != null) {
						bundle.putString(ALIGNED_IN,
								aligned.file().level().name());
						bundle.putString(ALIGNED, aligned.file().key());
					}
					saveNew(bundle);
					saveReadme(bundle);
					bundle.putBundle(ZIP, zips.save());
					return bundle;
				});
		// The level is listed at once: a drawer left open over a
		// rotation shows it, and New acts on it, before anything else
		// tells the drawer what to show.
		browser.refresh();
		loadRecent();
		if (state != null && state.getBundle(NEW) != null) {
			restoreNew(state);
		}
		zips.restore(state != null ? state.getBundle(ZIP) : null);
	}

	/** What shows the levels, for what holds it. */
	@NonNull
	FolderBrowser browser() {
		return browser;
	}

	/** What is offered of the open shader where it is not one's own. */
	@NonNull
	AboutShader about() {
		return about;
	}

	@NonNull
	Choosing choosing() {
		return choosing;
	}

	/**
	 * It begins to come into sight. Called before the keys come to it, as
	 * what the code still does can take them.
	 */
	void opening() {
		opening(false);
	}

	// again: it only comes back with a screen made anew, which is no look.
	void opening(boolean again) {
		host.onOpening();
		if (others != null) {
			if (again) {
				others.seen();
			} else {
				others.opening();
			}
			unlisted = true;
		}
		browser.arrived();
	}

	/** It comes into sight, and what it shows is made and read. */
	void arrives() {
		if (unlisted) {
			unlisted = false;
			browser.refresh();
		}
		// A listing is what storage has: the folder shown is read again,
		// keeping its rows until then, as files may have come or gone
		// elsewhere while the app was in front.
		if (browser.folder() != null) {
			browser.folder().keep(browser.level());
		}
		reread();
		loadRecent();
		choosing.recheck();
	}

	/**
	 * The file in the editor comes into sight, once. Not under a finger,
	 * and not on the first level after a start: Last opened has it there.
	 */
	void showSelected() {
		boolean first = !seen;
		seen = true;
		if (aligned.scrolls() && !(first && browser.isTop())) {
			browser.scrollToSelected();
		}
	}

	/** It stands in sight: from now on it opens where it is left. */
	void stands() {
		seen = true;
		aligned.scrolls();
	}

	/**
	 * Faces let go when the list went are asked for again. Not under a
	 * finger: it makes the rows anew.
	 */
	void bindAnew() {
		RecyclerView.Adapter<?> rows = browser.list().getAdapter();
		if (rows != null) {
			rows.notifyDataSetChanged();
		}
	}

	/** It is out of sight. */
	void gone() {
		showsUnpacked = false;
		pendingReadme = null;
		browser.forgetTap();
		if (others != null) {
			others.leave();
		}
		// It opens again where it was left, unless another file came into
		// the editor: then where that file is.
		alignWithFile();
		// Nothing more is read for rows nobody sees.
		browser.imageFaces().stop();
		host.onClosed();
	}

	/**
	 * Takes whether the library has no shader of the person's own: the
	 * drawer then stands in Explore, which says under its path that any
	 * of them can be the live wallpaper.
	 */
	public void setFirst(boolean first) {
		if (this.first == first) {
			return;
		}
		this.first = first;
		storageRoot.setFirst(first);
		if (startsAtHome()) {
			goHome();
		} else {
			browser.refresh();
		}
	}

	// Explore leads there from now on, where it was listed; where it starts
	// there, the drawer stands in it.
	private void examplesKnown(@Nullable String key) {
		storageRoot.setExamples(key);
		browser.setExamples(key);
		if (key != null) {
			browser.warm(key);
		}
		if (browser.isTop() || key != null &&
				key.equals(browser.level().key())) {
			browser.refresh();
		}
		if ((first || openOther != null) && startsAtHome()) {
			goHome();
		}
	}

	// A file of the library was made or saved: it has a shader of its own.
	private void ownShader(@NonNull String key) {
		if (first && key.equals(libraryKey)) {
			setFirst(false);
		}
	}

	/** Opens the drawer on the examples' folder. */
	public void showExamples() {
		examplesAsked = examplesKey == null && examplesFailed == null;
		if (examplesKey != null) {
			browser.visit(Level.root(examplesKey));
		} else {
			// The top level, whose block Explore waits for them.
			browser.go(Level.TOP);
			if (examplesFailed != null) {
				tell(examplesFailed);
			}
		}
		panel.open();
	}

	/**
	 * Takes the library's session: the top lists it, and the drawer opens
	 * there while no other file is in the editor.
	 */
	public void setLibrary(@NonNull String key) {
		libraryKey = key;
		browser.setLibrary(key);
		if (chooser != null) {
			chooser.browser().setLibrary(key);
		}
		// The screen can show a file by now.
		newFile.resume();
		loadRecent();
		if (startsAtHome()) {
			goHome();
		}
		if (newShaderAsked) {
			showNewShader();
		}
		// Last: the folder it shows stays the one shown.
		zips.setReady();
	}

	/**
	 * A picture was kept for the file at path of the folder opened before
	 * with key: the rows that show it change, and nothing else is read
	 * again.
	 */
	public void setPicture(@NonNull String key, @NonNull ProjectPath path) {
		try {
			executor.execute(() -> {
				Previews previews = projects.previews(key);
				Shot shot = previews != null ? previews.shot(path) : null;
				boolean runs = path.equals(runningPath(key));
				handler.post(() -> {
					if (shot == null || !isActivityAlive()) {
						return;
					}
					storageRoot.setPicture(key, path.toString(), shot, runs);
					FolderSource folder = folder(key);
					if (folder != null) {
						folder.setPicture(path, shot);
					} else if (browser.isTop()) {
						browser.refresh();
					}
					if (chooser != null && chooser.browser().isTop()) {
						chooser.browser().refresh();
					}
				});
			});
		} catch (RejectedExecutionException e) {
			// Destroyed.
		}
	}

	// Something kept changed: the folder shown and the places are read
	// again, and the pictures of the database's shaders.
	@Override
	public void loadShadersAsync() {
		libraryRoot.readPictures();
		loadRecent();
		choosing.recheck();
		rowFiles.reread();
		if (browser.folder() != null) {
			// Every resume, also after a turn: the level shown keeps its
			// rows until it is read again, or the list is thrown back.
			browser.folder().forgetBut(browser.level());
		}
	}

	// The file in the editor is place now. An image's sheet offered its
	// lines to the file shown when it opened: it goes when another is
	// shown, as when an import opens the shader it made.
	private void setOpen(@Nullable Item.Place place) {
		boolean another = !Objects.equals(open, place);
		open = place;
		if (another) {
			imageSheets.dismiss();
			if (others != null) {
				// Whatever opened it came after the tap on that one.
				others.cancel();
			}
		}
	}

	/**
	 * Lists the shaders of the database that could not be moved after
	 * the files of the library's root, where a tap opens them.
	 */
	public void setNotMoved(@NonNull List<LibraryMove.Failed> failed) {
		libraryRoot.setNotMoved(failed);
	}

	private void refreshLibraryRoot() {
		if (browser.listing() != null && libraryKey != null &&
				browser.level().equals(Level.root(libraryKey))) {
			browser.refresh();
		}
	}

	/**
	 * The list the file in the editor was opened from, null for none: the
	 * drawer opens on the level the file was tapped on.
	 */
	public void setCameFrom(@Nullable OpenedFrom from) {
		cameFrom = from;
	}

	@Override
	public void setSelectedShaderId(long id) {
		// Only a shader that was not moved is still in the database.
		openOther = null;
		shown = null;
		setOpen(id > 0 && libraryKey != null
				? new Item.Place(Level.root(libraryKey), LibraryRoot.key(id))
				: null);
		running = open;
		used = Collections.emptySet();
		updateMerge.setShown(null, null, false);
		if (git != null) {
			git.setShown(null, false);
		}
		if (browser.listing() != null) {
			browser.refresh();
		}
	}

	/** See {@link UpdateMerge#read}. */
	void readUpdate(@NonNull String key, @NonNull ProjectPath path,
			@NonNull Runnable then) {
		updateMerge.read(key, path, then);
	}

	/**
	 * Marks the file at shown of the folder opened before with key as
	 * the one in the editor, running as the file that runs, if any, and
	 * used as the files that runs uses; and the unsaved text there.
	 *
	 * @param other   what Community knows it by, or null when it is not
	 *                somebody else's
	 * @param version the checksum of the ZIP of the shader of somebody
	 *                else it is a version of, or null
	 */
	public void setOpenFile(@NonNull String key, @NonNull ProjectPath shown,
			@Nullable ProjectPath running, @NonNull List<ProjectPath> used,
			boolean inPicture,
			@Nullable String other, @Nullable String version) {
		// One of an update is, in the list, the file it is of.
		boolean updates = HalfUpdate.copyOf(shown) != null;
		openOther = other;
		setOpen(Item.Place.file(key, HalfUpdate.place(shown)
				.toString()));
		this.shown = new Others.Shown(open, other, version);
		this.running = running != null
				? Item.Place.file(key, running.toString())
				: null;
		Set<Item.Place> places = new HashSet<>();
		for (ProjectPath path : used) {
			places.add(Item.Place.file(key, path.toString()));
		}
		this.used = places;
		// One of the two at most has the code and the bar below it.
		if (!updates) {
			updateMerge.setShown(null, null, false);
		}
		if (git != null) {
			git.setShown(!updates && projects.isLibrary(key) ? shown : null,
					shown.equals(running) || used.contains(shown));
		}
		if (updates) {
			updateMerge.setShown(key, shown, inPicture);
		}
		if (!panel.isShown()) {
			// A file that came after the drawer closed is where it opens;
			// the same file leaves it where it was. The rows of the level
			// it is at already are made when it opens.
			alignWithFile();
			unlisted = true;
			if (other != null && others != null && others.find(other) == null) {
				// Its subject is in the list kept on the phone, not read
				// yet, as after a start.
				others.read(this::goToSubject);
			}
		} else if (browser.listing() != null) {
			browser.refresh();
		}
	}

	/** What waits may have changed: look at it again. */
	void lookAgain() {
		updateMerge.look();
	}

	/** Decide the conflicts of the file at path of key, of an update. */
	void decide(@NonNull String key, @NonNull ProjectPath path) {
		host.onDecide();
		updateMerge.edit(key, path);
	}

	/** Show what the ZIP that waits for folder of key does, once more. */
	void goOnWithZip(@NonNull String key, @NonNull ProjectPath folder) {
		zips.goOn(key, folder);
	}

	/** The update of copy goes: the file of it in the editor does too. */
	void leaveUpdate(@NonNull String key, @NonNull ProjectPath copy) {
		ProjectPath path = updateMerge.path(key);
		if (path != null && copy.equals(HalfUpdate.copyOf(path))) {
			host.onShowFile(key, HalfUpdate.target(path));
		}
	}

	/** Shows the New sheet for a shader in the library's root. */
	public void showNewShader() {
		if (libraryKey == null) {
			// The start's move runs: the sheet comes when the library is
			// known.
			newShaderAsked = true;
			Message.show(activity, R.string.library_moving);
			return;
		}
		newShaderAsked = false;
		showNew(Level.root(libraryKey), NewSheet.Kind.SHADER);
	}

	/**
	 * Shows the New sheet for the folder of the file at path of the
	 * folder opened before with key; for a file of the library, at the
	 * library's root, where its shaders are, and for one of a folder
	 * that cannot be changed, readOnly, such as the examples, too.
	 */
	public void showNew(@NonNull String key, @NonNull ProjectPath path,
			boolean readOnly) {
		// Nothing can be made in a read-only folder: a shader is made
		// in the library.
		if (projects.isLibrary(key) || readOnly) {
			showNewShader();
			return;
		}
		showNew(Item.Place.file(key, HalfUpdate.place(path).toString()).level(),
				NewSheet.Kind.SHADER);
	}

	/** Shows it for a pass beside the shader at path, which it reads. */
	public void showNewPass(@NonNull String key, @NonNull ProjectPath path) {
		Item.Place at = Item.Place.file(key, HalfUpdate.place(path)
				.toString());
		showNew(at.level(), NewSheet.Kind.SHADER);
		askPass(at.key());
	}

	private void askPass(@NonNull String reads) {
		newFile.reads = ProjectPath.parse(reads).value();
		sheet.showPass();
	}

	/**
	 * Takes that the files at paths of the folder opened before with key
	 * were saved here, at once: a README orders its folder, which is listed
	 * again, and a list in view says what was changed last.
	 */
	public void saved(@NonNull String key, @NonNull Set<ProjectPath> paths) {
		ownShader(key);
		FolderSource folder = folder(key);
		if (folder == null) {
			return;
		}
		// What was changed last says so before the next opening, shown or
		// not; it is no deed of the drawer, so nothing in view moves.
		folder.saved(paths);
		boolean others = false;
		for (ProjectPath path : paths) {
			if (Readme.is(path.getFileName())) {
				folder.reread(Item.Place.file(key, path.toString()).level());
			} else {
				others = true;
			}
		}
		if (others && panel.isShown()) {
			reread();
		}
	}

	// The menu of a file in the row: what choose does with it, in choose's
	// words. Where nothing can be changed, as with an example or a shader
	// of somebody else, only Run this file and the copy of the whole shader
	// are left.
	@NonNull
	private List<List<Act>> fileActs(@NonNull OpenProject project,
			@NonNull ProjectPath path, @NonNull RowFiles.Can can,
			boolean isOpen, boolean alone) {
		List<Act> file = new ArrayList<>();
		List<List<Act>> groups = new ArrayList<>();
		if (isOpen && project.language(path) == ShaderLanguage.GLSL) {
			Act goTo = Act.goTo(activity, host::onGoTo);
			Act folds = host.folds();
			groups.add(folds == null ? List.of(goTo) : List.of(goTo, folds));
		}
		ProjectPath waits = can.waits();
		if (waits != null) {
			String key = project.id();
			file.add(Act.goOn(activity, can.copy() != null,
					() -> host.onCompareLibrary(key, waits.toString())));
		}
		if (project.offersRun(path)) {
			file.add(Act.runThisFile(activity,
					() -> project.runThisFile(path)));
		}
		if (!can.write()) {
			// Nothing can be written beside it: the shader it is part of
			// goes to the own shaders, the file with it.
			if (can.own() || isOpen) {
				file.add(Act.saveCopy(activity,
						() -> host.onCopyElsewhere(path)));
			}
			if (!file.isEmpty()) {
				groups.add(file);
			}
			return groups;
		}
		String key = project.id();
		String name = path.getFileName();
		file.add(Act.rename(activity,
				() -> renameRead(key, project, path)));
		if (alone) {
			String folder = path.getFolder();
			file.add(Act.newFileHere(activity, () -> newFile.here(key,
					folder.isEmpty() ? null : ProjectPath.of(folder))));
		}
		file.add(Act.saveCopy(activity, () -> folderActions.saveCopyOf(key,
				project, path)));
		if (can.movable()) {
			file.add(Act.move(activity, null,
					() -> move(key, project, path)));
		}
		if (can.copy() != null && waits == null) {
			file.add(Act.compare(activity, () -> host.onCompareLibrary(key,
					can.copy().toString())));
		}
		groups.add(file);
		groups.add(List.of(Act.delete(activity,
				() -> delete(key, project, path))));
		return groups;
	}

	// As rename, where no list has read the names beside the file.
	private void renameRead(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path) {
		folderActions.namesBeside(key, path, names -> {
			if (!destroyed) {
				folderActions.rename(key, project, path, names, null);
			}
		});
	}

	/** Delete the file at path as its row does: asked about where needed. */
	public void delete(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path) {
		choosing.delete(key, project, path);
	}

	/** Ask for another name of the file at path, as its row does. */
	void rename(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path) {
		FolderSource folder = folder(key);
		folderActions.rename(key, project, path, folder != null
				? folder.namesBeside(path)
				: new ArrayList<>(), null);
	}

	/** Save a copy beside the file at path, as choosing it does. */
	void saveCopy(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path) {
		folderActions.saveCopyOf(key, project, path);
	}

	/** Ask where to move the file at path to, as its row does. */
	void move(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path) {
		String folder = path.getFolder();
		folderActions.move(key, project, List.of(path), folder.isEmpty()
				? Level.root(key)
				: Level.folder(key, folder));
	}

	/** Open the file at path of key, opened before, as its tile in list. */
	void openFile(@NonNull String key, @NonNull ProjectPath path,
			@Nullable OpenedFrom list) {
		if (others != null) {
			// The last tap is the one that counts.
			others.cancel();
		}
		Recent place = storageRoot.find(key);
		host.onOpenFile(key, path, place != null && place.file(), null, list);
	}

	/** Ask whether to remove the library folder at path. */
	void remove(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path) {
		folderActions.remove(key, project, path);
	}

	/** Undo was asked of a step of link, an action of the drawer's. */
	public void undo(@NonNull Document.Link link) {
		folderActions.undo(link);
	}

	/**
	 * Reads the folders of the folder opened before with key again, as
	 * files of it were renamed or deleted.
	 */
	public void reread(@NonNull String key) {
		rowFiles.reread();
		ownShader(key);
		FolderSource folder = folder(key);
		if (folder != null) {
			folder.deed();
		}
		// Last opened has the new names too.
		Runnable read = () -> {
			choosing.recheck();
			if (folder != null) {
				reread();
			}
			loadRecent();
		};
		if (!projects.isLibrary(key)) {
			read.run();
			return;
		}
		// What is kept about a renamed file, such as that the wallpaper
		// shows it, follows on the storage thread after the rename is told:
		// read once that is done.
		projects.onLibrary(library -> null, problem -> null, done -> {
			if (!destroyed) {
				read.run();
			}
		});
	}

	// Files came into the library, or went, by something other than the
	// drawer's own actions.
	private void rereadLibrary() {
		String key = projects.libraryKey();
		if (key != null) {
			reread(key);
		}
	}

	/** The pictures of the examples are kept now, see ExamplePictures. */
	void examplesPictured() {
		if (!destroyed) {
			browser.examplesPictured();
		}
	}

	// The level shown is read again in place: a rename does not throw the
	// list back to its top.
	private void reread() {
		if (browser.folder() != null) {
			browser.folder().forgetBut(browser.level());
		}
	}

	// The folder opened before with key while its levels are shown.
	@Nullable
	private FolderSource folder(@NonNull String key) {
		FolderSource folder = browser.folder();
		return folder != null && folder.key().equals(key) ? folder : null;
	}

	@Override
	public void destroy() {
		// What this screen asked for shows nowhere from now on.
		destroyed = true;
		LibraryBackup.removeOnImported(onImported);
		rowFiles.destroy();
		folderActions.destroy();
		updateMerge.setShown(null, null, false);
		if (git != null) {
			git.destroy();
		}
		if (chooser != null) {
			chooser.dismiss();
		}
		if (sheet != null) {
			sheet.dismiss();
		}
		choosing.destroy();
		imageSheets.dismiss();
		if (readmeSheet != null) {
			readmeSheet.dismiss();
		}
		if (others != null) {
			others.destroy();
		}
		newFile.destroy();
		zips.destroy();
		browser.destroy();
		executor.shutdownNow();
		listings.shutdownNow();
		handler.removeCallbacksAndMessages(null);
	}

	@NonNull
	private UpdateMerge.Host updateHost() {
		return new UpdateMerge.Host() {
			@Override
			public void show(@NonNull String key, @NonNull ProjectPath path) {
				host.onShowFile(key, path);
				close();
			}

			@Override
			public void picture() {
				host.onPicture();
			}

			@Override
			public void compare(@NonNull String key,
					@NonNull ProjectPath copy) {
				host.onCompareLibrary(key, copy.toString());
			}

			@Nullable
			@Override
			public ZipFound byZip(@NonNull String key,
					@NonNull ProjectPath folder) {
				return ZipOpening.decided(key, folder);
			}

			@NonNull
			@Override
			public Unzip unpacked() {
				return zips.unpacked();
			}

			@Nullable
			@Override
			public CodeView code() {
				return activity.findViewById(R.id.code_view);
			}

			@Override
			public boolean isCodeCovered() {
				return host.isCodeCovered();
			}
		};
	}

	@NonNull
	private GitDrawer.Host gitHost() {
		return new GitDrawer.Host() {
			@Override
			public void goTo(@NonNull Level level) {
				browser.go(level);
				panel.open();
			}

			@Override
			public void relist() {
				if (browser.listing() != null) {
					browser.refresh();
				}
				// A repository may have been found in the folder chosen.
				if (choosing != null) {
					choosing.recheck();
				}
			}

			@Override
			public void readAgain() {
				rereadLibrary();
			}

			@Override
			public void edit(@NonNull ProjectPath path) {
				String key = projects.libraryKey();
				if (key != null) {
					host.onDecide();
					host.onOpenMade(key, path);
					close();
				}
			}

			@Override
			public void buildAgain() {
				host.onReadOtherwise();
			}

			@Nullable
			@Override
			public CodeView code() {
				return activity.findViewById(R.id.code_view);
			}

			@Override
			public boolean isCodeCovered() {
				return host.isCodeCovered();
			}
		};
	}

	@NonNull
	private AboutShader.Host aboutHost() {
		return new AboutShader.Host() {
			@Override
			public void opened(@NonNull Projects.Shown shown) {
				NavigationDrawer.this.opened(shown, null);
			}

			@Override
			public void remove(@NonNull CommunityShaders.Versions versions) {
				NavigationDrawer.this.remove(versions);
			}

			@Override
			public void hidden() {
				browser.searchAgain();
			}

			@Override
			public void tell(@NonNull String message,
					@Nullable Runnable undo) {
				NavigationDrawer.this.tell(message, undo, null);
			}
		};
	}

	@NonNull
	private Choosing.Host choosingHost() {
		return new Choosing.Host() {
			@Override
			public void wallpaper(@NonNull View button,
					@NonNull Projects.Whole whole, @NonNull Runnable taken) {
				host.onWallpaper(button, whole, taken);
			}

			@Override
			public void whole(@NonNull OpenItem.Action action,
					@NonNull Projects.Whole whole) {
				host.onWhole(action, whole);
			}

			@Override
			public void shareFolder(@NonNull String key,
					@Nullable ProjectPath folder) {
				NavigationDrawer.this.shareFolder(key, folder);
			}

			@Override
			public void share(@NonNull String key,
					@NonNull List<ProjectPath> paths, @NonNull String name) {
				host.onShare(key, paths, name);
			}

			@Override
			public void removePlaces(@NonNull List<String> keys,
					@NonNull String name) {
				remove(keys, name);
			}

			@Override
			public void removeKept(@NonNull List<String> ids) {
				removeVersions(ids, 0, new ArrayList<>());
			}

			@Override
			public boolean isOpen(@NonNull Chosen.Entry entry) {
				if (!entry.isOther()) {
					return shown != null && shown.is(Item.Place.file(
							entry.key(), entry.path()));
				}
				// Also where the site has a newer one, or none anymore; its
				// author may be called otherwise now.
				Index.Shader shader = others != null
						? others.find(entry.path()) : null;
				return shown != null && shown.isOf(List.of(entry.path())) ||
						shader != null && isOpenVersion(shader);
			}

			@Override
			public void copyOpen(int copies, @Nullable String failed) {
				host.onSaveCopyOfOpen(copies, failed);
			}

			@Override
			public void tell(@NonNull String message,
					@Nullable Runnable undo) {
				NavigationDrawer.this.tell(message, undo, null);
			}
		};
	}

	private void removeVersions(@NonNull List<String> ids, int i,
			@NonNull List<CommunityShaders.Versions> held) {
		if (others == null || destroyed) {
			return;
		} else if (i < ids.size()) {
			others.versions(ids.get(i), versions -> {
				if (versions != null) {
					held.add(versions);
				}
				removeVersions(ids, i + 1, held);
			});
		} else if (ids.size() == 1 && held.size() == 1) {
			remove(held.get(0));
		} else if (!held.isEmpty()) {
			removeAll(held);
		}
	}

	@NonNull
	private FolderBrowser.Host browserHost() {
		return new FolderBrowser.Host() {
			@Override
			public void onListed(@NonNull NavigationAdapter adapter,
					@NonNull Level level, @NonNull Listing listing) {
				panel.show(listing);
				List<Item> items = Item.of(browser.isTop()
						? listing.withoutRecent() : listing,
						level, browser.mounts(),
						listed(open), listed(running), used);
				adapter.setItems(items, true, listing.notice());
				restoreReadme();
			}

			@Override
			public void onGo(@NonNull Level to) {
				guessed = false;
				// Null while it is made.
				if (choosing != null) {
					choosing.onGo(to);
				}
			}

			// Out of sight it moves by itself: the row over the code is what
			// the person taps then.
			@Override
			public void onForgetTap() {
				if (panel.isShown()) {
					rowFiles.forgetTap();
				}
			}

			@Override
			public void onContents() {
				settle();
				host.onNamesRead();
			}

			@Override
			public void onTop() {
				loadRecent();
			}

			@Override
			public boolean showsPictures() {
				return true;
			}

			@Override
			public void onOrder(@NonNull View view) {
				showOrderMenu(view);
			}

			@Override
			public void onTap(@NonNull Item item) {
				// Another tap is not a link.
				following = null;
				tap(item);
			}

			@Override
			public void onNotice(@NonNull Notice.Action action) {
				FolderSource folder = browser.folder();
				if (action == Notice.Action.NEW_SHADER) {
					showNewShader();
				} else if (action == Notice.Action.EXAMPLES) {
					showExamples();
				} else if (folder == null) {
					openLibrary();
				} else if (action == Notice.Action.CHOOSE_AGAIN) {
					pick(!folder.isFile(), folder.uri());
				} else if (action == Notice.Action.REMOVE) {
					remove(List.of(folder.key()), folder.name());
				}
			}
		};
	}

	@NonNull
	private FolderSource.Opener opener() {
		return new FolderSource.Opener() {
			@Override
			public boolean open(@NonNull ProjectPath path, boolean single) {
				FolderSource folder = browser.folder();
				Bundle from = following;
				following = null;
				OpenedFrom list = tappedIn;
				tappedIn = null;
				boolean opening = host.onOpenFile(folder.key(), path, single,
						from, list != null && list.entries().contains(
						new OpenedFrom.Entry(folder.key(), path.toString()))
						? list
						: null);
				if (opening) {
					close();
				}
				return opening;
			}

			@Override
			public void image(@NonNull Level level, @NonNull Row row) {
				following = null;
				showImage(browser.folder(), level, row);
			}
		};
	}

	// Where the file at path, called name in the question, lies, if the
	// sheet shows another of its name.
	@Nullable
	private String where(@NonNull String key, @NonNull ProjectPath path,
			@NonNull String name) {
		List<Chosen.Entry> shown = new ArrayList<>();
		for (Row row : browser.rows()) {
			Item.Place place = browser.placeOf(row);
			Chosen.Entry entry = Chosen.of(row, place,
					projects.isExamples(place.level().key()));
			if (entry != null) {
				shown.add(entry);
			}
		}
		// Last opened stands over the list, not in it.
		for (Projects.Seen seen : panel.strip().shown()) {
			shown.add(SheetContent.entry(seen));
		}
		String in = Chosen.where(shown, key, path.toString(), name,
				this::placeOf);
		return in != null
				? activity.getString(R.string.nav_in_folder, in)
				: null;
	}

	// What holds the folder opened before that entry lies in, and what
	// that is called; a single document is in none.
	@NonNull
	private List<String> placeOf(@NonNull Chosen.Entry entry) {
		if (entry.isOther()) {
			return List.of(activity.getString(R.string.nav_community));
		} else if (projects.isLibrary(entry.key())) {
			return List.of(UserFilesProvider.TITLE);
		} else if (projects.isExamples(entry.key())) {
			return List.of(activity.getString(R.string.nav_examples));
		}
		Recent place = storageRoot.find(entry.key());
		if (place == null || place.file()) {
			return List.of();
		}
		return TextUtils.isEmpty(place.location())
				? List.of(place.name())
				: List.of(place.location(), place.name());
	}

	// Also once what was opened changed, so that it is there before the
	// drawer is.
	void loadRecent() {
		projects.lastOpened(opened -> {
			if (isActivityAlive()) {
				storageRoot.setOpened(opened);
				if (browser.isTop()) {
					browser.refresh();
				}
				host.onOpenedRead();
			}
		});
		try {
			executor.execute(() -> {
				List<ProjectSessions.Recent> places = projects.places();
				// Each place shows the picture of what runs there.
				Map<String, Shot> pictures = new HashMap<>();
				List<String> keys = new ArrayList<>();
				for (ProjectSessions.Recent place : places) {
					keys.add(place.id());
				}
				for (String key : keys) {
					ProjectPath path = runningPath(key);
					Previews previews = path != null
							? projects.previews(key)
							: null;
					Shot shot = previews != null ? previews.shot(path) : null;
					if (shot != null) {
						pictures.put(key, shot);
					}
				}
				handler.post(() -> {
					storageRoot.setPlaces(places);
					storageRoot.setPictures(pictures);
					// Tiles may say their places now.
					panel.strip().nameSeen();
					if (browser.isTop()) {
						browser.refresh();
					}
					if (chooser != null && chooser.browser().isTop()) {
						chooser.browser().refresh();
					}
					if (sheet != null) {
						// The names of the places are known by now.
						setLocation();
					}
				});
			});
		} catch (RejectedExecutionException e) {
			// Destroyed.
		}
	}

	/**
	 * Show the image at path in the folder of the file in the editor in
	 * its sheet, as a tap on its row does, also while the drawer is closed
	 * or in another place, where it stays.
	 */
	public void showImage(@NonNull ProjectPath path) {
		OpenProject project = rowFiles.project();
		if (open == null || project == null) {
			return;
		}
		FolderSource folder = browser.beside(open.level().key(), project);
		String key = path.toString();
		showImage(folder, Item.Place.file(folder.key(), key).level(),
				new Row(key, Row.Kind.IMAGE, Face.of(Row.Kind.IMAGE, key,
						null), key, null, 0, null, Set.of(), Set.of()));
		// The sheet has what it needs, and the editor holds the project.
		folder.close();
	}

	// The image of row in the folder of level, in its sheet. Its read
	// stops when the sheet goes.
	private void showImage(@Nullable FolderSource folder,
			@NonNull Level level, @NonNull Row row) {
		if (folder != null) {
			imageSheets.show(folder, level, row, running, used,
					(project, path, sheet) -> sheet.setOnDismiss(
							browser.imageFaces().large(project.files(), path,
									(large, again) -> {
								if (!sheet.isShowing()) {
									return;
								} else if (large == null) {
									sheet.setUnreadable(activity.getString(
											again
													? R.string.nav_image_not_read
													: R.string.nav_image_unreadable,
											path.getFileName()));
									return;
								}
								sheet.setImage(large.bitmap(),
										imageSheets.info(large),
										large.format(), large.whole());
							})::cancel));
		}
	}

	// The file that runs in session key, whose picture its place shows,
	// else the one shown last there, or null. Off the main thread.
	@Nullable
	private ProjectPath runningPath(@NonNull String key) {
		ProjectSessions sessions = projects.sessions();
		ProjectPath path = sessions.running(key);
		return path != null ? path : sessions.shown(key);
	}

	private void pick(boolean folder) {
		pick(folder, null);
	}

	// The picker starts where what is chosen again was, if it can.
	private void pick(boolean folder, @Nullable Uri was) {
		pick(folder ? pickFolder : pickFile, folder, was);
	}

	private void pick(@NonNull ActivityResultLauncher<Intent> launcher,
			boolean folder, @Nullable Uri was) {
		Intent intent = new Intent(folder
				? Intent.ACTION_OPEN_DOCUMENT_TREE
				: Intent.ACTION_OPEN_DOCUMENT)
				.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION |
						Intent.FLAG_GRANT_WRITE_URI_PERMISSION |
						Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
		if (!folder) {
			intent.addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
		}
		if (was != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
			intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, folder
					? DocumentsContract.buildDocumentUriUsingTree(was,
					DocumentsContract.getTreeDocumentId(was))
					: was);
		}
		try {
			launcher.launch(intent);
		} catch (ActivityNotFoundException e) {
			if (chooser != null) {
				chooser.tell(R.string.nav_cannot_pick);
			} else {
				Message.show(activity, R.string.nav_cannot_pick);
			}
		}
	}

	// Cancelling the picker changes nothing.
	private void onPicked(@NonNull ActivityResult result, boolean folder) {
		Intent data = result.getData();
		Uri uri = data != null ? data.getData() : null;
		if (result.getResultCode() != Activity.RESULT_OK || uri == null) {
			return;
		}
		if (folder) {
			// A folder chosen again opens anew, not as it was lost.
			browser.closeFolder();
			projects.openTree(uri, data.getFlags(),
					opened -> onOpened(opened, true));
			return;
		}
		projects.name(uri, named -> {
			if (named.zip()) {
				zips.open(uri, named.name());
				return;
			} else if (!destroyed) {
				browser.closeFolder();
			}
			projects.openDocument(uri, data.getFlags(),
					opened -> onOpened(opened, false));
		});
	}

	/** Open the ZIP at uri, which another app shared, like a folder. */
	void openZip(@NonNull Uri uri) {
		zips.open(uri, null);
	}

	// Where New creates, but beside a shader and not inside its folder;
	// the top before the library is known.
	@NonNull
	private Level unpackIn() {
		Level shown = browser.level();
		if (shown.isAll()) {
			shown = shown.up();
		}
		if (shown.key() != null && browser.listing() != null &&
				!browser.listing().readOnly()) {
			Level beside = browser.source(shown.key()).besideShaders(
					outsideProject(shown), !shown.key().equals(libraryKey));
			if (beside != null) {
				return beside;
			}
		}
		return libraryKey != null ? Level.root(libraryKey) : Level.TOP;
	}

	// The drawer opens on what was picked, a folder or the folder of a
	// file of the library where it is; nothing starts running.
	private void onOpened(@NonNull Projects.Opened opened, boolean tree) {
		if (!isActivityAlive()) {
			// The next screen may have the same one.
			if (opened.project() != null) {
				holds.hold(opened.project());
				holds.release(opened.project());
			}
			return;
		}
		if (opened.id() == null) {
			Message.show(activity, tree
					? R.string.nav_cannot_open_folder
					: R.string.nav_cannot_open_file);
			return;
		}
		String part = opened.part();
		browser.source(opened.id()).adopt(opened.project(), opened.problem(),
				!tree && part == null);
		loadRecent();
		Level to = tree || part == null || part.isEmpty()
				? Level.folder(opened.id(), part)
				: Item.Place.file(opened.id(), part).level();
		browser.go(to);
		panel.open();
		if (part != null && !browser.isTop()) {
			tell(activity.getString(R.string.nav_opened_here,
					part.substring(part.lastIndexOf('/') + 1)));
		}
	}

	// Removing only takes it from the top; the question says when
	// unsaved text stays behind.
	private void remove(@NonNull List<String> keys, @NonNull String name) {
		try {
			executor.execute(() -> {
				int all = 0;
				// Not listed is not none: then the question says so.
				boolean unlisted = false;
				for (String key : keys) {
					all += projects.sessions().unsaved(key).size();
					unlisted |= projects.sessions().unread(key);
				}
				int unsaved = all;
				boolean unread = unlisted;
				handler.post(() -> {
					if (!isActivityAlive()) {
						return;
					}
					MaterialAlertDialogBuilder dialog =
							new MaterialAlertDialogBuilder(activity)
									.setTitle(activity.getString(
											R.string.nav_remove_title, name))
									.setPositiveButton(R.string.nav_remove,
											(d, which) -> {
												for (String key : keys) {
													removeNow(key);
												}
											})
									.setNegativeButton(
											android.R.string.cancel, null);
					if (unsaved > 0) {
						dialog.setMessage(activity.getResources()
								.getQuantityString(R.plurals.nav_remove_unsaved,
										unsaved, unsaved));
					} else if (unread) {
						dialog.setMessage(R.string.nav_remove_unread);
					}
					dialog.show();
				});
			});
		} catch (RejectedExecutionException e) {
			// Destroyed.
		}
	}

	private void removeNow(@NonNull String key) {
		// Nothing of it may stay open, or its session would stay too.
		if (key.equals(browser.level().key())) {
			browser.go(Level.TOP);
		}
		// What Undo could bring back goes while the app may still write there.
		ProjectHolds.Offer offer = holds.offered();
		if (offer != null && key.equals(offer.key())) {
			holds.end(offer);
		}
		projects.remove(key, removed -> {
			storageRoot.setLost(key, false);
			loadRecent();
		});
	}

	private boolean isActivityAlive() {
		return !activity.isFinishing() && !activity.isDestroyed();
	}

	// Where the list was not read, a shader of somebody else was put in
	// Community itself; it says the subject now.
	private void goToSubject() {
		if (destroyed || examplesKey == null || openOther == null ||
				others.find(openOther) == null || browser.wasRestored() ||
				!browser.level().equals(Level.root(examplesKey)
						.enter(Explore.COMMUNITY)) ||
				home().equals(browser.level())) {
			return;
		}
		goHome();
		if (panel.isShown()) {
			aligned.scrolls();
			browser.scrollToSelected();
		}
	}

	// Whether the drawer is out of sight and opens at home the next time. One
	// just told to open on an unpacked folder is not seen yet, and one made
	// again after a turn keeps its place until it is opened.
	private boolean startsAtHome() {
		return !showsUnpacked && !panel.isShown() && !browser.wasRestored();
	}

	// Goes to where the file in the editor is, or where it was tapped on.
	private void goHome() {
		browser.go(home());
		aligned.set(open);
		guessed = isUnread(open);
	}

	// Folders were read: where they are those round the file in the editor,
	// a level guessed before is put right, unless it is in sight.
	private void settle() {
		if (!guessed || isUnread(open)) {
			return;
		}
		guessed = false;
		// Both as shown: the library's root is the top.
		if (startsAtHome() && !browser.shown(home()).equals(
				browser.shown(browser.level()))) {
			goHome();
		}
	}

	private static boolean isUnread(@Nullable Item.Place file) {
		return file != null && Kept.of(file.level().key()).known == null;
	}

	// Goes there only if another file came into the editor and its level
	// is not the one shown: that one keeps its list.
	private void alignWithFile() {
		if (showsUnpacked) {
			// After a turn the file comes back later than the folder.
			aligned.set(open);
			return;
		}
		// Both as shown: the library's root is the top.
		if (aligned.goes(open, browser.shown(browser.level()),
				browser.shown(home()))) {
			goHome();
		}
	}

	@NonNull
	private Level home() {
		if (open != null) {
			Level explore = examplesKey != null
					? Level.root(examplesKey)
					: null;
			Level back = cameFrom != null ? cameFrom.comeback(
					listed(open)) : null;
			if (openOther != null) {
				back = Explore.listsOthers(back, examplesKey);
			}
			// Explore itself holds no shader: one kept from a version
			// where it did lies in its place now.
			return back != null && !back.equals(explore)
					? browser.shown(back)
					: openOther != null && others != null && explore != null
					? others.levelOf(explore)
					: browser.shown(outsideProject(open.level()));
		}
		return Explore.start(first, examplesKey, libraryKey != null
				? Level.root(libraryKey)
				: Level.TOP);
	}

	// A project is one picture: its files are in the row over the code.
	@NonNull
	private static Level outsideProject(@NonNull Level level) {
		Contents known = level.path() != null
				? Kept.of(level.key()).known
				: null;
		return known != null
				? Level.folder(level.key(), known.listing(level.path()))
				: level;
	}

	// Where place is listed: a shader of somebody else by what the site
	// calls it, not in what was fetched of it.
	@Nullable
	private Item.Place listed(@Nullable Item.Place place) {
		return place != null && openOther != null
				? Others.place(openOther)
				: place;
	}

	// What the top says while the shaders move and the library opens.
	@NonNull
	private Notice moving() {
		return new Notice(Notice.Kind.READING,
				activity.getString(R.string.library_moving), List.of());
	}

	/** The library could not be opened, as message says: the top does. */
	public void setLibraryFailed(@NonNull String message) {
		setWaiting(new Notice(Notice.Kind.FAILED, message));
		// A ZIP can go into another folder.
		zips.setReady();
	}

	private void openLibrary() {
		setWaiting(moving());
		host.onOpenLibrary();
	}

	private void setWaiting(@NonNull Notice notice) {
		storageRoot.setWaiting(notice);
		browser.refresh();
		if (chooser != null) {
			chooser.browser().refresh();
		}
	}

	@NonNull
	private Source source() {
		Level level = browser.level();
		return browser.source(level.key()).at(level);
	}

	/** What the row over the code lists and does. */
	@NonNull
	RowFiles rowFiles(@NonNull RowFiles.Opener opener) {
		rowFiles.setOpener(opener);
		return rowFiles;
	}

	/** The shaders of other people, or null where none are. */
	@Nullable
	OtherShaders others() {
		return others;
	}

	private void tap(@NonNull Item item) {
		String key = item.row() != null ? item.row().file() : null;
		long shader = LibraryRoot.shader(key);
		if (others != null) {
			// The last tap is the one that counts.
			others.cancel();
		}
		Item.Place seen = LastOpened.place(key);
		if (seen != null) {
			OpenedFrom list = listOf(item, browser.level());
			OpenedFrom.Entry entry = new OpenedFrom.Entry(seen.level().key(),
					seen.key());
			openFile(entry.key(), ProjectPath.parse(entry.path()).value(),
					list != null ? list
					: new OpenedFrom(OpenedFrom.Kind.RECENT, null,
					List.of(entry)));
			close();
			return;
		} else if (others != null && Others.id(key) != null) {
			OpenedFrom list = listOf(item, browser.level());
			openOther(Others.id(key), list != null && list.kind() !=
					OpenedFrom.Kind.SEARCH
					? list.at(browser.level())
					: list);
			return;
		} else if (shader > -1) {
			host.onOpenShader(shader);
			close();
			return;
		} else if (item.row() != null && item.row().kind() == Row.Kind.TEXT &&
				Readme.is(key.substring(key.lastIndexOf('/') + 1))) {
			showReadme(browser.folder() != null && !browser.isSearching()
					? browser.folder().page(key)
					: key, null);
			return;
		}
		switch (item.tap()) {
			case COMPARE, UPDATE, GO_ON, MERGE_ON -> host.onCompareLibrary(browser.level().key(),
					browser.listing().intro().key());
			case READ_README -> showReadme(
					browser.listing().intro().key(), null);
			case OPEN, OPEN_AND_RUN, SHOW_IMAGE -> {
				OpenedFrom list = listOf(item, browser.level());
				tappedIn = list != null && list.kind() !=
						OpenedFrom.Kind.SEARCH
						? list.at(browser.level())
						: list;
				CodeSearch.Place landing = browser.takeLanding();
				String in = browser.level().key();
				// Before the file is asked for, which can end later.
				if (landing != null && in != null) {
					host.onLand(in, ProjectPath.parse(item.row().key()).value(),
							landing.line(), landing.column(), landing.word());
				}
				if (source().open(item.row(),
						item.tap() == Tap.OPEN_AND_RUN)) {
					close();
				}
			}
			case SAY_WHY -> {
				// A file too large, or a place still being opened or
				// that cannot be: nothing a tap does is nothing. Such a
				// row's line says what it waits for or why.
				Row row = item.row();
				String why = row.picture().spoken() ==
						Row.Picture.Spoken.CANNOT_OPEN
						? activity.getString(R.string.nav_cannot_open_tap,
								row.name())
						: row.detail();
				tell(why != null
						? why
						: activity.getString(R.string.library_moving));
			}
			default -> {
			}
		}
	}

	// The list the shader of item, tapped in the level shown, stands in:
	// the search that found it, Recent, All shaders, a folder of Explore or
	// the folder. Null for what is no shader.
	@Nullable
	private OpenedFrom listOf(@NonNull Item item, @NonNull Level shown) {
		OpenedFrom found = browser.takeFoundIn();
		Row row = item.row();
		FolderSource folder = browser.folder();
		if (found != null || row == null || folder == null) {
			return found;
		}
		boolean explore = shown.key() != null &&
				shown.key().equals(examplesKey);
		if (explore && others != null) {
			return others.listOf(row, browser.listing(), shown.path() != null
					? browser.listing().title()
					: null, shown, Item.Place.of(shown, row.key(),
					browser.mounts()));
		}
		return OpenedFrom.tapped(item, shown,
				browser.listing().rows(explore), browser.mounts(),
				folder.latest(), explore, folder.name(),
				folder.called(shown.path()), storageRoot.opened());
	}

	// As an example opens from list, once it is on the phone.
	private void openOther(@NonNull String id, @Nullable OpenedFrom list) {
		others.open(id, shown -> opened(shown, list));
	}

	private void opened(@NonNull Projects.Shown shown,
			@Nullable OpenedFrom list) {
		if (host.onOpenFile(shown.id(), shown.path(), false, null, list)) {
			close();
		}
	}

	/**
	 * Open the shader of Community with id as a tap on it opens it,
	 * which no list led to, once the list says the site has it. Without
	 * id, go on with the one a screen before this one waited for.
	 *
	 * @param missing called after why the shader cannot be had was told
	 * @return whether there is a shader to wait for: not where no shader
	 * of other people can be had
	 */
	boolean openLinked(@Nullable String id, @NonNull Runnable missing) {
		return others != null &&
				others.openLinked(id, shown -> opened(shown, null), missing);
	}

	// The README with key of the folder shown, rendered in its sheet, as
	// it was saved if saved is not null.
	private void showReadme(@NonNull String key, @Nullable Bundle saved) {
		FolderSource folder = browser.folder();
		OpenProject project = folder != null ? folder.project() : null;
		if (project == null) {
			return;
		}
		ProjectPath path = ProjectPath.parse(key).value();
		ProjectFiles files = project.files();
		// Its text as it is in the editor, unsaved changes too. So many
		// characters are at least as many bytes.
		Document document = project.document(path);
		String text = document != null
				? document.text().substring(0, Math.min(
						document.text().length(), MarkdownRender.HEAD + 1))
				: null;
		if (readmeSheet != null) {
			readmeSheet.dismiss();
		}
		readme = new Item.Place(Level.root(folder.key()), key);
		readmeSheet = new ReadmeSheet(activity, path,
				new MarkdownView.Files() {
					@Override
					public byte[] read(@NonNull String at, int limit)
							throws IOException {
						byte[] head = !at.equals(key)
								? null
								: text != null
								? text.getBytes(StandardCharsets.UTF_8)
								: files.head(path, limit);
						if (head != null) {
							return head;
						}
						// A picture larger than limit is not read in part.
						ProjectFiles.Read read = files.read(
								ProjectPath.parse(at).value(), limit);
						if (read instanceof ProjectFiles.Content content) {
							return content.bytes();
						}
						throw new IOException(SaidWords.of(activity,
								read instanceof ProjectFiles.Failed failed
										? failed.said()
										: Said.of(Said.Kind.IS_GONE)));
					}

					@Override
					public void open(@NonNull String at) {
						Bundle from = readmeState();
						openLinked(folder, at, from);
					}
				}, () -> openAsText(folder, key));
		if (saved != null) {
			readmeSheet.restore(saved);
		} else {
			readmeSheet.show();
		}
	}

	// As a tap on its row does, if it is listed here. The editor says why
	// it opens no folder.
	private void openLinked(@NonNull FolderSource folder,
			@NonNull String key, @Nullable Bundle from) {
		OpenProject project = folder.project();
		if (folder != browser.folder() || project == null) {
			return;
		}
		enterFolder(folder.key(), project.files(),
				ProjectPath.parse(key).value(),
				() -> folder == browser.folder() &&
						panel.isShown(),
				() -> {
					openRow(folder, key);
					// The file may be read before it opens: the opener takes it.
					following = from;
				});
	}

	/** The README is read again over the drawer, as it was saved. */
	void readAgain(@NonNull Bundle readme) {
		String path = readme.getString(README_PATH, "");
		int slash = path.lastIndexOf('/');
		pendingReadme = readme;
		browser.go(Level.folder(readme.getString(README_IN),
				slash < 0 ? null : path.substring(0, slash)));
		panel.open();
	}

	/**
	 * Goes into the folder at path of the files of the folder opened with
	 * key, with the drawer shown, if the files list it as a folder; else
	 * runs otherwise. Asked off the main thread; only the last ask is
	 * answered, and only while current says so.
	 */
	public void enterFolder(@NonNull String key, @NonNull ProjectStore files,
			@NonNull ProjectPath path, @NonNull Supplier<Boolean> current,
			@NonNull Runnable otherwise) {
		int asked = ++linkAsked;
		listings.execute(() -> {
			boolean folder = FolderLink.isFolder(files, path);
			handler.post(() -> {
				if (asked != linkAsked || !isActivityAlive() ||
						!current.get()) {
					return;
				} else if (folder) {
					browser.go(Level.folder(key, path.toString()));
					panel.open();
				} else {
					otherwise.run();
				}
			});
		});
	}

	private void openRow(@NonNull FolderSource folder, @NonNull String key) {
		String shown = readme.key();
		if (Readme.is(key.substring(key.lastIndexOf('/') + 1)) &&
				key.lastIndexOf('/') == shown.lastIndexOf('/') &&
				key.regionMatches(0, shown, 0, key.lastIndexOf('/') + 1)) {
			// Another language of the page: the very one, whatever the
			// reader's is.
			showReadme(key, null);
			return;
		}
		for (Item item : Item.of(browser.listing(), browser.level(), open,
				running, used)) {
			if (item.row() != null && item.row().key().equals(key) &&
					item.tap() != Tap.ENTER) {
				tap(item);
				return;
			}
		}
		openAsText(folder, key);
	}

	// Or as the picture its bytes say it is.
	private void openAsText(@NonNull FolderSource folder,
			@NonNull String key) {
		folder.at(browser.level()).open(new Row(key, Row.Kind.TEXT,
				Face.of(Row.Kind.TEXT, key, null),
				key.substring(key.lastIndexOf('/') + 1), null, 0, null,
				Set.of(), Set.of()), false);
	}

	private void saveReadme(@NonNull Bundle state) {
		Bundle shown = readmeState();
		state.putBundle(README, shown != null ? shown : pendingReadme);
	}

	// What shows it again, or null when it is not shown.
	@Nullable
	private Bundle readmeState() {
		Bundle shown = readmeSheet != null ? readmeSheet.save() : null;
		if (shown != null) {
			shown.putString(README_PATH, readme.key());
			shown.putString(README_IN, readme.level().key());
		}
		return shown;
	}

	// Once its folder is open; not over another that is shown by now.
	private void restoreReadme() {
		Bundle state = pendingReadme;
		FolderSource folder = browser.folder();
		if (state == null || folder == null) {
			return;
		} else if (!folder.key().equals(state.getString(README_IN))) {
			pendingReadme = null;
		} else if (folder.project() != null) {
			pendingReadme = null;
			showReadme(state.getString(README_PATH), state);
		}
	}

	/**
	 * What New does here: a folder to open, a file or folder in the folder
	 * shown, or a shader in the library where nothing can be made.
	 */
	void tapNew() {
		if (browser.listing().bar() == Listing.Bar.OPEN_FOLDER) {
			pick(true);
		} else if (browser.listing().readOnly()) {
			showNewShader();
		} else {
			// All shaders is no folder: a shader is made in the library.
			Level shown = browser.level();
			showNew(shown.isAll() ? shown.up() : shown, NewSheet.Kind.SHADER);
		}
	}

	private void showNew(@NonNull Level in, @NonNull NewSheet.Kind kind) {
		forgetTap();
		if (sheet != null) {
			sheet.dismiss();
		}
		sheet = newSheet(kind);
		createIn(in);
	}

	// The sheet creates in the folder of level from now on.
	private void createIn(@NonNull Level level) {
		newFile.show(sheet, level);
		setLocation();
	}

	private void setLocation() {
		sheet.setLocation(Crumb.names(browser.path(newFile.level())));
	}

	private void saveNew(@NonNull Bundle state) {
		Bundle made = sheet != null ? sheet.save(chooser != null) : null;
		if (made == null) {
			return;
		}
		state.putBundle(NEW, made);
		state.putString(NEW_IN, newFile.level().name());
		state.putString(NEW_READS, Objects.toString(newFile.reads, null));
		if (chooser != null) {
			Bundle chosen = new Bundle();
			chooser.browser().save(chosen);
			state.putBundle(CHOOSER, chosen);
		}
	}

	// As it was before a rotation, and what is chosen over it.
	private void restoreNew(@NonNull Bundle state) {
		sheet = newSheet(NewSheet.Kind.SHADER);
		sheet.restore(state.getBundle(NEW));
		createIn(Level.of(state.getString(NEW_IN)));
		if (state.getString(NEW_READS) != null) {
			askPass(state.getString(NEW_READS));
		}
		if (state.getBundle(CHOOSER) != null) {
			chooseLocation(state.getBundle(CHOOSER));
		}
	}

	/** The folder of one's own chosen as a library, and its name. */
	interface LibraryChosen {
		void accept(@NonNull Level level, @NonNull String name);
	}

	void chooseLibrary(@NonNull LibraryChosen chosen) {
		chooseLibrary(null, chosen);
	}

	/** title: what the folder is asked for, null to add it to a shader. */
	void chooseLibrary(@Nullable String title,
			@NonNull LibraryChosen chosen) {
		choose(Level.folder(projects.libraryKey(), null), null, null, null,
				level -> {
					String name = chooser.name(level);
					chooser.dismiss();
					chosen.accept(level, name);
				});
		chooser.library(title);
	}

	// Another folder to create in, from the drawer's own list.
	private void chooseLocation(@Nullable Bundle state) {
		choose(newFile.level(), null, null, state, level -> {
			createIn(level);
			chooser.dismiss();
		});
	}

	private void choose(@NonNull Level at,
			@Nullable FolderChoice.Moving moving,
			@Nullable String moved, @Nullable Bundle state,
			@NonNull Consumer<Level> chosen) {
		choose(at, moving, moved, state, chosen, () -> {
		});
	}

	private void choose(@NonNull Level at,
			@Nullable FolderChoice.Moving moving,
			@Nullable String moved, @Nullable Bundle state,
			@NonNull Consumer<Level> chosen, @NonNull Runnable dismissed) {
		FolderChooser[] made = {null};
		made[0] = new FolderChooser(activity, holds, listings, handler,
				storageRoot, libraryRoot, at, moving, moved, state,
				new FolderChooser.Host() {
					@Override
					public void onUse(@NonNull Level level) {
						chosen.accept(level);
					}

					@Override
					public void onElsewhere(@Nullable Uri was) {
						pick(pickLocation, true, was);
					}

					@Override
					public void onTop() {
						loadRecent();
					}

					@Override
					public void onRetryTop() {
						openLibrary();
					}

					@Override
					public void onMade(@NonNull String key,
							@NonNull ProjectPath path) {
						reread(key, path);
					}

					@Override
					public void onDismissed() {
						// Told late: another may be open by now.
						if (chooser == made[0]) {
							chooser = null;
						}
						dismissed.run();
					}
				});
		chooser = made[0];
	}

	@NonNull
	private NewSheet newSheet(@NonNull NewSheet.Kind kind) {
		return new NewSheet(activity, kind, new NewSheet.Listener() {
			@Override
			public void onCreate(@NonNull NewSheet.Kind kind,
					@NonNull String name) {
				if (newFile.isShowing()) {
					newFile.create(kind, name);
				}
			}

			@Override
			public void onChangeLocation() {
				chooseLocation(null);
			}

			@Override
			public void onDismissed() {
				newFile.dismissed();
				sheet = null;
			}
		});
	}

	// The sheet creates in the folder chosen from now on.
	private void onLocationPicked(@NonNull ActivityResult result) {
		Intent data = result.getData();
		Uri uri = data != null ? data.getData() : null;
		if (result.getResultCode() != Activity.RESULT_OK || uri == null ||
				sheet == null && chooser == null) {
			return;
		}
		projects.openTree(uri, data.getFlags(), opened -> {
			loadRecent();
			OpenProject project = opened.project();
			if (project != null) {
				holds.hold(project);
			}
			if (sheet != null && !zips.isChoosing() && isActivityAlive() &&
					opened.id() != null) {
				// A folder of the library is where it is.
				createIn(Level.folder(opened.id(), opened.part()));
				storageRoot.setLost(opened.id(), false);
				if (chooser != null) {
					chooser.dismiss();
				}
			} else if (chooser != null && isActivityAlive() &&
					opened.id() != null) {
				// Chosen for a library or a ZIP: go into it there.
				storageRoot.setLost(opened.id(), false);
				chooser.browser().go(Level.folder(opened.id(),
						opened.part()));
			} else if (chooser != null && isActivityAlive()) {
				chooser.tell(R.string.nav_cannot_open_folder);
			}
			// The sheet holds it now, if it takes it.
			if (project != null) {
				holds.release(project);
			}
		});
	}

	// The folder that holds what was created is read again.
	void reread(@NonNull String key, @NonNull ProjectPath path) {
		rowFiles.reread();
		FolderSource folder = folder(key);
		if (folder != null) {
			folder.deed();
			folder.reread(Item.Place.file(key, path.toString()).level());
		}
		loadRecent();
		choosing.recheck();
	}

	// Reload where it does something; in "On this phone" what removes all.
	void showLevelMenu() {
		Level level = browser.level();
		if (others == null || !others.areIn(level) ||
				!Explore.KEPT.equals(Explore.below(level.path()))) {
			showLevelMenu(List.of());
			return;
		}
		others.onPhone(held -> {
			if (!destroyed) {
				showLevelMenu(held);
			}
		});
	}

	private void showLevelMenu(@NonNull List<CommunityShaders.Versions> held) {
		PopupMenu popup = new PopupMenu(panel.view().getContext(), panel.menu(),
				Gravity.END);
		Menu items = popup.getMenu();
		MenuCompat.setGroupDividerEnabled(items, true);
		if (git != null) {
			// Above the rest, set apart from it.
			git.addActions(items, null, browser.level());
		}
		if (browser.listing().size() > 0) {
			items.add(Menu.NONE, R.string.nav_choose, Menu.NONE,
					R.string.nav_choose);
		}
		if (browser.listing().bar() != Listing.Bar.SEARCH) {
			addOpen(items);
		}
		// The app's own examples never change while it runs.
		FolderSource folder = browser.folder();
		if (asksSite(browser.level()) ||
				folder != null && !folder.isExamples()) {
			items.add(2, R.string.nav_reload, Menu.NONE, R.string.nav_reload);
		}
		for (CommunityShaders.Versions one : held) {
			if (!one.changed() && !isOpenVersion(one.shader())) {
				items.add(2, R.string.nav_remove_all, Menu.NONE,
						R.string.nav_remove_all);
				break;
			}
		}
		items.add(3, R.string.settings, Menu.NONE, R.string.settings);
		popup.setOnMenuItemClickListener(item -> {
			if (item.getItemId() != R.string.nav_reload) {
				MenuFocus.keep();
			}
			if (item.getItemId() == R.string.settings) {
				close();
				host.onSettings();
			} else if (item.getItemId() == R.string.nav_choose) {
				choosing.begin();
			} else if (item.getItemId() == R.string.nav_remove_all) {
				removeAll(held);
			} else if (!open(item.getItemId())) {
				panel.setReloading(true);
				reload();
			}
			return true;
		});
		Runnable back = MenuFocus.opened(panel.menu());
		popup.setOnDismissListener(closed -> back.run());
		popup.show();
	}

	// The level shown is read again: Community asks the site, a folder
	// its storage.
	void reload() {
		Level level = browser.level();
		if (asksSite(level)) {
			others.reload(said -> {
				panel.setReloading(false);
				if (said != null) {
					panel.view().announceForAccessibility(said);
				}
			});
			return;
		}
		if (browser.folder() != null) {
			browser.folder().reread(level);
		}
		loadRecent();
		browser.refresh();
		panel.setReloading(false);
	}

	// Explore and Community list what the site has.
	private boolean asksSite(@NonNull Level level) {
		return others != null && others.areIn(level) && !Explore.EXAMPLES.equals(
				Explore.place(level.path()));
	}

	// Only Explore has more than one order.
	private void showOrderMenu(@NonNull View anchor) {
		List<Catalog.Order> orders = others.orders();
		int[] titles = new int[orders.size()];
		for (int i = 0; i < titles.length; ++i) {
			titles[i] = OtherShaders.title(orders.get(i));
		}
		showChoice(anchor, titles, orders.indexOf(others.order(browser.level())),
				chosen -> {
					ShaderEditorApp.preferences.setExploreOrder(
							orders.get(chosen));
					others.look(true);
				});
	}

	// One of titles, by its index.
	private void showChoice(@NonNull View anchor, @NonNull int[] titles,
			int current, @NonNull Consumer<Integer> chosen) {
		PopupMenu popup = new PopupMenu(panel.view().getContext(), anchor,
				Gravity.END);
		Menu choice = popup.getMenu();
		for (int i = 0; i < titles.length; ++i) {
			choice.add(Menu.NONE, i, Menu.NONE, titles[i])
					.setChecked(i == current);
		}
		// One of them, marked at the end of its row.
		choice.setGroupCheckable(Menu.NONE, true, true);
		popup.setOnMenuItemClickListener(item -> {
			chosen.accept(item.getItemId());
			browser.refresh();
			return true;
		});
		Runnable back = MenuFocus.opened(anchor);
		popup.setOnDismissListener(closed -> back.run());
		browser.stay(popup::show);
	}

	private void addOpen(@NonNull Menu openMenu) {
		openMenu.add(Menu.NONE, R.string.nav_open_folder_more, Menu.NONE,
				R.string.nav_open_folder_more);
		openMenu.add(Menu.NONE, R.string.nav_open_file_more, Menu.NONE,
				R.string.nav_open_file_more);
		openMenu.add(Menu.NONE, R.string.nav_import_zip, Menu.NONE,
				R.string.nav_import_zip);
		if (git != null) {
			git.addClone(openMenu);
		}
	}

	// Do what the entry id of addOpen says; whether it is one.
	private boolean open(int id) {
		if (id == R.string.nav_import_zip) {
			try {
				pickZip.launch(LibraryBackup.chooser(activity));
			} catch (ActivityNotFoundException e) {
				Message.show(activity, R.string.nav_cannot_pick);
			}
		} else if (id == R.string.nav_open_folder_more ||
				id == R.string.nav_open_file_more) {
			pick(id == R.string.nav_open_folder_more);
		} else {
			return false;
		}
		return true;
	}

	// Asked only where something of one's own goes with it.
	private void remove(@NonNull CommunityShaders.Versions held) {
		String name = held.shader().name();
		if (!held.changed()) {
			removeShader(held);
			return;
		}
		new MaterialAlertDialogBuilder(activity)
				.setTitle(activity.getString(R.string.nav_remove_phone_title,
						name))
				.setMessage(R.string.nav_remove_phone_changes)
				.setPositiveButton(R.string.nav_remove,
						(d, which) -> removeShader(held))
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	// The open one closes, as a deleted file does, and Undo opens it.
	private void removeShader(@NonNull CommunityShaders.Versions held) {
		Closed closed = isOpenVersion(held.shader())
				? host.onCloseOpen()
				: null;
		leaveOut(List.of(held), activity.getString(R.string.nav_removed_phone,
				held.shader().name()), closed);
	}

	// Those with something of one's own and the open one stay.
	private void removeAll(@NonNull List<CommunityShaders.Versions> held) {
		List<CommunityShaders.Versions> going = new ArrayList<>();
		List<String> changed = new ArrayList<>();
		String open = null;
		long frees = 0;
		for (CommunityShaders.Versions one : held) {
			if (one.changed()) {
				changed.add(one.shader().name());
			} else if (isOpenVersion(one.shader())) {
				open = one.shader().name();
			} else {
				going.add(one);
				frees += one.bytes();
			}
		}
		StringBuilder said = new StringBuilder(activity.getResources()
				.getQuantityString(R.plurals.nav_removed_shaders, going.size(),
						going.size()));
		said.append(' ').append(activity.getString(R.string.nav_frees,
				Formatter.formatShortFileSize(activity, frees)));
		if (changed.size() == 1) {
			said.append(' ').append(activity.getString(
					R.string.nav_stays_changed, changed.get(0)));
		} else if (changed.size() > 1) {
			said.append(' ').append(activity.getResources().getQuantityString(
					R.plurals.nav_stay_changed, changed.size(),
					changed.size()));
		}
		if (open != null) {
			said.append(' ').append(activity.getString(
					R.string.nav_stays_open, open));
		}
		leaveOut(going, said.toString(), null);
	}

	// Listed as gone at once; the files go with the message, unless Undo,
	// which also opens closed again.
	private void leaveOut(@NonNull List<CommunityShaders.Versions> going,
			@NonNull String said, @Nullable Closed closed) {
		others.leaveOut(going);
		leftOut();
		var left = new CommunityHold.Left(going, said, closed);
		others.left(left);
		sayLeft(left);
	}

	private void sayLeft(@NonNull CommunityHold.Left left) {
		tell(left.said(), () -> {
			others.keep(left.going());
			Closed closed = left.closed();
			if (closed != null) {
				host.onOpenFile(closed.key(), closed.path(), false, null,
						null);
			}
		}, () -> {
			// A message that goes with its screen decides nothing.
			if (destroyed) {
				return;
			}
			// A later removal's message may stand by now.
			if (others.left() == left) {
				others.left(null);
			}
			others.remove(left.going());
		});
	}

	private boolean isOpenVersion(@NonNull Index.Shader shader) {
		return shown != null && shown.isOf(shader.ids());
	}

	// "On this phone" with nothing left on it is left for Community.
	private void leftOut() {
		Level level = browser.level();
		if (others != null && others.areIn(level) &&
				Explore.KEPT.equals(Explore.below(level.path()))) {
			others.onPhone(held -> {
				if (!destroyed && held.isEmpty() &&
						level.equals(browser.level())) {
					browser.go(level.up());
				}
			});
		}
	}

	/** Shows all shaders: where Last opened stands above them, by that. */
	void showAll() {
		if (libraryKey != null) {
			enter(Level.root(libraryKey).enter(Level.ALL));
		}
		panel.open();
	}

	/** Shows the folder the file at path of key lies in. */
	void showFolderOf(@NonNull String key, @NonNull ProjectPath path) {
		String folder = HalfUpdate.place(path).getFolder();
		enter(folder.isEmpty()
				? Level.root(key)
				: Level.folder(key, folder));
		panel.open();
	}

	// Going to the level shown would throw its list to the top.
	private void enter(@NonNull Level level) {
		if (browser.isSearching() || !browser.shown(level).equals(
				browser.shown(browser.level()))) {
			browser.go(level);
		}
	}

	private void tell(@NonNull String message) {
		tell(message, null, null);
	}

	// With one thing to do about it.
	private void offer(@NonNull String message, @StringRes int action,
			@NonNull Runnable run) {
		Message.hold(Message.make(activity, message, Snackbar.LENGTH_LONG)
				.setAction(action, v -> run.run()));
	}

	// gone: once the message with Undo is.
	private void tell(@NonNull String message, @Nullable Runnable undo,
			@Nullable Runnable gone) {
		if (undo == null) {
			Message.show(activity, message);
			return;
		}
		Snackbar bar = Message.make(activity, message, Snackbar.LENGTH_LONG)
				.setAction(R.string.undo, v -> {
					forgetTap();
					// A screen reader's tap is no touch: what Undo tells is
					// an answer all the same.
					Message.letGo();
					undo.run();
				});
		if (gone != null && !endsSeen(bar, gone)) {
			return;
		}
		Message.hold(bar);
	}

	// Run gone once bar, which offers to undo, is. Its time runs only while
	// it can be seen: the screen left takes it down and tells what stands
	// once it is back. False where it cannot be seen now.
	private boolean endsSeen(@NonNull Snackbar bar, @NonNull Runnable gone) {
		Lifecycle life = activity.getLifecycle();
		if (offerWatcher == null) {
			offerWatcher = new DefaultLifecycleObserver() {
				@Override
				public void onStop(@NonNull LifecycleOwner owner) {
					if (offerBar != null) {
						offerBar.removeCallback(offerEnds);
						Message.dismiss(offerBar);
						offerBar = null;
						offerUnseen = true;
					}
				}

				@Override
				public void onStart(@NonNull LifecycleOwner owner) {
					if (offerUnseen) {
						offerUnseen = false;
						folderActions.sayOffered();
					}
				}
			};
			life.addObserver(offerWatcher);
		}
		if (!life.getCurrentState().isAtLeast(Lifecycle.State.STARTED)) {
			offerUnseen = true;
			return false;
		}
		offerEnds = new Snackbar.Callback() {
			@Override
			public void onDismissed(Snackbar dismissed, int event) {
				// Told twice when another message comes while it goes.
				dismissed.removeCallback(this);
				if (offerBar == dismissed) {
					offerBar = null;
				}
				gone.run();
			}
		};
		bar.addCallback(offerEnds);
		offerBar = bar;
		return true;
	}

	void close() {
		panel.close();
	}

	/**
	 * Something else is asked for: a file tapped before, here or in the row
	 * over the code, does not open anymore. Call it at the asking, as what
	 * was asked for may come after a newer tap.
	 */
	void forgetTap() {
		browser.forgetTap();
		rowFiles.forgetTap();
	}

	// It opens again where it was left.
	private void shareFolder(@NonNull String key,
			@Nullable ProjectPath folder) {
		close();
		host.onShareFolder(key, folder);
	}
}
