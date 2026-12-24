package de.markusfisch.android.shadereditor.activity.managers;

import android.content.res.ColorStateList;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.ActionBarDrawerToggle;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.appcompat.widget.Toolbar;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.GravityCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.drawerlayout.widget.DrawerLayout;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.snackbar.Snackbar;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.opengl.PictureLimit;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.FileNameView;
import de.markusfisch.android.shadereditor.widget.FindBar;
import de.markusfisch.android.shadereditor.widget.FittingLinearLayout;
import de.markusfisch.android.shadereditor.widget.TouchThruDrawerLayout;

/** The frame of the toolbar, with the drawer that opens from it. */
public class UIManager implements Frame, MainMenuManager.Away {
	private static final int STEP_ARROW_DP = 16;
	private static final int STEP_ARROW_GAP_DP = 2;

	private final AppCompatActivity activity;
	private final EditorFragment editorFragment;
	private final ExtraKeysManager extraKeysManager;
	private final ShaderViewManager shaderViewManager;
	private final Toolbar toolbar;
	// The toolbar and what hangs from it, the strip that stands behind
	// the status bar while they step aside, and the extra keys.
	private final View topBars;
	private final View statusbar;
	private final View extraKeys;
	private final FileNameView titleView;
	private boolean titleIsFileName;
	private boolean unsavedTitle;
	private final TextView subtitleView;
	private final Drawable unsavedDot;
	private final View titleColumn;
	private final View quality;
	private final int titleMin;
	private boolean frameRateFits = true;
	// What stands in the chip's place: the chip, a pass's chip or none.
	// Without room for the name it gives way first, then Run, to the menu;
	// a pass's chip last.
	private final List<View> slots = new ArrayList<>();
	@Nullable
	private View slot;
	private boolean slotAway;
	private boolean runWanted;
	private boolean runAway;
	// Adjust: for a shader with controls; filled while its panel is open,
	// with a dot while a value differs from the author's.
	private boolean adjustWanted;
	private boolean adjustOpen;
	private boolean adjustChanged;
	private boolean adjustAway;
	private boolean nameShort;
	// The pass shown full size, as its chip names it.
	@NonNull
	private String shownPass = "";
	// Whether the line under the toolbar names it, not a chip.
	private boolean shownLined;
	// For which toolbar, pass and title the error button had taken room.
	@Nullable
	private String errorRoomKept;
	// How many rows the sheet has, and how many of them the chip names.
	private int passes;
	private int passesNamed;
	private final TouchThruDrawerLayout drawerLayout;
	private final Runnable showSubtitle = this::showSubtitle;
	@Nullable
	private Stepping stepping;
	// What takes the name's place as the row's: a pass shown full size
	// beside the title, the tuning bar.
	private boolean passShown;
	private boolean tuning;
	// The small arrow after the second line: none, down or up.
	private int arrowShown;

	// The toolbar's title without the unsaved mark.
	@NonNull
	private CharSequence title = "";
	// What showOpen showed last: the same again, as on every
	// key, changes nothing.
	@Nullable
	private List<Object> shownTitle;
	private final SecondLine secondLine = new SecondLine();
	private final FullScreen fullScreen;

	private final ActionBarDrawerToggle drawerToggle;
	// A new icon is a new drawable and a layout: only on a change.
	private int problemsIcon;

	// See setOpaqueText.
	private boolean opaqueText;
	// Whether that ground is up.
	private boolean unseen;

	public UIManager(@NonNull AppCompatActivity activity,
			@NonNull EditorFragment editorFragment,
			@NonNull ExtraKeysManager extraKeysManager,
			@NonNull ShaderViewManager shaderViewManager) {
		this.activity = activity;
		this.editorFragment = editorFragment;
		this.extraKeysManager = extraKeysManager;
		this.shaderViewManager = shaderViewManager;

		toolbar = activity.findViewById(R.id.toolbar);
		activity.setSupportActionBar(toolbar);
		// The toolbar's own title is replaced by titleView.
		Objects.requireNonNull(activity.getSupportActionBar())
				.setDisplayShowTitleEnabled(false);
		titleView = toolbar.findViewById(R.id.toolbar_title);
		subtitleView = toolbar.findViewById(R.id.toolbar_subtitle);
		// Lay out where the toolbar lays out its own title, to the pixel.
		var titleParams = (ViewGroup.MarginLayoutParams)
				((View) titleView.getParent()).getLayoutParams();
		titleParams.setMarginStart(toolbar.getTitleMarginStart());
		titleParams.topMargin = toolbar.getTitleMarginTop();
		titleParams.bottomMargin = toolbar.getTitleMarginBottom();
		unsavedDot = Objects.requireNonNull(AppCompatResources.getDrawable(
				activity, R.drawable.unsaved_dot)).mutate();
		unsavedDot.setTintList(titleView.getTextColors());
		titleColumn = (View) titleView.getParent();
		quality = toolbar.findViewById(R.id.quality);
		slots.add(quality);
		slot = quality;
		titleMin = activity.getResources().getDimensionPixelSize(
				R.dimen.toolbar_title_min);
		toolbar.addOnLayoutChangeListener((v, left, top, right, bottom,
				oldLeft, oldTop, oldRight, oldBottom) -> {
			fitName();
			fitFrameRate();
			// The arrow's room is known once the controls are placed.
			toolbar.post(showSubtitle);
		});
		topBars = activity.findViewById(R.id.top_bars);
		statusbar = activity.findViewById(R.id.statusbar);
		extraKeys = activity.findViewById(R.id.extra_keys);
		fullScreen = new FullScreen(activity, editorFragment,
				() -> limitPicture(false), this::tapAdjust);
		shaderViewManager.setOnPictureListener(() -> {
			// Only Full screen's button is there for a picture alone.
			if (titleIsFileName) {
				showEye();
			}
		});
		// Whether the top bars step aside is decided where the room is
		// measured, from what is there then: the keyboard opening or
		// closing, Find closing, the conflict bar, the code shown.
		FittingLinearLayout mainLayout = activity.findViewById(
				R.id.main_layout);
		mainLayout.setFits(layout -> {
			closeStepsWithoutName();
			return fitTopBars(layout) | fitFind(layout);
		}, this::fitExtraKeys);
		// The one place that limits the picture for the code over it, for
		// every way the code comes to be shown or not: the start, a
		// restore, the code button, nothing open and something opened.
		// Code over a bright picture cannot be read, so the picture is
		// dimmed at once when the code appears and only fades back.
		editorFragment.setOnCodeShownListener(shown -> {
			if (stepping != null) {
				stepping.codeShown(shown);
			}
			limitPicture(!shown && Settings.Global.getFloat(
					activity.getContentResolver(),
					Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f);
			// Code set aside without a layout of its own is measured too.
			mainLayout.requestLayout();
		});

		drawerLayout = activity.findViewById(R.id.drawer_layout);
		drawerLayout.setTouchThru(editorFragment::isPictureBare);
		drawerToggle = new ActionBarDrawerToggle(
				activity, drawerLayout, toolbar,
				R.string.drawer_open, R.string.drawer_close);
		drawerToggle.setDrawerIndicatorEnabled(true);
		drawerLayout.addDrawerListener(drawerToggle);

		OnBackPressedCallback closeDrawer = new OnBackPressedCallback(false) {
			@Override
			public void handleOnBackPressed() {
				drawerLayout.closeDrawers();
			}
		};
		activity.getOnBackPressedDispatcher().addCallback(activity, closeDrawer);
		drawerLayout.addDrawerListener(new DrawerLayout.SimpleDrawerListener() {
			@Override
			public void onDrawerOpened(@NonNull View drawerView) {
				closeDrawer.setEnabled(true);
			}

			@Override
			public void onDrawerClosed(@NonNull View drawerView) {
				closeDrawer.setEnabled(false);
			}

			// The drawer lies over where the row is.
			@Override
			public void onDrawerStateChanged(int newState) {
				if (newState != DrawerLayout.STATE_IDLE) {
					closeSteps();
				}
			}
		});
		// A drawer that is restored open tells no listener.
		drawerLayout.post(() -> closeDrawer.setEnabled(
				drawerLayout.isDrawerOpen(GravityCompat.START)));
	}

	@Override
	public boolean canFullScreen() {
		return FullScreenRules.offered(shaderViewManager.showsPicture(),
				editorFragment.isCovered());
	}

	// It is the eye for the page of a Markdown file, for the code while a
	// number is tuned, and where the shaders are rows of the database.
	@Override
	public boolean hasFullScreenButton() {
		return titleIsFileName && !tuning && !editorFragment.hasPage() &&
				canFullScreen();
	}

	@NonNull
	@Override
	public FullScreen fullScreen() {
		return fullScreen;
	}

	@Override
	public void setStepping(@NonNull Stepping stepping) {
		this.stepping = stepping;
	}

	@Override
	public void closeTop() {
		closeSteps();
		drawerLayout.closeDrawers();
	}

	// The row of pictures closes: the drawer, tuning, a pass shown.
	private void closeSteps() {
		if (stepping != null) {
			stepping.close();
		}
	}

	@Override
	public void stepChanged() {
		showTitleSpeech();
		showSubtitle();
	}

	// The row hangs from the name: whatever takes the toolbar's place, as
	// Find does, or sets it aside, takes the row with it.
	private void closeStepsWithoutName() {
		if (stepping != null && stepping.isOpen() && !toolbar.isShown()) {
			toolbar.post(stepping::close);
		}
	}

	@Override
	public void focusName() {
		if (titleColumn.isFocusable()) {
			titleColumn.requestFocus();
		}
	}

	// The row is not for a number that is tuned.
	@Override
	public void setTuning(boolean on) {
		tuning = on;
		showEye();
		showYielding();
		awayFromName();
	}

	// Whether the name has a row: not while a pass is shown full size or
	// a number is tuned, which take the name's place as Find does.
	private boolean canStep() {
		return stepping != null && !passShown && !tuning &&
				stepping.canStep();
	}

	private void awayFromName() {
		if (passShown || tuning) {
			closeSteps();
		}
		showTitleSpeech();
		showSubtitle();
	}

	// A tap on the name: the row where there is one, else the drawer.
	private void titleTapped() {
		if (canStep()) {
			stepping.toggle();
		} else {
			toolbar.performClick();
		}
	}

	public void setupToolbar(View.OnClickListener menuClickListener,
			View.OnClickListener runClickListener,
			View.OnClickListener toggleCodeClickListener,
			View.OnClickListener showErrorClickListener) {
		View menuBtn = toolbar.findViewById(R.id.menu_btn);
		ViewCompat.setTooltipText(menuBtn, activity.getText(R.string.menu_btn));
		menuBtn.setOnClickListener(menuClickListener);

		View runCode = toolbar.findViewById(R.id.run_code);
		ViewCompat.setTooltipText(runCode, activity.getText(R.string.run_code));
		runCode.setOnClickListener(runClickListener);

		View toggleCode = toolbar.findViewById(R.id.toggle_code);
		toggleCode.setOnClickListener(toggleCodeClickListener);

		View showErrors = toolbar.findViewById(R.id.show_errors);
		ViewCompat.setTooltipText(showErrors, activity.getText(R.string.show_errors));
		showErrors.setOnClickListener(showErrorClickListener);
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
		showEye();
		boolean wanted = !ShaderEditorApp.preferences.doesRunOnChange();
		if (wanted != runWanted) {
			runWanted = wanted;
			// What gave way is measured again, as Run may not change
			// its own visibility.
			toolbar.requestLayout();
		}
		showYielding();
		extraKeysManager.updateVisibility();
		editorFragment.setShowLineNumbers(
				ShaderEditorApp.preferences.showLineNumbers());
		limitPicture(false);
		activity.invalidateOptionsMenu();
	}

	private boolean areTopBarsAside() {
		return topBars.getVisibility() != View.VISIBLE;
	}

	// Step the top bars aside while an on-screen keyboard leaves the code
	// shown too little room under them, and bring them back otherwise,
	// from the sizes layout just measured; never from what was decided
	// before, so without a keyboard the toolbar is always there. Returns
	// whether they changed.
	private boolean fitTopBars(@NonNull FittingLinearLayout layout) {
		// The status bar's ground is there only while the toolbar is not.
		int room = codeRoom(layout, topBars) - topBarsHeight(layout) +
				(statusbar.getVisibility() == View.GONE
						? 0
						: statusbar.getMeasuredHeight());
		boolean aside = ToolbarSpace.stepsAside(
				// A bar in the toolbar's place, as Find, keeps it.
				toolbar.getVisibility() == View.VISIBLE &&
						editorFragment.isCodeShown() &&
						SoftKeyboard.takesRoom(topBars),
				room,
				editorFragment.getLineHeight());
		if (aside == areTopBarsAside()) {
			return false;
		}
		topBars.setVisibility(aside ? View.GONE : View.VISIBLE);
		statusbar.setVisibility(aside ? View.VISIBLE : View.GONE);
		return true;
	}

	// Put Find's row that replaces beside the find row while the rows one
	// under the other leave the code too little room, as with a docked
	// keyboard in landscape. Returns whether that changed.
	private boolean fitFind(@NonNull FittingLinearLayout layout) {
		FindBar find = layout.findViewById(R.id.find_bar);
		if (find == null) {
			return false;
		}
		int room = codeRoom(layout, find);
		return find.setOneRow(ToolbarSpace.findInOneRow(find.isReplacing(),
				room - find.stackedHeight(),
				editorFragment.getLineHeight()));
	}

	// The height the extra keys take where they are shown, also while
	// they stand aside: what comes first is decided as with them there.
	private int extraKeysHeight() {
		return extraKeys.getVisibility() == View.VISIBLE
				? activity.getResources().getDimensionPixelSize(
						R.dimen.se_key_height)
				: 0;
	}

	// What the bars but except leave of the layout, which a keyboard pads,
	// to the code, the child that takes the rest.
	private int codeRoom(@NonNull FittingLinearLayout layout,
			@Nullable View except) {
		int room = layout.getMeasuredHeight() - layout.getPaddingTop() -
				layout.getPaddingBottom();
		for (int i = layout.getChildCount(); i-- > 0; ) {
			View child = layout.getChildAt(i);
			if (child != except && child.getVisibility() != View.GONE &&
					((LinearLayout.LayoutParams) child.getLayoutParams())
							.weight == 0) {
				room -= child == extraKeys
						? extraKeysHeight()
						: child.getMeasuredHeight();
			}
		}
		return room;
	}

	// Last to give way: where not one line of the code typed into would
	// be left, the extra keys do. They keep their visibility, which is
	// ExtraKeysManager's, and take no height. Decided from the sizes just
	// measured, like the top bars.
	private boolean fitExtraKeys(@NonNull FittingLinearLayout layout) {
		int height = activity.getResources().getDimensionPixelSize(
				R.dimen.se_key_height);
		if (ToolbarSpace.keysStepAside(
				editorFragment.isCodeShown() && SoftKeyboard.takesRoom(extraKeys),
				codeRoom(layout, null), editorFragment.getLineHeight())) {
			height = 0;
		}
		ViewGroup.LayoutParams params = extraKeys.getLayoutParams();
		if (params.height == height) {
			return false;
		}
		params.height = height;
		return true;
	}

	// The height of the top bars, measured on their own while they are
	// aside. While they are there, the layout may have cut them short;
	// then the code has no room at all, which is too little either way.
	private int topBarsHeight(@NonNull View layout) {
		if (!areTopBarsAside()) {
			return topBars.getMeasuredHeight();
		}
		topBars.measure(View.MeasureSpec.makeMeasureSpec(
						layout.getMeasuredWidth() - layout.getPaddingLeft() -
								layout.getPaddingRight(),
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(0,
						View.MeasureSpec.UNSPECIFIED));
		return topBars.getMeasuredHeight();
	}

	@Override
	public void toggleCodeVisibility() {
		boolean isVisible = editorFragment.toggleCode();
		extraKeysManager.setVisible(!isVisible &&
				ShaderEditorApp.preferences.showExtraKeys());
		showEye();
	}

	/**
	 * Say the code button's name, for a screen reader that stays on it
	 * through a press: the new name is what tells that it did something.
	 */
	public void announceCodeButton() {
		View eye = toolbar.findViewById(R.id.toggle_code);
		if (eye.isAccessibilityFocused()) {
			eye.announceForAccessibility(eye.getContentDescription());
		}
	}

	@Override
	public void setPage(@Nullable EditorFragment.Page page) {
		editorFragment.setPage(page);
		extraKeysManager.setCovered(false);
		showEye();
	}

	// The button as the file shown has it, named for what it does: the
	// one place that sets the name, from whether the code is visible. A page
	// needs no picture behind the code and leaves no code for the keys.
	private void showEye() {
		boolean page = editorFragment.hasPage();
		MaterialButton eye = toolbar.findViewById(R.id.toggle_code);
		if (titleIsFileName && !page && !tuning) {
			eye.setVisibility(canFullScreen() ? View.VISIBLE : View.GONE);
			eye.setActivated(false);
			eye.setIconResource(R.drawable.ic_fullscreen);
			nameEye(eye, R.string.full_screen);
			return;
		}
		boolean hidden = !editorFragment.isCodeVisible();
		// A Markdown file's button shows where it leads, not an eye: no
		// picture is behind its text.
		eye.setIconResource(!page
				? R.drawable.ic_visibility
				: hidden
						? R.drawable.ic_code
						: R.drawable.ic_description);
		eye.setVisibility(page ||
				ShaderEditorApp.preferences.doesRunInBackground()
						? View.VISIBLE
						: View.GONE);
		nameEye(eye, page
				? hidden
						? R.string.markdown_show_text
						: R.string.markdown_show_rendered
				: hidden
						? R.string.show_code
						: R.string.hide_code);
		if (page) {
			extraKeysManager.setCovered(hidden);
		}
	}

	private void nameEye(@NonNull View eye, @StringRes int name) {
		eye.setContentDescription(activity.getText(name));
		ViewCompat.setTooltipText(eye, activity.getText(name));
	}

	// The dot has a slot of its own: a long name is shortened before it,
	// and the name's start never moves.
	@Override
	public void showOpen(@Nullable CharSequence title,
			@Nullable CharSequence subtitle,
			@NonNull List<String> shorterSubtitles, boolean unsaved) {
		if (title == null) {
			title = "";
		}
		List<Object> shown = Arrays.asList(title.toString(),
				subtitle != null ? subtitle.toString() : null,
				shorterSubtitles, unsaved, titleIsFileName);
		if (shown.equals(shownTitle)) {
			return;
		}
		shownTitle = shown;
		if (!TextUtils.equals(title, this.title)) {
			secondLine.setFrameRate(null);
		}
		this.title = title;
		secondLine.setOwn(subtitle, shorterSubtitles);
		showFrameRate();
		// The name never moves: the dot is an end drawable, after it.
		if (titleIsFileName) {
			titleView.setName(title);
		} else {
			titleView.setText(title);
		}
		titleView.setCompoundDrawablesRelativeWithIntrinsicBounds(
				null, null, unsaved ? unsavedDot : null, null);
		unsavedTitle = unsaved;
		showTitleSpeech();
		showSubtitle();
	}

	// What a screen reader says of the name: the unsaved mark, and where
	// there is a row, one button for the whole name column: the name, that
	// it opens the row and which list, and whether the row is open.
	private void showTitleSpeech() {
		String opens = canStep()
				? stepping.heading()
				: null;
		CharSequence said = unsavedTitle
				? title + ", " + activity.getString(R.string.unsaved_changes)
				: null;
		titleView.setContentDescription(said);
		boolean button = opens != null && titleIsFileName;
		titleColumn.setClickable(button);
		titleColumn.setFocusable(button);
		titleColumn.setOnClickListener(button ? v -> titleTapped() : null);
		titleColumn.setContentDescription(button
				? activity.getString(R.string.step_name_opens,
				said != null ? said : title, opens)
				: null);
		ViewCompat.setStateDescription(titleColumn, button
				? activity.getString(stepping.isOpen()
				? R.string.step_state_open
				: R.string.step_state_closed)
				: null);
		ViewCompat.setAccessibilityDelegate(titleColumn, button
				? new AccessibilityDelegateCompat() {
			@Override
			public void onInitializeAccessibilityNodeInfo(
					@NonNull View host,
					@NonNull AccessibilityNodeInfoCompat info) {
				super.onInitializeAccessibilityNodeInfo(host, info);
				info.setClassName(Button.class.getName());
			}
		}
				: null);
		// Its two lines are the one node: not read once more apart, nor
		// a second stop for a keyboard.
		int apart = button
				? View.IMPORTANT_FOR_ACCESSIBILITY_NO
				: View.IMPORTANT_FOR_ACCESSIBILITY_AUTO;
		titleView.setImportantForAccessibility(apart);
		subtitleView.setImportantForAccessibility(apart);
		titleView.setFocusable(titleIsFileName && !button);
	}

	/**
	 * Take whether the title is a file's name, which is then cut so that
	 * its ending stays, as "A very long sketch na….frag"; a shader of
	 * the database keeps its title as it is.
	 */
	public void setTitleIsFileName(boolean fileName) {
		titleIsFileName = fileName;
		// A long press shows the whole name; a tap still does what a tap
		// on the toolbar does.
		titleView.setWholeOnLongPress(fileName);
		titleView.setOnClickListener(fileName ? v -> titleTapped() : null);
		titleView.setClickable(fileName);
		// A keyboard reaches it before Android 8 too.
		showTitleSpeech();
	}

	@Override
	public void showNotice(@NonNull CharSequence text, long millis) {
		secondLine.showNotice(text, SystemClock.uptimeMillis() + millis);
		toolbar.removeCallbacks(showSubtitle);
		toolbar.postDelayed(showSubtitle, millis);
		showSubtitle();
	}

	@Override
	public void onPostCreate() {
		drawerToggle.syncState();
	}

	@Override
	public void setProblems(@NonNull List<ProjectDiagnostic> problems) {
		MaterialButton showErrors = toolbar.findViewById(R.id.show_errors);
		showErrors.setVisibility(problems.isEmpty()
				? View.GONE
				: View.VISIBLE);
		int icon = ProjectDiagnostic.anyError(problems)
				? R.drawable.ic_error
				: R.drawable.ic_warning;
		if (!problems.isEmpty() && icon != problemsIcon) {
			problemsIcon = icon;
			showErrors.setIconResource(icon);
		}
	}

	// Under the toolbar, whose buttons lead to the error. Not over the few
	// lines of code left while it steps aside: the code marks the error, and
	// the error button is back with the toolbar.
	@Override
	public boolean place(@NonNull Snackbar problem) {
		if (areTopBarsAside()) {
			return false;
		}
		if (problem.getView().getLayoutParams() instanceof
				CoordinatorLayout.LayoutParams params) {
			params.gravity = Gravity.TOP;
			params.topMargin = topBars.getBottom();
			problem.getView().setLayoutParams(params);
		}
		return true;
	}

	@Override
	public void setFrameRate(@Nullable String frameRate) {
		toolbar.post(() -> {
			secondLine.setFrameRate(frameRate);
			// The room was last measured with the rate of the shader
			// before, or none: the error button may have taken it then.
			fitFrameRate();
			showFrameRate();
			showSubtitle();
		});
	}

	/**
	 * Take whether the chip names a pass shown, so that the frame rate
	 * leads the second line, how many passes there are to name when it
	 * names none, and whether the picture is paused, said where the frame
	 * rate stands.
	 */
	@Override
	public void setPicture(boolean passShown, int passes, boolean paused) {
		boolean was = this.passShown;
		this.passShown = passShown;
		if (was != passShown) {
			awayFromName();
		}
		secondLine.setRateFirst(passShown);
		this.passes = passes;
		namePasses();
		secondLine.setPaused(paused
				? activity.getString(R.string.passes_paused)
				: null);
		showFrameRate();
		showSubtitle();
	}

	// The chip names the passes unless it names a pass shown.
	private void namePasses() {
		passesNamed = !hasPassChip() && passes > 1 ? passes : 0;
		// Beside a pass's chip the title gives way last, at its end.
		titleView.setCutsAtEnd(hasPassChip() || nameShort);
	}

	private boolean hasPassChip() {
		return passShown && !shownLined;
	}

	@Override
	public void setChipSlot(@Nullable View chip, @NonNull View... chips) {
		for (View each : chips) {
			if (!slots.contains(each)) {
				slots.add(each);
			}
		}
		if (chip != slot) {
			slot = chip;
			// The new chip may have the room the old one had not.
			toolbar.requestLayout();
		}
		showYielding();
	}

	@Nullable
	@Override
	public CharSequence awayChip() {
		// A pass's chip never gives way to the menu.
		return slot == quality && slotAway
				? shaderViewManager.chipLabel()
				: null;
	}

	@Override
	public boolean isRunAway() {
		return runWanted && runAway && !adjustOpen;
	}

	@Override
	public boolean isAdjustAway() {
		return adjustWanted && adjustAway && !adjustOpen;
	}

	@Override
	public boolean isAdjustChanged() {
		return adjustChanged;
	}

	@Override
	public void tapAdjust() {
		toolbar.findViewById(R.id.adjust).performClick();
	}

	@Override
	public void setOnAdjust(@NonNull Runnable adjusts) {
		View adjust = toolbar.findViewById(R.id.adjust);
		ViewCompat.setTooltipText(adjust, activity.getText(R.string.adjust));
		adjust.setOnClickListener(v -> adjusts.run());
	}

	// Filled while open, with a dot while changed.
	@Override
	public void setAdjust(boolean wanted, boolean open, boolean changed) {
		if (wanted == adjustWanted && open == adjustOpen &&
				changed == adjustChanged) {
			return;
		}
		adjustWanted = wanted;
		adjustOpen = open;
		extraKeysManager.setAdjusting(open);
		adjustChanged = changed;
		showAdjust(toolbar.findViewById(R.id.adjust), open, changed);
		showAdjust(activity.findViewById(R.id.full_screen_adjust), open,
				changed);
		fullScreen.setAdjusting(open);
		toolbar.requestLayout();
		showYielding();
	}

	private void showAdjust(@NonNull MaterialButton adjust, boolean open,
			boolean changed) {
		adjust.setActivated(open);
		Drawable icon = Objects.requireNonNull(AppCompatResources.getDrawable(
				activity, R.drawable.ic_tune)).mutate();
		ColorStateList tint = AppCompatResources.getColorStateList(activity,
				R.color.pass_name);
		if (changed && !open) {
			icon.setTintList(tint);
			// Its fill, not a tint: the button's null tint clears those.
			GradientDrawable dot = (GradientDrawable) Objects.requireNonNull(
					AppCompatResources.getDrawable(activity,
							R.drawable.unsaved_dot)).mutate();
			dot.setColor(MaterialColors.getColor(adjust,
					androidx.appcompat.R.attr.colorPrimary));
			LayerDrawable dotted = new LayerDrawable(new Drawable[]{icon, dot});
			int size = Math.round(24 * activity.getResources()
					.getDisplayMetrics().density);
			int side = dot.getIntrinsicWidth();
			dotted.setLayerInset(1, size - side, 0, 0, size - side);
			adjust.setIconTint(null);
			adjust.setIcon(dotted);
		} else {
			adjust.setIcon(icon);
			adjust.setIconTint(tint);
		}
		adjust.setContentDescription(activity.getString(changed
				? R.string.adjust_changed
				: R.string.adjust));
	}

	@Override
	public void tapAway(boolean run) {
		// The quality chip opens the passes, also while it is gone.
		(run ? toolbar.findViewById(R.id.run_code) : quality).performClick();
	}

	private void showYielding() {
		for (View chip : slots) {
			chip.setVisibility(chip == slot && !slotAway
					? View.VISIBLE
					: View.GONE);
		}
		toolbar.findViewById(R.id.run_code).setVisibility(
				runWanted && !runAway && !adjustOpen
						? View.VISIBLE
						: View.GONE);
		toolbar.findViewById(R.id.adjust).setVisibility(
				adjustWanted && (adjustOpen || !adjustAway)
						? View.VISIBLE
						: View.GONE);
		activity.findViewById(R.id.full_screen_adjust).setVisibility(
				adjustWanted && !tuning ? View.VISIBLE : View.GONE);
	}

	// From the room measured: the controls the menu can stand for give
	// way, the chip first, until the name shows its start, and come back
	// as soon as there is the room.
	private void fitName() {
		View run = toolbar.findViewById(R.id.run_code);
		int room = controlsStart() - titleColumn.getLeft();
		int need = titleLeast();
		// Nor is a word of the second line cut, as "on change", where it
		// stands there. A chip of passes shares the room by its own rule.
		CharSequence rate = secondLine.rate();
		if (rate != null && !passShown && passesNamed == 0 &&
				secondLine.besideQuality() == null) {
			need = Math.max(need, (int) Math.ceil(subtitleView.getPaint()
					.measureText(rate.toString())));
		}
		int chip = slot == null ? 0 : widthOf(slot);
		int runs = runWanted ? widthOf(run) : 0;
		int adjusts = adjustWanted
				? widthOf(toolbar.findViewById(R.id.adjust))
				: 0;
		boolean chipGoes = false;
		boolean adjustGoes;
		boolean runGoes;
		if (hasPassChip() && slot instanceof TextView pass) {
			// A pass's chip stays, the way back to the output: Run gives
			// way to it with its whole name, which then gives way in it.
			var paint = pass.getPaint();
			chip += ToolbarSpace.grows(paint.measureText(shownPass),
					paint.measureText(pass.getText().toString()), 120 *
							toolbar.getResources().getDisplayMetrics().density);
			boolean[] away = ToolbarSpace.yielding(room - chip, need, 0,
					adjusts, adjustOpen, runs);
			adjustGoes = away[1];
			runGoes = away[2];
		} else {
			boolean[] away = ToolbarSpace.yielding(room, need, chip, adjusts,
					adjustOpen, runs);
			chipGoes = away[0];
			adjustGoes = away[1];
			runGoes = away[2];
		}
		// Where the middle cut would lose the start, cut at the end.
		boolean shortNow = room - (chipGoes ? 0 : chip) -
				(adjustGoes ? 0 : adjusts) -
				(runGoes ? 0 : runs) < nameRoom(hasPassChip());
		if (chipGoes != slotAway || runGoes != runAway ||
				adjustGoes != adjustAway || shortNow != nameShort) {
			slotAway = chipGoes;
			runAway = runGoes;
			adjustAway = adjustGoes;
			nameShort = shortNow;
			toolbar.post(() -> {
				titleView.setCutsAtEnd(hasPassChip() || nameShort);
				showYielding();
				// Back, the chip is short until the rate has the room.
				frameRateFits &= !slotAway;
				secondLine.setChipAway(slotAway);
				showFrameRate();
				showSubtitle();
			});
		}
	}

	// Where the controls that never give way begin, those there are.
	private int controlsStart() {
		int start = toolbar.getWidth() - toolbar.getPaddingRight() -
				toolbar.getCurrentContentInsetRight();
		for (int id : new int[]{R.id.show_errors, R.id.toggle_code,
				R.id.menu_btn}) {
			View control = toolbar.findViewById(id);
			if (control.getVisibility() == View.VISIBLE) {
				start -= widthOf(control);
			}
		}
		return start;
	}

	// The width a control takes with its margins, also while it is gone:
	// measured then as the toolbar measures it.
	private int widthOf(@NonNull View control) {
		if (control.getVisibility() != View.VISIBLE) {
			control.measure(View.MeasureSpec.makeMeasureSpec(
							toolbar.getWidth(), View.MeasureSpec.AT_MOST),
					View.MeasureSpec.makeMeasureSpec(toolbar.getHeight(),
							View.MeasureSpec.AT_MOST));
		}
		var params = (ViewGroup.MarginLayoutParams) control.getLayoutParams();
		return control.getMeasuredWidth() + params.getMarginStart() +
				params.getMarginEnd();
	}

	@Override
	public int titleLeast() {
		return nameRoom(true);
	}

	@Override
	public int passChipRoom(@NonNull String pass) {
		// While Find stands in its place no layout reaches the toolbar, and
		// after a turn none ever did: lay it out, unseen, as wide as it is
		// where it stands.
		if (toolbar.getVisibility() == View.GONE) {
			int width = topBars.getWidth();
			toolbar.measure(View.MeasureSpec.makeMeasureSpec(width,
							View.MeasureSpec.EXACTLY),
					View.MeasureSpec.makeMeasureSpec(0,
							View.MeasureSpec.UNSPECIFIED));
			toolbar.layout(0, 0, width, toolbar.getMeasuredHeight());
		}
		if (toolbar.getWidth() == 0) {
			return 0;
		}
		int end = controlsStart() - ((ViewGroup.MarginLayoutParams)
				quality.getLayoutParams()).getMarginEnd();
		if (adjustOpen) {
			end -= widthOf(toolbar.findViewById(R.id.adjust));
		}
		// The error button comes and goes as one types: once it took
		// room, that stays taken for this pass at this width.
		View errors = toolbar.findViewById(R.id.show_errors);
		String key = toolbar.getWidth() + "\n" + pass + "\n" + title;
		if (errors.getVisibility() == View.VISIBLE) {
			errorRoomKept = key;
		}
		if (errors.getVisibility() != View.VISIBLE &&
				key.equals(errorRoomKept)) {
			end -= widthOf(errors);
		}
		return end - titleColumn.getLeft();
	}

	@Override
	public void setShown(@NonNull String pass, boolean lined) {
		shownPass = pass;
		if (pass.isEmpty()) {
			errorRoomKept = null;
		}
		if (shownLined != lined) {
			shownLined = lined;
			namePasses();
			showFrameRate();
			showSubtitle();
		}
	}

	// The title's room for its start, cut at its end or in the middle.
	// Cut at its end, the unsaved mark may take a letter, not a control;
	// in the middle it is always counted, so that the start stays.
	private int nameRoom(boolean atEnd) {
		var paint = titleView.getPaint();
		return ToolbarSpace.nameRoom(title.toString(), atEnd,
				text -> (int) Math.ceil(paint.measureText(text))) +
				(atEnd ? 0 : titleView.getCompoundDrawablePadding() +
						unsavedDot.getIntrinsicWidth());
	}

	// The frame rate stands in the quality chip only while the title
	// keeps its room; otherwise it is not shown until there is room.
	private void showFrameRate() {
		secondLine.setPassesNamed(passesNamed > 0);
		// Beside the line it is short: the second line needs the room.
		shaderViewManager.setPasses(passesNamed,
				frameRateFits && !shownLined);
		// A chip that names the passes only speaks the rate.
		shaderViewManager.setFrameRate(passesNamed > 0
				? secondLine.rate()
				: frameRateFits ? secondLine.besideQuality() : null);
		fullScreen.setRate(secondLine.rate());
	}

	// One flag decides the chip's form: the rate in the chip, or
	// "4 passes" in it, only while the title keeps its room.
	private void fitFrameRate() {
		CharSequence frameRate = secondLine.besideQuality();
		if (slotAway || passesNamed == 0 && frameRate == null) {
			return;
		}
		int chipWithRate = passesNamed > 0
				? shaderViewManager.passesChipWidth(passesNamed)
				: shaderViewManager.chipWidth(frameRate);
		if (chipWithRate < 0) {
			return;
		}
		// With the unsaved mark always, so that it does not move the rate.
		int titleNeeds = Math.round(titleView.getPaint().measureText(
				title.toString())) + titleView.getCompoundDrawablePadding() +
				unsavedDot.getIntrinsicWidth();
		boolean fits = ToolbarSpace.frameRateFits(
				quality.getRight() - titleColumn.getLeft(), chipWithRate,
				titleNeeds, Math.max(titleMin, titleLeast()));
		if (fits != frameRateFits) {
			frameRateFits = fits;
			toolbar.post(() -> {
				showFrameRate();
				showSubtitle();
			});
		}
	}

	private void showSubtitle() {
		CharSequence line = secondLine.shown(SystemClock.uptimeMillis(),
				shown -> fitsSecondLine(shown, false));
		// The rate leads the line, and must not be what is cut.
		CharSequence rate = secondLine.rate();
		subtitleView.setEllipsize(rate != null && line != null &&
				TextUtils.indexOf(line, rate) == 0
				? TextUtils.TruncateAt.END
				: TextUtils.TruncateAt.MIDDLE);
		if (!TextUtils.equals(line, subtitleView.getText())) {
			subtitleView.setText(line);
		}
		subtitleView.setVisibility(TextUtils.isEmpty(line)
				? View.GONE
				: View.VISIBLE);
		showStepArrow(line);
	}

	// Whether the controls leave the room for line, and for the arrow
	// where withArrow, with every digit as a wide one and a rate as three,
	// so that it keeps its form while the rate changes. The line is chosen
	// without it: the arrow gives way, never a part of the line.
	private boolean fitsSecondLine(@NonNull CharSequence line,
			boolean withArrow) {
		int end = toolbar.getWidth();
		var controls = new ArrayList<>(slots);
		controls.addAll(Arrays.asList(
				toolbar.findViewById(R.id.show_errors),
				toolbar.findViewById(R.id.run_code),
				toolbar.findViewById(R.id.adjust),
				toolbar.findViewById(R.id.toggle_code),
				toolbar.findViewById(R.id.menu_btn)));
		for (View control : controls) {
			if (control.getVisibility() == View.VISIBLE &&
					control.getLeft() > 0) {
				end = Math.min(end, control.getLeft());
			}
		}
		float arrow = withArrow
				? (STEP_ARROW_DP + STEP_ARROW_GAP_DP + 4) *
						activity.getResources().getDisplayMetrics().density
				: 0;
		return subtitleView.getPaint().measureText(
				line.toString()
				.replaceFirst("^\\d{1,2}(?= fps)", "888")
				.replaceAll("\\d", "8")) + arrow <=
				end - titleColumn.getLeft();
	}

	// The small arrow after the second line takes only room that is free:
	// where the line would be cut for it, it is not drawn, and the name
	// opens the row all the same. The line is measured with every digit as
	// a wide one, so that the rate changing never makes it come and go.
	private void showStepArrow(@Nullable CharSequence line) {
		float density = activity.getResources().getDisplayMetrics().density;
		boolean fits = canStep() && !TextUtils.isEmpty(line) &&
				fitsSecondLine(line, true);
		boolean open = fits && stepping != null && stepping.isOpen();
		int shown = !fits ? 0 : open ? 2 : 1;
		subtitleView.setClickable(fits);
		subtitleView.setOnClickListener(fits ? v -> titleTapped() : null);
		if (shown == arrowShown) {
			return;
		}
		arrowShown = shown;
		Drawable arrow = null;
		if (fits) {
			int size = Math.round(STEP_ARROW_DP * density);
			arrow = Objects.requireNonNull(AppCompatResources.getDrawable(
					activity, open
							? R.drawable.ic_keyboard_arrow_up
							: R.drawable.ic_keyboard_arrow_down)).mutate();
			arrow.setBounds(0, 0, size, size);
			arrow.setTintList(subtitleView.getTextColors());
		}
		subtitleView.setCompoundDrawablePadding(Math.round(
				STEP_ARROW_GAP_DP * density));
		subtitleView.setCompoundDrawablesRelative(null, null, arrow, null);
	}

	/**
	 * Whether the text of the file shown cannot change the picture: it
	 * stands on an opaque ground while it is shown.
	 */
	public void setOpaqueText(boolean opaque) {
		if (opaque != opaqueText) {
			opaqueText = opaque;
			limitPicture(false);
		}
	}

	// Code in front of the picture limits its brightness, so that the
	// code can be read. Behind another text no picture shows: the whole
	// screen, bars and all, has the ground of a Markdown page.
	private void limitPicture(boolean fade) {
		boolean covered = opaqueText && editorFragment.isCodeShown() &&
				!fullScreen.isActive();
		View screen = activity.findViewById(R.id.main_coordinator);
		// None, not a clear one: that would be drawn over the picture.
		screen.setBackground(covered
				? new ColorDrawable(MaterialColors.getColor(screen,
						com.google.android.material.R.attr
								.colorSurfaceContainerLow))
				: null);
		shaderViewManager.setUnseen(covered);
		if (covered != unseen) {
			unseen = covered;
			secondLine.setUnseen(covered);
			showFrameRate();
			showSubtitle();
		}
		shaderViewManager.limitPicture(editorFragment.isCodeShown() &&
				!fullScreen.isActive()
				? ShaderEditorApp.preferences.getPictureCeiling()
				: PictureLimit.NONE, fade);
	}
}
