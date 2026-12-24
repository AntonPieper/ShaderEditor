package de.markusfisch.android.shadereditor.widget;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.drawable.Drawable;
import android.util.DisplayMetrics;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatDialog;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.graphics.Insets;
import androidx.core.util.Consumer;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.sidesheet.SideSheetDialog;
import com.google.android.material.snackbar.Snackbar;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.syntax.Syntax;

/**
 * Another file over the one in the editor, to read and copy from: from
 * below, or in landscape from the side. It shows the text as it was when
 * asked for; Edit opens the file.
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
	 */
	public record Place(@NonNull ProjectPath path, int marked, int line,
			int column, @Nullable int[] scroll, boolean keyboard) {
	}

	private static final float HEIGHT = .62f;
	private static final int SIDE_WIDTH_DP = 500;

	private final AppCompatDialog dialog;
	private final CodeView code;
	private final Place asked;

	/**
	 * @param folder where the file is, as its second line says
	 * @param edit   opens the file at the place
	 */
	// The sheet gives its content a parent only once it is set.
	@SuppressLint("InflateParams")
	public LookSheet(@NonNull Context context, @NonNull Place place,
			@NonNull Text text, @NonNull Syntax syntax,
			@NonNull String folder, boolean unsaved,
			@NonNull Consumer<Place> edit) {
		asked = place;
		boolean side = context.getResources().getConfiguration()
				.orientation == Configuration.ORIENTATION_LANDSCAPE;
		View view = LayoutInflater.from(context).inflate(R.layout.sheet_look,
				null);
		String name = place.path().getFileName();
		FileNameView title = view.findViewById(R.id.look_name);
		title.setWholeOnLongPress(true);
		title.setName(name);
		if (unsaved) {
			Drawable dot = AppCompatResources.getDrawable(context,
					R.drawable.unsaved_dot).mutate();
			dot.setTintList(title.getTextColors());
			title.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null,
					dot, null);
			title.setContentDescription(name + ", " +
					context.getString(R.string.unsaved_changes));
		}
		((TextView) view.findViewById(R.id.look_folder)).setText(folder);
		code = view.findViewById(R.id.look_code);
		showCode(text, syntax);
		dialog = side ? fromTheSide(context, view) : fromBelow(context, view);
		dialog.setTitle(name);
		view.findViewById(R.id.look_handle).setVisibility(side
				? View.GONE : View.VISIBLE);
		view.findViewById(R.id.look_close).setOnClickListener(
				v -> dialog.dismiss());
		view.findViewById(R.id.look_edit).setOnClickListener(v -> {
			Place at = place();
			dialog.dismiss();
			edit.accept(at);
		});
		View head = view.findViewById(R.id.look_head);
		ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
			Insets bars = insets.getInsets(
					WindowInsetsCompat.Type.systemBars() |
							WindowInsetsCompat.Type.displayCutout());
			int right = side ? bars.right : 0;
			head.setPadding(0, side ? bars.top : 0, right, 0);
			code.onApplyWindowInsets(new WindowInsetsCompat.Builder()
					.setInsets(WindowInsetsCompat.Type.systemBars(),
							Insets.of(0, 0, right, bars.bottom))
					.build().toWindowInsets());
			return WindowInsetsCompat.CONSUMED;
		});
	}

	private void showCode(@NonNull Text text, @NonNull Syntax syntax) {
		code.applyAppearance(ShaderEditorApp.preferences);
		code.setShowLineNumbers(
				ShaderEditorApp.preferences.showLineNumbers());
		Document document = Document.readOnly(text);
		// The text may have become shorter since the place was told.
		int line = Math.min(asked.line(), text.lineCount() - 1);
		int caret = text.lineStart(line) +
				Math.min(asked.column(), text.line(line).length());
		document.select(caret, caret);
		// Tab leads on to the buttons, there is nothing to indent.
		code.setTabIndents(false);
		code.setDocument(document, new LineStyles(document, syntax,
				LineStyles.BUDGET), null);
		if (asked.marked() > -1) {
			code.markLines(new int[]{asked.marked()});
		}
		if (asked.scroll() != null) {
			code.restoreScroll(asked.scroll());
		} else {
			code.showFound();
		}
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

	/** Where it is now. */
	@NonNull
	public Place place() {
		Document document = code.getDocument();
		Text text = document.text();
		int caret = document.selection().head();
		int line = text.lineOf(caret);
		return new Place(asked.path(), asked.marked(), line,
				caret - text.lineStart(line), code.scroll(),
				asked.keyboard());
	}

	/** Show it, saying note over it, unless null. */
	public void show(@Nullable String note) {
		if (asked.scroll() != null) {
			// It was there before the screen was made again.
			dialog.getWindow().setWindowAnimations(0);
		}
		dialog.show();
		if (note != null) {
			Message.whole(Snackbar.make(code, note, Snackbar.LENGTH_LONG))
					.show();
		}
	}

	/** Runs when the user closes it, however they do. */
	public void setOnDismiss(@NonNull Runnable gone) {
		dialog.setOnDismissListener(d -> gone.run());
	}

	/** The screen goes, or what it shows: nothing of its going runs. */
	public void close() {
		dialog.setOnDismissListener(null);
		dialog.dismiss();
	}
}
