package de.markusfisch.android.shadereditor.git;

import android.app.Activity;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.graphics.Insets;
import androidx.core.util.Consumer;
import androidx.core.view.ViewCompat;

import org.eclipse.jgit.lib.Constants;

import java.io.File;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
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
import de.markusfisch.android.shadereditor.view.SystemBarMetrics;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.Message;

/**
 * Deciding the conflicts of the file in the editor, in its text: the bands
 * in the code and the bar below it. What is decided is an edit like any
 * other, and what shows follows from the text and its caret, so there is
 * nothing to keep: undone, typed or read again, it goes on from there.
 */
@RequiresApi(26)
final class Deciding {
	// A merge that is open; url is null where it came from nowhere.
	private record Found(String repository, @Nullable String url,
			Merge.Look look) {
	}

	// Where the words of conflicts are reckoned: one long line takes long.
	static Executor reckoner = Executors.newSingleThreadExecutor();

	private final DrawerGit git;
	private final Activity activity;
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
	// The merge open around it as last looked at, or null.
	@Nullable
	private String repository;
	@Nullable
	private Merge.Look look;
	// The file to show the first conflict of, once it is there.
	@Nullable
	private ProjectPath coming;
	private boolean shows;
	// Whether something can be undone where no conflict is.
	private boolean undoes;
	// The files of wordsOf, once read, and what they say of each block.
	@Nullable
	private ConflictWords words;
	private List<Object> wordsOf = List.of();
	// Those of the file shown, or null: what reckons for another stops.
	@Nullable
	private volatile List<Object> wanted;
	private final Map<ConflictWords.Sides, ConflictWords.Reckoned> known =
			new HashMap<>();
	private boolean reckons;
	// Of each conflict of read: its lines, and what is known of them.
	private final List<ConflictWords.Sides> sides = new ArrayList<>();
	private ConflictWords.Reckoned[] reckoned = {};
	// Whether the third button says Combine.
	private boolean combines;
	private DecidingBar bar;
	private List<Object> shown = List.of();

	Deciding(DrawerGit git) {
		this.git = git;
		activity = git.activity;
		bands = new ConflictBands(activity, () -> shows &&
				code.getDocument() == document ? conflicts : Conflicts.NONE,
				this::words);
	}

	/** As {@link DrawerGit#setShown}. */
	void setShown(@Nullable ProjectPath path, boolean drawn) {
		CodeView code = path != null ? git.host.code() : null;
		Document document = code != null ? code.getDocument() : null;
		if (document == null) {
			path = null;
		}
		boolean same = Objects.equals(path, this.path) &&
				document == this.document && code == this.code;
		if (same && drawn == this.drawn && !Objects.equals(path, coming)) {
			return;
		}
		this.drawn = drawn;
		if (!same) {
			leave();
			this.path = path;
			this.code = code;
			this.document = document;
			look(null);
		}
		update();
	}

	private void leave() {
		if (shows) {
			shows = false;
			wanted = null;
			document.removeListener(listener);
			code.setBands(null);
		}
	}

	/** Look for the merge around the file again; then gets it, or null. */
	void look(@Nullable Consumer<Merge.Look> then) {
		ProjectPath of = path;
		if (of == null) {
			return;
		}
		File library = git.library;
		git.projects.<Found>onLibrary(files -> find(library, of),
				problem -> null, found -> {
			if (DrawerGit.screen != git || !of.equals(path)) {
				return;
			}
			if (found != null && found.url() != null &&
					git.lines.address(found.repository()) == null) {
				RepoLines.put(found.repository(), found.url());
			}
			looked(found != null ? found.repository() : null,
					found != null ? found.look() : null);
			if (then != null) {
				then.accept(look);
			}
		});
	}

	@Nullable
	private static Found find(File library, ProjectPath path) {
		String repository = Repo.of(library, path.getFolder());
		if (repository == null) {
			return null;
		}
		File folder = new File(library, repository);
		File state = new File(folder, Constants.DOT_GIT);
		// What a process left half written is made whole by the sheet.
		if (!new File(state, Constants.MERGE_HEAD).exists() ||
				new File(state, "index.lock").exists()) {
			return null;
		}
		try {
			return new Found(repository, Repo.remote(folder),
					Merge.look(folder));
		} catch (Repo.Failure e) {
			// The sheet says why.
			return null;
		}
	}

	/** The merge open in repository is as look now, or over with null. */
	void looked(@Nullable String repository, @Nullable Merge.Look look) {
		if (look != null && (path == null ||
				!path.toString().startsWith(repository + "/"))) {
			// Not the one around the file.
			return;
		}
		this.repository = repository;
		this.look = look;
		update();
	}

	// The file as the merge lists it, where its text has conflicts or had.
	@Nullable
	private Merge.Conflict listed() {
		if (path == null || look == null) {
			return null;
		}
		for (Merge.Conflict conflict : look.conflicts()) {
			if (conflict.text() && Normalizer.normalize(repository + "/" +
					conflict.path(), Normalizer.Form.NFC)
					.equals(path.toString())) {
				return conflict;
			}
		}
		return null;
	}

	// What the side that is merged is called.
	private String theirs() {
		return look != null && look.branch() != null
				? look.branch()
				: git.lines.forge(repository);
	}

	private void update() {
		boolean show = listed() != null && makeBar();
		if (show) {
			String phone = MergeSheet.mine(activity, look);
			bands.branches(look != null && look.branch() != null);
			bands.name(new ConflictBands.Name(drawn
							? phone + " · " + activity.getString(
									R.string.git_band_drawn)
							: phone, look.phone().title()),
					new ConflictBands.Name(theirs(),
							look.there().title()));
			if (!shows) {
				shows = true;
				document.addListener(listener);
			}
			code.setBands(bands);
			Merge.Conflict file = listed();
			List<Object> of = Arrays.asList(path, file.base(),
					file.phone() != null ? file.phone().id() : null,
					file.there() != null ? file.there().id() : null);
			if (!of.equals(wordsOf)) {
				wordsOf = of;
				words = null;
				known.clear();
			}
			wanted = wordsOf;
			read = null;
			shown = List.of();
			show();
			if (path.equals(coming)) {
				coming = null;
				if (conflicts.count() > 0) {
					goTo(conflicts.get(0).code());
				}
			}
		} else {
			leave();
		}
		place();
	}

	// Directly under the code, above whatever else stands at its foot.
	private boolean makeBar() {
		ViewGroup main = activity.findViewById(R.id.main_layout);
		if (bar != null || main == null) {
			return bar != null;
		}
		bar = (DecidingBar) LayoutInflater.from(activity).inflate(
				R.layout.git_deciding_bar, main, false);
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
		on(R.id.git_bar_phone, () -> keep(Conflicts.Side.OURS));
		on(R.id.git_bar_there, () -> keep(Conflicts.Side.THEIRS));
		on(R.id.git_bar_both, () -> {
			if (combines) {
				combine();
			} else {
				keep(Conflicts.Side.BOTH);
			}
		});
		on(R.id.git_bar_up, () -> step(-1));
		on(R.id.git_bar_down, () -> step(1));
		on(R.id.git_bar_next, this::next);
		on(R.id.git_bar_undo, () -> {
			code.tell(R.string.a11y_undone, document::undo);
			code.bringCaretIntoView();
		});
		on(R.id.git_bar_more, this::showMenu);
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
			visible(R.id.git_bar, shows && code.isShown() &&
					!git.host.isCodeCovered());
			// The tools over a keyboard have one of their own.
			View undo = activity.findViewById(R.id.tool_undo);
			visible(R.id.git_bar_undo, undoes &&
					(undo == null || !undo.isShown()));
		}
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
			conflicts = listed().settled() ? ofMerge() : Conflicts.of(text);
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
		List<Object> now = List.of(at, count, left, undoes, combines);
		if (now.equals(shown)) {
			return;
		}
		shown = now;
		this.<TextView>view(R.id.git_bar_state).setText(at > -1
				? activity.getString(R.string.git_conflict_of, at + 1, count)
				: count > 0
				? activity.getResources().getQuantityString(
						R.plurals.git_more_conflicts, count, count)
				: left > -1
				? activity.getString(R.string.git_mark_left, left + 1)
				: activity.getString(R.string.git_no_conflicts));
		// With a width by weight it would keep that of the text before, by
		// which the bar decides whether one row is enough.
		view(R.id.git_bar_state).requestLayout();
		this.<TextView>view(R.id.git_bar_next).setText(count > 0
				? R.string.git_next_conflict
				: left > -1
				? R.string.git_go_there
				: another()
				? R.string.git_save_next
				: R.string.git_save_commit);
		String there = theirs();
		// Set anew, it would put its icon at the edge until laid out again.
		TextView theirs = view(R.id.git_bar_there);
		if (!there.contentEquals(theirs.getText())) {
			theirs.setText(there);
		}
		says(R.id.git_bar_phone, MergeSheet.mine(activity, look));
		says(R.id.git_bar_there, there);
		TextView third = view(R.id.git_bar_both);
		String label = activity.getString(combines
				? R.string.git_combine
				: R.string.git_both);
		if (!label.contentEquals(third.getText())) {
			third.setText(label);
		}
		// "Keep: Combine" would say something else.
		third.setContentDescription(combines
				? label
				: activity.getString(R.string.git_keep, label));
		place();
		visible(R.id.git_bar_up, count > 0);
		visible(R.id.git_bar_down, count > 0);
		// The button pressed may go: a screen reader and keys go on with the
		// one in its place.
		ViewGroup buttons = view(R.id.git_bar_buttons);
		boolean heard = false;
		boolean focused = buttons.hasFocus();
		for (int i = 0; i < buttons.getChildCount(); ++i) {
			heard |= buttons.getChildAt(i).isAccessibilityFocused();
		}
		boolean changes = (at > -1) != (view(R.id.git_bar_next)
				.getVisibility() == View.GONE);
		visible(R.id.git_bar_phone, at > -1);
		visible(R.id.git_bar_there, at > -1);
		visible(R.id.git_bar_both, at > -1);
		visible(R.id.git_bar_next, at < 0);
		View first = view(at > -1 ? R.id.git_bar_phone : R.id.git_bar_next);
		if (changes && focused) {
			first.requestFocus();
		}
		if (changes && heard) {
			// Once it has its place.
			first.post(() -> first.performAccessibilityAction(
					AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null));
		}
	}

	private static ConflictWords.Sides sides(Text text, Conflicts.Conflict c) {
		return new ConflictWords.Sides(
				Conflicts.side(text, c.start() + 1, c.base()),
				Conflicts.side(text, c.middle() + 1, c.end()));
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
		List<Object> of = wordsOf;
		ConflictWords files = words;
		Merge.Conflict file = listed();
		File folder = new File(git.library, repository);
		reckoner.execute(() -> {
			ConflictWords found = files;
			Map<ConflictWords.Sides, ConflictWords.Reckoned> results =
					new HashMap<>();
			try {
				if (found == null) {
					found = Merge.words(folder, file);
				}
				for (ConflictWords.Sides block : missing) {
					if (!of.equals(wanted)) {
						break;
					}
					results.put(block, found.reckon(block));
				}
			} catch (Repo.Failure | RuntimeException | OutOfMemoryError e) {
				// Then nothing is said of them, and Both stays.
				for (ConflictWords.Sides block : missing) {
					results.put(block, ConflictWords.Reckoned.NONE);
				}
			}
			ConflictWords read = found;
			activity.runOnUiThread(() -> reckoned(of, read, results));
		});
	}

	private void reckoned(List<Object> of, @Nullable ConflictWords files,
			Map<ConflictWords.Sides, ConflictWords.Reckoned> results) {
		reckons = false;
		if (DrawerGit.screen != git) {
			return;
		}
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
				!document.text().line(first).startsWith("\uFEFF")) {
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
		conflicts.decide(document, at, reckoned[at].combined(),
				words != null && words.cut);
		kept(activity.getString(R.string.git_combined));
	}

	// Those that this merge made. One begun by Git on a PC may name a branch:
	// then nothing tells them from others.
	private Conflicts ofMerge() {
		return Conflicts.of(document.text(), look.there().id());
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

	private void says(int id, String side) {
		view(id).setContentDescription(activity.getString(R.string.git_keep,
				side));
	}

	private boolean another() {
		Merge.Conflict here = listed();
		for (Merge.Conflict conflict : look.conflicts()) {
			if (conflict != here && conflict.inEditor()) {
				return true;
			}
		}
		return false;
	}

	private void keep(Conflicts.Side side) {
		int at = conflicts.at(caretLine());
		if (at > -1) {
			keep(conflicts, at, at + 1, side);
		}
	}

	// Others belong to the text, as long as there are any of this merge.
	private void rest(Conflicts.Side side) {
		Conflicts own = ofMerge();
		Conflicts rest = own.count() > 0 ? own : conflicts;
		keep(rest, 0, rest.count(), side);
	}

	private void keep(Conflicts conflicts, int from, int to,
			Conflicts.Side side) {
		Merge.Conflict file = listed();
		Merge.Side last = side == Conflicts.Side.OURS
				? file.phone()
				: file.there();
		conflicts.decide(document, from, to, side,
				last != null && last.cut());
		kept(activity.getString(R.string.git_kept, switch (side) {
			case OURS -> MergeSheet.mine(activity, look);
			case THEIRS -> theirs();
			case BOTH -> activity.getString(R.string.git_both);
		}));
	}

	// Once a decision is in the text.
	private void kept(String said) {
		// The code above it stays where it is, unless that is out of sight.
		code.bringCaretIntoView();
		bar.announceForAccessibility(said + ". " +
				this.<TextView>view(R.id.git_bar_state).getText());
	}

	// To the conflict above or below the caret, round the ends.
	private void step(int by) {
		int count = conflicts.count();
		int line = caretLine();
		int next = conflicts.next(line);
		boolean inside = conflicts.at(line) > -1;
		int to = by < 0 || inside ? next + by : next;
		goTo(conflicts.get(Math.floorMod(to, count)).code());
	}

	private void goTo(int line) {
		int at = document.text().lineStart(line);
		code.jumping();
		document.select(at, at);
		code.jumped();
	}

	private void next() {
		if (conflicts.count() > 0) {
			step(1);
		} else if (conflicts.left() > -1) {
			goTo(conflicts.left());
		} else {
			save(look -> {
				Merge.Conflict next = look.next();
				if (next != null) {
					edit(repository, next.path());
				} else {
					git.merge.start(repository);
				}
			});
		}
	}

	/** Show the first conflict of the file at path of repository. */
	void edit(String repository, String path) {
		coming = ProjectPath.parse(repository + "/" + path).value();
		git.host.edit(coming);
	}

	// Then gets the merge as it is with the text saved.
	private void save(Consumer<Merge.Look> then) {
		ProjectPath of = path;
		git.withLibrary(project -> {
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
					return;
				}
				look(look -> {
					if (look != null) {
						then.accept(look);
					}
				});
			});
		});
	}

	private void showMenu() {
		PopupMenu popup = new PopupMenu(activity, view(R.id.git_bar_more));
		fill(popup.getMenu());
		popup.show();
	}

	void fill(Menu menu) {
		if (conflicts.count() > 0) {
			add(menu, activity.getString(R.string.git_rest,
							MergeSheet.mine(activity, look)),
					() -> rest(Conflicts.Side.OURS));
			add(menu, activity.getString(R.string.git_rest,
							theirs()),
					() -> rest(Conflicts.Side.THEIRS));
		}
		Conflicts own = ofMerge();
		if ((conflicts.count() > 0 || conflicts.left() > -1) &&
				own.count() == 0 && own.left() < 0) {
			add(menu, activity.getString(R.string.git_marks_are_text),
					() -> save(look -> settle()));
		}
		add(menu, activity.getString(R.string.git_bring_back),
				this::bringBack);
		add(menu, activity.getString(R.string.git_all_files_more),
				() -> save(look -> git.merge.start(repository)));
	}

	private static void add(Menu menu, String title, Runnable action) {
		menu.add(title).setOnMenuItemClickListener(item -> {
			action.run();
			return true;
		});
	}

	// What is left belongs to the text: Git takes the file as it is saved.
	private void settle() {
		Merge.Conflict file = listed();
		if (file != null) {
			change(folder -> {
				Merge.keep(folder, file);
				return null;
			});
		}
	}

	// The whole text as the merge wrote it, as one step: Undo has the rest.
	private void bringBack() {
		String file = listed().path();
		change(folder -> Merge.reopen(folder, file));
	}

	private interface Work {
		String run(File folder) throws Repo.Failure;
	}

	// Change what Git has of the file shown; a text it gives is the file's.
	private void change(Work work) {
		Document of = document;
		File folder = new File(git.library, repository);
		git.projects.<Object>onLibrary(files -> {
			try {
				return work.run(folder);
			} catch (Repo.Failure e) {
				return e;
			}
		}, CommitSheet::failure, result -> {
			if (DrawerGit.screen != git || !shows || of != document) {
				return;
			} else if (result instanceof Repo.Failure failure) {
				Message.show(activity, MergeSheet.reason(activity, failure));
				return;
			} else if (result instanceof String laid) {
				of.replace(0, of.text().length(),
						Text.ofLines(Arrays.asList(laid.split("\n", -1))));
			}
			// The same text is built otherwise now.
			git.lookAgain(git.host::buildAgain);
			look(look -> {
				if (result != null && shows && conflicts.count() > 0) {
					goTo(conflicts.get(0).code());
				}
			});
		});
	}
}
