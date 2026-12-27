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
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.managers.ChangeTimes;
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
	}

	private final Context context;
	private final View view;
	private final LibraryUpdate.Compared compared;
	private final String project;
	private LibraryUpdate.Side side;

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
	public static BottomSheetDialog show(@NonNull Context context,
			@NonNull LibraryUpdate.Compared compared, @NonNull String project,
			@NonNull Chosen chosen) {
		return new LibraryUpdateSheet(context, compared, project)
				.show(chosen);
	}

	@NonNull
	private BottomSheetDialog show(@NonNull Chosen chosen) {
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
			// What a user of drag@1 need not write any more.
			if ("shadereditor/drag@2".equals(published) &&
					LibraryAdding.version(compared.was()) < 2) {
				from.append("\n" + context.getString(
						R.string.library_news_drag));
			}
			view.findViewById(R.id.library_sides).setVisibility(View.GONE);
			choose(compared.take());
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
		keep.setChecked(was == null || compared.unknown() ||
				!compared.yours().isEmpty());
		BottomSheetDialog dialog = LibrarySheet.dialog(context, view, title);
		view.findViewById(R.id.library_apply).setOnClickListener(v -> {
			// A second tap comes after the sheet was answered.
			if (dialog.isShowing() && side != null) {
				dialog.dismiss();
				chosen.apply(side, ((MaterialCheckBox) view.findViewById(
						R.id.library_keep)).isChecked());
			}
		});
		dialog.show();
		return dialog;
	}

	private void sides(@NonNull String name) {
		RadioButton put = view.findViewById(R.id.library_put);
		RadioButton take = view.findViewById(R.id.library_take);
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
		apply.setEnabled(side != null);
		apply.setText(compared.published() != null
				? context.getString(R.string.nav_update)
				: side == compared.take()
				? context.getString(R.string.library_take_now, project)
				: context.getString(R.string.library_put_now));
		if (side == null) {
			return;
		}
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
		for (Map.Entry<String, LibraryUpdate.State> file :
				side.files().entrySet()) {
			// What the user wrote into a copy is told before it goes.
			// Without a merge, side.lost() is null: any change goes.
			boolean lost = (side.lost() != null ? side.lost()
					: compared.yours()).contains(file.getKey()) &&
					file.getValue() != LibraryUpdate.State.NEW;
			LibraryUpdate.State state = file.getValue();
			boolean stays = state == LibraryUpdate.State.KEPT ||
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
		// The shader changes only where its copy takes the other's place.
		view.findViewById(R.id.library_looks).setVisibility(
				side == compared.take() ? View.VISIBLE : View.GONE);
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

	private void row(@NonNull LinearLayout rows, int icon,
			@NonNull CharSequence text) {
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
	}

	@NonNull
	private static CharSequence lines(@NonNull String text,
			@NonNull String below) {
		return LibrarySheet.lines(new SpannableStringBuilder(), text, below);
	}
}
