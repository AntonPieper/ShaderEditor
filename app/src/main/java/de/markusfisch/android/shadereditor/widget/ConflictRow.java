package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.util.Consumer;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.HalfUpdate;

/** A file that both sides of a merge changed, in the sheet of any merge. */
public final class ConflictRow {
	private ConflictRow() {
	}

	/** So many rows in list; they stay, or TalkBack would lose its place. */
	public static void count(@NonNull ViewGroup list, int count) {
		while (list.getChildCount() > count) {
			list.removeViewAt(count);
		}
		while (list.getChildCount() < count) {
			LayoutInflater.from(list.getContext()).inflate(
					R.layout.row_conflict, list);
		}
	}

	/** edit: decide it in the editor; else a side is chosen, if sides. */
	public static void bind(@NonNull View row, @NonNull String file,
			@NonNull String says, boolean open, @Nullable Runnable edit,
			boolean sides) {
		((TextView) row.findViewById(R.id.conflict_file)).setText(file);
		TextView state = row.findViewById(R.id.conflict_state);
		state.setText(says);
		state.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0,
				edit != null ? R.drawable.ic_chevron_right : 0, 0);
		state.setTextColor(ContextCompat.getColor(row.getContext(), open
				? R.color.se_warning
				: R.color.se_shared));
		View line = row.findViewById(R.id.conflict_file_row);
		line.setOnClickListener(edit != null ? v -> edit.run() : null);
		line.setClickable(edit != null);
		line.setFocusable(edit != null);
		((View) row.findViewById(R.id.conflict_yours_card).getParent())
				.setVisibility(sides && edit == null
						? View.VISIBLE : View.GONE);
	}

	/**
	 * The file of clash, with the names of its sides; gone: why theirs has
	 * none. decide gets the side chosen, or null: it is decided in its text.
	 */
	static void clash(@NonNull View row, @NonNull HalfUpdate.Clash clash,
			@NonNull String yours, @NonNull String theirs,
			@NonNull String gone, @NonNull Consumer<HalfUpdate.Choice> decide) {
		Context context = row.getContext();
		boolean open = clash.open() > 0;
		bind(row, clash.file(), !open
				? context.getString(R.string.merge_decided)
				: clash.isText()
				? context.getResources().getQuantityString(
						R.plurals.merge_conflicts, clash.open(), clash.open())
				: context.getString(R.string.merge_open), open,
				clash.isText() ? () -> decide.accept(null) : null, true);
		if (clash.theirs() == null) {
			yours = context.getString(R.string.merge_keep_it) + "\n" +
					context.getString(R.string.library_changed_by_you);
			theirs = context.getString(R.string.merge_delete_it) + "\n" + gone;
		}
		for (HalfUpdate.Choice side : new HalfUpdate.Choice[]{
				HalfUpdate.Choice.YOURS, HalfUpdate.Choice.THEIRS}) {
			boolean first = side == HalfUpdate.Choice.YOURS;
			side(row, first, clash.file(), first ? yours : theirs,
					clash.choice() == side, true, () -> decide.accept(side));
		}
	}

	/** One of the two sides of file: the one that stands first, or not. */
	public static void side(@NonNull View row, boolean first,
			@NonNull String file, @NonNull String what, boolean chosen,
			boolean enabled, @NonNull Runnable choose) {
		CompoundButton button = row.findViewById(first
				? R.id.conflict_yours : R.id.conflict_theirs);
		MaterialCardView card = row.findViewById(first
				? R.id.conflict_yours_card : R.id.conflict_theirs_card);
		button.setText(what);
		button.setContentDescription(file + ", " + what.replace("\n", ", "));
		button.setChecked(chosen);
		button.setEnabled(enabled);
		button.setOnClickListener(v -> {
			// Shown once it is so.
			button.setChecked(chosen);
			choose.run();
		});
		card.setOnClickListener(v -> button.performClick());
		card.setStrokeColor(MaterialColors.getColor(card, chosen
				? androidx.appcompat.R.attr.colorPrimary
				: com.google.android.material.R.attr.colorOutline));
	}
}
