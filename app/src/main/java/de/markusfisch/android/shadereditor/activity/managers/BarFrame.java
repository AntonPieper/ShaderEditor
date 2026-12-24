package de.markusfisch.android.shadereditor.activity.managers;

import android.graphics.Bitmap;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;

import com.google.android.material.snackbar.Snackbar;

import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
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
	}

	private final AppCompatActivity activity;
	private final EditorFragment editorFragment;
	private final ExtraKeysManager extraKeysManager;
	private final ShaderViewManager shaderViewManager;
	private final TouchThruDrawerLayout drawerLayout;
	private final ShaderSheet sheet;
	private final PictureBehind behind;
	private final BarFoot foot;
	private final FullScreen fullScreen;
	private final View pictureButton;
	private final View statusbar;
	private final BarLine line;
	private Actions actions;
	private Runnable toggleAdjust = () -> {
	};
	@NonNull
	private CharSequence name = "";
	private boolean waits;
	private boolean paused;
	private List<ProjectDiagnostic> problems = List.of();
	@NonNull
	private BarState state = BarState.NONE;

	public BarFrame(@NonNull AppCompatActivity activity,
			@NonNull EditorFragment editorFragment,
			@NonNull ExtraKeysManager extraKeysManager,
			@NonNull ShaderViewManager shaderViewManager) {
		this.activity = activity;
		this.editorFragment = editorFragment;
		this.extraKeysManager = extraKeysManager;
		this.shaderViewManager = shaderViewManager;
		drawerLayout = activity.findViewById(R.id.drawer_layout);
		statusbar = activity.findViewById(R.id.statusbar);
		activity.findViewById(R.id.toolbar).setVisibility(View.GONE);
		statusbar.setVisibility(View.VISIBLE);
		sheet = new ShaderSheet(activity, new ShaderSheet.Host() {
			@Override
			public void onOpen(boolean open) {
				if (open) {
					sheet.atRest(BarFrame.this::readSeen);
				}
			}

			@Override
			public void onStands(boolean stands) {
				behind.setStands(stands);
			}

			@Override
			public void onPicture() {
				sheet.close();
				if (!fullScreen.isActive()) {
					tapPicture();
				}
			}
		});
		behind = new PictureBehind(editorFragment, shaderViewManager, sheet,
				statusbar);
		line = new BarLine(sheet, statusbar);
		foot = new BarFoot(activity, editorFragment, sheet,
				this::tapState, this::tapAdjust);
		fullScreen = new FullScreen(activity, editorFragment, foot,
				this::fullScreenChanged, this::tapAdjust);
		foot.setFullScreen(fullScreen);
		pictureButton = sheet.bar().findViewById(R.id.bar_picture);
		pictureButton.setOnClickListener(v -> tapPicture());
		sheet.bar().findViewById(R.id.bar_shaders).setOnClickListener(
				v -> openShaders());
		drawerLayout.setTouchThru(() -> editorFragment.isPictureBare() ||
				fullScreen.isActive());
		shaderViewManager.setOnPictureListener(this::showPicture);
		editorFragment.setOnCodeShownListener(shown -> {
			behind.limit(!shown && sheet.animates());
			foot.update();
		});
	}

	/** Take what the bar and the tools do, once the screen is made. */
	public void setUp(@NonNull Actions actions,
			@NonNull MainMenuManager.EditorActions edits,
			@NonNull Runnable add, @NonNull SheetContent.Subject subject) {
		this.actions = actions;
		foot.setUp(edits, add);
		sheet.content().setSubject(subject);
		changed();
	}

	@Override
	public void setStoredPicture(@Nullable Bitmap picture) {
		sheet.setPicture(picture);
	}

	@Override
	public void changed() {
		sheet.atRest(() -> sheet.content().refresh());
	}

	private void readSeen() {
		sheet.content().readSeen(sheet::atRest);
	}

	@Override
	public void textChanged() {
		foot.showTools();
	}

	/** Open the drawer, over the code: in Full screen that ends first. */
	public void openShaders() {
		fullScreen.end();
		drawerLayout.openDrawer(GravityCompat.START);
	}

	private void tapPicture() {
		if (fullScreen.isActive()) {
			fullScreen.end();
		} else if (failsUndrawn()) {
			tapState();
		} else {
			if (state.kind() == BarState.Kind.WAITS && !line.hasRate()) {
				actions.run();
			}
			actions.fullScreen();
		}
	}

	private boolean failsUndrawn() {
		return state.kind() == BarState.Kind.FAILS && !line.hasRate();
	}

	private void tapState() {
		BarState now = state;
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

	private void tapAdjust() {
		toggleAdjust.run();
	}

	private void showState() {
		Boolean page = editorFragment.hasPage()
				? !editorFragment.isCodeVisible()
				: null;
		state = BarState.of(page, waits, paused, problems);
		foot.showState(state);
		line.setState(state.kind() == BarState.Kind.FAILS, paused);
		showPicture();
	}

	// What the picture is tapped for, as its sign says.
	private void showPicture() {
		boolean alone = fullScreen.isActive();
		boolean can = canFullScreen();
		int sign = R.drawable.ic_fullscreen;
		int named = R.string.full_screen;
		if (alone) {
			sign = R.drawable.ic_code;
			named = R.string.full_screen_end;
		} else if (failsUndrawn()) {
			sign = R.drawable.ic_error;
			named = R.string.show_errors;
		} else if (state.kind() == BarState.Kind.WAITS && !line.hasRate()) {
			sign = R.drawable.ic_play_arrow;
			named = R.string.run_code;
		}
		sheet.picture().setSign(sign, alone);
		pictureButton.setContentDescription(activity.getText(named));
		pictureButton.setEnabled(can || alone || failsUndrawn() ||
				state.kind() == BarState.Kind.WAITS);
	}

	@Override
	public void showOpen(@Nullable CharSequence name,
			@Nullable CharSequence own, @NonNull List<String> shorter,
			boolean unsaved) {
		CharSequence now = name != null ? name : "";
		line.setOwn(own);
		if (!now.toString().contentEquals(this.name)) {
			this.name = now;
			sheet.atRest(() -> sheet.setName(this.name));
			readSeen();
		}
		showState();
	}

	@Override
	public void setFrameRate(@Nullable String frameRate) {
		statusbar.post(() -> {
			boolean ran = line.hasRate();
			line.setRate(frameRate);
			if (ran != (frameRate != null)) {
				showPicture();
			}
			fullScreen.setRate(frameRate);
		});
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
		problem.setAnchorView(R.id.bar_room);
		return true;
	}

	@Override
	public void setOnAdjust(@NonNull Runnable adjusts) {
		toggleAdjust = adjusts;
	}

	@Override
	public void setAdjust(boolean wanted, boolean open, boolean changed) {
		extraKeysManager.setAdjusting(open);
		foot.setAdjust(wanted, open, changed);
		fullScreen.setAdjusting(open);
	}

	@Override
	public void setTuning(boolean on) {
		foot.setTuning(on);
	}

	@Override
	public void setPicture(boolean passShown, int passes, boolean paused) {
		this.paused = paused;
		shaderViewManager.setPasses(passes > 1 ? passes : 0, true);
		showState();
		changed();
	}

	@Override
	public void setSheet(boolean open) {
		foot.setPasses(open);
	}

	@Override
	public void setPage(@Nullable EditorFragment.Page page) {
		editorFragment.setPage(page);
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
		behind.limit(false);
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
		drawerLayout.closeDrawers();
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

	// The drawer lies over the code, not over the picture alone.
	private void fullScreenChanged() {
		behind.setAlone(fullScreen.isActive());
		drawerLayout.setDrawerLockMode(fullScreen.isActive()
				? DrawerLayout.LOCK_MODE_LOCKED_CLOSED
				: DrawerLayout.LOCK_MODE_UNLOCKED);
		foot.update();
		showPicture();
	}
}
