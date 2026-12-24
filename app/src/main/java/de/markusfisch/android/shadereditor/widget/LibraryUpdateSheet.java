package de.markusfisch.android.shadereditor.widget;

import android.annotation.SuppressLint;
import android.content.Context;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.text.style.RelativeSizeSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.checkbox.MaterialCheckBox;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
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
		String title = context.getString(R.string.library_differs, name);
		((TextView) view.findViewById(R.id.library_name)).setText(title);
		RadioButton put = view.findViewById(R.id.library_put);
		RadioButton take = view.findViewById(R.id.library_take);
		choice(put, compared.put(), context.getString(R.string.library_put,
				project, name));
		choice(take, compared.take(), context.getString(R.string.library_take,
				name, project));
		LibraryUpdate.Side later = compared.later();
		put.setChecked(later == compared.put());
		take.setChecked(later == compared.take());
		put.setOnClickListener(v -> choose(compared.put()));
		take.setOnClickListener(v -> choose(compared.take()));
		choose(later);
		BottomSheetDialog dialog = new BottomSheetDialog(context);
		view.findViewById(R.id.library_cancel).setOnClickListener(v ->
				dialog.dismiss());
		view.findViewById(R.id.library_apply).setOnClickListener(v -> {
			// A second tap comes after the sheet was answered.
			if (dialog.isShowing() && side != null) {
				dialog.dismiss();
				chosen.apply(side, ((MaterialCheckBox) view.findViewById(
						R.id.library_keep)).isChecked());
			}
		});
		View inside = view.findViewById(R.id.library_content);
		int bottom = inside.getPaddingBottom();
		ViewCompat.setOnApplyWindowInsetsListener(inside, (v, insets) -> {
			Insets bars = insets.getInsets(
					WindowInsetsCompat.Type.navigationBars());
			v.setPadding(v.getPaddingLeft(), v.getPaddingTop(),
					v.getPaddingRight(), bottom + bars.bottom);
			return insets;
		});
		dialog.setTitle(title);
		dialog.setContentView(view);
		dialog.getBehavior().setSkipCollapsed(true);
		dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
		dialog.show();
		return dialog;
	}

	private void choice(@NonNull RadioButton button,
			@NonNull LibraryUpdate.Side of, @NonNull String text) {
		boolean offered = of.refused() == null && of.changes();
		button.setText(lines(text, of.refused() != null ? of.refused()
				: !of.changes() ? context.getString(
						R.string.library_nothing_to_do)
				: of.changed() == ProjectStore.UNKNOWN
				? context.getString(R.string.library_changed_unknown)
				: context.getString(R.string.library_changed,
						DateUtils.getRelativeTimeSpanString(of.changed(),
								System.currentTimeMillis(),
								DateUtils.MINUTE_IN_MILLIS))));
		button.setEnabled(offered);
	}

	// Show what putting side there does; null while none is chosen.
	private void choose(@Nullable LibraryUpdate.Side side) {
		this.side = side;
		view.findViewById(R.id.library_what).setVisibility(side != null
				? View.VISIBLE : View.GONE);
		TextView apply = view.findViewById(R.id.library_apply);
		apply.setEnabled(side != null);
		apply.setText(side == compared.take()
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
				case FITS -> name;
			};
			boolean fits = call.fate() == LibraryCalls.Fate.FITS;
			row(calls, fits ? R.drawable.ic_check : R.drawable.ic_warning,
					lines(title, fits ? context.getString(
							R.string.library_call_fits) : places(call.lines())));
		}
		if (!side.calls().unread().isEmpty()) {
			row(calls, R.drawable.ic_warning, context.getString(
					R.string.library_unread,
					TextUtils.join(", ", side.calls().unread())));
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
			row(files, R.drawable.ic_code, lines(file.getKey(),
					context.getString(switch (file.getValue()) {
						case CHANGES -> R.string.library_file_changes;
						case NEW -> R.string.library_file_new;
						case GOES -> R.string.library_file_goes;
					})));
		}
		if (!side.needed().isEmpty()) {
			row(files, R.drawable.ic_package, lines(
					TextUtils.join(", ", side.needed()),
					context.getString(R.string.library_needed,
							compared.copy().getFileName())));
		}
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
	private static String shown(@NonNull ProjectPath path) {
		return path.toString().replace("/", " / ");
	}

	private void row(@NonNull LinearLayout rows, int icon,
			@NonNull CharSequence text) {
		TextView row = (TextView) LayoutInflater.from(context).inflate(
				R.layout.row_library_update, rows, false);
		row.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
		row.setText(text);
		rows.addView(row);
	}

	// A line, and what is said of it below in smaller print.
	@NonNull
	private static CharSequence lines(@NonNull String text,
			@NonNull String below) {
		SpannableStringBuilder lines = new SpannableStringBuilder(text);
		lines.append('\n').append(below);
		lines.setSpan(new RelativeSizeSpan(.85f), text.length() + 1,
				lines.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		return lines;
	}
}
