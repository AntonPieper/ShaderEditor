package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.text.SpannableString;
import android.text.format.Formatter;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.graphics.Insets;
import androidx.core.util.Consumer;
import androidx.core.util.Supplier;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.MenuCompat;
import androidx.core.view.MenuItemCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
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
import de.markusfisch.android.shadereditor.graphics.OldPlaceholder;
import de.markusfisch.android.shadereditor.adapter.NavigationAdapter;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.fragment.LibraryBackup;
import de.markusfisch.android.shadereditor.markdown.MarkdownRender;
import de.markusfisch.android.shadereditor.community.Catalog;
import de.markusfisch.android.shadereditor.community.CommunityShaders;
import de.markusfisch.android.shadereditor.community.Index;
import de.markusfisch.android.shadereditor.navigation.Aligned;
import de.markusfisch.android.shadereditor.navigation.Contents;
import de.markusfisch.android.shadereditor.navigation.Crumb;
import de.markusfisch.android.shadereditor.navigation.Face;
import de.markusfisch.android.shadereditor.navigation.FileActions;
import de.markusfisch.android.shadereditor.navigation.Explore;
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
import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.LibraryMove;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.Previews;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectSessions;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.view.SystemBarMetrics;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.MarkdownView;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.NewSheet;
import de.markusfisch.android.shadereditor.widget.ReadmeSheet;
import de.markusfisch.android.shadereditor.widget.TouchThruDrawerLayout;

/**
 * The drawer as one column of levels. It shows what a source lists and
 * hands taps back to that source.
 */
public class NavigationDrawer implements ShaderList {
	public interface Host extends ImageSheets.Editor {
		/**
		 * Open the file at path of the folder or single file opened
		 * before with key in the editor; return whether it is being
		 * opened.
		 */
		boolean onOpenFile(@NonNull String key, @NonNull ProjectPath path,
				boolean single, @Nullable Bundle from,
				@Nullable OpenedFrom list);

		/** Open the saved state at path of the folder key. */
		void onOpenState(@NonNull String key, @NonNull ProjectPath path);

		/** Open a file, as one just made in a folder, to write in. */
		void onOpenMade(@NonNull String key, @NonNull ProjectPath path);

		/** Show the file at path of key; what runs stays. */
		void onShowFile(@NonNull String key, @NonNull ProjectPath path);

		/** Compare the folder at path of key, a copy, with its library. */
		void onCompareLibrary(@NonNull String key, @NonNull String path);

		/** Open the shader of the database with id, which was not moved. */
		void onOpenShader(long id);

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

		/** Choose what to share of folder of key, null for all of it. */
		void onShareFolder(@NonNull String key,
				@Nullable ProjectPath folder);

		/** What runs is to be built again, though no text changed. */
		void onReadOtherwise();

		/** Whether something lies over the code and what is at its foot. */
		boolean isCodeCovered();

		void onSettings();

		/**
		 * Save a copy of the shader open, of what the editor shows, as
		 * About's Save a copy of it.
		 */
		void onSaveCopyOfOpen();

		/**
		 * Do entry of About, Set as wallpaper, Save a copy or Share, with
		 * whole, never with the shader open.
		 */
		void onWhole(@NonNull AboutMenu.Entry entry,
				@NonNull Projects.Whole whole);
	}

	/** A file that was closed: the one at path of key. */
	public record Closed(@NonNull String key, @NonNull ProjectPath path) {
	}

	private static final int UNDO_MILLIS = 10000;
	// What the site calls an example of the app before its name.
	private static final String EXAMPLE = "shadereditor/";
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
	private final DrawerLayout drawerLayout;
	private final View drawer;
	private final Host host;
	private final View menu;
	private final SwipeRefreshLayout refresh;
	private final MaterialButton newButton;
	private final View openButton;
	private final View choices;
	private final View searchButton;
	private final View searchField;
	private final FolderBrowser browser;
	@Nullable
	private final GitDrawer git;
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
	// What a drag let go before the drawer opened gives back.
	@Nullable
	private View focusBeforeOpening;
	private boolean keyboardBeforeOpening;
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
			@NonNull ProjectHolds holds,
			@NonNull Host host) {
		this.activity = activity;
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
		LibraryBackup.setOnImported(onImported);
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
					public void open(@NonNull String key,
							@NonNull ProjectPath path) {
						if (host.onOpenFile(key, path, false, null, null)) {
							close();
						}
					}

					@Override
					public void share(@NonNull String key,
							@NonNull ProjectPath folder) {
						shareFolder(key, folder);
					}

					@Override
					public void changed(@NonNull String key,
							@NonNull ProjectPath path) {
						reread(key, path);
					}

					@Override
					public void show(@NonNull String key,
							@NonNull ProjectPath path) {
						host.onShowFile(key, path);
					}

					@Override
					public void chooseFolder(@NonNull Level from,
							@NonNull String file,
							@NonNull FolderActions.Chosen chosen) {
						choose(from, from, file, null, level -> {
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
				});
		imageSheets = new ImageSheets(activity, host, folderActions,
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
					public void onFolder(@NonNull String key,
							@NonNull ProjectPath path) {
						reread(key, path);
						browser.go(Level.folder(key, path.toString()));
						drawerLayout.openDrawer(drawer);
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
			public void showImage(@NonNull ProjectPath path) {
				NavigationDrawer.this.showImage(path);
			}

			@Override
			public void openState(@NonNull ProjectPath path) {
				OpenProject project = rowFiles.project();
				if (project != null) {
					host.onOpenState(project.id(), path);
				}
			}

			@Override
			public void add(@NonNull String path) {
				if (open != null) {
					showNew(Level.folder(open.level().key(), path),
							NewSheet.Kind.SHADER);
				}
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
				drawerLayout.openDrawer(drawer);
				showsUnpacked = true;
			}
		});

		// Takes the place of the old drawer, from the top edge to the
		// bottom edge.
		drawerLayout = holdScreen(activity);
		drawer = activity.getLayoutInflater().inflate(
				R.layout.navigation_drawer, drawerLayout, false);
		drawer.getLayoutParams().width = getDrawerWidth(0);
		drawerLayout.addView(drawer);
		ViewCompat.setOnApplyWindowInsetsListener(drawer, (v, insets) -> {
			Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() |
					WindowInsetsCompat.Type.displayCutout());
			// Its content is as wide beside a bar or a cutout.
			v.getLayoutParams().width = getDrawerWidth(bars.left);
			// What is found stands above the keyboard.
			v.setPadding(bars.left, bars.top, 0, isSearching()
					? SystemBarMetrics.bottomInset(v, insets)
					: bars.bottom);
			return insets;
		});
		clearSystemBars(activity);

		menu = drawer.findViewById(R.id.navigation_menu);
		menu.setOnClickListener(v -> showLevelMenu());
		refresh = drawer.findViewById(R.id.navigation_refresh);
		refresh.setOnRefreshListener(this::reload);
		// The list shown is inside a frame, which never scrolls itself.
		refresh.setOnChildScrollUpCallback((parent, child) -> isScrolled());
		newButton = drawer.findViewById(R.id.navigation_new);
		openButton = drawer.findViewById(R.id.navigation_open);
		choices = drawer.findViewById(R.id.navigation_choices);
		searchButton = drawer.findViewById(R.id.navigation_search);
		searchField = drawer.findViewById(R.id.navigation_search_hint);
		openButton.setOnClickListener(v -> showOpenMenu());
		ViewCompat.setAccessibilityDelegate(openButton,
				new AccessibilityDelegateCompat() {
					@Override
					public void onInitializeAccessibilityNodeInfo(
							@NonNull View host,
							@NonNull AccessibilityNodeInfoCompat info) {
						super.onInitializeAccessibilityNodeInfo(host, info);
						info.setRoleDescription(activity.getString(
								R.string.nav_pop_up_menu));
					}
				});
		browser = new FolderBrowser(drawer, holds, listings, handler,
				storageRoot, libraryRoot, opener(), folderActions::act,
				browserHost());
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
		browser.setGit(git);
		newButton.setOnClickListener(v -> {
			if (browser.listing().bar() == Listing.Bar.OPEN_FOLDER) {
				pick(true);
			} else {
				showNew();
			}
		});

		View bar = activity.findViewById(R.id.toolbar);
		bar.setOnClickListener(v -> drawerLayout.openDrawer(drawer));
		// A tap on the bar opens the drawer; for keys its button does.
		bar.setFocusable(false);
		OnBackPressedCallback back = new OnBackPressedCallback(false) {
			@Override
			public void handleOnBackPressed() {
				if (!browser.endSearch()) {
					close();
				}
			}
		};
		activity.getOnBackPressedDispatcher().addCallback(activity, back);
		drawerLayout.addDrawerListener(new DrawerLayout.SimpleDrawerListener() {
			@Override
			public void onDrawerStateChanged(int newState) {
				if (newState == DrawerLayout.STATE_IDLE &&
						!drawerLayout.isDrawerOpen(drawer)) {
					codeIsDefaultFocus(true);
					giveBackFocus();
				} else if (newState != DrawerLayout.STATE_IDLE &&
						!drawerLayout.isDrawerOpen(drawer)) {
					RecyclerView list = browser.list();
					if (!list.hasFocus()) {
						focusBeforeOpening = activity.getCurrentFocus();
						keyboardBeforeOpening = SoftKeyboard.isOpen(list);
					}
					host.onOpening();
					codeIsDefaultFocus(false);
					if (others != null) {
						others.opening();
						unlisted = true;
					}
					// The code's keyboard does not stay over the drawer,
					// nor come back when a dialog opened from it closes.
					list.requestFocus();
					SoftKeyboard.hide(activity, list);
					if (unlisted) {
						unlisted = false;
						browser.refresh();
					}
					// A listing is what storage has: the folder shown is
					// read again, keeping its rows until then, as files
					// may have come or gone elsewhere while the app was
					// in front.
					if (browser.folder() != null) {
						browser.folder().keep(browser.level());
					}
					reread();
					browser.arrived();
					if (aligned.scrolls()) {
						scrollToSelected();
					}
					loadRecent();
					// Faces let go when it closed are asked for again.
					RecyclerView.Adapter<?> shown = list.getAdapter();
					if (shown != null) {
						shown.notifyDataSetChanged();
					}
				}
			}

			@Override
			public void onDrawerOpened(@NonNull View view) {
				// The drawer is invisible when it starts to open, and from
				// Android 8 on a view that is not visible takes no focus: the
				// request there is lost, and the keys would go on into the
				// code under the drawer.
				if (!drawer.hasFocus()) {
					browser.list().requestFocus();
				}
				focusBeforeOpening = null;
				back.setEnabled(true);
			}

			@Override
			public void onDrawerClosed(@NonNull View view) {
				showsUnpacked = false;
				back.setEnabled(false);
				pendingReadme = null;
				if (others != null) {
					others.leave();
				}
				// It opens again where it was left, unless another file came
				// into the editor: then where that file is.
				alignWithFile();
				// Nothing more is read for rows nobody sees.
				browser.imageFaces().stop();
				host.onClosed();
			}
		});
		// A drawer left open before a rotation is opened again without
		// telling the listener, once the layout has restored its state.
		drawer.post(() -> {
			boolean open = drawerLayout.isDrawerOpen(drawer);
			back.setEnabled(open);
			codeIsDefaultFocus(!open);
			if (open && others != null) {
				others.seen();
				browser.refresh();
			}
			// Keys go on in it; the screen made again starts at its bar.
			if (open && !drawer.isInTouchMode() && !drawer.hasFocus()) {
				browser.list().requestFocus();
			}
		});

		Bundle state = activity.getSavedStateRegistry()
				.consumeRestoredStateForKey(STATE);
		if (state != null) {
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
		// Open again over a rotation, it shows the file in the editor,
		// as when opened (NAVIGATION 6.2).
		drawer.post(() -> {
			if (drawerLayout.isDrawerOpen(drawer) && !browser.wasRestored()) {
				scrollToSelected();
			}
		});
		loadRecent();
		if (state != null && state.getBundle(NEW) != null) {
			restoreNew(state);
		}
		zips.restore(state != null ? state.getBundle(ZIP) : null);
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
		drawerLayout.openDrawer(drawer);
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
	 * Takes the picture kept for the file at path of the folder opened
	 * before with key: the rows that show it change, and nothing is
	 * read again.
	 */
	public void setPicture(@NonNull String key, @NonNull ProjectPath path,
			@NonNull byte[] png) {
		FolderSource folder = folder(key);
		if (folder != null) {
			folder.setPicture(path, png);
		}
		loadRecent();
	}

	// Something kept changed: the folder shown and the places are read
	// again, and the pictures of the database's shaders.
	@Override
	public void loadShadersAsync() {
		libraryRoot.readPictures();
		loadRecent();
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
		if (git != null) {
			git.setShown(null, false);
		}
		if (browser.listing() != null) {
			browser.refresh();
		}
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
			@Nullable String other, @Nullable String version) {
		openOther = other;
		setOpen(Item.Place.file(key, shown.toString()));
		this.shown = new Others.Shown(open, other, version);
		this.running = running != null
				? Item.Place.file(key, running.toString())
				: null;
		Set<Item.Place> places = new HashSet<>();
		for (ProjectPath path : used) {
			places.add(Item.Place.file(key, path.toString()));
		}
		this.used = places;
		if (git != null) {
			git.setShown(projects.isLibrary(key) ? shown : null,
					shown.equals(running) || used.contains(shown));
		}
		if (!drawerLayout.isDrawerVisible(drawer)) {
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
		showNew(Item.Place.file(key, path.toString()).level(),
				NewSheet.Kind.SHADER);
	}

	/** Shows it for a pass beside the shader at path, which it reads. */
	public void showNewPass(@NonNull String key, @NonNull ProjectPath path) {
		Item.Place at = Item.Place.file(key, path.toString());
		showNew(at.level(), NewSheet.Kind.SHADER);
		askPass(at.key());
	}

	private void askPass(@NonNull String reads) {
		newFile.reads = ProjectPath.parse(reads).value();
		sheet.showPass();
	}

	/**
	 * Takes that the file at path of the folder opened before with key
	 * was saved here: a README orders its folder, which is listed again,
	 * and a list in view says what was changed last.
	 */
	public void saved(@NonNull String key, @NonNull ProjectPath path) {
		ownShader(key);
		FolderSource folder = folder(key);
		if (folder == null) {
			return;
		}
		// What was changed last says so before the next opening, shown or
		// not; it is no deed of the drawer, so nothing in view moves.
		folder.saved(path);
		if (Readme.is(path.getFileName())) {
			folder.reread(Item.Place.file(key, path.toString()).level());
		} else if (drawerLayout.isDrawerVisible(drawer)) {
			reread();
		}
	}

	/** Ask whether to delete the file at path, as its row does. */
	public void delete(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path) {
		folderActions.delete(key, project, path, path.getFileName(), false);
	}

	/** Ask for another name of the file at path, as its row does. */
	void rename(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path) {
		FolderSource folder = folder(key);
		folderActions.rename(key, project, path, folder != null
				? folder.namesBeside(path)
				: new ArrayList<>(), null);
	}

	/** Ask where to move the file at path to, as its row does. */
	void move(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path) {
		String folder = path.getFolder();
		folderActions.move(key, project, path, folder.isEmpty()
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
		if (git != null) {
			git.destroy();
		}
		if (chooser != null) {
			chooser.dismiss();
		}
		if (sheet != null) {
			sheet.dismiss();
		}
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
	private GitDrawer.Host gitHost() {
		return new GitDrawer.Host() {
			@Override
			public void goTo(@NonNull Level level) {
				browser.go(level);
				drawerLayout.openDrawer(drawer);
			}

			@Override
			public void relist() {
				if (browser.listing() != null) {
					browser.refresh();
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
	private FolderBrowser.Host browserHost() {
		return new FolderBrowser.Host() {
			@Override
			public void onListed(@NonNull NavigationAdapter adapter,
					@NonNull Level level, @NonNull Listing listing) {
				showHeader(listing);
				List<Item> items = Item.of(listing, level, browser.mounts(),
						listed(open), listed(running), used);
				adapter.setItems(items, true, listing.notice());
				restoreReadme();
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
			public void onLongPress(@NonNull Item item, @NonNull View view) {
				showRowMenu(item, view);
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
					remove(folder.key(), folder.name());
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

	// Also once what was opened changed, so that it is there before the
	// drawer is.
	void loadRecent() {
		projects.lastOpened(opened -> {
			if (isActivityAlive()) {
				storageRoot.setOpened(opened);
				if (browser.isTop()) {
					browser.refresh();
				}
			}
		});
		Map<String, byte[]> had = storageRoot.pictures();
		try {
			executor.execute(() -> {
				List<ProjectSessions.Recent> places = projects.places();
				// Each place shows the picture of what runs there.
				Map<String, byte[]> pictures = new HashMap<>();
				List<String> keys = new ArrayList<>();
				for (ProjectSessions.Recent place : places) {
					keys.add(place.id());
				}
				for (String key : keys) {
					byte[] png = runningPicture(key);
					if (png != null) {
						pictures.put(key, png);
					}
				}
				FolderSource.keep(pictures, had);
				handler.post(() -> {
					storageRoot.setPlaces(places);
					storageRoot.setPictures(pictures);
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
										imageSheets.info(large));
							})::cancel));
		}
	}

	// The picture of the file that runs in session key, else of the
	// one shown last there, or null. Off the main thread.
	@Nullable
	private byte[] runningPicture(@Nullable String key) {
		if (key == null) {
			return null;
		}
		ProjectSessions sessions = projects.sessions();
		ProjectPath path = sessions.running(key);
		if (path == null) {
			path = sessions.shown(key);
		}
		Previews previews = path != null ? projects.previews(key) : null;
		Previews.Picture picture = previews != null
				? previews.get(path)
				: null;
		return picture != null
				? OldPlaceholder.real(activity.getApplicationContext(),
						picture.png())
				: null;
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

	// Where New creates; the top before the library is known.
	@NonNull
	private Level unpackIn() {
		Level shown = browser.level();
		if (shown.isAll()) {
			shown = shown.up();
		}
		return shown.key() != null && browser.listing() != null &&
				!browser.listing().readOnly()
				? shown
				: libraryKey != null ? Level.root(libraryKey) : Level.TOP;
	}

	// The drawer opens on what was picked, a folder or the folder of a
	// file of the library where it is; nothing starts running.
	private void onOpened(@NonNull Projects.Opened opened, boolean tree) {
		if (!isActivityAlive()) {
			if (opened.project() != null) {
				opened.project().close();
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
		drawerLayout.openDrawer(drawer);
		if (part != null && !browser.isTop()) {
			tell(activity.getString(R.string.nav_opened_here,
					part.substring(part.lastIndexOf('/') + 1)));
		}
	}

	// Removing only takes it from the top; the question says when
	// unsaved text stays behind.
	private void remove(@NonNull String key, @NonNull String name) {
		try {
			executor.execute(() -> {
				int unsaved = projects.sessions().unsaved(key).size();
				// Not listed is not none: then the question says so.
				boolean unread = projects.sessions().unread(key);
				handler.post(() -> {
					if (!isActivityAlive()) {
						return;
					}
					MaterialAlertDialogBuilder dialog =
							new MaterialAlertDialogBuilder(activity)
									.setTitle(activity.getString(
											R.string.nav_remove_title, name))
									.setPositiveButton(R.string.nav_remove,
											(d, which) -> removeNow(key))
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
		if (drawerLayout.isDrawerVisible(drawer)) {
			aligned.scrolls();
			scrollToSelected();
		}
	}

	// Whether the drawer is out of sight and opens at home the next time. One
	// just told to open on an unpacked folder is not seen yet.
	private boolean startsAtHome() {
		return !showsUnpacked && !drawerLayout.isDrawerVisible(drawer);
	}

	// Goes to where the file in the editor is, or where it was tapped on.
	private void goHome() {
		browser.go(home());
		aligned.set(open);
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
			browser.go(home());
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
					? others.levelOf(explore, openOther)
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

	// Android gives the focus to the code whenever none is set; while the
	// drawer is over it, that must not take it from the drawer.
	private void codeIsDefaultFocus(boolean is) {
		View code = activity.findViewById(R.id.code_view);
		if (code != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
			code.setFocusedByDefault(is);
			browser.list().setFocusedByDefault(!is);
		}
	}

	private void giveBackFocus() {
		View focus = focusBeforeOpening;
		focusBeforeOpening = null;
		View code = activity.findViewById(R.id.code_view);
		if (!drawer.isInTouchMode() && code != null) {
			// Keys are in use: the next one types into the code.
			code.requestFocus();
		} else if (focus != null && focus.requestFocus() &&
				keyboardBeforeOpening &&
				focus instanceof CodeView before) {
			before.showKeyboardWhenFocused();
		}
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

	private void showHeader(@NonNull Listing listing) {
		menu.setVisibility(listing.sortable() ? View.VISIBLE : View.GONE);
		// Said when the drawer opens; without it TalkBack says " menu".
		drawerLayout.setDrawerTitle(GravityCompat.START, listing.title());
		// Open stands beside the first button on every level.
		Listing.Bar action = listing.bar();
		// Where nothing can be made, the field stands in their place.
		boolean field = action == Listing.Bar.SEARCH;
		choices.setVisibility(field ? View.GONE : View.VISIBLE);
		searchButton.setVisibility(field ? View.GONE : View.VISIBLE);
		searchField.setVisibility(field ? View.VISIBLE : View.GONE);
		newButton.setVisibility(action == Listing.Bar.OPEN
				? View.GONE
				: View.VISIBLE);
		newButton.setText(switch (action) {
			case NEW_SHADER -> R.string.add_shader;
			case OPEN_FOLDER -> R.string.nav_open_folder;
			default -> R.string.nav_new;
		});
		newButton.setIconResource(action == Listing.Bar.OPEN_FOLDER
				? R.drawable.ic_folder_open
				: R.drawable.ic_add);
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
		} else if (item.row() != null && browser.folder() != null &&
				item.row().kind() != Row.Kind.FOLDER &&
				key.endsWith(FileKind.STATE)) {
			host.onOpenState(browser.folder().key(),
					ProjectPath.parse(key).value());
			return;
		} else if (item.row() != null && item.row().kind() == Row.Kind.TEXT &&
				Readme.is(key.substring(key.lastIndexOf('/') + 1))) {
			showReadme(browser.folder() != null && !isSearching()
					? browser.folder().page(key)
					: key, null);
			return;
		}
		switch (item.tap()) {
			case COMPARE -> host.onCompareLibrary(browser.level().key(),
					browser.listing().intro().key());
			case READ_README -> showReadme(
					browser.listing().intro().key(), null);
			case OPEN, OPEN_AND_RUN, SHOW_IMAGE -> {
				OpenedFrom list = listOf(item, browser.level());
				tappedIn = list != null && list.kind() !=
						OpenedFrom.Kind.SEARCH
						? list.at(browser.level())
						: list;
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
						throw new IOException(
								read instanceof ProjectFiles.Failed failed
										? failed.reason()
										: "it is gone");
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
						drawerLayout.isDrawerOpen(drawer),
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
		drawerLayout.openDrawer(drawer);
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
					drawerLayout.openDrawer(drawer);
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

	// A file or folder in the folder shown; a shader in the library where
	// nothing can be made.
	private void showNew() {
		if (browser.listing().readOnly()) {
			showNewShader();
		} else {
			// All shaders is no folder: a shader is made in the library.
			Level shown = browser.level();
			showNew(shown.isAll() ? shown.up() : shown, NewSheet.Kind.SHADER);
		}
	}

	private void showNew(@NonNull Level in, @NonNull NewSheet.Kind kind) {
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

	private void choose(@NonNull Level at, @Nullable Level moving,
			@Nullable String moved, @Nullable Bundle state,
			@NonNull Consumer<Level> chosen) {
		choose(at, moving, moved, state, chosen, () -> {
		});
	}

	private void choose(@NonNull Level at, @Nullable Level moving,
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
	private void reread(@NonNull String key, @NonNull ProjectPath path) {
		rowFiles.reread();
		FolderSource folder = folder(key);
		if (folder != null) {
			folder.deed();
			folder.reread(Item.Place.file(key, path.toString()).level());
		}
		loadRecent();
	}

	private boolean isScrolled() {
		return browser.list().canScrollVertically(-1);
	}

	// Reload on every level; in "On this phone" what removes all of it.
	private void showLevelMenu() {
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
		PopupMenu popup = new PopupMenu(drawer.getContext(), menu,
				Gravity.END);
		Menu items = popup.getMenu();
		MenuCompat.setGroupDividerEnabled(items, true);
		if (git != null) {
			// Above the rest, set apart from it.
			git.addActions(items, null, browser.level());
		}
		items.add(2, R.string.nav_reload, Menu.NONE, R.string.nav_reload);
		for (CommunityShaders.Versions one : held) {
			if (!one.changed() && !isOpenVersion(one.shader())) {
				items.add(2, R.string.nav_remove_all, Menu.NONE,
						R.string.nav_remove_all);
				break;
			}
		}
		items.add(3, R.string.settings, Menu.NONE, R.string.settings);
		popup.setOnMenuItemClickListener(item -> {
			if (item.getItemId() == R.string.settings) {
				close();
				host.onSettings();
			} else if (item.getItemId() == R.string.nav_remove_all) {
				removeAll(held);
			} else {
				refresh.setRefreshing(true);
				reload();
			}
			return true;
		});
		popup.show();
	}

	// The level shown is read again: Community asks the site, a folder
	// its storage.
	private void reload() {
		Level level = browser.level();
		if (others != null && others.areIn(level) && !Explore.EXAMPLES.equals(
				Explore.place(level.path()))) {
			others.reload(said -> {
				refresh.setRefreshing(false);
				if (said != null) {
					refresh.announceForAccessibility(said);
				}
			});
			return;
		}
		if (browser.folder() != null) {
			browser.folder().reread(level);
		}
		loadRecent();
		browser.refresh();
		refresh.setRefreshing(false);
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
		PopupMenu popup = new PopupMenu(drawer.getContext(), anchor,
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
		popup.show();
	}

	private void showOpenMenu() {
		PopupMenu popup = new PopupMenu(drawer.getContext(), openButton);
		Menu openMenu = popup.getMenu();
		openMenu.add(Menu.NONE, R.string.nav_open_folder_more, Menu.NONE,
				R.string.nav_open_folder_more);
		openMenu.add(Menu.NONE, R.string.nav_open_file_more, Menu.NONE,
				R.string.nav_open_file_more);
		openMenu.add(Menu.NONE, R.string.nav_import_zip, Menu.NONE,
				R.string.nav_import_zip);
		if (git != null) {
			git.addClone(openMenu);
		}
		popup.setOnMenuItemClickListener(item -> {
			int id = item.getItemId();
			if (id == R.string.nav_import_zip) {
				try {
					pickZip.launch(LibraryBackup.chooser(activity));
				} catch (ActivityNotFoundException e) {
					Message.show(activity, R.string.nav_cannot_pick);
				}
			} else {
				pick(id == R.string.nav_open_folder_more);
			}
			return true;
		});
		popup.show();
	}

	private void showRowMenu(@NonNull Item item, @NonNull View view) {
		Row row = item.row();
		if (row.actions().contains(Row.Action.ABOUT)) {
			// An example is where a tap goes, also from a search.
			String id = Others.id(row.key());
			Item.Place example = id == null ? browser.placeOf(row) : null;
			String name = example != null
					? Others.example(example.key())
					: null;
			about(example == null ? id : name != null ? EXAMPLE + name : null,
					example, null, false);
			return;
		} else if (row.actions().isEmpty()) {
			return;
		}
		PopupMenu popup = new PopupMenu(drawer.getContext(), view, Gravity.END);
		popup.setForceShowIcon(true);
		Menu rowMenu = popup.getMenu();
		// Delete is set apart, in its own group, and in the error colour.
		MenuCompat.setGroupDividerEnabled(rowMenu, true);
		for (Row.Action action : row.actions()) {
			switch (action) {
				case SHOW_FILES -> rowMenu.add(Menu.NONE, action.ordinal(),
						Menu.NONE, R.string.nav_show_files)
						.setIcon(R.drawable.ic_folder);
				case RUN -> rowMenu.add(Menu.NONE, action.ordinal(),
						Menu.NONE, R.string.nav_run_this_file)
						.setIcon(R.drawable.ic_play_arrow);
				case RENAME -> {
					rowMenu.add(Menu.NONE, action.ordinal(), Menu.NONE,
							R.string.nav_rename).setIcon(R.drawable.ic_edit);
					if (row.kind() == Row.Kind.FOLDER && git != null &&
							browser.folder() != null &&
							projects.isLibrary(browser.folder().key())) {
						git.addActions(rowMenu, row.key(), browser.level());
					}
				}
				case SHARE -> rowMenu.add(Menu.NONE, action.ordinal(),
						Menu.NONE, R.string.nav_share_more)
						.setIcon(R.drawable.ic_share);
				case MOVE -> rowMenu.add(Menu.NONE, action.ordinal(),
						Menu.NONE, R.string.nav_move)
						.setIcon(R.drawable.ic_file_move);
				case SAVE_COPY -> rowMenu.add(Menu.NONE, action.ordinal(),
						Menu.NONE, R.string.duplicate_shader)
						.setIcon(R.drawable.ic_content_copy);
				case DELETE -> addDestructive(rowMenu, action.ordinal(),
						R.string.nav_delete, R.drawable.ic_delete);
				case REMOVE -> rowMenu.add(Menu.NONE, action.ordinal(),
						Menu.NONE, R.string.nav_remove_from_list);
			}
		}
		FolderSource folder = browser.folder();
		OpenProject project = folder != null ? folder.project() : null;
		var parsed = ProjectPath.parse(row.key());
		if (row.actions().contains(Row.Action.DELETE) && project != null &&
				parsed.isSuccess()) {
			folderActions.menuOpened(project, parsed.value());
			popup.setOnDismissListener(menu -> folderActions.menuClosed());
		}
		popup.setOnMenuItemClickListener(menuItem -> {
			Row.Action action = Row.Action.values()[menuItem.getItemId()];
			if (action == Row.Action.SHOW_FILES) {
				browser.go(row.enters());
			} else if (action == Row.Action.REMOVE) {
				remove(row.key(), row.name());
			} else if (action == Row.Action.SHARE &&
					row.actions().contains(Row.Action.REMOVE)) {
				// A folder opened from elsewhere, told by its key.
				shareFolder(row.key(), null);
			} else {
				source().act(row, action);
			}
			return true;
		});
		popup.show();
	}

	/**
	 * The menu of the shader the site knows by id, the same from a long
	 * press and from the toolbar: an example of the app's own at example,
	 * else one of somebody else; version is the checksum of the ZIP of
	 * the one open, whose licence is the list's only where its entry is
	 * of that ZIP, else null. ofOpen: asked from the shader that is open,
	 * as the toolbar asks. Save a copy of the one open, so asked or its
	 * row, is the editor's, of what it shows. An id without its author is
	 * no shader of the site.
	 */
	void about(@Nullable String id, @Nullable Item.Place example,
			@Nullable String version, boolean ofOpen) {
		if (id == null || id.indexOf('/') < 1) {
			return;
		} else if (others == null) {
			showAbout(id, example, version, ofOpen, null);
		} else {
			others.read(() -> {
				if (destroyed) {
					return;
				} else if (example != null) {
					showAbout(id, example, version, ofOpen, null);
					return;
				}
				others.versions(id, versions -> {
					if (!destroyed) {
						showAbout(id, null, version, ofOpen, versions);
					}
				});
			});
		}
	}

	private void showAbout(@NonNull String asked,
			@Nullable Item.Place example, @Nullable String version,
			boolean ofOpen, @Nullable CommunityShaders.Versions versions) {
		Index.Shader shader = others != null ? others.find(asked) : null;
		// What the list says it is now, also after its author was renamed.
		String id = shader != null ? shader.id() : asked;
		String licence = shader != null && (version == null ||
				version.equals(shader.zip().sha256()))
				? shader.licence()
				: "";
		String author = shader != null
				? shader.author()
				: id.substring(0, id.indexOf('/'));
		// Taken off the site: only the phone has it.
		Index.Shader dropped = shader == null && example == null &&
				others != null ? others.dropped(id) : null;
		String name = shader != null
				? shader.name()
				: dropped != null
				? dropped.name()
				: id.substring(id.indexOf('/') + 1);
		String report = others != null && example == null
				? others.report(id)
				: null;
		AboutMenu.Chosen chosen = (entry, answer) -> {
			switch (entry) {
				case WALLPAPER, COPY, SHARE, FILES ->
						act(id, example, name, entry, answer);
				default -> {
					answer.answered();
					switch (entry) {
						case UPDATE -> others.openUpdate(id,
								shown -> opened(shown, null));
						case PREVIOUS -> others.openPrevious(versions.older(),
								shown -> opened(shown, null));
						case REMOVE -> remove(versions);
						case LIKE -> browse(shader.talk());
						case REPORT -> browse(report);
						case HIDE -> hide(id, name, R.string.about_hidden,
								R.string.about_not_hidden);
						case HIDE_AUTHOR -> hide(author, author,
								R.string.about_hidden_author,
								R.string.about_not_hidden_author);
						default -> {
						}
					}
				}
			}
		};
		AboutMenu.show(activity, name, author, shader, licence,
				example != null, dropped != null, report != null, versions,
				versions != null && others.isRemovable(versions),
				ofOpen || isOpen(example,
						shader)
						? AboutMenu.ofOpen(host::onSaveCopyOfOpen, chosen)
						: chosen);
	}

	// Whether the row of About is the file in the editor.
	private boolean isOpen(@Nullable Item.Place example,
			@Nullable Index.Shader shader) {
		if (shown == null || (example == null && shader == null)) {
			return false;
		}
		return shown.is(example, shader != null ? shader.ids() : List.of(),
				shader != null ? shader.zip().sha256() : null);
	}

	/**
	 * Do entry of About with the shader the site knows by id as one
	 * answer, never with the one open: an example at example is its own
	 * folder, one of somebody else is what is kept or fetched of it,
	 * which the menu says it loads until it is there. Where there is no
	 * answer, nothing is done, and why is told; where the menu was closed
	 * meanwhile, nothing.
	 */
	private void act(@NonNull String id, @Nullable Item.Place example,
			@NonNull String name, @NonNull AboutMenu.Entry entry,
			@NonNull AboutMenu.Answer answer) {
		if (example != null) {
			answer.answered();
			act(new Projects.Whole(example.level().key(), null,
					ProjectPath.parse(example.key()).value(), name, null),
					entry);
		} else if (others != null) {
			answer.loading();
			others.take(id, entry == AboutMenu.Entry.FILES, (whole, why) -> {
				if (destroyed || !answer.answered()) {
					return;
				} else if (whole == null) {
					tell(why);
				} else {
					act(whole, entry);
				}
			});
		}
	}

	private void act(@NonNull Projects.Whole whole,
			@NonNull AboutMenu.Entry entry) {
		if (entry == AboutMenu.Entry.FILES) {
			showFolderOf(whole.key(), whole.entry());
		} else {
			host.onWhole(entry, whole);
		}
	}

	// Gone from every list, the search too, once the disk took it; Undo
	// takes back only what this Hide added.
	private void hide(@NonNull String what, @NonNull String name,
			@StringRes int hidden, @StringRes int notHidden) {
		others.hide(what, true, (taken, changed) -> {
			if (destroyed) {
				return;
			}
			browser.searchAgain();
			if (!taken) {
				tell(activity.getString(notHidden, name));
				return;
			}
			tell(activity.getString(hidden, name),
					!changed ? null : () -> others.hide(what, false,
							(back, again) -> {
						if (!destroyed) {
							browser.searchAgain();
						}
					}), null);
		});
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

	// Only https leaves the app, as the list was read.
	private void browse(@NonNull String address) {
		try {
			activity.startActivity(new Intent(Intent.ACTION_VIEW,
					Uri.parse(address)).addCategory(Intent.CATEGORY_BROWSABLE));
		} catch (ActivityNotFoundException e) {
			tell(activity.getString(R.string.about_no_browser));
		}
	}

	/** Shows the folder the file at path of key lies in. */
	void showFolderOf(@NonNull String key, @NonNull ProjectPath path) {
		String folder = path.getFolder();
		browser.go(folder.isEmpty()
				? Level.root(key)
				: Level.folder(key, folder));
		drawerLayout.openDrawer(drawer);
	}

	private void addDestructive(@NonNull Menu menu, int id, int title,
			int icon) {
		int error = MaterialColors.getColor(drawer,
				androidx.appcompat.R.attr.colorError);
		SpannableString text = new SpannableString(activity.getString(title));
		text.setSpan(new ForegroundColorSpan(error), 0, text.length(), 0);
		MenuItem item = menu.add(1, id, Menu.NONE, text).setIcon(icon);
		MenuItemCompat.setIconTintList(item, ColorStateList.valueOf(error));
	}

	private void tell(@NonNull String message) {
		tell(message, null, null);
	}

	// With one thing to do about it, long enough to be read.
	private void offer(@NonNull String message, @StringRes int action,
			@NonNull Runnable run) {
		Message.hold(Message.make(activity, message, UNDO_MILLIS)
				.setAction(action, v -> run.run()));
	}

	// gone: once the message with Undo is.
	private void tell(@NonNull String message, @Nullable Runnable undo,
			@Nullable Runnable gone) {
		if (undo == null) {
			Message.show(activity, message);
			return;
		}
		Snackbar bar = Message.make(activity, message, UNDO_MILLIS)
				.setAction(R.string.undo, v -> undo.run());
		if (gone != null) {
			bar.addCallback(new Snackbar.Callback() {
				@Override
				public void onDismissed(Snackbar dismissed, int event) {
					// Told twice when another message comes while it goes.
					dismissed.removeCallback(this);
					gone.run();
				}
			});
		}
		Message.hold(bar);
	}

	// As far as needed to show the selected row, with its heading when
	// both fit, and not at all when the row is in view: pinned a third
	// down, a short list lost the heading above it off the top.
	private void scrollToSelected() {
		RecyclerView list = browser.list();
		NavigationAdapter adapter = FolderBrowser.adapter(list);
		int position = adapter.getSelectedPosition();
		if (position < 0) {
			return;
		}
		LinearLayoutManager layout =
				(LinearLayoutManager) list.getLayoutManager();
		int first = layout.findFirstCompletelyVisibleItemPosition();
		int last = layout.findLastCompletelyVisibleItemPosition();
		int heading = adapter.getHeadingPosition(position);
		if (first != RecyclerView.NO_POSITION && position < first &&
				position - heading <= last - first) {
			layout.scrollToPositionWithOffset(heading, 0);
		} else if (position < first || position > last) {
			// Aligned to the nearer edge, as much as it takes.
			layout.scrollToPosition(position);
		}
	}

	private boolean isSearching() {
		return browser.isSearching();
	}

	void close() {
		drawerLayout.closeDrawer(drawer);
	}

	// It opens again where it was left.
	private void shareFolder(@NonNull String key,
			@Nullable ProjectPath folder) {
		close();
		host.onShareFolder(key, folder);
	}

	// The drawer layout moves out from under the toolbar and holds the
	// whole screen but the picture behind it, so that the drawer runs
	// behind both system bars and its scrim covers the toolbar too.
	@NonNull
	private static TouchThruDrawerLayout holdScreen(
			@NonNull AppCompatActivity activity) {
		TouchThruDrawerLayout drawerLayout = activity.findViewById(
				R.id.drawer_layout);
		View content = activity.findViewById(R.id.content_frame);
		ViewGroup column = (ViewGroup) drawerLayout.getParent();
		int index = column.indexOfChild(drawerLayout);
		drawerLayout.removeAllViews();
		column.removeView(drawerLayout);
		column.addView(content, index, drawerLayout.getLayoutParams());
		View screen = activity.findViewById(R.id.main_coordinator);
		ViewGroup root = (ViewGroup) screen.getParent();
		ViewGroup.LayoutParams params = screen.getLayoutParams();
		index = root.indexOfChild(screen);
		root.removeView(screen);
		drawerLayout.addView(screen, new DrawerLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.MATCH_PARENT));
		root.addView(drawerLayout, index, params);
		// A tap beside the open drawer closes it, also while the code
		// is hidden and touches go through to the shader.
		drawerLayout.setKeepsTouchesWhileOpen(true);
		return drawerLayout;
	}

	// Nothing translucent of the system's may lie over the drawer, so
	// the app draws the bars' backgrounds itself, as from Android 15.
	private static void clearSystemBars(@NonNull AppCompatActivity activity) {
		Window window = activity.getWindow();
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
			window.setStatusBarColor(Color.TRANSPARENT);
			window.setNavigationBarColor(Color.TRANSPARENT);
			activity.findViewById(R.id.navbar).setVisibility(View.VISIBLE);
		}
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
			window.setNavigationBarContrastEnforced(false);
		}
	}

	// The standard drawer, but never closer to the screen's edge.
	private int getDrawerWidth(int inset) {
		Resources res = activity.getResources();
		return Math.min(inset +
						res.getDimensionPixelSize(R.dimen.se_drawer_max_width),
				res.getDisplayMetrics().widthPixels - res.getDimensionPixelSize(
						R.dimen.navigation_drawer_screen_margin));
	}
}
