package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.LinearLayout;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.adapter.CompletionsAdapter;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.project.FileTexts.Callback;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.syntax.GlslCompletion;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.view.SystemBarMetrics;
import de.markusfisch.android.shadereditor.widget.NameView;
import de.markusfisch.android.shadereditor.widget.SignatureView;

public class ExtraKeysManager implements ViewTreeObserver.OnGlobalFocusChangeListener {
	/** Whether the code is shown, over the picture. */
	public interface Code {
		boolean shown();
	}

	public interface Editor extends CompletionsAdapter.LookUp {
		/** Put in word, of which typed characters are typed already. */
		void complete(@NonNull String word, int typed);

		/** Do what the Tab key does. */
		void tab();
	}

	/**
	 * The file the caret rests in the path of, as the strip shows it in
	 * place of the completions: its name, its picture or null for none
	 * yet, what it is, for code the names it declares or null where they
	 * are not known, and what Show, Look up, Open and Replace do, each
	 * null when it is not offered.
	 */
	public record Reference(@NonNull String name, @Nullable Bitmap picture,
			@NonNull Kind kind, @Nullable String names,
			@Nullable Runnable show, @Nullable Runnable lookUp,
			@Nullable Runnable open,
			@Nullable Runnable replace) {
		public enum Kind {PASS, IMAGE, CODE}
	}

	@NonNull
	private final View extraKeysView;
	@NonNull
	private final View referenceView;
	@NonNull
	private final ImageView referencePicture;
	@NonNull
	private final TextView referenceNames;
	@NonNull
	private final View referenceShow;
	@NonNull
	private final View referenceLookUp;
	@NonNull
	private final View referenceOpen;
	@NonNull
	private final View referenceReplace;
	// What can be done with the file, Add library beside it, and the icon
	// of each.
	@NonNull
	private final Map<MaterialButton, Drawable> referenceActions =
			new LinkedHashMap<>();
	@NonNull
	private final MaterialButton addLibrary;
	@NonNull
	private final View nameRow;
	@NonNull
	private final NameView nameForm;
	@NonNull
	private final MaterialButton nameAction;
	@NonNull
	private final MaterialButton backView;
	@NonNull
	private final FileRow files;
	// The way back, and the file looked at before, which the strip's one
	// key shows where there is no way back.
	@Nullable
	private Key back;
	@Nullable
	private Key before;
	@NonNull
	private Code codeShown = () -> false;
	@NonNull
	private final View insertTabView;
	@NonNull
	private final CompletionsAdapter completionsAdapter;
	@NonNull
	private final RecyclerView completions;
	@NonNull
	private final SignatureView signatureView;
	@NonNull
	private final android.widget.Button tuneView;
	@androidx.annotation.Nullable
	private Runnable onTune;
	// The keys in project mode, Tab first, then by how often GLSL needs
	// them (the 22 bundled shaders: 811 ( and ), 592 ;, 567 /, 412 =,
	// 298 *, 57 { and }) and how far they are on the common keyboards.
	// What does not fit scrolls.
	private static final List<String> KEYS = List.of(CompletionsAdapter.TAB,
			"(", ")", ";", "/", "=", "*", "{", "}");

	// Whether the row follows the rules of project mode; the release
	// build's row stays as it was.
	private final boolean projectMode;
	private final int hairline;
	// How wide a key is, in pixels, once the strip has a width.
	private int keyWidth;
	// Whether the completions are the keys.
	private boolean keysShown;
	private boolean hasText = true;
	// What stands in place of the completions, if anything.
	@Nullable
	private Reference reference;
	@Nullable
	private NameView.Name name;
	// While a number is tuned the bar stands where the keys are.
	private boolean covered;
	private boolean adjusting;

	public ExtraKeysManager(@NonNull Activity activity,
			@NonNull View rootView, @NonNull Editor editor) {
		this.extraKeysView = rootView.findViewById(R.id.extra_keys);
		projectMode = activity.getResources().getBoolean(R.bool.project_mode);

		insertTabView = extraKeysView.findViewById(R.id.insert_tab);
		insertTabView.setOnClickListener(v -> editor.tab());

		completions = extraKeysView.findViewById(R.id.completions);
		signatureView = extraKeysView.findViewById(R.id.signature);
		// A tap or a long press explains the function called.
		signatureView.setOnClickListener(v -> lookUp(editor));
		signatureView.setOnLongClickListener(v -> {
			lookUp(editor);
			return true;
		});
		// What explains is looked up: "Double-tap to look up".
		ViewCompat.replaceAccessibilityAction(signatureView,
				AccessibilityNodeInfoCompat.AccessibilityActionCompat
						.ACTION_CLICK, activity.getString(R.string.look_up),
				null);
		referenceView = extraKeysView.findViewById(R.id.reference);
		referencePicture = extraKeysView.findViewById(R.id.reference_picture);
		referenceNames = extraKeysView.findViewById(R.id.reference_names);
		referenceNames.setTypeface(ShaderEditorApp.preferences.getFont());
		referenceShow = extraKeysView.findViewById(R.id.reference_show);
		referenceLookUp = extraKeysView.findViewById(R.id.reference_look_up);
		referenceOpen = extraKeysView.findViewById(R.id.reference_open);
		referenceReplace = extraKeysView.findViewById(R.id.reference_replace);
		addLibrary = extraKeysView.findViewById(R.id.add_library);
		for (View action : new View[]{referenceReplace, referenceShow,
				referenceLookUp, referenceOpen, addLibrary}) {
			MaterialButton button = (MaterialButton) action;
			referenceActions.put(button, button.getIcon());
		}
		nameRow = extraKeysView.findViewById(R.id.name);
		nameForm = extraKeysView.findViewById(R.id.name_form);
		nameForm.setOnClickListener(v -> {
			if (name != null) {
				name.open().run();
			}
		});
		nameForm.setOnLongClickListener(v -> {
			if (name != null) {
				name.open().run();
			}
			return true;
		});
		nameAction = extraKeysView.findViewById(R.id.name_action);
		// TalkBack: "Double-tap to look up", and a double-tap does
		// that, whatever a touch in its place would reach.
		ViewCompat.replaceAccessibilityAction(nameForm,
				AccessibilityNodeInfoCompat.AccessibilityActionCompat
						.ACTION_CLICK, activity.getString(R.string.look_up),
				(v, arguments) -> {
					if (name != null) {
						name.open().run();
					}
					return true;
				});
		backView = extraKeysView.findViewById(R.id.back_to_file);
		files = new FileRow(rootView);
		tuneView = extraKeysView.findViewById(R.id.tune);
		tuneView.setOnClickListener(v -> {
			if (onTune != null) {
				onTune.run();
			}
		});

		completions.setLayoutManager(new LinearLayoutManager(
				activity, RecyclerView.HORIZONTAL, false));
		completionsAdapter = new CompletionsAdapter((word, typed) -> {
			if (CompletionsAdapter.TAB.equals(word)) {
				editor.tab();
			} else {
				editor.complete(word, typed);
			}
		}, editor, projectMode);
		completions.setAdapter(completionsAdapter);
		// A new list's rows are bound before the old ones leave, and
		// the pool keeps 5 by default: room for a whole strip of keys
		// lets the next list bind them instead of inflating new ones.
		completions.getRecycledViewPool().setMaxRecycledViews(0, 32);
		// A new list shows in the next frame, without the fade and slide:
		// the strip keeps up with typing and never flashes empty between
		// two lists.
		completions.setItemAnimator(null);
		if (projectMode) {
			// A list that gains a first item, as the keys do with Tab,
			// starts at it, not where the old first one was; the keys
			// fit again when their number or the room changes.
			completionsAdapter.registerAdapterDataObserver(
					new RecyclerView.AdapterDataObserver() {
						@Override
						public void onItemRangeInserted(int start, int count) {
							if (start == 0) {
								completions.scrollToPosition(0);
							}
							fitKeys();
						}

						@Override
						public void onItemRangeRemoved(int start, int count) {
							fitKeys();
						}
					});
			extraKeysView.addOnLayoutChangeListener((v, left, top, right,
					bottom, oldLeft, oldTop, oldRight, oldBottom) ->
					v.post(() -> {
						setKeyWidth();
						fitReference();
						fitKeys();
					}));
		}

		Drawable line = Objects.requireNonNull(ContextCompat.getDrawable(
				activity, R.drawable.divider_with_padding_vertical));
		hairline = line.getIntrinsicWidth();
		completions.addItemDecoration(new Hairlines(line, projectMode));
		int padding = extraKeysView.getPaddingLeft();
		ViewCompat.setOnApplyWindowInsetsListener(extraKeysView, (v, insets) -> {
			Insets cutout = SystemBarMetrics.cutoutBesideBars(insets);
			v.setPadding(padding + cutout.left, 0, padding + cutout.right, 0);
			files.pad(padding + cutout.left, padding + cutout.right);
			setVisible(ShaderEditorApp.preferences.showExtraKeys());
			return insets;
		});
		extraKeysView.getViewTreeObserver().addOnGlobalFocusChangeListener(this);

		updateVisibility();
	}

	// A screen made again by recreate() keeps its window, and with it
	// this observer: stop listening, or it keeps the old screen alive.
	public void destroy() {
		ViewTreeObserver observer = extraKeysView.getViewTreeObserver();
		if (observer.isAlive()) {
			observer.removeOnGlobalFocusChangeListener(this);
		}
	}

	public void setCompletions(List<String> completions, int position) {
		// The keys, Tab first unless the setting hides it; none with a
		// hardware keyboard, which has them.
		keysShown = projectMode && completions == GlslCompletion.KEYS &&
				!hardwareKeyboard();
		if (projectMode && GlslCompletion.startsWithKeys(completions)) {
			// Words may follow the keys, which the strip then shows as
			// its own.
			List<String> words = completions.subList(
					GlslCompletion.KEYS.size(), completions.size());
			List<String> keys = hardwareKeyboard()
					? Collections.emptyList()
					: ShaderEditorApp.preferences.doesShowInsertTab()
					? KEYS
					: KEYS.subList(1, KEYS.size());
			if (words.isEmpty()) {
				completions = keys;
			} else {
				completions = new ArrayList<>(keys);
				completions.addAll(words);
			}
		}
		setKeyWidth();
		completionsAdapter.submitCompletions(completions, position);
		fitKeys();
	}

	// With a call the keys take the room they need, without one the
	// completions take all of it. In project mode the keys leave the
	// call's form the room of two keys at least, and the rest of them
	// scrolls: one item at the end. Where the keys do not all fit, their
	// room ends on half a key, which says that more can be swiped in:
	// the room is shortened before the item at the end, so no key moves.
	private void fitKeys() {
		LinearLayout.LayoutParams params = (LinearLayout.LayoutParams)
				completions.getLayoutParams();
		boolean form = signatureView.getVisibility() == View.VISIBLE;
		int width = form ? ViewGroup.LayoutParams.WRAP_CONTENT : 0;
		int gap = 0;
		if (projectMode && extraKeysView.getWidth() > 0 &&
				(form || keysShown)) {
			int key = keyWidth;
			int n = completionsAdapter.getItemCount();
			int keys = n * key + Math.max(0, n - 1) * hairline;
			if (form) {
				int room = extraKeysView.getWidth() -
						extraKeysView.getPaddingLeft() -
						extraKeysView.getPaddingRight() - 2 * key -
						(backView.getVisibility() == View.VISIBLE
								? backView.getWidth() + ((ViewGroup
								.MarginLayoutParams) backView.getLayoutParams())
								.getMarginEnd()
								: 0);
				width = Math.max(key, Math.min(keys,
						room - StripKeys.halfKey(room, keys, key, hairline)));
			} else if (completions.getVisibility() == View.VISIBLE) {
				int room = completions.getWidth() + params.rightMargin;
				gap = StripKeys.halfKey(room, keys, key, hairline);
			} else {
				// Hidden, the list keeps the width it was last laid out
				// with, which does not follow its margin: a gap found
				// from it changes the margin at every layout, without
				// end. The gap is found again when the list shows.
				gap = params.rightMargin;
			}
		}
		if (params.width != width || params.weight != (form ? 0 : 1) ||
				params.rightMargin != gap) {
			params.width = width;
			params.weight = form ? 0 : 1;
			params.rightMargin = gap;
			completions.setLayoutParams(params);
		}
	}

	// The width of a key follows from the strip's width and the number of
	// keys alone, so no key moves or changes while one types. It is set
	// where either can change, the strip's width and the Tab setting, and
	// only fitKeys reads it.
	private void setKeyWidth() {
		if (!projectMode || extraKeysView.getWidth() <= 0) {
			return;
		}
		Resources resources = extraKeysView.getResources();
		int room = extraKeysView.getWidth() - extraKeysView.getPaddingLeft() -
				extraKeysView.getPaddingRight();
		int count = ShaderEditorApp.preferences.doesShowInsertTab()
				? KEYS.size()
				: KEYS.size() - 1;
		keyWidth = StripKeys.width(room, count, hairline,
				resources.getDimensionPixelSize(R.dimen.se_key_min_width),
				resources.getDimensionPixelSize(R.dimen.se_key_height));
		completionsAdapter.setKeyWidth(keyWidth);
	}

	// A hardware keyboard is attached and not hidden, by the device's
	// configuration; a cover or a dock may report one too.
	private boolean hardwareKeyboard() {
		Configuration config = extraKeysView.getResources()
				.getConfiguration();
		return config.keyboard == Configuration.KEYBOARD_QWERTY &&
				config.hardKeyboardHidden ==
						Configuration.HARDKEYBOARDHIDDEN_NO;
	}

	/**
	 * Show the call being written behind the keys, which keep their
	 * places while it fills the rest of the strip, or none for null.
	 * TalkBack hears a call once when it opens, not at every comma,
	 * and not while something else is in front.
	 */
	public void setSignature(@Nullable SignatureView.Signature signature) {
		SignatureView.Signature before = signatureView.getSignature();
		boolean shown = signature != null;
		if (shown != (before != null)) {
			signatureView.setVisibility(getVisibility(shown));
			fitKeys();
		}
		signatureView.setSignature(signature);
		// Not under a sheet or dialog, whose window has the focus.
		if (shown && signatureView.hasWindowFocus() && (before == null ||
				!before.name().equals(signature.name()))) {
			signatureView.announceForAccessibility(
					signatureView.getContext().getString(
							R.string.a11y_signature_open, signature.name(),
							String.join(", ", signature.parameters())));
		}
	}

	private void lookUp(@NonNull Editor editor) {
		SignatureView.Signature signature = signatureView.getSignature();
		if (signature != null && editor.hasDocs(signature.name())) {
			editor.lookUp(signature.name());
		}
	}

	/** Show reference in place of the completions, them when null. */
	public void showReference(@Nullable Reference reference) {
		this.reference = reference;
		completions.setVisibility(getVisibility(reference == null &&
				name == null));
		referenceView.setVisibility(getVisibility(reference != null));
		if (reference == null) {
			// The key back has the room of the actions at once.
			fitReference();
			return;
		}
		String name = reference.name();
		// Code shows the names it declares in place of an icon; a
		// picture or a pass its picture. Either way the actions end the
		// row.
		String names = reference.names();
		referencePicture.setVisibility(getVisibility(names == null));
		referenceNames.setText(names);
		if (reference.picture() != null) {
			referencePicture.setScaleType(ImageView.ScaleType.CENTER_CROP);
			referencePicture.setImageBitmap(reference.picture());
		} else {
			referencePicture.setScaleType(ImageView.ScaleType.FIT_CENTER);
			referencePicture.setImageResource(switch (reference.kind()) {
				case CODE -> R.drawable.ic_code;
				case IMAGE -> R.drawable.ic_image;
				case PASS -> R.drawable.picture_empty_frame;
			});
		}
		referencePicture.setContentDescription(extraKeysView.getContext()
				.getString(switch (reference.kind()) {
					case CODE -> R.string.a11y_reference_include;
					case IMAGE -> R.string.a11y_reference_image;
					case PASS -> R.string.a11y_reference_pass;
				}, name));
		bind(referenceShow, reference.show(), R.string.a11y_reference_show,
				name);
		bind(referenceLookUp, reference.lookUp(), R.string.a11y_look_up,
				name);
		bind(referenceOpen, reference.open(), R.string.a11y_reference_open,
				name);
		referenceReplace.setVisibility(getVisibility(reference.replace() != null));
		referenceReplace.setOnClickListener(reference.replace() != null
				? v -> reference.replace().run()
				: null);
		fitReference();
	}

	// Open is never lost, and an action keeps its word, which says what it
	// does. Where the row is too narrow, as at the largest text sizes,
	// these give way in turn: the names of the functions, the actions'
	// icons, the file name on the key back, the words of Add library, which
	// are long in some languages and leave its plus sign, then Look up.
	// Reckoned from the words, not from what is laid out, so that it
	// settles at once.
	private void fitReference() {
		Resources resources = extraKeysView.getResources();
		int most = resources.getDimensionPixelSize(
				R.dimen.strip_back_max_width);
		int room = extraKeysView.getWidth() - extraKeysView.getPaddingLeft() -
				extraKeysView.getPaddingRight();
		boolean icons = true;
		boolean addWord = true;
		if (room > 0) {
			// Without a reference Add library stands alone, after Tab.
			boolean among = reference != null;
			if (among) {
				room -= referencePicture.getVisibility() == View.VISIBLE
						? outer(referencePicture,
								referencePicture.getLayoutParams().width) : 0;
			} else if (insertTabView.getVisibility() == View.VISIBLE) {
				room -= outer(insertTabView,
						insertTabView.getLayoutParams().width);
			}
			int back = backView.getVisibility() == View.VISIBLE
					? outer(backView, Math.min(most, wide(backView, true)))
					: 0;
			boolean add = addLibrary.getVisibility() == View.VISIBLE;
			boolean lookUp = among && reference.lookUp() != null;
			icons = !among || back + actions(true, lookUp) <= room;
			int leastBack = resources.getDimensionPixelSize(
					R.dimen.strip_back_min_width);
			int chip = back > 0
					? Math.min(back, outer(backView, leastBack)) : 0;
			int words = among ? actions(icons, lookUp)
					: add ? wide(addLibrary, true) : 0;
			// A button wraps what is wider than its own most.
			if (add && (words + chip > room ||
					wide(addLibrary, icons) > addLibrary.getMaxWidth())) {
				addWord = false;
				// Without its word it keeps the icon's padding.
				words += Math.max(addLibrary.getMinWidth(),
						addLibrary.getPaddingLeft() +
								addLibrary.getPaddingRight() +
								addLibrary.getIconSize() +
								addLibrary.getIconPadding()) -
						wide(addLibrary, icons);
			}
			if (lookUp && reference.open() != null && words + chip > room) {
				lookUp = false;
				words -= wide((MaterialButton) referenceLookUp, icons);
			}
			referenceLookUp.setVisibility(getVisibility(lookUp));
			most = Math.min(most, Math.max(leastBack,
					room - words - outer(backView, 0)));
		}
		for (Map.Entry<MaterialButton, Drawable> action :
				referenceActions.entrySet()) {
			boolean icon = icons || action.getKey() == addLibrary && !addWord;
			if (icon != (action.getKey().getIcon() != null)) {
				action.getKey().setIcon(icon ? action.getValue() : null);
			}
		}
		// Only when it changes: a new text lays the strip out again.
		if (addWord == (addLibrary.getText().length() == 0)) {
			addLibrary.setText(addWord ? addLibraryWord() : null);
		}
		if (backView.getMaxWidth() != most) {
			backView.setMaxWidth(most);
		}
	}

	@NonNull
	private CharSequence addLibraryWord() {
		return extraKeysView.getResources().getText(R.string.add_library);
	}

	// The width of the actions the row offers, Look up only if asked.
	private int actions(boolean icons, boolean lookUp) {
		int width = 0;
		for (MaterialButton action : referenceActions.keySet()) {
			boolean shown = action == referenceLookUp
					? lookUp
					: action.getVisibility() == View.VISIBLE;
			width += shown ? wide(action, icons) : 0;
		}
		return width;
	}

	private int wide(@NonNull MaterialButton button, boolean icon) {
		// Add library may show none at the moment.
		CharSequence word = button == addLibrary ? addLibraryWord()
				: button.getText();
		return Math.max(button.getMinWidth(), button.getPaddingLeft() +
				button.getPaddingRight() +
				(int) Math.ceil(button.getPaint().measureText(
						word.toString())) +
				(icon ? button.getIconSize() + button.getIconPadding() : 0));
	}

	private static int outer(@NonNull View view, int width) {
		ViewGroup.MarginLayoutParams params =
				(ViewGroup.MarginLayoutParams) view.getLayoutParams();
		return width + params.getMarginStart() + params.getMarginEnd();
	}

	/**
	 * Show the name the caret rests in in place of the completions,
	 * them when null. It is not announced: it would speak at every
	 * arrow key; the code's own actions are TalkBack's way to it.
	 */
	public void showName(@Nullable NameView.Name name) {
		NameView.Name was = this.name;
		this.name = name;
		if (name == null && was == null) {
			return;
		} else if (name != null && was != null && looksAlike(name, was)) {
			// The same item made again: nothing is drawn again.
			Runnable act = name.act();
			nameAction.setOnClickListener(act != null ? v -> act.run() : null);
			return;
		}
		completions.setVisibility(getVisibility(reference == null &&
				name == null));
		nameRow.setVisibility(getVisibility(name != null));
		if (name == null) {
			return;
		}
		nameForm.setForm(name.word(), name.form());
		nameForm.setContentDescription(name.spoken());
		Runnable act = name.act();
		nameAction.setVisibility(act != null ? View.VISIBLE : View.GONE);
		nameAction.setText(name.action());
		if (name.icon() != 0) {
			nameAction.setIconResource(name.icon());
		}
		nameAction.setContentDescription(name.actionSpoken());
		nameAction.setOnClickListener(act != null ? v -> act.run() : null);
	}

	private static boolean looksAlike(@NonNull NameView.Name a,
			@NonNull NameView.Name b) {
		return a.word().equals(b.word()) && a.form().equals(b.form()) &&
				a.spoken().equals(b.spoken()) &&
				Objects.equals(a.action(), b.action()) &&
				a.icon() == b.icon() &&
				Objects.equals(a.actionSpoken(), b.actionSpoken());
	}

	/**
	 * Show the key back to the place named name, or to line of the file
	 * shown, from 1, when name is null, in front of the keys, doing back;
	 * none when back is null.
	 */
	public void showBack(@Nullable String name, int line,
			@Nullable Runnable back) {
		Context context = backView.getContext();
		this.back = back == null ? null : new Key(name != null
				? name
				: context.getString(R.string.back_to_line, line),
				name == null
						? context.getString(R.string.a11y_back_to_line, line)
						: context.getString(R.string.a11y_back_to, name),
				back);
		showKeys();
	}

	/** What says whether the code is shown, for the row of files. */
	public void setCodeShown(@NonNull Code codeShown) {
		this.codeShown = codeShown;
		setVisible(ShaderEditorApp.preferences.showExtraKeys());
	}

	/**
	 * Show the files opened in the shader that runs, with path of project
	 * in the editor, or none for null; open goes to one of them.
	 */
	public void showFiles(@Nullable OpenProject project,
			@Nullable ProjectPath path, @NonNull Callback<ProjectPath> open) {
		List<ProjectPath> row = project != null
				? project.row()
				: Collections.emptyList();
		List<String> names = FileRow.names(row);
		Set<ProjectPath> unsaved = project != null && row.size() > 1
				? project.unsaved()
				: Collections.emptySet();
		List<FileRow.Entry> entries = new ArrayList<>();
		for (int i = 0; i < row.size(); ++i) {
			ProjectPath entry = row.get(i);
			entries.add(new FileRow.Entry(entry, names.get(i),
					entry.equals(path), unsaved.contains(entry)));
		}
		// The key goes where Ctrl+Tab goes, also while nothing runs.
		ProjectPath last = project != null ? project.before(path) : null;
		before = null;
		if (last != null) {
			List<ProjectPath> among = row.contains(last)
					? row
					: List.of(path, last);
			String name = FileRow.names(among).get(among.indexOf(last));
			before = new Key(name, backView.getContext()
					.getString(R.string.a11y_back_to, name),
					() -> open.done(last));
		}
		files.show(entries, open);
		// The editor may have come to show its code since the last asked.
		setVisible(ShaderEditorApp.preferences.showExtraKeys());
		showKeys();
	}

	// The strip's key, and the row's own key back where the strip is not.
	private void showKeys() {
		// The row names every file, the one before too.
		Key key = back != null ? back : files.shows() ? null : before;
		backView.setVisibility(getVisibility(key != null));
		backView.setText(key != null ? key.label() : null);
		backView.setContentDescription(key != null ? key.spoken() : null);
		backView.setOnClickListener(key != null
				? v -> key.action().run()
				: null);
		Key rows = back != null &&
				extraKeysView.getVisibility() != View.VISIBLE ? back : null;
		files.showBack(rows != null ? rows.label() : null,
				rows != null ? rows.spoken() : null,
				rows != null ? rows.action() : null);
		fitReference();
		fitKeys();
	}

	private static void bind(@NonNull View button, @Nullable Runnable action,
			int spoken, @NonNull String name) {
		button.setVisibility(getVisibility(action != null));
		button.setOnClickListener(action != null ? v -> action.run() : null);
		button.setContentDescription(button.getContext().getString(spoken,
				name));
	}

	/**
	 * Offer to tune number, the one the caret is on, with onTune; none
	 * for null.
	 */
	public void setTunable(@androidx.annotation.Nullable String number,
			@androidx.annotation.Nullable Runnable onTune) {
		this.onTune = onTune;
		if (number == null || onTune == null) {
			tuneView.setVisibility(View.GONE);
			return;
		}
		tuneView.setContentDescription(tuneView.getContext().getString(
				R.string.a11y_tune, number));
		tuneView.setVisibility(View.VISIBLE);
	}

	/** Offer to add a library, doing add; not when null. */
	public void showAddLibrary(@Nullable Runnable add) {
		View button = extraKeysView.findViewById(R.id.add_library);
		button.setOnClickListener(add != null ? v -> add.run() : null);
		if (button.getVisibility() != getVisibility(add != null)) {
			button.setVisibility(getVisibility(add != null));
			fitReference();
		}
	}

	public void updateVisibility() {
		var preferences = ShaderEditorApp.preferences;
		setVisible(preferences.showExtraKeys());
		// In project mode Tab is one of the keys.
		insertTabView.setVisibility(getVisibility(!projectMode &&
				preferences.doesShowInsertTab()));
	}

	/** The row of files does not show while the panel of controls is open. */
	public void setAdjusting(boolean adjusting) {
		this.adjusting = adjusting;
		setVisible(ShaderEditorApp.preferences.showExtraKeys());
	}

	/** Hide the keys while something else stands where they are. */
	public void setCovered(boolean covered) {
		this.covered = covered;
		setVisible(ShaderEditorApp.preferences.showExtraKeys());
	}

	public void setVisible(boolean visible) {
		boolean code = hasText && !covered && !inFind();
		boolean keyboard = SoftKeyboard.takesRoom(extraKeysView);
		boolean shown = visible && code &&
				(!ShaderEditorApp.preferences.autoHideExtraKeys() || keyboard);
		boolean changed = shown !=
				(extraKeysView.getVisibility() == View.VISIBLE);
		extraKeysView.setVisibility(getVisibility(shown));
		// The files are no keys: the settings of those leave them.
		boolean row = files.shows();
		files.setReading(code && !keyboard && !adjusting && codeShown.shown());
		if (changed || row != files.shows()) {
			showKeys();
		}
	}

	/** Without a text to insert into, the keys are not shown. */
	public void setHasText(boolean hasText) {
		this.hasText = hasText;
		setVisible(ShaderEditorApp.preferences.showExtraKeys());
	}

	@Override
	public void onGlobalFocusChanged(View oldFocus, View newFocus) {
		setVisible(ShaderEditorApp.preferences.showExtraKeys());
	}

	// Whether a field of Find has the focus: the keys are for the code,
	// and step aside then.
	private boolean inFind() {
		View focus = extraKeysView.getRootView().findFocus();
		for (View view = focus; view != null;
				view = view.getParent() instanceof View parent
						? parent
						: null) {
			if (view.getId() == R.id.find_bar) {
				return true;
			}
		}
		return false;
	}

	private record Key(@NonNull CharSequence label,
			@NonNull CharSequence spoken, @NonNull Runnable action) {
	}

	// A hairline after each cell of what inserts; with notLast none after
	// the last, as what follows the keys, the call's form or Tune, is no
	// cell.
	private static final class Hairlines extends RecyclerView.ItemDecoration {
		@NonNull
		private final Drawable line;
		private final boolean notLast;

		private Hairlines(@NonNull Drawable line, boolean notLast) {
			this.line = line;
			this.notLast = notLast;
		}

		@Override
		public void getItemOffsets(@NonNull Rect outRect, @NonNull View view,
				@NonNull RecyclerView parent,
				@NonNull RecyclerView.State state) {
			outRect.set(0, 0, last(view, parent) ? 0
					: line.getIntrinsicWidth(), 0);
		}

		@Override
		public void onDraw(@NonNull Canvas canvas,
				@NonNull RecyclerView parent,
				@NonNull RecyclerView.State state) {
			for (int i = 0, n = parent.getChildCount(); i < n; ++i) {
				View child = parent.getChildAt(i);
				if (last(child, parent)) {
					continue;
				}
				int right = child.getRight() +
						Math.round(child.getTranslationX());
				line.setBounds(right, 0, right + line.getIntrinsicWidth(),
						parent.getHeight());
				line.draw(canvas);
			}
		}

		private boolean last(@NonNull View view,
				@NonNull RecyclerView parent) {
			RecyclerView.Adapter<?> adapter = parent.getAdapter();
			int position = parent.getChildAdapterPosition(view);
			return notLast && (adapter == null ||
					position == RecyclerView.NO_POSITION ||
					position == adapter.getItemCount() - 1);
		}
	}

	private static int getVisibility(boolean isVisible) {
		return isVisible ? View.VISIBLE : View.GONE;
	}
}
