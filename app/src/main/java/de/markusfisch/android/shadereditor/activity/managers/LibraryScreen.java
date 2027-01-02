package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.IntentCompat;
import androidx.core.os.BundleCompat;
import androidx.core.util.Consumer;
import androidx.core.util.Supplier;
import androidx.core.view.OneShotPreDrawListener;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.ViewModelProvider;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import org.jetbrains.annotations.Contract;
import java.util.Arrays;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;
import de.markusfisch.android.shadereditor.activity.ScreenModel;
import de.markusfisch.android.shadereditor.community.ShaderLink;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.database.DataSource;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.InsertTexture;
import de.markusfisch.android.shadereditor.editor.NewSound;
import de.markusfisch.android.shadereditor.editor.NewText;
import de.markusfisch.android.shadereditor.editor.ShaderInputs;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.fragment.ValueSource;
import de.markusfisch.android.shadereditor.project.AssetProjectFiles;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.HalfUpdate;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.Library;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.LibraryMove;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.AppTextures;
import de.markusfisch.android.shadereditor.navigation.Moves;
import de.markusfisch.android.shadereditor.navigation.OpenedFrom;
import de.markusfisch.android.shadereditor.navigation.Others;
import de.markusfisch.android.shadereditor.navigation.Shown;
import de.markusfisch.android.shadereditor.project.LibraryUpdate;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.Previews;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.Unzip;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.opengl.Keep;
import de.markusfisch.android.shadereditor.opengl.PassValues;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.opengl.SongPlace;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.opengl.ValueAsk;
import de.markusfisch.android.shadereditor.project.Copies;
import de.markusfisch.android.shadereditor.project.FirstSteps;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.PassLine;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyJson;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;
import de.markusfisch.android.shadereditor.service.LiveWallpaper;
import de.markusfisch.android.shadereditor.tuning.Adjusting;
import de.markusfisch.android.shadereditor.tuning.ToControl;
import de.markusfisch.android.shadereditor.tuning.TunedPlace;
import de.markusfisch.android.shadereditor.tuning.TuningSession;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.DocsSheet;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.ControlPanel;
import de.markusfisch.android.shadereditor.widget.LookSheet;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.view.Motion;
import de.markusfisch.android.shadereditor.widget.NumberDialog;
import de.markusfisch.android.shadereditor.widget.PassesSheet;
import de.markusfisch.android.shadereditor.widget.RenameDialog;
import de.markusfisch.android.shadereditor.widget.SaidWords;
import de.markusfisch.android.shadereditor.widget.SongRow;
import de.markusfisch.android.shadereditor.widget.TuningBar;
import de.markusfisch.android.shadereditor.widget.Trying;

/**
 * The main screen where the shaders are files: of the library, of other
 * folders, of the examples. It owns what is open: a file, a shader of
 * the database that was not moved, or nothing.
 */
public final class LibraryScreen implements ShaderScreen {
	// Reads which file of the library follows one that went.
	private final ExecutorService newest =
			Executors.newSingleThreadExecutor();
	// Looks at the calls of a library that is compared with its copy. Not
	// ended with the screen: what it holds is let go once it is done.
	private static final Executor COMPARING =
			Executors.newSingleThreadExecutor();
	@NonNull
	private final ProjectLinks links;
	private final Handler handler = new Handler(Looper.getMainLooper());
	// As the engine reports it: the one truth of "runs now", for the
	// toolbar's ▶ and the drawer's.
	private boolean drawing;
	private boolean destroyed;

	private static final String OPEN = "open";
	private static final String PAGE_BACK = "page_back";
	private static final String DESCRIPTION = "description";
	private static final String PAGE_KEY = "page_key";
	private static final String PAGE_PATH = "page_path";
	private static final String PAGE_SINGLE = "page_single";
	private static final String PAGE_STATE = "page_state";
	private static final String TUNED = "tuned";
	private static final String TUNED_FILE = "tuned_file";
	private static final String TUNED_FROM = "tuned_from";
	private static final String TUNED_TEXT = "tuned_text";
	private static final String TUNED_STEP = "tuned_step";
	private static final String TUNED_KEYBOARD = "tuned_keyboard";
	private static final String CHANGED_FROM = "changed_from";
	private static final String CHANGED_TEXT = "changed_text";
	private static final String CHANGED_START = "changed_start";
	private static final String WAITS = "waits";
	private static final String ADJUSTS = "adjusts";
	private static final String ASKS_IMPORT = "asks_shadertoy_import";
	private static final String MOVED_MESSAGE = "moved_message";
	private static final String PASSES_OPEN = "passes_open";
	private static final String PASS_SHOWN = "pass_shown";
	private static final String PICTURE_PAUSED = "picture_paused";

	private final AppCompatActivity activity;
	private final EditorFragment editorFragment;
	private final BarFrame frame;
	private final ShaderViewManager shaderViewManager;
	private final ShaderViewManager.Listener shaderViewListener;
	// The picture the reports and warnings told are of.
	private ProjectHolds.Picture warned;
	private final ExtraKeysManager extraKeysManager;
	private final NavigationManager navigationManager;
	private final DataSource dataSource;
	private final Host host;
	private ShaderManager shaderManager;
	// A file, shaderManager for a database shader that was not moved, or a
	// NothingOpen that says why. shaderManager is only used directly to
	// open and create database shaders.
	private OpenItem open;
	private ShaderList shaderListManager;
	private NavigationDrawer drawer;
	// The text was changed since it ran, or it is held back after a crash;
	// only where it does not run by itself.
	private boolean changedSinceRun;
	// What runs was said to be text, as last shown.
	private boolean saidText;
	private boolean held;
	@NonNull
	private final ScreenModel model;
	@NonNull
	private final ProjectHolds holds;
	@Nullable
	private ProjectFileManager files;
	@Nullable
	private LibraryStart libraryStart;
	@Nullable
	private LibraryLooks looks;
	private WallpaperScreens wallpaperScreens;
	@Nullable
	private LibraryAdd libraryAdd;
	private AddingLibrary addingLibrary;
	private LibraryPicking libraryPicking;
	private MovingToLibrary movingToLibrary;
	private UpdatingLibrary updatingLibrary;
	@Nullable
	private UpdatingLibrary.Dialogs updateDialogs;
	private final LibraryShare share;
	private final Describing describing;
	private final RestartUndo undo;
	private final ShaderStates keptStates;
	// From the frame-rate chip.
	private final PassesSheet passes;
	private List<LibraryMove.Failed> notMoved = List.of();
	// Whether this screen's start moved the database into the library.
	private boolean moves;
	// Also while the screen made again has nothing open yet: the page
	// shows again once its file is shown.
	private final Eye eye = new Eye();
	private boolean paged;
	// The very first start waits for its shader to draw, to show it in Full
	// screen; whatever the user does first is not interrupted.
	private boolean firstPicture;
	// Since the shader was opened: typed into, and told that
	// the wallpaper is behind.
	private boolean typed;
	private boolean saidWallpaper;
	// The shader both are of, which its tabs share.
	@Nullable
	private String typedFor;
	// What the bar's picture is of, once read, and how often one was asked
	// for.
	@Nullable
	private OpenedFrom.Entry storedOf;
	private int storedAsked;
	// What the move told in this start, to be read after that.
	@Nullable
	private String movedMessage;
	// Whether it offers the first steps beside it.
	private boolean movedGuide;
	// The line that offers them, and whether the first Full screen is to
	// show it again: till then its going says nothing.
	@Nullable
	private Snackbar movedBar;
	private boolean movedAfterFullScreen;
	// The file made to write in, until it is shown: its text shows.
	@Nullable
	private String writes;
	// The file made last, which the next screen shows if this one did not.
	@Nullable
	private ProjectPath made;
	// Text another app shared is being made a file.
	private boolean shares;
	// The file the person asked for, by key and path, until it is shown.
	@Nullable
	private String opening;
	// That file once it is shown, until it is known whether it runs.
	@Nullable
	private String opened;
	// Keeps a file the app ended on from running by itself, and the message
	// that says so while it shows.
	private RunGuard guard;
	@Nullable
	private Snackbar heldMessage;
	// What the save that is being told of wrote.
	private Set<ProjectPath> lastWritten = Set.of();
	// Null for a new screen, and where the shaders are rows of the
	// database.
	@Nullable
	private OpenState restored;
	// The list the file in the editor was opened from, or null; and the
	// one of the file being opened, which takes its place once that is shown.
	@Nullable
	private OpenedFrom listFrom;
	@Nullable
	private OpenedFrom listAsked;
	@Nullable
	private String listAskedFor;
	// The pages a link was followed from: a README in its sheet, as the
	// drawer keeps it, or a page in the editor, by the keys above.
	private final Back<Bundle> back = new Back<>();
	// As the share target in the manifest has them.
	private static final Set<String> ZIP_TYPES = Set.of("application/zip",
			"application/x-zip-compressed");
	// Where the page gone back to was read, once its file is open.
	@Nullable
	private Parcelable pageState;
	// What stood over the file the screen before had open, until that file
	// is shown again, or another is.
	@Nullable
	private Bundle waits;

	// What the page wrote for a file that is not shown yet.
	@Nullable
	private AddedInput added;
	// The question whether to import the JSON put into a shader.
	@Nullable
	private AlertDialog importQuestion;
	// The file shown over the one in the editor, or null.
	@Nullable
	private LookSheet look;
	private TuningBar tuningBar;
	// What showed before tuning.
	private boolean codeBeforeTuning;
	private boolean keyboardBeforeTuning;
	// The number tuned as the screen was turned, until the bar stands again.
	@Nullable
	private Bundle tunedOver;
	// The pause left its save to the stop, as a number was tuned.
	private boolean pausedTuning;
	// The code it shows on request (EDITOR 16).
	@Nullable
	private TuningSession tuning;
	@Nullable
	private CodeView tuningCode;
	// What runs offers to adjust, its panel, and what showed before it
	// opened; Back is Done.
	private Adjusting adjusting = new Adjusting(new Adjusting.Host() {
		@Override
		public void build(@NonNull Map<Control.Key, double[]> values,
				boolean open) {
			files.adjust(values, open);
		}

		@Override
		public boolean set(@NonNull Control.Key key,
				@NonNull double[] value) {
			return files.setAdjusted(key, value);
		}

		@Override
		public void setSpeed(float speed) {
			shaderViewManager.setSpeed(speed);
		}

		@Override
		public void keep(@NonNull Adjusting.Shader shader,
				@NonNull List<Control> controls,
				@NonNull Map<Control.Key, double[]> values,
				@NonNull Runnable refused) {
			looks.tuned(shader);
			holds.projects().setChosen(shader.folder(), shader.path(),
					controls, values, problem -> {
				if (problem != null) {
					refused.run();
					Message.show(activity, SaidWords.of(activity, problem));
				}
			});
		}
	});
	private ControlPanel controlPanel;
	private boolean codeBeforeAdjusting;
	// Whether the panel has something of what runs besides its controls: a
	// song that plays here, or something to try.
	private boolean bare;
	// Whether the bar has a place for Adjust: as it was while the shader
	// tapped is not known yet, so that the bar moves once at most.
	private boolean adjustPlace;
	private Trying tried;
	private final Runnable clock = this::clockGoesOn;
	private final ChoosingSong choosingSong;
	// A turn closed it: it opens again once the controls are known.
	private boolean adjusts;
	// Of whom, once a shader without controls runs: its song may come.
	@Nullable
	private Adjusting.Shader adjustsOf;
	// What runs, named as the drawer names it.
	@NonNull
	private String adjustName = "";
	private final OnBackPressedCallback backAdjusts =
			new OnBackPressedCallback(false) {
				@Override
				public void handleOnBackPressed() {
					closeAdjust();
				}
			};
	private final OnBackPressedCallback backTunes =
			new OnBackPressedCallback(false) {
				@Override
				public void handleOnBackPressed() {
					// The code goes first, then the bar.
					if (tuningCode != null) {
						showTuningCode(false);
					} else {
						tuningBar.back();
					}
				}
			};

	public LibraryScreen(@NonNull AppCompatActivity activity,
			@NonNull EditorFragment editorFragment,
			@NonNull BarFrame frame,
			@NonNull ShaderViewManager shaderViewManager,
			@NonNull ExtraKeysManager extraKeysManager,
			@NonNull NavigationManager navigationManager,
			@NonNull DataSource dataSource,
			@NonNull ScreenModel model,
			@NonNull ShaderViewManager.Listener shaderViewListener,
			@NonNull Host host) {
		this.activity = activity;
		this.editorFragment = editorFragment;
		this.frame = frame;
		// Resized for the keyboard whatever has the focus, also the tuning
		// bar's value with the code set aside, so that the views keep clear of
		// it themselves (SystemBarMetrics).
		activity.getWindow().setSoftInputMode(
				WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
		this.shaderViewManager = shaderViewManager;
		this.shaderViewListener = shaderViewListener;
		this.extraKeysManager = extraKeysManager;
		this.navigationManager = navigationManager;
		this.dataSource = dataSource;
		this.host = host;
		this.model = model;
		holds = new ProjectHolds(model.holds());
		links = new ProjectLinks(activity, holds,
				new ProjectLinks.Host() {
					@Override
					public Set<HostDirective.Format> drawnFormats() {
						return shaderViewManager.drawnFormats();
					}

					@Override
					public void showReference(
							@Nullable ExtraKeysManager.Reference reference) {
						extraKeysManager.showReference(reference);
					}

					@Override
					public void offerLibrary(boolean typing) {
						ProjectFile file = typing ? files.file() : null;
						extraKeysManager.showAddLibrary(file == null ||
								file.isReadOnly() ? null
								: () -> navigationManager.goToAddUniform(
								shaderManager.addUniformLauncher, files.key(),
								file.getPath(), null, null, true,
								AddUniformActivity.LIBRARIES));
					}

					@Override
					public void look(@NonNull LookSheet.Place place,
							@NonNull OpenProject project,
							@NonNull Document document,
							@Nullable String note,
							@Nullable LookSheet.Origin from) {
						showLook(place, project, document, note, from);
					}

					@Override
					public void again(@NonNull LookSheet.Origin from) {
						if (look != null) {
							look.close();
							look = null;
						}
						// The list takes over the room held, and the keyboard.
						editorFragment.again(from);
					}

					@Override
					public void lookUp(@NonNull DocsSheet.Content content) {
						editorFragment.lookUp(content);
					}

					@Override
					public void open(@NonNull ProjectPath path, int line,
							int column) {
						files.openAt(path, line, column);
					}

					@Override
					public int asked() {
						return files.asked();
					}

					@Override
					public void showBack(@Nullable String name, int line,
							@Nullable Runnable back) {
						extraKeysManager.showBack(name, line, back);
					}

					@Override
					public void made() {
						files.run();
						String key = files.key();
						if (key != null) {
							drawer.reread(key);
						}
					}

					@Override
					public void failed(@NonNull String message) {
						Message.show(activity, message);
					}

					@Override
					public void bringLibrary(@NonNull String missing,
							@NonNull String value) {
						String key = files.key();
						if (key != null) {
							libraryPicking.bring(key, missing, value);
						}
					}

					@Override
					public void compareLibrary(@NonNull ProjectPath folder) {
						String key = files.key();
						if (key != null) {
							LibraryScreen.this.compareLibrary(key, folder, true);
						}
					}

					@Override
					public void undo(@NonNull Document.Link link) {
						if (link instanceof RenameReferences.Rename rename &&
								rename.of != null) {
							link = rename.of;
						}
						if (link instanceof AddingLibrary.Link added) {
							addingLibrary.undo(added);
						} else if (drawer != null) {
							drawer.undo(link);
						}
					}

					@Override
					public void attachInput(@NonNull ProjectPath file,
							@NonNull String sampler,
							@Nullable String samplerType, boolean shaders) {
						navigationManager.goToAddUniform(
								shaderManager.addUniformLauncher, files.key(),
								file, sampler, samplerType, true,
								shaders ? AddUniformActivity.SHADERS : null);
					}
				});
		libraryAdd = new LibraryAdd(activity, holds.projects(), dataSource,
				new LibraryAdd.Listener() {
					@Override
					public void onAdded(@NonNull String key,
							@NonNull ProjectPath path) {
						open.save(false);
						if (shares) {
							shares = false;
							writes = key + "/" + path;
							opening = writes;
						}
						files.open(key, path, false);
						made = path;
						shaderListManager.loadShadersAsync();
					}

					@Override
					public void onCopied(@NonNull String key,
							@NonNull ProjectPath path,
							@NonNull OpenProject.Moment moment,
							@NonNull List<ProjectPath> copied) {
						open.save(false);
						files.showCopy(key, path, () -> {
							// Open until its files were read again.
							OpenProject original = moment.project();
							holds.hold(original);
							moment.reread(copied,
									() -> holds.release(original));
						});
						made = path;
						shaderListManager.loadShadersAsync();
					}

					@Override
					public void onFailed(@NonNull String message) {
						shares = false;
						Message.show(activity, message);
						// The start left the screen to what was to be added: the library's
						// file, then.
						if (waits()) {
							libraryStart.show();
						}
					}
				});
		describing = new Describing(activity, model, new Describing.Host() {
			@Override
			public Describing.Of described() {
				return LibraryScreen.this.described();
			}

			@Override
			public void openLinked(@NonNull ProjectPath path) {
				if (open instanceof ProjectFile file && files != null) {
					openLink(file, files.key(), path, null);
				}
			}

			@Override
			public void written(@NonNull ProjectPath path, int state) {
				if (open instanceof ProjectFile file && files != null) {
					files.goesOn(file.getProject().document(path), state);
					file.save(false);
				}
			}
		});
		share = new LibraryShare(activity, holds, navigationManager,
				() -> files.file(), new LibraryShare.Preview() {
					@Nullable
					@Override
					public String key() {
						return files.key();
					}

					@Nullable
					@Override
					public ProjectHolds.Picture picture() {
						return files.picture();
					}

					@Override
					public void take(@NonNull Object picture,
							@NonNull Consumer<ShaderEngine.Screenshot> taken) {
						// The GL thread answers behind a build, which may
						// take seconds with nothing to see of Share.
						if (shaderViewManager.hasShaderSettled()) {
							shaderViewManager.requestPicture(picture, taken);
						} else {
							taken.accept(null);
						}
					}

					@Override
					public void read(@Nullable PassValues.Pass pass,
							@NonNull Consumer<PassValues> read) {
						shaderViewManager.requestValues(files.picture(), pass,
								read);
					}

					@NonNull
					@Override
					public Supplier<Boolean> canFilm() {
						return frame.fullScreen().filming().isPossible();
					}

					@Nullable
					@Override
					public String filmSays() {
						return frame.filmSays();
					}

					@Override
					public void film(@NonNull String name) {
						frame.closeTop();
						closeAdjust();
						frame.fullScreen().film(name);
					}
				});
		frame.fullScreen().filming().setOnFilm(share::shareFilm);
		undo = new RestartUndo(activity, shaderViewManager,
				() -> open instanceof ProjectFile file ? file : null);
		keptStates = new ShaderStates(activity, holds, shaderViewManager,
				() -> open instanceof ProjectFile file ? file : null,
				new ShaderStates.States() {

					@Override
					public void wentElsewhere() {
						undo.wentElsewhere();
					}

					@Override
					public void restart() {
						shaderViewManager.restart();
					}

					@Override
					public void wentBack(@NonNull String then) {
						undo.wentBack(then);
					}

					@Override
					public void setAside(boolean aside) {
						editorFragment.setAside(aside,
								Motion.animates(activity.findViewById(
										R.id.preview)));
					}

					@Override
					public boolean share() {
						return !(open instanceof ProjectFile file) ||
								share.shareRunning(file, files.key());
					}

					@Nullable
					@Override
					public StateSending.Job send() {
						return open instanceof ProjectFile file
								? share.send(file, files.key()) : null;
					}

					@Override
					public void show(@NonNull String key,
							@NonNull ProjectPath entry) {
						openFile(key, entry, false);
						drawer.reread(key, entry);
					}
				});
		shaderViewManager.setRestartListener(undo::restarts);
		looks = new LibraryLooks(activity, holds.projects(), shaderViewManager,
				() -> shaderListManager.loadShadersAsync(),
				(key, path, png) -> {
					if (drawer != null) {
						drawer.setPicture(key, path);
						showStored(key, path, png);
					}
				},
				problem -> Message.show(activity, activity.getString(
						R.string.library_not_kept,
						SaidWords.of(activity, problem))),
				model.tuned());
		// Where ours is shown already, Android's preview does not come, and
		// nothing else asks the sheet again.
		wallpaperScreens = new WallpaperScreens(activity, holds.projects(),
				looks, host::showWallpaper, () -> frame.changed());
		// The wallpaper goes out of sight only after this screen is back.
		LiveWallpaper.RAN.observe(activity, of ->
				looks.lookAgain(() -> frame.changed()));
		shaderViewManager.setDrawingListener(drawn ->
				handler.post(() -> setDrawing(drawn)));
		guard = new RunGuard(new RunGuard.Store() {
			@NonNull
			@Override
			public String pending() {
				return ShaderEditorApp.preferences.getPendingCrashFile();
			}

			@Override
			public void setPending(@NonNull String file) {
				ShaderEditorApp.preferences.setPendingCrashFile(file);
			}

			@NonNull
			@Override
			public String held() {
				return ShaderEditorApp.preferences.getHeldFile();
			}

			@Override
			public void setHeld(@NonNull String file) {
				ShaderEditorApp.preferences.setHeldFile(file);
			}
		});
		files = new ProjectFileManager(activity, editorFragment, holds,
				createProjectFileListener(),
				(preparation, nothingRuns, quality, speed, given) -> {
					if (preparation != null) {
						ProjectFile file = files.file();
						String key = files.key();
						OpenProject project = file != null
								? file.getProject() : null;
						ProjectPath running = project != null
								? project.running() : null;
						OpenProject.Build built = files.build();
						ProjectHolds.Picture picture = files.picture();
						looks.quality(files.key(), running, quality,
								kept -> {
									if (file != null) {
										file.setQuality(kept);
									}
									if (picture == null || key != null &&
											!mayRun(key, running)) {
										given.run();
										return;
									}
									runs(picture);
									if (picture != warned) {
										warned = picture;
										shaderViewListener.onOtherShader();
									}
									shaderViewManager.setSpeed(speed);
									if (key != null && running != null) {
										// Before its first frame.
										triesOf(new Adjusting.Shader(key,
												running));
									}
									// What another folder showed never stays when this fails.
									shaderViewManager.setPlan(
											preparation, kept, picture,
											picture.drawn());
									if (file != null && running != null) {
										undo.ran(file, running);
									}
									keptStates.ran();
									// A sheet that came back opened before they were set.
									passesViewChanged();
									// Another shader, not another file of this one.
									String runs = key + "/" + running;
									if (!runs.equals(typedFor)) {
										typedFor = runs;
										typed = false;
										saidWallpaper = false;
									}
									looks.ran(key, running, project, built);
									given.run();
								});
					} else {
						// No build reports, so only the manifest can be wrong.
						forgetHeldMessage();
						showNothing();
						shaderViewListener.onOtherShader();
						shaderViewListener.onInfoLog(nothingRuns);
						given.run();
					}
				}, shaderViewManager);
		shaderViewManager.setReading(files::reads);
		tuningBar = activity.findViewById(R.id.tuning_bar);
		// Over the code, never over the toolbar or Find above it.
		tuningBar.setCeiling(activity.findViewById(R.id.content_frame));
		tuningBar.addOnLayoutChangeListener((v, left, top, right, bottom,
				oldLeft, oldTop, oldRight, oldBottom) -> {
			if (tuningCode != null) {
				tuningCode.setCover(bottom - top);
			}
		});
		activity.getOnBackPressedDispatcher().addCallback(activity,
				backTunes);
		controlPanel = activity.findViewById(R.id.control_panel);
		controlPanel.setCeiling(activity.findViewById(R.id.content_frame));
		activity.getOnBackPressedDispatcher().addCallback(activity,
				backAdjusts);
		frame.setOnAdjust(() -> {
			if (!closeAdjust()) {
				openAdjust();
			}
		});
		editorFragment.setOnErrorSelectedListener(this::goToError);
		editorFragment.setOnShaderToyShaderListener(this::askToImport);
		editorFragment.setValueSource(new ValueSource() {
			@Nullable
			@Override
			public ProjectPath file() {
				ProjectFile file = files.file();
				return file != null ? file.getPath() : null;
			}

			@Override
			public void ask(@Nullable ValueAsk ask,
					@Nullable ShaderEngine.ValueListener listener) {
				shaderViewManager.askValue(ask, listener);
			}
		});
		passes = new PassesSheet(activity, shaderViewManager, editorFragment,
				frame, new PassesSheet.Host() {
					@Override
					public void open(@NonNull ProjectPath path, int line) {
						// The one way a file opens from a line, with a way back.
						links.open(path, line);
					}

					@Override
					public void keepFrameRateLimit(int limit) {
						ProjectFile file = files.file();
						looks.keepFrameRateLimit(files.key(), file != null
								? file.getProject().running()
								: null, limit);
					}

					@Override
					public void showErrors() {
						editorFragment.showErrors();
					}

					@NonNull
					@Override
					public List<OpenProject.Used> reads() {
						ProjectFile file = files.file();
						OpenProject project = file != null
								? file.getProject()
								: null;
						ProjectPath runs = project != null
								? project.running()
								: null;
						return runs != null && project.reads(runs)
								? project.used()
								: List.of();
					}

					@Nullable
					@Override
					public String called(@NonNull ProjectPath path) {
						ProjectFile file = files.file();
						return file != null ? file.called(path) : null;
					}

					@Override
					public void showImage(@NonNull ProjectPath path) {
						drawer.showImage(path);
					}

					@Override
					public boolean canResize() {
						return files.file() != null;
					}

					@Override
					public void resize(@NonNull ProjectPath path,
							@NonNull String property,
							@NonNull Runnable otherwise) {
						resizePass(path, property, otherwise);
					}

					@Override
					public boolean canAddInput() {
						ProjectFile file = files.file();
						return file != null && !file.isReadOnly();
					}

					@Override
					public void addInput(@NonNull ProjectPath path) {
						navigationManager.goToAddUniform(
								shaderManager.addUniformLauncher, files.key(),
								path, null, null, true);
					}

					@Override
					public boolean canAddPass() {
						return canAddInput() && !files.file().isSingle() &&
								!InsertTexture.Target.of(files.file().getProject(),
										files.file().getPath(), "").included();
					}

					@Override
					public void addPass(@NonNull ProjectPath path) {
						drawer.showNewPass(files.key(), path);
					}

					@Override
					public void opening() {
						// The sheet would lie over the bar: the number is kept, as Done keeps
						// it, and the code comes back behind the sheet, without the keyboard.
						if (files.isTuning()) {
							keyboardBeforeTuning = false;
							tuningBar.done();
						}
					}
				});
		links.setPassShow(passes::show);
	
		drawer = createDrawer();
		shaderListManager = drawer;
		shaderManager = new ShaderManager(activity,
				editorFragment,
				shaderViewManager,
				shaderListManager,
				navigationManager,
				dataSource,
				true,
				shaderViewListener,
				this::showOpenTitle,
				() -> frame.showNotice(activity.getText(R.string.shader_saved),
						ShaderScreen.SAVED_NOTICE_MILLIS));
		// Nothing is open until the start shows a file: no database shader
		// stands in for it.
		open = nothing(OpenState.STARTING);
		shaderManager.setOnShownListener(() -> {
			movingToLibrary.sheet.drop();
			libraryPicking.sheet.drop();
			back.opened();
			host.canGoBack(!back.isEmpty());
			files.leave();
			open = shaderManager;
			forgetHeldMessage();
			showOpen();
		});
		shaderManager.setOnGoneListener(this::showLibraryFile);
		shaderManager.setPlacing(this::addAtFile);
		shaderManager.setSounding(this::addSound);
		shaderManager.setSongs(this::addSong);
		choosingSong = new ChoosingSong(activity,
				(shader, name) -> addSong(shader.toString(), name));
		controlPanel.setSong(new SongHost());
		frame.setOnSong(this::besidesChanged);
		tried = new ViewModelProvider(activity).get(Trying.class);
		controlPanel.setTrying(tried, shaderViewManager::tryOut);
		// Before a screen made anew draws what was tried in the last.
		shaderViewManager.tryOut(tried.now());
		shaderViewManager.setTriableListener(reads -> {
			if (tried.setReads(reads)) {
				controlPanel.showTries();
				shaderViewManager.tryOut(tried.now());
			}
			besidesChanged();
			tellAdjust(adjusting.isOpen());
		});
		// Without it a texture of the app is declared and never supplied.
		shaderManager.setBringing(this::bring);
		shaderManager.setOnPhoto(key -> drawer.reread(key));
		shaderManager.setUnplaced(model.unplaced());
		addingLibrary = new AddingLibrary(new LibraryHost());
		CommunityLibraries.Fetcher community =
				CommunityLibraries.of(activity, holds.projects());
		updatingLibrary = new UpdatingLibrary(new LibraryHost(),
				(key, looked) -> holds.look(key, opened -> looked.opened(
						opened.project(), opened.problem())),
				new UpdatingLibrary.Threads() {
					@Override
					public void work(@NonNull Runnable task) {
						COMPARING.execute(task);
					}

					@Override
					public void main(@NonNull Runnable task) {
						// Not the screen's, whose tasks go with it.
						new Handler(Looper.getMainLooper()).post(task);
					}
				}, community, AssetProjectFiles.of(activity.getAssets(),
						LibraryAdding.BUNDLED),
				AssetProjectFiles.of(activity.getAssets(),
						LibraryAdding.EARLIER),
				activity.getString(R.string.library_old_name));
		libraryPicking = new LibraryPicking(activity, holds, drawer,
				files::file, addingLibrary, community, this::holdCode);
		movingToLibrary = new MovingToLibrary(activity, holds, files::key,
				files::file, addingLibrary, this::holdCode);
		shaderManager.setLibraries((at, name) -> {
			String key = files.key();
			if (key == null) {
				return;
			} else if (!LibraryAdding.isBundled(name)) {
				libraryPicking.pick(key, name);
			} else if (files.file() != null && files.file().isReadOnly()) {
				tellReadOnly(files.file(), R.string.file_read_only_add);
			} else {
				libraryPicking.addPass(key, name);
			}
		});
		shaderManager.setOnNothingSharedListener(this::nothingCame);
		// Text another app shares or opens becomes a file of the library.
		shaderManager.setOnSharedListener(shared -> {
			shares = true;
			libraryAdd.addShared(shared.name(), shared.text());
		});
	}

	// half: files of it are missing.
	private void compareLibrary(@NonNull String key, @NonNull ProjectPath copy,
			boolean half) {
		if (!updatingLibrary.isBusy()) {
			updateDialogs = new UpdatingLibrary.Dialogs(activity, drawer,
					updatingLibrary, key, half);
			updatingLibrary.compare(key, copy, updateDialogs);
		}
	}

	@Override
	public void start(@Nullable Bundle saved, @Nullable Intent intent) {
		Bundle state = saved != null ? latest(saved) : null;
		// The library's file would replace incoming text. A file still being
		// read comes back with the state.
		boolean linked = state == null && !openZip(intent) &&
				openLinked(intent);
		boolean guide = state == null && asksFirstSteps(intent);
		boolean openedText = state == null && !linked &&
				shaderManager.handleSendText(intent);
		restored = state == null
				? null
				: OpenState.decode(state.getString(OPEN));
		movedMessage = state != null ? state.getString(MOVED_MESSAGE) : null;
		movedGuide = movedMessage != null;
		if (state != null) {
			waits = state.getBundle(WAITS);
			if (waits != null && model.left() == null) {
				// Only with what was drawn, which a process's end takes.
				waits.remove(PICTURE_PAUSED);
				waits.remove(ADJUSTS);
			}
			tunedOver = waits != null ? waits.getBundle(TUNED) : null;
		}
		if (tunedOver == null) {
			// The field of a step is no other number's.
			tuningBar.dismissStepField();
		}
		// A screen that had a file, a shader or nothing open comes back to
		// that; one that had not come that far shows what the library shows, as
		// a cold start does, unless shared text comes instead, or a shader the
		// screen before asked for.
		boolean show = !openedText && !linked && !guide &&
				!libraryAdd.awaits() &&
				(restored == null || restored.showsLibrary());
		// Nothing stands where the code is until what was open is back, or the
		// start has shown a file.
		open = nothing(restored != null &&
				(restored.isFile() || restored.showsLibrary())
				? restored
				: OpenState.STARTING);
		showOpen();
		startLibrary(show);
		// After the move, which was asked before.
		if (guide) {
			openFirstSteps();
		}
		libraryAdd.resume();
		if (state == null) {
			shareMore(intent);
		}
		// The examples are a folder like any other, with their pictures.
		ExamplePictures.fill(activity, holds.projects(), () -> {
			shaderListManager.loadShadersAsync();
			drawer.examplesPictured();
		});
	}

	@Override
	public void onRestoreInstanceState(@NonNull Bundle saved) {
		Bundle state = latest(saved);
		shaderManager.restorePendingImport(state);
		updateDialogs = UpdatingLibrary.Dialogs.restore(activity, drawer,
				updatingLibrary, state);
		share.restore(state, true);
		describing.restore(state.getBundle(DESCRIPTION));
		// Before the file is read: from here on the sheet has the keys.
		movingToLibrary.sheet.restore(state);
		libraryPicking.sheet.restore(state);
		if (!state.getBoolean(ShaderScreen.CODE_VISIBLE, true)) {
			// The page again, once its file is shown.
			eye.restore(restored != null && restored.isFile()
					? restored.key() + "/" + restored.path()
					: "");
		}
		if (restored != null && restored.isFile()) {
			back.restore(BundleCompat.getParcelableArrayList(state,
					PAGE_BACK, Bundle.class));
			host.canGoBack(!back.isEmpty());
			listAsked = restored.from();
			listAskedFor = restored.key() + "/" + restored.path();
			files.restore(restored);
		} else if (restored != null &&
				restored.kind() == OpenState.Kind.NOT_MOVED) {
			shaderManager.restore(restored.shader(),
					restored.title() != null ? restored.title() : "",
					restored.quality(), restored.modified());
			open = shaderManager;
			showOpen();
			// It has no passes to show.
			comeBack(null);
		} else if (restored != null &&
				restored.kind() == OpenState.Kind.NOTHING) {
			settle();
		}
		// Else not that far yet: the start shows what the library shows.
		if (restored == null || !restored.isFile()) {
			// No file comes back that a library's sheet could be about.
			movingToLibrary.sheet.drop();
			libraryPicking.sheet.drop();
		}
	}

	// All of it from one screen at one time.
	@NonNull
	private Bundle latest(@NonNull Bundle saved) {
		Bundle left = model.left();
		return left != null ? left : saved;
	}

	@Override
	public void onSaveInstanceState(@NonNull Bundle state) {
		// The value is kept, as Back keeps it, and the code shows again before
		// what shows is kept.
		leaveTuning();
		closeAdjust();
		state.putString(OPEN, openState().encode());
		state.putParcelableArrayList(PAGE_BACK,
				new ArrayList<>(back.pages()));
		// The only pointer to the first steps but the settings: a turn
		// must not take it.
		if (movedGuide) {
			state.putString(MOVED_MESSAGE, movedMessage);
		}
		if (updateDialogs != null) {
			updateDialogs.save(state);
		}
		state.putBundle(WAITS, waits != null ? waits : overFile());
		shaderManager.savePendingImport(state);
		share.save(state);
		state.putBundle(DESCRIPTION, describing.save());
		if (movingToLibrary != null) {
			movingToLibrary.sheet.save(state);
			libraryPicking.sheet.save(state);
		}
		// With nothing open the editor's view is gone for that reason.
		state.putBoolean(ShaderScreen.CODE_VISIBLE, open.hasText()
				? editorFragment.isCodeVisible()
				: !eye.restores());
	}

	@NonNull
	private Bundle overFile() {
		Bundle over = new Bundle();
		over.putBundle(TUNED, tunedOver);
		over.putBoolean(ASKS_IMPORT, importQuestion != null);
		over.putBoolean(ADJUSTS, adjusts);
		over.putBoolean(PASSES_OPEN, passes.wasOpen());
		over.putBoolean(PICTURE_PAUSED, passes.isPaused());
		over.putString(PASS_SHOWN, Objects.toString(passes.shownPass(), null));
		return over;
	}

	@Override
	public void onPostCreate() {
		showOpenTitle();
		// Offered before the screen was made again.
		if (movedMessage != null) {
			showMoved();
		}
	}

	@Override
	public void onStart() {
		// A screen made again goes on with the link the one before waited
		// for, after what it restored was shown.
		drawer.openLinked(null, this::nothingCame);
		passes.onStart();
		// The editor's view exists by now.
		if (!open.hasText()) {
			showOpen();
		}
		files.onStart();
	}

	@Override
	public void onStop() {
		if (!activity.isChangingConfigurations()) {
			frame.fullScreen().onLeft();
		}
		leaveTuning();
		closeAdjust();
		describing.keep();
		passes.onStop();
		files.onStop();
	}

	// Out of sight tuning ends as Done ends it, and the file is saved as the
	// pause did not while tuning, also if it ended meanwhile.
	private void leaveTuning() {
		if (files.isTuning() || pausedTuning) {
			pausedTuning = false;
			TuningSession turned = files.isTuning() &&
					activity.isChangingConfigurations() ? tuning : null;
			if (turned != null) {
				tuningBar.keepStepField();
			}
			BigDecimal step = tuningBar.step();
			boolean keyboard = keyboardBeforeTuning;
			files.endTuning(true);
			keepTuned(turned, step, keyboard);
			open.save(false);
		}
	}

	// Written as Done writes it; where it stands now is what comes back.
	private void keepTuned(@Nullable TuningSession turned,
			@Nullable BigDecimal step, boolean keyboard) {
		TuningSession.Spot spot = turned != null ? turned.spot() : null;
		ProjectFile file = files.file();
		if (spot == null || step == null || file == null) {
			return;
		}
		tunedOver = new Bundle();
		tunedOver.putString(TUNED_FILE, files.key() + "/" + file.getPath());
		ArrayList<String> texts = new ArrayList<>();
		ArrayList<String> starts = new ArrayList<>();
		List<TuningSession.Changed> changed = turned.changedNumbers();
		int[] froms = new int[changed.size()];
		for (int i = 0; i < froms.length; ++i) {
			froms[i] = changed.get(i).from();
			texts.add(changed.get(i).text());
			starts.add(changed.get(i).start());
		}
		tunedOver.putIntArray(CHANGED_FROM, froms);
		tunedOver.putStringArrayList(CHANGED_TEXT, texts);
		tunedOver.putStringArrayList(CHANGED_START, starts);
		tunedOver.putInt(TUNED_FROM, spot.from());
		tunedOver.putString(TUNED_TEXT, spot.text());
		tunedOver.putString(TUNED_STEP, step.toString());
		tunedOver.putBoolean(TUNED_KEYBOARD, keyboard);
	}

	// The bar again on the number it had, or none where that is gone.
	private void tuneAgain() {
		Bundle over = tunedOver;
		if (over == null) {
			return;
		}
		tunedOver = null;
		ProjectFile file = files.file();
		TunedPlace place = file != null && file == open &&
				(files.key() + "/" + file.getPath())
						.equals(over.getString(TUNED_FILE))
				? files.numberAt(over.getInt(TUNED_FROM),
						Objects.toString(over.getString(TUNED_TEXT), ""))
				: null;
		if (place == null || !tune(place)) {
			tuningBar.dismissStepField();
			return;
		}
		restoreStarts(over);
		keyboardBeforeTuning = over.getBoolean(TUNED_KEYBOARD);
		tuningBar.setStep(new BigDecimal(over.getString(TUNED_STEP)));
		tuningBar.listenForStep();
	}

	// Before and Revert reach what stood when the bar first opened.
	private void restoreStarts(@NonNull Bundle over) {
		int[] froms = over.getIntArray(CHANGED_FROM);
		List<String> texts = over.getStringArrayList(CHANGED_TEXT);
		List<String> starts = over.getStringArrayList(CHANGED_START);
		if (froms == null || texts == null || starts == null) {
			return;
		}
		for (int i = 0; i < froms.length; ++i) {
			TunedPlace place = files.numberAt(froms[i], texts.get(i));
			if (place != null) {
				tuning.restore(place, texts.get(i), starts.get(i));
			}
		}
		tuningBar.retarget(tuning.tuned(), false);
	}

	@Override
	public boolean toFileBefore() {
		ProjectPath before = before();
		if (before != null) {
			files.switchTo(before);
		}
		return before != null;
	}

	@Override
	public String fileBefore() {
		ProjectPath before = before();
		return before != null ? before.getFileName() : null;
	}

	@Nullable
	private ProjectPath before() {
		ProjectFile file = files.file();
		return file != null && file == open
				? file.getProject().before(file.getPath())
				: null;
	}

	@Override
	public void onResume() {
		shaderListManager.loadShadersAsync();
		shaderManager.setResumed(true);
		guard.setDraws(true);
		String untold = model.takeUntold();
		if (untold != null) {
			Message.show(activity, untold);
		}
		showWaits();
		wallpaperScreens.onResume();
		clockGoesOn();
	}

	@Override
	public void onPause() {
		handler.removeCallbacks(clock);
		describing.pause();
		shaderManager.setResumed(false);
		pausedTuning = files.isTuning();
		guard.setDraws(false);
		frame.leave(activity.isChangingConfigurations());
	}

	@Override
	public void onDestroy() {
		// One still being read, as after a quick second turn, goes on too.
		LookSheet.Shown coming = links.coming();
		model.setLooked(coming != null || look == null
				? coming : look.shown());
		closeLook();
		Bundle left = new Bundle();
		onSaveInstanceState(left);
		model.setLeft(left);
		holds.end();
		destroyed = true;
		share.close();
		describing.close();
		if (libraryPicking != null) {
			libraryPicking.sheet.close();
			movingToLibrary.sheet.close();
		}
		if (updateDialogs != null) {
			updateDialogs.close();
		}
		if (importQuestion != null) {
			// The screen made again asks; no window is left behind.
			importQuestion.setOnDismissListener(null);
			importQuestion.dismiss();
		}
		shaderViewManager.setDrawingListener(null);
		newest.shutdownNow();
		// The editor lays out its row until its view is gone, and a report
		// posted before may still reach it: links without a file must not be
		// asked for one.
		editorFragment.setFileLinks(null);
		links.destroy();
		handler.removeCallbacksAndMessages(null);
		boolean owed = made != null && files.reads(made);
		files.destroy();
		if (libraryStart != null) {
			libraryStart.destroy();
		}
		libraryAdd.destroy();
		// A copy told of and not shown yet, with nothing asked for since:
		// the next screen shows it.
		if (owed) {
			libraryAdd.added(made);
		}
		undo.destroy();
		keptStates.destroy();
		looks.destroy();
		passes.destroy();
		shaderManager.destroy();
		shaderListManager.destroy();
	}

	// If nothing else was opened meanwhile.
	// asked counts the files asked for when the one went: one asked for
	// since, also one still read, is not replaced.
	private void showNewest(@NonNull String key, int asked) {
		Projects projects = holds.projects();
		try {
			newest.execute(() -> {
				List<Library.RootFile> root = projects.library().rootFiles();
				var path = root.isEmpty()
						? null
						: ProjectPath.parse(root.get(0).name());
				handler.post(() -> {
					if (!destroyed && open instanceof NothingOpen &&
							files.asked() == asked && path != null && path.isSuccess()) {
						// As tapped: it runs, and if it cannot be opened that is said, and
						// nothing more follows.
						files.open(key, path.value(), false);
					}
				});
			});
		} catch (RejectedExecutionException e) {
			// Destroyed.
		}
	}

	@Override
	public void onNewIntent(@Nullable Intent intent) {
		if (shareMore(intent)) {
			return;
		}
		if (intent != null && !Intent.ACTION_MAIN.equals(intent.getAction())) {
			// The app's icon asks for nothing else.
			drawer.forgetTap();
			share.closeChoice();
		}
		if (asksFirstSteps(intent)) {
			openFirstSteps();
		} else if (!openZip(intent) && !openLinked(intent)) {
			shaderManager.handleSendText(intent);
		}
	}

	// A ZIP another app shared. The type is all there is to go by here;
	// what the file is, is seen when it is read.
	private boolean openZip(@Nullable Intent intent) {
		Uri uri = intent != null &&
				Intent.ACTION_SEND.equals(intent.getAction()) &&
				ZIP_TYPES.contains(intent.getType())
				? IntentCompat.getParcelableExtra(intent,
						Intent.EXTRA_STREAM, Uri.class)
				: null;
		if (uri == null) {
			return false;
		}
		drawer.openZip(uri);
		// Not once more when the screen is made again.
		intent.setAction(null);
		return true;
	}

	// The button in Android's sheet, tapped once.
	private boolean shareMore(@Nullable Intent intent) {
		if (intent == null || intent.getExtras() == null ||
				!NavigationManager.SHARE_MORE.equals(intent.getAction())) {
			return false;
		}
		intent.setAction(null);
		share.restore(intent.getExtras(), false);
		return true;
	}

	// A page of Community that a link or a shared text is, opened as a
	// tap on that shader opens it, in place of the file shown. Whether
	// the text is one is decided in ShaderLink alone.
	private boolean openLinked(@Nullable Intent intent) {
		String id = intent != null ? ShaderLink.idOf(CommunityHold.HOME,
				Intent.ACTION_VIEW.equals(intent.getAction())
						? intent.getDataString()
						: Intent.ACTION_SEND.equals(intent.getAction()) &&
						intent.getCharSequenceExtra(Intent.EXTRA_TEXT) != null
						? intent.getCharSequenceExtra(Intent.EXTRA_TEXT)
						.toString()
						: null) : null;
		if (id == null) {
			// A web address that is none of the site's is nothing to read
			// as a file either.
			if (intent != null && Intent.ACTION_VIEW.equals(
					intent.getAction()) && intent.getData() != null &&
					"https".equalsIgnoreCase(intent.getData().getScheme())) {
				intent.setAction(null);
			}
			return false;
		} else if (!drawer.openLinked(id, this::nothingCame)) {
			return false;
		}
		// What was taken is not taken again when the screen is made again.
		intent.setAction(null);
		return true;
	}

	// What the start left the screen to, a link or a text of another app,
	// did not come: show what it would have shown without it.
	private void nothingCame() {
		if (!destroyed && open instanceof NothingOpen &&
				libraryStart != null) {
			open = nothing(OpenState.STARTING);
			showOpen();
			libraryStart.showStart();
		}
	}

	@NonNull
	@Override
	public OpenItem open() {
		return open;
	}

	@Override
	public void newShader() {
		// Of the library, or beside the file of another folder that is open.
		if (files.file() == open) {
			drawer.showNew(files.key(), files.file().getPath(),
					files.file().isReadOnly());
		} else {
			drawer.showNewShader();
		}
	}

	@Override
	public void saveCopy() {
		// A shader that was not moved is copied into the library.
		if (open == shaderManager &&
				open.can(OpenItem.Action.SAVE_COPY)) {
			libraryAdd.addCopy(shaderManager.getTitle(),
					editorFragment.getText(),
					shaderManager.getQuality());
			return;
		}
		open.saveCopy();
	}

	@Override
	public void delete() {
		long id = open == shaderManager
				? shaderManager.getSelectedShaderId()
				: 0;
		open.delete();
		forgetNotMoved(id);
	}

	@Override
	public void updateWallpaper() {
		updateFileWallpaper();
	}

	@Nullable
	@Override
	public String wallpaperFrom() {
		// Set as wallpaper takes what runs: when that is not the open file,
		// the entry says which file it is.
		if (open instanceof ProjectFile file) {
			ProjectPath running = file.getProject().running();
			if (running != null && !running.equals(file.getPath())) {
				return file.called(running);
			}
		}
		return null;
	}

	@Override
	public boolean isWallpaper() {
		ProjectPath running = runningOfLibrary();
		return running != null ? running.equals(shown().home())
				: open.isWallpaper();
	}

	@NonNull
	ShaderStates keptStates() {
		return keptStates;
	}

	@Override
	public void showExamples() {
		drawer.showExamples();
	}

	@Override
	public void run() {
		changedSinceRun = false;
		showWaits();
		// Run ends tuning, keeping the value: what runs is the text.
		files.endTuning(true);
		if (open instanceof ProjectFile) {
			runFile();
		} else if (!open.hasText()) {
			sayNothingIsOpen();
		} else {
			host.runText(open, shaderManager.previewShaderLauncher);
		}
	}

	// The file is set before the editor shows it, and gone before a
	// database shader shows, unlike open.
	@Override
	public boolean canTune() {
		return files.file() != null;
	}

	@Override
	public void tune() {
		if (!(open instanceof ProjectFile file) || files.isTuning()) {
			return;
		}
		closeAdjust();
		TunedPlace place = files.numberAtCaret();
		if (place != null) {
			tune(place);
		}
	}

	// False where it cannot start.
	private boolean tune(@NonNull TunedPlace place) {
		if (!(open instanceof ProjectFile file) || files.isTuning()) {
			return false;
		}
		TuningSession session = files.tune(place, tunedListener());
		if (session == null) {
			return false;
		}
		tuning = session;
		frame.setTuning(true);
		// The bar takes the sheet's place: a pass it shows stays shown, so the
		// number is tuned in what is seen.
		passes.close();
		codeBeforeTuning = editorFragment.isCodeVisible();
		keyboardBeforeTuning = SoftKeyboard.isOpen(tuningBar);
		tuningBar.open(place, files.key() + "/" + file.getPath(), session,
				new TuningBar.Host() {
			@Override
			public void changed() {
				// A change shows the picture whole again.
				showTuningCode(false);
			}

			@Override
			public void end(boolean keep) {
				files.endTuning(keep);
			}

			@Override
			public boolean closeOver() {
				boolean shown = tuningCode != null;
				showTuningCode(false);
				return shown;
			}

			@Override
			public void retargeted(@NonNull TuningSession.Tuned tuned) {
				caretOnTuned(tuned);
			}

			@Override
			public void canControl(boolean colour,
					@NonNull Consumer<Boolean> then) {
				TuningSession.Tuned tuned =
						tuning != null ? tuning.tuned() : null;
				if (tuned != null) {
					// Its last digit, as controlFromTune has it.
					files.toControl(tuning.text(), tuning.spot().from() +
									tuned.text().length() - 1, colour,
							tuned.startValue(), null,
							made -> then.accept(made != null));
				}
			}

			@Override
			public void control(boolean colour) {
				controlFromTune(colour);
			}
		});
		backTunes.setEnabled(true);
		extraKeysManager.setCovered(true);
		setTuningCode(null);
		// The code and the keyboard step aside; the picture shows without the
		// limit code puts on it. The code fades out with the limit, 150 ms,
		// unless animations are removed.
		if (codeBeforeTuning) {
			frame.toggleCodeVisibility();
		}
		return true;
	}

	// Key is the control's, which may have stood there; code whether the
	// text showed before, state the document's once it was made, text what it
	// was made from, at offset.
	private record MadeControl(@NonNull Control.Key key, boolean isNew,
			boolean code, int state, int offset, boolean colour,
			@NonNull BigDecimal start, @Nullable double[] value) {
	}

	// The slider goes on in Adjust, where the picture follows at once: GLSL
	// takes a constant's number only in a build.
	private void controlFromTune(boolean colour) {
		TuningSession session = tuning;
		TuningSession.Tuned tuned = session != null ? session.tuned() : null;
		if (tuned == null) {
			return;
		}
		boolean code = codeBeforeTuning;
		codeBeforeTuning = false;
		files.endTuning(true);
		TuningSession.Spot spot = session.spot();
		// Its last digit, or right behind that the end of its parentheses.
		makeControl(spot.from() + spot.text().length() - 1, colour,
				tuned.startValue(), null, code, null);
	}

	private void makeControl(int offset, boolean colour,
			@NonNull BigDecimal start, @Nullable String name, boolean code,
			@Nullable double[] value) {
		ProjectFile file = files.file();
		if (file == null) {
			showCodeAgain(code);
			return;
		}
		Document document = file.getProject().document(file.getPath());
		Text text = document.text();
		files.toControl(text, offset, colour, start, name, change -> {
			// Its places are those of the text it was made for.
			if (change == null || document.text() != text) {
				showCodeAgain(code);
				return;
			}
			var key = new Control.Key(file.getPath(), change.constant());
			boolean isNew = !change.edits().isEmpty();
			if (isNew) {
				adjusting.forget(key);
			}
			// Also for one that is a control already: it may be typed just now.
			files.makeControl(change, state -> {
				// The build that has it may be another run's, or come after
				// more was typed.
				if (files.file() == file && document.state() == state) {
					showMade(new MadeControl(key, isNew, code, state, offset,
							colour, start, value));
				}
			});
		});
	}

	// Its slider, where what runs has it, else the text: with what is wrong,
	// or of a file nothing reads.
	private void showMade(@NonNull MadeControl now) {
		Control control = null;
		for (Control one : adjusting.controls()) {
			control = one.key().equals(now.key()) ? one : control;
		}
		if (control == null) {
			showCodeAgain(now.code());
			return;
		}
		openAdjust();
		codeBeforeAdjusting = now.code();
		if (now.value() != null) {
			adjusting.move(control, now.value());
			adjusting.rest();
			controlPanel.showValues();
		}
		controlPanel.reveal(now.key());
		if (now.isNew()) {
			String name = control.name();
			// Sideways the message stands beside the panel, which has its
			// width only now.
			OneShotPreDrawListener.add(controlPanel, () -> Message.hold(
					Message.make(activity, activity.getString(
							R.string.tuning_control_made, name),
							Snackbar.LENGTH_LONG)
							.setAction(R.string.nav_rename,
									v -> nameControl(now, name))));
		}
	}

	private void showCodeAgain(boolean code) {
		if (code && !editorFragment.isCodeVisible()) {
			frame.toggleCodeVisibility();
		}
	}

	// It is made once more with the name typed, in the same step of Undo,
	// unless the text changed since.
	private void nameControl(@NonNull MadeControl was, @NonNull String name) {
		RenameDialog.show(activity, R.string.tuning_control_name,
				R.string.nav_rename, name, null, null, null, typed -> {
			ProjectFile file = files.file();
			Document document = file != null &&
					file.getPath().equals(was.key().file())
					? file.getProject().document(file.getPath()) : null;
			if (typed.trim().isEmpty() || typed.trim().equals(name) ||
					document == null || document.state() != was.state()) {
				return;
			}
			double[] value = null;
			for (Control one : adjusting.controls()) {
				if (one.key().equals(was.key()) && adjusting.isChanged(one)) {
					value = adjusting.value(one);
				}
			}
			boolean code = codeBeforeAdjusting ||
					editorFragment.isCodeVisible();
			codeBeforeAdjusting = false;
			closeAdjust();
			editorFragment.withoutRun(document::undo);
			makeControl(was.offset(), was.colour(), was.start(), typed, code,
					value);
		});
	}

	@NonNull
	private TuningSession.Listener tunedListener() {
		return new TuningSession.Listener() {
			@Override
			public void onSettle() {
				tuningBar.settle();
			}

			@Override
			public void onNote(@NonNull TuningSession.Note note) {
				tuningBar.setNote(note);
			}

			@Override
			public void onBuilding(boolean building) {
				tuningBar.setBuilding(building);
			}

			@Override
			public void onTuned(@NonNull TuningSession.Tuned tuned) {
				tuningBar.retarget(tuned, true);
			}

			@Override
			public void onFailed(@NonNull List<ProjectDiagnostic> errors) {
				files.tuningEnded(tuning, errors);
			}
		};
	}

	// Its line in view. Its place can be the one it was first tuned at:
	// kept in the text.
	private void caretOnTuned(@Nullable TuningSession.Tuned tuned) {
		CodeView code = tuningCode;
		Document document = code != null ? code.getDocument() : null;
		if (tuned != null && document != null) {
			int at = Math.min(tuned.place().start, document.text().length());
			document.select(at, at);
			code.bringCaretIntoView();
		}
	}

	// The code over the picture while tuning goes on, or gone again.
	private void showTuningCode(boolean show) {
		TuningSession session = tuning;
		CodeView code = show ? editorFragment.findableCode() : tuningCode;
		if (session == null || code == null || show && tuningCode != null) {
			return;
		}
		// What was typed is taken first, as before a move, also when it hides:
		// a value taken shows the picture, which hid it already.
		tuningBar.settle();
		if (show == (tuningCode != null)) {
			return;
		}
		// Heard before it shows, so that it never takes the focus.
		setTuningCode(show ? code : null);
		frame.toggleCodeVisibility();
		caretOnTuned(session.tuned());
		if (show) {
			// A screen reader hears the tuned number's line.
			code.jumped();
		}
	}

	// A tap tunes the number there, or ends tuning keeping every value, and
	// places the caret; the bar is kept clear of the caret's line as the
	// keyboard is.
	private void setTuningCode(@Nullable CodeView code) {
		if (tuningCode != null) {
			tuningCode.setOnTap(null);
			tuningCode.setCover(0);
		}
		tuningCode = code;
		if (code != null) {
			code.setOnTap(this::tapTuningCode);
			code.setCover(tuningBar.getHeight());
		}
	}

	private boolean tapTuningCode(int offset) {
		TuningSession.Tuned tuned = tuning != null ? tuning.move(offset) : null;
		if (tuned != null) {
			tuningBar.retarget(tuned, true);
			return true;
		}
		files.endTuning(true);
		// Unless a typed value taken first brought the picture back.
		return !editorFragment.isCodeVisible();
	}

	@Override
	public boolean isTuning() {
		return files.isTuning();
	}

	@Override
	public void onTextModified() {
		firstPicture = false;
		typed = true;
		changedSinceRun = true;
		showWaits();
		if (!ShaderEditorApp.preferences.doesRunOnChange()) {
			files.buildDropped();
		}
		// Changed by something else than the session.
		if (files.isTuning()) {
			files.endTuning(true);
		}
	}

	// What showed before comes back.
	private void tuningEnded(@NonNull List<ProjectDiagnostic> errors) {
		backTunes.setEnabled(false);
		extraKeysManager.setCovered(false);
		tuning = null;
		frame.setTuning(false);
		setTuningCode(null);
		tuningBar.close();
		if (codeBeforeTuning && !editorFragment.isCodeVisible()) {
			frame.toggleCodeVisibility();
			if (keyboardBeforeTuning) {
				editorFragment.showKeyboard();
			}
			// A screen reader's focus was on the bar: it lands on the tuned
			// number's line.
			CodeView code = editorFragment.findableCode();
			if (code != null) {
				code.jumped();
			}
		}
		codeBeforeTuning = false;
		keyboardBeforeTuning = false;
		if (!errors.isEmpty()) {
			Message.show(activity, activity.getString(R.string.tuning_failed,
					SaidWords.of(activity, errors.get(0))));
		}
	}

	@Override
	public void onTouch(@NonNull MotionEvent event) {
		firstPicture = false;
	}

	@Override
	public void toggleCode() {
		// Tuning goes on under the code.
		if (files.isTuning()) {
			showTuningCode(tuningCode == null);
			return;
		}
		// Behind the sheet is what was there before, the text or the page.
		if (passes.isOpen()) {
			passes.close();
		} else {
			frame.toggleCodeVisibility();
		}
	}

	// The file is null for the one shown. Its line is in the code, so that
	// shows, also when a page or the panel of controls hid it.
	private void goToError(@Nullable ProjectPath file, int line) {
		showCode();
		if (file != null) {
			files.openAt(file, line, EditorFragment.AT_ERROR);
		} else {
			editorFragment.navigateTo(line, EditorFragment.AT_ERROR);
		}
	}

	// Tuning ends as Done ends it.
	@Override
	public void showCode() {
		if (tuningBar.isOpen()) {
			tuningBar.done();
		}
		passes.close();
		if (!editorFragment.isCodeVisible()) {
			frame.toggleCodeVisibility();
		}
	}

	/** What folds the file in the editor, or null without functions. */
	@Nullable
	Act folds() {
		CodeView code = editorFragment.findableCode();
		int all = code != null ? code.foldsAll() : 0;
		return all == 0 ? null : new Act(activity.getString(all),
				R.drawable.ic_fold, () -> {
			showCode();
			editorFragment.whenFindable(CodeView::toggleFolds);
		});
	}

	private void showConflict() {
		frame.fullScreen().end();
		frame.closeTop();
		closeAdjust();
		showCode();
	}

	@Override
	public void addUniform() {
		if (open.hasText()) {
			boolean file = open == files.file();
			navigationManager.goToAddUniform(
					shaderManager.addUniformLauncher,
					file ? files.key() : null,
					file ? files.file().getPath() : null, null, null,
					file && !files.file().isReadOnly());
		}
	}

	// The textures of the app that statement reads are copied into the
	// folder the page was opened from, off the main thread, before any
	// text is placed; what fails says why and places nothing.
	private void bring(@NonNull String key, @NonNull String file,
			@NonNull String statement, @NonNull Consumer<String> done) {
		ProjectPath edited = HalfUpdate.place(ProjectPath.of(file));
		if (InsertTexture.readsAWord(statement)) {
			done.accept(statement);
			return;
		}
		AppTextures.Brought[] brought = {null};
		boolean library = holds.projects().isLibrary(key);
		holds.projects().change(key, store -> {
			brought[0] = AppTextures.bring(dataSource.texture, statement,
					UniformTable.builtins().names(), store, edited,
					library ? holds.projects().library().note() : null);
			return brought[0].problem() == null
					? new ProjectStore.Done(null)
					: new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
					brought[0].problem());
		}, change -> {
			// A screen that went places and says nothing: the next one is
			// asked, which tries again.
			if (activity.isDestroyed()) {
				done.accept(statement);
				return;
			}
			if (change instanceof ProjectStore.Refused refused) {
				Message.show(activity, activity.getString(
						R.string.nav_cannot_create, brought[0].name(),
						SaidWords.of(activity, refused.said())));
				return;
			}
			// The drawer lists the copy, and the folder made for it.
			if (!statement.equals(brought[0].text())) {
				drawer.reread(key);
			}
			done.accept(brought[0].text());
		});
	}

	// New sound: for the shader that runs, whichever file the page was
	// opened from.
	private void addSound() {
		ProjectFile file = files.file();
		ProjectPath running = file != null
				? file.getProject().running()
				: null;
		if (running != null) {
			addAtFile(running.toString(), () -> addSound(running));
		}
	}

	// running is shown. Its sound is opened, made first where it has none
	// or its file is not there. The line goes in once the file is written,
	// so that a refusal changes nothing; undone, the file stays.
	private void addSound(@NonNull ProjectPath running) {
		ProjectFile shown = files.file();
		String key = files.key();
		HostDirective line = NewSound.in(
				String.valueOf(editorFragment.getText()), running);
		if (line != null && line.paths().isEmpty()) {
			// To the broken line: a second one would be one too many.
			files.openAt(running, line.diagnostics().get(0).line(), 0);
			return;
		}
		ProjectPath named = line != null ? line.paths().get(0) : null;
		if (named == null && shown.isReadOnly()) {
			tellReadOnly(shown, R.string.file_read_only_add);
			return;
		}
		ProjectPath[] sound = {named};
		ProjectPath folder = ShaderInputs.folder(running);
		String called = shown.called(running);
		holds.projects().change(key, store -> {
			if (named == null) {
				if (!(store.list(folder) instanceof
						ProjectStore.Entries listed)) {
					return new ProjectStore.Refused(
							ProjectStore.Refusal.FAILED,
							activity.getString(R.string.nav_cannot_open_file));
				}
				List<String> names = new ArrayList<>();
				for (ProjectStore.Entry entry : listed.entries()) {
					names.add(entry.name());
				}
				String name = NewSound.name(new Naming(names), called);
				sound[0] = ProjectPath.of(folder != null
						? folder + "/" + name : name);
			} else if (store.read(named) instanceof ProjectStore.Content) {
				return new ProjectStore.Done(null);
			}
			return store.write(sound[0],
					NewText.SOUND.getBytes(StandardCharsets.UTF_8), null);
		}, change -> {
			Runnable add = () -> editorFragment.addUniform(
					NewSound.line(sound[0].getFileName()));
			// The screen made again takes the line, as it takes a texture's.
			Runnable handOver = () -> model.unplaced().setValue(new Intent()
					.putExtra(AddUniformActivity.FILE, running.toString())
					.putExtra(AddUniformActivity.STATEMENT,
							NewSound.line(sound[0].getFileName())));
			if (change instanceof ProjectStore.Refused refused) {
				if (!activity.isDestroyed()) {
					Message.show(activity, activity.getString(
							R.string.nav_cannot_create, sound[0] != null
									? sound[0].getFileName() : called,
							SaidWords.of(activity, refused.said())));
				}
			} else if (activity.isDestroyed()) {
				if (named == null) {
					handOver.run();
				}
			} else {
				shown.getProject().refresh(read -> {
					if (activity.isDestroyed()) {
						if (named == null) {
							handOver.run();
						}
					} else if (files.file() == shown) {
						if (named == null) {
							add.run();
							files.run();
						}
						drawer.reread(key);
						files.openAt(sound[0], 0, -1);
					} else if (named == null && key.equals(files.key())) {
						// Left meanwhile: back to the shader for its line.
						addAtFile(running.toString(), add);
					}
				});
			}
		});
	}

	// The song name is beside shader now, "" where that folder cannot be
	// written.
	private void addSong(@NonNull String shader, @NonNull String name) {
		addAtFile(shader, () -> {
			ProjectFile shown = files.file();
			ProjectPath running = shown.getPath();
			if (name.isEmpty()) {
				tellReadOnly(shown, R.string.file_read_only_add);
				return;
			}
			String key = files.key();
			// Its folder is read again, for the build to find the file.
			shown.getProject().refresh(read -> {
				if (activity.isDestroyed()) {
					model.unplaced().setValue(new Intent()
							.putExtra(AddUniformActivity.SONG, name)
							.putExtra(AddUniformActivity.SONG_OF, shader));
				} else if (files.file() == shown) {
					nameSong(running, name);
				} else if (key.equals(files.key())) {
					addAtFile(shader, () -> nameSong(running, name));
				}
			});
		});
	}

	// running is shown.
	private void nameSong(@NonNull ProjectPath running,
			@NonNull String name) {
		OpenProject.Build build = files.build();
		RenderPlan plan = build != null && build.preparation() != null
				? build.preparation().plan() : null;
		editorFragment.edit(NewSound.name(
				String.valueOf(editorFragment.getText()), running, name));
		files.run();
		drawer.reread(files.key());
		if (plan != null && NewSound.hearsOnlyTheMicrophone(plan)) {
			Message.show(activity, activity.getString(R.string.song_unheard,
					files.file().called(running), NewSound.title(name)));
		}
	}

	// Its line goes, the file stays.
	private void removeSong(@NonNull String name) {
		ProjectFile shown = files.file();
		ProjectPath running = shown.getProject().running();
		if (shown.isReadOnly()) {
			tellReadOnly(shown);
			return;
		}
		addAtFile(running.toString(), () -> {
			String before = String.valueOf(editorFragment.getText());
			NewSound.Edit edit = NewSound.remove(before, running);
			if (edit == null) {
				return;
			}
			editorFragment.edit(edit);
			files.run();
			String after = editorFragment.getText();
			String line = before.substring(edit.start(), edit.end());
			String key = files.key();
			Runnable back = () -> {
				String now = editorFragment.getText();
				if (after.equals(now)) {
					editorFragment.edit(new NewSound.Edit(edit.start(),
							edit.start(), line));
				} else if (NewSound.in(now, running) == null) {
					// Typed since, that stays.
					editorFragment.addUniform(line.trim());
				}
				files.run();
			};
			// Its shader comes back first, from another file or folder too.
			Message.hold(Message.make(activity, activity.getString(
					R.string.song_removed, name), Snackbar.LENGTH_LONG)
					.setAction(R.string.undo, v -> {
						added = new AddedInput(key, running, back);
						placeAdded();
					}));
		});
	}

	private final class SongHost implements SongRow.Host {
		@Nullable
		@Override
		public SongPlace song() {
			return shaderViewManager.song();
		}

		@NonNull
		@Override
		public String shader() {
			return adjustName;
		}

		@Override
		public void playFrom(double micros) {
			frame.playSongFrom(micros);
		}

		@Override
		public void another() {
			ProjectFile file = files.file();
			if (file == null || file.getProject().running() == null) {
				return;
			} else if (file.isReadOnly()) {
				tellReadOnly(file);
			} else {
				choosingSong.choose(files.key(),
						file.getProject().running());
			}
		}

		@Override
		public void remove() {
			SongPlace song = song();
			if (song != null && files.file() != null &&
					files.file().getProject().running() != null) {
				removeSong(song.file().getFileName());
			}
		}
	}

	// Its action is the way out of a folder that cannot be written.
	private void tellReadOnly(@NonNull ProjectFile file) {
		tellReadOnly(file, R.string.file_read_only);
	}

	private void tellReadOnly(@NonNull ProjectFile file, @StringRes int said) {
		// The shader, as the bar calls it, not the folder it is opened from,
		// which is Explore for an example.
		ProjectPath running = file.getProject().running();
		Snackbar bar = Message.make(activity, activity.getString(said,
						file.called(running != null ? running
								: file.getPath())),
				Snackbar.LENGTH_LONG)
				.setAction(R.string.duplicate_shader, v -> file.saveCopy());
		// It comes while typing, and stays clear of the line typed in.
		CodeView code = editorFragment.findableCode();
		if (code != null) {
			Message.keepClear(bar, code, bottom -> {
				// The tuning bar's cover is its own.
				if (tuningCode == null) {
					code.setCover(bottom);
				}
			});
		}
		Message.hold(bar);
	}

	// What the page wrote goes into the file it was opened for, once shown.
	// The screen, as Add to shader needs it.
	private final class LibraryHost implements AddingLibrary.Host {
		@Override
		public void change(@NonNull String key,
				@NonNull Projects.Change change,
				@NonNull FileTexts.Callback<ProjectStore.Change> done) {
			holds.projects().change(key, change, done);
		}

		@Override
		public void hold(@NonNull OpenProject project) {
			holds.hold(project);
		}

		@Override
		public void release(@NonNull OpenProject project) {
			holds.release(project);
		}

		@Override
		public boolean shows(@NonNull OpenProject project,
				@NonNull ProjectPath path) {
			ProjectFile file = files.file();
			return file != null && file.getProject() == project &&
					file.getPath().equals(path);
		}

		@Override
		public void caret(int line, int column) {
			editorFragment.navigateTo(line, column);
			editorFragment.showKeyboard();
		}

		@Override
		public void unsaved(@NonNull String key,
				@NonNull FileTexts.Callback<Set<ProjectPath>> done) {
			holds.look(key, opened -> {
				OpenProject project = opened.project();
				done.done(project != null ? project.unsaved() : Set.of());
				if (project != null) {
					holds.release(project);
				}
			});
		}

		@Override
		public void changed(@NonNull String key) {
			if (key.equals(files.key())) {
				files.run();
				drawer.lookAgain();
			}
			drawer.reread(key);
		}

		@Override
		public void tell(int message, @Nullable Runnable undo,
				@NonNull Object... args) {
			Object[] words = Arrays.copyOf(args, args.length,
					Object[].class);
			for (int i = 0; i < words.length; ++i) {
				if (words[i] instanceof Said said) {
					words[i] = SaidWords.of(activity, said);
				}
			}
			String text = activity.getString(message, words);
			if (undo == null) {
				Message.show(activity, text);
			} else {
				Message.hold(Message.make(activity, text,
						Snackbar.LENGTH_LONG).setAction(R.string.undo,
						v -> undo.run()));
			}
		}
	}

	private void addAtFile(@Nullable String file, @NonNull Runnable add) {
		if (file == null) {
			add.run();
			return;
		}
		added = new AddedInput(null, ProjectPath.parse(file).value(), add);
		placeAdded();
	}

	private void placeAdded() {
		AddedInput now = added;
		ProjectFile shown = files.file();
		switch (now == null ? AddedInput.Step.HOLD
				: now.at(files.key(),
						shown != null ? shown.getPath() : null)) {
			case ADD -> {
				added = null;
				now.add.run();
			}
			case OPEN -> {
				if (now.key == null) {
					files.openAt(now.path, 0, -1);
				} else {
					files.open(now.key, now.path, false);
				}
			}
			case DROP -> added = null;
			default -> {
			}
		}
	}

	@Override
	public void onEditPaused(@NonNull CharSequence text) {
		// An edit made before the bar opened: the session's builds have it, and
		// so has the one at its end.
		if (files.isTuning()) {
			return;
		}
		if (ShaderEditorApp.preferences.doesRunOnChange() &&
				open instanceof ProjectFile) {
			files.runEdit();
		} else if (ShaderEditorApp.preferences.doesRunOnChange() &&
				open.hasText()) {
			shaderViewManager.setShader(text.toString(), open.getQuality());
		}
	}

	@Override
	public void onQualityChanged(float quality) {
		open.setQuality(quality);
		if (open instanceof ProjectFile file) {
			looks.keepQuality(files.key(),
					file.getProject().running(), quality);
		}
	}

	@Override
	public void onShaderLoading(@Nullable String source) {
		shaderManager.markShaderLoading(source);
		if (source != null) {
			// A shader of the database takes the file's place.
			guard.none();
			shaderViewListener.onOtherShader();
		}
	}

	@Override
	public void onRestarted(boolean undoable) {
		undo.restarted(undoable);
	}

	@Override
	public void onRestartHeld() {
		undo.held();
	}

	@Override
	public void onFrame() {
		guard.ran();
		if (firstPicture && open instanceof ProjectFile) {
			firstPicture = false;
			if (frame.canFullScreen() && !editorFragment.hasPage() &&
					!files.isTuning()) {
				movedAfterFullScreen = true;
				frame.fullScreen().startFirst(() -> {
					movedAfterFullScreen = false;
					if (movedMessage != null) {
						showMoved();
					}
				});
			}
		}
		frame.drawn();
		frame.fullScreen().onDrawn();
		keptStates.drawn();
		sayWallpaperBehind();
		// The picture is there: now what the engine does not tell.
		files.readWarnings(shaderViewListener::onLateWarnings);
	}

	@Override
	public void onReported() {
		readLateWarnings();
	}

	// Again, where no picture follows that would ask.
	private void readLateWarnings() {
		if (shaderViewManager.hasShaderSettled()) {
			files.readWarnings(shaderViewListener::onLateWarnings);
		}
	}

	@Override
	public void onFailed() {
		guard.none();
		// Its code shows, with the error.
		firstPicture = false;
		frame.fullScreen().onFailed();
	}

	@Override
	public boolean isAbout(@NonNull ProjectDiagnostic diagnostic) {
		if (!(open instanceof ProjectFile file)) {
			return true;
		}
		OpenProject project = file.getProject();
		return !project.runsAsText() &&
				diagnostic.isAbout(file.getPath(), project.running(),
				project::reads);
	}

	@Override
	public boolean awaitsLateWarnings() {
		return open instanceof ProjectFile;
	}

	@NonNull
	@Override
	public List<ProjectDiagnostic> placed(
			@NonNull List<ProjectDiagnostic> infoLog) {
		return open instanceof ProjectFile && files.build() != null
				? files.build().placed(infoLog)
				: infoLog;
	}

	@Override
	public void showErrors(@NonNull List<ProjectDiagnostic> infoLog) {
		passes.setProblems(infoLog);
		if (open instanceof ProjectFile file) {
			files.onDiagnostics(infoLog);
			links.built();
			editorFragment.setErrors(infoLog, file.getPath());
		} else {
			editorFragment.setErrors(infoLog);
		}
	}

	@Override
	public void forgetErrors() {
		passes.setProblems(List.of());
		if (open instanceof ProjectFile) {
			files.onDiagnostics(List.of());
		}
		editorFragment.clearError();
	}

	// What runs may be said to be text, or a shader again: the errors of
	// its last build go or come back without a new one.
	private void showSaidText() {
		if (!(open instanceof ProjectFile file) ||
				file.getProject().runsAsText() == saidText) {
			return;
		}
		saidText = !saidText;
		List<ProjectDiagnostic> now = file.getProject().diagnostics();
		editorFragment.keepErrors(now, file.getPath(), false);
		frame.setProblems(now);
		frame.fullScreen().setErrors(ProjectDiagnostic.errorCount(now));
		passes.setProblems(now);
	}

	// The run's answer is made before the sheet is.
	private void runs(@NonNull Object picture) {
		passes.runs(picture);
	}

	// ▶ goes wherever it stands.
	private void showNothing() {
		// What was to run draws nothing then, nor tells that it failed.
		guard.none();
		shaderViewManager.showNothing();
		setDrawing(false);
		// A screen that waits for its file says nothing of how the screen
		// is held: after a turn, letting go would turn it back.
		if (!waits()) {
			shaderViewListener.onOrientation(null);
		}
	}

	private void setDrawing(boolean drawing) {
		if (this.drawing != drawing) {
			this.drawing = drawing;
			showRunning();
		}
	}

	// ▶ only on a file whose picture is being drawn, not on one chosen to
	// run that does not draw, such as one whose build failed or one held
	// back after a crash.
	private void showRunning() {
		ProjectFile file = files.file();
		if (file != null) {
			file.setDrawing(drawing);
		}
		showOpenTitle();
		if (file != null && file == open) {
			OpenProject project = file.getProject();
			List<ProjectPath> used = new ArrayList<>();
			for (OpenProject.Used use : project.used()) {
				used.add(use.path());
			}
			drawer.setOpenFile(files.key(), file.getPath(),
					drawing ? project.running() : null, used,
					project.inPicture(file.getPath()),
					project.madeAs(), project.version());
		}
		host.projectChanged();
	}

	// Then show the file the library showed last.
	private void startLibrary(boolean show) {
		libraryStart = new LibraryStart(activity, holds,
				new LibraryStart.Listener() {
					@Override
					public void onMoving() {
						if (waits()) {
							open = nothing(OpenState.MOVING);
							showOpenTitle();
						}
					}

					@Override
					public void onLibrary(@NonNull String key) {
						drawer.setLibrary(key);
						looks.onLibrary();
						files.onLibrary();
						// The second line says the folder alone for a file of it.
						showOpenTitle();
						// Only then: a run starts the shader anew, which a turn must not.
						if (looks.missed(key, files.key())) {
							files.runAnew();
						}
					}

					@Override
					public void onShow(@NonNull String key,
							@NonNull ProjectPath path, boolean single,
							boolean chosen) {
						drawer.setFirst(false);
						if (chosen) {
							files.show(key, path, single);
						} else {
							files.open(key, path, single);
						}
					}

					@Override
					public void onFirst() {
						firstPicture = true;
					}

					@Override
					public void onEmpty(@NonNull String key) {
						drawer.setFirst(true);
						settle();
					}

					// Said, and then there is a screen to act on: the drawer, the
					// examples, the settings.
					@Override
					public void onFailed(@NonNull String message) {
						Message.show(activity, message);
						drawer.setLibraryFailed(message);
						settle();
					}

					@Override
					public void onMoved(@NonNull String message,
							boolean guide) {
						movedMessage = message;
						movedGuide = guide;
						showMoved();
					}

					@Override
					public void onNotMoved(
							@NonNull List<LibraryMove.Failed> failed) {
						notMoved = failed;
						drawer.setNotMoved(failed);
					}
				});
		moves = ShaderEditorApp.preferences.movesDatabase();
		libraryStart.start(dataSource, show, moves);
	}

	// ShaderToy JSON was put into a shader of the library. Its passes do
	// not fit one file, so it is not converted in place as one tab's code
	// is: asked, it becomes a folder. The text put in is the user's and
	// stays.
	private void askToImport(@NonNull String json) {
		importQuestion = new MaterialAlertDialogBuilder(activity)
				.setTitle(R.string.shadertoy_import_title)
				.setMessage(R.string.shadertoy_import_message)
				.setPositiveButton(R.string.shadertoy_import,
						(d, w) -> libraryAdd.importShaderToy(json))
				.setNegativeButton(android.R.string.cancel, null)
				.setOnDismissListener(d -> importQuestion = null)
				.show();
	}

	private void showMoved() {
		if (!movedGuide) {
			Message.show(activity, movedMessage);
		} else if (!Message.isHeld()) {
			movedBar = Message.make(activity, movedMessage, Snackbar.LENGTH_LONG)
					.setAction(R.string.first_steps, v -> openFirstSteps());
			movedBar.addCallback(new Snackbar.Callback() {
				@Override
				public void onDismissed(Snackbar bar, int event) {
					// Seen or used: a screen made again does not offer it.
					if (bar == movedBar && (event == DISMISS_EVENT_ACTION ||
							!movedAfterFullScreen)) {
						movedMessage = null;
					}
				}
			});
			Message.hold(movedBar);
		}
	}

	// Written anew where it is gone, and never over what is there.
	private void openFirstSteps() {
		Context app = activity.getApplicationContext();
		holds.projects().onLibrary(
				library -> FirstSteps.write(app, library),
				reason -> new Library.Created(null, reason),
				written -> holds.projects().openLibrary(opened -> {
					if (destroyed) {
						return;
					} else if (written.path() == null ||
							opened.id() == null) {
						Message.show(activity, activity.getString(
								R.string.library_not_added,
								SaidWords.of(activity, written.problem() != null
										? written.problem()
										: opened.problem())));
					} else {
						openFile(opened.id(), written.path(), false);
					}
				}));
	}

	private static boolean asksFirstSteps(@Nullable Intent intent) {
		if (intent == null || !FirstSteps.ACTION.equals(intent.getAction())) {
			return false;
		}
		// Not once more when the screen is made again.
		intent.setAction(null);
		return true;
	}

	// As a tap on its row does.
	private void openFile(@NonNull String key, @NonNull ProjectPath path,
			boolean single) {
		openFile(key, path, single, null, null);
	}

	// from: the page of the link it follows; list: the list it is opened
	// from, which is of this file alone.
	private void openFile(@NonNull String key, @NonNull ProjectPath path,
			boolean single, @Nullable Bundle from,
			@Nullable OpenedFrom list) {
		firstPicture = false;
		listAsked = list;
		listAskedFor = key + "/" + path;
		opening = listAskedFor;
		back.cancel();
		eye.follow(from != null ? key + "/" + path : null);
		if (from != null) {
			back.follow(from);
		}
		open.save(false);
		files.open(key, path, single);
	}

	// A file was opened: the way back is kept only by a link or by going
	// back.
	private void opened() {
		back.opened();
		host.canGoBack(!back.isEmpty());
		if (pageState != null) {
			// The page takes it as it is filled.
			editorFragment.restorePage(pageState);
			pageState = null;
		}
	}

	@Override
	public void goBack() {
		Bundle page = back.pop();
		host.canGoBack(!back.isEmpty());
		String key = page != null ? page.getString(PAGE_KEY) : null;
		if (page == null) {
			return;
		} else if (key == null) {
			drawer.readAgain(page);
			return;
		}
		String path = page.getString(PAGE_PATH, "");
		// The page shows again, not the code, where it was read.
		eye.follow(key + "/" + path);
		pageState = BundleCompat.getParcelable(page, PAGE_STATE,
				Parcelable.class);
		open.save(false);
		files.open(key, ProjectPath.parse(path).value(),
				page.getBoolean(PAGE_SINGLE));
	}

	@NonNull
	private NavigationDrawer createDrawer() {
		return new NavigationDrawer(activity, holds, frame.shaders(),
				new NavigationDrawer.Host() {
					@Override
					public void written(@NonNull Runnable then) {
						LibraryScreen.this.written(then);
					}

					@Override
					public void onOpenedRead() {
						frame.openedChanged();
					}

					@Override
					public void onNamesRead() {
						showOpenTitle();
						frame.namesRead();
					}

					@Override
					public void onLand(@NonNull String key, @NonNull ProjectPath path,
							int line, int column, @NonNull String word) {
						files.landAt(key, path, line, column,
								() -> host.find(word));
					}

					@Override
					public boolean onOpenFile(@NonNull String key,
							@NonNull ProjectPath path, boolean single,
							@Nullable Bundle from, @Nullable OpenedFrom list) {
						openFile(key, path, single, from, list);
						return true;
					}

					@Override
					public void onOpenMade(@NonNull String key,
							@NonNull ProjectPath path) {
						writes = key + "/" + path;
						openFile(key, path, false);
					}

					@Override
					public void onShowFile(@NonNull String key,
							@NonNull ProjectPath path) {
						files.show(key, path, false);
					}

					@Override
					public void onDecide() {
						showConflict();
					}

					@Override
					public void onPicture() {
						files.run();
					}

					@Override
					public void onCompareLibrary(@NonNull String key,
							@NonNull String path) {
						ProjectPath folder = ProjectPath.parse(path).value();
						if (LibraryUpdate.manifestOf(folder) == null) {
							drawer.goOnWithZip(key, folder);
						} else {
							compareLibrary(key, folder, false);
						}
					}

					@Override
					public void onOpenShader(long id) {
						open.save(false);
						shaderManager.selectShader(id);
					}

					// As Done does: the bar is not used under it. What the
					// drawer lists, deletes or commits is what was typed.
					@Override
					public void onOpening() {
						files.endTuning(true);
						open.save(false);
					}

					@Override
					public void onClosed() {
						// Not in place of what was just done, or its Undo.
						if (!Message.holdsAnother(null)) {
							files.sayLoading();
						}
					}

					@Nullable
					@Override
					public NavigationDrawer.Closed onCloseOpen() {
						if (!(open instanceof ProjectFile file)) {
							return null;
						}
						String key = file.getProject().id();
						ProjectPath path = file.getPath();
						files.leave();
						showNoFile();
						return new NavigationDrawer.Closed(key, path);
					}

					@Override
					public void onOpenLibrary() {
						libraryStart.openAgain();
					}

					// The text is saved first: what is compared with what
					// arrived is what the files hold.
					@Override
					public void onTakeState(@NonNull Unzip zip,
							@NonNull Runnable done) {
						files.endTuning(true);
						open.save(false);
						keptStates.takeIn(zip, done);
					}

					@Override
					public void onReadOtherwise() {
						// As after an edit, of a file: any other shader
						// takes its text from here.
						if (open instanceof ProjectFile) {
							onEditPaused("");
						}
					}

					@Override
					public boolean isCodeCovered() {
						return frame.isCodeCovered();
					}

					@Override
					public void onShareFolder(@NonNull String key,
							@Nullable ProjectPath folder) {
						share.choose(key, folder);
					}

					@Override
					public void onShare(@NonNull String key,
							@NonNull List<ProjectPath> paths,
							@NonNull String name) {
						share.share(key, paths, name);
					}

					@Override
					public void onSettings() {
						navigationManager.goToPreferences();
					}

					// Of what is seen, as the snackbar's.
					@Override
					public void onCopyElsewhere(@NonNull ProjectPath path) {
						if (open instanceof ProjectFile file) {
							file.copyElsewhere(path);
						}
					}

					@Override
					public void onGoTo() {
						showCode();
						editorFragment.goTo();
					}

					@Override
					public Act folds() {
						return LibraryScreen.this.folds();
					}

					@Override
					public void onSaveCopyOfOpen(int before,
							@Nullable String failed) {
						if (open instanceof ProjectFile file) {
							libraryAdd.alsoSaved(before, failed);
							file.saveCopy();
						}
					}

					@Override
					public void onWallpaper(@NonNull View button,
							@NonNull Projects.Whole whole,
							@NonNull Runnable taken) {
						wallpaperScreens.ask(button, whole.zip() == null
								? whole.key() : null, whole.entry(),
								(on, again) -> {
							taken.run();
							written(() -> looks.setWallpaper(on, whole,
									problem -> wallpaperScreens.isSet(on, again,
											whole.name(), problem)));
						});
					}

					@Override
					public void onWhole(@NonNull OpenItem.Action action,
							@NonNull Projects.Whole whole) {
						switch (action) {
							case SAVE_COPY -> libraryAdd.saveWhole(whole);
							case SHARE -> share.share(whole);
							default -> {
							}
						}
					}

					// For an image's sheet.
					@Nullable
					@Override
					public InsertTexture.Target edited(@NonNull String key) {
						if (!(open instanceof ProjectFile file) ||
								!key.equals(files.key())) {
							return null;
						}
						// Asked at every listing: no copy of the text is made.
						Document document = file.getProject().document(
								file.getPath());
						return InsertTexture.Target.of(file.getProject(),
								file.getPath(), document != null
										? document.text() : Text.EMPTY);
					}

					@Override
					public void insertTexture(@NonNull String statement,
							@NonNull String name) {
						editorFragment.insertTexture(statement, name);
					}

					@Nullable
					@Override
					public String replaceable(@NonNull ProjectPath image) {
						return links.replaceable(image);
					}

					@Override
					public void replace(@NonNull String sampler) {
						links.attachInput(sampler, false);
					}
				});
	}

	private boolean offersAdjust() {
		return adjustPlace && !awaitsAdjust();
	}

	// The picture, its controls and a late build of the shader before go on
	// while one tapped is read and prepared, which may take seconds: beside
	// its name there is no way to them.
	private boolean awaitsAdjust() {
		if (shaderViewManager.opening() != null) {
			return true;
		}
		ProjectFile file = files.file();
		String key = files.key();
		ProjectPath running = file != null ? file.getProject().running()
				: null;
		return key != null && running != null &&
				!adjusting.isOf(new Adjusting.Shader(key, running));
	}

	// The panel of what runs: its build has the controls as uniforms while
	// it is open, and keeps what is chosen beside the shader.
	private void openAdjust() {
		// A tap may come as the shader loses its last control: what stood open
		// then, with nothing in it, nothing could close.
		if (!offersAdjust()) {
			return;
		}
		if (!frame.fullScreen().isActive()) {
			files.endTuning(true);
			passes.close();
			// Over the code it shows the picture, as tuning does. In Full
			// screen all of that is away already, and comes back as it was.
			codeBeforeAdjusting = editorFragment.isCodeVisible();
			if (codeBeforeAdjusting) {
				frame.toggleCodeVisibility();
			}
		}
		adjusting.open();
		showPanel();
		backAdjusts.setEnabled(true);
		tellAdjust(true);
	}

	private void showPanel() {
		if (frame.fullScreen().isActive()) {
			frame.fullScreen().lift(controlPanel);
		}
		controlPanel.open(adjusting, this::closeAdjust);
	}

	@Override
	public boolean closeAdjust() {
		if (!adjusting.isOpen()) {
			return false;
		}
		adjusts = activity.isChangingConfigurations();
		boolean changed = adjusting.close();
		hideAdjust();
		tellAdjust(false);
		// Once ever it says what stays, where a message can be seen.
		if (changed && !adjusts && !frame.fullScreen().isActive() &&
				ShaderEditorApp.preferences.firstKeptControls()) {
			Message.show(activity, activity.getString(R.string.controls_kept,
					adjustName));
		}
		return true;
	}

	// Another shader ends what is tried. The rows stay for the same one: a
	// finger may have one.
	private void triesOf(@NonNull Adjusting.Shader shader) {
		if (tried.of(shader)) {
			controlPanel.showTries();
			shaderViewManager.tryOut(tried.now());
		}
	}

	// Once a minute, while the screen is in front.
	private void clockGoesOn() {
		controlPanel.showHour();
		frame.setTried(tried.said(activity));
		handler.postDelayed(clock, 60000 - System.currentTimeMillis() % 60000);
	}

	private void tellAdjust(boolean open) {
		boolean awaited = awaitsAdjust();
		if (!awaited) {
			adjustPlace = bare || !adjusting.controls().isEmpty();
		}
		frame.setAdjust(adjustPlace, awaited, open,
				adjusting.anyChanged() || tried.isTried());
		frame.setTried(tried.said(activity));
	}

	// A song and what can be tried have a place in the panel, also without a
	// control.
	private void besidesChanged() {
		boolean now = shaderViewManager.song() != null || tried.isOffered();
		if (now != bare) {
			bare = now;
			adjusting.setBare(now);
			if (!now && adjusting.controls().isEmpty()) {
				closeAdjust();
			}
			tellAdjust(adjusting.isOpen());
		}
		if (now && adjustsOf != null) {
			adjusts = false;
			adjustsOf = null;
			openAdjust();
		}
	}

	private void hideAdjust() {
		controlPanel.close();
		backAdjusts.setEnabled(false);
		if (codeBeforeAdjusting && !editorFragment.isCodeVisible()) {
			frame.toggleCodeVisibility();
		}
		codeBeforeAdjusting = false;
	}

	// What runs has these controls now, and these values chosen.
	private void controlsOf(@Nullable ProjectPath shader,
			@NonNull List<Control> controls,
			@NonNull Map<Control.Key, double[]> values) {
		ProjectFile file = files.file();
		String key = files.key();
		boolean runs = file != null && key != null && shader != null;
		if (runs) {
			adjustName = LibraryShare.name(key, shader,
					holds.projects().isLibrary(key) || file.isSingle()
							? null
							: file.getProject().name());
		}
		if (runs) {
			triesOf(new Adjusting.Shader(key, shader));
			controls = guard.offered(key, shader.toString(), controls);
		}
		Adjusting before = adjusting;
		boolean open = before.isOpen();
		adjusting = before.runs(runs ? new Adjusting.Shader(key, shader)
				: null, controls, values);
		if (open && !adjusting.isOpen()) {
			hideAdjust();
		} else if (open && adjusting != before) {
			controlPanel.close();
			showPanel();
		}
		tellAdjust(adjusting.isOpen());
		if (adjusts && runs) {
			var now = new Adjusting.Shader(key, shader);
			if (bare || !controls.isEmpty()) {
				adjusts = false;
				adjustsOf = null;
				openAdjust();
			} else if (adjustsOf != null && !adjustsOf.equals(now)) {
				adjusts = false;
				adjustsOf = null;
			} else {
				adjustsOf = now;
			}
		}
	}

	@NonNull
	@Contract(" -> new")
	private ProjectFileManager.Listener createProjectFileListener() {
		return new ProjectFileManager.Listener() {
			@Override
			public void onAsked(@NonNull String key, @NonNull ProjectPath path,
					@NonNull Runnable then) {
				drawer.readUpdate(key, path, then);
			}

			// Before its project may close under what is written.
			@Override
			public void onLeaving() {
				describing.keep();
			}

			@Override
			public void onDecide() {
				showConflict();
			}

			@Override
			public boolean isCodeCovered() {
				return frame.isCodeCovered();
			}

			// What the engine said of another shader is not of this one,
			// which may take seconds to build.
			@Override
			public void onBuilds() {
				// A file tapped is chosen to run only after it is shown.
				showPictured();
				if (files.picture() != warned) {
					shaderViewListener.onOtherShader();
					passes.setProblems(List.of());
					frame.setProblems(List.of());
				}
			}

			@Override
			public void onAdjusted(boolean open) {
				looks.adjusted(open);
			}

			@Override
			public void onStands() {
				readLateWarnings();
			}

			@Override
			public void onControls(@Nullable ProjectPath shader,
					@NonNull List<Control> controls,
					@NonNull Map<Control.Key, double[]> values) {
				controlsOf(shader, controls, values);
			}

			@Override
			public void onTuningEnded(@NonNull List<ProjectDiagnostic> errors) {
				tuningEnded(errors);
			}

			@Override
			public void onOpening(
					@Nullable ProjectFileManager.Opening opening) {
				if (opening != null) {
					shaderViewManager.awaitOpening(opening);
				} else {
					shaderViewManager.endOpening();
				}
				// The name of what is tapped, or again of what shows.
				showOpenTitle();
				tellAdjust(adjusting.isOpen());
			}

			// The shader is saved from the text the editor has.
			@Override
			public void onShowing() {
				leaveNotMoved();
			}

			@Override
			public void onShown(@NonNull ProjectFile file) {
				// Only the file that was asked for from a list has it.
				listFrom = (files.key() + "/" + file.getPath())
						.equals(listAskedFor) ? listAsked : null;
				listAsked = null;
				listAskedFor = null;
				// Another file came first: what was asked for no longer does.
				opened = (files.key() + "/" + file.getPath()).equals(opening)
						? opening : null;
				opening = null;
				drawer.setCameFrom(listFrom);
				open = file;
				file.setDrawing(drawing);
				changedSinceRun = false;
				showOpen();
				keptStates.ran();
				comeBack(file);
				LookSheet.Shown looked = model.takeLooked();
				if (looked != null) {
					links.look(looked.place(), null, looked.from());
				}
				// The last build's, until the next one reports.
				editorFragment.keepErrors(file.getProject().diagnostics(),
						file.getPath(), true);
				onChanged();
				placeAdded();
				movingToLibrary.resume(file);
				libraryPicking.resume(files.key(), file);
			}

			// The list the file was opened from goes on under the new names,
			// and the file shown again under its own keeps it. A folder's
			// list that the file was moved out of is its list no more.
			@Override
			public void onRenamed(@NonNull String key,
					@NonNull ProjectPath from, @NonNull ProjectPath to,
					@NonNull ProjectPath now) {
				// The picture stays: where it is kept may follow later.
				if (storedOf != null && storedOf.key().equals(key)) {
					storedOf = new OpenedFrom.Entry(key, Moves.renamed(
							storedOf.path(), from.toString(), to.toString()));
				}
				// One still being read may be found under neither name, as may
				// that of the file shown, which may run only from now on: read
				// once the kept pictures have followed, on the storage thread.
				if (!Objects.equals(storedOf, pictured()) || !Objects.equals(
						storedOf, new OpenedFrom.Entry(key, now.toString()))) {
					holds.projects().onLibrary(library -> null,
							problem -> null, done -> {
								if (!destroyed) {
									readStored();
								}
							});
				}
				if (listFrom == null || !(open instanceof ProjectFile shown)) {
					return;
				}
				listFrom = listFrom.renamed(key, from.toString(),
						to.toString());
				if (!listFrom.entries().contains(
						new OpenedFrom.Entry(key, now.toString()))) {
					listFrom = null;
				}
				drawer.setCameFrom(listFrom);
				if (!now.equals(shown.getPath())) {
					listAsked = listFrom;
					listAskedFor = key + "/" + now;
				}
			}

			// What comes next is the library's last shader, until there is a screen
			// for no file open.
			@Override
			public void onGone() {
				// A file of the library that went is followed by its newest, as a start
				// whose file went (NAVIGATION 11.4); a file of another folder by
				// nothing.
				String gone = open instanceof ProjectFile file
						? file.getProject().id()
						: null;
				// Its sheet must not come up when a file of its name is back.
				movingToLibrary.sheet.drop();
				libraryPicking.sheet.drop();
				// No shader of the database stands in for a file.
				showNoFile();
				if (gone != null && holds.projects().isLibrary(gone)) {
					showNewest(gone, files.asked());
				}
			}

			// No file is open yet, to tell which project it was of, and a new
			// process knows the library only once it opened it.
			@Override
			public void onWentWhileStopped(@NonNull String key) {
				onGone();
				int asked = files.asked();
				holds.projects().openLibrary(library -> {
					if (holds.projects().isLibrary(key)) {
						showNewest(key, asked);
					}
				});
			}

			@Override
			public void onMoved(@NonNull String key) {
				holds.whenStill(key, () -> drawer.reread(key));
			}

			@Override
			public void onLanguage() {
				showEye();
				showSaidText();
			}

			// The file the wallpaper shows may have a new name, or be back.
			@Override
			public void onFilesMoved() {
				looks.lookAgain(() -> frame.changed());
			}

			@Override
			public void onOpened() {
				opened();
			}

			// A file with no picture of its own shows its text, also while
			// the controls of what runs are adjusted.
			@Override
			public void onTapDecided(@NonNull ProjectFile file,
					boolean runs) {
				// The person asked for it and it runs: that is an opening.
				if (opened != null && runs) {
					holds.projects().noteOpened(files.key(), file.getPath(),
							null);
					drawer.loadRecent();
				}
				opened = null;
				if (!runs && open == file && !editorFragment.hasPage() &&
						!editorFragment.isCodeVisible()) {
					frame.toggleCodeVisibility();
				}
			}

			// Before the next one asks for the way back to it.
			@Override
			public void onTapLeft(@NonNull ProjectFile file,
					@NonNull Text text) {
				if (opened != null) {
					holds.projects().noteOpened(files.key(), file.getPath(),
							text);
					drawer.loadRecent();
				}
			}

			@Override
			public void onChanged() {
				links.changed();
				showRunning();
			}

			@Override
			public void onSaved(int count) {
				Set<ProjectPath> written = lastWritten;
				lastWritten = Set.of();
				// The home screen stays as it was: where the wallpaper is made of
				// what was saved, that is said instead of "saved", with the way
				// to change it.
				ProjectFile saved = files.file();
				ProjectPath running = saved != null
						? saved.getProject().running()
						: null;
				looks.wallpaperReads(files.key(), running, written, touched -> {
					if (touched.reads()) {
						sayWallpaperUnchanged(R.string.saved_wallpaper_unchanged,
								touched.ofRunning(), running);
						return;
					}
					frame.showNotice(count > 1
									? activity.getResources().getQuantityString(
											R.plurals.n_files_saved, count, count)
									: activity.getText(R.string.shader_saved),
							ShaderScreen.SAVED_NOTICE_MILLIS);
				});
			}

			@Override
			public void onWritten(@NonNull ProjectFile file,
					@NonNull Set<ProjectPath> written) {
				lastWritten = written;
				// Of the project that wrote them, not the one shown now.
				looks.saved(file.getProject().id(), file.getProject(),
						written);
				drawer.saved(file.getProject().id(), written);
			}

			@Override
			public void onFailed(@NonNull String message) {
				back.cancel();
				pageState = null;
				if (activity.getLifecycle().getCurrentState().isAtLeast(
						Lifecycle.State.RESUMED)) {
					Message.show(activity, message);
				} else {
					// Told once, so not while nobody looks.
					model.setUntold(message);
				}
			}

			@Override
			public void onOpenFailed(@NonNull String key,
					@NonNull ProjectPath path) {
				if ((key + "/" + path).equals(opening)) {
					holds.projects().forgetOpened(key, path);
					drawer.loadRecent();
					opening = null;
				}
			}

			@Override
			public void onReadOnly(@NonNull ProjectFile file) {
				tellReadOnly(file);
			}

			@Override
			public void onDelete(@NonNull ProjectFile file) {
				drawer.delete(files.key(), file.getProject(), file.getPath());
			}

			@Override
			public void onShare(@NonNull ProjectFile file) {
				share.share(file, files.key());
			}

			// What runs and what it reads, and the file in the editor, whose
			// unsaved text is what the copy is for. A shader not mine is
			// copied whole, in the layout and with the credit of About's
			// copy.
			@Override
			public void onSaveCopy(@NonNull ProjectFile file,
					@Nullable ProjectPath also) {
				OpenProject project = file.getProject();
				ProjectPath shown = file.getPath();
				ProjectPath running = project.running();
				// In the library, a file that is not in storage as shown is
				// copied itself. Elsewhere what runs takes it along.
				boolean itself = file.outside() != null &&
						holds.projects().isLibrary(project.id());
				ProjectPath entry = running != null && !itself
						? running
						: shown;
				Document document = project.document(shown);
				if (document == null) {
					return;
				}
				OpenProject.Moment moment = project.moment();
				Projects.Looks looks = new Projects.Looks(
						shaderViewManager.getQuality(),
						shaderViewManager.getFrameRateLimit());
				Document.Selection selection = document.selection();
				int[] state = editorFragment.getDocumentState();
				// Copied by itself, it runs where it ran or a tap would.
				boolean run = !itself || shown.equals(running) ||
						OpenProject.opensRunning(shown, document.text());
				OtherShaders others = drawer.others();
				// The copy gets the state that runs.
				Keep keep = holds.picture(project, entry).keep();
				String made = project.madeAs();
				if (made != null && project.version() != null &&
						others != null) {
					others.read(() -> {
						if (destroyed) {
							return;
						}
						OtherShaders.Credit credit = others.credit(made,
								project.version(), project.name());
						shaderViewManager.keepNow(keep, () ->
								libraryAdd.saveCopy(moment, entry, shown,
										credit.about(), credit.name(), looks,
										selection, state));
					});
					return;
				}
				moment.reads(UniformTable.builtins(), entry, shown,
						read -> {
					if (destroyed) {
						return;
					} else if (read == null) {
						libraryAdd.notCopied(
								Said.of(Said.Kind.OUT_OF_MEMORY));
						return;
					}
					List<ProjectPath> paths = new ArrayList<>(read);
					if (also != null && !paths.contains(also)) {
						paths.add(also);
					}
					shaderViewManager.keepNow(keep, () -> libraryAdd.saveCopy(
							moment, entry, shown, paths, looks, selection,
							state, run));
				});
			}
		};
	}

	// What the site calls the open shader, an example as one of its own;
	// null for one that is neither, or whose id names no author.
	@Nullable
	String aboutOpen() {
		if (!(open instanceof ProjectFile file) || files == null) {
			return null;
		}
		String made = file.getProject().madeAs();
		String example = isExampleOpen()
				? Others.example(file.getPath().toString())
				: null;
		String id = made != null ? made : example != null
				? "shadereditor/" + example
				: null;
		return id != null && id.indexOf('/') > 0 ? id : null;
	}

	/** Whether the open shader is an example. */
	boolean isExampleOpen() {
		return open instanceof ProjectFile file && files != null &&
				holds.projects().isExamples(files.key()) &&
				Others.example(file.getPath().toString()) != null;
	}

	// As when another shader is chosen: what was typed is saved first.
	// One asked for before no longer comes.
	private void leaveNotMoved() {
		shaderManager.cancelAsked();
		if (open == shaderManager) {
			if (shaderManager.isModified()) {
				shaderManager.saveShader();
			}
			shaderManager.deselect();
		}
	}

	private void showOpenTitle() {
		frame.setRunsElsewhere(open.getRunsElsewhere());
		ProjectFile edited = open instanceof ProjectFile shown ? shown : null;
		extraKeysManager.showFiles(
				edited != null ? edited.getProject() : null,
				edited != null ? edited.getPath() : null,
				drawer.rowFiles(files.rowOpener));
		// A shader tapped is named from the tap on, while it is read.
		ProjectFileManager.Opening opening = shaderViewManager.opening();
		String tapped = opening != null && files.reads(opening.path())
				? opening.name() : null;
		if (!open.hasText()) {
			frame.showOpen(open.getTitle(),
					open instanceof NothingOpen none &&
							none.state() == OpenState.MOVING
							? activity.getString(R.string.library_moving)
							: null, List.of(), false);
			frame.showTapped(tapped);
			return;
		}
		// Where the shaders are files, one of the database was not moved.
		String subtitle = moves && open == shaderManager &&
				shaderManager.getSelectedShaderId() > 0
				? activity.getString(R.string.library_not_moved_line)
				: open.getSubtitle();
		String name = edited != null
				? edited.called(edited.getPath())
				: open.getTitle();
		// Beside its own name the folder of a main file says nothing.
		frame.showOpen(name, name.equals(subtitle) ? null : subtitle,
				open.getShorterSubtitles(), edited != null && edited.isStuck());
		frame.showTapped(tapped);
	}

	// The files save themselves, so no save says it: said once for each
	// time a shader is opened, when what was typed is what draws.
	private void sayWallpaperBehind() {
		if (!typed || saidWallpaper || files.isTuning() ||
				!(open instanceof ProjectFile file) ||
				ProjectDiagnostic.errorCount(
						file.getProject().diagnostics()) > 0) {
			return;
		}
		ProjectPath running = file.getProject().running();
		looks.wallpaperBehind(files.key(), file.getProject(), touched -> {
			// An earlier frame's answer may have said it.
			// What comes by itself does not take the place of an Undo.
			if (open == file && !saidWallpaper &&
					!Message.holdsAnother(null)) {
				saidWallpaper = true;
				sayWallpaperUnchanged(R.string.wallpaper_unchanged,
						touched.ofRunning(), running);
			}
		});
	}

	// The action updates from what runs: offered only when that is the
	// file the wallpaper was made of.
	private void sayWallpaperUnchanged(int message, boolean ofRunning,
			@Nullable ProjectPath running) {
		Snackbar bar = Message.make(activity, activity.getString(message),
				Snackbar.LENGTH_LONG);
		if (ofRunning) {
			Message.hold(bar.setAction(R.string.update_wallpaper,
					v -> updateRunningWallpaper(running)));
		} else {
			bar.show();
		}
	}

	// The snackbar's action, some time after it was offered: what runs may
	// be another file by now, which must not become the wallpaper.
	private void updateRunningWallpaper(@NonNull ProjectPath offered) {
		if (open instanceof ProjectFile file) {
			// What runs is known once the files are read.
			file.getProject().whenRefreshed(() -> updateIfRuns(offered));
		}
	}

	private void updateIfRuns(@NonNull ProjectPath offered) {
		ProjectPath running = open instanceof ProjectFile file
				? file.getProject().running()
				: null;
		if (offered.equals(running)) {
			updateFileWallpaper();
		} else if (running != null) {
			Message.show(activity, activity.getString(
					R.string.wallpaper_not_updated_runs,
					running.getFileName()));
		}
	}

	// Runs then once what the running shader keeps is written as it is
	// drawn now, so that a copy of it is of this moment.
	private void written(@NonNull Runnable then) {
		if (open instanceof ProjectFile file &&
				file.getProject().running() != null) {
			OpenProject project = file.getProject();
			shaderViewManager.keepNow(
					holds.picture(project, project.running()).keep(), then);
		} else {
			then.run();
		}
	}

	// A file of a folder, or a shader that was not moved while a file may
	// be the wallpaper.
	private void updateFileWallpaper() {
		if (open instanceof ProjectFile) {
			wallpaperScreens.ask(activity.findViewById(R.id.sheet_wallpaper),
					files.key(), running(), this::setFileWallpaper);
			return;
		}
		OpenItem item = open;
		looks.setDatabaseWallpaper(item::setAsWallpaper, problem -> {
			if (problem != null) {
				Message.show(activity, activity.getString(
						R.string.cannot_install_wallpaper, problem));
			} else {
				host.showWallpaper();
			}
		});
	}

	void useOnLockScreen() {
		setFileWallpaper(Copies.On.LOCK, false);
	}

	private void setFileWallpaper(@NonNull Copies.On on, boolean again) {
		ProjectPath running = running();
		if (!(open instanceof ProjectFile file) || running == null) {
			return;
		}
		// What the editor shows, as one build.
		String key = files.key();
		written(() -> looks.setWallpaper(on, key, file.getProject(),
				file.getQuality(), problem -> {
					typed &= problem != null;
					wallpaperScreens.isSet(on, again, file.called(running),
							problem);
				}));
	}

	@Nullable
	private ProjectPath running() {
		return open instanceof ProjectFile file
				? file.getProject().running() : null;
	}

	/** What runs, where it is a file of the library. */
	@Nullable
	ProjectPath runningOfLibrary() {
		return looks.known(files.key(), running());
	}

	/** How what runs did as the wallpaper, null for no word. */
	@Nullable
	CharSequence howItRan() {
		ProjectPath file = runningOfLibrary();
		return file != null ? looks.howItRan(activity, file) : null;
	}

	@NonNull
	Shown shown() {
		return looks.shown();
	}

	// No file in place of the one that was open.
	private void showNoFile() {
		shaderManager.deselect();
		open = nothing(OpenState.NOTHING);
		forgetHeldMessage();
		showOpen();
		comeBack(null);
	}

	// The editor, or with nothing open a cover over it with a line that says
	// so (NAVIGATION 6.7). While the start has not shown a file yet the
	// cover is empty: nothing is typed into nowhere, and nothing runs.
	private void showOpen() {
		closeLook();
		showPictured();
		boolean text = open.hasText();
		if (open instanceof ProjectFile file) {
			links.show(file.getProject(), file.getPath());
			editorFragment.setFileLinks(links);
			editorFragment.setToLibrary(movingToLibrary::start);
		} else {
			links.hide();
			editorFragment.setFileLinks(null);
			editorFragment.setToLibrary(null);
		}
		TextView cover = activity.findViewById(R.id.no_file);
		cover.setText(waits()
				? ""
				: activity.getString(R.string.no_file_open));
		cover.setVisibility(text ? View.GONE : View.VISIBLE);
		// A quality is chosen for what runs, a key inserts into a text.
		passes.setAvailable(text);
		extraKeysManager.setHasText(text);
		// The editor's view is made after this screen is: it must not come to
		// lie over the cover.
		View editor = editorFragment.getView();
		if (!text) {
			cover.bringToFront();
			if (editor != null) {
				SoftKeyboard.hide(activity, editor);
			}
			// Also before the editor's view is there: the picture's limit follows
			// it.
			editorFragment.setCovered(true);
			if (editor != null) {
				// Tells the editor that nothing is reported, so not before its view is
				// there; nothing ran until then.
				showNothing();
				frame.setPage(null);
			}
		} else {
			editorFragment.setCovered(false);
			if (editor != null) {
				showEye();
			}
		}
		showWaits();
		showOpenTitle();
	}

	private void showLook(@NonNull LookSheet.Place place,
			@NonNull OpenProject project, @NonNull Document document,
			@Nullable String note, @Nullable LookSheet.Origin from) {
		CodeView code = editorFragment.findableCode();
		if (code == null) {
			return;
		}
		ProjectPath path = place.path();
		boolean keyboard = place.keyboard() || SoftKeyboard.takesRoom(code);
		if (look != null) {
			// Asked twice: this one takes over its keyboard and the room.
			keyboard |= look.place().keyboard();
			look.close();
		}
		boolean returns = keyboard;
		LookTaps taps = new LookTaps(activity, links, project);
		look = new LookSheet(activity, taps.page(new LookSheet.Place(path,
				place.marked(), place.line(), place.column(), place.scroll(),
				returns, place.before()), document), taps);
		look.setOnDismiss(() -> {
			look = null;
			code.post(() -> SoftKeyboard.refocus(code, returns));
		});
		if (from != null) {
			look.setOrigin(from);
		}
		SoftKeyboard.holdRoom(code);
		look.show(note);
	}

	private void closeLook() {
		if (look != null) {
			look.close();
			look = null;
			SoftKeyboard.releaseRoom(activity.getWindow().getDecorView());
		}
	}

	/** Whether the file in the editor has a page beside its text. */
	boolean hasPage() {
		return paged;
	}

	void showErrorList() {
		editorFragment.showErrors();
	}

	// The text of what is shown now, or the page the eye shows in its
	// place.
	private void showEye() {
		ProjectFile file = open instanceof ProjectFile shown ? shown : null;
		String key = files.key();
		String name = file != null ? key + "/" + file.getPath() : "";
		boolean hidden = !editorFragment.isCodeVisible();
		boolean writing = name.equals(writes);
		if (writing) {
			writes = null;
		}
		ShaderLanguage language = file != null
				? file.getProject().language(file.getPath())
				: ShaderLanguage.of(name);
		// A file said to be Markdown has a page too.
		boolean paged = Eye.renders(name) || file != null &&
				file.getProject().chosenLanguage(file.getPath()) ==
						ShaderLanguage.MARKDOWN;
		this.paged = paged;
		frame.setOpaqueText(!(file != null
				? file.getProject().changesPicture(file.getPath())
				: language.changesPicture()));
		if ((eye.show(name, paged, hidden) && !writing) != hidden) {
			frame.toggleCodeVisibility();
		}
		frame.setPage(!paged ? null : new MarkdownPage(
				file.getProject(), file.getPath(), new MarkdownPage.Host() {
					@Override
					public void open(@NonNull ProjectPath path) {
						Bundle from = new Bundle();
						from.putString(PAGE_KEY, key);
						from.putString(PAGE_PATH, file.getPath().toString());
						from.putBoolean(PAGE_SINGLE, file.isSingle());
						from.putParcelable(PAGE_STATE,
								editorFragment.pageState());
						openLink(file, key, path, from);
					}

					@Override
					public void showText() {
						toggleCode();
					}
				}));
	}

	// A link of the open file, in its page or its description; from: what
	// leads back to the page.
	private void openLink(@NonNull ProjectFile file, @NonNull String key,
			@NonNull ProjectPath path, @Nullable Bundle from) {
		if (FileKind.hint(path.toString(), null) == FileKind.PICTURE) {
			drawer.showImage(path);
		} else if (!file.isSingle()) {
			drawer.enterFolder(key, file.getProject().files(), path,
					() -> open == file,
					() -> openFile(key, path, false, from, null));
		} else {
			openFile(key, path, true, from, null);
		}
	}

	// The one thing kept of it when the screen is made again.
	@NonNull
	private OpenState openState() {
		if (open == shaderManager &&
				shaderManager.getSelectedShaderId() > 0) {
			return OpenState.notMoved(shaderManager.getSelectedShaderId(),
					shaderManager.getTitle(), shaderManager.getQuality(),
					shaderManager.isModified());
		}
		OpenState file = files.state();
		return file != null ? file.from(listFrom)
				: open instanceof NothingOpen none ? none.state()
				: OpenState.NOTHING;
	}

	@NonNull
	private NothingOpen nothing(@NonNull OpenState state) {
		// A file that comes back has its title until it is shown.
		return new NothingOpen(state.isFile()
				? ProjectPath.parse(state.path()).value().getFileName()
				: UserFilesProvider.TITLE, state);
	}

	private boolean waits() {
		return open instanceof NothingOpen none && none.waits();
	}

	private void passesViewChanged() {
		passes.viewChanged();
	}

	// What stood over a file comes back only when that file is shown first
	// (a database shader: null and not moved); what is shown instead
	// forgets it.
	private void comeBack(@Nullable ProjectFile file) {
		Bundle over = waits;
		waits = null;
		adjusts = false;
		passes.forgetRestored();
		boolean same = file == null
				? restored != null && restored.kind() == OpenState.Kind.NOT_MOVED
				: restored != null && restored.isFile() &&
						file.getPath().toString().equals(restored.path()) &&
						Objects.equals(files.key(), restored.key());
		if (over != null && same) {
			adjusts = over.getBoolean(ADJUSTS);
			// Told now, as its run may come after that of one opened since.
			OpenProject project = file != null ? file.getProject() : null;
			ProjectPath runs = project != null ? project.running() : null;
			String pass = over.getString(PASS_SHOWN);
			passes.restore(over.getBoolean(PASSES_OPEN),
					pass != null ? ProjectPath.of(pass) : null,
					over.getBoolean(PICTURE_PAUSED),
					runs != null ? holds.picture(project, runs) : null);
			// The editor does not tell of JSON that is there when a file is
			// shown.
			String text = editorFragment.getText();
			if (over.getBoolean(ASKS_IMPORT) && text != null &&
					ShaderToyJson.recognizes(text)) {
				askToImport(text);
			}
		}
		editorFragment.forgetTypedAside();
		tunedOver = over != null && same ? over.getBundle(TUNED) : null;
		if (tunedOver != null) {
			// Once the file is shown in full.
			tuningBar.post(this::tuneAgain);
		} else {
			tuningBar.dismissStepField();
		}
	}

	// If the start showed nothing, the screen says that nothing is open.
	private void settle() {
		if (open instanceof NothingOpen) {
			open = nothing(OpenState.NOTHING);
		}
		showOpen();
	}

	// No key reaches the code while a library's sheet is due back.
	private void holdCode() {
		editorFragment.holdCode(movingToLibrary.sheet.returns() ||
				libraryPicking.sheet.returns());
	}

	// The database shader that was open is gone: what the library showed
	// last comes in its place, or nothing.
	private void showLibraryFile() {
		open = nothing(OpenState.STARTING);
		showOpen();
		libraryStart.show();
	}

	private void forgetNotMoved(long id) {
		if (id <= 0) {
			return;
		}
		List<LibraryMove.Failed> left = new ArrayList<>();
		for (LibraryMove.Failed failed : notMoved) {
			if (failed.id() != id) {
				left.add(failed);
			}
		}
		notMoved = left;
		drawer.setNotMoved(left);
	}

	private void sayNothingIsOpen() {
		Message.show(activity, waits()
				? R.string.library_moving
				: R.string.no_file_open);
	}

	private void runFile() {
		host.clearErrors();
		open.save(false);
		editorFragment.done();
		runHeld();
	}

	// Writes the size of the pass at path into the text of its file, in
	// memory whether it is shown or not, as one step of that file to
	// undo, unsaved like a typed change (a read-only project says so
	// once, as for typing); then runs, as Run does. The
	// text is read as it is now, not as it was built. Nothing is
	// written when the line cannot be told for sure: otherwise runs.
	private void resizePass(@NonNull ProjectPath path,
			@NonNull String property,
			@NonNull Runnable otherwise) {
		ProjectFile file = files.file();
		if (file == null) {
			return;
		}
		links.load(List.of(path), problem -> {
			if (files.file() != file) {
				return;
			} else if (problem != null) {
				Message.show(activity, problem);
				return;
			}
			Document document = file.getProject().document(path);
			var edit = document != null
					? PassLine.size(document.text().toString(), property)
					: null;
			if (edit == null) {
				otherwise.run();
				return;
			}
			// Run once, now: not a second time, a second later.
			editorFragment.withoutRun(() -> document.replace(edit.start(),
					edit.end(), Text.of(edit.text())));
			file.tellReadOnly();
			files.run();
		});
	}

	// Run is there only while there is something to run.
	private void showWaits() {
		frame.setWaits(open.hasText() && (held || changedSinceRun &&
				!ShaderEditorApp.preferences.doesRunOnChange()));
	}

	/** Let the picture go on that was paused in the passes. */
	public void play() {
		passes.play();
	}

	/** The sheet with the list of shaders opens. */
	public void onSheetOpens() {
		looks.retake();
	}

	/** Open the sheet of the picture, or close it. */
	public void showPicture() {
		passes.toggle();
	}

	/** What the sheet of the bar shows of what is open. */
	@NonNull
	public SheetContent.Subject subject(
			@NonNull OpenShader.Actions actions) {
		return new OpenShader(activity, this, drawer, holds.projects(),
				shaderViewManager, this::showPicture, actions, describing);
	}

	// What the sheet of the bar says of the open file.
	private Describing.Of described() {
		if (!(open instanceof ProjectFile file) || files == null) {
			return null;
		}
		String id = aboutOpen();
		boolean example = isExampleOpen();
		return new Describing.Of(List.of(file.getProject().id(),
				file.getPath()), file, example,
				id != null && !example ? drawer.about().line(id) : null);
	}

	// The picture is of what runs, and of what is shown where nothing does.
	@Nullable
	private OpenedFrom.Entry pictured() {
		String key = files.key();
		if (key == null || !(open instanceof ProjectFile file)) {
			return null;
		}
		ProjectPath running = file.getProject().running();
		return new OpenedFrom.Entry(key, (running != null
				? running : file.getPath()).toString());
	}

	private void showStored(@NonNull String key, @NonNull ProjectPath path,
			@NonNull byte[] png) {
		var of = new OpenedFrom.Entry(key, path.toString());
		if (of.equals(pictured())) {
			// What is still read is older.
			++storedAsked;
			storedOf = of;
			frame.setStoredPicture(BitmapFactory.decodeByteArray(png, 0,
					png.length));
		}
	}

	private void showPictured() {
		if (!Objects.equals(storedOf, pictured())) {
			readStored();
		} else {
			// What is still read is of another.
			++storedAsked;
		}
	}

	// Read for what is pictured now, unless something else is by then.
	private void readStored() {
		int asked = ++storedAsked;
		OpenedFrom.Entry of = pictured();
		if (of == null) {
			storedOf = null;
			frame.setStoredPicture(null);
			return;
		}
		try {
			newest.execute(() -> {
				Previews previews = holds.projects().previews(of.key());
				Previews.Picture kept = previews != null ? previews.get(
						ProjectPath.parse(of.path()).value()) : null;
				byte[] png = kept != null ? kept.png() : null;
				Bitmap picture = png != null
						? BitmapFactory.decodeByteArray(png, 0, png.length)
						: null;
				handler.post(() -> {
					if (asked == storedAsked) {
						storedOf = of;
						frame.setStoredPicture(picture);
					}
				});
			});
		} catch (RejectedExecutionException e) {
			// Destroyed.
		}
	}

	// The user asks for it: also a file the app ended on runs.
	private void runHeld() {
		guard.release();
		held = false;
		showWaits();
		forgetHeldMessage();
		files.runAnew();
	}

	// The message is about the file that runs behind the code shown.
	private void forgetHeldMessage() {
		if (heldMessage != null) {
			heldMessage.dismiss();
			heldMessage = null;
		}
	}

	// A file the app ended on is not handed to the engine until the user
	// asks: the message that says so stays, with the way to run it. Any
	// other is pending from here until its first frame.
	private boolean mayRun(@NonNull String key, @NonNull ProjectPath running) {
		if (!guard.holds(key, running.toString())) {
			forgetHeldMessage();
			held = false;
			showWaits();
			guard.running(key, running.toString());
			return true;
		}
		showNothing();
		held = true;
		showWaits();
		if (!Message.isHeld() && (heldMessage == null ||
				!heldMessage.isShownOrQueued())) {
			heldMessage = Message.make(activity, activity.getString(
							R.string.file_not_run_after_crash,
							running.toString()),
					Snackbar.LENGTH_INDEFINITE)
					.setAction(R.string.run_code, v -> runHeld());
			heldMessage.show();
		}
		return false;
	}
}
