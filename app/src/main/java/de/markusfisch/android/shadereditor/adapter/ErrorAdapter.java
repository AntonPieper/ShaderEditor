package de.markusfisch.android.shadereditor.adapter;

import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.FlowLayout;
import de.markusfisch.android.shadereditor.widget.SaidWords;

public class ErrorAdapter extends ListAdapter<ErrorAdapter.Row, ErrorAdapter.ViewHolder> {
	@FunctionalInterface
	public interface OnItemClickListener {
		void onItemClick(@Nullable ProjectPath file, int lineNumber);
	}

	/** Whether an error is in the file shown: its row says only the line. */
	public interface Shown {
		boolean has(@NonNull ProjectDiagnostic error);
	}

	/**
	 * The fixes the row of an error in the code offers, and those of a
	 * warning, which has no row there.
	 */
	public interface Fixes {
		@NonNull
		List<CodeView.Fix> of(@NonNull ProjectDiagnostic error);

		void apply(@NonNull ProjectDiagnostic error, int index);
	}

	@NonNull
	private final OnItemClickListener listener;
	@NonNull
	private final Shown inShownFile;
	@NonNull
	private final Fixes fixes;

	public ErrorAdapter(@NonNull OnItemClickListener listener,
			@NonNull Shown inShownFile,
			@NonNull Fixes fixes) {
		super(DIFF_CALLBACK);
		this.listener = listener;
		this.inShownFile = inShownFile;
		this.fixes = fixes;
	}

	@NonNull
	@Override
	public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
		return new ViewHolder(LayoutInflater.from(parent.getContext())
				.inflate(R.layout.error_item, parent, false));
	}

	@Override
	public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
		ProjectDiagnostic error = getItem(position).error();
		holder.update(error, inShownFile.has(error), listener, fixes);
	}

	/**
	 * Show errors, each with the fixes the code offers for it now: a
	 * row whose fixes became known since the list was made is drawn
	 * again in its place, without a fade.
	 */
	public void submitErrors(@NonNull List<ProjectDiagnostic> errors) {
		List<Row> rows = new ArrayList<>();
		for (ProjectDiagnostic error : errors) {
			List<String> labels = new ArrayList<>();
			for (CodeView.Fix fix : fixes.of(error)) {
				labels.add(fix.labels().get(0));
			}
			rows.add(new Row(error, labels));
		}
		submitList(rows);
	}

	/** The errors listed now. */
	@NonNull
	public List<ProjectDiagnostic> errors() {
		List<ProjectDiagnostic> errors = new ArrayList<>();
		for (Row row : getCurrentList()) {
			errors.add(row.error());
		}
		return errors;
	}

	public static class ViewHolder extends RecyclerView.ViewHolder {
		ImageView errorSeverity;
		LinearLayout errorText;
		TextView errorLine;
		TextView errorMessage;
		FlowLayout fixRow;
		Button[] fixButtons;
		// The accessibility actions of the fixes shown.
		final List<Integer> actions = new ArrayList<>();

		public ViewHolder(@NonNull View itemView) {
			super(itemView);
			errorSeverity = itemView.findViewById(R.id.error_severity);
			errorText = itemView.findViewById(R.id.error_text);
			errorLine = itemView.findViewById(R.id.error_line);
			errorMessage = itemView.findViewById(R.id.error_message);
			fixRow = itemView.findViewById(R.id.error_fixes);
			fixButtons = new Button[]{
					itemView.findViewById(R.id.error_fix_0),
					itemView.findViewById(R.id.error_fix_1),
					itemView.findViewById(R.id.error_fix_2),
					itemView.findViewById(R.id.error_fix_3),
					itemView.findViewById(R.id.error_fix_4)};
			fixRow.setEnds();
		}

		public void update(@NonNull ProjectDiagnostic error,
				boolean inShownFile,
				ErrorAdapter.OnItemClickListener listener,
				@NonNull Fixes fixes) {
			boolean warning = error.severity() == ProjectDiagnostic.Severity.WARNING;
			errorSeverity.setImageResource(warning
					? R.drawable.ic_warning
					: R.drawable.ic_error);
			errorSeverity.setContentDescription(itemView.getContext().getString(
					warning ? R.string.warning : R.string.error));
			boolean lineOnly = inShownFile && error.line() > 0;
			// The path of another file is long: it stands above the
			// message, which keeps the whole width.
			errorText.setOrientation(error.file() != null && !lineOnly
					? LinearLayout.VERTICAL
					: LinearLayout.HORIZONTAL);
			String location = lineOnly
					? String.format(Locale.getDefault(), "%d", error.line())
					: error.location();
			if (!location.isEmpty()) {
				errorLine.setText(String.format(Locale.getDefault(), "%s: ", location));
				errorLine.setContentDescription(lineOnly
						? itemView.getContext().getString(
								R.string.go_to_line_row, error.line())
						: null);
				errorLine.setVisibility(View.VISIBLE);
			} else {
				errorLine.setVisibility(View.GONE);
			}

			List<CodeView.Fix> offered = fixes.of(error);
			// The button says how to attach an input, or what to use.
			errorMessage.setText(!offered.isEmpty() && error.said() != null
					? SaidWords.of(itemView.getContext(),
							error.said().withoutFix())
					: SaidWords.of(itemView.getContext(), error));

			itemView.setOnClickListener(v -> listener.onItemClick(
					error.file(), error.line()));
			showFixes(error, fixes, offered);
		}

		// The fixes as the code's row offers them: its buttons, and for
		// TalkBack the row's actions, said at the end of the row.
		private void showFixes(@NonNull ProjectDiagnostic error,
				@NonNull Fixes fixes, @NonNull List<CodeView.Fix> offered) {
			for (int action : actions) {
				ViewCompat.removeAccessibilityAction(itemView, action);
			}
			actions.clear();
			List<String> spoken = new ArrayList<>();
			for (int i = 0; i < fixButtons.length; ++i) {
				Button button = fixButtons[i];
				if (i >= offered.size()) {
					button.setVisibility(View.GONE);
					continue;
				}
				CodeView.Fix fix = offered.get(i);
				int index = i;
				button.setVisibility(View.VISIBLE);
				button.setText(fix.labels().get(0));
				button.setOnClickListener(v -> fixes.apply(error, index));
				spoken.add(fix.spoken());
				actions.add(ViewCompat.addAccessibilityAction(itemView,
						fix.spoken(), (v, arguments) -> {
							fixes.apply(error, index);
							return true;
						}));
			}
			fixRow.setVisibility(offered.isEmpty() ? View.GONE : View.VISIBLE);
			itemView.setContentDescription(spoken.isEmpty()
					? null
					: TextUtils.concat(errorSeverity.getContentDescription(),
					" ", errorLine.getVisibility() == View.VISIBLE
							? (errorLine.getContentDescription() != null
									? errorLine.getContentDescription() + ". "
									: errorLine.getText())
							: "", errorMessage.getText(), " ",
					itemView.getContext().getString(
							R.string.a11y_fix_available,
							TextUtils.join(", ", spoken))));
		}
	}

	/** What a row shows: the error and the labels of its fixes. */
	record Row(@NonNull ProjectDiagnostic error,
			@NonNull List<String> labels) {
	}

	static final DiffUtil.ItemCallback<Row> DIFF_CALLBACK =
			new DiffUtil.ItemCallback<>() {
				@Override
				public boolean areItemsTheSame(@NonNull Row oldItem,
						@NonNull Row newItem) {
					return oldItem.error().equals(newItem.error());
				}

				@Override
				public boolean areContentsTheSame(@NonNull Row oldItem,
						@NonNull Row newItem) {
					return oldItem.equals(newItem);
				}

				// Any payload: the row is bound again without a fade.
				@Nullable
				@Override
				public Object getChangePayload(@NonNull Row oldItem,
						@NonNull Row newItem) {
					return Boolean.TRUE;
				}
			};
}
