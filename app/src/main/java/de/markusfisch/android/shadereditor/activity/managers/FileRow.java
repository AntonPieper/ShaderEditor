package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * The files of the shader that runs, as a row that scrolls at the bottom
 * while the code is read: the shader first, the one in the editor marked,
 * and "+" for a new one at the end, see {@link RowFiles}. With one file
 * and nothing to add there is no row.
 */
final class FileRow {
	/** name is with its ending, and with folders where two are the same. */
	record Entry(@NonNull ProjectPath path, @NonNull String name,
			boolean selected, boolean unsaved) {
	}

	@NonNull
	private final View row;
	@NonNull
	private final Button back;
	@NonNull
	private final RecyclerView list;
	private final Files adapter = new Files();
	@NonNull
	private List<Entry> entries = List.of();
	@Nullable
	private RowFiles files;
	private boolean adds;
	// Whether the code is read, with nothing else in its place.
	private boolean reading;

	FileRow(@NonNull View root) {
		row = root.findViewById(R.id.file_row);
		back = row.findViewById(R.id.file_row_back);
		list = row.findViewById(R.id.file_row_files);
		list.setLayoutManager(new LinearLayoutManager(row.getContext(),
				RecyclerView.HORIZONTAL, false));
		// What changes is drawn again in its place, where the focus of a
		// screen reader stays.
		list.setItemAnimator(null);
		list.setAdapter(adapter);
	}

	// Beside a cutout, as the strip.
	void pad(int left, int right) {
		row.setPadding(left, 0, right, 0);
	}

	void setReading(boolean reading) {
		this.reading = reading;
		row.setVisibility(reading && entries.size() + (adds ? 1 : 0) > 1
				? View.VISIBLE
				: View.GONE);
	}

	boolean shows() {
		return row.getVisibility() == View.VISIBLE;
	}

	// In the order of the row, the shader first.
	void show(@NonNull List<Entry> entries, @NonNull RowFiles files) {
		List<Entry> was = this.entries;
		boolean same = adds == files.adds() && was.size() == entries.size();
		this.files = files;
		this.entries = entries;
		adds = files.adds();
		for (int i = 0; same && i < was.size(); ++i) {
			same = was.get(i).path().equals(entries.get(i).path());
		}
		int selected = selected(entries);
		if (!same) {
			adapter.notifyDataSetChanged();
		} else {
			for (int i = 0; i < was.size(); ++i) {
				if (!was.get(i).equals(entries.get(i))) {
					adapter.notifyItemChanged(i);
				}
			}
		}
		if (selected > -1 && (!same || selected != selected(was))) {
			// Also one that scrolled out of the row.
			list.scrollToPosition(selected);
		}
		setReading(reading);
	}

	private static int selected(@NonNull List<Entry> entries) {
		for (int i = 0; i < entries.size(); ++i) {
			if (entries.get(i).selected()) {
				return i;
			}
		}
		return -1;
	}

	// The key back to a line or to Uses, in front; none when text is null.
	void showBack(@Nullable CharSequence text, @Nullable CharSequence spoken,
			@Nullable Runnable action) {
		back.setVisibility(action != null ? View.VISIBLE : View.GONE);
		back.setText(text);
		back.setContentDescription(spoken);
		back.setOnClickListener(action != null ? v -> action.run() : null);
	}

	private static final class Holder extends RecyclerView.ViewHolder {
		private Holder(@NonNull View item) {
			super(item);
		}
	}

	private final class Files extends RecyclerView.Adapter<Holder> {
		@Override
		public int getItemCount() {
			return entries.size() + (adds ? 1 : 0);
		}

		@Override
		public int getItemViewType(int position) {
			return position < entries.size()
					? R.layout.file_row_item
					: R.layout.file_row_add;
		}

		@NonNull
		@Override
		public Holder onCreateViewHolder(@NonNull ViewGroup parent,
				int layout) {
			Holder holder = new Holder(LayoutInflater.from(
					parent.getContext()).inflate(layout, parent, false));
			holder.itemView.setOnClickListener(v -> {
				int at = holder.getBindingAdapterPosition();
				if (files == null || at < 0) {
					return;
				} else if (at < entries.size()) {
					files.open(entries.get(at).path());
				} else {
					files.add();
				}
			});
			ViewCompat.setAccessibilityDelegate(holder.itemView,
					new AccessibilityDelegateCompat() {
						@Override
						public void onInitializeAccessibilityNodeInfo(
								@NonNull View host,
								@NonNull AccessibilityNodeInfoCompat info) {
							super.onInitializeAccessibilityNodeInfo(host,
									info);
							info.setCollectionItemInfo(
									AccessibilityNodeInfoCompat
											.CollectionItemInfoCompat.obtain(
											0, 1, holder
													.getBindingAdapterPosition(),
											1, false, host.isSelected()));
						}
					});
			return holder;
		}

		@Override
		public void onBindViewHolder(@NonNull Holder holder, int position) {
			if (position == entries.size()) {
				return;
			}
			Entry entry = entries.get(position);
			Button item = (Button) holder.itemView;
			Context context = item.getContext();
			String name = Naming.shown(entry.name());
			item.setText(entry.unsaved()
					? name + " " + context.getString(
							R.string.nav_unsaved_mark)
					: name);
			item.setContentDescription(entry.unsaved()
					? entry.name() + ", " +
							context.getString(R.string.unsaved_changes)
					: entry.name());
			item.setSelected(entry.selected());
		}
	}
}
