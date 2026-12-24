package de.markusfisch.android.shadereditor.activity;

import android.app.WallpaperManager;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewStub;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.OnBackPressedDispatcher;
import androidx.activity.result.ActivityResultLauncher;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;

import org.jetbrains.annotations.Contract;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.managers.DatabaseScreen;
import de.markusfisch.android.shadereditor.activity.managers.ErrorBanner;
import de.markusfisch.android.shadereditor.activity.managers.ExtraKeysManager;
import de.markusfisch.android.shadereditor.activity.managers.LibraryScreen;
import de.markusfisch.android.shadereditor.activity.managers.MainMenuManager;
import de.markusfisch.android.shadereditor.activity.managers.NavigationManager;
import de.markusfisch.android.shadereditor.activity.managers.OpenItem;
import de.markusfisch.android.shadereditor.activity.managers.ShaderScreen;
import de.markusfisch.android.shadereditor.activity.managers.ShaderViewManager;
import de.markusfisch.android.shadereditor.activity.managers.UIManager;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.database.DataSource;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.service.ShaderWallpaperService;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.view.SystemBarMetrics;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.FindBar;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.TuningBar;

public class MainActivity extends AppCompatActivity {
	private static final String TOOLBAR_TITLE = "toolbar_title";
	private static final String CODE_TYPING = "code_typing";
	private static final String KEYBOARD_OPEN = "keyboard_open";
	private static final String CRASH_RECOVERY_COMMENT = """
			// Shader Editor disabled this shader because it caused a crash while loading.
			// Fix the shader and remove the #if 0 wrapper to re-enable it.
			""";

	private EditorFragment editorFragment;
	private UIManager uiManager;
	private ShaderViewManager shaderViewManager;
	private ExtraKeysManager extraKeysManager;
	private NavigationManager navigationManager;
	// The world this screen is in: rows of the database, or files.
	private ShaderScreen screen;
	// Find in the toolbar's place, made the first time it opens.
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

	// The first error of the last result. While a number is tuned the code
	// is hidden and every step is built again: the same error is not shown
	// again then.
	@Nullable
	private ProjectDiagnostic lastError;

	@Override
	protected void onCreate(@Nullable Bundle state) {
		super.onCreate(state);
		keyboardOpen = state != null && state.getBoolean(KEYBOARD_OPEN);
		SoftKeyboard.setReturning(getWindow(), keyboardOpen);
		getWindow().getDecorView().getViewTreeObserver()
				.addOnGlobalLayoutListener(this::keyboardSeen);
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
		uiManager = new UIManager(this,
				editorFragment,
				extraKeysManager,
				shaderViewManager);
		MainMenuManager.ShaderActions shaderActions =
				createShaderActions(extraKeysManager);
		// The one place that decides which world this screen is in.
		screen = getResources().getBoolean(R.bool.project_mode)
				? new LibraryScreen(this, editorFragment, uiManager,
						shaderViewManager, extraKeysManager,
						navigationManager, dataSource,
						new ViewModelProvider(this, ScreenModel.FACTORY)
								.get(ScreenModel.class),
						shaderViewListener, createScreenHost())
				: new DatabaseScreen(this, editorFragment, uiManager,
						shaderViewManager, navigationManager, dataSource,
						shaderViewListener, createScreenHost());

		MainMenuManager mainMenuManager = new MainMenuManager(
				this,
				createEditorActions(),
				shaderActions,
				createNavigationActions(), uiManager);

		uiManager.setupToolbar(mainMenuManager::show,
				v -> screen.run(),
				v -> {
					screen.toggleCode();
					uiManager.announceCodeButton();
				},
				v -> editorFragment.showErrors());

		screen.start(state, getIntent());
		// After every callback of the screen, which Back asks first
		// otherwise.
		uiManager.fullScreen().registerBack();
		uiManager.fullScreen().setOnShowError(this::showFirstError);
		uiManager.fullScreen().restore();

		editorFragment.setOnEditPausedListener(text ->
				screen.onEditPaused(text));
		editorFragment.setOnTextModifiedListener(() -> {
			screen.onTextModified();
			screen.open().onTextModified();
		});
		editorFragment.setCodeCompletionListener(extraKeysManager::setCompletions);
		editorFragment.setOnSignatureListener(extraKeysManager::setSignature);
		editorFragment.setOnNameListener(extraKeysManager::showName);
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

	// From Full screen's bar: to the line of the first error in the code.
	private void showFirstError() {
		screen.showCode();
		if (lastError != null) {
			editorFragment.onErrorChosen(lastError.file(), lastError.line());
		}
	}

	// A touch on the code closes the row of the shader's name; one on the
	// picture is the shader's, and the touch goes on as it was.
	@Override
	public boolean dispatchTouchEvent(MotionEvent event) {
		SoftKeyboard.userWentOn(getWindow(), event.getDownTime());
		screen.onTouch(event, editorFragment.isCodeShown());
		return super.dispatchTouchEvent(event);
	}

	// Ctrl+F finds, Ctrl+H replaces, Ctrl+G goes to, Ctrl+S saves, as the
	// menu does.
	@Override
	public boolean onKeyShortcut(int keyCode, KeyEvent event) {
		// Nothing of the code is in sight, and none of it is shown.
		if (!uiManager.fullScreen().isActive() && event.isCtrlPressed() &&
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
		if (escape && uiManager.fullScreen().isActive()) {
			uiManager.fullScreen().back(true);
			return true;
		}
		// Before the code, which types a tab.
		boolean before = event.getKeyCode() == KeyEvent.KEYCODE_TAB &&
				event.isCtrlPressed() &&
				event.getAction() == KeyEvent.ACTION_DOWN &&
				!uiManager.fullScreen().isActive();
		// A key held down goes there once. The panel of controls closes as
		// Done closes it.
		return before && (event.getRepeatCount() > 0 ||
				screen.toFileBefore()) ||
				escape && screen.closeAdjust() ||
				escape && !screen.isTuning() && closeTopmost() ||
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
		state.putCharSequence(TOOLBAR_TITLE, uiManager.getToolbarTitle());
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
		uiManager.updateUiToPreferences();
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
		uiManager.fullScreen().end();
		screen.onNewIntent(intent);
	}

	@Override
	public void onWindowFocusChanged(boolean hasFocus) {
		super.onWindowFocusChanged(hasFocus);
		if (hasFocus) {
			keyboardSeen();
			uiManager.fullScreen().onWindowFocus();
		}
	}

	@Override
	protected void onPostCreate(Bundle state) {
		// Activity.onPostCreate() sets the toolbar to the activity label,
		// which would replace a title set in onCreate(), for example the
		// name of an opened file.
		CharSequence title = state != null
				? state.getCharSequence(TOOLBAR_TITLE)
				: uiManager.getToolbarTitle();
		super.onPostCreate(state);
		uiManager.setToolbarTitle(title, screen.open().getSubtitle(),
				screen.open().getShorterSubtitles(),
				screen.open().isModified());
		screen.onPostCreate();
		if (state != null && !keyboardOpen) {
			SoftKeyboard.keepClosed(getWindow());
		}
		if (uiManager.drawerToggle != null) {
			uiManager.drawerToggle.syncState();
		}
		// What was typed into Find stays over a recreation, once the
		// file is open again.
		if (FindBar.wasOpen(state)) {
			editorFragment.whenFindable(code -> findBar().restore(state,
					code, findViewById(R.id.toolbar), keyboardOpen));
		} else if (state != null && state.getBoolean(CODE_TYPING)) {
			// Android 6 does not bring it back itself.
			editorFragment.whenFindable(CodeView::showKeyboardWhenFocused);
		}
	}

	@NonNull
	@Contract(" -> new")
	private ShaderViewManager.Listener createShaderViewListener() {
		return new ShaderViewManager.Listener() {
			private final MaterialButton showErrors = findViewById(R.id.show_errors);
			private final View mainCoordinator = findViewById(R.id.main_coordinator);
			// Warnings show once, not again on every run.
			private List<ProjectDiagnostic> shownWarnings = List.of();
			// The bar telling the first of them, while it may be up.
			@Nullable
			private Snackbar warningBar;
			// The warning it tells; the bar goes when it is not reported.
			private ProjectDiagnostic barWarning;
			// The bar telling it: it stays only while the report holds it.
			private final ErrorBanner errorBanner = new ErrorBanner();
			// A new icon is a new drawable and a layout: only on a change.
			private int shownIcon;

			@Override
			public void onFramesPerSecond(int fps) {
				if (fps > 0) {
					uiManager.setFrameRate(fps + " fps");
				} else {
					// No rate without a picture that runs.
					uiManager.setFrameRate(null);
				}
			}

			@Override
			public void onDrawnOnChange() {
				uiManager.setFrameRate(getString(R.string.passes_on_change));
			}

			@Override
			public void onLastPicture(boolean shown) {
				runOnUiThread(() -> editorFragment.setShowsLastPicture(shown));
			}

			@Override
			public void onOrientation(
					@Nullable HostDirective.Orientation orientation) {
				runOnUiThread(() ->
						uiManager.fullScreen().setOrientation(orientation));
			}

			@Override
			public void onNothingReported() {
				runOnUiThread(() -> {
					screen.forgetErrors();
					uiManager.fullScreen().setErrors(0);
					showErrors.setVisibility(View.GONE);
					shownWarnings = List.of();
					lastError = null;
					errorBanner.hide();
				});
			}

			@Override
			public void onInfoLog(@NonNull List<ProjectDiagnostic> reported) {
				runOnUiThread(() -> {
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
					screen.showErrors(infoLog);
					uiManager.fullScreen().setErrors(ProjectDiagnostic.errorCount(infoLog));
					ProjectDiagnostic before = lastError;
					lastError = null;
					showErrors.setVisibility(infoLog.isEmpty()
							? View.GONE
							: View.VISIBLE);
					int icon = editorFragment.hasErrors()
							? R.drawable.ic_error
							: R.drawable.ic_warning;
					if (icon != shownIcon) {
						shownIcon = icon;
						showErrors.setIconResource(icon);
					}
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
						if (lastError != null &&
								!editorFragment.showsErrorMessage(lastError) &&
								!(screen.isTuning() &&
										lastError.equals(before))) {
							Snackbar bar = showError(lastError.toString());
							errorBanner.show(lastError, bar == null
									? null
									: () -> {
										bar.getView()
												.setVisibility(View.GONE);
										bar.dismiss();
									});
						}
					} else {
						errorBanner.reported(null);
						// One that no longer holds goes at once, as when
						// the permission was allowed while the app was
						// away: hidden, it is not animated out over the
						// picture that runs now.
						if (warningBar != null &&
								!infoLog.contains(barWarning)) {
							warningBar.getView().setVisibility(View.GONE);
							warningBar.dismiss();
							warningBar = null;
						}
						ProjectDiagnostic tell =
								ProjectDiagnostic.firstToTell(infoLog,
										shownWarnings,
										editorFragment::showsErrorMessage);
						shownWarnings = infoLog;
						if (tell != null) {
							if (warningBar != null) {
								warningBar.dismiss();
							}
							barWarning = tell;
							warningBar = showError(getString(
									R.string.warning_message,
									tell.toString()));
						}
					}
				});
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

			@Nullable
			private Snackbar showError(String error) {
				// Not over the few lines of code left while the toolbar
				// steps aside: the code marks the error, and the error
				// button is back with the toolbar.
				// Nor over the picture alone, which no touch is taken from.
				if (uiManager.areTopBarsAside() || Message.isHeld() ||
						uiManager.fullScreen().isActive()) {
					return null;
				}
				Snackbar snackbar = Snackbar.make(mainCoordinator,
								error,
								Snackbar.LENGTH_LONG)
						.setAction(R.string.details,
								v -> editorFragment.showErrors());
				moveSnackBarUnderActionBar(snackbar.getView());
				// Polite stays: it comes by itself, while one types.
				Message.touchable(snackbar);
				snackbar.show();
				return snackbar;
			}

			private void moveSnackBarUnderActionBar(View snackbarView) {
				if (snackbarView == null) {
					return;
				}

				ViewGroup.LayoutParams layoutParams =
						snackbarView.getLayoutParams();
				if (!(layoutParams instanceof
						CoordinatorLayout.LayoutParams params)) {
					return;
				}

				// The toolbar stays free: its buttons lead to the error.
				params.gravity = Gravity.TOP;
				params.topMargin = findViewById(R.id.top_bars).getBottom();
				snackbarView.setLayoutParams(params);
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
		findBar().open(code, findViewById(R.id.toolbar));
	}

	@NonNull
	private FindBar findBar() {
		if (findBar == null) {
			findBar = (FindBar) ((ViewStub) findViewById(
					R.id.find_bar_stub)).inflate();
			findBar.setOnOpenChanged(() ->
					findBack.setEnabled(findBar.isOpen()));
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
				return uiManager.canFullScreen();
			}

			@Override
			public void onFullScreen() {
				if (uiManager.canFullScreen()) {
					uiManager.closeSteps();
					screen.closeAdjust();
					uiManager.fullScreen().start();
				}
			}

			@Override
			public boolean canSaveState() {
				return screen.canSaveState();
			}

			@Override
			public void onSaveState() {
				screen.saveState();
			}

			@Override
			public void onShareShader() {
				screen.open().share();
			}

			@Nullable
			@Override
			public String aboutName() {
				return screen.aboutName();
			}

			@Override
			public void onAbout() {
				screen.about();
			}

			@Override
			public void onUpdateWallpaper() {
				if (screen.open().can(OpenItem.Action.WALLPAPER)) {
					screen.updateWallpaper();
				}
			}

			@Override
			public void onRunThisFile() {
				screen.open().runThisFile();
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
		int messageId = R.string.wallpaper_set;
		if (!WallpaperManager.getInstance(this).isWallpaperSupported()) {
			messageId = R.string.cannot_set_wallpaper;
		} else if (!ShaderWallpaperService.isActive(this)) {
			Intent intent = new Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
					.putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
							new ComponentName(this, ShaderWallpaperService.class));
			try {
				startActivity(intent);
				return;
			} catch (Exception e) {
				messageId = R.string.pick_live_wallpaper_manually;
			}
		}
		Message.show(this, messageId);
	}

	// What a screen asks the activity for, whichever world it is.
	@NonNull
	private ShaderScreen.Host createScreenHost() {
		return new ShaderScreen.Host() {
			@Override
			public void showWallpaper() {
				MainActivity.this.showWallpaper();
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
		findViewById(R.id.show_errors).setVisibility(View.GONE);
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
