package de.markusfisch.android.shadereditor.activity.managers;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.CompoundButton;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.drawerlayout.widget.DrawerLayout;

import com.google.android.material.snackbar.Snackbar;

import java.util.List;
import java.util.Objects;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.view.Motion;
import de.markusfisch.android.shadereditor.widget.CodeSwitch;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.TouchThruDrawerLayout;

/**
 * The frame where the shaders are files: the code up to the status bar, and
 * at the foot one bar that names what is open and becomes the sheet with
 * all that can be done with it. {@link BarFoot} says what stands at the foot
 * when.
 */
public final class BarFrame implements Frame {
	/** What the bar and the tools lead to, but for what the sheet lists. */
	public interface Actions {
		void run();

		/** Let the picture go on that was paused. */
		void play();

		void goToError(@NonNull ProjectDiagnostic problem);

		void showErrors();

		/** The page of a Markdown file, or its text. */
		void toggleCode();

		void fullScreen();

		/** The sheet with the picture's rate, resolution and passes. */
		void showPicture();

		/** The sheet of the bar, with the list, opens. */
		void onSheetOpens();
	}

	private final AppCompatActivity activity;
	private final EditorFragment editorFragment;
	private final ExtraKeysManager extraKeysManager;
	private final ShaderViewManager shaderViewManager;
	private final PagePanel shaders;
	private final ShaderSheet sheet;
	private final CodeLayer code;
	private boolean opaqueText;
	private final BarFoot foot;
	private final FullScreen fullScreen;
	private final SoundSwitch sound;
	private final CodeSwitch codeSwitch;
	// The same at the end of the row at the keyboard.
	private final CodeSwitch keysSwitch;
	private final View statusbar;
	private final BarLine line;
	private Actions actions;
	private Runnable songChanged = () -> {
	};
	private Runnable toggleAdjust = () -> {
	};
	@NonNull
	private CharSequence name = "";
	@Nullable
	private CharSequence tapped;
	// Two projects may have files of one name.
	@Nullable
	private Object shown;
	private boolean waits;
	private boolean paused;
	private List<ProjectDiagnostic> problems = List.of();
	@NonNull
	private BarState state = BarState.NONE;

	private static final long TYPING_RESTS_MS = 500;
	private final Runnable readLater = this::readDescription;

	public BarFrame(@NonNull AppCompatActivity activity,
			@NonNull EditorFragment editorFragment,
			@NonNull ExtraKeysManager extraKeysManager,
			@NonNull ShaderViewManager shaderViewManager) {
		this.activity = activity;
		this.editorFragment = editorFragment;
		this.extraKeysManager = extraKeysManager;
		this.shaderViewManager = shaderViewManager;
		TouchThruDrawerLayout screen = holdScreen(activity);
		statusbar = activity.findViewById(R.id.statusbar);
		activity.findViewById(R.id.toolbar).setVisibility(View.GONE);
		statusbar.setVisibility(View.VISIBLE);
		sheet = new ShaderSheet(activity, new ShaderSheet.Host() {
			@Override
			public void onOpen(boolean open) {
				sound.update();
				if (open) {
					if (actions != null) {
						actions.onSheetOpens();
					}
					sheet.atRest(() -> sheet.content().readSeen(
							sheet::atRest));
					sheet.content().opens(BarFrame.this::changed);
					sheet.content().describe(BarFrame.this::refresh);
				} else {
					// What waited until nobody looks.
					refresh();
				}
			}

			@Override
			public void onFront(boolean sheet) {
				code.setUnder(sheet);
			}

			@Override
			public void onPulled(float part) {
				code.setPulled(part);
				foot.setPulled(part);
			}

			@Override
			public void onMoves(boolean moves) {
				shaderViewManager.yieldTo(moves);
			}

			@Override
			public void onCovered(boolean covered) {
				code.setSheetCovers(covered);
			}

			@Override
			public void onShader() {
				sheet.close();
				if (!fullScreen.isActive() && canFullScreen()) {
					actions.fullScreen();
				}
			}

			@NonNull
			@Override
			public CharSequence sayShader() {
				return activity.getText(fullScreen.isActive()
						? R.string.look_close : R.string.hide_code);
			}
		});
		shaders = new PagePanel(activity, sheet);
		codeSwitch = sheet.bar().findViewById(R.id.bar_code);
		line = new BarLine(sheet, statusbar);
		code = new CodeLayer(editorFragment, shaderViewManager, codeSwitch,
				activity.findViewById(R.id.main_layout), statusbar,
				activity.findViewById(R.id.navbar),
				this::pictureCovered);
		foot = new BarFoot(activity, editorFragment, extraKeysManager, sheet,
				code, this::tapState, () -> toggleAdjust.run());
		fullScreen = new FullScreen(activity, editorFragment, foot,
				this::fullScreenChanged, () -> toggleAdjust.run());
		foot.setFullScreen(fullScreen);
		View inSheet = sheet.page().find(R.id.sheet_sound);
		sound = new SoundSwitch(activity, shaderViewManager, fullScreen,
				(CompoundButton) inSheet, new SoundSwitch.Host() {
			@Override
			public boolean isRunning() {
				return !paused && !waits &&
						ProjectDiagnostic.errorCount(problems) == 0;
			}

			@Override
			public void setThere(boolean there) {
				sheet.atRest(() -> inSheet.setVisibility(
						there ? View.VISIBLE : View.GONE));
				songChanged.run();
			}

			@NonNull
			@Override
			public SoundOffer offer() {
				return foot.sound();
			}

			@Override
			public void offerChanged() {
				foot.update();
			}
		});
		fullScreen.filming().setBefore(sound::toChosen);
		extraKeysManager.setName(sheet.bar().findViewById(R.id.bar_names));
		codeSwitch.setOnClickListener(v -> tapCode());
		keysSwitch = activity.findViewById(R.id.tool_code_switch);
		keysSwitch.setOnClickListener(v -> tapCode());
		sheet.bar().findViewById(R.id.bar_shaders).setOnClickListener(
				v -> {
					if (sheet.isListBeside()) {
						sheet.close();
					} else {
						openShaders();
					}
				});
		screen.setTouchThru(() -> editorFragment.isPictureBare() ||
				fullScreen.isActive());
		shaderViewManager.setOnPictureListener(this::showSwitch);
		shaderViewManager.setOnQualityListener(
				extraKeysManager.picture()::setResolution);
		// Closed, the sheet asks as its list is opened.
		editorFragment.setOnRead(() -> {
			if (sheet.isOpen()) {
				sheet.atRest(sheet.content()::showActs);
			}
		});
		editorFragment.setOnCodeShownListener(shown -> {
			code.limit(!shown && Motion.animates(statusbar));
			foot.update();
		});
	}

	/** Take what the bar and the tools do, once the screen is made. */
	public void setUp(@NonNull Actions actions,
			@NonNull MainMenuManager.EditorActions edits,
			@NonNull Runnable add, @NonNull SheetContent.Subject subject) {
		this.actions = actions;
		extraKeysManager.picture().keepPlace();
		extraKeysManager.picture().setOnClickListener(
				v -> actions.showPicture());
		extraKeysManager.setHost(edits, add, code::hasFocus);
		sheet.content().setSubject(subject);
		sheet.content().setOnSeen(before -> extraKeysManager.showLast(
				before != null ? SheetContent.nameOf(before) : null,
				() -> subject.open(before)));
		// The drawer registered before.
		sheet.registerBack();
		changed();
	}

	@Override
	public void setStoredPicture(@Nullable Bitmap picture) {
		sheet.setPicture(picture);
	}

	@Override
	public void setOpaqueText(boolean opaque) {
		opaqueText = opaque;
		ground();
	}

	// A Markdown page stands on an opaque ground, whatever the shader does
	// with its file's text.
	private void ground() {
		code.setOpaque(opaqueText || editorFragment.hasPage() &&
				!editorFragment.isCodeVisible());
	}

	@Override
	public void changed() {
		refresh();
		describe();
	}

	private void refresh() {
		sheet.atRest(() -> sheet.content().refresh(sheet.isOpen()));
	}

	// Only while it is seen: a file that changes is read again.
	private void describe() {
		if (sheet.isOpen()) {
			readDescription();
		}
	}

	@Override
	public void openedChanged() {
		sheet.atRest(() -> sheet.content().readSeen(sheet::atRest));
	}

	@Override
	public void namesRead() {
		sheet.atRest(() -> sheet.content().nameSeen());
		describe();
	}

	@Override
	public void drawn() {
		if (sheet.isOpen()) {
			sheet.content().opens(this::changed);
			changed();
		}
	}

	private void readDescription() {
		sheet.content().describe(this::refresh);
	}

	@Override
	public void textChanged() {
		extraKeysManager.tools().textChanged();
		// Unseen, once the typing rests: the line has its place when the
		// sheet opens.
		statusbar.removeCallbacks(readLater);
		if (sheet.isOpen()) {
			readDescription();
		} else {
			statusbar.postDelayed(readLater, TYPING_RESTS_MS);
		}
	}

	/** Return what holds the list of all shaders. */
	@NonNull
	PagePanel shaders() {
		return shaders;
	}

	private void pictureCovered(boolean covered) {
		line.setUnseen(covered);
		sound.setCovered(covered);
		foot.setPictureCovered(covered);
	}

	/** The screen goes out of sight, or is made again where it turns. */
	void leave(boolean turns) {
		sound.leave(turns);
	}

	/** Open the list of all shaders. */
	public void openShaders() {
		overCode(shaders::open);
	}

	/** Run what shows something over the code: Full screen ends first. */
	public void overCode(@NonNull Runnable shows) {
		fullScreen.end();
		shows.run();
	}

	/** Close the open sheet. */
	public void closeSheet() {
		sheet.close();
	}

	public boolean isSheetOpen() {
		return sheet.isOpen();
	}

	@Override
	public boolean isCodeCovered() {
		return foot.covered();
	}

	@Override
	public boolean isCodeInFront() {
		return code.isInFront();
	}

	private void tapCode() {
		if (sheet.isOpen()) {
			// From the list: to the code, or the shader as it was.
			sheet.close();
		} else if (fullScreen.isActive()) {
			fullScreen.end();
		} else {
			actions.fullScreen();
		}
	}

	private void tapState() {
		BarState now = state;
		if (sheet.isOpen()) {
			sheet.close();
		}
		if (fullScreen.isActive() && (now.kind() == BarState.Kind.FAILS ||
				now.kind() == BarState.Kind.WARNS)) {
			fullScreen.end();
		}
		switch (now.kind()) {
			case WAITS -> actions.run();
			case PAUSED -> actions.play();
			case TEXT, PAGE -> actions.toggleCode();
			case FAILS, WARNS -> {
				if (now.goesToLine()) {
					actions.goToError(now.first());
				} else {
					actions.showErrors();
				}
			}
			default -> {
			}
		}
	}

	private void showState() {
		Boolean page = editorFragment.hasPage()
				? !editorFragment.isCodeVisible()
				: null;
		// Beside the name of a shader tapped, nothing of the one still open.
		state = tapped != null ? BarState.NONE
				: BarState.of(page, waits, paused, problems);
		if (state.first() != null) {
			state = state.of(editorFragment.isOfAnotherFile(state.first()));
		}
		foot.showState(state, !line.hasRate() &&
				(state.kind() == BarState.Kind.FAILS ||
						state.kind() == BarState.Kind.WAITS));
		// Beside a page the state place is taken by the way to its other
		// side; its errors are said under the name.
		line.setState(state.kind() == BarState.Kind.FAILS || tapped == null &&
				page != null && ProjectDiagnostic.errorCount(problems) > 0,
				tapped == null && paused);
		showSwitch();
	}

	private void showSwitch() {
		sound.update();
		codeSwitch.setEnabled(fullScreen.isActive() || canFullScreen());
		keysSwitch.setEnabled(codeSwitch.isEnabled());
		extraKeysManager.picture().setWanted(canFullScreen() &&
				!editorFragment.hasPage());
	}

	@Override
	public void setRunsElsewhere(@Nullable String file) {
		line.setRunsElsewhere(file);
	}

	@Override
	public void showOpen(@Nullable CharSequence name,
			@Nullable CharSequence own, @NonNull List<String> shorter,
			boolean unsaved) {
		CharSequence now = name != null ? name : "";
		line.setOwn(own, unsaved);
		if (!now.toString().contentEquals(this.name)) {
			this.name = now;
			// With the actions below, also while the sheet moves.
			sheet.setName(this.name);
			nameBar();
		}
		Object id = sheet.content().id();
		if (!Objects.equals(id, shown)) {
			shown = id;
			extraKeysManager.tools().textChanged();
			sheet.content().readSeen(sheet::atRest);
			// Before the sheet opens, so that nothing on it moves then.
			// Another file's line goes at once, and its actions.
			sheet.content().refresh(sheet.isOpen());
			readDescription();
		}
		showState();
	}

	@Override
	public void showTapped(@Nullable CharSequence name) {
		tapped = name;
		line.setTapped(name != null);
		extraKeysManager.setNamesAnother(name != null);
		nameBar();
		showState();
	}

	// The bar names what is tapped from the tap on; the sheet, whose
	// actions take the open file, goes on naming that one. Also while the
	// sheet moves: it closes over the new code, with the bar in sight.
	private void nameBar() {
		sheet.setBarName(barName());
	}

	@NonNull
	private CharSequence barName() {
		return tapped != null ? tapped : name;
	}

	@Override
	public void setFrameRate(@Nullable String frameRate) {
		statusbar.post(() -> {
			boolean ran = line.hasRate();
			line.setRate(frameRate);
			extraKeysManager.picture().setRate(frameRate);
			if (ran != (frameRate != null)) {
				showState();
			}
			fullScreen.setRate(frameRate);
		});
	}

	@Override
	public void setBuilding(boolean building, boolean opened) {
		line.setBuilding(building);
		if (building && opened && !line.isUnseen()) {
			// With the name, which may have changed at the tap.
			statusbar.announceForAccessibility(barName() + ", " +
					activity.getString(R.string.tuning_building));
		}
	}

	@Override
	public void showNotice(@NonNull CharSequence text, long millis) {
		line.say(text, millis);
	}

	@Override
	public void setProblems(@NonNull List<ProjectDiagnostic> problems) {
		this.problems = problems;
		showState();
	}

	@Override
	public void setWaits(boolean waits) {
		if (waits != this.waits) {
			this.waits = waits;
			showState();
		}
	}

	// The state says it already where the tools or the open sheet are.
	@Override
	public boolean place(@NonNull Snackbar problem) {
		if (sheet.isOpen() || !foot.hasBar()) {
			return false;
		}
		Message.follow(problem, activity);
		return true;
	}

	@Override
	public void setOnAdjust(@NonNull Runnable adjusts) {
		toggleAdjust = adjusts;
	}

	@Override
	public void setOnSong(@NonNull Runnable changed) {
		songChanged = changed;
	}

	@Override
	public void playSongFrom(double micros) {
		sound.playFrom(micros);
	}

	@Nullable
	@Override
	public String filmSays() {
		return sound.filmSays();
	}

	@Override
	public void setAdjust(boolean wanted, boolean awaited, boolean open,
			boolean changed) {
		extraKeysManager.setAdjusting(open);
		foot.setAdjust(wanted, awaited, open, changed);
		fullScreen.setAdjusting(open);
		fullScreen.setAdjusts(wanted && !awaited);
	}

	@Override
	public void setTried(@Nullable String tried) {
		line.setTried(tried);
	}

	@Override
	public void setTuning(boolean on) {
		foot.setTuning(on);
		sound.update();
	}

	@Override
	public void setPicture(boolean passShown, int passes, boolean paused) {
		this.paused = paused;
		extraKeysManager.picture().setPaused(paused);
		shaderViewManager.setPasses(passes > 1 ? passes : 0, true);
		showState();
		changed();
	}

	@Override
	public void setShown(@Nullable String output) {
		extraKeysManager.picture().setShown(output);
	}

	@Override
	public void setSheet(boolean open) {
		foot.setPasses(open);
		sound.update();
	}

	@Override
	public void setPage(@Nullable EditorFragment.Page page) {
		editorFragment.setPage(page);
		ground();
		extraKeysManager.setCovered(page != null &&
				!editorFragment.isCodeVisible());
		showState();
	}

	@Override
	public void toggleCodeVisibility() {
		boolean isVisible = editorFragment.toggleCode();
		extraKeysManager.setVisible(!isVisible &&
				ShaderEditorApp.preferences.showExtraKeys());
		if (editorFragment.hasPage()) {
			extraKeysManager.setCovered(isVisible);
		}
		ground();
		showState();
	}

	@Override
	public void toPreferences() {
		boolean runInBackground =
				ShaderEditorApp.preferences.doesRunInBackground();
		shaderViewManager.setVisibility(runInBackground);
		if (!runInBackground && !editorFragment.isCodeVisible() &&
				!editorFragment.hasPage()) {
			toggleCodeVisibility();
		}
		extraKeysManager.updateVisibility();
		editorFragment.setShowLineNumbers(
				ShaderEditorApp.preferences.showLineNumbers());
		code.limit(false);
		showState();
		changed();
	}

	@Override
	public void onPostCreate() {
		sheet.restore();
		foot.update();
	}

	@Override
	public void closeTop() {
		sheet.close();
	}

	@Override
	public boolean canFullScreen() {
		return FullScreenRules.offered(shaderViewManager.showsPicture(),
				editorFragment.isCovered());
	}

	@NonNull
	@Override
	public FullScreen fullScreen() {
		return fullScreen;
	}

	private void fullScreenChanged() {
		foot.update();
		showSwitch();
	}

	// The layout that holds the old drawer moves out from under the toolbar
	// and holds the whole screen but the picture behind it: what nobody takes
	// ends there, or goes through to the shader.
	@NonNull
	private static TouchThruDrawerLayout holdScreen(
			@NonNull AppCompatActivity activity) {
		TouchThruDrawerLayout holder = activity.findViewById(
				R.id.drawer_layout);
		View content = activity.findViewById(R.id.content_frame);
		ViewGroup column = (ViewGroup) holder.getParent();
		int index = column.indexOfChild(holder);
		holder.removeAllViews();
		column.removeView(holder);
		column.addView(content, index, holder.getLayoutParams());
		View screen = activity.findViewById(R.id.main_coordinator);
		ViewGroup root = (ViewGroup) screen.getParent();
		ViewGroup.LayoutParams params = screen.getLayoutParams();
		index = root.indexOfChild(screen);
		root.removeView(screen);
		holder.addView(screen, new DrawerLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.MATCH_PARENT));
		root.addView(holder, index, params);
		clearSystemBars(activity);
		return holder;
	}

	// Nothing translucent of the system's may lie over the page, so the app
	// draws the bars' backgrounds itself, as from Android 15.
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
}
