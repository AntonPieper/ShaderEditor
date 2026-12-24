package de.markusfisch.android.shadereditor.activity.managers;

import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewStub;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.ControlPanel;
import de.markusfisch.android.shadereditor.widget.FittingLinearLayout;

/**
 * What stands at the foot: the bar while one reads, the row of tools while
 * one types, and neither while Find, a tuned number, the passes or the
 * controls have it. The code keeps the room of the bar under those that lie
 * over it, so that it is laid out for the keyboard alone. In Full screen the
 * bar stands over the picture, with the way to the controls above it.
 */
final class BarFoot implements FullScreenBar {
	private final AppCompatActivity activity;
	private final EditorFragment editorFragment;
	private final ShaderSheet sheet;
	private final FittingLinearLayout layout;
	private final View topBars;
	private final View tools;
	private final View room;
	private final View over;
	private final View hint;
	private final MaterialButton adjust;
	private final MaterialButton barState;
	private final MaterialButton toolState;
	private final CodeRoom codeRoom;
	private FullScreen fullScreen;
	@Nullable
	private MainMenuManager.EditorActions edits;
	private boolean tuning;
	private boolean adjusting;
	private boolean passes;
	private boolean shownAlone;
	private boolean hinted;
	// Too little room for the code: what hangs over it and the tools go.
	private boolean aside;

	BarFoot(@NonNull AppCompatActivity activity,
			@NonNull EditorFragment editorFragment, @NonNull ShaderSheet sheet,
			@NonNull Runnable tapState, @NonNull Runnable tapAdjust) {
		this.activity = activity;
		this.editorFragment = editorFragment;
		this.sheet = sheet;
		layout = activity.findViewById(R.id.main_layout);
		topBars = activity.findViewById(R.id.top_bars);
		tools = ((ViewStub) activity.findViewById(R.id.bar_tools_stub))
				.inflate();
		room = activity.findViewById(R.id.bar_room);
		barState = sheet.bar().findViewById(R.id.bar_state);
		toolState = tools.findViewById(R.id.tool_state);
		barState.setOnClickListener(v -> tapState.run());
		toolState.setOnClickListener(v -> tapState.run());
		CoordinatorLayout screen = activity.findViewById(
				R.id.main_coordinator);
		over = activity.getLayoutInflater().inflate(R.layout.full_screen_foot,
				screen, false);
		screen.addView(over);
		hint = over.findViewById(R.id.full_screen_foot_hint);
		adjust = over.findViewById(R.id.full_screen_foot_adjust);
		adjust.setOnClickListener(v -> tapAdjust.run());
		codeRoom = new CodeRoom(activity.findViewById(R.id.extra_keys),
				editorFragment);
		layout.setFits(l -> fit() | codeRoom.fitFind(l),
				codeRoom::fitExtraKeys);
		// With a keyboard of its own the tools come with the focus.
		ViewTreeObserver.OnGlobalFocusChangeListener focus =
				(from, to) -> update();
		layout.addOnAttachStateChangeListener(
				new View.OnAttachStateChangeListener() {
			@Override
			public void onViewAttachedToWindow(@NonNull View v) {
				v.getViewTreeObserver().addOnGlobalFocusChangeListener(focus);
			}

			@Override
			public void onViewDetachedFromWindow(@NonNull View v) {
				v.getViewTreeObserver().removeOnGlobalFocusChangeListener(
						focus);
			}
		});
	}

	void setFullScreen(@NonNull FullScreen fullScreen) {
		this.fullScreen = fullScreen;
	}

	void setUp(@NonNull MainMenuManager.EditorActions edits,
			@NonNull Runnable add) {
		this.edits = edits;
		tool(R.id.tool_undo, () -> {
			edits.onUndo();
			showTools();
		});
		tool(R.id.tool_redo, () -> {
			edits.onRedo();
			showTools();
		});
		tool(R.id.tool_find, edits::onFind);
		tool(R.id.tool_go_to, edits::onGoTo);
		tool(R.id.tool_add, add);
	}

	private void tool(int id, @NonNull Runnable run) {
		View button = tools.findViewById(id);
		button.setOnClickListener(v -> run.run());
		ViewCompat.setTooltipText(button, button.getContentDescription());
	}

	/** Show which of the tools do something now. */
	void showTools() {
		if (edits == null || tools.getVisibility() != View.VISIBLE) {
			return;
		}
		tools.findViewById(R.id.tool_undo).setEnabled(edits.canUndo());
		tools.findViewById(R.id.tool_redo).setEnabled(edits.canRedo());
		tools.findViewById(R.id.tool_find).setVisibility(edits.canFind()
				? View.VISIBLE : View.GONE);
		tools.findViewById(R.id.tool_go_to).setVisibility(edits.canGoTo()
				? View.VISIBLE : View.GONE);
	}

	void setTuning(boolean on) {
		tuning = on;
		update();
	}

	void setPasses(boolean open) {
		passes = open;
		update();
	}

	void setAdjust(boolean wanted, boolean open, boolean changed) {
		adjusting = open;
		adjust.setText(changed ? R.string.adjust_changed : R.string.adjust);
		adjust.setVisibility(wanted ? View.VISIBLE : View.GONE);
		update();
	}

	/** Whether the bar is there, and not the tools or something else. */
	boolean hasBar() {
		return room.getVisibility() == View.VISIBLE && !covered();
	}

	// By something that lies over the code and the place of the bar.
	private boolean covered() {
		return tuning || adjusting || passes;
	}

	private boolean finds() {
		View find = layout.findViewById(R.id.find_bar);
		return find != null && find.getVisibility() == View.VISIBLE;
	}

	private boolean hardwareKeys() {
		Configuration config = activity.getResources().getConfiguration();
		return config.keyboard == Configuration.KEYBOARD_QWERTY &&
				config.hardKeyboardHidden ==
						Configuration.HARDKEYBOARDHIDDEN_NO;
	}

	/** Show at the foot what belongs there now. */
	void update() {
		boolean alone = fullScreen != null && fullScreen.isActive();
		boolean keyboard = SoftKeyboard.takesRoom(layout);
		boolean code = editorFragment.isCodeShown() && !covered() && !finds();
		boolean typing = code && (keyboard ||
				hardwareKeys() && editorFragment.hasCodeFocus());
		set(tools, typing && !aside);
		set(room, !keyboard && !finds());
		sheet.setShown(alone
				? shownAlone && !adjusting
				: !keyboard && !finds() && !covered());
		set(over, alone && shownAlone && !adjusting &&
				(hinted || adjust.getVisibility() == View.VISIBLE));
	}

	private void set(@NonNull View view, boolean shown) {
		if (shown != (view.getVisibility() == View.VISIBLE)) {
			view.setVisibility(shown ? View.VISIBLE : View.GONE);
			if (view == tools) {
				showTools();
			}
		}
	}

	// From the sizes just measured, never from what was decided before.
	// Returns whether anything changed.
	private boolean fit() {
		int before = shape();
		int height = CodeRoom.heightOf(tools, layout);
		int left = codeRoom.beside(layout, topBars, tools) - height -
				CodeRoom.heightOf(topBars, layout);
		aside = ToolbarSpace.stepsAside(editorFragment.isCodeShown() &&
						SoftKeyboard.takesRoom(layout) && !finds(),
				left, editorFragment.getLineHeight());
		set(topBars, !aside);
		update();
		int bar = barHeight();
		if (room.getLayoutParams().height != bar) {
			room.getLayoutParams().height = bar;
			sheet.setBarHeight(bar);
			var params = (ViewGroup.MarginLayoutParams)
					over.getLayoutParams();
			params.bottomMargin = bar + layout.getPaddingBottom();
			return true;
		}
		return before != shape();
	}

	private int shape() {
		return (topBars.getVisibility() == View.VISIBLE ? 1 : 0) |
				(tools.getVisibility() == View.VISIBLE ? 2 : 0) |
				(room.getVisibility() == View.VISIBLE ? 4 : 0);
	}

	// Asked of the bar itself, whose words grow with the font: its room is
	// known in the same pass, before any inset comes.
	private int barHeight() {
		View bar = sheet.bar();
		bar.measure(View.MeasureSpec.makeMeasureSpec(
						layout.getMeasuredWidth(), View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(0,
						View.MeasureSpec.UNSPECIFIED));
		return bar.getMeasuredHeight();
	}

	void showState(@NonNull BarState state) {
		CharSequence text = switch (state.kind()) {
			case NONE -> null;
			case TEXT -> activity.getText(R.string.markdown_show_text);
			case PAGE -> activity.getText(R.string.markdown_show_rendered);
			case WAITS, PAUSED -> activity.getText(R.string.passes_play);
			case FAILS -> state.goesToLine() ? line(state)
					: activity.getResources().getQuantityString(
							R.plurals.full_screen_errors, state.count(),
							state.count());
			case WARNS -> state.goesToLine() ? line(state)
					: activity.getResources().getQuantityString(
							R.plurals.bar_warnings, state.count(),
							state.count());
		};
		for (MaterialButton button : new MaterialButton[]{barState,
				toolState}) {
			button.setVisibility(text != null ? View.VISIBLE : View.GONE);
			if (text == null) {
				continue;
			}
			if (!text.toString().contentEquals(button.getText())) {
				button.setText(text);
			}
			// The whole error, where there is one.
			button.setContentDescription(state.goesToLine()
					? text + ": " + state.first().message()
					: text);
			boolean fails = state.kind() == BarState.Kind.FAILS;
			boolean runs = state.kind() == BarState.Kind.WAITS ||
					state.kind() == BarState.Kind.PAUSED;
			int ground = fails
					? ContextCompat.getColor(activity, R.color.bar_fails_ground)
					: MaterialColors.getColor(button, runs
							? com.google.android.material.R.attr
									.colorSecondaryContainer
							: com.google.android.material.R.attr
									.colorSurfaceContainerHighest);
			int words = fails
					? ContextCompat.getColor(activity, R.color.se_warning)
					: MaterialColors.getColor(button, runs
							? com.google.android.material.R.attr
									.colorOnSecondaryContainer
							: com.google.android.material.R.attr
									.colorOnSurface);
			button.setBackgroundTintList(ColorStateList.valueOf(ground));
			button.setTextColor(words);
			button.setIconTint(ColorStateList.valueOf(words));
			button.setIconResource(runs ? R.drawable.ic_play_arrow : 0);
		}
	}

	@NonNull
	private CharSequence line(@NonNull BarState state) {
		return activity.getString(R.string.go_to_line_row,
				state.first().line());
	}

	@Override
	public void setActions(@NonNull Runnable leave, @NonNull Runnable adjusts,
			@NonNull Runnable showError) {
		// The picture, Adjust and the state lead there already.
	}

	@NonNull
	@Override
	public View screen() {
		return layout;
	}

	@NonNull
	@Override
	public View leave() {
		return sheet.bar().findViewById(R.id.bar_picture);
	}

	@NonNull
	@Override
	public View adjust() {
		return adjust;
	}

	@Override
	public void place() {
		// It stands where it always does.
	}

	@Override
	public void show(boolean shown, boolean hint) {
		shownAlone = shown;
		hinted = hint;
		this.hint.setVisibility(hint ? View.VISIBLE : View.INVISIBLE);
		update();
	}

	@Override
	public void end() {
		shownAlone = false;
		update();
	}

	@Override
	public void say(@Nullable CharSequence rate, @Nullable String failed) {
		// The bar's own second line and its state do.
	}

	@Override
	public boolean closeOver() {
		return sheet.back();
	}

	@Override
	public boolean needsGroundBelow() {
		return false;
	}

	@Override
	public void lift(@NonNull ControlPanel panel) {
		ViewGroup content = activity.findViewById(android.R.id.content);
		var params = new FrameLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.WRAP_CONTENT,
				Gravity.BOTTOM | Gravity.END);
		WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(content);
		params.topMargin = insets == null ? 0
				: insets.getInsetsIgnoringVisibility(
						WindowInsetsCompat.Type.systemBars()).top;
		panel.lift(content, content.getChildCount(), params);
	}
}
