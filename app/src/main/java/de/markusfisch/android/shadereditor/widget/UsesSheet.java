package de.markusfisch.android.shadereditor.widget;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Typeface;
import android.os.Looper;
import android.os.MessageQueue;
import android.os.Parcelable;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewStub;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.textfield.TextInputLayout;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.WordPlaces;
import de.markusfisch.android.shadereditor.editor.WordPlaces.Group;
import de.markusfisch.android.shadereditor.project.BuiltTrees;
import de.markusfisch.android.shadereditor.tree.OneText;
import de.markusfisch.android.shadereditor.view.SystemBarMetrics;

/**
 * Every place a name is written in the folder, in the groups
 * {@link WordPlaces#group} makes, each with what the name means there as
 * the syntax trees of what runs say it. Shown again, it keeps where it was
 * scrolled to.
 * <p>
 * Renaming, each place is a box, ticked where it means what the name at
 * the caret means. While the boxes are as they came, a note says why none
 * is ticked, or how many that may mean it as well are not.
 */
public final class UsesSheet {
	public interface Actions {
		// The sheet has closed.
		void go(@NonNull WordPlaces.Place place);

		// The rest is for a sheet that renames.

		// "" when name is the word itself, null when it can replace it.
		@Nullable
		default String problem(@NonNull String name) {
			return null;
		}

		// Tells warn where name is written already, null for nowhere.
		default void used(@NonNull String name, @NonNull Warn warn) {
		}

		default void rename(@NonNull String name,
				@NonNull Set<WordPlaces.Place> places) {
		}

		// Writes the content's word in place, which the rename left.
		default void renameLeft(@NonNull WordPlaces.Place place) {
		}
	}

	public interface Warn {
		void warn(@Nullable String where);
	}

	// shown is the file in the editor, whose places name no file, empty
	// for a text without a folder, of whose places BuiltTrees says none
	// either. glued: a
	// file glues names together with ##. meanings is by place, empty where
	// that cannot be told, null for places that say nothing of it. ticked
	// are the places a rename changes unless told otherwise; refused, with
	// none ticked, says why, if that is known.
	public record Content(@NonNull String word, @NonNull String shown,
			@NonNull List<Group> groups, @NonNull List<String> unread,
			boolean glued,
			boolean renamable,
			@Nullable Map<WordPlaces.Place, BuiltTrees.Definition> meanings,
			@NonNull Set<WordPlaces.Place> ticked,
			@Nullable BuiltTrees.Refusal refused) {
	}

	// To show a sheet again as it was, after a rotation or on the way back.
	// content and ticked are null where no places had landed yet: they come
	// ticked as found.
	public record State(@Nullable Content content, boolean renaming, boolean renameFirst,
			@NonNull String typed, int from, int to,
			@Nullable Set<WordPlaces.Place> ticked,
			@NonNull Set<Group.Kind> unfolded, @Nullable Parcelable scroll) {
	}

	/** Where the line is cut so that the name shows, see {@link #cut}. */
	record Cut(@NonNull String text, int at) {
	}

	private static final float MAX_HEIGHT = .9f;
	private static final char ELLIPSIS = '…';

	private boolean unused;
	private final BottomSheetDialog dialog;
	private final View view;
	private final Adapter adapter;
	private final Actions actions;
	private final TextView word;
	private final TextInputLayout nameBox;
	private final EditText name;
	private final Button rename;
	private final RecyclerView list;
	private final OnBackPressedCallback leave = new OnBackPressedCallback(
			false) {
		@Override
		public void handleOnBackPressed() {
			leaveRenaming();
		}
	};
	@Nullable
	private Content content;
	// The notes of the content, and what renaming says of it, or null.
	@NonNull
	private String notes = "";
	@Nullable
	private BuiltTrees.Definition common;
	@Nullable
	private String renameNote;
	// Whether the sheet opens renaming and has not listed the uses since:
	// it closes as renaming is left. Or it opens as it was, if not null.
	private boolean renameFirst;
	// Shown for a search that has not ended: Rename waits for its places.
	private boolean opening;
	@Nullable
	private State restoring;
	private final MessageQueue.IdleHandler makeBoxes = this::makeBox;

	// The sheet gives its content a parent only once it is set.
	@SuppressLint("InflateParams")
	public UsesSheet(@NonNull Context context, @NonNull Typeface font,
			@NonNull Actions actions) {
		this.actions = actions;
		view = LayoutInflater.from(context).inflate(R.layout.sheet_uses,
				null);
		dialog = new BottomSheetDialog(context) {
			@Override
			public void dismiss() {
				// Out of touch mode the drag handle has the focus and lets
				// it go as the sheet is taken off, to the first row, which
				// TalkBack would read: a closing sheet gives no focus.
				ViewGroup sheet = (ViewGroup) view;
				int was = sheet.getDescendantFocusability();
				sheet.setDescendantFocusability(
						ViewGroup.FOCUS_BLOCK_DESCENDANTS);
				super.dismiss();
				sheet.setDescendantFocusability(was);
			}
		};
		word = view.findViewById(R.id.uses_word);
		word.setTypeface(font);
		ViewCompat.setAccessibilityHeading(word, true);
		nameBox = view.findViewById(R.id.uses_name_box);
		name = view.findViewById(R.id.uses_name);
		name.setTypeface(font);
		rename = view.findViewById(R.id.uses_rename);
		list = view.findViewById(R.id.uses_list);
		list.setLayoutManager(new LinearLayoutManager(context));
		adapter = new Adapter(font, MaterialColors.getColor(view,
				androidx.appcompat.R.attr.colorPrimary), this::countTicked);
		list.setAdapter(adapter);
		// Renaming lists the rows again, and all go to the pool: kept
		// there, they keep their boxes.
		list.getRecycledViewPool().setMaxRecycledViews(Adapter.PLACE, 64);
		dialog.setOnShowListener(d -> {
			Looper.myQueue().removeIdleHandler(makeBoxes);
			Looper.myQueue().addIdleHandler(makeBoxes);
		});
		// The code is cut to the width there is.
		list.addOnLayoutChangeListener((v, left, top, right, bottom,
				oldLeft, oldTop, oldRight, oldBottom) -> {
			if (right - left != oldRight - oldLeft) {
				list.post(() -> adapter.setWidth(right - left));
			}
		});
		view.findViewById(R.id.uses_start).setOnClickListener(v ->
				setRenaming(true));
		view.findViewById(R.id.uses_cancel).setOnClickListener(v ->
				leaveRenaming());
		rename.setOnClickListener(v -> {
			String typed = name.getText().toString();
			if (actions.problem(typed) == null) {
				actions.rename(typed, new HashSet<>(adapter.ticked));
			}
		});
		name.addTextChangedListener(new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start,
					int count, int after) {
			}

			@Override
			public void onTextChanged(CharSequence s, int start, int before,
					int count) {
			}

			@Override
			public void afterTextChanged(Editable s) {
				checkName();
			}
		});
		name.setOnEditorActionListener((v, action, event) -> {
			if (action == EditorInfo.IME_ACTION_DONE && rename.isEnabled()) {
				rename.performClick();
			}
			return action == EditorInfo.IME_ACTION_DONE;
		});
		dialog.getOnBackPressedDispatcher().addCallback(leave);
		dialog.setContentView(view);
		fitAboveKeyboard(context);
	}

	public void dismiss() {
		dialog.dismiss();
	}

	/**
	 * The screen goes: the sheet goes with it, but runs nothing of its
	 * going, which is for a sheet the user closes.
	 */
	public void close() {
		dialog.setOnDismissListener(null);
		dialog.dismiss();
	}

	/** Run when the sheet goes, however it goes. */
	public void setOnDismiss(@NonNull Runnable gone) {
		dialog.setOnDismissListener(d -> gone.run());
	}

	/** Open renaming, where Rename is offered; Cancel closes the sheet. */
	public void renameFirst() {
		renameFirst = true;
	}

	/** Open as state says, instead of as renameFirst does. */
	public void restore(@NonNull State state) {
		restoring = state;
	}

	@NonNull
	public State state() {
		if (restoring != null) {
			// Rotated again before the places landed.
			return restoring;
		}
		return new State(content, adapter.renaming, renameFirst,
				name.getText().toString(),
				name.getSelectionStart(), name.getSelectionEnd(),
				content != null ? new HashSet<>(adapter.ticked) : null,
				EnumSet.copyOf(adapter.unfolded),
				list.getLayoutManager().onSaveInstanceState());
	}

	/**
	 * Show the sheet at once, while its places are searched for, with
	 * "Searching…" and what it listed before; shown already, it waits.
	 */
	public void searching(@NonNull String word) {
		if (dialog.isShowing()) {
			return;
		}
		TextView count = view.findViewById(R.id.uses_count);
		count.setText(R.string.uses_searching);
		this.word.setText(word);
		// Also in the title, which TalkBack reads as it opens.
		dialog.setTitle(word + ". " + count.getText());
		view.findViewById(R.id.uses_bar).setVisibility(View.VISIBLE);
		opening = true;
		State was = restoring;
		if (was != null && was.content() != null && !was.renaming()) {
			restoring = null;
			content = was.content();
			adapter.unfolded.addAll(was.unfolded());
			adapter.show(content);
			list.getLayoutManager().onRestoreInstanceState(was.scroll());
		}
		dialog.show();
		if (renameFirst) {
			setRenaming(true);
		}
		countTicked();
	}

	/** The name it is shown for is used nowhere, which it says. */
	public void setUnused(boolean unused) {
		this.unused = unused;
	}

	/** Return a view inside the sheet, to show a message over it. */
	@NonNull
	public View getView() {
		return view;
	}

	// For a message to sit above; null while it is not shown.
	@Nullable
	public View getBar() {
		View bar = view.findViewById(R.id.uses_bar);
		return bar.getVisibility() == View.VISIBLE ? bar : null;
	}

	public boolean isShowing() {
		return dialog.isShowing();
	}

	// The same word again keeps renaming with the name typed; another word,
	// as after a rename, is listed, and TalkBack goes on from it.
	public void show(@NonNull Content content) {
		Landing landing = landing(dialog.isShowing(), opening,
				adapter.renaming, this.content != null &&
						this.content.word().equals(content.word()));
		if (landing == Landing.DROP) {
			return;
		}
		boolean said = opening;
		opening = false;
		boolean top = leftBy(this.content, content);
		this.content = content;
		Context context = view.getContext();
		Resources res = context.getResources();
		word.setText(content.word());
		dialog.setTitle(content.word());
		int places = 0;
		Set<String> files = new HashSet<>();
		Set<String> near = new HashSet<>();
		for (Group group : content.groups()) {
			if (group.kind() != Group.Kind.COMMENTS &&
					group.kind() != Group.Kind.LEFT) {
				places += group.places().size();
				for (WordPlaces.Place place : group.places()) {
					files.add(place.file());
					if (group.kind() != Group.Kind.OTHER) {
						near.add(place.file());
					}
				}
			}
		}
		String count = res.getQuantityString(R.plurals.uses_places, places,
				places);
		String counted = content.shown().isEmpty() ? count
				: context.getString(R.string.uses_count, count,
				res.getQuantityString(R.plurals.uses_files, files.size(),
						files.size()));
		((TextView) view.findViewById(R.id.uses_count)).setText(counted);
		List<String> notes = new ArrayList<>();
		if (unused) {
			notes.add(context.getString(R.string.unused_name, content.word(),
					content.shown().substring(
							content.shown().lastIndexOf('/') + 1)));
		}
		if (content.glued()) {
			notes.add(context.getString(R.string.uses_glued));
		}
		int unread = content.unread().size();
		if (unread > 0) {
			// Three by name.
			notes.add(context.getString(R.string.uses_unread,
					String.join(", ", content.unread().subList(0,
							Math.min(unread, 3))) + (unread > 3 ? ", …" : "")));
		}
		common = sameDeclaration(content);
		if (common != null) {
			// Of several files it names the one it is in.
			notes.add(meaning(context, common, new WordPlaces.Place(
					near.size() > 1 ? "" : content.shown(), 0, -1, -1,
					"", false), "", null));
		}
		if (content.meanings() != null && content.meanings().isEmpty() &&
				places > 0) {
			notes.add(context.getString(R.string.uses_unbuilt));
		}
		this.notes = String.join("\n", notes);
		renameNote = renameNote(context, content);
		view.findViewById(R.id.uses_bar).setVisibility(content.renamable()
				? View.VISIBLE
				: View.GONE);
		adapter.show(content);
		note();
		if (landing == Landing.OPEN) {
			dialog.show();
			State was = restoring;
			if (was != null) {
				if (was.ticked() != null) {
					adapter.ticked.clear();
					adapter.ticked.addAll(was.ticked());
				}
				adapter.unfolded.addAll(was.unfolded());
				renameFirst = was.renameFirst();
				setRenaming(was.renaming() && content.renamable());
				if (adapter.renaming) {
					int length = was.typed().length();
					name.setText(was.typed());
					name.setSelection(Math.min(Math.max(was.from(), 0), length),
							Math.min(Math.max(was.to(), 0), length));
				}
				list.getLayoutManager().onRestoreInstanceState(was.scroll());
			} else if (adapter.renaming && !content.renamable()) {
				// F2 on what cannot be renamed lists it, as Uses.
				setRenaming(false);
			} else if (adapter.renaming) {
				checkName();
			}
			restoring = null;
			// Once, as the places land in a sheet shown for them.
			if (said) {
				view.announceForAccessibility(landed(adapter.renaming,
						rename.getText(), counted));
			}
		} else if (landing == Landing.RECHECK) {
			checkName();
		} else {
			setRenaming(false);
			if (top) {
				list.scrollToPosition(0);
			}
			word.post(() -> word.performAccessibilityAction(
					AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null));
		}
	}

	// While the sheet is shown, makes the box of a row that has none,
	// hidden, so that Rename finds it made: a box is slow to make. One
	// per idle main thread, and none while the list scrolls.
	private boolean makeBox() {
		View row;
		if (content != null && content.renamable() &&
				list.getScrollState() == RecyclerView.SCROLL_STATE_IDLE &&
				(row = adapter.boxless.poll()) != null) {
			ViewStub stub = row.findViewById(R.id.use_tick_stub);
			if (stub != null) {
				stub.inflate().setVisibility(View.GONE);
			}
			// A message, after which the thread is idle again.
			list.post(() -> {
			});
		}
		return dialog.isShowing();
	}

	enum Landing {DROP, OPEN, RECHECK, RELIST}

	// What a sheet does with places found: nothing once closed while they
	// were searched for; opens with them where it was shown for them, or
	// not shown yet; keeps renaming the same word; else lists them again.
	static Landing landing(boolean showing, boolean opening,
			boolean renaming, boolean again) {
		return !showing && opening ? Landing.DROP
				: !showing || opening ? Landing.OPEN
				: renaming && again ? Landing.RECHECK : Landing.RELIST;
	}

	// What is said as the places land: renaming, what Rename would change.
	static CharSequence landed(boolean renaming, CharSequence rename,
			CharSequence counted) {
		return renaming ? rename : counted;
	}

	// Whether now lists first the places a rename of was's word left, which
	// the sheet then starts with.
	static boolean leftBy(@Nullable Content was, @NonNull Content now) {
		return was != null && !now.groups().isEmpty() &&
				now.groups().get(0).kind() == Group.Kind.LEFT &&
				now.groups().get(0).name().equals(was.word());
	}

	// Also in the title, which TalkBack reads as it opens.
	public void setCount(@NonNull String count) {
		((TextView) view.findViewById(R.id.uses_count)).setText(count);
		dialog.setTitle(content.word() + ". " + count);
	}

	// Back to the uses, if they were listed before.
	private void leaveRenaming() {
		if (renameFirst) {
			dismiss();
		} else {
			setRenaming(false);
		}
	}

	private void setRenaming(boolean renaming) {
		renameFirst &= renaming;
		leave.setEnabled(renaming);
		word.setVisibility(renaming ? View.GONE : View.VISIBLE);
		view.findViewById(R.id.uses_count).setVisibility(renaming
				? View.GONE
				: View.VISIBLE);
		nameBox.setVisibility(renaming ? View.VISIBLE : View.GONE);
		view.findViewById(R.id.uses_start).setVisibility(renaming
				? View.GONE
				: View.VISIBLE);
		view.findViewById(R.id.uses_cancel).setVisibility(renaming
				? View.VISIBLE
				: View.GONE);
		rename.setVisibility(renaming ? View.VISIBLE : View.GONE);
		adapter.setRenaming(renaming);
		note();
		if (renaming) {
			name.setText(word.getText());
			name.selectAll();
			name.requestFocus();
		}
		Window window = dialog.getWindow();
		if (window != null) {
			WindowInsetsControllerCompat keyboard =
					WindowCompat.getInsetsController(window, name);
			if (renaming) {
				name.post(() -> keyboard.show(WindowInsetsCompat.Type.ime()));
			} else {
				keyboard.hide(WindowInsetsCompat.Type.ime());
			}
		}
	}

	private void note() {
		String said = adapter.renaming && renameNote != null &&
				content != null && adapter.ticked.equals(content.ticked())
				? (notes.isEmpty() ? "" : notes + "\n") + renameNote
				: notes;
		TextView note = view.findViewById(R.id.uses_note);
		note.setText(said);
		note.setVisibility(said.isEmpty() ? View.GONE : View.VISIBLE);
	}

	// Why none is ticked, and on which line, or how many places in
	// connected code that may mean the word as well are not, as the trees
	// cannot tell; the language's, as a swizzle, are not counted.
	@Nullable
	static String renameNote(@NonNull Context context,
			@NonNull Content content) {
		Map<WordPlaces.Place, BuiltTrees.Definition> meanings =
				content.meanings();
		int code = 0;
		int left = 0;
		for (Group group : content.groups()) {
			Group.Kind kind = group.kind();
			if (meanings == null || kind == Group.Kind.OTHER ||
					kind == Group.Kind.COMMENTS || kind == Group.Kind.LEFT) {
				continue;
			}
			for (WordPlaces.Place place : group.places()) {
				BuiltTrees.Definition d = meanings.get(place);
				++code;
				if (!content.ticked().contains(place) && (d == null ||
						d.guess() || d.orLanguage() || (d.why() != null &&
						d.why() != OneText.Why.LANGUAGE))) {
					++left;
				}
			}
		}
		String word = content.word();
		BuiltTrees.Refusal refused = content.refused();
		if (code == 0) {
			return null;
		} else if (content.ticked().isEmpty() && refused != null) {
			String file = Objects.toString(refused.file(), "");
			String line = refused.why() == OneText.Refused.UNREAD ? file
					: file.equals(content.shown())
					? context.getString(R.string.uses_line, refused.line() + 1)
					: context.getString(R.string.rename_also_line,
					refused.line() + 1, file);
			return context.getString(switch (refused.why()) {
				case NOT_COMPILED -> R.string.rename_not_compiled;
				case BUILT_IN -> R.string.rename_built_in;
				case UNWRITTEN -> R.string.rename_unwritten;
				case APP_UNIFORM -> R.string.rename_app_uniform;
				case UNREAD -> R.string.rename_unread;
				default -> R.string.rename_untold;
			}, word, line);
		} else if (content.ticked().isEmpty()) {
			return null;
		}
		return left == 0 ? null : context.getResources().getQuantityString(
				R.plurals.rename_left_out, left, left, word);
	}

	private void checkName() {
		String typed = name.getText().toString();
		String problem = actions.problem(typed);
		nameBox.setError(problem != null && !problem.isEmpty()
				? problem
				: null);
		nameBox.setHelperText(null);
		if (problem == null) {
			actions.used(typed, where -> {
				if (typed.equals(name.getText().toString())) {
					nameBox.setHelperText(where);
				}
			});
		}
		countTicked();
	}

	private void countTicked() {
		note();
		int count = adapter.ticked.size();
		Resources res = view.getResources();
		rename.setText(opening ? res.getString(R.string.nav_rename)
				: res.getQuantityString(R.plurals.uses_rename_places, count,
				count));
		// Never before the places are known.
		rename.setEnabled(!opening && count > 0 &&
				actions.problem(name.getText().toString()) == null);
	}

	// From 8 dp under the status bar down to the keyboard, which the
	// window makes room for, so that the list is never under either.
	private void fitAboveKeyboard(@NonNull Context context) {
		BottomSheetBehavior<?> behavior = dialog.getBehavior();
		int most = Math.round(MAX_HEIGHT *
				context.getResources().getDisplayMetrics().heightPixels);
		behavior.setMaxHeight(most);
		behavior.setSkipCollapsed(true);
		behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
		int gap = Math.round(8 * context.getResources().getDisplayMetrics()
				.density);
		int[] top = new int[1];
		ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
			top[0] = insets.getInsets(WindowInsetsCompat.Type.statusBars())
					.top;
			v.setPadding(v.getPaddingLeft(), v.getPaddingTop(),
					v.getPaddingRight(),
					SystemBarMetrics.navigationInset(insets));
			return insets;
		});
		((View) view.getParent().getParent()).addOnLayoutChangeListener(
				(p, left, t, right, bottom, oldLeft, oldTop, oldRight,
						oldBottom) -> {
					int height = Math.min(most, bottom - t - gap - top[0]);
					if (behavior.getMaxHeight() != height) {
						behavior.setMaxHeight(height);
					}
				});
		Window window = dialog.getWindow();
		if (window != null) {
			window.setSoftInputMode(WindowManager.LayoutParams
					.SOFT_INPUT_ADJUST_RESIZE);
		}
	}

	// By definition, in a few words; null for nothing known.
	@Nullable
	static String meaning(@NonNull Context context,
			@Nullable BuiltTrees.Definition definition,
			@NonNull WordPlaces.Place place, @NonNull String word,
			@Nullable BuiltTrees.Definition common) {
		if (definition == null) {
			return null;
		}
		List<BuiltTrees.Place> places = definition.places();
		boolean guess = definition.guess();
		if (definition.why() != null) {
			return context.getString(!places.isEmpty()
					? R.string.uses_untold
					: switch (definition.why()) {
				case NOT_COMPILED -> guess
						? R.string.definition_not_compiled_guess
						: R.string.definition_not_compiled;
				case LANGUAGE -> R.string.definition_builtin;
				case NOT_DECLARED -> guess ? R.string.definition_none_guess
						: R.string.definition_none;
				case BROKEN -> R.string.definition_broken;
				case UNKNOWN_TYPE -> R.string.definition_unknown_type;
				default -> R.string.uses_untold;
			}, word);
		}
		BuiltTrees.Place at = places.get(0);
		String file = Objects.toString(at.file(), "");
		if (definition.equals(common) && !isHere(at, place)) {
			return null;
		}
		String said = places.size() > 1
				? context.getResources().getQuantityString(
				R.plurals.uses_declared_places, places.size(),
				places.size())
				: !file.equals(place.file())
				? context.getString(R.string.uses_declared_in, at.line() + 1,
				file)
				: !isHere(at, place)
				? context.getString(R.string.uses_declared_line, at.line() + 1)
				: context.getString(R.string.uses_declared_here);
		return guess ? context.getString(R.string.uses_guess, said)
				: definition.orLanguage()
				? context.getString(R.string.uses_or_built_in, said)
				: said;
	}

	private static boolean isHere(@NonNull BuiltTrees.Place at,
			@NonNull WordPlaces.Place place) {
		return Objects.toString(at.file(), "").equals(place.file()) &&
				at.line() == place.line() && at.start() == place.column();
	}

	// The one declaration that most rows certain of one mean, the first of
	// equals, if two of them are elsewhere: the notes say it for them.
	// Others say their own. Only rows of files connected to the shown one
	// vote: the others are strangers to the name asked, and say their own.
	@Nullable
	static BuiltTrees.Definition sameDeclaration(@NonNull Content content) {
		if (content.meanings() == null) {
			return null;
		}
		Map<BuiltTrees.Definition, Integer> elsewhere = new LinkedHashMap<>();
		for (Group group : content.groups()) {
			if (group.kind() == Group.Kind.OTHER) {
				continue;
			}
			for (WordPlaces.Place place : group.places()) {
				BuiltTrees.Definition d = content.meanings().get(place);
				if (d == null || d.why() != null || d.guess() ||
						d.orLanguage() || d.places().size() != 1 ||
						isHere(d.places().get(0), place)) {
					continue;
				}
				Integer rows = elsewhere.get(d);
				elsewhere.put(d, rows != null ? rows + 1 : 1);
			}
		}
		BuiltTrees.Definition most = null;
		int rows = 1;
		for (var one : elsewhere.entrySet()) {
			if (one.getValue() > rows) {
				most = one.getKey();
				rows = one.getValue();
			}
		}
		return most;
	}

	/**
	 * Return the part of line to show in columns characters with the
	 * name from at to at + length in it: from its first character that
	 * is no blank, the name in the middle unless it fits with the line's
	 * start, an ellipsis in place of the first or last character where
	 * the line goes on. A name too long for columns is shown from its
	 * start.
	 */
	@NonNull
	static Cut cut(@NonNull String line, int at, int length, int columns) {
		String s = line.replace('\t', ' ');
		int lead = 0;
		while (lead < at && s.charAt(lead) == ' ') {
			++lead;
		}
		s = s.substring(lead);
		at -= lead;
		int size = s.length();
		if (size <= columns) {
			return new Cut(s, at);
		}
		int from = at + length < columns
				? 0
				: length > columns - 2
				? Math.max(0, at - 1)
				: Math.min(at - (columns - length) / 2, size - columns);
		int to = Math.min(size, Math.max(from + columns, at + length + 1));
		StringBuilder sb = new StringBuilder(s.substring(from, to));
		if (from > 0) {
			sb.setCharAt(0, ELLIPSIS);
		}
		if (to < size) {
			sb.setCharAt(sb.length() - 1, ELLIPSIS);
		}
		return new Cut(sb.toString(), at - from);
	}

	private final class Adapter
			extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
		private static final int HEADING = 0;
		private static final int FILE = 1;
		private static final int PLACE = 2;
		private static final int FOLD = 3;

		// A row: the heading of a group, a file over places, or a place,
		// each in its group.
		private record Row(int type, @NonNull Group group,
				@Nullable String file, @Nullable WordPlaces.Place place) {
		}

		private final Set<WordPlaces.Place> ticked = new HashSet<>();
		private final Set<Group.Kind> unfolded = EnumSet.noneOf(
				Group.Kind.class);
		// Place rows made, on screen or not, that may have no box yet.
		private final Queue<View> boxless = new ArrayDeque<>();
		private final Typeface font;
		private final int accent;
		private final Runnable tickedChanged;
		@NonNull
		private List<Row> rows = Collections.emptyList();
		private boolean renaming;
		private int width;
		// Of the widest line number listed.
		private int digits = 1;

		private Adapter(@NonNull Typeface font, int accent,
				@NonNull Runnable tickedChanged) {
			this.font = font;
			this.accent = accent;
			this.tickedChanged = tickedChanged;
		}

		private void show(@NonNull Content content) {
			int last = 0;
			ticked.clear();
			ticked.addAll(content.ticked());
			for (Group group : content.groups()) {
				for (WordPlaces.Place place : group.places()) {
					last = Math.max(last, place.line() + 1);
				}
			}
			digits = String.valueOf(last).length();
			list();
		}

		private void setRenaming(boolean renaming) {
			this.renaming = renaming;
			list();
		}

		@SuppressLint("NotifyDataSetChanged")
		private void setWidth(int width) {
			this.width = width;
			notifyDataSetChanged();
		}

		@SuppressLint("NotifyDataSetChanged")
		private void list() {
			List<Row> list = new ArrayList<>();
			// None while the places are searched for.
			for (Group group : content != null ? content.groups()
					: List.<Group>of()) {
				Group.Kind kind = group.kind();
				if (renaming && kind == Group.Kind.LEFT) {
					continue;
				}
				boolean folds = kind == Group.Kind.OTHER ||
						kind == Group.Kind.COMMENTS;
				if (folds || group.headed()) {
					list.add(new Row(folds ? FOLD : HEADING, group, null, null));
				}
				if (folds && !unfolded.contains(kind)) {
					continue;
				}
				// A text without a folder has one file, which is unnamed.
				boolean byFile = !content.shown().isEmpty() && (folds ||
						kind == Group.Kind.ELSEWHERE || kind == Group.Kind.LEFT);
				String file = null;
				for (WordPlaces.Place place : group.places()) {
					if (byFile && !place.file().equals(file)) {
						file = place.file();
						list.add(new Row(FILE, group, file, null));
					}
					list.add(new Row(PLACE, group, null, place));
				}
			}
			rows = list;
			notifyDataSetChanged();
		}

		@Override
		public int getItemViewType(int position) {
			return rows.get(position).type();
		}

		@Override
		public int getItemCount() {
			return rows.size();
		}

		@NonNull
		@Override
		public RecyclerView.ViewHolder onCreateViewHolder(
				@NonNull ViewGroup parent, int type) {
			int layout = switch (type) {
				case HEADING -> R.layout.row_go_to_heading;
				case FILE -> R.layout.row_uses_file;
				case FOLD -> R.layout.row_uses_fold;
				default -> R.layout.row_use;
			};
			View view = LayoutInflater.from(parent.getContext()).inflate(
					layout, parent, false);
			if (type == PLACE) {
				((TextView) view.findViewById(R.id.use_code))
						.setTypeface(font);
				boxless.add(view);
			}
			return new RecyclerView.ViewHolder(view) {
			};
		}

		@Override
		public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder,
				int position) {
			Row row = rows.get(position);
			View view = holder.itemView;
			Context context = view.getContext();
			Group group = row.group();
			switch (row.type()) {
				case HEADING -> {
					((TextView) view).setText(switch (group.kind()) {
						case FUNCTION -> context.getString(
								R.string.uses_in_function, group.name());
						case ELSEWHERE -> context.getString(
								R.string.uses_elsewhere);
						case LEFT -> context.getString(R.string.uses_left,
								group.name());
						default -> group.name();
					});
					ViewCompat.setAccessibilityHeading(view, true);
				}
				case FILE -> ((TextView) view).setText(row.file());
				case FOLD -> bindFold((TextView) view, group.kind(),
						group.places().size());
				default -> bindPlace(view, group, row.place());
			}
		}

		private void bindFold(@NonNull TextView view,
				@NonNull Group.Kind kind, int count) {
			Context context = view.getContext();
			boolean open = unfolded.contains(kind);
			String title = context.getString(kind == Group.Kind.OTHER
					? R.string.uses_other
					: R.string.uses_in_comments);
			view.setText(title + " · " + count);
			view.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, open
					? R.drawable.ic_keyboard_arrow_up
					: R.drawable.ic_keyboard_arrow_down, 0);
			view.setContentDescription(title + ", " + count);
			ViewCompat.setStateDescription(view, context.getString(open
					? R.string.a11y_expanded
					: R.string.a11y_collapsed));
			ViewCompat.setAccessibilityHeading(view, true);
			view.setOnClickListener(v -> {
				if (!unfolded.remove(kind)) {
					unfolded.add(kind);
				}
				list();
			});
		}

		private void bindPlace(@NonNull View view, @NonNull Group group,
				@NonNull WordPlaces.Place place) {
			Context context = view.getContext();
			TextView number = view.findViewById(R.id.use_line);
			TextView code = view.findViewById(R.id.use_code);
			boolean left = group.kind() == Group.Kind.LEFT;
			CheckBox tick = stubbed(view, R.id.use_tick_stub, R.id.use_tick,
					renaming);
			Button renameOne = stubbed(view, R.id.use_rename_stub,
					R.id.use_rename, left);
			String word = left ? group.name() : content.word();
			String meaning = content.meanings() == null ? null
					: meaning(context, content.meanings().get(place), place,
					word, common);
			TextView means = view.findViewById(R.id.use_meaning);
			means.setText(meaning);
			means.setVisibility(meaning != null ? View.VISIBLE : View.GONE);
			number.setText(String.valueOf(place.line() + 1));
			number.setMinWidth(Math.round(number.getPaint().measureText(
					"0") * digits));
			if (tick != null) {
				tick.setChecked(ticked.contains(place));
			}
			if (renameOne != null) {
				renameOne.setContentDescription(context.getString(
						R.string.a11y_use_rename, place.line() + 1));
				renameOne.setOnClickListener(v -> actions.renameLeft(place));
			}
			// After the views beside it are shown, so its room is known.
			Cut cut = cut(place.code(), place.column(), word.length(),
					columns(view, number, renaming ? tick : renameOne));
			SpannableStringBuilder sb = new SpannableStringBuilder(
					DocsSheet.colour(context, cut.text()));
			sb.setSpan(new ForegroundColorSpan(accent), cut.at(),
					Math.min(cut.text().length(), cut.at() + word.length()),
					Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
			code.setText(sb);
			String line = place.code().trim();
			String said = place.file().equals(content.shown())
					? context.getString(R.string.a11y_use,
					place.line() + 1, line)
					: context.getString(R.string.a11y_use_in, place.file(),
					place.line() + 1, line);
			view.setContentDescription(meaning == null ? said
					: context.getString(R.string.a11y_use_meaning, said,
					meaning));
			// Renaming, the row is its box.
			boolean checks = renaming;
			ViewCompat.setAccessibilityDelegate(view,
					new AccessibilityDelegateCompat() {
						@Override
						public void onInitializeAccessibilityNodeInfo(
								@NonNull View host,
								@NonNull AccessibilityNodeInfoCompat info) {
							super.onInitializeAccessibilityNodeInfo(host,
									info);
							if (checks) {
								info.setClassName(CheckBox.class.getName());
								info.setCheckable(true);
								info.setChecked(ticked.contains(place));
							}
						}
					});
			view.setOnClickListener(v -> {
				if (!checks) {
					dialog.dismiss();
					actions.go(place);
					return;
				}
				if (!ticked.remove(place)) {
					ticked.add(place);
				}
				tick.setChecked(ticked.contains(place));
				tickedChanged.run();
			});
		}

		// Shows the view of stub in row, made at first, or hides it; null
		// while it was never shown.
		@Nullable
		@SuppressWarnings("unchecked")
		private <T extends View> T stubbed(@NonNull View row, int stub, int id,
				boolean show) {
			View view = row.findViewById(id);
			if (view == null && show) {
				view = ((ViewStub) row.findViewById(stub)).inflate();
			}
			if (view != null) {
				view.setVisibility(show ? View.VISIBLE : View.GONE);
			}
			return (T) view;
		}

		// How many characters of code fit in row beside number and
		// beside.
		private int columns(@NonNull View row, @NonNull TextView number,
				@Nullable View beside) {
			if (width <= 0) {
				return Integer.MAX_VALUE;
			}
			float room = width - row.getPaddingStart() -
					row.getPaddingEnd() - number.getMinWidth() -
					TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 12,
							row.getResources().getDisplayMetrics());
			if (beside != null && beside.getVisibility() == View.VISIBLE) {
				beside.measure(View.MeasureSpec.UNSPECIFIED,
						View.MeasureSpec.UNSPECIFIED);
				room -= beside.getMeasuredWidth() +
						((ViewGroup.MarginLayoutParams) beside
								.getLayoutParams()).getMarginStart();
			}
			TextView code = row.findViewById(R.id.use_code);
			// One less, so that rounding never cuts the line once more.
			return Math.max(1, (int) (room / code.getPaint()
					.measureText("m")) - 1);
		}
	}
}
