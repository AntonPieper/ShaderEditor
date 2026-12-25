package de.markusfisch.android.shadereditor.widget;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Point;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.graphics.Insets;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.core.widget.ImageViewCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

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
	private final LinearLayout tools;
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
		hint = view.findViewById(R.id.write_hint);
		// Where the first character will stand.
		code.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
			Point origin = code.textOrigin();
			hint.setPadding(origin.x, origin.y, 0, 0);
		});

		undo = view.findViewById(R.id.write_undo);
		undo.setOnClickListener(v -> document.undo());
		tools = view.findViewById(R.id.write_tools);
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
			tools.removeAllViews();
			if (row.isEmpty()) {
				addTools();
			} else {
				for (String word : row) {
					addWord(word, link);
				}
			}
		}
		for (int i = 0; row.isEmpty() && i < tools.getChildCount(); ++i) {
			View tool = tools.getChildAt(i);
			tool.setActivated(((MarkdownTool) tool.getTag()).isOn(document));
		}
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
		targets.add("https://");
		return targets;
	}

	private void addTools() {
		for (MarkdownTool tool : MarkdownTool.values()) {
			View button = switch (tool) {
				case HEADING -> letter("H");
				case BOLD -> letter("B");
				case LIST -> sign(R.drawable.ic_list);
				case LINK -> sign(R.drawable.ic_link);
				case CODE -> sign(R.drawable.ic_code);
			};
			button.setContentDescription(context.getString(switch (tool) {
				case HEADING -> R.string.write_heading;
				case BOLD -> R.string.write_bold;
				case LIST -> R.string.write_list;
				case LINK -> R.string.write_link;
				case CODE -> R.string.write_code;
			}));
			button.setTag(tool);
			button.setOnClickListener(v -> use(tool));
			// Said as on or off.
			ViewCompat.setAccessibilityDelegate(button,
					new AccessibilityDelegateCompat() {
				@Override
				public void onInitializeAccessibilityNodeInfo(
						@NonNull View host,
						@NonNull AccessibilityNodeInfoCompat info) {
					super.onInitializeAccessibilityNodeInfo(host, info);
					info.setClassName(android.widget.ToggleButton.class
							.getName());
					info.setCheckable(true);
					info.setChecked(host.isActivated());
					// Of a toggle it says the text as its state: a letter
					// would be said for on and off.
					info.setText(null);
				}
			});
			add(button, 48);
		}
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

	private void addWord(String word, boolean link) {
		TextView button = button(new TextView(context));
		button.setText(word.equals("https://") ? "https://\u2026" : word);
		int side = Math.round(12 * context.getResources()
				.getDisplayMetrics().density);
		button.setPadding(side, 0, side, 0);
		button.setOnClickListener(v -> {
			int caret = document.selection().head();
			// A file as a link writes it.
			String put = !link ? "`" + word + "`"
					: word.equals("https://") ? word
					: word.replace("%", "%25").replace(" ", "%20")
							.replace("(", "%28").replace(")", "%29");
			naming = false;
			document.replace(caret, caret, Text.of(put));
			// Behind the link, but where an address is still to be typed.
			int behind = caret + put.length() +
					(link && !word.equals("https://") ? 1 : 0);
			document.select(behind, behind);
		});
		add(button, ViewGroup.LayoutParams.WRAP_CONTENT);
	}

	private TextView letter(String letter) {
		TextView button = button(new TextView(context));
		button.setText(letter);
		button.setTypeface(Typeface.DEFAULT_BOLD);
		// A sign, as large as the others at every font size.
		button.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
		return button;
	}

	private ImageButton sign(int icon) {
		ImageButton button = new ImageButton(context);
		button.setImageResource(icon);
		ImageViewCompat.setImageTintList(button, colors());
		button.setBackground(ground());
		return button;
	}

	private TextView button(TextView button) {
		button.setGravity(Gravity.CENTER);
		button.setTextColor(colors());
		button.setBackground(ground());
		button.setClickable(true);
		button.setFocusable(true);
		return button;
	}

	private void add(View button, int widthDp) {
		float density = context.getResources().getDisplayMetrics().density;
		tools.addView(button, new LinearLayout.LayoutParams(widthDp > 0
				? Math.round(widthDp * density) : widthDp,
				ViewGroup.LayoutParams.MATCH_PARENT));
	}

	private ColorStateList colors() {
		return new ColorStateList(new int[][]{
				{android.R.attr.state_activated}, {}}, new int[]{
				color(com.google.android.material.R.attr.colorOnPrimary),
				color(com.google.android.material.R.attr.colorOnSurface)});
	}

	// Filled where the tool is on, and seen to be pressed or focused.
	private android.graphics.drawable.Drawable ground() {
		float density = context.getResources().getDisplayMetrics().density;
		GradientDrawable on = new GradientDrawable();
		on.setColor(color(androidx.appcompat.R.attr.colorPrimary));
		on.setCornerRadius(12 * density);
		on.setStroke(Math.round(4 * density), 0);
		GradientDrawable focused = new GradientDrawable();
		focused.setColor(color(
				androidx.appcompat.R.attr.colorControlHighlight));
		focused.setCornerRadius(12 * density);
		StateListDrawable ground = new StateListDrawable();
		ground.addState(new int[]{android.R.attr.state_activated}, on);
		ground.addState(new int[]{android.R.attr.state_pressed}, focused);
		ground.addState(new int[]{android.R.attr.state_focused}, focused);
		return DrawableCompat.wrap(ground);
	}

	private int color(int attribute) {
		return MaterialColors.getColor(dialog.getContext(), attribute, 0);
	}
}
