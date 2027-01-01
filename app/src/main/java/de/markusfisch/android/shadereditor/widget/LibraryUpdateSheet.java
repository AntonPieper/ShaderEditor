package de.markusfisch.android.shadereditor.widget;

import android.annotation.SuppressLint;
import android.content.Context;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.widget.TextViewCompat;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.checkbox.MaterialCheckBox;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.managers.ChangeTimes;
import de.markusfisch.android.shadereditor.project.HalfUpdate;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.LibraryCalls;
import de.markusfisch.android.shadereditor.project.LibraryUpdate;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;

/**
 * A copy and the library it came from are not the same: which of them takes
 * the other's place, and what that does to the calls and the files.
 */
public final class LibraryUpdateSheet {
	public interface Chosen {
		void apply(@NonNull LibraryUpdate.Side side, boolean keep);

		/** The sheet was put away, the tick as the person set it. */
		default void putAway(boolean keep) {
		}

		/** Open file to decide its conflicts, or, for null, the first. */
		void decide(@Nullable String file);

		/** What clash, a file that is taken whole, is to be. */
		void choose(@NonNull HalfUpdate.Clash clash,
				@NonNull HalfUpdate.Choice choice);

		/** Give up what was decided, once the user says so. */
		void abort();
	}

	private final Context context;
	private final View view;
	private final String project;
	private LibraryUpdate.Compared compared;
	private Chosen chosen;
	private LibraryUpdate.Side side;
	/** The sheet's window, once it is shown. */
	public BottomSheetDialog dialog;

	// The sheet gives its content a parent only once it is set.
	@SuppressLint("InflateParams")
	private LibraryUpdateSheet(@NonNull Context context,
			@NonNull LibraryUpdate.Compared compared,
			@NonNull String project) {
		this.context = context;
		this.compared = compared;
		this.project = project;
		view = LayoutInflater.from(context).inflate(
				R.layout.sheet_library_update, null);
	}

	/** project: the name of the shader's folder, which has the copy. */
	@NonNull
	public static LibraryUpdateSheet show(@NonNull Context context,
			@NonNull LibraryUpdate.Compared compared, @NonNull String project,
			@NonNull Chosen chosen) {
		LibraryUpdateSheet sheet = new LibraryUpdateSheet(context, compared,
				project);
		sheet.show(chosen);
		return sheet;
	}

	/** More of it is decided: the same sheet, where it was. */
	public void update(@NonNull LibraryUpdate.Compared compared,
			@NonNull Chosen chosen) {
		this.compared = compared;
		this.chosen = chosen;
		view.findViewById(R.id.library_sides).setVisibility(View.GONE);
		what();
		choose(compared.take());
	}

	// Whether what is chosen puts both into the copy.
	private boolean merges() {
		return side != null && compared.of(side).merges();
	}

	// Of a merge that waits there is nothing to choose; else its side says it.
	private void what() {
		if (compared.merges()) {
			TextView what = view.findViewById(R.id.library_from);
			what.setVisibility(View.VISIBLE);
			what.setText(context.getString(R.string.library_merge_what,
					project));
		}
	}

	private void show(@NonNull Chosen chosen) {
		this.chosen = chosen;
		String name = compared.copy().getFileName();
		String published = compared.published();
		String title = context.getString(published != null
				? R.string.library_update : R.string.library_differs, name);
		((TextView) view.findViewById(R.id.library_name)).setText(title);
		if (published != null) {
			// The copy is what may change: there is nothing to choose.
			TextView from = view.findViewById(R.id.library_from);
			from.setVisibility(View.VISIBLE);
			String author = published.substring(0, published.indexOf('/'));
			// The same version again puts back what is missing.
			from.setText(published.equals(compared.was())
					? context.getString(R.string.library_by_version, author,
							LibraryAdding.version(published))
					: context.getString(R.string.library_versions, author,
							LibraryAdding.version(compared.was()),
							LibraryAdding.version(published)));
			if (compared.unknown()) {
				from.append("\n" + context.getString(
						R.string.library_base_unknown,
						LibraryAdding.version(compared.was())));
			}
			int had = LibraryAdding.version(compared.was());
			// What a user of drag@1 need not write any more.
			if ("shadereditor/drag@2".equals(published) && had < 2) {
				from.append("\n" + context.getString(
						R.string.library_news_drag));
			}
			// Where the control chose the phone, in the text or in Adjust,
			// the same names hear the microphone now.
			if ("shadereditor/spectrum@6".equals(published) && had < 5) {
				from.append("\n" + context.getString(
						R.string.library_news_spectrum));
			}
			view.findViewById(R.id.library_sides).setVisibility(View.GONE);
			choose(compared.take());
		} else if (compared.merges()) {
			update(compared, chosen);
		} else {
			sides(name);
		}
		view.findViewById(R.id.library_cut).setVisibility(compared.cut()
				? View.VISIBLE : View.GONE);
		// Nothing is lost where the user changed nothing. Worked out anew when
		// the sheet comes back, but for what the person set: the tag says they
		// did.
		String was = compared.was();
		MaterialCheckBox keep = view.findViewById(R.id.library_keep);
		keep.setSaveEnabled(false);
		keep.setOnClickListener(v -> v.setTag(true));
		HalfUpdate half = (compared.merge() != null
				? compared.merge() : compared).half();
		Boolean ticked = half != null ? half.keeps() : null;
		keep.setTag(ticked != null ? true : null);
		keep.setChecked(ticked != null ? ticked : was == null ||
				compared.unknown() || !compared.yours().isEmpty());
		dialog = LibrarySheet.dialog(context, view, title);
		dialog.setOnCancelListener(d -> {
			if (keep.getTag() != null) {
				this.chosen.putAway(keep.isChecked());
			}
		});
		view.findViewById(R.id.library_cancel).setOnClickListener(v -> {
			if (compared.canAbort()) {
				this.chosen.abort();
			} else {
				dialog.cancel();
			}
		});
		view.findViewById(R.id.library_apply).setOnClickListener(v -> {
			// A second tap comes after the sheet was answered.
			if (!dialog.isShowing() || side == null) {
				return;
			}
			dialog.dismiss();
			if (isOpen(true)) {
				this.chosen.decide(null);
			} else {
				this.chosen.apply(side, ((MaterialCheckBox) view.findViewById(
						R.id.library_keep)).isChecked());
			}
		});
		dialog.show();
	}

	// Whether a file of the side is open, one with text, or any.
	private boolean isOpen(boolean text) {
		for (HalfUpdate.Clash clash : side.clashes()) {
			if (clash.open() > 0 && (clash.isText() || !text)) {
				return true;
			}
		}
		return false;
	}

	private void clashes() {
		int version = LibraryAdding.version(compared.published());
		List<HalfUpdate.Clash> clashes = side.clashes();
		TextView heading = view.findViewById(R.id.library_clashes_heading);
		heading.setVisibility(clashes.isEmpty() ? View.GONE : View.VISIBLE);
		heading.setText(merges()
				? context.getString(R.string.library_both_have)
				: context.getString(R.string.library_both_changed, version));
		LinearLayout list = view.findViewById(R.id.library_clashes);
		ConflictRow.count(list, clashes.size());
		for (int i = 0; i < clashes.size(); ++i) {
			HalfUpdate.Clash clash = clashes.get(i);
			View row = list.getChildAt(i);
			boolean open = clash.open() > 0;
			ConflictRow.bind(row, clash.file(), !open
					? context.getString(R.string.merge_decided)
					: clash.isText()
					? context.getResources().getQuantityString(
							R.plurals.merge_conflicts, clash.open(),
							clash.open())
					: context.getString(R.string.merge_open), open,
					clash.isText() ? () -> {
						dialog.dismiss();
						chosen.decide(clash.file());
					} : null, true);
			boolean gone = clash.theirs() == null;
			side(row, clash, HalfUpdate.Choice.YOURS, gone
					? context.getString(R.string.merge_keep_it) + "\n" +
							context.getString(R.string.library_changed_by_you)
					: merges() ? project : context.getString(
							R.string.merge_yours));
			side(row, clash, HalfUpdate.Choice.THEIRS, gone
					? context.getString(R.string.merge_delete_it) + "\n" +
							context.getString(R.string.library_not_in_version,
									version)
					: merges() ? context.getString(R.string.library_side)
					: context.getString(R.string.library_version, version));
		}
		((TextView) view.findViewById(R.id.library_cancel)).setText(
				!compared.canAbort() ? android.R.string.cancel : merges()
						? R.string.library_merge_abort
						: R.string.library_abort);
	}

	private void side(@NonNull View row, @NonNull HalfUpdate.Clash clash,
			@NonNull HalfUpdate.Choice choice, @NonNull String what) {
		ConflictRow.side(row, choice == HalfUpdate.Choice.YOURS, clash.file(),
				what, clash.choice() == choice, true,
				() -> chosen.choose(clash, choice));
	}

	private void sides(@NonNull String name) {
		RadioButton put = view.findViewById(R.id.library_put);
		RadioButton take = view.findViewById(R.id.library_take);
		RadioButton both = view.findViewById(R.id.library_both);
		LibraryUpdate.Compared merge = compared.merge();
		both.setVisibility(merge != null ? View.VISIBLE : View.GONE);
		if (merge != null) {
			choice(both, merge.take(), context.getString(
					R.string.library_merge));
			both.setOnCheckedChangeListener((button, checked) ->
					choose(checked ? merge.take() : side));
		}
		choice(put, compared.put(), context.getString(R.string.library_put,
				project, name));
		choice(take, compared.take(), context.getString(R.string.library_take,
				name, project));
		LibraryUpdate.Side later = compared.later();
		choose(null);
		// Also when the sheet comes back with what was checked.
		put.setOnCheckedChangeListener((button, checked) ->
				choose(checked ? compared.put() : side));
		take.setOnCheckedChangeListener((button, checked) ->
				choose(checked ? compared.take() : side));
		put.setChecked(later == compared.put());
		take.setChecked(later == compared.take());
	}

	private void choice(@NonNull RadioButton button,
			@NonNull LibraryUpdate.Side of, @NonNull String text) {
		boolean offered = of.refused() == null && of.changes();
		button.setText(lines(text, of.refused() != null
				? SaidWords.of(context, of.refused())
				: !of.changes() ? context.getString(
						R.string.library_nothing_to_do)
				: compared.of(of).merges() ? context.getString(
						R.string.library_merge_what, project)
				: of.changed() == ProjectStore.UNKNOWN
				? context.getString(R.string.library_changed_unknown)
				: context.getString(R.string.library_changed,
						ChangeTimes.ago(context, of.changed(),
								System.currentTimeMillis()))));
		button.setEnabled(offered);
	}

	// Show what putting side there does; null while none is chosen.
	private void choose(@Nullable LibraryUpdate.Side side) {
		this.side = side;
		view.findViewById(R.id.library_what).setVisibility(side != null
				? View.VISIBLE : View.GONE);
		TextView apply = view.findViewById(R.id.library_apply);
		apply.setEnabled(side != null && (isOpen(true) || !isOpen(false)));
		apply.setText(side != null && isOpen(true)
				? context.getString(R.string.merge_decide)
				: compared.published() != null
				? context.getString(R.string.library_update_now)
				: merges() ? context.getString(R.string.library_merge_now)
				: side == compared.take()
				? context.getString(R.string.library_take_now, project)
				: context.getString(R.string.library_put_now));
		if (side == null) {
			return;
		}
		clashes();
		LinearLayout calls = view.findViewById(R.id.library_calls);
		calls.removeAllViews();
		for (LibraryCalls.Call call : side.calls().calls()) {
			String name = call.name() + (call.function() ? "()" : "");
			String title = switch (call.fate()) {
				case GONE -> context.getString(R.string.library_call_gone,
						name);
				case MOVED -> context.getString(R.string.library_call_moved,
						name, call.to());
				case CHANGED -> context.getString(
						R.string.library_call_changed, name);
				case TWICE -> context.getString(R.string.library_call_twice,
						name, call.to());
				case UNKNOWN -> context.getString(R.string.library_unread,
						name);
				case FITS -> name;
			};
			boolean fits = call.fate() == LibraryCalls.Fate.FITS;
			row(calls, fits ? R.drawable.ic_check : R.drawable.ic_warning,
					lines(title, fits ? context.getString(
							R.string.library_call_fits) : places(call.lines())));
		}
		List<String> unread = side.calls().unread();
		if (!unread.isEmpty()) {
			row(calls, R.drawable.ic_warning, context.getString(
					R.string.library_unread, unread.size() > 3
							? context.getString(R.string.rename_also_more,
							unread.get(0), unread.size() - 1)
							: TextUtils.join(", ", unread)));
		}
		view.findViewById(R.id.library_calls_heading).setVisibility(
				calls.getChildCount() > 0 ? View.VISIBLE : View.GONE);
		((TextView) view.findViewById(R.id.library_files_heading)).setText(
				context.getString(R.string.library_changes_in,
						shown(side.target())));
		LinearLayout files = view.findViewById(R.id.library_files);
		files.removeAllViews();
		for (String file : side.dropped()) {
			row(files, R.drawable.ic_warning, lines(file, context.getString(
					R.string.library_decided_goes)));
		}
		Set<String> decided = new HashSet<>(side.dropped());
		for (HalfUpdate.Clash clash : side.clashes()) {
			decided.add(clash.file());
		}
		for (Map.Entry<String, LibraryUpdate.State> file :
				side.files().entrySet()) {
			LibraryUpdate.State state = file.getValue();
			// What the user wrote into a copy is told before it goes.
			// Without a merge, side.lost() is null: any change goes.
			boolean lost = (side.lost() != null ? side.lost()
					: compared.yours()).contains(file.getKey()) &&
					state != LibraryUpdate.State.NEW;
			if (decided.contains(file.getKey()) && !lost) {
				continue;
			}
			boolean stays = state == LibraryUpdate.State.KEPT ||
					state == LibraryUpdate.State.ONLY ||
					state == LibraryUpdate.State.MERGED;
			row(files, lost ? R.drawable.ic_warning : stays
							? R.drawable.ic_check : R.drawable.ic_code,
					lines(file.getKey(), context.getString(lost
							? R.string.library_file_yours
							: switch (state) {
								case CHANGES -> R.string.library_file_changes;
								case NEW -> R.string.library_file_new;
								case GOES -> R.string.library_file_goes;
								case KEPT -> R.string.library_file_kept;
								case MERGED -> R.string.library_file_merged;
								case ONLY -> R.string.library_file_only;
							})));
		}
		if (!side.needed().isEmpty()) {
			row(files, R.drawable.ic_package, lines(
					TextUtils.join(", ", side.needed()),
					context.getString(R.string.library_needed,
							compared.copy().getFileName())));
		}
		for (LibraryAdding.Older older : side.older()) {
			row(files, R.drawable.ic_package, LibrarySheet.older(context,
					older));
		}
		view.findViewById(R.id.library_files_heading).setVisibility(
				files.getChildCount() > 0 ? View.VISIBLE : View.GONE);
		// The shader changes only where its copy takes the other's place.
		view.findViewById(R.id.library_looks).setVisibility(
				side == compared.put() ? View.GONE : View.VISIBLE);
		((MaterialCheckBox) view.findViewById(R.id.library_keep)).setText(
				lines(context.getString(R.string.library_keep),
						context.getString(R.string.library_keep_in,
								shown(side.keep()))));
	}

	@NonNull
	private String places(@NonNull Map<ProjectPath, Set<Integer>> lines) {
		List<String> places = new ArrayList<>();
		for (Map.Entry<ProjectPath, Set<Integer>> file : lines.entrySet()) {
			Set<Integer> numbers = file.getValue();
			places.add(numbers.size() == 1
					? context.getString(R.string.rename_also_line,
							numbers.iterator().next(), file.getKey())
					: context.getString(R.string.rename_also_lines,
							TextUtils.join(", ", numbers), file.getKey()));
		}
		return TextUtils.join("\n", places);
	}

	@NonNull
	public static String shown(@NonNull ProjectPath path) {
		return path.toString().replace("/", " / ");
	}

	@NonNull
	static TextView row(@NonNull LinearLayout rows, int icon,
			@NonNull CharSequence text) {
		Context context = rows.getContext();
		TextView row = (TextView) LayoutInflater.from(context).inflate(
				R.layout.row_library_update, rows, false);
		row.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
		row.setText(text);
		if (icon == R.drawable.ic_warning) {
			TextViewCompat.setCompoundDrawableTintList(row,
					ContextCompat.getColorStateList(context,
							R.color.se_warning));
		}
		rows.addView(row);
		return row;
	}

	@NonNull
	static CharSequence lines(@NonNull String text,
			@NonNull String below) {
		return LibrarySheet.lines(new SpannableStringBuilder(), text, below);
	}
}
