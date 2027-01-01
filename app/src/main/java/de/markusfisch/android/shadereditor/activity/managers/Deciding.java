package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.graphics.Insets;
import androidx.core.util.Consumer;
import androidx.core.view.ViewCompat;

import com.google.android.material.button.MaterialButton;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Conflicts;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.ConflictWords;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.view.MenuFocus;
import de.markusfisch.android.shadereditor.view.SystemBarMetrics;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.DecidingBar;
import de.markusfisch.android.shadereditor.widget.Message;

/**
 * Deciding the conflicts of the file in the editor, in its text: the bands
 * in the code and the bar below it. What is decided is an edit like any
 * other, and what shows follows from the text and its caret, so there is
 * nothing to keep: undone, typed or read again, it goes on from there.
 */
public final class Deciding {
	/** Where the file is shown. */
	public interface Host {
		/** Open the file at path of the library and show its text. */
		void edit(@NonNull ProjectPath path);

		/** The code of the file in the editor, or null without one. */
		@Nullable
		CodeView code();

		/** Whether something lies over the code and what is at its foot. */
		boolean isCodeCovered();
	}

	// Where the words of conflicts are reckoned: one long line takes long.
	static Executor reckoner = Executors.newSingleThreadExecutor();

	private final Activity activity;
	private final Host host;
	// Gives the project of the library, or null.
	private final Consumer<Consumer<OpenProject>> library;
	final ConflictBands bands;
	private final Document.Listener listener = new Document.Listener() {
		@Override
		public void onUpdate() {
			show();
		}
	};
	// The file in the editor, or null; whether it is part of the picture.
	@Nullable
	private ProjectPath path;
	private boolean drawn;
	private CodeView code;
	private Document document;
	// Those of read, the text last looked at.
	private Conflicts conflicts = Conflicts.NONE;
	private Text read;
	// The merge it is in, or null.
	@Nullable
	private FileMerge merge;
	// The file to show the first conflict of, once it is there.
	@Nullable
	private ProjectPath coming;
	private boolean shows;
	// Whether something can be undone where no conflict is.
	private boolean undoes;
	// The files of wordsOf, once read, and what they say of each block.
	@Nullable
	private ConflictWords words;
	@Nullable
	private FileMerge.Texts wordsOf;
	// Those of the file shown, or null: what reckons for another stops.
	@Nullable
	private volatile FileMerge.Texts wanted;
	private final Map<ConflictWords.Sides, ConflictWords.Reckoned> known =
			new HashMap<>();
	private boolean reckons;
	// Of each conflict of read: its lines, and what is known of them.
	private final List<ConflictWords.Sides> sides = new ArrayList<>();
	private ConflictWords.Reckoned[] reckoned = {};
	// Whether the third button says Combine.
	private boolean combines;
	private DecidingBar bar;
	private List<Object> shown = Collections.emptyList();
	// The button that says what was decided, or null; what it said before,
	// and what the bar showed then.
	@Nullable
	private View saying;
	private CharSequence saidBefore;
	private List<Object> saidAt;

	public Deciding(@NonNull Activity activity, @NonNull Host host,
			@NonNull Consumer<Consumer<OpenProject>> library) {
		this.activity = activity;
		this.host = host;
		this.library = library;
		bands = new ConflictBands(activity, () -> shows &&
				code.getDocument() == document ? conflicts : Conflicts.NONE,
				this::words);
	}

	/**
	 * The editor shows the file at path of the library, or with null
	 * another one or none; drawn where it is part of the picture. Whether
	 * it is another one now, of which {@link #show} tells the merge.
	 */
	public boolean setShown(@Nullable ProjectPath path, boolean drawn) {
		CodeView code = path != null ? host.code() : null;
		Document document = code != null ? code.getDocument() : null;
		if (document == null) {
			path = null;
		}
		boolean same = Objects.equals(path, this.path) &&
				document == this.document && code == this.code;
		if (same && drawn == this.drawn && !Objects.equals(path, coming)) {
			return false;
		}
		this.drawn = drawn;
		if (same) {
			update();
			return false;
		}
		leave();
		merge = null;
		this.path = path;
		this.code = code;
		this.document = document;
		return true;
	}

	/** The file in the editor, or null. */
	@Nullable
	public ProjectPath path() {
		return path;
	}

	/** Whether it is the file at path, with its merge. */
	public boolean shows(@NonNull ProjectPath path) {
		return shows && path.equals(this.path);
	}

	/** The file in the editor is in merge as it is now, or in none. */
	public void show(@Nullable FileMerge merge) {
		this.merge = merge;
		update();
	}

	/** Open the file at path and show its first conflict. */
	public void edit(@NonNull ProjectPath path) {
		coming = path;
		host.edit(path);
	}

	/** text is the file's now, as one step: Undo has what was there. */
	public void put(@NonNull String text) {
		document.replace(0, document.text().length(),
				Text.ofLines(Arrays.asList(text.split("\n", -1))));
	}

	/** Show the first conflict of the file in the editor. */
	public void showFirst() {
		if (shows && conflicts.count() > 0) {
			goTo(conflicts.get(0));
		}
	}

	private void leave() {
		if (shows) {
			shows = false;
			wanted = null;
			document.removeListener(listener);
			// Another merge of the file may have come before this one goes.
			code.removeBands(bands);
			unsay();
		}
	}

	private void update() {
		if (merge != null && makeBar()) {
			FileMerge.Side yours = merge.yours();
			FileMerge.Side theirs = merge.theirs();
			bands.sides(drawn
					? new FileMerge.Side(yours.name() + " · " +
							activity.getString(R.string.merge_band_drawn),
							yours.icon(), yours.more(), yours.cut())
					: yours, theirs);
			name(R.id.merge_bar_yours, yours);
			name(R.id.merge_bar_theirs, theirs);
			FileMerge.Texts of = merge.texts();
			if (!of.equals(wordsOf)) {
				wordsOf = of;
				words = null;
				known.clear();
			}
			wanted = wordsOf;
			read = null;
			shown = Collections.emptyList();
			// The bands may move the caret, which is heard at once.
			if (!shows) {
				shows = true;
				document.addListener(listener);
			}
			code.setBands(bands);
			show();
			if (path.equals(coming)) {
				coming = null;
				showFirst();
			}
		} else {
			leave();
		}
		place();
	}

	private void name(int id, FileMerge.Side side) {
		MaterialButton button = view(id);
		// Set anew, it would put its icon at the edge until laid out again.
		if (!side.equals(button.getTag())) {
			button.setTag(side);
			button.setText(side.name());
			button.setIconResource(side.icon());
			button.setContentDescription(activity.getString(
					R.string.merge_keep, side.name()));
		}
	}

	// Directly under the code, above whatever else stands at its foot.
	private boolean makeBar() {
		ViewGroup main = activity.findViewById(R.id.main_layout);
		if (bar != null || main == null) {
			return bar != null;
		}
		bar = (DecidingBar) LayoutInflater.from(activity).inflate(
				R.layout.merge_bar, main, false);
		bar.setOnReleased(() -> {
			if (shows) {
				show();
			}
		});
		// It goes with the code when only the picture is looked at, and
		// while something lies over it. The window's observer outlives this
		// screen: only as long as the bar is in it.
		ViewTreeObserver.OnGlobalLayoutListener follow = this::place;
		bar.addOnAttachStateChangeListener(
				new View.OnAttachStateChangeListener() {
					@Override
					public void onViewAttachedToWindow(@NonNull View v) {
						v.getViewTreeObserver()
								.addOnGlobalLayoutListener(follow);
					}

					@Override
					public void onViewDetachedFromWindow(@NonNull View v) {
						v.getViewTreeObserver()
								.removeOnGlobalLayoutListener(follow);
					}
				});
		main.addView(bar, main.indexOfChild(main.findViewById(
				R.id.content_frame)) + 1);
		ViewCompat.setOnApplyWindowInsetsListener(bar, (v, insets) -> {
			Insets cutout = SystemBarMetrics.cutoutBesideBars(insets);
			v.setPadding(cutout.left, 0, cutout.right, 0);
			return insets;
		});
		ViewCompat.requestApplyInsets(bar);
		on(R.id.merge_bar_yours, () -> keep(Conflicts.Side.OURS));
		on(R.id.merge_bar_theirs, () -> keep(Conflicts.Side.THEIRS));
		on(R.id.merge_bar_both, () -> {
			if (combines) {
				combine();
			} else {
				keep(Conflicts.Side.BOTH);
			}
		});
		on(R.id.merge_bar_up, () -> step(-1));
		on(R.id.merge_bar_down, () -> step(1));
		on(R.id.merge_bar_next, this::next);
		on(R.id.merge_bar_undo, this::undo);
		on(R.id.merge_bar_more, this::showMenu);
		// What a button was made to say is heard once. That the focus left
		// comes only this way on all versions: newer ones skip
		// sendAccessibilityEvent.
		for (int id : new int[]{R.id.merge_bar_next, R.id.merge_bar_more,
				R.id.merge_bar_yours}) {
			bar.findViewById(id).setAccessibilityDelegate(
					new View.AccessibilityDelegate() {
						@Override
						public void sendAccessibilityEventUnchecked(
								@NonNull View host,
								@NonNull AccessibilityEvent event) {
							if (host == saying && event.getEventType() ==
									AccessibilityEvent
									.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED) {
								unsay();
							}
							super.sendAccessibilityEventUnchecked(host, event);
						}
					});
		}
		return true;
	}

	private void on(int button, Runnable action) {
		bar.findViewById(button).setOnClickListener(v -> {
			if (shows) {
				action.run();
			}
		});
	}

	private void place() {
		if (bar != null) {
			visible(R.id.merge_bar, shows && shownWithin(code) &&
					!host.isCodeCovered());
			// The tools over a keyboard have one of their own.
			// Not in a row that gave way, which has no height.
			View undo = activity.findViewById(R.id.tool_undo);
			visible(R.id.merge_bar_undo, undoes && (undo == null ||
					!shownWithin(undo) || undo.getHeight() == 0));
		}
	}

	// As isShown(), but main_layout and what holds it are not asked: full
	// screen hides those, the bar with them, and shows them again without a
	// layout to follow.
	private static boolean shownWithin(View view) {
		while (view.getId() != R.id.main_layout) {
			if (view.getVisibility() != View.VISIBLE) {
				return false;
			}
			if (!(view.getParent() instanceof View parent)) {
				break;
			}
			view = parent;
		}
		return true;
	}

	private int caretLine() {
		return document.text().lineOf(document.selection().head());
	}

	// What the text and its caret say.
	private void show() {
		Text text = document.text();
		if (text != read) {
			read = text;
			// What is settled is text, but for what Undo brings back.
			conflicts = merge.isSettled() ? ofMerge()
					: Conflicts.of(text, "", merge.own());
			code.bandsChanged();
			sides.clear();
			for (int i = 0; i < conflicts.count(); ++i) {
				sides.add(sides(text, conflicts.get(i)));
			}
			reckoned = new ConflictWords.Reckoned[sides.size()];
			reckon();
		}
		int at = conflicts.at(caretLine());
		int count = conflicts.count();
		int left = conflicts.left();
		undoes = at < 0 && document.canUndo();
		if (!bar.isHeld()) {
			combines = at > -1 && reckoned[at] != null &&
					reckoned[at].combined() != null;
		}
		List<Object> now = Arrays.asList(at, count, left, undoes, combines);
		if (now.equals(shown)) {
			return;
		}
		shown = now;
		// The third button's word may come later, and is not said.
		if (saidAt != null && !now.subList(0, 4).equals(
				saidAt.subList(0, 4))) {
			unsay();
		}
		this.<TextView>view(R.id.merge_bar_state).setText(at > -1
				? activity.getString(R.string.merge_conflict_of, at + 1, count)
				: count > 0
				? activity.getResources().getQuantityString(
						R.plurals.merge_more_conflicts, count, count)
				: left > -1
				? activity.getString(R.string.merge_mark_left, left + 1)
				: activity.getString(R.string.merge_no_conflicts) +
						merge.took());
		// With a width by weight it would keep that of the text before, by
		// which the bar decides whether one row is enough.
		view(R.id.merge_bar_state).requestLayout();
		TextView next = view(R.id.merge_bar_next);
		String leads = count > 0
				? activity.getString(R.string.merge_next_conflict)
				: left > -1
				? activity.getString(R.string.merge_go_there)
				: merge.onwards();
		if (saying == next && !leads.contentEquals(next.getText())) {
			unsay();
		}
		next.setText(leads);
		TextView third = view(R.id.merge_bar_both);
		String label = activity.getString(combines
				? R.string.merge_combine
				: R.string.merge_both);
		if (!label.contentEquals(third.getText())) {
			third.setText(label);
		}
		// "Keep: Combine" would say something else.
		third.setContentDescription(combines
				? label
				: activity.getString(R.string.merge_keep, label));
		place();
		visible(R.id.merge_bar_up, count > 0);
		visible(R.id.merge_bar_more, count > 0 || !merge.isAlone());
		visible(R.id.merge_bar_down, count > 0);
		// The button pressed may go: a screen reader and keys go on with the
		// one in its place.
		ViewGroup buttons = view(R.id.merge_bar_buttons);
		boolean heard = false;
		boolean focused = buttons.hasFocus();
		for (int i = 0; i < buttons.getChildCount(); ++i) {
			heard |= buttons.getChildAt(i).isAccessibilityFocused();
		}
		boolean changes = (at > -1) != (view(R.id.merge_bar_next)
				.getVisibility() == View.GONE);
		visible(R.id.merge_bar_yours, at > -1);
		visible(R.id.merge_bar_theirs, at > -1);
		visible(R.id.merge_bar_both, at > -1);
		visible(R.id.merge_bar_next, at < 0);
		View first = view(at > -1 ? R.id.merge_bar_yours : R.id.merge_bar_next);
		if (changes && focused) {
			first.requestFocus();
		}
		if (changes && heard) {
			hear(first);
		}
	}

	private static ConflictWords.Sides sides(Text text, Conflicts.Conflict c) {
		return new ConflictWords.Sides(
				Conflicts.side(text, c.start() + 1, c.base()),
				Conflicts.side(text, c.middle() + 1, c.end()),
				text.line(c.start()).substring(7).trim());
	}

	// What is known of the conflicts, and the rest asked for, off the main
	// thread; what comes back is shown, and asks for what was typed since.
	private void reckon() {
		List<ConflictWords.Sides> missing = new ArrayList<>();
		for (int i = 0; i < reckoned.length; ++i) {
			reckoned[i] = behindBom(i, known.get(sides.get(i)));
			if (reckoned[i] == null) {
				missing.add(sides.get(i));
			}
		}
		if (missing.isEmpty() || reckons) {
			return;
		}
		reckons = true;
		known.keySet().retainAll(new HashSet<>(sides));
		FileMerge.Texts of = wordsOf;
		ConflictWords files = words;
		reckoner.execute(() -> {
			ConflictWords found = files;
			Map<ConflictWords.Sides, ConflictWords.Reckoned> results =
					new HashMap<>();
			try {
				if (found == null) {
					found = of.read();
				}
				for (ConflictWords.Sides block : missing) {
					if (!of.equals(wanted)) {
						break;
					}
					results.put(block, found.reckon(block));
				}
			} catch (IOException | RuntimeException | OutOfMemoryError e) {
				// Then nothing is said of them, and Both stays.
				for (ConflictWords.Sides block : missing) {
					results.put(block, ConflictWords.Reckoned.NONE);
				}
			}
			ConflictWords read = found;
			activity.runOnUiThread(() -> reckoned(of, read, results));
		});
	}

	private void reckoned(FileMerge.Texts of, @Nullable ConflictWords files,
			Map<ConflictWords.Sides, ConflictWords.Reckoned> results) {
		reckons = false;
		if (of.equals(wordsOf)) {
			words = files;
			known.putAll(results);
		}
		if (shows) {
			reckon();
			show();
			code.invalidate();
		}
	}

	// A side is reckoned without the byte order mark that the text has before
	// its first line, where the file had one.
	@Nullable
	private ConflictWords.Reckoned behindBom(int at,
			@Nullable ConflictWords.Reckoned of) {
		if (of == null) {
			return null;
		}
		Conflicts.Conflict c = conflicts.get(at);
		return new ConflictWords.Reckoned(of.combined(),
				behindBom(c.start() + 1, of.ours()),
				behindBom(c.middle() + 1, of.theirs()));
	}

	private int[][] behindBom(int first, int[][] side) {
		if (side.length == 0 || side[0] == null ||
				!Conflicts.hasBom(document.text(), first)) {
			return side;
		}
		int[][] moved = side.clone();
		moved[0] = new int[side[0].length];
		for (int i = 0; i < moved[0].length; ++i) {
			moved[0][i] = side[0][i] + 1;
		}
		return moved;
	}

	// The words a side changed in line of the text shown, or null.
	@Nullable
	int[] words(int line) {
		if (!shows || code.getDocument() != document) {
			return null;
		}
		int at = conflicts.at(line);
		if (at < 0 || reckoned[at] == null) {
			return null;
		}
		Conflicts.Conflict c = conflicts.get(at);
		Conflicts.Role role = conflicts.role(line);
		int[][] side = role == Conflicts.Role.OURS ? reckoned[at].ours()
				: role == Conflicts.Role.THEIRS ? reckoned[at].theirs()
				: null;
		int i = line - 1 - (role == Conflicts.Role.OURS
				? c.start()
				: c.middle());
		return side != null && i < side.length ? side[i] : null;
	}

	private void combine() {
		int at = conflicts.at(caretLine());
		if (at < 0 || reckoned[at] == null || reckoned[at].combined() == null) {
			return;
		}
		code.hear(() -> conflicts.decide(document, at,
				reckoned[at].combined(), words != null && words.cut));
		kept(activity.getString(R.string.merge_combined), R.id.merge_bar_next);
	}

	// Those that this merge made.
	private Conflicts ofMerge() {
		return Conflicts.of(document.text(), merge.name(),
				merge.isSettled() ? merge.own() : null);
	}

	private <T extends View> T view(int id) {
		return bar.findViewById(id);
	}

	private void visible(int id, boolean visible) {
		int visibility = visible ? View.VISIBLE : View.GONE;
		if (view(id).getVisibility() != visibility) {
			view(id).setVisibility(visibility);
		}
	}

	private void keep(Conflicts.Side side) {
		int at = conflicts.at(caretLine());
		if (at > -1) {
			kept(keep(conflicts, at, at + 1, side), R.id.merge_bar_next);
		}
	}

	// Others belong to the text, as long as there are any of this merge.
	private void rest(Conflicts.Side side) {
		Conflicts own = ofMerge();
		Conflicts rest = own.count() > 0 ? own : conflicts;
		String said = keep(rest, 0, rest.count(), side);
		// Of a file that is alone the menu goes with the last conflict.
		int button = view(R.id.merge_bar_more).getVisibility() == View.VISIBLE
				? R.id.merge_bar_more
				: R.id.merge_bar_next;
		kept(said, button);
		// Once the menu is gone: by itself a screen reader may go to the
		// code then.
		MenuFocus.point(view(button));
	}

	// What was kept, in words.
	private String keep(Conflicts conflicts, int from, int to,
			Conflicts.Side side) {
		FileMerge.Side yours = merge.yours();
		FileMerge.Side theirs = merge.theirs();
		// The bar says it: the marks that go are not read out.
		code.hear(() -> conflicts.decide(document, from, to, side,
				(side == Conflicts.Side.OURS ? yours : theirs).cut()));
		return activity.getString(R.string.merge_kept, switch (side) {
			case OURS -> yours.name();
			case THEIRS -> theirs.name();
			case BOTH -> activity.getString(R.string.merge_both);
		});
	}

	// Once a decision is in the text. Said by the button the focus of a
	// screen reader comes to: what it says drops an announcement. In a
	// conflict that begins in the place of the one decided, the focus stays.
	private void kept(String said, int button) {
		// The code above it stays where it is, unless that is out of sight.
		code.bringCaretIntoView();
		unsay();
		AccessibilityManager manager = (AccessibilityManager) activity
				.getSystemService(Context.ACCESSIBILITY_SERVICE);
		CharSequence state = this.<TextView>view(R.id.merge_bar_state)
				.getText();
		if (!manager.isTouchExplorationEnabled() ||
				button == R.id.merge_bar_next &&
						view(button).getVisibility() != View.VISIBLE) {
			bar.announceForAccessibility(said + ". " + state);
			return;
		}
		saying = view(button);
		saidBefore = saying.getContentDescription();
		saidAt = shown;
		saying.setContentDescription(said + ". " + state + ". " +
				(saidBefore != null
						? saidBefore
						: ((TextView) saying).getText()));
	}

	// Its button goes as a conflict is back: the one in its place says what
	// came back, as one that is told beside that is cut short.
	private void undo() {
		boolean heard = view(R.id.merge_bar_undo).isAccessibilityFocused();
		String back = code.hear(document::undo);
		if (back == null) {
			return;
		}
		String said = activity.getString(R.string.a11y_undone, back);
		if (conflicts.at(caretLine()) < 0) {
			code.bringCaretIntoView();
			code.announceForAccessibility(said);
			return;
		}
		kept(said, R.id.merge_bar_yours);
		if (heard) {
			hear(view(R.id.merge_bar_yours));
		}
	}

	// Once it has its place.
	private static void hear(View button) {
		button.post(() -> button.performAccessibilityAction(
				AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null));
	}

	private void unsay() {
		if (saying != null) {
			saying.setContentDescription(saidBefore);
			saying = null;
		}
	}

	// To the conflict above or below the caret, round the ends.
	private void step(int by) {
		int count = conflicts.count();
		int line = caretLine();
		int next = conflicts.next(line);
		boolean inside = conflicts.at(line) > -1;
		int to = by < 0 || inside ? next + by : next;
		goTo(conflicts.get((to + count) % count));
	}

	private void goTo(Conflicts.Conflict c) {
		goTo(c.code(), c.start(), c.end());
	}

	// To line, with all from first to last where they fit.
	private void goTo(int line, int first, int last) {
		int at = document.text().lineStart(line);
		code.jumping();
		document.select(at, at);
		code.jumped(first, last);
	}

	private void next() {
		if (conflicts.count() > 0) {
			step(1);
		} else if (conflicts.left() > -1) {
			int line = conflicts.left();
			goTo(line, line, line);
		} else {
			save(FileMerge::goOn);
		}
	}

	private void save(Consumer<FileMerge> then) {
		ProjectPath of = path;
		library.accept(project -> {
			if (project == null) {
				return;
			}
			project.save(of, outcome -> {
				String problem = outcome instanceof OpenProject.Failed failed
						? failed.reason()
						: outcome instanceof OpenProject.Conflict changed
						? changed.reason()
						: null;
				if (problem != null) {
					Message.show(activity, activity.getString(
							R.string.file_not_saved, of.toString(), problem));
				} else if (merge != null && of.equals(path)) {
					then.accept(merge);
				}
			});
		});
	}

	private void showMenu() {
		PopupMenu popup = new PopupMenu(activity, view(R.id.merge_bar_more));
		fill(popup.getMenu());
		Runnable back = MenuFocus.opened(view(R.id.merge_bar_more));
		popup.setOnDismissListener(closed -> back.run());
		popup.show();
	}

	void fill(Menu menu) {
		if (conflicts.count() > 0) {
			add(menu, activity.getString(R.string.merge_rest,
							merge.yours().name()),
					() -> rest(Conflicts.Side.OURS));
			add(menu, activity.getString(R.string.merge_rest,
							merge.theirs().name()),
					() -> rest(Conflicts.Side.THEIRS));
		}
		if (merge.isAlone()) {
			return;
		}
		Conflicts own = ofMerge();
		if ((conflicts.count() > 0 || conflicts.left() > -1) &&
				own.count() == 0 && own.left() < 0) {
			add(menu, activity.getString(R.string.merge_marks_are_text),
					() -> save(FileMerge::settle));
		}
		add(menu, activity.getString(R.string.merge_bring_back),
				() -> merge.bringBack());
		add(menu, activity.getString(R.string.merge_all_files_more),
				() -> save(FileMerge::showFiles));
	}

	private void add(Menu menu, String title, Runnable action) {
		menu.add(title).setOnMenuItemClickListener(item -> {
			MenuFocus.keep();
			if (shows) {
				action.run();
			}
			return true;
		});
	}
}
