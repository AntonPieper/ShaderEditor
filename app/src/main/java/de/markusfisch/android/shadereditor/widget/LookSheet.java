package de.markusfisch.android.shadereditor.widget;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatDialog;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.sidesheet.SideSheetDialog;
import com.google.android.material.snackbar.Snackbar;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.syntax.LexedLine;
import de.markusfisch.android.shadereditor.syntax.Syntax;

/**
 * Another file over the one in the editor, to read and copy from: from
 * below, or in landscape from the side. It shows the text as it was when
 * asked for; Edit opens the file. A tap on a name or a path brings a strip
 * that leads on in the same sheet, and the head and Back lead back.
 */
public final class LookSheet {
	/**
	 * A place in the file at path, lines and columns from 0.
	 *
	 * @param marked   the line asked for, or -1 for the file as a whole
	 * @param line     of the caret, which Edit goes to: where the user
	 *                 tapped, else what was asked for
	 * @param scroll   as CodeView.scroll() says it, or null to show the caret
	 * @param keyboard whether the keyboard comes back when the sheet goes
	 * @param before   what was shown before this, or null for the first
	 */
	public record Place(@NonNull ProjectPath path, int marked, int line,
			int column, @Nullable int[] scroll, boolean keyboard,
			@Nullable Page before) {
	}

	/** What is shown at a place: the text and what the head says of it. */
	public record Page(@NonNull Place place, @NonNull Text text,
			@NonNull Syntax syntax, @NonNull String folder, boolean unsaved) {
	}

	/**
	 * The list a place was asked from, as it was, for the screen there is
	 * by then to show again, over the document it was asked in.
	 */
	public interface Origin {
		@StringRes
		int name();

		@NonNull
		Document asking();
	}

	/** What shows, for the screen made again. */
	public record Shown(@NonNull Place place, @Nullable Origin from) {
	}

	public interface Host {
		/** Open the file at the place, asked from from; the sheet is gone. */
		void edit(@NonNull Place at, @Nullable Origin from);

		/** Lead back from the first file to the list of from. */
		void back(@NonNull Origin from);

		/** A tap on the code at offset. */
		void tapped(@NonNull LookSheet sheet, int offset);
	}

	private static final float HEIGHT = .62f;
	private static final int SIDE_WIDTH_DP = 500;
	private static final float LARGE_TEXT = 1.3f;

	private final Host host;
	private final AppCompatDialog dialog;
	private final View view;
	private final CodeView code;
	private final boolean side;
	// Android's own gesture skips the dispatcher of a dialog with a sheet.
	@Nullable
	private final Object invoked;
	private final OnBackPressedCallback back = new OnBackPressedCallback(false) {
		@Override
		public void handleOnBackPressed() {
			stepBack();
		}
	};
	private Page page;
	private LineStyles styles;
	// Counts what the user did, so that a late answer is dropped.
	private int step;
	@Nullable
	private Runnable closeOver;
	@Nullable
	private Origin origin;
	// The strip's own selecting, which keeps it.
	private boolean tinting;
	private Insets bars = Insets.NONE;

	// The sheet gives its content a parent only once it is set.
	@SuppressLint("InflateParams")
	public LookSheet(@NonNull Context context, @NonNull Page page,
			@NonNull Host host) {
		this.host = host;
		side = context.getResources().getConfiguration()
				.orientation == Configuration.ORIENTATION_LANDSCAPE;
		view = LayoutInflater.from(context).inflate(R.layout.sheet_look,
				null);
		code = view.findViewById(R.id.look_code);
		code.applyAppearance(ShaderEditorApp.preferences);
		code.setShowLineNumbers(
				ShaderEditorApp.preferences.showLineNumbers());
		// Tab leads on to the buttons, there is nothing to indent.
		code.setTabIndents(false);
		((TextView) view.findViewById(R.id.look_words)).setTypeface(
				ShaderEditorApp.preferences.getFont());
		dialog = side ? fromTheSide(context, view) : fromBelow(context, view);
		dialog.getOnBackPressedDispatcher().addCallback(back);
		invoked = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
				? (OnBackInvokedCallback) this::stepBack
				: null;
		view.findViewById(R.id.look_handle).setVisibility(side
				? View.GONE : View.VISIBLE);
		view.findViewById(R.id.look_close).setOnClickListener(
				v -> dialog.dismiss());
		view.findViewById(R.id.look_back).setOnClickListener(
				v -> stepBack());
		view.findViewById(R.id.look_edit).setOnClickListener(v -> {
			Place at = place();
			dialog.dismiss();
			host.edit(at, origin);
		});
		code.setOnClickListener(v -> host.tapped(this,
				code.getDocument().selection().head()));
		ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
			bars = insets.getInsets(
					WindowInsetsCompat.Type.systemBars() |
							WindowInsetsCompat.Type.displayCutout());
			fit();
			return WindowInsetsCompat.CONSUMED;
		});
		render(page);
	}

	// The bars at the bottom are under the strip while there is one.
	private void fit() {
		int right = side ? bars.right : 0;
		view.findViewById(R.id.look_head).setPadding(0, side ? bars.top : 0,
				right, 0);
		View strip = view.findViewById(R.id.look_strip);
		boolean under = strip.getVisibility() != View.VISIBLE;
		strip.setPadding(0, 0, right, bars.bottom);
		code.onApplyWindowInsets(new WindowInsetsCompat.Builder()
				.setInsets(WindowInsetsCompat.Type.systemBars(), Insets.of(0,
						0, right, under ? bars.bottom : 0))
				.build().toWindowInsets());
	}

	/** Show next in place of what is shown, which its place keeps. */
	public void go(@NonNull Page next) {
		boolean same = next.place().path().equals(page.place().path());
		render(next);
		if (same) {
			// Where the line is on screen, nothing moves.
			code.showFound();
		}
		code.landed();
	}

	/** Lead back from the first file to the list of from. */
	public void setOrigin(@NonNull Origin from) {
		origin = from;
		showBack(page.place().before());
	}

	private void stepBack() {
		if (page.place().before() != null) {
			render(page.place().before());
			code.landed();
		} else if (origin != null) {
			host.back(origin);
		}
	}

	private void render(@NonNull Page next) {
		page = next;
		Place at = next.place();
		Context context = view.getContext();
		String name = at.path().getFileName();
		FileNameView title = view.findViewById(R.id.look_name);
		title.setWholeOnLongPress(true);
		title.setName(name);
		Drawable dot = null;
		if (next.unsaved()) {
			dot = AppCompatResources.getDrawable(context,
					R.drawable.unsaved_dot).mutate();
			dot.setTintList(title.getTextColors());
		}
		title.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null,
				dot, null);
		title.setContentDescription(next.unsaved() ? name + ", " +
				context.getString(R.string.unsaved_changes) : null);
		((TextView) view.findViewById(R.id.look_folder)).setText(
				next.folder());
		showBack(at.before());
		dialog.setTitle(name);
		hideStrip();
		showCode(next);
	}

	// At large text there is room for the arrow alone.
	private void showBack(@Nullable Page before) {
		MaterialButton button = view.findViewById(R.id.look_back);
		String name = before != null
				? before.place().path().getFileName()
				: origin != null ? view.getContext().getString(origin.name()) : null;
		button.setVisibility(name != null ? View.VISIBLE : View.GONE);
		back.setEnabled(name != null);
		if (invoked != null && Build.VERSION.SDK_INT >=
				Build.VERSION_CODES.TIRAMISU) {
			OnBackInvokedDispatcher dispatcher =
					dialog.getOnBackInvokedDispatcher();
			OnBackInvokedCallback callback = (OnBackInvokedCallback) invoked;
			dispatcher.unregisterOnBackInvokedCallback(callback);
			if (name != null) {
				// Before the sheet's own, which would close it.
				dispatcher.registerOnBackInvokedCallback(
						OnBackInvokedDispatcher.PRIORITY_OVERLAY + 1,
						callback);
			}
		}
		if (name == null) {
			return;
		}
		boolean large = button.getResources().getConfiguration()
				.fontScale >= LARGE_TEXT;
		button.setText(large ? "" : name);
		button.setIconPadding(large ? 0 : button.getResources()
				.getDimensionPixelSize(R.dimen.se_unsaved_gap));
		button.setContentDescription(button.getContext()
				.getString(R.string.a11y_back_to, name));
	}

	private void showCode(@NonNull Page next) {
		Place at = next.place();
		Text text = next.text();
		Document document = Document.readOnly(text);
		// The text may have become shorter since the place was told.
		int line = Math.min(at.line(), text.lineCount() - 1);
		int caret = text.lineStart(line) +
				Math.min(at.column(), text.line(line).length());
		document.select(caret, caret);
		LineStyles old = styles;
		styles = new LineStyles(document, next.syntax(), LineStyles.BUDGET);
		code.setDocument(document, styles, null);
		if (old != null) {
			old.close();
		}
		// The strip is of what was tapped: another selection ends it.
		document.addListener(new Document.Listener() {
			private Document.Selection last = document.selection();

			@Override
			public void onUpdate() {
				if (document.selection() != last) {
					last = document.selection();
					if (!tinting) {
						hideStrip();
					}
				}
			}
		});
		if (at.marked() > -1) {
			code.markLines(new int[]{at.marked()});
		}
		if (at.scroll() != null) {
			code.restoreScroll(at.scroll());
		} else {
			code.showFound();
		}
	}

	/** What is shown, at the place where it is now. */
	@NonNull
	public Page page() {
		return new Page(place(), page.text(), page.syntax(), page.folder(),
				page.unsaved());
	}

	@NonNull
	public Shown shown() {
		return new Shown(place(), origin);
	}

	/** Where it is now. */
	@NonNull
	public Place place() {
		Document document = code.getDocument();
		Text text = document.text();
		int caret = document.selection().head();
		int line = text.lineOf(caret);
		Place at = page.place();
		return new Place(at.path(), at.marked(), line,
				caret - text.lineStart(line), code.scroll(), at.keyboard(),
				at.before());
	}

	@NonNull
	public CodeView code() {
		return code;
	}

	@NonNull
	public LexedLine line(int n) {
		return styles.runs(n).line();
	}

	/** Mark the word from start to end, the caret at its start. */
	public void tint(int start, int end) {
		tinting = true;
		code.getDocument().select(end, start);
		tinting = false;
	}

	/**
	 * What the tapped name or path offers, in the strip: words or the
	 * picture, and the actions that are not null.
	 */
	public void offer(@NonNull String words, @Nullable Bitmap picture,
			@Nullable Runnable lookUp, @Nullable Runnable definition,
			@Nullable Runnable open) {
		ImageView image = view.findViewById(R.id.look_picture);
		image.setVisibility(picture != null ? View.VISIBLE : View.GONE);
		image.setImageBitmap(picture);
		image.setContentDescription(words);
		TextView text = view.findViewById(R.id.look_words);
		text.setText(picture != null ? "" : words);
		action(R.id.look_up_file, lookUp, R.string.a11y_look_up, words);
		action(R.id.look_definition, definition,
				R.string.a11y_definition_of, words);
		action(R.id.look_open, open, R.string.a11y_reference_open, words);
		view.findViewById(R.id.look_strip).setVisibility(View.VISIBLE);
		fit();
		// The strip takes room, not the word.
		code.post(code::bringCaretIntoView);
	}

	private void action(int id, @Nullable Runnable act, int spoken,
			@NonNull String what) {
		View button = view.findViewById(id);
		button.setVisibility(act != null ? View.VISIBLE : View.GONE);
		button.setOnClickListener(act != null ? v -> act.run() : null);
		button.setContentDescription(button.getContext().getString(spoken,
				what));
	}

	/** Take the strip away and drop what is still being read. */
	public void hideStrip() {
		++step;
		view.findViewById(R.id.look_strip).setVisibility(View.GONE);
		fit();
	}

	/** Which it is that the user did last; see hideStrip. */
	public int step() {
		return step;
	}

	public boolean isShowing() {
		return dialog.isShowing();
	}

	/** A sheet over this one, closed as this one is. */
	public void setOver(@NonNull Runnable close) {
		closeOver = close;
	}

	/** Say note over it. */
	public void say(@NonNull String note) {
		Message.whole(Snackbar.make(code, note, Snackbar.LENGTH_LONG))
				.show();
	}

	/** Show it, saying note over it, unless null. */
	public void show(@Nullable String note) {
		if (page.place().scroll() != null) {
			// It was there before the screen was made again.
			dialog.getWindow().setWindowAnimations(0);
		}
		dialog.show();
		if (note != null) {
			say(note);
		}
	}

	/** Runs when the user closes it, however they do. */
	public void setOnDismiss(@NonNull Runnable gone) {
		dialog.setOnDismissListener(d -> gone.run());
	}

	/** The screen goes, or what it shows: nothing of its going runs. */
	public void close() {
		if (closeOver != null) {
			closeOver.run();
		}
		dialog.setOnDismissListener(null);
		dialog.dismiss();
	}

	@NonNull
	private static AppCompatDialog fromBelow(@NonNull Context context,
			@NonNull View view) {
		BottomSheetDialog dialog = new BottomSheetDialog(context);
		dialog.setContentView(view, new ViewGroup.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT, Math.round(HEIGHT *
				context.getResources().getDisplayMetrics().heightPixels)));
		BottomSheetBehavior<?> behavior = dialog.getBehavior();
		behavior.setSkipCollapsed(true);
		behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
		return dialog;
	}

	@NonNull
	private static AppCompatDialog fromTheSide(@NonNull Context context,
			@NonNull View view) {
		SideSheetDialog dialog = new SideSheetDialog(context);
		dialog.setContentView(view);
		// Its ground reaches the edges; what is on it keeps clear of the bars.
		dialog.setFitsSystemWindows(false);
		View frame = dialog.findViewById(
				com.google.android.material.R.id.m3_side_sheet);
		if (frame != null) {
			DisplayMetrics metrics = context.getResources()
					.getDisplayMetrics();
			// Beside it there is always room for a tap that closes it.
			frame.getLayoutParams().width = Math.min(
					Math.round(SIDE_WIDTH_DP * metrics.density),
					metrics.widthPixels - context.getResources()
							.getDimensionPixelSize(R.dimen.se_tap_target));
		}
		return dialog;
	}
}
