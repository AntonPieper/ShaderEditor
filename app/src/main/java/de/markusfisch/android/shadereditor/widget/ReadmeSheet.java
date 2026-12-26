package de.markusfisch.android.shadereditor.widget;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.widget.Button;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.io.IOException;
import java.util.Objects;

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
	private final MarkdownView page;
	private final ProjectPath file;
	private final MarkdownView.Files leaving;
	private final Runnable open;

	/**
	 * @param file       the Markdown file, in its root
	 * @param files      the files of its root
	 * @param openAsText opens the file in the editor
	 */
	public ReadmeSheet(@NonNull Context context, @NonNull ProjectPath file,
			@NonNull MarkdownView.Files files, @NonNull Runnable openAsText) {
		this(context, file.getFileName(),
				context.getString(R.string.open_as_text), file,
				() -> MarkdownRender.read(files.read(file.toString(),
						MarkdownRender.HEAD + 1), file), files, openAsText);
	}

	/**
	 * A page that is no file of its own.
	 *
	 * @param name    what stands on top
	 * @param button  what the button beside it says, or null for none
	 * @param file    the file the page's links are relative to
	 * @param content read off the main thread
	 */
	// The sheet gives its content a parent only once it is set.
	@SuppressLint("InflateParams")
	public ReadmeSheet(@NonNull Context context, @NonNull String name,
			@Nullable String button, @NonNull ProjectPath file,
			@NonNull MarkdownView.Source content,
			@NonNull MarkdownView.Files files, @NonNull Runnable onButton) {
		this.file = file;
		View view = LayoutInflater.from(context).inflate(R.layout.sheet_readme,
				null);
		dialog = new BottomSheetDialog(context);
		open = () -> {
			dialog.dismiss();
			onButton.run();
		};
		// A file link leaves the sheet, as a link does.
		leaving = new MarkdownView.Files() {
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
		Button action = view.findViewById(R.id.readme_open_as_text);
		action.setText(button);
		action.setVisibility(button != null ? View.VISIBLE : View.GONE);
		action.setOnClickListener(v -> open.run());
		View divider = view.findViewById(R.id.readme_divider);
		page = view.findViewById(R.id.readme_page);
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
		load(content);
	}

	/** Let a tap on the words be heard, which does does; before load. */
	public void setOnWords(@NonNull String does,
			@NonNull MarkdownView.OnWords onWords) {
		page.setOnWords(does, onWords);
	}

	/** Let the name on top go on over a second line. */
	public void wrapName() {
		FileNameView name = dialog.findViewById(R.id.readme_name);
		name.setMaxLines(2);
		// Parted before its ending, not inside a word.
		name.setTwoLines(true);
	}

	/** Show content in place of what it shows. */
	public void load(@NonNull MarkdownView.Source content) {
		page.load(content, file, leaving, open);
	}

	public boolean isShowing() {
		return dialog.isShowing();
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

	/**
	 * Let it come whole and without an entry animation, as it was there
	 * before: its first frame waits for the page, without which it would
	 * stand low with its name alone and jump up.
	 */
	public void standAtOnce() {
		Window window = Objects.requireNonNull(dialog.getWindow());
		window.setWindowAnimations(R.style.Animation_ShaderEditor_SheetStands);
		View decor = window.getDecorView();
		decor.getViewTreeObserver().addOnPreDrawListener(
				new ViewTreeObserver.OnPreDrawListener() {
			@Override
			public boolean onPreDraw() {
				// A page that was read has a row at least.
				if (page.getAdapter().getItemCount() == 0) {
					return false;
				}
				decor.getViewTreeObserver().removeOnPreDrawListener(this);
				return true;
			}
		});
	}

	/** Shows it as it was saved. */
	public void restore(@NonNull Bundle state) {
		dialog.onRestoreInstanceState(state);
	}
}
