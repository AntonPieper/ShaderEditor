package de.markusfisch.android.shadereditor.activity.managers;

import android.content.res.Configuration;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewStub;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.button.MaterialButton;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.CodeSwitch;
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
	private final StateButtons states;
	private final CodeRoom codeRoom;
	private final CodeLayer codeLayer;
	private FullScreen fullScreen;
	@Nullable
	private MainMenuManager.EditorActions edits;
	private boolean tuning;
	private boolean adjusting;
	private boolean passes;
	private boolean shownAlone;
	private boolean hinted;
	private boolean undrawn;
	// As the last layout had it.
	private boolean covered;
	// Too little room for the code: what hangs over it and the tools go.
	private boolean aside;

	BarFoot(@NonNull AppCompatActivity activity,
			@NonNull EditorFragment editorFragment, @NonNull ShaderSheet sheet,
			@NonNull CodeLayer codeLayer, @NonNull Runnable tapState,
			@NonNull Runnable tapAdjust) {
		this.activity = activity;
		this.editorFragment = editorFragment;
		this.sheet = sheet;
		this.codeLayer = codeLayer;
		layout = activity.findViewById(R.id.main_layout);
		topBars = activity.findViewById(R.id.top_bars);
		tools = ((ViewStub) activity.findViewById(R.id.bar_tools_stub))
				.inflate();
		room = activity.findViewById(R.id.bar_room);
		states = new StateButtons((FittingLinearLayout) sheet.bar(), tools,
				tapState);
		CoordinatorLayout screen = activity.findViewById(
				R.id.main_coordinator);
		over = activity.getLayoutInflater().inflate(R.layout.full_screen_foot,
				screen, false);
		screen.addView(over);
		((FittingLinearLayout) over).setFits(BarFoot::fitHint);
		((TextView) sheet.bar().findViewById(R.id.bar_shaders)).setTextSize(
				TypedValue.COMPLEX_UNIT_PX,
				CodeSwitch.wordSize(activity.getResources()));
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

	/** By something that lies over the code and the place of the bar. */
	boolean covered() {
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
		if (covered != covered()) {
			// Hiding the bar is no layout, by which others at the foot go.
			covered = covered();
			layout.requestLayout();
		}
		boolean alone = fullScreen != null && fullScreen.isActive();
		boolean keyboard = SoftKeyboard.takesRoom(layout);
		boolean code = editorFragment.isCodeShown() && !covered() && !finds();
		boolean typing = code && (keyboard ||
				hardwareKeys() && codeLayer.hasFocus());
		set(tools, typing && !aside);
		set(room, !keyboard && !finds());
		sheet.setShown(alone
				? shownAlone && !adjusting
				: !keyboard && !finds() && !covered());
		boolean belongs = alone && shownAlone && !adjusting &&
				(says() || adjust.getVisibility() == View.VISIBLE);
		over.setVisibility(!belongs ? View.GONE
				: over.getAlpha() == 0 ? View.INVISIBLE : View.VISIBLE);
	}

	/** Take how far the sheet is open: what stands on the shader goes. */
	void setPulled(float part) {
		boolean seen = over.getAlpha() > 0;
		over.setAlpha(1 - SheetPath.between(0, .25f, part));
		if (seen != over.getAlpha() > 0) {
			update();
		}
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
		return bar.getMeasuredHeight() - bar.getPaddingBottom();
	}

	/** Take what is needed, and whether there is no picture for that yet. */
	void showState(@NonNull BarState state, boolean undrawn) {
		states.show(state);
		if (undrawn != this.undrawn) {
			this.undrawn = undrawn;
			showHint();
		}
	}

	// Nothing to touch where nothing was drawn.
	private boolean says() {
		return hinted && !undrawn;
	}

	private void showHint() {
		hint.setVisibility(says() ? View.VISIBLE : View.INVISIBLE);
		update();
	}

	// The words stand over the button where a word would not fit beside it.
	private static boolean fitHint(@NonNull FittingLinearLayout foot) {
		TextView hint = (TextView) foot.getChildAt(0);
		View adjust = foot.getChildAt(1);
		float widest = 0;
		for (String word : hint.getText().toString().split(" ")) {
			widest = Math.max(widest, hint.getPaint().measureText(word));
		}
		boolean over = adjust.getVisibility() == View.VISIBLE &&
				hint.getVisibility() == View.VISIBLE &&
				widest + hint.getPaddingLeft() + hint.getPaddingRight() >
						foot.getMeasuredWidth() - foot.getPaddingLeft() -
								foot.getPaddingRight() -
								adjust.getMeasuredWidth();
		int orientation = over ? LinearLayout.VERTICAL
				: LinearLayout.HORIZONTAL;
		if (foot.getOrientation() == orientation) {
			return false;
		}
		foot.setOrientation(orientation);
		foot.setGravity(over ? Gravity.END : Gravity.CENTER_VERTICAL);
		var params = (LinearLayout.LayoutParams) hint.getLayoutParams();
		params.width = over ? ViewGroup.LayoutParams.MATCH_PARENT : 0;
		params.weight = over ? 0 : 1;
		return true;
	}

	@NonNull
	@Override
	public View screen() {
		return layout;
	}

	@Override
	public void showScreen(boolean shown) {
		codeLayer.show(shown);
	}

	@NonNull
	@Override
	public View leave() {
		return sheet.bar().findViewById(R.id.bar_code);
	}

	@NonNull
	@Override
	public View adjust() {
		return adjust;
	}

	@Override
	public void show(boolean shown, boolean hint) {
		shownAlone = shown;
		hinted = hint;
		showHint();
	}

	@Override
	public void end() {
		shownAlone = false;
		update();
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
