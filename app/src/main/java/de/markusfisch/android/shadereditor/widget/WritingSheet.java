package de.markusfisch.android.shadereditor.widget;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Point;
import android.graphics.Typeface;
import android.text.InputType;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewParent;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.MarkdownTool;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.markdown.MarkdownSyntax;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;

/**
 * A Markdown text written in the editor, in the reading font, with a row
 * of tools at the keyboard. Every way out of it leads to closed, which
 * reads the text from its document.
 */
public final class WritingSheet {
	private static final Set<MarkdownTool> ALL =
			EnumSet.allOf(MarkdownTool.class);
	private static final float TEXT_SP = 16;
	// From this font scale on the row's last button is a sign.
	private static final float LARGE_TEXT = 1.3f;
	// Of a window lower than this there is no room for the name.
	private static final int LOW_DP = 480;
	// Left free above the sheet where there is room: the picture and the
	// buttons on it.
	private static final int ABOVE_DP = 96;

	private final BottomSheetDialog dialog;
	private final Context context;
	private final Document document;
	private final CodeView code;
	private final View hint;
	private final ImageButton undo;
	private final MarkdownKeys tools;
	private final List<String> files = new ArrayList<>();
	private final List<String> names;
	private final Document.Listener listener = new Document.Listener() {
		@Override
		public void onUpdate() {
			update();
		}
	};
	// Whether Code was asked for where only a name can follow.
	private boolean naming;
	// What the row shows now.
	private List<String> offered;

	/**
	 * @param name  what stands on top
	 * @param names what Code offers where no word is at the caret
	 */
	// The sheet gives its content a parent only once it is set.
	@SuppressLint("InflateParams")
	public WritingSheet(@NonNull Context context, @NonNull String name,
			@NonNull Document document, @NonNull List<String> names,
			@NonNull Runnable closed) {
		this.context = context;
		this.document = document;
		this.names = names;
		dialog = new BottomSheetDialog(context);
		View view = LayoutInflater.from(context).inflate(R.layout.sheet_write,
				null);
		FileNameView title = view.findViewById(R.id.write_name);
		title.setName(name);
		Configuration configuration = context.getResources()
				.getConfiguration();
		title.setVisibility(configuration.screenHeightDp < LOW_DP
				? View.GONE : View.VISIBLE);
		view.findViewById(R.id.write_handle).setVisibility(
				title.getVisibility());

		code = view.findViewById(R.id.write_text);
		code.setTypeface(Typeface.DEFAULT);
		code.setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_SP);
		code.setShowLineNumbers(false);
		code.setTabIndents(false);
		code.keepScrollBack();
		code.setInputType(CodeView.INPUT_TYPE_TEXT |
				InputType.TYPE_TEXT_FLAG_CAP_SENTENCES |
				InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
		code.setDocument(document, new LineStyles(document,
				MarkdownSyntax.INSTANCE, LineStyles.BUDGET), null);
		code.setEnter(() -> MarkdownTool.enter(document));
		// Also made anew, as by a turn: it waits for the first size, and a
		// keyboard that comes later keeps it in sight.
		code.bringCaretIntoView();
		hint = view.findViewById(R.id.write_hint);
		// Where the first character will stand.
		code.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
			Point origin = code.textOrigin();
			hint.setPadding(origin.x, origin.y, 0, 0);
		});

		undo = view.findViewById(R.id.write_undo);
		undo.setOnClickListener(v -> document.undo());
		tools = new MarkdownKeys(view.findViewById(R.id.write_tools), false,
				this::use);
		MaterialButton done = view.findViewById(R.id.write_done);
		if (configuration.fontScale > LARGE_TEXT) {
			done.setText(null);
			done.setIcon(AppCompatResources.getDrawable(context,
					R.drawable.ic_check));
			done.setIconPadding(0);
			done.setContentDescription(context.getString(R.string.write_done));
		}
		done.setOnClickListener(v -> dialog.dismiss());

		// All that the keyboard and the bars cover is kept clear here.
		ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
			Insets covered = insets.getInsets(WindowInsetsCompat.Type.ime() |
					WindowInsetsCompat.Type.navigationBars());
			// The sheet itself already keeps some of it clear.
			int kept = 0;
			for (ViewParent parent = v.getParent();
					parent instanceof View above;
					parent = above.getParent()) {
				kept += above.getPaddingBottom();
			}
			v.setPadding(0, 0, 0, Math.max(0, covered.bottom - kept));
			return WindowInsetsCompat.CONSUMED;
		});
		dialog.setTitle(name);
		dialog.setContentView(below(view,
				title.getVisibility() == View.VISIBLE ? ABOVE_DP : 0));
		BottomSheetBehavior<?> behavior = dialog.getBehavior();
		behavior.setSkipCollapsed(true);
		behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
		NewSheet.keyboard(dialog, true);
		document.addListener(listener);
		dialog.setOnDismissListener(d -> {
			document.removeListener(listener);
			closed.run();
		});
		update();
	}

	// As high as there is room, but for the space left above.
	private FrameLayout below(View view, int aboveDp) {
		int above = Math.round(aboveDp * context.getResources()
				.getDisplayMetrics().density);
		FrameLayout frame = new FrameLayout(context) {
			@Override
			protected void onMeasure(int width, int height) {
				super.onMeasure(width, MeasureSpec.makeMeasureSpec(
						Math.max(0, MeasureSpec.getSize(height) - above),
						MeasureSpec.EXACTLY));
			}
		};
		frame.addView(view);
		return frame;
	}

	/** The files a link can lead to, once they are known. */
	public void offerFiles(@NonNull List<String> paths) {
		files.clear();
		files.addAll(paths);
		offered = null;
		update();
	}

	/**
	 * @param keyboard whether it was open before the screen was made anew,
	 *                 as by a turn; null for a sheet that is new
	 */
	public void show(@Nullable Boolean keyboard) {
		Window window = Objects.requireNonNull(dialog.getWindow());
		boolean closed = keyboard != null && !keyboard;
		if (keyboard != null) {
			window.setWindowAnimations(
					R.style.Animation_ShaderEditor_SheetStands);
		}
		if (closed) {
			window.setSoftInputMode(
					WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
			SoftKeyboard.keepClosed(window, code);
		}
		dialog.show();
		code.requestFocus();
		if (closed) {
			return;
		}
		// On its way until it is seen, so that a turn asks for it too.
		SoftKeyboard.setReturning(window, true);
		// Without the focus it may still be the one of the window before.
		Runnable seen = () -> {
			if (code.hasWindowFocus() && SoftKeyboard.isOpen(code)) {
				SoftKeyboard.setReturning(window, false);
			}
		};
		code.getViewTreeObserver().addOnGlobalLayoutListener(seen::run);
		code.getViewTreeObserver().addOnWindowFocusChangeListener(
				focused -> seen.run());
		if (keyboard == null) {
			SoftKeyboard.show(context, code);
		} else {
			// Asked at once, it is dropped: the window has no focus yet.
			SoftKeyboard.restore(code, true);
		}
	}

	/** Whether the keyboard is open, or on its way back. */
	public boolean hasKeyboard() {
		return SoftKeyboard.isOpenOrReturning(code);
	}

	public void dismiss() {
		dialog.dismiss();
	}

	public boolean isShowing() {
		return dialog.isShowing();
	}

	private void update() {
		hint.setVisibility(document.text().length() == 0
				? View.VISIBLE : View.GONE);
		undo.setEnabled(document.canUndo());
		undo.setAlpha(document.canUndo() ? 1 : .38f);
		boolean link = MarkdownTool.asksTarget(document);
		naming &= document.selection().isEmpty() && atNoWord();
		List<String> row = link ? targets() : naming ? names : List.of();
		if (!row.equals(offered)) {
			offered = row;
			if (row.isEmpty()) {
				tools.showTools(ALL, null);
			} else {
				tools.showWords(row, word -> put(word, link));
			}
		}
		Set<MarkdownTool> on = EnumSet.noneOf(MarkdownTool.class);
		for (MarkdownTool tool : ALL) {
			if (tool.isOn(document)) {
				on.add(tool);
			}
		}
		tools.setOn(on, ALL);
	}

	private boolean atNoWord() {
		int caret = document.selection().head();
		Text text = document.text();
		return caret == 0 || caret == text.length() ||
				!Character.isLetterOrDigit(text.substring(caret - 1, caret)
						.charAt(0));
	}

	private List<String> targets() {
		List<String> targets = new ArrayList<>(files);
		targets.add(MarkdownTool.ADDRESS);
		return targets;
	}

	private void use(MarkdownTool tool) {
		if (tool == MarkdownTool.CODE && !names.isEmpty() &&
				!tool.isOn(document) && document.selection().isEmpty() &&
				atNoWord()) {
			naming = true;
			update();
		} else {
			tool.apply(document);
		}
	}

	private void put(String word, boolean link) {
		naming = false;
		if (link) {
			MarkdownTool.putTarget(document, word);
			return;
		}
		int caret = document.selection().head();
		String code = "`" + word + "`";
		document.replace(caret, caret, Text.of(code));
		document.select(caret + code.length(), caret + code.length());
	}
}
