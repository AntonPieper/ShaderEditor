package de.markusfisch.android.shadereditor.activity;

import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.KeyboardShortcutGroup;
import android.view.Menu;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewStub;
import android.view.ViewTreeObserver;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.OnBackPressedDispatcher;
import androidx.activity.result.ActivityResultLauncher;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.ProcessLifecycleOwner;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;

import org.jetbrains.annotations.Contract;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.managers.BarFrame;
import de.markusfisch.android.shadereditor.activity.managers.DatabaseScreen;
import de.markusfisch.android.shadereditor.activity.managers.ErrorBanner;
import de.markusfisch.android.shadereditor.activity.managers.ExtraKeysManager;
import de.markusfisch.android.shadereditor.activity.managers.Frame;
import de.markusfisch.android.shadereditor.activity.managers.LibraryScreen;
import de.markusfisch.android.shadereditor.activity.managers.MainMenuManager;
import de.markusfisch.android.shadereditor.activity.managers.NavigationManager;
import de.markusfisch.android.shadereditor.activity.managers.OpenItem;
import de.markusfisch.android.shadereditor.activity.managers.OpenShader;
import de.markusfisch.android.shadereditor.activity.managers.ShaderScreen;
import de.markusfisch.android.shadereditor.activity.managers.ShaderViewManager;
import de.markusfisch.android.shadereditor.activity.managers.UIManager;
import de.markusfisch.android.shadereditor.activity.managers.WeatherOffer;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.database.DataSource;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.service.LiveWallpaper;
import de.markusfisch.android.shadereditor.service.ShaderWallpaperService;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.view.SystemBarMetrics;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.FindBar;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.SaidWords;
import de.markusfisch.android.shadereditor.widget.TuningBar;

public class MainActivity extends AppCompatActivity {
	private static final String CODE_TYPING = "code_typing";
	private static final String KEYBOARD_OPEN = "keyboard_open";
	private static final String CRASH_RECOVERY_COMMENT = """
			// Shader Editor disabled this shader because it caused a crash while loading.
			// Fix the shader and remove the #if 0 wrapper to re-enable it.
			""";

	// Made and not yet destroyed. A count, as the next one may be made
	// before the last is destroyed.
	private static int alive;

	private EditorFragment editorFragment;
	private Frame frame;
	private ShaderViewManager shaderViewManager;
	private ExtraKeysManager extraKeysManager;
	private NavigationManager navigationManager;
	// The world this screen is in: rows of the database, or files.
	private ShaderScreen screen;
	// Find at the foot, made the first time it opens.
	@Nullable
	private FindBar findBar;

	private final OnBackPressedCallback findBack =
			new OnBackPressedCallback(false) {
				@Override
				public void handleOnBackPressed() {
					if (findBar != null) {
						findBar.close();
					}
				}
			};
	// Below Find, the drawer and the sheets, which go first.
	private final OnBackPressedCallback pageBack =
			new OnBackPressedCallback(false) {
				@Override
				public void handleOnBackPressed() {
					screen.goBack();
				}
			};
	private DataSource dataSource;
	// Or on its way back, as the state saves it.
	private boolean keyboardOpen;
	// On the window's observer, which a screen made again keeps.
	private final ViewTreeObserver.OnGlobalLayoutListener keyboardWatch =
			this::keyboardSeen;

	// The first error of the last result. While a number is tuned the code
	// is hidden and every step is built again: the same error is not shown
	// again then.
	@Nullable
	private ProjectDiagnostic lastError;
	// The error a bar told, while it is the one reported: a build made
	// again, as when the app comes back, does not say it anew.
	@Nullable
	private ProjectDiagnostic toldError;

	// No screen of the app is in sight any more: not so over a turn, under
	// another screen of it or a dialog of Android.
	private final DefaultLifecycleObserver left =
			new DefaultLifecycleObserver() {
				@Override
				public void onStop(@NonNull LifecycleOwner app) {
					shaderViewManager.onLeft();
				}
			};

	/** Whether there is one in this process, not only in the task. */
	static boolean isAlive() {
		return alive > 0;
	}

	@Override
	protected void onCreate(@Nullable Bundle state) {
		super.onCreate(state);
		++alive;
		keyboardOpen = state != null && state.getBoolean(KEYBOARD_OPEN);
		SoftKeyboard.setReturning(getWindow(), keyboardOpen);
		getWindow().getDecorView().getViewTreeObserver()
				.addOnGlobalLayoutListener(keyboardWatch);
		setContentView(R.layout.activity_main);
		SystemBarMetrics.initMainLayout(this, null, null);

		dataSource = Database.getInstance(this).getDataSource();
		recoverFromCrashIfNeeded();

		// Before the drawer's and the sheets' own, so that whatever stands
		// over Find goes first on Back.
		getOnBackPressedDispatcher().addCallback(this, pageBack);
		getOnBackPressedDispatcher().addCallback(this, findBack);

		editorFragment = state == null ? new EditorFragment() : (EditorFragment)
				getSupportFragmentManager().findFragmentByTag(EditorFragment.TAG);

		if (state == null) {
			getSupportFragmentManager().beginTransaction()
					.replace(R.id.content_frame, editorFragment, EditorFragment.TAG)
					.commit();
		}

		navigationManager = new NavigationManager(this);
		// One for the live picture and for what a preview reports: a
		// warning already shown is not shown again by the other.
		ShaderViewManager.Listener shaderViewListener =
				createShaderViewListener();
		shaderViewManager = new ShaderViewManager(this,
				findViewById(R.id.preview),
				findViewById(R.id.quality),
				shaderViewListener);
		ProcessLifecycleOwner.get().getLifecycle().addObserver(left);
		extraKeysManager = new ExtraKeysManager(this,
				findViewById(android.R.id.content),
				new ExtraKeysManager.Editor() {
					@Override
					public void complete(@NonNull String word, int typed) {
						editorFragment.complete(word, typed);
					}

					@Override
					public void tab() {
						editorFragment.tab();
					}

					@Override
					public boolean hasDocs(@NonNull String word) {
						return editorFragment.hasDocs(word);
					}

					@Override
					public void lookUp(@NonNull String word) {
						editorFragment.lookUp(word);
					}
				});
		boolean files = getResources().getBoolean(R.bool.project_mode);
		BarFrame bar = files
				? new BarFrame(this, editorFragment, extraKeysManager,
						shaderViewManager)
				: null;
		UIManager toolbar = files
				? null
				: new UIManager(this, editorFragment, extraKeysManager,
						shaderViewManager);
		frame = files ? bar : toolbar;
		// The one place that decides which world this screen is in.
		screen = files
				? new LibraryScreen(this, editorFragment, bar,
						shaderViewManager, extraKeysManager,
						navigationManager, dataSource,
						new ViewModelProvider(this, ScreenModel.FACTORY)
								.get(ScreenModel.class),
						shaderViewListener, createScreenHost())
				: new DatabaseScreen(this, editorFragment, frame,
						shaderViewManager, navigationManager, dataSource,
						shaderViewListener, createScreenHost());

		if (files) {
			setUp(bar, (LibraryScreen) screen);
		} else {
			setUp(toolbar);
		}

		screen.start(state, getIntent());
		// After every callback of the screen, which Back asks first
		// otherwise.
		frame.fullScreen().registerBack();
		frame.fullScreen().setOnShowError(this::showFirstError);
		frame.fullScreen().setOnStart(() ->
				Message.whenFree(shaderViewListener::onFullScreen));
		frame.fullScreen().restore();

		editorFragment.setOnEditPausedListener(text ->
				screen.onEditPaused(text));
		shaderViewManager.setTyping(editorFragment::editedAt);
		editorFragment.setOnTextModifiedListener(() -> {
			screen.onTextModified();
			screen.open().onTextModified();
			frame.textChanged();
		});
		editorFragment.setCodeCompletionListener(extraKeysManager::setCompletions);
		editorFragment.setOnSignatureListener(extraKeysManager::setSignature);
		editorFragment.setOnNameListener(extraKeysManager::showName);
		editorFragment.setOnMissingListener(extraKeysManager::setMissing);
		editorFragment.setOnComment(extraKeysManager::setComment);
		editorFragment.setOnLines(extraKeysManager::setLines);
		extraKeysManager.setCodeShown(editorFragment::isCodeShown);
		// The tuning bar and Find never stand together: tuning closes Find.
		editorFragment.setOnTunableListener(
				new EditorFragment.OnTunableListener() {
					@Override
					public void onTunable(@Nullable String number) {
						extraKeysManager.setTunable(number, () -> {
							if (findBar != null) {
								findBar.close();
							}
							screen.tune();
						});
					}

					@Override
					public boolean canTune() {
						return screen.canTune();
					}
				});
	}

	// Where the shaders are rows of the database.
	private void setUp(@NonNull UIManager toolbar) {
		MainMenuManager menu = new MainMenuManager(this,
				createEditorActions(), createShaderActions(extraKeysManager),
				createNavigationActions(), toolbar);
		toolbar.setupToolbar(menu::show,
				v -> screen.run(),
				v -> {
					screen.toggleCode();
					toolbar.announceCodeButton();
				},
				v -> editorFragment.showErrors());
	}

	// Where they are files.
	private void setUp(@NonNull BarFrame bar, @NonNull LibraryScreen files) {
		MainMenuManager.ShaderActions shader =
				createShaderActions(extraKeysManager);
		MainMenuManager.EditorActions edits = createEditorActions();
		bar.setUp(new BarFrame.Actions() {
			@Override
			public void run() {
				files.run();
			}

			@Override
			public void play() {
				files.play();
			}

			@Override
			public void goToError(@NonNull ProjectDiagnostic problem) {
				if (!editorFragment.closeRowOf(problem)) {
					files.showCode();
					editorFragment.onErrorChosen(problem.file(),
							problem.line());
				}
			}

			@Override
			public void showErrors() {
				editorFragment.showErrors();
			}

			@Override
			public void toggleCode() {
				files.toggleCode();
			}

			@Override
			public void fullScreen() {
				shader.onFullScreen();
			}

			@Override
			public void showPicture() {
				files.showPicture();
			}

			@Override
			public void onSheetOpens() {
				files.onSheetOpens();
			}
		}, edits, files::addUniform, files.subject(
				new OpenShader.Actions() {
			@Override
			public void copy() {
				shader.onDuplicateShader();
			}

			@Override
			public void delete() {
				shader.onDeleteShader();
			}

			@Override
			public void wallpaper() {
				shader.onUpdateWallpaper();
			}

			@Override
			public boolean isWallpaper() {
				return shader.isWallpaper();
			}

			@Override
			public void find() {
				edits.onFind();
			}

			@Override
			public void goTo() {
				edits.onGoTo();
			}

			@Override
			public void add() {
				files.addUniform();
			}

			@Override
			public void overCode(@NonNull Runnable shows) {
				bar.overCode(shows);
			}

			@Override
			public boolean isSheetOpen() {
				return bar.isSheetOpen();
			}

			@Override
			public void closeSheet() {
				bar.closeSheet();
			}

			@Override
			public void goToLine(int line) {
				screen.showCode();
				editorFragment.navigateToLine(line);
			}

			@Override
			public boolean canFind() {
				return edits.canFind();
			}

			@Override
			public boolean canGoTo() {
				return edits.canGoTo();
			}
		}));
	}

	// From Full screen's bar: to the line of the first error in the code.
	private void showFirstError() {
		screen.showCode();
		if (lastError != null) {
			editorFragment.onErrorChosen(lastError.file(), lastError.line());
		}
	}

	// One on the picture is the shader's, and the touch goes on as it was.
	@Override
	public boolean dispatchTouchEvent(MotionEvent event) {
		SoftKeyboard.userWentOn(getWindow(), event.getDownTime());
		screen.onTouch(event);
		return super.dispatchTouchEvent(event);
	}

	// Ctrl+F finds, Ctrl+H replaces, Ctrl+G goes to, Ctrl+S saves, as the
	// menu does.
	@Override
	public boolean onKeyShortcut(int keyCode, KeyEvent event) {
		// Behind the sheet, or in Full screen, it would act unseen.
		if (frame.isCodeInFront() && event.isCtrlPressed() &&
				!event.isAltPressed()) {
			MainMenuManager.EditorActions actions = createEditorActions();
			if ((keyCode == KeyEvent.KEYCODE_F ||
					keyCode == KeyEvent.KEYCODE_H) && actions.canFind()) {
				find();
				if (keyCode == KeyEvent.KEYCODE_H && findBar != null) {
					findBar.showReplace();
				}
				return true;
			} else if (keyCode == KeyEvent.KEYCODE_G && actions.canGoTo()) {
				actions.onGoTo();
				return true;
			} else if (keyCode == KeyEvent.KEYCODE_S &&
					screen.open().offers(OpenItem.Action.SAVE)) {
				screen.open().save(true);
				return true;
			}
		}
		return super.onKeyShortcut(keyCode, event);
	}

	// Meta+/ on Android 7 and later.
	@Override
	@RequiresApi(Build.VERSION_CODES.N)
	public void onProvideKeyboardShortcuts(List<KeyboardShortcutGroup> data,
			Menu menu, int deviceId) {
		super.onProvideKeyboardShortcuts(data, menu, deviceId);
		// Behind the sheet, or in Full screen, they would act unseen.
		if (frame.isCodeInFront()) {
			KeyList.add(this, data, createEditorActions(),
					screen.open().offers(OpenItem.Action.SAVE),
					screen.fileBefore(), editorFragment.keyedCode());
		}
	}

	// Escape does in Full screen what Back does, or closes what stands over the code: Find,
	// the drawer, the passes. Before the views get it: those of Android 16
	// clear the focus with it and leave all of that open. The tuning bar has
	// its own.
	@Override
	public boolean dispatchKeyEvent(KeyEvent event) {
		SoftKeyboard.userWentOn(getWindow(), event.getDownTime());
		boolean escape = event.getKeyCode() == KeyEvent.KEYCODE_ESCAPE &&
				event.getAction() == KeyEvent.ACTION_DOWN;
		// A held key is one press: its repeats close nothing more, also
		// not what was under Full screen.
		if (escape && event.getRepeatCount() > 0) {
			return true;
		}
		// The picture alone comes first, also over a tuning that has its
		// own.
		if (escape && frame.fullScreen().isActive()) {
			frame.fullScreen().back(true);
			return true;
		}
		// Before the code, which types a tab.
		boolean before = event.getKeyCode() == KeyEvent.KEYCODE_TAB &&
				event.isCtrlPressed() &&
				event.getAction() == KeyEvent.ACTION_DOWN &&
				frame.isCodeInFront();
		// A key held down goes there once. The panel of controls closes as
		// Done closes it.
		return before && (event.getRepeatCount() > 0 ||
				screen.toFileBefore()) ||
				escape && screen.closeAdjust() ||
				escape && !screen.isTuning() && closeTopmost() ||
				event.getKeyCode() == KeyEvent.KEYCODE_MENU &&
						frame.isCodeInFront() &&
						extraKeysManager.fileMenuKey(event) ||
				super.dispatchKeyEvent(event);
	}

	// As Back does, but never to the page before nor out of the app.
	private boolean closeTopmost() {
		OnBackPressedDispatcher back = getOnBackPressedDispatcher();
		boolean page = pageBack.isEnabled();
		pageBack.setEnabled(false);
		boolean closes = back.hasEnabledCallbacks();
		if (closes) {
			back.onBackPressed();
		}
		pageBack.setEnabled(page);
		return closes;
	}

	@Override
	protected void onRestoreInstanceState(@NonNull Bundle state) {
		super.onRestoreInstanceState(state);
		screen.onRestoreInstanceState(state);
	}

	@Override
	protected void onSaveInstanceState(@NonNull Bundle state) {
		screen.onSaveInstanceState(state);
		if (findBar != null) {
			findBar.save(state);
		}
		state.putBoolean(CODE_TYPING, keyboardOpen &&
				editorFragment.hasCodeFocus());
		state.putBoolean(KEYBOARD_OPEN, keyboardOpen);
		super.onSaveInstanceState(state);
	}

	@Override
	protected void onStart() {
		super.onStart();
		screen.onStart();
	}

	@Override
	protected void onStop() {
		screen.onStop();
		super.onStop();
	}

	@Override
	protected void onResume() {
		super.onResume();
		frame.toPreferences();
		screen.onResume();
		shaderViewManager.onResume();
	}

	@Override
	public void onUserInteraction() {
		Message.letGo();
	}

	// Without the focus it may still be the one of the window before.
	private void keyboardSeen() {
		if (hasWindowFocus() &&
				SoftKeyboard.isOpen(getWindow().getDecorView())) {
			SoftKeyboard.setReturning(getWindow(), false);
		}
	}

	@Override
	protected void onPause() {
		// Read now: the keyboard may be gone by the time the state is
		// saved, once another app is in front.
		keyboardOpen = SoftKeyboard.isOpenOrReturning(
				getWindow().getDecorView());
		// A dialog over the app pauses it too: tuning goes on, and the
		// screen saves once it stops.
		if (ShaderEditorApp.preferences.autoSave() && !screen.isTuning()) {
			screen.open().save(false);
		}
		// Pausing waits for the GL thread, which a shader may hang; keep
		// the marker until it returned.
		shaderViewManager.onPause();
		ShaderEditorApp.preferences.setPendingCrashShaderId(0);
		screen.onPause();
		super.onPause();
	}

	@Override
	protected void onDestroy() {
		--alive;
		ProcessLifecycleOwner.get().getLifecycle().removeObserver(left);
		getWindow().getDecorView().getViewTreeObserver()
				.removeOnGlobalLayoutListener(keyboardWatch);
		if (screen != null) {
			screen.onDestroy();
		}
		if (extraKeysManager != null) {
			extraKeysManager.destroy();
		}
		super.onDestroy();
	}

	@Override
	protected void onNewIntent(Intent intent) {
		super.onNewIntent(intent);
		// What comes from outside is shown as it is; it is not the user's
		// to wait behind a picture.
		frame.fullScreen().end();
		screen.onNewIntent(intent);
	}

	@Override
	public void onWindowFocusChanged(boolean hasFocus) {
		super.onWindowFocusChanged(hasFocus);
		if (hasFocus) {
			keyboardSeen();
			frame.fullScreen().onWindowFocus();
		}
	}

	@Override
	protected void onPostCreate(Bundle state) {
		super.onPostCreate(state);
		screen.onPostCreate();
		if (state != null && !keyboardOpen) {
			SoftKeyboard.keepClosed(getWindow(),
					findViewById(R.id.main_layout));
		}
		frame.onPostCreate();
		// What was typed into Find stays over a recreation, once the
		// file is open again.
		if (FindBar.wasOpen(state)) {
			editorFragment.whenFindable(code -> findBar().restore(state,
					code, keyboardOpen));
		} else if (state != null && state.getBoolean(CODE_TYPING)) {
			// Android 6 does not bring it back itself.
			editorFragment.whenFindable(CodeView::showKeyboardWhenFocused);
		}
	}

	@NonNull
	@Contract(" -> new")
	private ShaderViewManager.Listener createShaderViewListener() {
		return new ShaderViewManager.Listener() {
			private final View mainCoordinator = findViewById(R.id.main_coordinator);
			// Warnings show once, not again on every run.
			private List<ProjectDiagnostic> shownWarnings = List.of();
			// The bar telling the first of them, while it may be up.
			@Nullable
			private Snackbar warningBar;
			// The warning it tells; the bar goes when it is not reported.
			private ProjectDiagnostic barWarning;
			private final WeatherOffer weatherOffer =
					new WeatherOffer(MainActivity.this);
			// The bar telling it: it stays only while the report holds it.
			private final ErrorBanner errorBanner = new ErrorBanner();
			// Why a world's window stops, while reported, and which reasons
			// were said over the picture alone: told in the code is not
			// told there.
			private final List<ProjectDiagnostic> stops = new ArrayList<>();
			private final Set<Said.Kind> saidOverPicture =
					EnumSet.noneOf(Said.Kind.class);

			@Override
			public void onFramesPerSecond(int fps) {
				if (fps > 0) {
					frame.setFrameRate(fps + " fps");
				} else {
					// No rate without a picture that runs.
					frame.setFrameRate(null);
				}
			}

			@Override
			public void onBuilding(boolean building, boolean opened) {
				frame.setBuilding(building, opened);
			}

			@Override
			public void onDrawnOnChange() {
				frame.setFrameRate(getString(R.string.passes_on_change));
			}

			@Override
			public void onLastPicture(boolean shown) {
				runOnUiThread(() -> {
					editorFragment.setShowsLastPicture(shown);
					if (shown) {
						// It can be filmed; what has the mistake never draws.
						frame.fullScreen().onDrawn();
					}
				});
			}

			@Override
			public void onOrientation(
					@Nullable HostDirective.Orientation orientation) {
				runOnUiThread(() ->
						frame.fullScreen().setOrientation(orientation));
			}

			@Override
			public void onRestarted(boolean undoable) {
				screen.onRestarted(undoable);
			}

			@Override
			public void onRestartHeld() {
				screen.onRestartHeld();
			}

			@Override
			public void onNothingReported() {
				runOnUiThread(() -> {
					screen.forgetErrors();
					frame.fullScreen().setErrors(0);
					frame.setProblems(List.of());
					Message.after(null);
					shownWarnings = List.of();
					stops.clear();
					saidOverPicture.clear();
					lastError = null;
					toldError = null;
					errorBanner.hide();
				});
			}

			// The engine's last report, and what was read after its
			// picture; on the main thread.
			private List<ProjectDiagnostic> engineReport = List.of();
			private List<ProjectDiagnostic> lateWarnings = List.of();
			// Whether those of the last report's build are still to be
			// read: those held are not listed, but neither gone nor new.
			private boolean awaited;

			@Override
			public void onLateWarnings(
					@NonNull List<ProjectDiagnostic> warnings) {
				if (warnings.equals(lateWarnings) && !awaited) {
					return;
				}
				lateWarnings = warnings;
				awaited = false;
				tell(true);
			}

			@Override
			public void onOtherShader() {
				shaderViewManager.forgetWaiting();
				engineReport = List.of();
				lateWarnings = List.of();
				awaited = false;
				stops.clear();
				saidOverPicture.clear();
				toldError = null;
			}

			@Override
			public void onInfoLog(@NonNull List<ProjectDiagnostic> report) {
				runOnUiThread(() -> {
					// Those of the build before may not be of this one.
					boolean failed = ProjectDiagnostic.errorCount(report) > 0;
					if (failed) {
						lateWarnings = List.of();
					}
					awaited = screen.awaitsLateWarnings();
					engineReport = report;
					tell(false);
					if (!failed) {
						screen.onReported();
					}
				});
			}

			// The engine's report and what was read after its picture.
			private void tell(boolean late) {
				var reported = new ArrayList<>(engineReport);
				if (!awaited) {
					reported.addAll(lateWarnings);
				}
				// A report of a build of what was open before is
				// not told, nor does it clear what is open now.
				List<ProjectDiagnostic> infoLog = new ArrayList<>();
				for (var diagnostic : reported) {
					if (screen.isAbout(diagnostic)) {
						infoLog.add(diagnostic);
					}
				}
				if (infoLog.isEmpty() && !reported.isEmpty()) {
					return;
				}
				// Once, before anyone is told: all lead to the same text.
				infoLog = screen.placed(infoLog);
				stops.clear();
				boolean noRoom = false;
				for (var diagnostic : infoLog) {
					Said why = diagnostic.said();
					if (why != null && (why.kind() == Said.Kind.WORLD_NO_ROOM ||
							why.kind() == Said.Kind.WORLD_NOT_READ)) {
						stops.add(diagnostic);
						noRoom |= why.kind() == Said.Kind.WORLD_NO_ROOM;
					}
				}
				// A build takes "no room" back, and its window says it anew.
				// What cannot be read may be read, and then not again: said
				// once a shader.
				if (!noRoom) {
					saidOverPicture.remove(Said.Kind.WORLD_NO_ROOM);
				}
				var read = screen.placed(lateWarnings);
				// A build that failed tells none of them.
				editorFragment.awaitsWarnings(awaited ||
						ProjectDiagnostic.errorCount(infoLog) > 0);
				screen.showErrors(infoLog);
				frame.fullScreen().setErrors(ProjectDiagnostic.errorCount(infoLog));
				ProjectDiagnostic before = lastError;
				lastError = null;
				Runnable tells = null;
				frame.setProblems(infoLog);
				if (editorFragment.hasErrors()) {
					shownWarnings = List.of();
					for (var diagnostic : infoLog) {
						if (diagnostic.severity() ==
								ProjectDiagnostic.Severity.ERROR) {
							lastError = diagnostic;
							break;
						}
					}
					// The build of another file is not of the error
					// the bar tells, whatever time it has left.
					errorBanner.reported(lastError);
					ProjectDiagnostic error = lastError;
					if (error == null || !error.equals(toldError)) {
						toldError = null;
					}
					if (frame.fullScreen().isActive()) {
						// No error is said there, why a world stops is.
						tells = this::onFullScreen;
					} else if (error != null && (late || screen.isTuning()) &&
							error.equals(before)) {
						return;
					} else {
						tells = error == null || toldError != null ? null
								: () -> tellError(error);
					}
				} else {
					errorBanner.reported(null);
					toldError = null;
					weatherOffer.reported(infoLog);
					// One that no longer holds goes at once, as when
					// the permission was allowed while the app was
					// away: hidden, it is not animated out over the
					// picture that runs now.
					if (warningBar != null &&
							!infoLog.contains(barWarning) &&
							!(awaited && read.contains(barWarning))) {
						warningBar.getView().setVisibility(View.GONE);
						warningBar.dismiss();
						warningBar = null;
					}
					var shown = new ArrayList<>(infoLog);
					for (var warning : read) {
						if (awaited && shownWarnings.contains(warning)) {
							shown.add(warning);
						}
					}
					if (frame.fullScreen().isActive()) {
						// Nothing else is said there, so nothing else
						// counts as told.
						var known = new ArrayList<>(shownWarnings);
						known.retainAll(shown);
						shownWarnings = known;
						tells = this::onFullScreen;
					} else if (weatherOffer.isDue(infoLog)) {
						tells = weatherOffer::show;
					} else {
						// One read late does not take the bar of one that
						// still holds.
						ProjectDiagnostic tell = late && warningBar != null &&
								warningBar.isShownOrQueued() &&
								infoLog.contains(barWarning) ? null
								: ProjectDiagnostic.firstToTell(infoLog,
										shownWarnings,
										warning -> WeatherOffer.isOf(warning) ||
												warning.isQuiet(getResources()
														.getBoolean(R.bool.project_mode)) ||
												editorFragment
														.showsErrorMessage(warning));
						if (tell != null) {
							tells = () -> tellWarning(tell, shown);
						} else {
							shownWarnings = shown;
						}
					}
				}
				Message.after(tells);
			}

			@Override
			public void onQualityChanged(float quality) {
				screen.onQualityChanged(quality);
			}

			@Override
			public void onShaderSettled(boolean drew) {
				ShaderEditorApp.preferences.setPendingCrashShaderId(0);
				if (drew) {
					screen.onFrame();
				} else {
					screen.onFailed();
				}
			}

			@Override
			public void onShaderLoading(@Nullable String source) {
				screen.onShaderLoading(source);
			}

			// The window stops under the finger, and the line in the code
			// that says why is away: also as Full screen starts.
			@Override
			public void onFullScreen() {
				ProjectDiagnostic stop = null;
				for (var diagnostic : stops) {
					// Not isUntold: the code, fading out, still shows its
					// mark.
					if (!saidOverPicture.contains(diagnostic.said().kind()) &&
							concernsAScreenSeen(diagnostic)) {
						stop = diagnostic;
						break;
					}
				}
				if (stop == null || !frame.fullScreen().isActive()) {
					return;
				}
				if (warningBar != null) {
					warningBar.dismiss();
				}
				barWarning = stop;
				// Without Details, which lead to the code.
				warningBar = Message.make(MainActivity.this,
						getString(R.string.warning_message,
								SaidWords.line(MainActivity.this, stop)),
						Snackbar.LENGTH_LONG);
				warningBar.show();
				saidOverPicture.add(stop.said().kind());
				var known = new ArrayList<>(shownWarnings);
				known.add(stop);
				shownWarnings = known;
			}

			// Marked by now, of another file or seen by nobody: the next
			// report tells.
			private boolean isUntold(@NonNull ProjectDiagnostic problem) {
				return concernsAScreenSeen(problem) &&
						!editorFragment.showsErrorMessage(problem);
			}

			// Of what is open, and somebody is there to see it.
			private boolean concernsAScreenSeen(
					@NonNull ProjectDiagnostic problem) {
				return getLifecycle().getCurrentState().isAtLeast(
						Lifecycle.State.STARTED) && screen.isAbout(problem);
			}

			private void tellError(@NonNull ProjectDiagnostic error) {
				if (!isUntold(error)) {
					return;
				}
				Snackbar bar = showError(SaidWords.line(MainActivity.this, error));
				if (bar != null) {
					toldError = error;
				}
				errorBanner.show(error, bar == null ? null : () -> {
					bar.getView().setVisibility(View.GONE);
					bar.dismiss();
				});
			}

			private void tellWarning(@NonNull ProjectDiagnostic warning,
					@NonNull List<ProjectDiagnostic> report) {
				if (!isUntold(warning)) {
					return;
				}
				if (warningBar != null) {
					warningBar.dismiss();
				}
				barWarning = warning;
				warningBar = showError(getString(R.string.warning_message,
						SaidWords.line(MainActivity.this, warning)));
				// Without a bar it is not shown: a later report tells.
				if (warningBar != null) {
					shownWarnings = report;
				}
			}

			@Nullable
			private Snackbar showError(String error) {
				// Not over the picture alone, which no touch is taken from.
				if (frame.fullScreen().isActive()) {
					return null;
				}
				Snackbar snackbar = Snackbar.make(mainCoordinator,
								error,
								Snackbar.LENGTH_LONG)
						.setAction(R.string.details,
								v -> editorFragment.showErrors());
				if (!frame.place(snackbar)) {
					return null;
				}
				// Polite stays: it comes by itself, while one types.
				Message.touchable(snackbar);
				snackbar.show();
				return snackbar;
			}
		};
	}

	@NonNull
	@Contract(" -> new")
	private MainMenuManager.EditorActions createEditorActions() {
		return new MainMenuManager.EditorActions() {
			// While a number is tuned, Undo and Redo walk the values
			// tried, and the steps before the bar opened stay.
			@Override
			public void onUndo() {
				TuningBar tuning = findViewById(R.id.tuning_bar);
				if (tuning.isOpen()) {
					tuning.undo();
				} else {
					editorFragment.undo();
				}
			}

			@Override
			public void onRedo() {
				TuningBar tuning = findViewById(R.id.tuning_bar);
				if (tuning.isOpen()) {
					tuning.redo();
				} else {
					editorFragment.redo();
				}
			}

			@Override
			public boolean canUndo() {
				TuningBar tuning = findViewById(R.id.tuning_bar);
				if (tuning.isOpen()) {
					return tuning.canUndo();
				}
				return screen.open().hasText() && editorFragment != null &&
						editorFragment.canUndo();
			}

			@Override
			public boolean canRedo() {
				TuningBar tuning = findViewById(R.id.tuning_bar);
				if (tuning.isOpen()) {
					return tuning.canRedo();
				}
				return screen.open().hasText() && editorFragment != null &&
						editorFragment.canRedo();
			}

			@Override
			public boolean canFind() {
				return screen.open().hasText() && editorFragment.canFind();
			}

			@Override
			public void onFind() {
				find();
			}

			@Override
			public int describes() {
				int action = screen.open().hasText() &&
						editorFragment.canFind()
						? editorFragment.describes() : 0;
				return action == 0 ? 0 : action == R.id.describe
						? R.string.describe : R.string.description_change;
			}

			@Override
			public void onDescribe() {
				editorFragment.describe();
			}

			@Override
			public boolean canGoTo() {
				return screen.open().hasText() &&
						editorFragment.canFind() &&
						editorFragment.canGoTo();
			}

			@Override
			public void onGoTo() {
				screen.showCode();
				editorFragment.goTo();
			}
		};
	}

	// Opens Find over the code.
	private void find() {
		// First: the passes sheet gives the code back.
		screen.showCode();
		CodeView code = editorFragment.findableCode();
		if (code == null) {
			return;
		}
		findBar().open(code);
	}

	@NonNull
	private FindBar findBar() {
		if (findBar == null) {
			findBar = (FindBar) ((ViewStub) findViewById(
					R.id.find_bar_stub)).inflate();
			findBar.setOnOpenChanged(() ->
					findBack.setEnabled(findBar.isOpen()));
			findBar.setHost(new FindBar.Host() {
				@Override
				public boolean hasErrors() {
					return editorFragment.hasProblems();
				}

				@Override
				public void showErrors() {
					editorFragment.showErrors();
				}

				@Override
				public boolean canGoTo() {
					return createEditorActions().canGoTo();
				}

				@Override
				public void goTo() {
					editorFragment.goTo();
				}
			});
		}
		return findBar;
	}

	@NonNull
	@Contract("_ -> new")
	private MainMenuManager.ShaderActions createShaderActions(ExtraKeysManager extraKeysManager) {
		return new MainMenuManager.ShaderActions() {
			@Override
			public void onAddShader() {
				screen.newShader();
			}

			@Override
			public void onSaveShader() {
				screen.open().save(true);
			}

			@Override
			public void onDuplicateShader() {
				screen.saveCopy();
			}

			@Override
			public void onDeleteShader() {
				if (!screen.open().can(OpenItem.Action.DELETE)) {
					return;
				} else if (screen.open().asksToDelete()) {
					screen.delete();
					return;
				}
				new MaterialAlertDialogBuilder(MainActivity.this)
						.setTitle(getString(R.string.delete_shader_title,
								screen.open().getTitle()))
						.setPositiveButton(R.string.delete_shader,
								(dialog, which) -> screen.delete())
						.setNegativeButton(android.R.string.cancel, null)
						.show();
			}

			@Override
			public boolean canFullScreen() {
				return frame.canFullScreen();
			}

			@Override
			public void onFullScreen() {
				if (frame.canFullScreen()) {
					frame.closeTop();
					screen.closeAdjust();
					frame.fullScreen().start();
				}
			}

			@Override
			public void onShareShader() {
				screen.open().share();
			}

			@Override
			public void onUpdateWallpaper() {
				if (screen.open().can(OpenItem.Action.WALLPAPER)) {
					screen.updateWallpaper();
				}
			}

			@Override
			public void onToggleExtraKeys() {
				extraKeysManager.setVisible(ShaderEditorApp.preferences.toggleShowExtraKeys());
			}

			@Override
			public boolean isWallpaper() {
				// What the app stored says what it would show; the mark is
				// for what the system shows.
				return screen.isWallpaper() &&
						ShaderWallpaperService.isActive(MainActivity.this);
			}

			@Nullable
			@Override
			public String wallpaperFrom() {
				return screen.wallpaperFrom();
			}

			@Override
			public boolean offers(@NonNull OpenItem.Action action) {
				return screen.open().offers(action);
			}

			@Override
			public boolean hasText() {
				return screen.open().hasText();
			}
		};
	}

	@NonNull
	@Contract(" -> new")
	private MainMenuManager.NavigationActions createNavigationActions() {
		return new MainMenuManager.NavigationActions() {
			@Override
			public void onAddUniform() {
				screen.addUniform();
			}

			@Override
			public void onLoadSample() {
				screen.showExamples();
			}

			@Override
			public void onShowSettings() {
				navigationManager.goToPreferences();
			}

			@Override
			public void onShowFaq() {
				navigationManager.goToFaq();
			}
		};
	}

	// Pick the live wallpaper if it is not, else say it is set.
	private void showWallpaper() {
		if (ShaderWallpaperService.isAtHome(this)) {
			Message.show(this, R.string.wallpaper_set);
		} else {
			LiveWallpaper.pick(this, false);
		}
	}

	// What a screen asks the activity for, whichever world it is.
	@NonNull
	private ShaderScreen.Host createScreenHost() {
		return new ShaderScreen.Host() {
			@Override
			public void find(@NonNull String word) {
				screen.showCode();
				editorFragment.whenFindable(
						code -> findBar().open(code, word));
			}

			@Override
			public void showWallpaper() {
				MainActivity.this.showWallpaper();
			}

			@Override
			public void projectChanged() {
				frame.changed();
			}

			@Override
			public void clearErrors() {
				MainActivity.this.clearErrors();
			}

			@Override
			public void canGoBack(boolean can) {
				pageBack.setEnabled(can);
			}

			@Override
			public void runText(@NonNull OpenItem open,
					@NonNull ActivityResultLauncher<Intent> preview) {
				MainActivity.this.runText(open, preview);
			}
		};
	}

	// Run the text of a shader of the database.
	private void runText(@NonNull OpenItem open,
			@NonNull ActivityResultLauncher<Intent> preview) {
		String src = editorFragment.getText();
		clearErrors();
		if (ShaderEditorApp.preferences.doesSaveOnRun()) {
			PreviewActivity.renderStatus.reset();
			open.save(false);
		}
		if (ShaderEditorApp.preferences.doesRunInBackground()) {
			shaderViewManager.setShader(src, open.getQuality());
		} else {
			navigationManager.showPreview(src, open.getQuality(), preview);
		}
	}

	// What an earlier run reported is gone, also when this run reports
	// nothing back, as a preview in a new task does.
	private void clearErrors() {
		editorFragment.clearError();
		// Who runs it anew is told anew.
		toldError = null;
		frame.setProblems(List.of());
	}

	private void recoverFromCrashIfNeeded() {
		var preferences = ShaderEditorApp.preferences;
		long shaderId = preferences.getPendingCrashShaderId();
		if (shaderId <= 0) {
			return;
		}
		var shader = dataSource.shader.getShader(shaderId);
		if (shader == null) {
			preferences.setPendingCrashShaderId(0);
			return;
		}
		String recoveredSource = buildCrashRecoverySource(shader.fragmentShader());
		dataSource.shader.updateShader(shaderId, recoveredSource, null, shader.quality());
		preferences.setPendingCrashShaderId(0);
		Message.show(this, R.string.shader_disabled_after_crash);
	}

	@NonNull
	static String buildCrashRecoverySource(@Nullable String source) {
		// A shader that is marked did run, so whatever it looks like, it
		// is wrapped again; only the comment is not repeated.
		if (source != null && source.startsWith(CRASH_RECOVERY_COMMENT)) {
			source = source.substring(CRASH_RECOVERY_COMMENT.length());
		}
		StringBuilder builder = new StringBuilder();
		builder.append(CRASH_RECOVERY_COMMENT);
		builder.append("#if 0\n");
		if (source != null && !source.isEmpty()) {
			builder.append(source);
			if (!source.endsWith("\n")) {
				builder.append('\n');
			}
		}
		builder.append("#endif\n");
		return builder.toString();
	}
}
