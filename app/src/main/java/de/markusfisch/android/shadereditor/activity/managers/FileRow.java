package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.graphics.Rect;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.FileTexts.Callback;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * The files opened in the shader that runs, as a row at the bottom while
 * the code is read: the shader first and fixed, the others scrolling,
 * the one in the editor marked. With one file there is no row.
 */
final class FileRow {
	record Entry(@NonNull ProjectPath path, @NonNull String name,
			boolean selected, boolean unsaved) {
	}

	@NonNull
	private final View row;
	@NonNull
	private final Button back;
	@NonNull
	private final ViewGroup first;
	@NonNull
	private final LinearLayout others;
	@NonNull
	private final View divider;
	@NonNull
	private List<Entry> entries = List.of();
	@Nullable
	private Callback<ProjectPath> open;
	// Whether the code is read, with nothing else in its place.
	private boolean reading;

	FileRow(@NonNull View root) {
		row = root.findViewById(R.id.file_row);
		back = row.findViewById(R.id.file_row_back);
		first = row.findViewById(R.id.file_row_first);
		others = row.findViewById(R.id.file_row_others);
		divider = row.findViewById(R.id.file_row_divider);
		ViewCompat.setAccessibilityDelegate(row,
				new AccessibilityDelegateCompat() {
					@Override
					public void onInitializeAccessibilityNodeInfo(
							@NonNull View host,
							@NonNull AccessibilityNodeInfoCompat info) {
						super.onInitializeAccessibilityNodeInfo(host, info);
						info.setCollectionInfo(AccessibilityNodeInfoCompat
								.CollectionInfoCompat.obtain(1, entries.size(),
										false, AccessibilityNodeInfoCompat
												.CollectionInfoCompat
												.SELECTION_MODE_SINGLE));
					}
				});
	}

	// Beside a cutout, as the strip.
	void pad(int left, int right) {
		row.setPadding(left, 0, right, 0);
	}

	void setReading(boolean reading) {
		this.reading = reading;
		row.setVisibility(reading && entries.size() > 1
				? View.VISIBLE
				: View.GONE);
	}

	boolean shows() {
		return row.getVisibility() == View.VISIBLE;
	}

	// In the order of the row, the shader first.
	void show(@NonNull List<Entry> entries,
			@NonNull Callback<ProjectPath> open) {
		this.open = open;
		if (!entries.equals(this.entries)) {
			this.entries = entries;
			fill(first, 0, Math.min(1, entries.size()));
			fill(others, 1, entries.size());
			divider.setVisibility(entries.size() > 1
					? View.VISIBLE
					: View.GONE);
		}
		setReading(reading);
	}

	// The key back to a line or to Uses, in front; none when text is null.
	void showBack(@Nullable CharSequence text, @Nullable CharSequence spoken,
			@Nullable Runnable action) {
		back.setVisibility(action != null ? View.VISIBLE : View.GONE);
		back.setText(text);
		back.setContentDescription(spoken);
		back.setOnClickListener(action != null ? v -> action.run() : null);
	}

	// The names of the files, with as much of the folders above as tells
	// two of one name apart.
	@NonNull
	static List<String> names(@NonNull List<ProjectPath> paths) {
		List<String> names = new ArrayList<>();
		for (ProjectPath path : paths) {
			String[] segments = path.toString().split("/");
			String name = segments[segments.length - 1];
			for (int i = segments.length - 2;
					i >= 0 && shared(paths, path, name); --i) {
				name = segments[i] + "/" + name;
			}
			names.add(name);
		}
		return names;
	}

	private static boolean shared(@NonNull List<ProjectPath> paths,
			@NonNull ProjectPath path, @NonNull String name) {
		for (ProjectPath other : paths) {
			if (!other.equals(path) && (other.toString().equals(name) ||
					other.toString().endsWith("/" + name))) {
				return true;
			}
		}
		return false;
	}

	private void fill(@NonNull ViewGroup group, int from, int to) {
		Context context = group.getContext();
		LayoutInflater inflater = LayoutInflater.from(context);
		// Kept and filled again, so that a screen reader's focus stays.
		while (group.getChildCount() > Math.max(0, to - from)) {
			group.removeViewAt(group.getChildCount() - 1);
		}
		while (group.getChildCount() < to - from) {
			View item = inflater.inflate(R.layout.file_row_item, group, false);
			group.addView(item);
		}
		for (int i = from; i < to; ++i) {
			bind((Button) group.getChildAt(i - from), i);
		}
	}

	private void bind(@NonNull Button item, int position) {
		Entry entry = entries.get(position);
		Context context = item.getContext();
		item.setText(entry.unsaved()
				? entry.name() + " " +
				context.getString(R.string.nav_unsaved_mark)
				: entry.name());
		item.setContentDescription(entry.unsaved()
				? entry.name() + ", " +
				context.getString(R.string.unsaved_changes)
				: entry.name());
		boolean shown = item.isSelected();
		item.setSelected(entry.selected());
		item.setOnClickListener(v -> {
			if (open != null) {
				open.done(entry.path());
			}
		});
		ViewCompat.setAccessibilityDelegate(item,
				new AccessibilityDelegateCompat() {
					@Override
					public void onInitializeAccessibilityNodeInfo(
							@NonNull View host,
							@NonNull AccessibilityNodeInfoCompat info) {
						super.onInitializeAccessibilityNodeInfo(host, info);
						info.setCollectionItemInfo(AccessibilityNodeInfoCompat
								.CollectionItemInfoCompat.obtain(0, 1,
										position, 1, false, entry.selected()));
					}
				});
		if (entry.selected() && !shown) {
			// Also one that scrolled out of the row.
			item.post(() -> item.requestRectangleOnScreen(new Rect(0, 0,
					item.getWidth(), item.getHeight()), true));
		}
	}
}
