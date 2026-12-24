package de.markusfisch.android.shadereditor.adapter;

import android.annotation.SuppressLint;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;

import androidx.annotation.NonNull;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;

import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;

public class CompletionsAdapter extends ListAdapter<String, CompletionsAdapter.ViewHolder> {
	@FunctionalInterface
	public interface OnInsertListener {
		/** word was chosen; typed of its characters are typed already. */
		void onChoose(@NonNull String word, int typed);
	}

	/** Explains words; a long press on a word asks it. */
	public interface LookUp {
		boolean hasDocs(@NonNull String word);

		void lookUp(@NonNull String word);
	}

	private static final DiffUtil.ItemCallback<String> DIFF_CALLBACK = new StringDiffer();

	/** Tab among the keys: a key with the tab icon that inserts a tab. */
	public static final String TAB = "\t";

	private final OnInsertListener onInsertListener;
	private final LookUp lookUp;
	// Whether TalkBack hears "Double-tap to insert".
	private final boolean saysInsert;

	private int position = 0;
	// How wide a key is, in pixels; 0 leaves it to its style.
	private int keyWidth = 0;
	// How wide a word may be, in pixels; 0 leaves it to the layout.
	private int maxWidth = 0;
	// How many items were there before the last tap: their words are pale.
	private int spent = 0;

	public CompletionsAdapter(OnInsertListener onInsertListener,
			LookUp lookUp, boolean saysInsert) {
		super(DIFF_CALLBACK);
		this.onInsertListener = onInsertListener;
		this.lookUp = lookUp;
		this.saysInsert = saysInsert;
	}

	@NonNull
	@Override
	public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
		View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.extra_key_btn,
				parent, false);
		return new ViewHolder(view);
	}

	@Override
	public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
		String item = getItem(position);
		holder.update(item);
		boolean live = position >= spent || isKey(item);
		holder.btn.setEnabled(live);
		holder.btn.setAlpha(live ? 1 : .38f);
	}

	/** Set how wide the keys are, which the words do not follow. */
	public void setKeyWidth(int width) {
		if (keyWidth != width) {
			keyWidth = width;
			notifyItemRangeChanged(0, getItemCount());
		}
	}

	/** Set how wide a word may be; one that is wider is cut in the middle. */
	public void setMaxWidth(int width) {
		if (maxWidth != width) {
			maxWidth = width;
			notifyItemRangeChanged(0, getItemCount());
		}
	}

	/** Whether a word is among the items. */
	public boolean hasWords() {
		List<String> items = getCurrentList();
		return !items.isEmpty() && !(isKey(items.get(0)) &&
				isKey(items.get(items.size() - 1)));
	}

	// Where what is shown of item starts: a path shows its last part, the
	// line has the rest, unless two of the items end alike.
	private int shownFrom(@NonNull String item) {
		int from = isKey(item) ? 0
				: item.lastIndexOf('/', item.length() - 2) + 1;
		if (from > 0) {
			String end = item.substring(from - 1);
			for (String other : getCurrentList()) {
				if (!other.equals(item) && (other.endsWith(end) ||
						other.equals(item.substring(from)))) {
					return 0;
				}
			}
		}
		return from;
	}

	/** Whether item is a key, Tab or a symbol, and no word. */
	public static boolean isKey(@NonNull String item) {
		return TAB.equals(item) || item.length() == 1 &&
				!Character.isJavaIdentifierPart(item.charAt(0));
	}

	/** How many words are among items. */
	public static int words(@NonNull List<String> items) {
		int words = 0;
		for (String item : items) {
			words += isKey(item) ? 0 : 1;
		}
		return words;
	}

	/**
	 * Show completions, of each of which position characters are typed;
	 * the words among the first spent of them do nothing any more.
	 */
	public void submitCompletions(@NonNull List<String> completions,
			int position, int spent) {
		submitList(completions, () -> {
			if (this.position != position || this.spent != spent) {
				this.position = position;
				this.spent = spent;
				// Same words with a longer prefix: split them again.
				notifyItemRangeChanged(0, getItemCount());
			}
		});
	}

	public class ViewHolder extends RecyclerView.ViewHolder {
		private final Button btn;
		private final int padding;
		private final int widest;
		private final int tabPadding;
		private final int typedColor;
		private String item = "";

		public ViewHolder(@NonNull View itemView) {
			super(itemView);
			btn = itemView.findViewById(R.id.btn);
			widest = btn.getMaxWidth();
			padding = btn.getPaddingStart();
			tabPadding = Math.round(10 * btn.getResources()
					.getDisplayMetrics().density);
			btn.setTypeface(ShaderEditorApp.preferences.getFont());
			typedColor = MaterialColors.getColor(btn,
					androidx.appcompat.R.attr.colorPrimary);
			btn.setOnClickListener((v) -> {
				onInsertListener.onChoose(item, prefixLength());
			});
			if (saysInsert) {
				ViewCompat.replaceAccessibilityAction(btn,
						AccessibilityNodeInfoCompat.AccessibilityActionCompat
								.ACTION_CLICK, btn.getContext().getString(
								R.string.a11y_insert), null);
			}
			itemView.setOnTouchListener(new View.OnTouchListener() {
				@SuppressLint("ClickableViewAccessibility")
				@Override
				public boolean onTouch(View v, MotionEvent event) {
					return btn.onTouchEvent(event); // The FrameLayout always forwards
				}
			});
		}

		public void update(String item) {
			this.item = item;
			boolean tab = TAB.equals(item);
			if (btn instanceof MaterialButton key) {
				// The same cell as the other keys, the icon in the row's
				// text colour. A key of the width set has its symbol in
				// the middle and gives its side padding away before the
				// symbol is cut.
				key.setIconResource(tab ? R.drawable.ic_keyboard_tab : 0);
				boolean fixed = keyWidth > 0 && isKey(item);
				ViewGroup.LayoutParams params = key.getLayoutParams();
				int width = fixed
						? keyWidth
						: ViewGroup.LayoutParams.WRAP_CONTENT;
				if (params != null && params.width != width) {
					params.width = width;
					key.setLayoutParams(params);
				}
				int side = fixed ? 0 : tab ? tabPadding : padding;
				key.setPaddingRelative(side, key.getPaddingTop(), side,
						key.getPaddingBottom());
			}
			if (tab) {
				btn.setMaxWidth(widest);
				btn.setText(null);
				btn.setContentDescription(btn.getContext().getString(
						R.string.insert_tab));
				btn.setOnLongClickListener(null);
				btn.setLongClickable(false);
				ViewCompat.replaceAccessibilityAction(btn,
						AccessibilityNodeInfoCompat.AccessibilityActionCompat
								.ACTION_LONG_CLICK, null, null);
				return;
			}
			// The typed prefix is marked in the accent, the rest keeps the
			// row's text colour; one face, so both parts share a baseline.
			int from = shownFrom(item);
			SpannableString text = new SpannableString(item.substring(from));
			text.setSpan(new ForegroundColorSpan(typedColor), 0,
					Math.max(0, prefixLength() - from),
					Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
			btn.setMaxWidth(maxWidth > 0 ? maxWidth : widest);
			btn.setText(text);
			// A word with docs looks itself up on a long press, which
			// TalkBack offers as Look up; a function without its
			// parenthesis; the key "(" alone is no function.
			boolean function = item.length() > 1 && item.endsWith("(");
			String word = function
					? item.substring(0, item.length() - 1)
					: item;
			btn.setContentDescription(function
					? btn.getContext().getString(
					R.string.a11y_completion_function, word)
					: from > 0 ? item : null);
			if (lookUp.hasDocs(word)) {
				btn.setOnLongClickListener(v -> {
					lookUp.lookUp(word);
					return true;
				});
				ViewCompat.replaceAccessibilityAction(btn,
						AccessibilityNodeInfoCompat.AccessibilityActionCompat
								.ACTION_LONG_CLICK,
						btn.getContext().getString(R.string.look_up), null);
			} else {
				btn.setOnLongClickListener(null);
				btn.setLongClickable(false);
				ViewCompat.replaceAccessibilityAction(btn,
						AccessibilityNodeInfoCompat.AccessibilityActionCompat
								.ACTION_LONG_CLICK, null, null);
			}
		}

		private int prefixLength() {
			// A key among words repeats nothing of the word typed.
			return isKey(item) ? 0 : Math.min(position, item.length());
		}
	}
}
