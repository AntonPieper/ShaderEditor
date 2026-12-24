package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;

/**
 * What the row at the keyboard has besides what is typed: Undo and a list
 * before it, Redo and the way to the picture behind it. Without a keyboard on
 * the screen the things of the list stand in the row by name.
 */
public final class TypingTools {
	/** What the tools do with the open file. */
	public interface Host {
		boolean hasCodeFocus();

		void add();
	}

	static final float PALE = .38f;

	private final View row;
	private final TappedKey tapped;
	private final View undo;
	private final View more;
	private final View divider;
	private final View redo;
	private final View end;
	private final View named;
	private final ViewGroup namedRow;
	private final View code;
	private final View state;
	private boolean hasState;
	@Nullable
	private MainMenuManager.EditorActions edits;
	@Nullable
	private Host host;
	// "Back to ..." and what it does, null for nowhere.
	@Nullable
	private Act back;
	private List<Act> shown = List.of();
	@Nullable
	private PopupWindow list;

	TypingTools(@NonNull View row, @NonNull TappedKey tapped) {
		this.row = row;
		this.tapped = tapped;
		undo = row.findViewById(R.id.tool_undo);
		more = row.findViewById(R.id.tool_more);
		divider = row.findViewById(R.id.tool_divider);
		redo = row.findViewById(R.id.tool_redo);
		end = row.findViewById(R.id.tool_end);
		named = row.findViewById(R.id.named_tools);
		namedRow = row.findViewById(R.id.named_tools_row);
		code = row.findViewById(R.id.tool_code);
		// All of the row's height is for its text, which grows.
		state = row.findViewById(R.id.tool_state);
		state.setPadding(state.getPaddingLeft(), 0,
				state.getPaddingRight(), 0);
		for (View tool : new View[]{undo, more, redo}) {
			ViewCompat.setTooltipText(tool, tool.getContentDescription());
		}
		more.setOnClickListener(v -> showList());
	}

	void setHost(@NonNull MainMenuManager.EditorActions edits,
			@NonNull Host host) {
		this.edits = edits;
		this.host = host;
		undo.setOnClickListener(v -> {
			edits.onUndo();
			showEdits();
		});
		redo.setOnClickListener(v -> tapped.act(v, edits::onRedo));
	}

	boolean hasCodeFocus() {
		return host != null && host.hasCodeFocus();
	}

	void setBack(@Nullable Act back) {
		this.back = back;
	}

	/**
	 * Show the tools for a keyboard on the screen or, when named, without
	 * one; words says whether words are offered, in place of the names.
	 */
	void show(boolean byName, boolean words) {
		set(undo, true);
		set(more, !byName);
		set(divider, true);
		set(end, !byName);
		set(named, byName && !words);
		if (byName) {
			closeList();
			showNamed();
		}
		showEdits();
		showEnd();
	}

	/** Show which of Undo and Redo do something now. */
	void showEdits() {
		if (edits != null) {
			undo.setEnabled(edits.canUndo());
			set(redo, more.getVisibility() == View.VISIBLE &&
					(edits.canRedo() || tapped.stays(redo)));
			redo.setEnabled(edits.canRedo());
		}
	}

	/** The way to the picture stands where no state is to be told. */
	void setHasState(boolean hasState) {
		this.hasState = hasState;
		showEnd();
	}

	void setOnState(@NonNull Runnable tap) {
		state.setOnClickListener(v -> tapped.act(v, tap));
	}

	private void showEnd() {
		// One is wider than the other: neither comes while a key keeps its
		// place before them.
		boolean says = tapped.stays(end)
				? state.getVisibility() == View.VISIBLE : hasState;
		set(state, says);
		set(code, !says);
		state.setEnabled(hasState);
		state.setAlpha(hasState ? 1 : PALE);
	}

	// The way back leads the list and ends the row, whose first places
	// are the ones to be seen.
	@NonNull
	private List<Act> acts(boolean byName) {
		List<Act> acts = new ArrayList<>();
		if (edits == null || host == null) {
			return acts;
		}
		Context context = row.getContext();
		if (edits.canFind()) {
			acts.add(new Act(context.getText(byName ? R.string.find
					: R.string.find_or_go_to), R.drawable.ic_search,
					edits::onFind));
		}
		acts.add(byName ? acts.size() : 0, new Act(
				context.getText(R.string.add_uniform), R.drawable.ic_add,
				host::add));
		if (back != null) {
			acts.add(byName ? acts.size() : 0, back);
		}
		return acts;
	}

	private void showNamed() {
		List<Act> acts = acts(true);
		boolean same = acts.size() == shown.size();
		for (int i = 0; same && i < acts.size(); ++i) {
			same = acts.get(i).title().toString().contentEquals(
					shown.get(i).title());
		}
		shown = acts;
		if (same) {
			return;
		}
		namedRow.removeAllViews();
		LayoutInflater inflater = LayoutInflater.from(row.getContext());
		for (int i = 0; i < acts.size(); ++i) {
			int at = i;
			MaterialButton button = (MaterialButton) inflater.inflate(
					R.layout.named_tool, namedRow, false);
			button.setText(acts.get(i).title());
			button.setIconResource(acts.get(i).icon());
			button.setOnClickListener(v -> shown.get(at).run().run());
			namedRow.addView(button);
		}
	}

	// Under the row, over the keyboard, which it covers and does not close:
	// what is typed into stays in sight. Android's own drop-downs go above
	// the row there, over the code, as they are placed in what the keyboard
	// leaves free (PopupWindow.findDropDownPosition). Above it stands only
	// where the keyboard takes nothing of the window.
	private void showList() {
		closeList();
		Context context = row.getContext();
		LinearLayout acts = new LinearLayout(context);
		acts.setOrientation(LinearLayout.VERTICAL);
		LayoutInflater inflater = LayoutInflater.from(context);
		for (Act act : acts(false)) {
			TextView item = (TextView) inflater.inflate(R.layout.typing_act,
					acts, false);
			item.setText(act.title());
			((MaterialButton) item).setIconResource(act.icon());
			item.setOnClickListener(v -> {
				closeList();
				act.run().run();
			});
			acts.addView(item);
		}
		ScrollView scroll = new ScrollView(context);
		scroll.addView(acts);
		int[] at = new int[2];
		row.getLocationInWindow(at);
		View window = row.getRootView();
		int gap = row.getResources().getDimensionPixelSize(
				R.dimen.typing_list_gap);
		int left = at[0] + row.getPaddingLeft() + gap;
		PopupWindow popup = new PopupWindow(scroll, 0, 0, true);
		popup.setBackgroundDrawable(ContextCompat.getDrawable(context,
				R.drawable.background_popup));
		popup.setElevation(row.getResources().getDimension(
				R.dimen.typing_list_elevation));
		popup.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
		popup.setClippingEnabled(false);
		scroll.measure(View.MeasureSpec.makeMeasureSpec(window.getWidth() -
						2 * left, View.MeasureSpec.AT_MOST),
				View.MeasureSpec.UNSPECIFIED);
		// The background's own padding, above and below.
		int padding = 2 * gap;
		int wanted = scroll.getMeasuredHeight() + padding;
		WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(row);
		Insets bars = insets != null ? insets.getInsets(
				WindowInsetsCompat.Type.systemBars()) : Insets.NONE;
		int below = window.getHeight() - bars.bottom - at[1] -
				row.getHeight() - 2 * gap;
		int above = at[1] - bars.top - 2 * gap;
		boolean up = below < wanted && above > below;
		int height = Math.min(wanted, up ? above : below);
		popup.setWidth(scroll.getMeasuredWidth());
		popup.setHeight(height);
		popup.setOnDismissListener(() -> list = null);
		list = popup;
		popup.showAtLocation(row, Gravity.TOP | Gravity.LEFT, left,
				up ? at[1] - gap - height : at[1] + row.getHeight() + gap);
	}

	void closeList() {
		if (list != null) {
			list.dismiss();
		}
	}

	private static void set(@NonNull View view, boolean visible) {
		int visibility = visible ? View.VISIBLE : View.GONE;
		if (view.getVisibility() != visibility) {
			view.setVisibility(visibility);
		}
	}
}
