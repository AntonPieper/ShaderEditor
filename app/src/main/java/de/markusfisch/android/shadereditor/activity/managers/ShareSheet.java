package de.markusfisch.android.shadereditor.activity.managers;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.util.Supplier;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.core.widget.TextViewCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.color.MaterialColors;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.KeptStore;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.ShareList;
import de.markusfisch.android.shadereditor.widget.SaidWords;

/**
 * Chooses what of a folder is shared: what its shader needs is ticked
 * and stays so, and any other file can be ticked too. It stays until it
 * is dismissed, so that it can say why nothing was sent.
 */
final class ShareSheet {
	interface Host {
		/** Share what is needed and the files at the paths of more. */
		void onShare(@NonNull List<String> more);

		void onDismissed();
	}

	// A line, or a title where line is null; fixed: not to be chosen.
	private record Row(@Nullable CharSequence title,
			@Nullable ShareList.Line line, boolean fixed) {
	}

	private static final int TITLE = 0;
	private static final int HEADING = 1;
	private static final int CHOICE = 2;
	private static final int FIXED = 3;
	private static final int MISSING = 4;

	private final Context context;
	private final BottomSheetDialog dialog;
	private final ShareList list;
	private final List<Row> rows = new ArrayList<>();
	private final Set<String> ticked = new HashSet<>();
	private final TextView note;
	private final TextView total;
	private final TextView send;
	private final Adapter adapter = new Adapter();
	// What was ticked is being packed: nothing can change until then.
	private boolean packing;
	private volatile boolean showing = true;

	// The sheet gives its content a parent only once it is set.
	@SuppressLint("InflateParams")
	ShareSheet(@NonNull Context context, @NonNull String name,
			@NonNull ShareList list, @NonNull Collection<String> ticked,
			@NonNull Host host) {
		this.context = context;
		this.list = list;
		String title = context.getString(R.string.share_named, name);
		rows.add(new Row(title, null, true));
		if (!list.needs().isEmpty()) {
			rows.add(heading(context.getString(R.string.share_needed,
					list.needed().entry().getFileName()),
					list.needed().files().size()));
			for (ShareList.Line line : list.needs()) {
				rows.add(new Row(null, line, true));
			}
		}
		int others = 0;
		for (ShareList.Line line : list.others()) {
			others += line.count();
		}
		if (others > 0) {
			rows.add(heading(context.getString(list.needs().isEmpty()
					? R.string.nav_all_files
					: R.string.nav_other_files), others));
		}
		for (ShareList.Line line : list.others()) {
			rows.add(new Row(null, line, false));
			// One may have gone since it was ticked.
			if (ticked.contains(line.name())) {
				this.ticked.add(line.name());
			}
		}
		View view = LayoutInflater.from(context).inflate(
				R.layout.sheet_share, null);
		note = view.findViewById(R.id.share_note);
		total = view.findViewById(R.id.share_total);
		send = view.findViewById(R.id.share_send);
		if (!list.needed().missing().isEmpty()) {
			send.setText(R.string.share_anyway);
		}
		RecyclerView files = view.findViewById(R.id.share_list);
		files.setLayoutManager(new LinearLayoutManager(context));
		files.setAdapter(adapter);
		dialog = new BottomSheetDialog(context);
		send.setOnClickListener(v -> host.onShare(more()));
		present(dialog, title, view);
		dialog.setOnDismissListener(d -> {
			showing = false;
			host.onDismissed();
		});
		sum();
		dialog.show();
	}

	/**
	 * Of a state called name that is more than one file may have, for why:
	 * it says so, and alone shares the shader without it, or says false and
	 * the sheet stays.
	 */
	@SuppressLint("InflateParams")
	@NonNull
	static BottomSheetDialog tooLarge(@NonNull Context context,
			@NonNull String name, @NonNull KeptStore.TooLarge why,
			@NonNull Supplier<Boolean> alone,
			@NonNull Runnable dismissed) {
		String title = context.getString(R.string.share_named, name);
		View view = LayoutInflater.from(context).inflate(
				R.layout.sheet_share, null);
		RecyclerView list = view.findViewById(R.id.share_list);
		list.setLayoutManager(new LinearLayoutManager(context));
		TextView heading = (TextView) LayoutInflater.from(context).inflate(
				R.layout.row_go_to_heading, list, false);
		asTitle(heading);
		heading.setText(title);
		MaterialCheckBox state = (MaterialCheckBox) LayoutInflater.from(
				context).inflate(R.layout.row_share, list, false);
		asMissing(state);
		state.setEnabled(false);
		state.setText(under(context.getString(R.string.share_with_state, name),
				why.parts
						? context.getString(R.string.share_state_too_many_parts)
						: context.getString(R.string.share_state_too_much,
								SizeWords.of(context, why.bytes))));
		// A line that says something, with nothing to tick.
		ViewCompat.setAccessibilityDelegate(state,
				new AccessibilityDelegateCompat() {
					@Override
					public void onInitializeAccessibilityNodeInfo(
							@NonNull View host,
							@NonNull AccessibilityNodeInfoCompat info) {
						super.onInitializeAccessibilityNodeInfo(host, info);
						info.setClassName(TextView.class.getName());
						info.setCheckable(false);
						info.setEnabled(true);
						info.setClickable(false);
					}
				});
		List<View> shown = List.of(heading, state);
		list.setAdapter(new RecyclerView.Adapter<Holder>() {
			@NonNull
			@Override
			public Holder onCreateViewHolder(@NonNull ViewGroup parent,
					int at) {
				return new Holder(shown.get(at));
			}

			@Override
			public void onBindViewHolder(@NonNull Holder holder, int at) {
			}

			@Override
			public int getItemViewType(int at) {
				return at;
			}

			@Override
			public int getItemCount() {
				return shown.size();
			}
		});
		var dialog = new BottomSheetDialog(context);
		TextView send = view.findViewById(R.id.share_send);
		send.setText(R.string.share_without_state);
		send.setOnClickListener(v -> {
			if (alone.get()) {
				dialog.dismiss();
			}
		});
		present(dialog, title, view);
		dialog.setOnDismissListener(d -> dismissed.run());
		dialog.show();
		return dialog;
	}

	private static void present(@NonNull BottomSheetDialog dialog,
			@NonNull String title, @NonNull View view) {
		ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
			v.setPadding(0, 0, 0, insets.getInsets(
					WindowInsetsCompat.Type.navigationBars()).bottom);
			return insets;
		});
		dialog.setTitle(title);
		dialog.setContentView(view);
		dialog.getBehavior().setSkipCollapsed(true);
		dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
	}

	private static void asTitle(@NonNull TextView view) {
		ViewCompat.setAccessibilityHeading(view, true);
		view.setPadding(view.getPaddingLeft(), 0, view.getPaddingRight(), 0);
		TextViewCompat.setTextAppearance(view,
				com.google.android.material.R.style
						.TextAppearance_Material3_TitleLarge);
	}

	private static void asMissing(@NonNull MaterialCheckBox box) {
		box.setButtonDrawable(R.drawable.ic_warning);
		box.setButtonIconDrawable(null);
		box.setButtonTintList(ColorStateList.valueOf(MaterialColors.getColor(
				box, androidx.appcompat.R.attr.colorError)));
	}

	// A name, and smaller under it what is said of it.
	@NonNull
	private static CharSequence under(@NonNull String name,
			@Nullable String under) {
		SpannableStringBuilder text = new SpannableStringBuilder(name);
		if (under != null) {
			int from = text.append('\n').length();
			text.append(under);
			text.setSpan(new RelativeSizeSpan(.85f), from, text.length(),
					Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		}
		return text;
	}

	/** The names of the lines ticked. */
	@NonNull
	ArrayList<String> ticked() {
		return new ArrayList<>(ticked);
	}

	/** Until it is put away; asked from any thread. */
	boolean isShowing() {
		return showing;
	}

	void dismiss() {
		dialog.dismiss();
	}

	/** Go on after what was asked for did not come: problem, if not null. */
	void again(@Nullable String problem) {
		setPacking(false);
		if (problem != null) {
			say(context.getString(R.string.not_shared, problem));
		}
	}

	/** Whether what is ticked is being packed: nothing changes meanwhile. */
	void setPacking(boolean packing) {
		this.packing = packing;
		sum();
		// The rows stay where they are, and so does TalkBack.
		adapter.notifyItemRangeChanged(0, rows.size(), this);
	}

	@NonNull
	private static Row heading(@NonNull String text, int files) {
		return new Row(text + "  " + files, null, false);
	}

	@NonNull
	private List<String> more() {
		List<String> more = new ArrayList<>();
		for (ShareList.Line line : list.others()) {
			if (ticked.contains(line.name())) {
				more.addAll(line.files());
			}
		}
		return more;
	}

	// What goes along now, and whether it can.
	private void sum() {
		int files = 0;
		int entries = 0;
		long bytes = 0;
		for (Row row : rows) {
			if (row.line() != null && (row.fixed() ||
					ticked.contains(row.line().name()))) {
				files += row.line().count();
				entries += row.line().files().size();
				bytes = bytes < 0 || row.line().bytes() < 0
						? ProjectStore.UNKNOWN
						: bytes + row.line().bytes();
			}
		}
		total.setText(amount(files, bytes));
		boolean fits = bytes <= ShareList.MOST_BYTES &&
				entries <= ShareList.MOST_FILES;
		send.setEnabled(files > 0 && fits && !packing);
		say(fits ? null : context.getString(R.string.share_too_much,
				SizeWords.of(context, ShareList.MOST_BYTES),
				ShareList.MOST_FILES));
	}

	private void say(@Nullable String text) {
		note.setText(text);
		note.setVisibility(text != null ? View.VISIBLE : View.GONE);
	}

	// A size nobody told is not said.
	@NonNull
	private String amount(int files, long bytes) {
		if (files == 0) {
			return context.getString(R.string.nav_holds_nothing);
		}
		String amount = context.getResources().getQuantityString(
				R.plurals.nav_holds_files, files, files);
		return bytes < 0 ? amount
				: amount + ", " + SizeWords.of(context, bytes);
	}

	@NonNull
	private CharSequence text(@NonNull ShareList.Line line, boolean fixed) {
		String under = line.problem() != null
				? context.getString(R.string.nav_manifest_invalid,
						SaidWords.of(context, line.problem()))
				: line.files().isEmpty()
				? context.getString(R.string.share_not_there)
				: line.folder()
				? amount(line.count(), fixed
						? ProjectStore.UNKNOWN : line.bytes())
				: fixed || line.bytes() < 0
				? null
				: SizeWords.of(context, line.bytes());
		return under(line.name(), under);
	}

	private static final class Holder extends RecyclerView.ViewHolder {
		private Holder(View view) {
			super(view);
		}
	}

	private final class Adapter extends RecyclerView.Adapter<Holder> {
		@Override
		public int getItemCount() {
			return rows.size();
		}

		@Override
		public int getItemViewType(int position) {
			Row row = rows.get(position);
			return row.line() == null
					? row.fixed() ? TITLE : HEADING
					: !row.fixed() ? CHOICE
					: row.line().files().isEmpty() ? MISSING : FIXED;
		}

		@NonNull
		@Override
		public Holder onCreateViewHolder(@NonNull ViewGroup parent,
				int type) {
			boolean title = type == TITLE || type == HEADING;
			TextView view = (TextView) LayoutInflater.from(context).inflate(
					title ? R.layout.row_go_to_heading : R.layout.row_share,
					parent, false);
			if (title) {
				ViewCompat.setAccessibilityHeading(view, true);
				if (type == TITLE) {
					asTitle(view);
				}
				return new Holder(view);
			}
			MaterialCheckBox box = (MaterialCheckBox) view;
			if (type == MISSING) {
				asMissing(box);
			}
			return new Holder(box);
		}

		@Override
		public void onBindViewHolder(@NonNull Holder holder, int position) {
			Row row = rows.get(position);
			TextView view = (TextView) holder.itemView;
			ShareList.Line line = row.line();
			if (line == null) {
				view.setText(row.title());
				return;
			}
			view.setText(text(line, row.fixed()));
			MaterialCheckBox box = (MaterialCheckBox) view;
			// Not of the row it showed before.
			box.setOnCheckedChangeListener(null);
			box.setEnabled(!row.fixed() && !packing);
			box.setChecked(row.fixed() ? !line.files().isEmpty()
					: ticked.contains(line.name()));
			box.setOnCheckedChangeListener((button, checked) -> {
				if (checked) {
					ticked.add(line.name());
				} else {
					ticked.remove(line.name());
				}
				sum();
			});
		}
	}
}
