package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.PopupWindow;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.google.android.material.button.MaterialButton;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;

public class MainMenuManager {
	public interface EditorActions {
		void onUndo();

		void onRedo();

		boolean canUndo();

		boolean canRedo();

		/** Whether there is code to find in. */
		boolean canFind();

		void onFind();

		/** Whether there are declarations to go to. */
		boolean canGoTo();

		void onGoTo();
	}

	public interface ShaderActions {
		void onAddShader();

		void onSaveShader();

		void onDuplicateShader();

		void onDeleteShader();

		/**
		 * Whether a picture runs behind the code, to take alone, and the
		 * toolbar has no button for it.
		 */
		boolean canFullScreen();

		void onFullScreen();

		/** Whether what runs remembers something. */
		boolean canSaveState();

		void onSaveState();

		void onShareShader();

		void onUpdateWallpaper();

		void onRunThisFile();

		void onToggleExtraKeys();

		boolean isWallpaper();

		/**
		 * The name of the file the wallpaper would be made of when it is
		 * not the one open, else null.
		 */
		@Nullable
		String wallpaperFrom();

		/** Whether the menu shows the entry for action. */
		boolean offers(@NonNull OpenItem.Action action);

		/** Whether there is a text open to add a uniform to. */
		boolean hasText();

		/** The name About is offered for, or null where there is none. */
		@Nullable
		String aboutName();

		void onAbout();
	}

	/** What gave way in the toolbar to the shader's name. */
	public interface Away {
		/** What the chip says where it gave way, else null. */
		@Nullable
		CharSequence awayChip();

		boolean isRunAway();

		/** Adjust gave way; changed: a value differs from the author's. */
		boolean isAdjustAway();

		boolean isAdjustChanged();

		void tapAdjust();

		/** Tap Run with run, else the chip. */
		void tapAway(boolean run);
	}

	public interface NavigationActions {
		void onAddUniform();

		void onLoadSample();

		void onShowSettings();

		void onShowFaq();
	}

	@NonNull
	private final PopupWindow popupWindow;
	@NonNull
	private final EditorActions editorActions;
	@NonNull
	private final ShaderActions shaderActions;
	@NonNull
	private final Activity activity;
	@NonNull
	private final Away away;

	public MainMenuManager(@NonNull Activity activity,
			@NonNull EditorActions editorActions,
			@NonNull ShaderActions shaderActions,
			@NonNull NavigationActions navigationActions,
			@NonNull Away away) {
		this.activity = activity;
		this.away = away;
		this.editorActions = editorActions;
		this.shaderActions = shaderActions;
		ViewGroup root = activity.findViewById(android.R.id.content);
		View view = activity.getLayoutInflater().inflate(
				R.layout.main_menu, root, false);
		view.setClipToOutline(true);

		popupWindow = new PopupWindow(view,
				android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
				android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
				true);
		popupWindow.setOutsideTouchable(true);
		popupWindow.setFocusable(true);
		popupWindow.setElevation(16f);
		popupWindow.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);

		// Wire up listeners
		setClickListener(R.id.undo, () -> {
			editorActions.onUndo();
			updateUndoRedoMenu(popupWindow.getContentView());
		}, false);
		setClickListener(R.id.redo, () -> {
			editorActions.onRedo();
			updateUndoRedoMenu(popupWindow.getContentView());
		}, false);
		setClickListener(R.id.run_away, () -> away.tapAway(true));
		setClickListener(R.id.chip_away, () -> away.tapAway(false));
		setClickListener(R.id.adjust_away, away::tapAdjust);
		setClickListener(R.id.find, editorActions::onFind);
		setClickListener(R.id.go_to, editorActions::onGoTo);
		setClickListener(R.id.add_shader, shaderActions::onAddShader);
		setClickListener(R.id.save_shader, shaderActions::onSaveShader);
		setClickListener(R.id.duplicate_shader, shaderActions::onDuplicateShader);
		setClickListener(R.id.delete_shader, shaderActions::onDeleteShader);
		setClickListener(R.id.full_screen, shaderActions::onFullScreen);
		setClickListener(R.id.save_state, shaderActions::onSaveState);
		setClickListener(R.id.share_shader, shaderActions::onShareShader);
		setClickListener(R.id.update_wallpaper, shaderActions::onUpdateWallpaper);
		setClickListener(R.id.run_this_file, shaderActions::onRunThisFile);
		setClickListener(R.id.about, shaderActions::onAbout);
		setClickListener(R.id.add_uniform, navigationActions::onAddUniform);
		setClickListener(R.id.load_sample, navigationActions::onLoadSample);
		if (activity.getResources().getBoolean(R.bool.project_mode)) {
			view.findViewById(R.id.save_shader).setVisibility(View.GONE);
			// Releases still show the old screen of examples, with the
			// book of what is official. Explore holds Community too.
			MaterialButton explore = view.findViewById(R.id.load_sample);
			explore.setText(R.string.nav_explore);
			explore.setIconResource(R.drawable.ic_explore);
		}
		setClickListener(R.id.settings, navigationActions::onShowSettings);
		setClickListener(R.id.faq, navigationActions::onShowFaq);

		CompoundButton extraKeysToggle = view.findViewById(
				R.id.show_extra_keys_box);
		extraKeysToggle.setOnClickListener(v -> {
			shaderActions.onToggleExtraKeys();
			updateExtraKeysToggle(extraKeysToggle,
					ShaderEditorApp.preferences.showExtraKeys());
		});
	}

	public void show(@NonNull View anchor) {
		if (popupWindow.isShowing()) {
			popupWindow.dismiss();
			return;
		}
		prepareMenu();
		resizeAndShow(anchor);
	}

	private void updateUndoRedoMenu(@NonNull View menuView) {
		View undo = menuView.findViewById(R.id.undo);
		undo.setEnabled(editorActions.canUndo());
		View redo = menuView.findViewById(R.id.redo);
		redo.setEnabled(editorActions.canRedo());
	}

	/** What runs changed: the open menu says it, as after its Undo. */
	public void projectChanged() {
		if (popupWindow.isShowing()) {
			updateWallpaper(popupWindow.getContentView());
		}
	}

	private void updateWallpaper(@NonNull View menuView) {
		String from = shaderActions.wallpaperFrom();
		boolean update = shaderActions.isWallpaper();
		((Button) menuView.findViewById(R.id.update_wallpaper)).setText(
				from == null
						? activity.getString(update
								? R.string.update_wallpaper
								: R.string.set_as_wallpaper)
						: activity.getString(update
								? R.string.update_wallpaper_from
								: R.string.set_file_as_wallpaper, from));
		offer(menuView, R.id.update_wallpaper, OpenItem.Action.WALLPAPER);
		if (!activity.getPackageManager().hasSystemFeature(
				PackageManager.FEATURE_LIVE_WALLPAPER)) {
			menuView.findViewById(R.id.update_wallpaper).setVisibility(
					View.GONE);
		}
	}

	private void prepareMenu() {
		View menuView = popupWindow.getContentView();
		// It opens at the top, not where it was scrolled to last.
		menuView.scrollTo(0, 0);
		updateUndoRedoMenu(menuView);
		// What gave way in the toolbar to the name leads the menu.
		menuView.findViewById(R.id.run_away).setVisibility(
				away.isRunAway() ? View.VISIBLE : View.GONE);
		Button adjustAway = menuView.findViewById(R.id.adjust_away);
		adjustAway.setVisibility(away.isAdjustAway() ? View.VISIBLE : View.GONE);
		adjustAway.setText(away.isAdjustChanged()
				? R.string.adjust_changed
				: R.string.adjust);
		CharSequence chip = away.awayChip();
		Button chipAway = menuView.findViewById(R.id.chip_away);
		chipAway.setText(chip);
		chipAway.setVisibility(chip != null ? View.VISIBLE : View.GONE);
		menuView.findViewById(R.id.find).setVisibility(
				editorActions.canFind() ? View.VISIBLE : View.GONE);
		menuView.findViewById(R.id.go_to).setVisibility(
				editorActions.canGoTo() ? View.VISIBLE : View.GONE);

		updateWallpaper(menuView);
		updateExtraKeysToggle(menuView.findViewById(R.id.show_extra_keys_box),
				ShaderEditorApp.preferences.showExtraKeys());

		// Project mode saves by itself.
		if (!activity.getResources().getBoolean(R.bool.project_mode)) {
			offer(menuView, R.id.save_shader, OpenItem.Action.SAVE);
		}
		offer(menuView, R.id.duplicate_shader, OpenItem.Action.SAVE_COPY);
		offer(menuView, R.id.delete_shader, OpenItem.Action.DELETE);
		menuView.findViewById(R.id.full_screen).setVisibility(
				shaderActions.canFullScreen() ? View.VISIBLE : View.GONE);
		menuView.findViewById(R.id.save_state).setVisibility(
				shaderActions.canSaveState() ? View.VISIBLE : View.GONE);
		offer(menuView, R.id.share_shader, OpenItem.Action.SHARE);
		offer(menuView, R.id.run_this_file, OpenItem.Action.RUN_THIS_FILE);
		String about = shaderActions.aboutName();
		Button aboutButton = menuView.findViewById(R.id.about);
		aboutButton.setVisibility(about != null ? View.VISIBLE : View.GONE);
		if (about != null) {
			aboutButton.setText(activity.getString(R.string.about_shader,
					about));
		}
		// Without a text there is nothing to add a uniform to.
		menuView.findViewById(R.id.add_uniform).setVisibility(
				shaderActions.hasText() ? View.VISIBLE : View.GONE);
	}

	private void offer(@NonNull View menuView, int id,
			@NonNull OpenItem.Action action) {
		menuView.findViewById(id).setVisibility(shaderActions.offers(action)
				? View.VISIBLE
				: View.GONE);
	}

	public void updateExtraKeysToggle(@NonNull CompoundButton extraKeysToggle,
			boolean visible) {
		extraKeysToggle.setChecked(visible);
		Drawable drawable = ContextCompat.getDrawable(activity, visible
				? R.drawable.ic_bottom_panel_close
				: R.drawable.ic_bottom_panel_open);
		Drawable[] drawables = extraKeysToggle.getCompoundDrawablesRelative();
		extraKeysToggle.setCompoundDrawablesRelativeWithIntrinsicBounds(
				drawable, drawables[1], drawables[2], drawables[3]);
	}

	private void resizeAndShow(@NonNull View anchor) {
		Rect visibleFrame = new Rect();
		anchor.getWindowVisibleDisplayFrame(visibleFrame);
		int[] anchorLocation = new int[2];
		anchor.getLocationInWindow(anchorLocation);
		int maxHeight = visibleFrame.bottom - anchorLocation[1];

		View contentView = popupWindow.getContentView();
		contentView.measure(View.MeasureSpec.UNSPECIFIED,
				View.MeasureSpec.UNSPECIFIED);
		// Where an entry takes a second line, the menu takes the width the
		// longest one wants, up to the screen's, so that no word is broken.
		int widest = widestEntry(
				(ViewGroup) ((ViewGroup) contentView).getChildAt(0),
				contentView.getMeasuredWidth() > visibleFrame.width());
		if (widest > 0) {
			// Its own padding is its background's.
			contentView.measure(View.MeasureSpec.makeMeasureSpec(Math.min(
							widest + contentView.getPaddingLeft() +
									contentView.getPaddingRight(),
							visibleFrame.width()),
							View.MeasureSpec.EXACTLY),
					View.MeasureSpec.UNSPECIFIED);
		}
		int height = contentView.getMeasuredHeight();
		if (height > maxHeight) {
			height = heightToLastWholeRow(
					(ViewGroup) ((ViewGroup) contentView).getChildAt(0),
					maxHeight);
		}
		popupWindow.setWidth(contentView.getMeasuredWidth());
		popupWindow.setHeight(height);
		popupWindow.showAsDropDown(anchor,
				anchor.getWidth() - contentView.getMeasuredWidth(),
				-anchor.getHeight());
	}

	// The width of the longest entry on one line, or 0 where the menu fits
	// and every entry has one line. Leaves the entries measured that way.
	private static int widestEntry(@NonNull ViewGroup rows, boolean widen) {
		int widest = 0;
		for (int i = 0; i < rows.getChildCount(); ++i) {
			if (rows.getChildAt(i) instanceof TextView entry &&
					entry.getVisibility() == View.VISIBLE) {
				widen |= entry.getLineCount() > 1;
				entry.measure(View.MeasureSpec.UNSPECIFIED,
						View.MeasureSpec.UNSPECIFIED);
				widest = Math.max(widest, entry.getMeasuredWidth());
			}
		}
		return widen ? widest : 0;
	}

	private static int heightToLastWholeRow(@NonNull ViewGroup rows,
			int maxHeight) {
		int height = rows.getPaddingTop();
		for (int i = 0, count = rows.getChildCount(); i < count; ++i) {
			View row = rows.getChildAt(i);
			ViewGroup.MarginLayoutParams lp =
					(ViewGroup.MarginLayoutParams) row.getLayoutParams();
			int bottom = height + lp.topMargin + row.getMeasuredHeight() +
					lp.bottomMargin;
			if (bottom > maxHeight) {
				break;
			}
			height = bottom;
		}
		return height;
	}

	private void setClickListener(int id, @NonNull Runnable action,
			boolean dismiss) {
		popupWindow.getContentView().findViewById(id).setOnClickListener(v -> {
			action.run();
			if (dismiss) {
				popupWindow.dismiss();
			}
		});
	}

	private void setClickListener(int id, @NonNull Runnable action) {
		setClickListener(id, action, true);
	}
}
