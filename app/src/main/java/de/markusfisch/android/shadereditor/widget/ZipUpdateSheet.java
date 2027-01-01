package de.markusfisch.android.shadereditor.widget;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.managers.ChangeTimes;
import de.markusfisch.android.shadereditor.project.HalfUpdate;
import de.markusfisch.android.shadereditor.project.LibraryUpdate;
import de.markusfisch.android.shadereditor.project.ZipFound;

/** A ZIP is another version of a shader that is there: update that one? */
public final class ZipUpdateSheet {
	public interface Chosen {
		void update();

		/** It is to go into a new folder. */
		void beside();

		/** Whether the wallpaper is to come along. */
		void wallpaper(boolean too);

		/** Take choice for the file of clash; null: decide it in its text. */
		void decide(@NonNull HalfUpdate.Clash clash,
				@Nullable HalfUpdate.Choice choice);

		/** What is decided is to go. */
		void abort();
	}

	private final Context context;
	// Of the one found, once the ZIP is read: more than one may be called so.
	private String name;
	private final Chosen chosen;
	private final View view;
	// Below those of the layout that are above.
	private final LinearLayout rows;
	private final int above;
	@Nullable
	private ZipFound shown;
	// Whether the tick is there.
	private boolean ticks;
	private final BottomSheetDialog dialog;

	/**
	 * Shown while the ZIP is read, see {@link #show}.
	 *
	 * @param name the shader's
	 * @param gone runs once the sheet is dismissed
	 */
	@SuppressLint("InflateParams")
	public ZipUpdateSheet(@NonNull Context context, @NonNull String name,
			@NonNull Chosen chosen, @NonNull Runnable gone) {
		this.context = context;
		this.name = name;
		this.chosen = chosen;
		view = LayoutInflater.from(context).inflate(
				R.layout.sheet_zip_update, null);
		rows = view.findViewById(R.id.library_content);
		above = rows.getChildCount();
		dialog = new BottomSheetDialog(context);
		dialog.setOnDismissListener(d -> gone.run());
		title(R.string.library_update);
		LibrarySheet.stand(dialog, view, view.findViewById(
				R.id.library_buttons), context.getString(
				R.string.library_update, name));
		dialog.show();
	}

	public void dismiss() {
		dialog.dismiss();
	}

	private void title(int title) {
		String text = context.getString(title, name);
		((TextView) view.findViewById(R.id.library_name)).setText(text);
		dialog.setTitle(text);
	}

	/**
	 * Ask about found; null while the ZIP is read. busy: it is being written,
	 * and nothing can be chosen. too: whether the wallpaper comes along, null
	 * where it is another.
	 */
	public void show(@Nullable ZipFound found, boolean busy,
			@Nullable Boolean too) {
		if (found != null && found == shown && !busy &&
				ticks == (too != null)) {
			return;
		}
		ticks = too != null;
		shown = busy ? null : found;
		dialog.setCancelable(!busy);
		visible(R.id.library_cancel, !busy);
		boolean begun = found != null && found.begun();
		TextView cancel = view.findViewById(R.id.library_cancel);
		cancel.setText(begun ? R.string.library_abort
				: android.R.string.cancel);
		cancel.setOnClickListener(v -> {
			if (begun) {
				chosen.abort();
			} else {
				dialog.cancel();
			}
		});
		visible(R.id.zip_progress, busy || found == null);
		visible(R.id.library_apply, !busy && found != null);
		rows.removeViews(above, rows.getChildCount() - above);
		if (busy || found == null) {
			return;
		}
		boolean blocked = !found.lost().isEmpty();
		HalfUpdate.Clash open = blocked ? null : found.open();
		name = found.folder().getFileName();
		title(found.older() ? R.string.zip_older_title
				: R.string.library_update);
		long now = System.currentTimeMillis();
		String zip = ChangeTimes.describe(context, found.time(false), now);
		String had = ChangeTimes.describe(context, found.time(true), now);
		if (zip != null && had != null) {
			((TextView) view.findViewById(R.id.library_from)).setText(
					context.getString(R.string.zip_times, zip, had));
		}
		fill(found);
		MaterialButton apply = view.findViewById(R.id.library_apply);
		apply.setEnabled(open == null || open.isText());
		apply.setText(blocked ? R.string.zip_new_folder : open != null
				? R.string.merge_decide : found.older()
				? R.string.zip_take_older : R.string.library_update_now);
		if (found.older() && !blocked && open == null) {
			// No blue button, as one that is only tonal.
			apply.setBackgroundTintList(colour(
					com.google.android.material
					.R.attr.colorSecondaryContainer));
			apply.setTextColor(colour(com.google.android.material
					.R.attr.colorOnSecondaryContainer));
		}
		apply.setOnClickListener(v -> {
			if (blocked) {
				chosen.beside();
			} else if (open != null) {
				chosen.decide(open, null);
			} else {
				chosen.update();
			}
		});
		if (!blocked) {
			if (too != null) {
				CheckBox tick = (CheckBox) LayoutInflater.from(context).inflate(
						R.layout.row_zip_wallpaper, rows, false);
				tick.setChecked(too);
				tick.setOnCheckedChangeListener((box, is) ->
						chosen.wallpaper(is));
				rows.addView(tick);
			}
			row(R.drawable.ic_new_folder, context.getString(
					R.string.zip_new_folder)).setOnClickListener(v ->
					chosen.beside());
		}
	}

	@NonNull
	private ColorStateList colour(int of) {
		return ColorStateList.valueOf(MaterialColors.getColor(view, of));
	}

	private void visible(int id, boolean visible) {
		view.findViewById(id).setVisibility(visible ? View.VISIBLE
				: View.GONE);
	}

	private void fill(@NonNull ZipFound found) {
		if (!found.lost().isEmpty()) {
			heading(R.string.zip_both);
			for (String file : found.lost()) {
				row(R.drawable.ic_warning, file);
			}
			row(0, context.getString(R.string.zip_both_beside, name));
		} else if (!found.clashes().isEmpty()) {
			heading(R.string.zip_both);
			clashes(found.clashes());
		}
		List<String> yours = found.files(LibraryUpdate.State.KEPT);
		List<String> merged = found.files(LibraryUpdate.State.MERGED);
		if (!yours.isEmpty() || !merged.isEmpty() ||
				!found.values().isEmpty() || !found.dropped().isEmpty()) {
			heading(R.string.zip_yours);
		} else if (found.lost().isEmpty() && found.clashes().isEmpty()) {
			row(R.drawable.ic_check, context.getString(
					R.string.zip_nothing_yours));
		}
		if (!found.values().isEmpty()) {
			row(R.drawable.ic_tune, LibraryUpdateSheet.lines(
					TextUtils.join(", ", found.values()),
					context.getString(R.string.zip_values_stay)));
		}
		for (String file : yours) {
			row(R.drawable.ic_check, LibraryUpdateSheet.lines(file,
					context.getString(found.isGone(file)
							? R.string.zip_stays_deleted
							: R.string.library_file_kept)));
		}
		for (String file : found.dropped()) {
			row(R.drawable.ic_warning, LibraryUpdateSheet.lines(file,
					context.getString(R.string.library_decided_goes)));
		}
		for (String file : merged) {
			row(R.drawable.ic_check, LibraryUpdateSheet.lines(file,
					context.getString(R.string.library_file_merged)));
		}
		List<String> says = new ArrayList<>();
		List<String> comes = new ArrayList<>();
		LibraryUpdate.State[] states = {LibraryUpdate.State.CHANGES,
				LibraryUpdate.State.NEW, LibraryUpdate.State.GOES};
		int[] counts = {R.plurals.zip_changed, R.plurals.zip_new,
				R.plurals.zip_goes};
		int[] fates = {R.string.library_file_changes,
				R.string.library_file_new, R.string.library_file_goes};
		for (int i = 0; i < states.length; ++i) {
			List<String> files = found.files(states[i]);
			if (states[i] == LibraryUpdate.State.CHANGES) {
				files.addAll(merged);
			}
			if (!files.isEmpty()) {
				says.add(context.getResources().getQuantityString(counts[i],
						files.size(), files.size()));
			}
			for (String file : files) {
				comes.add(file + " · " + context.getString(fates[i]));
			}
		}
		if (says.isEmpty() && !(found.clashes().isEmpty() &&
				found.lost().isEmpty())) {
			// What it changes is asked above.
			return;
		}
		heading(R.string.zip_brings);
		if (says.isEmpty()) {
			row(R.drawable.ic_check, context.getString(
					R.string.library_nothing_to_do));
			return;
		}
		TextView all = row(R.drawable.ic_code, TextUtils.join(", ", says));
		TextView each = row(0, TextUtils.join("\n", comes));
		all.setOnClickListener(v -> open(all, each, each.getVisibility() !=
				View.VISIBLE));
		open(all, each, false);
	}

	private void clashes(@NonNull List<HalfUpdate.Clash> clashes) {
		LinearLayout list = new LinearLayout(context);
		list.setOrientation(LinearLayout.VERTICAL);
		rows.addView(list);
		ConflictRow.count(list, clashes.size());
		String zip = context.getString(R.string.zip_side);
		for (int i = 0; i < clashes.size(); ++i) {
			HalfUpdate.Clash clash = clashes.get(i);
			ConflictRow.clash(list.getChildAt(i), clash,
					context.getString(R.string.merge_yours), zip, zip,
					choice -> chosen.decide(clash, choice));
		}
	}

	private void open(@NonNull TextView all, @NonNull View each,
			boolean open) {
		each.setVisibility(open ? View.VISIBLE : View.GONE);
		all.setCompoundDrawablesRelativeWithIntrinsicBounds(
				R.drawable.ic_code, 0, open
						? R.drawable.ic_keyboard_arrow_up
						: R.drawable.ic_keyboard_arrow_down, 0);
		ViewCompat.setStateDescription(all, context.getString(open
				? R.string.a11y_expanded : R.string.a11y_collapsed));
	}

	private void heading(int text) {
		TextView heading = row(0, context.getString(text));
		heading.setTextAppearance(com.google.android.material.R.style
				.TextAppearance_Material3_TitleSmall);
		heading.setTextColor(colour(
				androidx.appcompat.R.attr.colorPrimary));
		ViewCompat.setAccessibilityHeading(heading, true);
	}

	@NonNull
	private TextView row(int icon, @NonNull CharSequence text) {
		return LibraryUpdateSheet.row(rows, icon, text);
	}
}
