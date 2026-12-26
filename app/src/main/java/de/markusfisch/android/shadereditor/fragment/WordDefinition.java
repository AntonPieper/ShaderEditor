package de.markusfisch.android.shadereditor.fragment;

import android.content.Context;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.util.Consumer;

import com.google.android.material.snackbar.Snackbar;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.editor.Analysis;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.editor.WordPlaces;
import de.markusfisch.android.shadereditor.project.BuiltTrees;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.tree.OneText;
import de.markusfisch.android.shadereditor.tree.ShaderTree;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.LookSheet;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.UsesSheet;

/**
 * Go to definition, as the syntax trees of what runs say it
 * ({@link BuiltTrees}): they read the text as the compiler does, with its
 * macros, its conditionals and the files it includes. Where the trees have
 * no answer, there is none. Several places, as for a name in a macro's
 * text, are listed in the rows of Uses, none chosen.
 *
 * The trees are read off the main thread; the answer to a text that
 * changed meanwhile never comes. A text without a folder is its own
 * program: its analysis' tree answers, on the thread that owns it.
 */
public final class WordDefinition {
	enum Step {
		JUMP, LIST, USES, LOOK_UP, TELL
	}

	// A list of several places for word, asked in asking, of file.
	private record Several(@NonNull String word, @NonNull String file,
			@NonNull List<BuiltTrees.Place> places, @Nullable String doubt,
			boolean keyboard, @NonNull Document asking)
			implements LookSheet.Origin {
		@Override
		public int name() {
			return R.string.definition;
		}
	}

	private final View view;
	private final WordUses.Host host;
	private final WordDocs docs;
	// The list shown last, which the screen closes as it goes.
	@Nullable
	private UsesSheet sheet;
	@Nullable
	private Several several;

	WordDefinition(@NonNull View view, @NonNull WordUses.Host host,
			@NonNull WordDocs docs) {
		this.view = view;
		this.host = host;
		this.docs = docs;
	}

	void go(@NonNull String word, int offset) {
		FileLinks links = host.links();
		Document document = host.document();
		Text text = document.text();
		Document.Selection selection = document.selection();
		int line = text.lineOf(offset);
		int column = offset - text.lineStart(line);
		String file = links != null ? links.file().toString() : WordUses.ONE;
		FileTexts.Callback<BuiltTrees.Definition> done = definition -> {
			// Not for a file that is no longer the one shown, nor once
			// its text or the caret moved on, also within one edit of
			// a keyboard, which counts no change of text until it ends.
			if (view.isAttachedToWindow() && host.document() == document &&
					document.text() == text &&
					document.selection().equals(selection)) {
				show(word, file, line, column, definition);
			}
		};
		if (links != null) {
			links.definition(line, column, done);
			return;
		}
		// Not view.post: before API 24 a detached view's queue is the
		// worker's, where it never runs and holds the activity.
		Executor main = ContextCompat.getMainExecutor(view.getContext());
		host.whenAnalysed(analysis -> {
			if (document.text() == text) {
				host.onAnalysisThread(() -> {
					BuiltTrees.Definition answer = one(analysis, text, offset);
					main.execute(() -> done.done(answer));
				});
			}
		});
	}

	// What the name at offset of text means, as analysis, of text, says:
	// null where it has no tree. On the thread that owns that tree.
	@Nullable
	static BuiltTrees.Definition one(@NonNull Analysis analysis,
			@NonNull Text text, int offset) {
		ShaderTree tree = GlslSyntax.tree(analysis.reading());
		return tree == null ? null
				: WordUses.told(text, OneText.definition(tree, offset));
	}

	// line and column from 0; a null definition stands for a build that
	// cannot be put together.
	@NonNull
	static Step step(@Nullable BuiltTrees.Definition definition,
			@NonNull String file, int line, int column, boolean appUniform) {
		if (definition == null) {
			return Step.TELL;
		}
		List<BuiltTrees.Place> places = definition.places();
		if (places.isEmpty()) {
			// The language's own, or one of the app's uniforms the
			// file lacks: its sheet has Add uniform.
			return definition.why() == OneText.Why.LANGUAGE ||
					(definition.why() == OneText.Why.NOT_DECLARED &&
							appUniform) ? Step.LOOK_UP : Step.TELL;
		} else if (places.size() > 1) {
			return Step.LIST;
		}
		BuiltTrees.Place place = places.get(0);
		return Objects.toString(place.file(), WordUses.ONE).equals(file) &&
				place.line() == line &&
				column >= place.start() && column <= place.end()
				? Step.USES : Step.JUMP;
	}

	private void show(@NonNull String word, @NonNull String file, int line,
			int column, @Nullable BuiltTrees.Definition definition) {
		Context context = view.getContext();
		String doubt = doubt(context, word, definition);
		Step step = step(definition, file, line, column,
				WordDocs.uniform(word) != null);
		switch (step) {
			// What the trees say, not what the docs would find in
			// the text, which knows no #if.
			case LOOK_UP -> docs.explain(word,
					definition.why() == OneText.Why.LANGUAGE,
					() -> tell(context.getString(R.string.definition_builtin,
							word)));
			case USES -> docs.uses(word, false);
			case LIST -> list(new Several(word, file, definition.places(),
					doubt, SoftKeyboard.isOpen(view), host.document()));
			case TELL -> tell(none(context, word, definition));
			case JUMP -> {
				BuiltTrees.Place place = definition.places().get(0);
				String to = Objects.toString(place.file(), WordUses.ONE);
				if (!to.equals(file)) {
					host.look(to, place.line() + 1, place.start(), doubt,
							null);
					return;
				}
				host.jump(null, place.line() + 1, place.start(), null);
				if (doubt != null) {
					tell(doubt);
				}
			}
		}
	}

	// What a driver or the language may see differently.
	@Nullable
	private static String doubt(@NonNull Context context,
			@NonNull String word,
			@Nullable BuiltTrees.Definition definition) {
		return definition == null ? null : definition.guess()
				? context.getString(R.string.definition_guess, word)
				: definition.orLanguage()
				? context.getString(R.string.definition_or_language, word)
				: null;
	}

	// A guess is in the sentence: one sentence fits a message.
	@NonNull
	private static String none(@NonNull Context context, @NonNull String word,
			@Nullable BuiltTrees.Definition definition) {
		return definition != null && definition.why() == OneText.Why.UNREAD
				? context.getString(R.string.definition_unread, word,
				definition.unread().toString())
				: context.getString(why(definition), word);
	}

	/**
	 * Go to definition from a file shown over the one in the editor, whose
	 * path is file: to gets the one place, or the one chosen in the list of
	 * several, which is returned while it shows. say gets what there is to
	 * say; view is the one shown.
	 */
	@Nullable
	public static UsesSheet follow(@NonNull View view, @NonNull String word,
			@NonNull String file,
			@Nullable BuiltTrees.Definition definition,
			@NonNull Consumer<String> say,
			@NonNull Consumer<WordPlaces.Place> to) {
		Context context = view.getContext();
		if (definition == null || definition.places().isEmpty()) {
			// The language's own is declared nowhere.
			say.accept(definition != null &&
					definition.why() == OneText.Why.LANGUAGE
					? context.getString(R.string.definition_builtin, word)
					: none(context, word, definition));
			return null;
		}
		List<BuiltTrees.Place> places = definition.places();
		String doubt = doubt(context, word, definition);
		if (places.size() > 1) {
			return list(context, word, file, places, doubt, to);
		}
		BuiltTrees.Place place = places.get(0);
		to.accept(new WordPlaces.Place(Objects.toString(place.file(), file),
				0, place.line(), place.start(), place.code(), false));
		if (doubt != null) {
			say.accept(doubt);
		}
		return null;
	}

	// Why a name has no place to go to.
	private static int why(@Nullable BuiltTrees.Definition definition) {
		if (definition == null) {
			return R.string.definition_unbuilt;
		}
		boolean guess = definition.guess();
		return switch (definition.why()) {
			case NOT_COMPILED -> guess ? R.string.definition_not_compiled_guess
					: R.string.definition_not_compiled;
			case BROKEN -> R.string.definition_broken;
			case UNKNOWN_TYPE -> R.string.definition_unknown_type;
			default -> guess ? R.string.definition_none_guess
					: R.string.definition_none;
		};
	}

	// A row of another file is shown over this one, the list behind its
	// arrow.
	private void list(@NonNull Several of) {
		several = of;
		sheet = list(view.getContext(), of.word(), of.file(), of.places(),
				of.doubt(), place -> {
			if (place.file().equals(of.file())) {
				host.jump(null, place.line() + 1, place.column(), null);
			} else {
				host.look(place.file(), place.line() + 1, place.column(), null,
						of);
			}
		});
		sheet.setOnDismiss(() -> view.post(() ->
				host.refocus(of.keyboard())));
	}

	// For again after a rotation; null when none is shown.
	@Nullable
	LookSheet.Origin kept() {
		return sheet != null && sheet.isShowing() ? several : null;
	}

	void again(@NonNull LookSheet.Origin from) {
		if (from instanceof Several of) {
			list(of);
		}
	}

	// Lists the places in the rows of Uses, each file's under its name,
	// but for a text without a folder; a tap goes there.
	@NonNull
	private static UsesSheet list(@NonNull Context context,
			@NonNull String word, @NonNull String file,
			@NonNull List<BuiltTrees.Place> places, @Nullable String doubt,
			@NonNull Consumer<WordPlaces.Place> to) {
		List<WordPlaces.Group> groups = new ArrayList<>();
		for (BuiltTrees.Place place : places) {
			String in = Objects.toString(place.file(), WordUses.ONE);
			if (groups.isEmpty() || !groups.get(groups.size() - 1).places()
					.get(0).file().equals(in)) {
				groups.add(new WordPlaces.Group(WordPlaces.Group.Kind.FILE,
						in, new ArrayList<>()));
			}
			groups.get(groups.size() - 1).places().add(new WordPlaces.Place(
					in, 0, place.line(), place.start(), place.code(), false));
		}
		UsesSheet sheet = new UsesSheet(context,
				ShaderEditorApp.preferences.getFont(), to::accept);
		sheet.show(new UsesSheet.Content(word, file, groups, List.of(), false,
				false, null, Set.of(), null));
		String count = context.getResources().getQuantityString(
				R.plurals.definitions, places.size(), places.size());
		sheet.setCount(doubt == null ? count : count + ". " + doubt);
		return sheet;
	}

	void close() {
		if (sheet != null) {
			sheet.close();
		}
	}

	// Says message as the app's other messages, above the extra keys.
	private void tell(@NonNull String message) {
		Message.make(view, message, Snackbar.LENGTH_LONG).show();
	}
}
