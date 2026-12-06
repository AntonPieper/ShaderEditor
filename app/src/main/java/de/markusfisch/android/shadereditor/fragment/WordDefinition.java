package de.markusfisch.android.shadereditor.fragment;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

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
final class WordDefinition {
	enum Step {
		JUMP, LIST, USES, LOOK_UP, TELL
	}

	private final View view;
	private final WordUses.Host host;
	private final WordDocs docs;
	// The list shown last, which the screen closes as it goes.
	@Nullable
	private UsesSheet sheet;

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
		// What a driver or the language may see differently.
		String doubt = definition == null ? null : definition.guess()
				? context.getString(R.string.definition_guess, word)
				: definition.orLanguage()
				? context.getString(R.string.definition_or_language, word)
				: null;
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
			case LIST -> list(word, file, definition.places(), doubt);
			// A guess is in the sentence: one sentence fits a message.
			case TELL -> tell(definition != null &&
					definition.why() == OneText.Why.UNREAD
					? context.getString(R.string.definition_unread, word,
							definition.unread().toString())
					: context.getString(why(definition), word));
			case JUMP -> {
				BuiltTrees.Place place = definition.places().get(0);
				String to = Objects.toString(place.file(), WordUses.ONE);
				host.jump(to.equals(file) ? null : to, place.line() + 1,
						place.start(), null);
				// On its own declaration, so the move is not silent.
				if (doubt != null || step == Step.USES) {
					tell(doubt != null ? doubt
							: context.getString(R.string.definition_here, word));
				}
			}
		}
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

	// Lists the places in the rows of Uses, each file's under its name,
	// but for a text without a folder; a tap goes there.
	private void list(@NonNull String word, @NonNull String file,
			@NonNull List<BuiltTrees.Place> places, @Nullable String doubt) {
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
		WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(view);
		boolean keyboard = insets != null &&
				insets.isVisible(WindowInsetsCompat.Type.ime());
		Context context = view.getContext();
		sheet = new UsesSheet(context,
				ShaderEditorApp.preferences.getFont(), place -> host.jump(
				place.file().equals(file) ? null : place.file(),
				place.line() + 1, place.column(), null));
		sheet.setOnDismiss(() -> view.post(() -> host.refocus(keyboard)));
		sheet.show(new UsesSheet.Content(word, file, groups, 0, false, false,
				null, Set.of(), null));
		String count = context.getResources().getQuantityString(
				R.plurals.definitions, places.size(), places.size());
		sheet.setCount(doubt == null ? count : count + ". " + doubt);
	}

	void close() {
		if (sheet != null) {
			sheet.close();
		}
	}

	// Says message as the app's other messages, above the extra keys.
	private void tell(@NonNull String message) {
		Context context = view.getContext();
		while (!(context instanceof Activity) &&
				context instanceof ContextWrapper wrapper) {
			context = wrapper.getBaseContext();
		}
		if (context instanceof Activity activity) {
			Message.show(activity, message);
		}
	}
}
