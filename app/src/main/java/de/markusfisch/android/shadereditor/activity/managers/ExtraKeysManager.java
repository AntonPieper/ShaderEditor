package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.LinearLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.util.Supplier;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.adapter.CompletionsAdapter;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.project.FileTexts.Callback;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.syntax.GlslCompletion;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.view.SystemBarMetrics;
import de.markusfisch.android.shadereditor.widget.FittingLinearLayout;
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

		/** The text the caret is in, null for none. */
		@Nullable
		Document document();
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
	@NonNull
	private final NameView nameForm;
	@NonNull
	private final MaterialButton nameAction;
	@NonNull
	private final MaterialButton addLibrary;
	@NonNull
	private final MaterialButton semicolon;
	// What the released app has not: the tools and how all share the row.
	@NonNull
	private final TypingTools tools;
	@NonNull
	private final TappedKey tapped;
	// How far the words reached that went with a tap.
	private int gone;
	// The items the strip was scrolled for, null after a tap on a word.
	@Nullable
	private List<String> stoodFor;
	@Nullable
	private KeysRow keysRow;
	@NonNull
	private final FileRow files;
	// Where the list's first line leads back to: the place jumped from, else
	// the file looked at before, else the shader opened before.
	@Nullable
	private Act back;
	// The same in short, for the row of files.
	@NonNull
	private CharSequence backLabel = "";
	@Nullable
	private Act before;
	@Nullable
	private Act last;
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
	private final View tuneView;
	// The signs in project mode, by how often GLSL needs them (the 22 bundled
	// shaders: 811 ( and ), 592 ;, 567 /, 412 =, 298 *, 57 { and }) and how
	// far they are on the common keyboards; then Tab, as lines are indented
	// by themselves. What does not fit scrolls.
	private static final List<String> KEYS = List.of("(", ")", ";", "/",
			"=", "*", "{", "}", CompletionsAdapter.TAB);

	// Whether the row follows the rules of project mode; the release
	// build's row stays as it was.
	private final boolean projectMode;
	// What was offered last, and whether the signs go with it.
	private List<String> offered = GlslCompletion.KEYS;
	private int typed;
	private boolean withSigns;
	private boolean hasWords;
	// No keyboard on the screen: the tools stand there by name.
	private boolean byName;
	private boolean tunable;
	private boolean misses;
	private boolean adds;
	private boolean hasText = true;
	// What stands in place of the completions, if anything.
	@Nullable
	private Reference reference;
	@Nullable
	private NameView.Name name;
	// The one its button shows.
	@Nullable
	private NameView.Name faced;
	// While a number is tuned the bar stands where the keys are.
	private boolean covered;
	private boolean adjusting;
	// Something lies over the code, which keeps its room.
	private boolean over;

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
		semicolon = extraKeysView.findViewById(R.id.insert_semicolon);
		tapped = new TappedKey((ViewGroup) extraKeysView, editor::document,
				this::offer);
		tools = new TypingTools(extraKeysView, tapped);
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
		// The form has no room beside the action: held, it looks up.
		if (projectMode) {
			nameAction.setOnLongClickListener(v -> {
				if (name != null) {
					name.open().run();
				}
				return name != null;
			});
		}
		files = new FileRow(rootView);
		tuneView = extraKeysView.findViewById(R.id.tune);

		completions.setLayoutManager(new LinearLayoutManager(
				activity, RecyclerView.HORIZONTAL, false));
		completionsAdapter = new CompletionsAdapter((word, typed) -> {
			type(() -> {
				if (CompletionsAdapter.TAB.equals(word)) {
					editor.tab();
				} else {
					editor.complete(word, typed);
				}
			});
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
			extraKeysView.getLayoutParams().height =
					extraKeysView.getResources().getDimensionPixelSize(
							R.dimen.typing_row);
			extraKeysView.setBackgroundColor(MaterialColors.getColor(
					extraKeysView, com.google.android.material.R.attr
							.colorSurfaceContainer));
			keysRow = new KeysRow((FittingLinearLayout) extraKeysView,
					completionsAdapter);
			// What explains stands before the state, not at the edge.
			((LinearLayout.LayoutParams) signatureView.getLayoutParams())
					.setMarginEnd(0);
		}
		completions.addItemDecoration(new Hairlines(Objects.requireNonNull(
				ContextCompat.getDrawable(activity,
						R.drawable.divider_with_padding_vertical)),
				projectMode));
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
		tools.closeList();
	}

	// Words go once one is put in, or a sign behind them: up to there the
	// strip keeps an empty place, so that a second tap types no sign.
	private void type(@NonNull Runnable put) {
		gone = completions.getPaddingLeft();
		if (!projectMode || !hasWords && !tapped.stays(completions)) {
			put.run();
			return;
		}
		for (int i = 0; i < completions.getChildCount(); ++i) {
			View cell = completions.getChildAt(i);
			int at = completions.getChildAdapterPosition(cell);
			if (at >= 0 && !CompletionsAdapter.isKey(
					completionsAdapter.getCurrentList().get(at))) {
				gone = Math.min(cell.getRight(), completions.getWidth());
			}
		}
		tapped.act(completions, put);
	}

	/**
	 * Offer words, of each of which position characters are typed already;
	 * signs says whether the signs go behind them.
	 */
	public void setCompletions(@NonNull List<String> words, int position,
			boolean signs) {
		if (projectMode && position == typed && signs == withSigns &&
				words.equals(offered)) {
			return;
		}
		offered = words;
		typed = position;
		withSigns = signs;
		offer();
	}

	private void offer() {
		if (!projectMode) {
			hasWords = true;
			completionsAdapter.submitCompletions(offered, typed, () -> {
			});
			return;
		}
		boolean keysFirst = GlslCompletion.startsWithKeys(offered);
		// Behind a word that is whole the signs come first.
		List<String> words = keysFirst
				? offered.subList(GlslCompletion.KEYS.size(), offered.size())
				: offered;
		var preferences = ShaderEditorApp.preferences;
		List<String> keys = byName || !preferences.showExtraKeys()
				? Collections.emptyList()
				: preferences.doesShowInsertTab()
				? KEYS
				: KEYS.subList(0, KEYS.size() - 1);
		List<String> items = new ArrayList<>(keysFirst ? keys : words);
		if (keysFirst) {
			items.addAll(words);
		} else if (withSigns) {
			items.addAll(keys);
		}
		hasWords = !words.isEmpty();
		if (keysRow != null) {
			keysRow.setSigns(preferences.doesShowInsertTab()
					? KEYS.size() : KEYS.size() - 1, hasWords);
		}
		boolean stays = tapped.stays(completions);
		// Other words are there at once.
		boolean first = !items.isEmpty() &&
				!CompletionsAdapter.isKey(items.get(0));
		completionsAdapter.submitCompletions(items, typed, () -> {
			completions.setPadding(stays && !first ? gone : 0, 0, 0, 0);
			// As words come or go the strip stands at its start, each sign
			// where it always is; else only the user scrolls it.
			if (stays ? first : !items.equals(stoodFor)) {
				completions.scrollToPosition(0);
			}
			stoodFor = stays ? null : items;
		});
		render();
	}

	// What stands in the row now, but for how wide it is (KeysRow).
	private void render() {
		View kept = kept();
		boolean refers = reference != null || kept == referenceView;
		referenceView.setVisibility(getVisibility(refers));
		if (!projectMode) {
			nameForm.setVisibility(getVisibility(name != null));
			nameAction.setVisibility(getVisibility(name != null &&
					name.act() != null));
			completions.setVisibility(getVisibility(name == null));
			return;
		}
		boolean words = hasWords || tapped.stays(completions);
		tools.show(byName, words || refers);
		completions.setVisibility(getVisibility(!refers &&
				(words || !byName)));
		stand(referenceView, reference != null, kept);
		for (View button : new View[]{referenceShow, referenceLookUp,
				referenceOpen, referenceReplace}) {
			button.setEnabled(reference != null);
		}
		// One thing at the end, what the caret needs most first.
		boolean still = !refers && kept == null;
		boolean free = still && !tapped.stays(completions);
		boolean fixes = misses && (free || kept == semicolon);
		boolean names = !fixes && !hasWords && name != null && (free ||
				kept == nameAction && faced != null &&
						looksAlike(name, faced));
		boolean tunes = !fixes && !names && tunable &&
				(free || kept == tuneView);
		boolean calls = still && !fixes && !names && !tunes && !byName &&
				!hasWords && signatureView.getSignature() != null;
		if (names) {
			face(name);
		}
		stand(semicolon, fixes, kept);
		stand(nameAction, names && name.act() != null, kept);
		nameForm.setVisibility(getVisibility(names && name.act() == null));
		stand(tuneView, tunes, kept);
		signatureView.setVisibility(getVisibility(calls));
		stand(addLibrary, adds, kept);
		if (keysRow != null) {
			keysRow.setInfo(calls ? signatureView
							: names && name.act() == null ? nameForm : null,
					calls ? signatureView.getSignature().text()
							: names ? name.form() : "");
		}
	}

	// The one thing that was tapped and keeps its place.
	@Nullable
	private View kept() {
		for (View thing : new View[]{referenceView, nameAction, semicolon,
				tuneView, addLibrary}) {
			if (tapped.stays(thing)) {
				return thing;
			}
		}
		return null;
	}

	private static void stand(@NonNull View thing, boolean live,
			@Nullable View kept) {
		thing.setVisibility(getVisibility(live || thing == kept));
		thing.setEnabled(live);
		thing.setAlpha(live ? 1 : TypingTools.PALE);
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
		signatureView.setSignature(signature);
		if (projectMode) {
			render();
		} else if (shown != (before != null)) {
			signatureView.setVisibility(getVisibility(shown));
			// With a call the keys take the room they need, without one the
			// completions take all of it.
			var params = (LinearLayout.LayoutParams)
					completions.getLayoutParams();
			params.width = shown ? ViewGroup.LayoutParams.WRAP_CONTENT : 0;
			params.weight = shown ? 0 : 1;
			completions.setLayoutParams(params);
		}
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
		if (reference == null) {
			render();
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
		onTap(referenceReplace, reference.replace());
		render();
	}

	/**
	 * Show the name the caret rests in in place of the completions,
	 * them when null. It is not announced: it would speak at every
	 * arrow key; the code's own actions are TalkBack's way to it.
	 */
	public void showName(@Nullable NameView.Name name) {
		NameView.Name was = this.name;
		this.name = name;
		// Every edit and move of the caret comes here.
		if (projectMode && tapped.follow()) {
			offer();
		}
		if (name == null && was == null) {
			return;
		} else if (name != null && was != null && looksAlike(name, was)) {
			// The same item made again: nothing is drawn again.
			Runnable act = name.act();
			onTap(nameAction, act);
			return;
		}
		if (!projectMode && name != null) {
			face(name);
		}
		render();
	}

	private void face(@NonNull NameView.Name name) {
		if (name == faced) {
			return;
		}
		faced = name;
		nameForm.setForm(name.word(), name.form());
		nameForm.setContentDescription(name.spoken());
		Runnable act = name.act();
		Drawable icon = name.icon() != 0 ? ContextCompat.getDrawable(
				nameAction.getContext(), name.icon()) : null;
		if (keysRow != null) {
			keysRow.setFace(nameAction, name.action(), icon);
		} else {
			nameAction.setText(name.action());
			if (icon != null) {
				nameAction.setIcon(icon);
			}
		}
		nameAction.setContentDescription(name.actionSpoken());
		onTap(nameAction, act);
	}

	private void onTap(@NonNull View button, @Nullable Runnable act) {
		button.setOnClickListener(act == null ? null : projectMode
				? v -> tapped.act(v, act)
				: v -> act.run());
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
	 * shown, from 1, when name is null, doing back; none when back is null.
	 */
	public void showBack(@Nullable String name, int line,
			@Nullable Runnable back) {
		Context context = extraKeysView.getContext();
		backLabel = name != null ? name
				: context.getString(R.string.back_to_line, line);
		this.back = back == null ? null : backTo(name != null
				? context.getString(R.string.a11y_back_to, name)
				: context.getString(R.string.a11y_back_to_line, line), back);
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
				? project.stuck()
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
			before = backTo(extraKeysView.getContext()
					.getString(R.string.a11y_back_to, name),
					() -> open.done(last));
		}
		files.show(entries, open);
		// The editor may have come to show its code since the last asked.
		setVisible(ShaderEditorApp.preferences.showExtraKeys());
		showKeys();
	}

	/** Lead back to the shader called name, or nowhere for null. */
	void showLast(@Nullable String name, @NonNull Runnable open) {
		last = name == null ? null : backTo(extraKeysView.getContext()
				.getString(R.string.a11y_back_to, name), open);
		showKeys();
	}

	@NonNull
	private static Act backTo(@NonNull String title, @NonNull Runnable go) {
		return new Act(title, R.drawable.ic_arrow_back, go);
	}

	// The way back in the list, and in front of the files where that is not.
	private void showKeys() {
		tools.setBack(back != null ? back : before != null ? before : last);
		Act rows = back != null &&
				extraKeysView.getVisibility() != View.VISIBLE ? back : null;
		files.showBack(rows != null ? backLabel : null,
				rows != null ? rows.title() : null,
				rows != null ? rows.run() : null);
		if (projectMode) {
			render();
		}
	}

	private void bind(@NonNull View button, @Nullable Runnable action,
			int spoken, @NonNull String name) {
		button.setVisibility(getVisibility(action != null));
		onTap(button, action);
		button.setContentDescription(button.getContext().getString(spoken,
				name));
	}

	/**
	 * Offer to tune number, the one the caret is on, with onTune; none
	 * for null.
	 */
	public void setTunable(@androidx.annotation.Nullable String number,
			@androidx.annotation.Nullable Runnable onTune) {
		tunable = number != null && onTune != null;
		onTap(tuneView, onTune);
		if (tunable) {
			tuneView.setContentDescription(tuneView.getContext().getString(
					R.string.a11y_tune, number));
		}
		if (projectMode) {
			render();
		} else {
			tuneView.setVisibility(getVisibility(tunable));
		}
	}

	/** Offer to put in the ';' the line of the caret misses; not when null. */
	public void setMissing(@Nullable Runnable insert) {
		onTap(semicolon, insert);
		if (misses != (insert != null)) {
			misses = insert != null;
			render();
		}
	}

	/** Offer to add a library, doing add; not when null. */
	public void showAddLibrary(@Nullable Runnable add) {
		onTap(addLibrary, add);
		if (adds != (add != null)) {
			adds = add != null;
			render();
		}
	}

	/** Take what the tools of the row do. */
	void setHost(@NonNull MainMenuManager.EditorActions edits,
			@NonNull Runnable add, @NonNull Supplier<Boolean> focus) {
		tools.setHost(edits, add, focus);
	}

	/** The tools, for what the bar at the foot has too. */
	@NonNull
	TypingTools tools() {
		return tools;
	}

	public void updateVisibility() {
		var preferences = ShaderEditorApp.preferences;
		setVisible(preferences.showExtraKeys());
		if (projectMode) {
			offer();
		}
		// In project mode Tab is one of the keys.
		insertTabView.setVisibility(getVisibility(!projectMode &&
				preferences.doesShowInsertTab()));
	}

	/** The row of files does not show while the panel of controls is open. */
	public void setAdjusting(boolean adjusting) {
		this.adjusting = adjusting;
		setVisible(ShaderEditorApp.preferences.showExtraKeys());
	}

	/** Take whether something lies over the code and the row. */
	void setOver(boolean over) {
		this.over = over;
		setVisible(true);
	}

	boolean isShown() {
		return extraKeysView.getVisibility() == View.VISIBLE;
	}

	/** Hide the keys while something else stands where they are. */
	public void setCovered(boolean covered) {
		this.covered = covered;
		setVisible(ShaderEditorApp.preferences.showExtraKeys());
	}

	public void setVisible(boolean visible) {
		boolean code = hasText && !covered && !inFind();
		boolean keyboard = SoftKeyboard.takesRoom(extraKeysView);
		// With the shaders in files the row is there while one types, and the
		// setting has only the signs leave.
		boolean shown = projectMode
				? code && !over && codeShown.shown() && (keyboard ||
						tools.hasCodeFocus() && hardwareKeyboard())
				: visible && code && (keyboard ||
						!ShaderEditorApp.preferences.autoHideExtraKeys());
		boolean changed = shown !=
				(extraKeysView.getVisibility() == View.VISIBLE);
		extraKeysView.setVisibility(getVisibility(shown));
		if (!shown) {
			tools.closeList();
		}
		if (projectMode && shown && (changed || byName == keyboard)) {
			byName = !keyboard;
			offer();
		}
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

	// A hairline after each cell of what inserts; with words only, after
	// each word.
	private static final class Hairlines extends RecyclerView.ItemDecoration {
		@NonNull
		private final Drawable line;
		private final boolean words;

		private Hairlines(@NonNull Drawable line, boolean words) {
			this.line = line;
			this.words = words;
		}

		@Override
		public void getItemOffsets(@NonNull Rect outRect, @NonNull View view,
				@NonNull RecyclerView parent,
				@NonNull RecyclerView.State state) {
			outRect.set(0, 0, has(view, parent) ? line.getIntrinsicWidth()
					: 0, 0);
		}

		@Override
		public void onDraw(@NonNull Canvas canvas,
				@NonNull RecyclerView parent,
				@NonNull RecyclerView.State state) {
			for (int i = 0, n = parent.getChildCount(); i < n; ++i) {
				View child = parent.getChildAt(i);
				if (!has(child, parent)) {
					continue;
				}
				int right = child.getRight() +
						Math.round(child.getTranslationX());
				line.setBounds(right, 0, right + line.getIntrinsicWidth(),
						parent.getHeight());
				line.draw(canvas);
			}
		}

		private boolean has(@NonNull View view,
				@NonNull RecyclerView parent) {
			if (!words) {
				return true;
			}
			int position = parent.getChildAdapterPosition(view);
			return position != RecyclerView.NO_POSITION &&
					parent.getAdapter() instanceof CompletionsAdapter items &&
					position < items.getItemCount() &&
					!CompletionsAdapter.isKey(
							items.getCurrentList().get(position));
		}
	}

	private static int getVisibility(boolean isVisible) {
		return isVisible ? View.VISIBLE : View.GONE;
	}
}
