package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.appcompat.widget.ListPopupWindow;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * The files of the shader that runs, as a row that scrolls at the bottom
 * while the code is read: the shader first, the one in the editor marked,
 * and "+" for a new one at the end, see {@link RowFiles}. With one file
 * and nothing to add there is no row. A file held, or the open one
 * tapped, shows its menu; without a row, holding the name in the bar does.
 */
final class FileRow {
	/**
	 * name is with its ending, and with folders where two are the same;
	 * menu says whether there is something to do with the file.
	 */
	record Entry(@NonNull ProjectPath path, @NonNull String name,
			boolean selected, boolean unsaved, boolean menu) {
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
	private OpenProject project;
	// The menu up, and whether it is by the name in the bar.
	@Nullable
	private ListPopupWindow menu;
	private boolean atName;
	// The name in the bar, which has the menu where there is no row.
	@Nullable
	private View name;
	// The bar names a shader still read: no menu of the open file there.
	private boolean namesAnother;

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
		if (!shows() && !atName) {
			dismissMenu();
		}
	}

	boolean shows() {
		return row.getVisibility() == View.VISIBLE;
	}

	/** Take the name in the bar, to hold where there is no row. */
	void setName(@NonNull View name) {
		this.name = name;
		name.setOnLongClickListener(v -> {
			if (!nameHasMenu() || !showMenu(v, entries.get(0).path())) {
				return false;
			}
			// The finger still down does not pull the sheet.
			v.getParent().requestDisallowInterceptTouchEvent(true);
			return true;
		});
		name.setLongClickable(false);
		ViewCompat.setAccessibilityDelegate(name,
				new AccessibilityDelegateCompat() {
					@Override
					public void onInitializeAccessibilityNodeInfo(
							@NonNull View host,
							@NonNull AccessibilityNodeInfoCompat info) {
						super.onInitializeAccessibilityNodeInfo(host, info);
						addActions(info, nameActs());
					}

					@Override
					public boolean performAccessibilityAction(
							@NonNull View host, int action,
							@Nullable Bundle args) {
						return run(nameActs(), action) || super
								.performAccessibilityAction(host, action, args);
					}
				});
	}

	// One file and nothing to add: there is no row for it.
	private boolean alone() {
		return entries.size() == 1 && !adds;
	}

	// Whether the name in the bar has the menu of the one file.
	private boolean nameHasMenu() {
		return alone() && !namesAnother;
	}

	void setNamesAnother(boolean another) {
		namesAnother = another;
		if (another && atName) {
			dismissMenu();
		}
		setNameHeld();
	}

	private void setNameHeld() {
		if (name != null) {
			name.setLongClickable(nameHasMenu() && entries.get(0).menu());
		}
	}

	@NonNull
	private List<Act> nameActs() {
		return nameHasMenu() ? flat(entries.get(0).path()) : List.of();
	}

	@NonNull
	private List<Act> flat(@NonNull ProjectPath path) {
		List<Act> all = new ArrayList<>();
		if (files != null) {
			for (List<Act> group : files.acts(path, alone())) {
				all.addAll(group);
			}
		}
		return all;
	}

	private static void addActions(@NonNull AccessibilityNodeInfoCompat info,
			@NonNull List<Act> acts) {
		for (Act act : acts) {
			info.addAction(new AccessibilityNodeInfoCompat
					.AccessibilityActionCompat(act.icon(), act.title()));
		}
	}

	private boolean run(@NonNull List<Act> acts, int action) {
		for (Act act : acts) {
			if (act.icon() == action && act.run() != null) {
				if (files != null) {
					files.stay();
				}
				act.run().run();
				return true;
			}
		}
		return false;
	}

	// In the order of the row, the shader first.
	void show(@NonNull List<Entry> entries, @NonNull RowFiles files) {
		List<Entry> was = this.entries;
		// Another project may have files of the same names.
		OpenProject in = files.project();
		boolean same = in == project && adds == files.adds() &&
				was.size() == entries.size();
		project = in;
		this.files = files;
		this.entries = entries;
		adds = files.adds();
		for (int i = 0; same && i < was.size(); ++i) {
			same = was.get(i).path().equals(entries.get(i).path());
		}
		int selected = selected(entries);
		if (!same) {
			// Its file may be gone or called otherwise, and its place is
			// another's.
			dismissMenu();
			adapter.notifyDataSetChanged();
		} else {
			for (int i = 0; i < was.size(); ++i) {
				if (!was.get(i).equals(entries.get(i))) {
					adapter.notifyItemChanged(i);
				}
			}
		}
		setNameHeld();
		if (selected > -1 && (!same || selected != selected(was))) {
			// Also one that scrolled out of the row.
			list.scrollToPosition(selected);
		}
		setReading(reading);
	}

	void dismissMenu() {
		if (menu != null) {
			menu.dismiss();
			menu = null;
		}
		atName = false;
	}

	/**
	 * The Menu key of a keyboard shows that of the open file; whether the
	 * row takes it.
	 */
	boolean menuKey(@NonNull KeyEvent event) {
		int at = selected(entries);
		// Find and the keyboard hide the name.
		boolean alone = nameHasMenu() && name != null && name.isShown();
		if (!shows() && !alone || at < 0 || !entries.get(at).menu()) {
			return false;
		}
		if (event.getAction() == KeyEvent.ACTION_UP) {
			RecyclerView.ViewHolder holder =
					list.findViewHolderForAdapterPosition(at);
			showMenu(alone ? name : holder != null ? holder.itemView : row,
					entries.get(at).path());
		}
		return true;
	}

	private boolean showMenu(@NonNull View anchor, @NonNull ProjectPath path) {
		if (files == null) {
			return false;
		}
		List<List<Act>> acts = files.acts(path, alone());
		if (acts.isEmpty()) {
			return false;
		}
		dismissMenu();
		files.stay();
		// Another menu is open by the time this one says it is gone.
		menu = ActMenu.show(anchor, acts, () -> {
			if (menu != null && !menu.isShowing()) {
				menu = null;
			}
		});
		atName = anchor == name;
		return true;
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

	@NonNull
	private List<Act> acts(@NonNull Holder holder) {
		int at = holder.getBindingAdapterPosition();
		return at >= 0 && at < entries.size()
				? flat(entries.get(at).path())
				: List.of();
	}

	private final class Files extends RecyclerView.Adapter<Holder> {
		// A file keeps its view as others come and go: one newly selected
		// is said again by a screen reader. "+" is 0.
		private final Map<ProjectPath, Long> ids = new HashMap<>();

		private Files() {
			setHasStableIds(true);
		}

		@Override
		public long getItemId(int position) {
			if (position == entries.size()) {
				return 0;
			}
			ProjectPath path = entries.get(position).path();
			Long id = ids.get(path);
			if (id == null) {
				id = ids.size() + 1L;
				ids.put(path, id);
			}
			return id;
		}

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
				} else if (at >= entries.size()) {
					files.add();
				} else if (!entries.get(at).selected() ||
						!showMenu(v, entries.get(at).path())) {
					files.open(entries.get(at).path());
				}
			});
			// A finger that moves before is the row's, which scrolls.
			holder.itemView.setOnLongClickListener(v -> {
				int at = holder.getBindingAdapterPosition();
				if (at < 0 || at >= entries.size() ||
						!showMenu(v, entries.get(at).path())) {
					return false;
				}
				// The finger still down moves nothing under the menu.
				v.getParent().requestDisallowInterceptTouchEvent(true);
				return true;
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
							addActions(info, acts(holder));
						}

						@Override
						public boolean performAccessibilityAction(
								@NonNull View host, int action,
								@Nullable Bundle args) {
							return run(acts(holder), action) || super
									.performAccessibilityAction(host, action,
											args);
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
			// Says that a tap on the open file has more.
			((MaterialButton) item).setIcon(entry.selected() && entry.menu()
					? AppCompatResources.getDrawable(context,
							R.drawable.ic_arrow_drop_down_small)
					: null);
		}
	}
}
