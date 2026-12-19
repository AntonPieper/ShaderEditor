package de.markusfisch.android.shadereditor.widget;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.io.IOException;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.markdown.MarkdownRender;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * A Markdown file rendered in a sheet: its name and Open as text on top,
 * the page below. The file is read and parsed off the main thread; a
 * link to a file of its folder opens it through files.
 */
public final class ReadmeSheet {
	private final BottomSheetDialog dialog;

	/**
	 * @param file       the Markdown file, in its root
	 * @param files      the files of its root
	 * @param openAsText opens the file in the editor
	 */
	// The sheet gives its content a parent only once it is set.
	@SuppressLint("InflateParams")
	public ReadmeSheet(@NonNull Context context, @NonNull ProjectPath file,
			@NonNull MarkdownView.Files files, @NonNull Runnable openAsText) {
		String name = file.getFileName();
		View view = LayoutInflater.from(context).inflate(R.layout.sheet_readme,
				null);
		dialog = new BottomSheetDialog(context);
		Runnable open = () -> {
			dialog.dismiss();
			openAsText.run();
		};
		// A file link leaves the sheet, as a link does.
		MarkdownView.Files leaving = new MarkdownView.Files() {
			@Override
			public byte[] read(@NonNull String path, int limit)
					throws IOException {
				return files.read(path, limit);
			}

			@Override
			public void open(@NonNull String path) {
				// Saved while it shows, by the one that follows the link.
				files.open(path);
				dialog.dismiss();
			}
		};
		((FileNameView) view.findViewById(R.id.readme_name)).setName(name);
		view.findViewById(R.id.readme_open_as_text).setOnClickListener(
				v -> open.run());
		View divider = view.findViewById(R.id.readme_divider);
		MarkdownView page = view.findViewById(R.id.readme_page);
		// A place restored waits for the page, which is read later.
		page.getAdapter().setStateRestorationPolicy(RecyclerView.Adapter
				.StateRestorationPolicy.PREVENT_WHEN_EMPTY);
		page.addOnScrollListener(new RecyclerView.OnScrollListener() {
			@Override
			public void onScrolled(@NonNull RecyclerView list, int dx, int dy) {
				divider.setVisibility(list.canScrollVertically(-1)
						? View.VISIBLE
						: View.INVISIBLE);
			}
		});
		int bottom = page.getPaddingBottom();
		ViewCompat.setOnApplyWindowInsetsListener(page, (v, insets) -> {
			Insets bars = insets.getInsets(
					WindowInsetsCompat.Type.navigationBars());
			v.setPadding(v.getPaddingLeft(), v.getPaddingTop(),
					v.getPaddingRight(), bottom + bars.bottom);
			return insets;
		});
		dialog.setTitle(name);
		dialog.setContentView(view);
		BottomSheetBehavior<?> behavior = dialog.getBehavior();
		behavior.setMaxHeight(Math.round(.9f *
				context.getResources().getDisplayMetrics().heightPixels));
		behavior.setSkipCollapsed(true);
		behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
		page.load(() -> MarkdownRender.read(files.read(file.toString(),
				MarkdownRender.HEAD + 1), file), file, leaving, open);
	}

	public void show() {
		dialog.show();
	}

	public void dismiss() {
		dialog.dismiss();
	}

	/** What shows it again where it is scrolled to; null when it is gone. */
	@Nullable
	public Bundle save() {
		return dialog.isShowing() ? dialog.onSaveInstanceState() : null;
	}

	/** Shows it as it was saved. */
	public void restore(@NonNull Bundle state) {
		dialog.onRestoreInstanceState(state);
	}
}
