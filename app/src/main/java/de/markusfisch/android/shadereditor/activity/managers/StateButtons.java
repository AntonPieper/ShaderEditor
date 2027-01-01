package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.NameCut;
import de.markusfisch.android.shadereditor.widget.BarSign;
import de.markusfisch.android.shadereditor.widget.FileNameView;
import de.markusfisch.android.shadereditor.widget.FittingLinearLayout;
import de.markusfisch.android.shadereditor.widget.SaidWords;
import de.markusfisch.android.shadereditor.widget.SoundChip;

/**
 * What the shader needs, on the button in the bar and on the one in the row
 * at the keyboard. In the bar it is a sign alone where the name would have no room.
 */
final class StateButtons {
	// What the name keeps beside the way to the controls, in dp.
	private static final int SHORT = 72;
	// What the name keeps, in dp.
	private static final int NAME = 88;
	// As wide as the layout has Code and Shaders, in dp.
	private static final int END = 64;
	// From here the words of the signs grow beside Adjust, too, in dp.
	private static final int WIDE = 400;

	private final Context context;
	private final MaterialButton inBar;
	private final MaterialButton inKeys;
	private final View names;
	private final FileNameView name;
	private final TextView line;
	private final SoundChip sound;
	private final View adjust;
	private final BarSign[] signs;
	private boolean adjusts;
	private boolean awaited;
	@NonNull
	private BarState state = BarState.NONE;
	@NonNull
	private CharSequence text = "";

	StateButtons(@NonNull FittingLinearLayout bar, @NonNull View keys,
			@NonNull Runnable tap) {
		context = bar.getContext();
		inBar = bar.findViewById(R.id.bar_state);
		names = bar.findViewById(R.id.bar_names);
		name = bar.findViewById(R.id.bar_name);
		line = bar.findViewById(R.id.bar_line);
		sound = bar.findViewById(R.id.bar_sound);
		adjust = bar.findViewById(R.id.bar_adjust);
		signs = new BarSign[]{bar.findViewById(R.id.bar_code),
				bar.findViewById(R.id.bar_shaders),
				bar.findViewById(R.id.bar_adjust)};
		inKeys = keys.findViewById(R.id.tool_state);
		inBar.setOnClickListener(v -> tap.run());
		inKeys.setOnClickListener(v -> tap.run());
		bar.setFits(this::fitEnds, this::fitAdjust, this::fit, this::fitName,
				this::fitSound);
	}

	void show(@NonNull BarState state) {
		this.state = state;
		CharSequence says = says();
		text = says == null ? "" : says;
		for (MaterialButton button : new MaterialButton[]{inBar, inKeys}) {
			button.setVisibility(says != null ? View.VISIBLE : View.GONE);
			if (says != null) {
				dress(button);
				// Nothing cuts the row at the keyboard, and a path is
				// long: the sign alone there, as the bar does when narrow.
				boolean sign = button == inKeys && state.elsewhere() &&
						state.goesToLine();
				set(button, sign ? "" : text, sign ? R.drawable.ic_error
						: runs() ? R.drawable.ic_play_arrow : 0);
			}
		}
	}

	/** Take whether what runs has controls that can be reached now. */
	void setAdjusts(boolean adjusts) {
		if (adjusts != this.adjusts) {
			this.adjusts = adjusts;
			showAdjust(adjusts);
		}
	}

	/** Take whether the way to the controls only keeps its place. */
	void setAdjustAwaited(boolean awaited) {
		this.awaited = awaited;
		showAdjust(adjust.getVisibility() != View.GONE);
	}

	private void showAdjust(boolean there) {
		adjust.setVisibility(!there ? View.GONE
				: awaited ? View.INVISIBLE : View.VISIBLE);
	}

	// Beside the way to the controls the name has the air around the tiles
	// of Code and Shaders, and in a narrow bar what a large font would add
	// to the words.
	private boolean fitEnds(@NonNull FittingLinearLayout bar) {
		int width = adjusts
				? context.getResources().getDimensionPixelSize(
						R.dimen.code_tile_width)
				: Math.round(END * context.getResources()
						.getDisplayMetrics().density);
		boolean grows = !adjusts || width(bar) >= WIDE *
				context.getResources().getDisplayMetrics().density;
		boolean changed = false;
		for (BarSign sign : signs) {
			// Adjust is as wide as its tile anyway. To set the same width
			// would ask for another layout in every one.
			if (sign != adjust && sign.getMinimumWidth() != width) {
				sign.setMinimumWidth(width);
				changed = true;
			}
			changed |= sign.setWordGrows(grows);
		}
		changed |= sound.setWordsGrow(grows);
		return changed;
	}

	// Before the state is a sign alone: it gives its words for the controls,
	// and they give way only beside a state, or there were no way to them.
	private boolean fitAdjust(@NonNull FittingLinearLayout bar) {
		float density = context.getResources().getDisplayMetrics().density;
		boolean there = adjust.getVisibility() != View.GONE;
		int any = View.MeasureSpec.makeMeasureSpec(0,
				View.MeasureSpec.UNSPECIFIED);
		adjust.measure(any, any);
		float room = room(bar) -
				(there ? 0 : adjust.getMeasuredWidth());
		boolean needs = inBar.getVisibility() == View.VISIBLE;
		if (needs && (runs() || isWrong() || turns())) {
			room += inBar.getMeasuredWidth() - inBar.getPaddingLeft() -
					inBar.getPaddingRight() - inBar.getIconSize();
		}
		boolean shown = adjusts && (!needs || room >= SHORT * density);
		showAdjust(shown);
		return shown != there;
	}

	// The name comes first: where it would be cut, Code and Shaders give up
	// the air around their tiles, as beside Adjust. From the wide ends that
	// fitEnds set, never from what stood there before.
	private boolean fitName(@NonNull FittingLinearLayout bar) {
		float speaker = sound.isWanted()
				? sound.widthOf(SoundChip.Form.SIGN) : 0;
		if (adjusts || wholeName() + speaker <= room(bar)) {
			return false;
		}
		int tile = context.getResources().getDimensionPixelSize(
				R.dimen.code_tile_width);
		boolean grows = width(bar) >= WIDE *
				context.getResources().getDisplayMetrics().density;
		for (BarSign sign : signs) {
			sign.setMinimumWidth(tile);
			sign.setWordGrows(grows);
		}
		return true;
	}

	private boolean runs() {
		return state.kind() == BarState.Kind.WAITS ||
				state.kind() == BarState.Kind.PAUSED;
	}

	private boolean isWrong() {
		return state.kind() == BarState.Kind.FAILS ||
				state.kind() == BarState.Kind.WARNS;
	}

	// The way to a note's text or its formatted page.
	private boolean turns() {
		return state.kind() == BarState.Kind.TEXT ||
				state.kind() == BarState.Kind.PAGE;
	}

	// Last: beside a state, or a large font, the switch of the sound is a
	// speaker alone, and gives way before the name does. The sheet has it.
	// Its words also go where only they keep the name from standing whole.
	private boolean fitSound(@NonNull FittingLinearLayout bar) {
		if (!sound.isWanted()) {
			return false;
		}
		float keeps = Math.max(SHORT * context.getResources()
				.getDisplayMetrics().density, wordOfState());
		int room = room(bar);
		float words = room - sound.widthOf(SoundChip.Form.WORDS);
		float sign = room - sound.widthOf(SoundChip.Form.SIGN);
		float whole = wholeName();
		if (words >= keeps && (words >= whole || sign < whole)) {
			return sound.setForm(SoundChip.Form.WORDS);
		}
		return sound.setForm(sign >= keeps ? SoundChip.Form.SIGN
				: SoundChip.Form.NONE);
	}

	// What the name takes where nothing of it is cut.
	private float wholeName() {
		String whole = name.getName();
		return whole == null ? 0 : widthOfName(whole);
	}

	// What the name takes cut to the least that still tells it.
	private float leastName() {
		String whole = name.getName();
		return whole == null ? 0 : widthOfName(NameCut.least(whole));
	}

	private float widthOfName(@NonNull String text) {
		return names.getPaddingLeft() + names.getPaddingRight() + 1 +
				(float) Math.ceil(name.getPaint().measureText(text));
	}

	// What the word under the name takes that says what is wrong or that it
	// is paused. Not of any line there: the switch would come and go with
	// each message.
	private float wordOfState() {
		int word = state.kind() == BarState.Kind.FAILS ? R.string.bar_fails
				: state.kind() == BarState.Kind.PAUSED ? R.string.passes_paused
				: 0;
		return word == 0 ? 0 : names.getPaddingLeft() +
				names.getPaddingRight() + (float) Math.ceil(line.getPaint()
				.measureText(context.getString(word)));
	}

	// What the name has where the sound's switch is not there. Not asked of
	// the name, which has none left where the others need too much.
	private int room(@NonNull FittingLinearLayout bar) {
		int room = width(bar);
		for (int i = bar.getChildCount(); i-- > 0; ) {
			View child = bar.getChildAt(i);
			if (child != names && child != sound &&
					child.getVisibility() != View.GONE) {
				var margins = (ViewGroup.MarginLayoutParams)
						child.getLayoutParams();
				room -= child.getMeasuredWidth() + margins.leftMargin +
						margins.rightMargin;
			}
		}
		return room;
	}

	// Beside the list its padding is the place of that.
	private static int width(@NonNull FittingLinearLayout bar) {
		return bar.getMeasuredWidth() - bar.getPaddingLeft() -
				bar.getPaddingRight();
	}

	// Decided from what the words need, not from what stands there now.
	private boolean fit(@NonNull FittingLinearLayout bar) {
		if (inBar.getVisibility() != View.VISIBLE ||
				!runs() && !isWrong() && !turns()) {
			return false;
		}
		float density = context.getResources().getDisplayMetrics().density;
		float needs = inBar.getPaint().measureText(text.toString()) +
				inBar.getPaddingLeft() + inBar.getPaddingRight() +
				(runs() ? inBar.getIconSize() + inBar.getIconPadding() : 0);
		// At a large font that is more than NAME: the name keeps its ending.
		float keeps = Math.max(NAME * density,
				Math.min(wholeName(), leastName()));
		// The way to a note's other side gives way before its name is cut.
		boolean sign = room(bar) + inBar.getMeasuredWidth() - needs <
				(turns() ? Math.max(keeps, wholeName()) : keeps);
		if (turns()) {
			return set(inBar, sign ? "" : text, !sign ? 0
					: state.kind() == BarState.Kind.PAGE
					? R.drawable.ic_visibility : R.drawable.ic_code);
		}
		// Beside the way to the controls a count stands alone where the red
		// ground says that it fails.
		boolean bare = state.kind() == BarState.Kind.FAILS &&
				state.count() > 1 && adjust.getVisibility() != View.GONE;
		return set(inBar, !sign ? text : isWrong() && state.count() > 1
						? String.valueOf(state.count()) : "",
				runs() ? R.drawable.ic_play_arrow
						: sign && !bare ? R.drawable.ic_error : 0);
	}

	private static boolean set(@NonNull MaterialButton button,
			@NonNull CharSequence text, int icon) {
		if (text.toString().contentEquals(button.getText()) &&
				(button.getIcon() != null) == (icon != 0)) {
			return false;
		}
		button.setText(text);
		button.setIconResource(icon);
		return true;
	}

	@Nullable
	private CharSequence says() {
		return switch (state.kind()) {
			case NONE -> null;
			case TEXT -> context.getText(R.string.markdown_show_text);
			case PAGE -> context.getText(R.string.markdown_show_rendered);
			case WAITS, PAUSED -> context.getText(R.string.passes_play);
			case FAILS -> wrong(R.plurals.full_screen_errors);
			case WARNS -> wrong(R.plurals.bar_warnings);
		};
	}

	@NonNull
	private CharSequence wrong(int counted) {
		// A line alone is taken as one of the file shown.
		return state.goesToLine()
				? state.elsewhere() ? state.first().location()
				: context.getString(R.string.go_to_line_row,
						state.first().line())
				: context.getResources().getQuantityString(counted,
						state.count(), state.count());
	}

	private void dress(@NonNull MaterialButton button) {
		// The whole error, where there is one.
		button.setContentDescription(state.goesToLine()
				? text + ": " + SaidWords.of(context, state.first())
				: text);
		boolean fails = state.kind() == BarState.Kind.FAILS;
		int ground = fails
				? ContextCompat.getColor(context, R.color.bar_fails_ground)
				: MaterialColors.getColor(button, runs()
						? com.google.android.material.R.attr
								.colorSecondaryContainer
						: com.google.android.material.R.attr
								.colorSurfaceContainerHighest);
		int words = fails
				? ContextCompat.getColor(context, R.color.se_warning)
				: MaterialColors.getColor(button, runs()
						? com.google.android.material.R.attr
								.colorOnSecondaryContainer
						: com.google.android.material.R.attr.colorOnSurface);
		button.setBackgroundTintList(ColorStateList.valueOf(ground));
		button.setTextColor(words);
		button.setIconTint(ColorStateList.valueOf(words));
	}
}
