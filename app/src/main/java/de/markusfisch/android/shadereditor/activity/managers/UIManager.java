package de.markusfisch.android.shadereditor.activity.managers;

import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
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
import androidx.core.view.GravityCompat;
import androidx.core.view.ViewCompat;
import androidx.drawerlayout.widget.DrawerLayout;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.snackbar.Snackbar;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.opengl.PictureLimit;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.FileNameView;
import de.markusfisch.android.shadereditor.widget.FittingLinearLayout;
import de.markusfisch.android.shadereditor.widget.TouchThruDrawerLayout;

/** The frame of the toolbar, with the drawer that opens from it. */
public class UIManager implements Frame, MainMenuManager.Away {
	private final AppCompatActivity activity;
	private final EditorFragment editorFragment;
	private final ExtraKeysManager extraKeysManager;
	private final ShaderViewManager shaderViewManager;
	private final Toolbar toolbar;
	// The toolbar and what hangs from it, the strip that stands behind
	// the status bar while they step aside, and the extra keys.
	private final View topBars;
	private final View statusbar;
	private final CodeRoom codeRoom;
	private final FileNameView titleView;
	private final TextView subtitleView;
	private final Drawable unsavedDot;
	private final View titleColumn;
	private final View quality;
	private final int titleMin;
	// Without room for the name the chip gives way first, then Run, to the
	// menu.
	private boolean frameRateFits = true;
	private boolean chipAway;
	private boolean nameShort;
	private boolean runWanted;
	private boolean runAway;
	private final TouchThruDrawerLayout drawerLayout;
	private final Runnable showSubtitle = this::showSubtitle;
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
		titleMin = activity.getResources().getDimensionPixelSize(
				R.dimen.toolbar_title_min);
		toolbar.addOnLayoutChangeListener((v, left, top, right, bottom,
				oldLeft, oldTop, oldRight, oldBottom) -> {
			fitName();
			fitFrameRate();
		});
		topBars = activity.findViewById(R.id.top_bars);
		statusbar = activity.findViewById(R.id.statusbar);
		codeRoom = new CodeRoom(activity.findViewById(R.id.extra_keys),
				editorFragment);
		// A shader of the database has no controls to adjust.
		fullScreen = new FullScreen(activity, editorFragment,
				new FullScreenTop(activity), () -> limitPicture(false),
				() -> {
				});
		// Whether the top bars step aside is decided where the room is
		// measured, from what is there then: the keyboard opening or
		// closing, Find closing, the conflict bar, the code shown.
		FittingLinearLayout mainLayout = activity.findViewById(
				R.id.main_layout);
		mainLayout.setFits(this::fitTopBars, codeRoom::fitExtraKeys);
		// The one place that limits the picture for the code over it, for
		// every way the code comes to be shown or not: the start, a
		// restore, the code button, nothing open and something opened.
		// Code over a bright picture cannot be read, so the picture is
		// dimmed at once when the code appears and only fades back.
		editorFragment.setOnCodeShownListener(shown -> {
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

	@NonNull
	@Override
	public FullScreen fullScreen() {
		return fullScreen;
	}

	@Override
	public void closeTop() {
		drawerLayout.closeDrawers();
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
		int room = codeRoom.beside(layout, topBars) -
				CodeRoom.heightOf(topBars, layout) +
				(statusbar.getVisibility() == View.GONE
						? 0
						: statusbar.getMeasuredHeight());
		boolean aside = ToolbarSpace.stepsAside(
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

	// The one place that names the button, from whether the code is visible.
	private void showEye() {
		MaterialButton eye = toolbar.findViewById(R.id.toggle_code);
		eye.setIconResource(R.drawable.ic_visibility);
		eye.setVisibility(ShaderEditorApp.preferences.doesRunInBackground()
				? View.VISIBLE
				: View.GONE);
		eye.setActivated(false);
		nameEye(eye, editorFragment.isCodeVisible()
				? R.string.hide_code
				: R.string.show_code);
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
				shorterSubtitles, unsaved);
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
		titleView.setText(title);
		titleView.setCompoundDrawablesRelativeWithIntrinsicBounds(
				null, null, unsaved ? unsavedDot : null, null);
		titleView.setContentDescription(unsaved
				? title + ", " + activity.getString(R.string.unsaved_changes)
				: null);
		showSubtitle();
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
			// before, or none.
			fitFrameRate();
			showFrameRate();
			showSubtitle();
		});
	}

	@Nullable
	@Override
	public CharSequence awayChip() {
		return chipAway
				? shaderViewManager.chipLabel()
				: null;
	}

	@Override
	public boolean isRunAway() {
		return runWanted && runAway;
	}

	@Override
	public void tapAway(boolean run) {
		// The chip does what it does also while it is gone.
		(run ? toolbar.findViewById(R.id.run_code) : quality).performClick();
	}

	private void showYielding() {
		quality.setVisibility(chipAway ? View.GONE : View.VISIBLE);
		toolbar.findViewById(R.id.run_code).setVisibility(
				runWanted && !runAway ? View.VISIBLE : View.GONE);
	}

	// From the room measured: the controls the menu can stand for give
	// way, the chip first, until the name shows its start, and come back
	// as soon as there is the room.
	private void fitName() {
		int room = controlsStart() - titleColumn.getLeft();
		int need = nameRoom(true);
		// Nor is a word of the second line cut, as "on change", where it
		// stands there.
		CharSequence rate = secondLine.rate();
		if (rate != null && secondLine.besideQuality() == null) {
			need = Math.max(need, (int) Math.ceil(subtitleView.getPaint()
					.measureText(rate.toString())));
		}
		int chip = widthOf(quality);
		int runs = runWanted
				? widthOf(toolbar.findViewById(R.id.run_code))
				: 0;
		int away = ToolbarSpace.away(room, need, chip, runs);
		boolean chipGoes = away > 0;
		boolean runGoes = away > 1;
		// Where the middle cut would lose the start, cut at the end.
		boolean shortNow = room - (chipGoes ? 0 : chip) -
				(runGoes ? 0 : runs) < nameRoom(false);
		if (chipGoes != chipAway || runGoes != runAway ||
				shortNow != nameShort) {
			chipAway = chipGoes;
			runAway = runGoes;
			nameShort = shortNow;
			toolbar.post(() -> {
				titleView.setCutsAtEnd(nameShort);
				showYielding();
				// Back, the chip is short until the rate has the room.
				frameRateFits &= !chipAway;
				secondLine.setChipAway(chipAway);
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

	private void showFrameRate() {
		shaderViewManager.setFrameRate(frameRateFits
				? secondLine.besideQuality() : null);
		fullScreen.setRate(secondLine.rate());
	}

	// The rate stands in the chip only while the title keeps its room.
	private void fitFrameRate() {
		CharSequence frameRate = secondLine.besideQuality();
		if (chipAway || frameRate == null) {
			return;
		}
		int chipWithRate = shaderViewManager.chipWidth(frameRate);
		if (chipWithRate < 0) {
			return;
		}
		// With the unsaved mark always, so that it does not move the rate.
		int titleNeeds = Math.round(titleView.getPaint().measureText(
				title.toString())) + titleView.getCompoundDrawablePadding() +
				unsavedDot.getIntrinsicWidth();
		boolean fits = ToolbarSpace.frameRateFits(
				quality.getRight() - titleColumn.getLeft(), chipWithRate,
				titleNeeds, Math.max(titleMin, nameRoom(true)));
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
				this::fitsSecondLine);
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
	}

	// Whether the controls leave the room for line, with every digit as a
	// wide one, so that it keeps its form while the rate changes.
	private boolean fitsSecondLine(@NonNull CharSequence line) {
		return subtitleView.getPaint().measureText(line.toString()
				.replaceFirst("^\\d{1,2}(?= fps)", "888")
				.replaceAll("\\d", "8")) <=
				controlsStart() - titleColumn.getLeft() -
						(chipAway ? 0 : widthOf(quality)) -
						(runWanted && !runAway ? widthOf(
								toolbar.findViewById(R.id.run_code)) : 0);
	}

	// Code in front of the picture limits its brightness, so that the
	// code can be read.
	private void limitPicture(boolean fade) {
		shaderViewManager.limitPicture(editorFragment.isCodeShown() &&
				!fullScreen.isActive()
				? ShaderEditorApp.preferences.getPictureCeiling()
				: PictureLimit.NONE, fade);
	}
}
