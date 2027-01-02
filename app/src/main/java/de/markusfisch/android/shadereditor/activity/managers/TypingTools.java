package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.util.Supplier;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.view.MenuFocus;

/**
 * What the row at the keyboard has besides what is typed: Undo and a list
 * before it, Redo and, over a keyboard on the screen, the way to the picture
 * behind it.
 */
final class TypingTools {
	private final View row;
	private final View undo;
	private final View more;
	private final View divider;
	private final View redo;
	private final View end;
	// The last tap on Redo was its last for now: it stays, greyed.
	private boolean redone;
	private final View code;
	@Nullable
	private MainMenuManager.EditorActions edits;
	@Nullable
	private Runnable add;
	// Whether the code has the focus.
	private Supplier<Boolean> focus = () -> false;
	// "Back to ..." and what it does, null for nowhere.
	@Nullable
	private Act back;
	// What the caret's place offers that the row has no room for, and the
	// picture's values where its key is not there.
	private Supplier<List<Act>> offered = List::of;
	private Supplier<Act> values = () -> null;
	@Nullable
	private PopupWindow list;

	TypingTools(@NonNull View row) {
		this.row = row;
		undo = row.findViewById(R.id.tool_undo);
		more = row.findViewById(R.id.tool_more);
		divider = row.findViewById(R.id.tool_divider);
		redo = row.findViewById(R.id.tool_redo);
		end = row.findViewById(R.id.tool_end);
		code = row.findViewById(R.id.tool_code);
		// All of the row's height is for its text, which grows.
		View state = row.findViewById(R.id.tool_state);
		state.setPadding(state.getPaddingLeft(), 0,
				state.getPaddingRight(), 0);
		for (View tool : new View[]{undo, more, redo}) {
			ViewCompat.setTooltipText(tool, tool.getContentDescription());
		}
		more.setOnClickListener(v -> showList());
	}

	void setHost(@NonNull MainMenuManager.EditorActions edits,
			@NonNull Runnable add, @NonNull Supplier<Boolean> focus) {
		this.edits = edits;
		this.add = add;
		this.focus = focus;
		undo.setOnClickListener(v -> {
			edits.onUndo();
			showEdits();
		});
		redo.setOnClickListener(v -> {
			edits.onRedo();
			redone = true;
			showEdits();
		});
	}

	boolean hasCodeFocus() {
		return focus.get();
	}

	void setBack(@Nullable Act back) {
		this.back = back;
	}

	/** Ask as the list opens for what the row has no place for. */
	void setAside(@NonNull Supplier<List<Act>> offered,
			@NonNull Supplier<Act> values) {
		this.offered = offered;
		this.values = values;
	}

	/** Show the tools, for a keyboard on the screen or for another. */
	void show(boolean onScreen) {
		set(undo, true);
		set(more, true);
		set(divider, true);
		set(end, onScreen);
		showEdits();
	}

	/** Take that the text is another, by an edit or of another file. */
	void textChanged() {
		redone = false;
		showEdits();
	}

	/** Show which of Undo and Redo do something now. */
	void showEdits() {
		if (edits != null) {
			undo.setEnabled(edits.canUndo());
			set(redo, edits.canRedo() || redone);
			redo.setEnabled(edits.canRedo());
		}
	}

	/** The way to the picture stands where no state is to be told. */
	void setHasState(boolean hasState) {
		set(code, !hasState);
	}

	@NonNull
	private List<Act> acts() {
		List<Act> acts = new ArrayList<>();
		if (edits == null || add == null) {
			return acts;
		}
		Context context = row.getContext();
		if (back != null) {
			acts.add(back);
		}
		acts.addAll(offered.get());
		if (edits.canGoTo()) {
			acts.add(Act.goTo(context, edits::onGoTo));
		}
		acts.add(new Act(context.getText(R.string.add_uniform),
				R.drawable.ic_add, add));
		int describes = edits.describes();
		if (describes != 0) {
			acts.add(new Act(context.getText(describes),
					R.drawable.ic_edit, edits::onDescribe));
		}
		if (edits.canFind()) {
			acts.add(new Act(context.getText(R.string.find),
					R.drawable.ic_search, edits::onFind));
		}
		Act picture = values.get();
		if (picture != null) {
			acts.add(picture);
		}
		return acts;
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
		for (Act act : acts()) {
			TextView item = (TextView) inflater.inflate(R.layout.typing_act,
					acts, false);
			item.setText(act.title());
			((MaterialButton) item).setIconResource(act.icon());
			item.setOnClickListener(v -> {
				MenuFocus.keep();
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
		Runnable back = MenuFocus.opened(more);
		popup.setOnDismissListener(() -> {
			list = null;
			back.run();
		});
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
