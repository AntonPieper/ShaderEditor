package de.markusfisch.android.shadereditor.activity.managers;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.BarSign;
import de.markusfisch.android.shadereditor.widget.ControlPanel;
import de.markusfisch.android.shadereditor.widget.FittingLinearLayout;

/**
 * What stands at the foot: the bar while one reads, the row of the keys while
 * one types, and neither while Find, a tuned number, the passes or the
 * controls have it. The code keeps the room of the bar under those that lie
 * over it, so that it is laid out for the keyboard alone. In Full screen the
 * bar stands over the picture.
 */
final class BarFoot implements FullScreenBar {
	private final AppCompatActivity activity;
	private final EditorFragment editorFragment;
	private final ShaderSheet sheet;
	private final FittingLinearLayout layout;
	private final View topBars;
	// Says in one line what the conflict bar does, while that is aside.
	private final View conflictLine;
	private final ExtraKeysManager keys;
	private final View room;
	private final View navbar;
	// Over the picture alone, with the hint in it.
	private final View over;
	private final View hint;
	private final SoundOffer sound;
	private final BarSign adjust;
	private final StateButtons states;
	private final CodeRoom codeRoom;
	private final CodeLayer codeLayer;
	private FullScreen fullScreen;
	private boolean tuning;
	private boolean adjusting;
	private boolean adjusts;
	private boolean pictureCovered;
	private boolean passes;
	private boolean shownAlone;
	private boolean hinted;
	private boolean undrawn;
	// As the last layout had it.
	private boolean covered;

	BarFoot(@NonNull AppCompatActivity activity,
			@NonNull EditorFragment editorFragment,
			@NonNull ExtraKeysManager keys, @NonNull ShaderSheet sheet,
			@NonNull CodeLayer codeLayer, @NonNull Runnable tapState,
			@NonNull Runnable tapAdjust) {
		this.activity = activity;
		this.editorFragment = editorFragment;
		this.sheet = sheet;
		this.codeLayer = codeLayer;
		layout = activity.findViewById(R.id.main_layout);
		topBars = activity.findViewById(R.id.top_bars);
		conflictLine = activity.findViewById(R.id.conflict_line);
		this.keys = keys;
		room = activity.findViewById(R.id.bar_room);
		navbar = activity.findViewById(R.id.navbar);
		states = new StateButtons((FittingLinearLayout) sheet.bar(),
				activity.findViewById(R.id.extra_keys), tapState);
		CoordinatorLayout screen = activity.findViewById(
				R.id.main_coordinator);
		over = activity.getLayoutInflater().inflate(R.layout.full_screen_foot,
				screen, false);
		screen.addView(over);
		hint = over.findViewById(R.id.full_screen_foot_hint);
		sound = new SoundOffer(activity, layout, over);
		adjust = sheet.bar().findViewById(R.id.bar_adjust);
		adjust.setOnClickListener(v -> {
			// The panel stands where the list does beside the shader.
			if (sheet.isOpen()) {
				sheet.close();
			}
			tapAdjust.run();
		});
		codeRoom = new CodeRoom(activity.findViewById(R.id.extra_keys),
				editorFragment);
		layout.setFits(l -> fit() | codeRoom.fitFind(l),
				codeRoom::fitExtraKeys);
		// The row of the keys can come with the focus.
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

	void setTuning(boolean on) {
		tuning = on;
		update();
	}

	void setPasses(boolean open) {
		passes = open;
		update();
	}

	void setAdjust(boolean wanted, boolean awaited, boolean open,
			boolean changed) {
		adjusting = open;
		adjust.setMarked(changed, activity.getText(changed
				? R.string.adjust_changed : R.string.adjust));
		adjusts = wanted;
		states.setAdjustAwaited(awaited);
		update();
	}

	/** Take whether the list hides the shader: nothing to adjust then. */
	void setPictureCovered(boolean covered) {
		pictureCovered = covered;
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

	/** Show at the foot what belongs there now. */
	void update() {
		if (covered != covered()) {
			// Hiding the bar is no layout, by which others at the foot go.
			covered = covered();
			layout.requestLayout();
		}
		boolean alone = fullScreen != null && fullScreen.isActive();
		boolean keyboard = SoftKeyboard.takesRoom(layout);
		keys.setOver(covered());
		layNavbar(keyboard);
		set(room, !keyboard && !finds());
		sheet.setShown(alone
				? shownAlone && !adjusting
				: !keyboard && !finds() && !covered());
		states.setAdjusts(adjusts && !pictureCovered);
		sound.place(!alone && !keyboard && !finds() && !covered(),
				alone && !adjusting);
		hint.setVisibility(alone && shownAlone && !adjusting && says()
				? View.VISIBLE : View.GONE);
		over.setVisibility(over.getAlpha() == 0 ? View.INVISIBLE
				: View.VISIBLE);
	}

	// The strip behind the keyboard goes with it, and leaves that behind
	// Android's bar: under the passes the shader is seen there.
	private void layNavbar(boolean keyboard) {
		WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(layout);
		int bar = insets == null ? 0 : insets.getInsetsIgnoringVisibility(
				WindowInsetsCompat.Type.navigationBars()).bottom;
		navbar.setTranslationY(passes && keyboard
				? Math.max(0, navbar.getLayoutParams().height - bar) : 0);
	}

	/** What offers the sound, to be placed by {@link #update()}. */
	@NonNull
	SoundOffer sound() {
		return sound;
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
		}
	}

	// From the sizes just measured, never from what was decided before.
	// Returns whether anything changed.
	private boolean fit() {
		int before = shape();
		int left = codeRoom.beside(layout, topBars, conflictLine) -
				CodeRoom.heightOf(topBars, layout);
		// Too little room for the code: what hangs over it goes.
		// The passes keep the room of the keyboard, and all as it was in it.
		boolean code = editorFragment.isCodeShown() || passes;
		boolean aside = ToolbarSpace.stepsAside(code &&
						SoftKeyboard.takesRoom(layout) && !finds(),
				left, editorFragment.getLineHeight());
		set(topBars, !aside);
		View conflict = topBars.findViewById(R.id.conflict_bar);
		set(conflictLine, aside && conflict != null &&
				conflict.getVisibility() == View.VISIBLE);
		update();
		int bar = barHeight();
		// The insets come later than the height of the bar.
		var params = (ViewGroup.MarginLayoutParams) over.getLayoutParams();
		int margin = bar + layout.getPaddingBottom();
		if (params.bottomMargin != margin) {
			params.bottomMargin = margin;
			over.post(over::requestLayout);
		}
		if (room.getLayoutParams().height != bar) {
			room.getLayoutParams().height = bar;
			sheet.setBarHeight(bar);
			return true;
		}
		return before != shape();
	}

	private int shape() {
		return (topBars.getVisibility() == View.VISIBLE ? 1 : 0) |
				(keys.isShown() ? 2 : 0) |
				(room.getVisibility() == View.VISIBLE ? 4 : 0) |
				(sound.hasStrip() ? 8 : 0) |
				(conflictLine.getVisibility() == View.VISIBLE ? 16 : 0);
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
		keys.tools().setHasState(state.kind() != BarState.Kind.NONE);
		if (undrawn != this.undrawn) {
			this.undrawn = undrawn;
			update();
		}
	}

	// Nothing to touch where nothing was drawn.
	private boolean says() {
		return hinted && !undrawn;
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
		update();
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
