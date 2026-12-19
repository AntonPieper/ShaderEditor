package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.provider.DocumentsContract;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.util.LruCache;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.graphics.Insets;
import androidx.core.os.BundleCompat;
import androidx.core.view.MenuCompat;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.MenuItemCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.graphics.OldPlaceholder;
import de.markusfisch.android.shadereditor.adapter.NavigationAdapter;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.fragment.LibraryBackup;
import de.markusfisch.android.shadereditor.navigation.Crumb;
import de.markusfisch.android.shadereditor.navigation.Face;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.Notice;
import de.markusfisch.android.shadereditor.navigation.Order;
import de.markusfisch.android.shadereditor.navigation.Readme;
import de.markusfisch.android.shadereditor.navigation.Recent;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Source;
import de.markusfisch.android.shadereditor.navigation.Tap;
import de.markusfisch.android.shadereditor.project.Library;
import de.markusfisch.android.shadereditor.project.LibraryMove;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.Previews;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectSessions;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.SafProjects;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.Breadcrumbs;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.NewSheet;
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
				boolean single);

		/** Open the shader of the database with id, which was not moved. */
		void onOpenShader(long id);

		/** The drawer begins to open over what the editor shows. */
		void onOpening();
	}

	private static final String STATE = "navigation_drawer";
	private static final String LEVEL = "level";
	private static final String SCROLL = "scroll";
	private static final long SLIDE_MILLIS = 200;

	private final AppCompatActivity activity;
	private final DrawerLayout drawerLayout;
	private final View drawer;
	private final Host host;
	private final View menu;
	private final Breadcrumbs path;
	private final View readOnly;
	private final TextView subtitle;
	private final View lists;
	private final MaterialButton newButton;
	private final View openButton;
	private final StorageRoot storageRoot;
	private final Projects projects;
	private final ProjectHolds holds;
	private final ActivityResultLauncher<Intent> pickFolder;
	private final ActivityResultLauncher<Intent> pickFile;
	private final ActivityResultLauncher<Intent> pickLocation;
	private final ActivityResultLauncher<Intent> pickZip;
	private final NewFile newFile;
	private final FolderActions folderActions;
	private final ExecutorService executor = Executors.newSingleThreadExecutor();
	// Folders are read on their own, so a slow one holds up no other
	// work.
	private final ExecutorService listings =
			Executors.newSingleThreadExecutor();
	private final Handler handler = new Handler(Looper.getMainLooper());
	// The images of the folder shown, read small for its rows.
	private final ImageFaces imageFaces;
	private final LruCache<byte[], Bitmap> bitmaps =
			NavigationAdapter.bitmaps();
	// What the library's root lists besides its files.
	private final LibraryRoot libraryRoot;

	// The list in view and the one the next level slides in with.
	private RecyclerView list;
	private RecyclerView nextList;
	private Level level = Level.TOP;
	// What the top says until the session of the app's own storage is
	// known, and when it cannot be.
	private Notice waiting;
	private Listing listing;
	// The file in the editor, the file that runs and the files it uses.
	private Item.Place open;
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
	// Where the list was scrolled to before a rotation, until it is
	// listed again.
	@Nullable
	private Parcelable pendingScroll;
	// The folder opened before whose levels are shown, or null.
	private FolderSource folder;
	@Nullable
	private NewSheet sheet;
	private final ImageSheets imageSheets;

	public NavigationDrawer(@NonNull AppCompatActivity activity,
			@NonNull ProjectHolds holds,
			@NonNull Host host) {
		this.activity = activity;
		this.host = host;
		imageFaces = new ImageFaces(activity, holds.projects().sessions());
		libraryRoot = new LibraryRoot(activity, executor, handler,
				this::refreshLibraryRoot);
		storageRoot = new StorageRoot(activity);
		this.holds = holds;
		projects = holds.projects();
		openStorage();
		projects.examples(activity.getString(R.string.load_sample), key -> {
			examplesKey = key;
			examplesFailed = key == null
					? activity.getString(R.string.nav_examples_failed)
					: null;
			storageRoot.setExamplesFailed(examplesFailed);
			loadRecent();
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
		// The same import as the settings'.
		pickZip = activity.registerForActivityResult(
				new ActivityResultContracts.StartActivityForResult(),
				result -> {
					Intent data = result.getData();
					if (result.getResultCode() == Activity.RESULT_OK &&
							data != null && data.getData() != null) {
						LibraryBackup.importFile(activity, data.getData());
					}
				});
		folderActions = new FolderActions(activity, projects,
				new FolderActions.Host() {
					@Override
					public void open(@NonNull String key,
							@NonNull ProjectPath path) {
						if (host.onOpenFile(key, path, false)) {
							close();
						}
					}

					@Override
					public void showNew(@NonNull String key,
							@NonNull ProjectPath folder,
							@NonNull String where) {
						NavigationDrawer.this.showNew(key, folder, where,
								NewSheet.Kind.EMPTY);
					}

					@Override
					public void changed(@NonNull String key,
							@NonNull ProjectPath path) {
						reread(key, path);
					}

					@Override
					public void tell(@NonNull String message) {
						NavigationDrawer.this.tell(message);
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
						if (host.onOpenFile(key, path, false)) {
							close();
						}
					}

					@Override
					public void onFolder(@NonNull String key,
							@NonNull ProjectPath path) {
						reread(key, path);
						go(Item.Place.file(key, path + "/-").level());
						drawerLayout.openDrawer(drawer);
					}

					@Override
					public void onFailed(@NonNull String message) {
						if (isActivityAlive()) {
							tell(message);
						}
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
			v.setPadding(bars.left, bars.top, 0, bars.bottom);
			return insets;
		});
		clearSystemBars(activity);

		menu = drawer.findViewById(R.id.navigation_menu);
		menu.setOnClickListener(v -> showOrderMenu());
		path = drawer.findViewById(R.id.navigation_path);
		readOnly = drawer.findViewById(R.id.navigation_read_only);
		subtitle = drawer.findViewById(R.id.navigation_subtitle);
		lists = drawer.findViewById(R.id.navigation_lists);
		newButton = drawer.findViewById(R.id.navigation_new);
		newButton.setOnClickListener(v -> {
			if (listing.bar() == Listing.Bar.OPEN_FOLDER) {
				pick(true);
			} else {
				showNew();
			}
		});
		openButton = drawer.findViewById(R.id.navigation_open);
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
		list = initList(R.id.navigation_list);
		nextList = initList(R.id.navigation_list_next);

		activity.findViewById(R.id.toolbar).setOnClickListener(v ->
				drawerLayout.openDrawer(drawer));
		OnBackPressedCallback back = new OnBackPressedCallback(false) {
			@Override
			public void handleOnBackPressed() {
				close();
			}
		};
		activity.getOnBackPressedDispatcher().addCallback(activity, back);
		drawerLayout.addDrawerListener(new DrawerLayout.SimpleDrawerListener() {
			@Override
			public void onDrawerStateChanged(int newState) {
				if (newState == DrawerLayout.STATE_IDLE &&
						!drawerLayout.isDrawerOpen(drawer)) {
					giveBackFocus();
				} else if (newState != DrawerLayout.STATE_IDLE &&
						!drawerLayout.isDrawerOpen(drawer)) {
					if (!list.hasFocus()) {
						focusBeforeOpening = activity.getCurrentFocus();
						keyboardBeforeOpening = SoftKeyboard.isOpen(list);
					}
					host.onOpening();
					// The code's keyboard does not stay over the drawer,
					// nor come back when a dialog opened from it closes.
					list.requestFocus();
					SoftKeyboard.hide(activity, list);
					if (unlisted) {
						unlisted = false;
						refresh();
					}
					// A listing is what storage has: the folder shown is
					// read again, keeping its rows until then, as files
					// may have come or gone elsewhere while the app was
					// in front.
					if (folder != null) {
						folder.forgetBut(level);
					}
					scrollToSelected();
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
				focusBeforeOpening = null;
				back.setEnabled(true);
			}

			@Override
			public void onDrawerClosed(@NonNull View view) {
				back.setEnabled(false);
				// It opens again where the file in the editor is.
				go(home());
				// Nothing more is read for rows nobody sees.
				imageFaces.stop();
			}
		});
		// A drawer left open before a rotation is opened again without
		// telling the listener, once the layout has restored its state.
		drawer.post(() -> back.setEnabled(drawerLayout.isDrawerOpen(drawer)));

		Bundle state = activity.getSavedStateRegistry()
				.consumeRestoredStateForKey(STATE);
		Level restored = state != null
				? Level.of(state.getString(LEVEL))
				: null;
		// The database's list, which was a level, is none any more.
		if (restored != null) {
			level = restored;
			// Where the list was scrolled to, once it is listed again.
			pendingScroll = BundleCompat.getParcelable(state, SCROLL,
					Parcelable.class);
			// A screen made again in the same process knows the library
			// at once; then its level is a place to go to before the
			// start told it.
			String key = restored.key();
			if (key != null && projects.isLibrary(key)) {
				libraryKey = key;
			}
		}
		activity.getSavedStateRegistry().registerSavedStateProvider(STATE,
				() -> {
					Bundle bundle = new Bundle();
					bundle.putString(LEVEL, level.name());
					RecyclerView.LayoutManager layout = list.getLayoutManager();
					Parcelable scroll = pendingScroll != null
							? pendingScroll
							: layout != null
							? layout.onSaveInstanceState()
							: null;
					if (scroll != null) {
						bundle.putParcelable(SCROLL, scroll);
					}
					return bundle;
				});
		// The level is listed at once: a drawer left open over a
		// rotation shows it, and New acts on it, before anything else
		// tells the drawer what to show.
		refresh();
		// Open again over a rotation, it shows the file in the editor,
		// as when opened (NAVIGATION 6.2).
		drawer.post(() -> {
			if (drawerLayout.isDrawerOpen(drawer) && pendingScroll == null) {
				scrollToSelected();
			}
		});
		loadRecent();
	}

	/** Opens the drawer on the examples' folder. */
	public void showExamples() {
		examplesAsked = examplesKey == null && examplesFailed == null;
		if (examplesKey != null) {
			go(Level.root(examplesKey));
		} else {
			// The top level, whose Examples row says what it waits for.
			go(Level.TOP);
			if (examplesFailed != null) {
				tell(examplesFailed);
			}
		}
		drawerLayout.openDrawer(drawer);
	}

	/**
	 * Takes the library's session: the row Shaders leads into it, and
	 * the drawer opens there while no other file is in the editor.
	 */
	public void setLibrary(@NonNull String key) {
		libraryKey = key;
		// A level of it listed before it was known lists it as the
		// library from now on.
		if (folder != null && folder.key().equals(key)) {
			folder.setLooks(looks(key, true));
			folder.setDecoration(libraryRoot);
		}
		// The screen can show a file by now.
		newFile.resume();
		loadRecent();
		if (!drawerLayout.isDrawerVisible(drawer)) {
			go(home());
		}
		if (newShaderAsked) {
			showNewShader();
		}
	}

	/**
	 * Takes the picture kept for the file at path of the folder opened
	 * before with key: the rows that show it change, and nothing is
	 * read again.
	 */
	public void setPicture(@NonNull String key, @NonNull ProjectPath path,
			@NonNull byte[] png) {
		if (folder != null && folder.key().equals(key)) {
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
		if (folder != null) {
			folder.forget();
		}
	}

	/**
	 * Lets go of the library, which is put aside, until it is set
	 * again: the drawer shows the top level.
	 */
	// The file in the editor is place now. An image's sheet offered its
	// lines to the file shown when it opened: it goes when another is
	// shown, as when an import opens the shader it made.
	private void setOpen(@Nullable Item.Place place) {
		if (!Objects.equals(open, place)) {
			imageSheets.dismiss();
		}
		open = place;
	}

	public void closeLibrary() {
		libraryKey = null;
		libraryRoot.clear();
		setOpen(null);
		running = null;
		used = Collections.emptySet();
		go(Level.TOP);
	}

	/**
	 * Lists the shaders of the database that could not be moved after
	 * the files of the library's root, where a tap opens them.
	 */
	public void setNotMoved(@NonNull List<LibraryMove.Failed> failed) {
		libraryRoot.setNotMoved(failed);
	}

	private void refreshLibraryRoot() {
		if (listing != null && libraryKey != null &&
				level.equals(Level.root(libraryKey))) {
			refresh();
		}
	}

	@Override
	public void setSelectedShaderId(long id) {
		// Only a shader that was not moved is still in the database.
		setOpen(id > 0 && libraryKey != null
				? new Item.Place(Level.root(libraryKey), LibraryRoot.key(id))
				: null);
		running = open;
		used = Collections.emptySet();
		if (listing != null) {
			refresh();
		}
	}

	/**
	 * Marks the file at shown of the folder opened before with key as
	 * the one in the editor, running as the file that runs, if any, and
	 * used as the files that runs uses; and the unsaved text there.
	 */
	public void setOpenFile(@NonNull String key, @NonNull ProjectPath shown,
			@Nullable ProjectPath running, @NonNull List<ProjectPath> used) {
		setOpen(place(key, shown));
		this.running = running != null ? place(key, running) : null;
		Set<Item.Place> places = new HashSet<>();
		for (ProjectPath path : used) {
			places.add(place(key, path));
		}
		this.used = places;
		if (!drawerLayout.isDrawerVisible(drawer)) {
			// It opens where the file in the editor is, also when that
			// came after the drawer closed; the rows of the level it is
			// at already are made when it opens.
			if (home().equals(level)) {
				unlisted = true;
			} else {
				go(home());
			}
		} else if (listing != null) {
			refresh();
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
		showNew(libraryKey, null, activity.getString(R.string.nav_shaders),
				NewSheet.Kind.SHADER);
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
		Level in = place(key, path).level();
		if (projects.isLibrary(in.key()) || readOnly) {
			showNewShader();
			return;
		}
		String folder = in.path();
		Recent known = storageRoot.find(key);
		String where = known != null
				? known.name()
				: key.equals(projects.storageKey())
				? UserFilesProvider.TITLE
				: "";
		showNew(key, folder != null ? ProjectPath.parse(folder).value() : null,
				folder != null
						? where + " / " + folder.replace("/", " / ")
						: where,
				NewSheet.Kind.SHADER);
	}

	/**
	 * Reads the folders of the folder opened before with key again, as
	 * files of it were renamed or deleted.
	 */
	/**
	 * Takes that the file at path of the folder opened before with key
	 * was saved here: a README orders its folder, which is listed again.
	 */
	public void saved(@NonNull String key, @NonNull ProjectPath path) {
		if (Readme.is(path.getFileName())) {
			reread(key, path);
		}
	}

	/** Undo was asked of a step of link, an action of the drawer's. */
	public void undo(@NonNull Document.Link link) {
		folderActions.undo(link);
	}

	public void reread(@NonNull String key) {
		if (folder != null && folder.key().equals(key)) {
			// The level shown is read again in place: a rename does not
			// throw the list back to its top.
			folder.forgetBut(level);
		}
	}

	@Override
	public void destroy() {
		if (sheet != null) {
			sheet.dismiss();
		}
		imageSheets.dismiss();
		newFile.destroy();
		if (folder != null) {
			folder.close();
		}
		imageFaces.destroy();
		executor.shutdownNow();
		listings.shutdownNow();
		handler.removeCallbacksAndMessages(null);
	}

	@NonNull
	private RecyclerView initList(int id) {
		RecyclerView recyclerView = drawer.findViewById(id);
		recyclerView.setLayoutManager(new LinearLayoutManager(activity));
		NavigationAdapter adapter = new NavigationAdapter(bitmaps,
				new NavigationAdapter.Listener() {
					@Override
					public void onTap(@NonNull Item item) {
						tap(item);
					}

					@Override
					public void onLongPress(@NonNull Item item,
							@NonNull View view) {
						showRowMenu(item, view);
					}

					@Override
					public void onNewShader() {
						showNew();
					}

					@Override
					public void onShowExamples() {
						showExamples();
					}

					@Override
					public void onNotice(@NonNull Notice.Action action) {
						if (action == Notice.Action.NEW_SHADER) {
							showNewShader();
							return;
						} else if (action == Notice.Action.EXAMPLES) {
							showExamples();
							return;
						} else if (folder == null) {
							openStorage();
							refresh();
							return;
						}
						switch (action) {
							case STOP -> folder.stop(level);
							case TRY_AGAIN -> folder.reread(level);
							case CHOOSE_AGAIN -> pick(!folder.isFile(),
									folder.uri());
							case REMOVE -> remove(folder.key(),
									folder.name());
							default -> {
							}
						}
					}
				});
		adapter.setImages(images());
		recyclerView.setAdapter(adapter);
		return recyclerView;
	}

	/**
	 * Return how many shaders the root of session id holds: the files
	 * named as shaders that run, and the folders with a main.frag, or
	 * -1 when it cannot be listed. Reads storage: off the main thread.
	 */
	private int shaderCount(String id) {
		SafProjects.Opened opened = projects.openFiles(id);
		ProjectStore files = opened != null ? opened.files() : null;
		if (files == null ||
				!(files.list(null) instanceof ProjectStore.Entries entries)) {
			return -1;
		}
		int count = 0;
		for (ProjectStore.Entry entry : entries.entries()) {
			String name = entry.name();
			if (entry.folder()) {
				ProjectPath main = ProjectPath.parse(name + "/" +
						ProjectManifest.MAIN).value();
				count += main != null && files.head(main, 1) != null ? 1 : 0;
			} else if (Naming.namesShader(name)) {
				++count;
			}
		}
		return count;
	}

	private void loadRecent() {
		String library = libraryKey;
		String examples = examplesKey;
		try {
			executor.execute(() -> {
				List<ProjectSessions.Recent> places = projects.places();
				// Every place is counted by one rule: the shaders of its
				// root and its folders with a main.frag.
				int shaders = library != null
						? shaderCount(library)
						: -1;
				// Each place shows the picture of what runs there.
				Map<String, byte[]> pictures = new HashMap<>();
				List<String> keys = new ArrayList<>();
				for (ProjectSessions.Recent place : places) {
					keys.add(place.id());
				}
				keys.add(library);
				for (String key : keys) {
					byte[] png = runningPicture(key);
					if (png != null) {
						pictures.put(key, png);
					}
				}
				byte[] examplesPicture = runningPicture(examples);
				if (examplesPicture != null) {
					pictures.put(examples, examplesPicture);
				}
				int exampleShaders = examples != null
						? shaderCount(examples)
						: -1;
				handler.post(() -> {
					storageRoot.setPlaces(places);
					storageRoot.setLibrary(library, shaders);
					storageRoot.setExamples(examples, exampleShaders);
					storageRoot.setPictures(pictures);
					if (outer(level).equals(Level.TOP)) {
						refresh();
					}
				});
			});
		} catch (RejectedExecutionException e) {
			// Destroyed.
		}
	}

	/**
	 * Show the image at path in the folder open in its sheet, as a tap
	 * on its row does, also while the drawer is closed.
	 */
	public void showImage(@NonNull ProjectPath path) {
		if (folder != null) {
			String key = path.toString();
			showImage(Item.Place.file(folder.key(), key).level(), new Row(key,
					Row.Kind.IMAGE, Face.of(Row.Kind.IMAGE, key, null), key,
					null, 0, null, Set.of(), Set.of()));
		}
	}

	// The image of row in the folder of level, in its sheet. Its read
	// stops when the sheet goes.
	private void showImage(@NonNull Level level, @NonNull Row row) {
		if (folder != null) {
			imageSheets.show(folder, level, row, running, used,
					(project, path, sheet) -> sheet.setOnDismiss(
							imageFaces.large(project.files(), path,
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

	// The images rows of the folder shown stand for, read small.
	@NonNull
	private NavigationAdapter.Images images() {
		return new NavigationAdapter.Images() {
			@Nullable
			@Override
			public Bitmap image(@NonNull Row row) {
				ImageFaces.Small small = small(row);
				return small != null ? small.bitmap() : null;
			}

			@Nullable
			@Override
			public String size(@NonNull Row row) {
				ImageFaces.Small small = small(row);
				return small != null
						? activity.getString(R.string.nav_image_size,
								small.format(), small.width(), small.height())
						: null;
			}

			@Nullable
			@Override
			public String spoken(@NonNull Row row) {
				ImageFaces.Small small = small(row);
				return small != null
						? activity.getString(R.string.nav_kind_image_size,
								small.width(), small.height())
						: null;
			}

			@Override
			public void want(@NonNull Row row, @NonNull Runnable ready) {
				String id = imageId(row);
				OpenProject project = folder != null
						? folder.project()
						: null;
				var path = ProjectPath.parse(row.key());
				if (id != null && project != null && path.isSuccess()) {
					imageFaces.want(id, project, path.value(), ready);
				}
			}

			@Override
			public void unwant(@NonNull Row row) {
				String id = imageId(row);
				if (id != null) {
					imageFaces.unwant(id);
				}
			}

			@Nullable
			private ImageFaces.Small small(@NonNull Row row) {
				String id = imageId(row);
				return id != null ? imageFaces.get(id) : null;
			}
		};
	}

	// An image of the folder shown, as it was when listed.
	@Nullable
	private String imageId(@NonNull Row row) {
		return folder != null
				? folder.key() + "\n" + row.key() + "\n" + row.changed()
				: null;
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

	// What the rows of the folder opened before with key show besides
	// names: the pictures of its shaders, and for the library, of
	// library, the file the wallpaper shows. Read off the main thread.
	@NonNull
	private FolderSource.Looks looks(@NonNull String key, boolean library) {
		Context app = activity.getApplicationContext();
		return new FolderSource.Looks() {
			@Nullable
			@Override
			public byte[] picture(@NonNull ProjectPath path) {
				Previews previews = projects.previews(key);
				Previews.Picture picture = previews != null
						? previews.get(path)
						: null;
				return picture != null
						? OldPlaceholder.real(app, picture.png())
						: null;
			}

			@Nullable
			@Override
			public ProjectPath wallpaper() {
				return library
						? projects.library().wallpaperFile(
								projects.wallpaper().current(),
								ShaderEditorApp.preferences
										.getWallpaperShader())
						: null;
			}
		};
	}

	private void pick(boolean folder) {
		pick(folder, null);
	}

	// The picker starts where what is chosen again was, if it can.
	private void pick(boolean folder, @Nullable Uri was) {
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
			(folder ? pickFolder : pickFile).launch(intent);
		} catch (ActivityNotFoundException e) {
			Message.show(activity, R.string.nav_cannot_pick);
		}
	}

	// Cancelling the picker changes nothing.
	private void onPicked(@NonNull ActivityResult result, boolean folder) {
		Intent data = result.getData();
		Uri uri = data != null ? data.getData() : null;
		if (result.getResultCode() != Activity.RESULT_OK || uri == null) {
			return;
		}
		// A folder chosen again opens anew, not as it was lost.
		if (this.folder != null) {
			this.folder.close();
			this.folder = null;
			imageFaces.stop();
		}
		if (folder) {
			projects.openTree(uri, data.getFlags(),
					opened -> onOpened(opened, true));
		} else {
			projects.openDocument(uri, data.getFlags(),
					opened -> onOpened(opened, false));
		}
	}

	// The drawer opens on what was picked, a folder or the folder of a
	// file of the app's own storage where it is; nothing starts running.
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
		folderSource(opened.id()).adopt(opened.project(), opened.problem(),
				!tree && part == null);
		loadRecent();
		Level to = part == null || part.isEmpty()
				? Level.root(opened.id())
				: Item.Place.file(opened.id(), tree ? part + "/-" : part)
						.level();
		go(to);
		drawerLayout.openDrawer(drawer);
		if (part != null && !outer(to).equals(Level.TOP)) {
			tell(activity.getString(R.string.nav_opened_here,
					partName(opened.id(), part)));
		}
	}

	// Of what is at part of the library or of the app's own storage.
	@NonNull
	private String partName(@NonNull String key, @NonNull String part) {
		return !part.isEmpty()
				? part.substring(part.lastIndexOf('/') + 1)
				: projects.isLibrary(key)
				? Library.FOLDER
				: UserFilesProvider.TITLE;
	}

	// Removing only takes it from Other places; the question says when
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
		if (key.equals(level.key())) {
			go(Level.TOP);
		}
		projects.remove(key, removed -> {
			storageRoot.setLost(key, false);
			loadRecent();
		});
	}

	@NonNull
	private FolderSource folderSource(@NonNull String key) {
		if (folder == null || !folder.key().equals(key)) {
			if (folder != null) {
				folder.close();
				imageFaces.stop();
			}
			folder = new FolderSource(activity, holds, listings, handler,
					key, storageRoot,
					new FolderSource.Opener() {
						@Override
						public boolean open(@NonNull ProjectPath path,
								boolean single) {
							// One with unsaved text here opens here.
							Projects.Shown at = folder.unsaved().contains(
									path.toString())
									? new Projects.Shown(key, path, single)
									: projects.shown(key, path);
							boolean opening = host.onOpenFile(at.id(),
									at.path(), single);
							if (opening) {
								close();
							}
							return opening;
						}

						@Override
						public void image(@NonNull Level level,
								@NonNull Row row) {
							showImage(level, row);
						}
					},
					folderActions::act,
					// Asked where it is known, not of what the drawer
					// was told so far: a level listed before the start
					// told it is the library's all the same.
					looks(key, projects.isLibrary(key)),
					() -> {
				if (folder != null && folder.key().equals(level.key())) {
					refresh();
				}
			});
			folder.setDecoration(projects.isLibrary(key)
					? libraryRoot
					: key.equals(projects.storageKey())
					? storageRoot
					: null);
		}
		return folder;
	}

	private boolean isActivityAlive() {
		return !activity.isFinishing() && !activity.isDestroyed();
	}

	// Where the file at path of the folder with key is listed.
	@NonNull
	private Item.Place place(@NonNull String key, @NonNull ProjectPath path) {
		Projects.Shown at = projects.shown(key, path);
		return Item.Place.file(at.id(), at.path().toString());
	}

	@NonNull
	private Level home() {
		if (open != null) {
			return open.level();
		}
		return libraryKey != null ? Level.root(libraryKey) : Level.TOP;
	}

	private void giveBackFocus() {
		View focus = focusBeforeOpening;
		focusBeforeOpening = null;
		if (focus != null && focus.requestFocus() && keyboardBeforeOpening &&
				focus instanceof CodeView code) {
			code.showKeyboardWhenFocused();
		}
	}

	// The app's own storage; its root is the top once it is known.
	private void openStorage() {
		waiting = new Notice(Notice.Kind.READING, null);
		projects.storage(key -> {
			if (!isActivityAlive()) {
				return;
			}
			waiting = new Notice(Notice.Kind.FAILED,
					"its session cannot be kept");
			if (folder != null && folder.key().equals(key)) {
				folder.setDecoration(storageRoot);
			}
			if (level.equals(Level.TOP)) {
				go(level);
			}
		});
	}

	// The root of the app's own storage is the top.
	@NonNull
	private Level outer(@NonNull Level level) {
		String storage = projects.storageKey();
		return storage != null && level.equals(Level.root(storage))
				? Level.TOP
				: level;
	}

	private void refresh() {
		listing = list(level);
		showHeader();
		show(list);
	}

	// Slides the next level in from the side it lies on; a level
	// beside this one, or one shown while the drawer is closed, just
	// replaces it.
	private void go(@NonNull Level to) {
		Level from = outer(level);
		to = outer(to);
		int direction = to.isBelow(from) ? 1 : from.isBelow(to) ? -1 : 0;
		if (to.equals(Level.TOP)) {
			if (!from.equals(to)) {
				// Its counts are what storage has, as a folder's rows are:
				// files may have gone, here or elsewhere, since they were
				// read.
				loadRecent();
			}
			String storage = projects.storageKey();
			to = storage != null ? Level.root(storage) : to;
		}
		level = to;
		if (folder != null && !folder.key().equals(to.key())) {
			folder.close();
			folder = null;
		} else if (folder != null) {
			folder.keep(to);
		}
		// What the level left wanted is not read any more.
		imageFaces.stop();
		listing = list(to);
		showHeader();
		list.animate().cancel();
		nextList.animate().cancel();
		list.setTranslationX(0);
		nextList.setTranslationX(0);
		nextList.setVisibility(View.GONE);
		if (direction == 0 || !drawerLayout.isDrawerVisible(drawer)) {
			show(list);
			list.scrollToPosition(0);
			return;
		}
		RecyclerView out = list;
		list = nextList;
		nextList = out;
		show(list);
		list.scrollToPosition(0);
		int width = lists.getWidth();
		list.setTranslationX(direction * width);
		list.setVisibility(View.VISIBLE);
		list.animate().translationX(0).setDuration(SLIDE_MILLIS);
		out.animate().translationX(-direction * width)
				.setDuration(SLIDE_MILLIS)
				.withEndAction(() -> {
					out.setVisibility(View.GONE);
					out.setTranslationX(0);
				});
	}

	@NonNull
	private Listing list(@NonNull Level level) {
		Order order = ShaderEditorApp.preferences.sortByLastModification()
				? Order.CHANGED
				: Order.BY_NAME;
		// What leads out of the storage needs no session of it.
		return level.key() == null
				? storageRoot.decorate(level, new Listing(
						UserFilesProvider.TITLE, null, false, false,
						Listing.Bar.OPEN, List.of(new Listing.Section(null,
								order.sort(storageRoot.mounts()))), waiting))
				: source(level).list(order);
	}

	private void show(@NonNull RecyclerView list) {
		List<Item> items = Item.of(listing, level, open, running, used);
		adapter(list).setItems(items, true, listing.notice());
		// Back where it was before a rotation, once there is something
		// to scroll: not on the empty list of a folder still read.
		Notice notice = listing.notice();
		if (pendingScroll != null && !items.isEmpty() && (notice == null ||
				notice.kind() != Notice.Kind.READING)) {
			RecyclerView.LayoutManager layout = list.getLayoutManager();
			if (layout != null) {
				layout.onRestoreInstanceState(pendingScroll);
			}
			pendingScroll = null;
		}
	}

	private void showHeader() {
		menu.setVisibility(listing.sortable() ? View.VISIBLE : View.GONE);
		// The part before the last is the way up.
		String key = level.key();
		path.show(Crumb.path(level, UserFilesProvider.TITLE,
				key == null || key.equals(projects.storageKey())
						? null
						: folderSource(key).name()), this::go);
		// Said when the drawer opens; without it TalkBack says " menu".
		drawerLayout.setDrawerTitle(GravityCompat.START, listing.title());
		readOnly.setVisibility(listing.readOnly() ? View.VISIBLE : View.GONE);
		subtitle.setText(listing.subtitle());
		((View) subtitle.getParent()).setVisibility(
				listing.subtitle() == null ? View.GONE : View.VISIBLE);
		// Open stands beside the first button on every level.
		Listing.Bar action = listing.bar();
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
	private Source source(@NonNull Level level) {
		return folderSource(level.key()).at(level);
	}

	private void tap(@NonNull Item item) {
		String key = item.row() != null ? item.row().key() : null;
		long shader = LibraryRoot.shader(key);
		if (shader > -1) {
			host.onOpenShader(shader);
			close();
			return;
		}
		switch (item.tap()) {
			case ENTER -> go(item.row().enters());
			case OPEN, OPEN_AND_RUN, SHOW_IMAGE -> {
				if (source(level).open(item.row(),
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
			case MORE -> {
				if (folder != null) {
					folder.more(level);
				}
			}
			default -> {
			}
		}
	}

	// A file or folder in the folder shown; a shader in the library where
	// nothing can be made.
	private void showNew() {
		if (listing.readOnly()) {
			showNewShader();
			return;
		}
		String path = level.path();
		showNew(level.key(), path != null
						? ProjectPath.parse(path).value()
						: null,
				listing.title(), NewSheet.Kind.SHADER);
	}

	private void showNew(@NonNull String key, @Nullable ProjectPath in,
			@NonNull String where, @NonNull NewSheet.Kind kind) {
		if (sheet != null) {
			sheet.dismiss();
		}
		sheet = newSheet(kind);
		newFile.show(sheet, key, in, where);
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
				try {
					pickLocation.launch(new Intent(
							Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
							Intent.FLAG_GRANT_READ_URI_PERMISSION |
									Intent.FLAG_GRANT_WRITE_URI_PERMISSION |
									Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION));
				} catch (ActivityNotFoundException e) {
					Message.show(activity, R.string.nav_cannot_pick);
				}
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
				sheet == null) {
			return;
		}
		projects.openTree(uri, data.getFlags(), opened -> {
			loadRecent();
			OpenProject project = opened.project();
			if (project != null) {
				holds.hold(project);
			}
			if (sheet != null && isActivityAlive() && opened.id() != null) {
				// A folder of the app's own storage is where it is.
				String part = opened.part();
				String name = project != null ? project.name() : null;
				newFile.show(sheet, opened.id(),
						part != null && !part.isEmpty()
								? ProjectPath.parse(part).value()
								: null,
						part != null
								? partName(opened.id(), part)
								: name != null ? name : "");
			} else if (sheet != null) {
				sheet.fail(activity.getString(R.string.nav_cannot_open_folder));
			}
			// The sheet holds it now, if it takes it.
			if (project != null) {
				holds.release(project);
			}
		});
	}

	// The folder that holds what was created is read again.
	private void reread(@NonNull String key, @NonNull ProjectPath path) {
		if (folder != null && folder.key().equals(key)) {
			folder.reread(Item.Place.file(key, path.toString()).level());
		}
	}

	private void showOrderMenu() {
		boolean changed = ShaderEditorApp.preferences.sortByLastModification();
		PopupMenu popup = new PopupMenu(drawer.getContext(), menu, Gravity.END);
		Menu orderMenu = popup.getMenu();
		orderMenu.add(Menu.NONE, R.string.nav_order_changed, Menu.NONE,
				R.string.nav_order_changed).setChecked(changed);
		orderMenu.add(Menu.NONE, R.string.nav_order_name, Menu.NONE,
				R.string.nav_order_name).setChecked(!changed);
		// One of them, marked at the end of its row.
		orderMenu.setGroupCheckable(Menu.NONE, true, true);
		popup.setOnMenuItemClickListener(item -> {
			ShaderEditorApp.preferences.setSortByLastModification(
					item.getItemId() == R.string.nav_order_changed);
			refresh();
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
		if (row.actions().isEmpty()) {
			return;
		}
		PopupMenu popup = new PopupMenu(drawer.getContext(), view, Gravity.END);
		popup.setForceShowIcon(true);
		Menu rowMenu = popup.getMenu();
		// Delete is set apart, in its own group, and in the error colour.
		MenuCompat.setGroupDividerEnabled(rowMenu, true);
		for (Row.Action action : row.actions()) {
			switch (action) {
				case RUN -> rowMenu.add(Menu.NONE, action.ordinal(),
						Menu.NONE, R.string.nav_run_this_file)
						.setIcon(R.drawable.ic_play_arrow);
				case NEW_HERE -> rowMenu.add(Menu.NONE, action.ordinal(),
						Menu.NONE, R.string.nav_new_file_here)
						.setIcon(R.drawable.ic_add);
				case RENAME -> rowMenu.add(Menu.NONE, action.ordinal(),
						Menu.NONE, R.string.nav_rename).setIcon(R.drawable.ic_edit);
				case DUPLICATE -> rowMenu.add(Menu.NONE, action.ordinal(),
						Menu.NONE, R.string.nav_duplicate)
						.setIcon(R.drawable.ic_content_copy);
				case DELETE -> addDestructive(rowMenu, action.ordinal(),
						R.string.nav_delete, R.drawable.ic_delete);
				case REMOVE -> rowMenu.add(Menu.NONE, action.ordinal(),
						Menu.NONE, R.string.nav_remove_from_list);
			}
		}
		popup.setOnMenuItemClickListener(menuItem -> {
			Row.Action action = Row.Action.values()[menuItem.getItemId()];
			String into = row.enters() != null ? row.enters().key() : null;
			if (action == Row.Action.REMOVE) {
				remove(row.key(), row.name());
			} else if (into != null && !into.equals(level.key())) {
				// The library's row acts in the library.
				showNew(into, null, row.name(), NewSheet.Kind.EMPTY);
			} else {
				source(level).act(row, action);
			}
			return true;
		});
		popup.show();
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

	// Over the drawer, which would hide the bottom bar.
	private void tell(@NonNull String message) {
		Snackbar.make(drawer, message, Snackbar.LENGTH_LONG).show();
	}

	// As far as needed to show the selected row, with its heading when
	// both fit, and not at all when the row is in view: pinned a third
	// down, a short list lost the heading above it off the top.
	private void scrollToSelected() {
		NavigationAdapter adapter = adapter(list);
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

	private void close() {
		drawerLayout.closeDrawer(drawer);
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

	@NonNull
	private static NavigationAdapter adapter(@NonNull RecyclerView list) {
		return (NavigationAdapter) list.getAdapter();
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
