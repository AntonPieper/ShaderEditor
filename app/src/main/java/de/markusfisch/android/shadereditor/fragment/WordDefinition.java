package de.markusfisch.android.shadereditor.fragment;

import android.content.Context;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.snackbar.Snackbar;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.editor.WordPlaces;
import de.markusfisch.android.shadereditor.project.BuiltTrees;
import de.markusfisch.android.shadereditor.widget.UsesSheet;

/**
 * Go to definition: where the name the caret rests in is declared, as
 * the syntax trees of what runs say it ({@link BuiltTrees}), which read
 * the text as the compiler does: with its macros, its conditionals and
 * the files it includes. Nothing else is asked: where the trees have no
 * answer, there is none.
 *
 * One place: the caret goes to its line, and where it was goes on the
 * way back. Several, as for a name in a macro's text that means one
 * thing here and another there, or a call that several forms of a
 * function fit: a sheet lists them in the rows of Uses, none chosen.
 * None: it says why. A name of the language is looked up, and on its
 * own declaration a name's uses are listed.
 *
 * The trees are read off the main thread, from the texts as they are
 * when asked; the answer to a text that changed meanwhile never comes.
 */
final class WordDefinition {
	/** What to do with what a name means. */
	enum Step {
		JUMP, LIST, USES, LOOK_UP, TELL
	}

	private final View view;
	private final WordUses.Host host;
	private final WordDocs docs;

	WordDefinition(@NonNull View view, @NonNull WordUses.Host host,
			@NonNull WordDocs docs) {
		this.view = view;
		this.host = host;
		this.docs = docs;
	}

	/** Go where word, the name written at offset, is declared. */
	void go(@NonNull String word, int offset) {
		FileLinks links = host.links();
		if (links == null) {
			return;
		}
		Document document = host.document();
		Text text = document.text();
		Document.Selection selection = document.selection();
		int line = text.lineOf(offset);
		int column = offset - text.lineStart(line);
		String file = links.file().toString();
		links.definition(line, column, definition -> {
			// Not for a file that is no longer the one shown, nor once
			// its text or the caret moved on, also within one edit of
			// a keyboard, which counts no change of text until it ends.
			if (view.isAttachedToWindow() && host.document() == document &&
					document.text() == text &&
					document.selection().equals(selection)) {
				show(word, file, line, column, definition);
			}
		});
	}

	/**
	 * What follows from definition for the name at column of line, from
	 * 0, of file; null stands for a build that cannot be put together.
	 */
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
			return definition.why() == BuiltTrees.Why.LANGUAGE ||
					(definition.why() == BuiltTrees.Why.NOT_DECLARED &&
							appUniform) ? Step.LOOK_UP : Step.TELL;
		} else if (places.size() > 1) {
			return Step.LIST;
		}
		BuiltTrees.Place place = places.get(0);
		return place.file().toString().equals(file) && place.line() == line &&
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
		switch (step(definition, file, line, column,
				WordDocs.uniform(word) != null)) {
			// What the trees say, not what the docs would find in
			// the text, which knows no #if.
			case LOOK_UP -> {
				if (!docs.explain(word,
						definition.why() == BuiltTrees.Why.LANGUAGE)) {
					tell(context.getString(R.string.definition_builtin, word));
				}
			}
			case USES -> docs.uses(word, false);
			case LIST -> list(word, file, definition.places(), doubt);
			case TELL -> {
				String why = context.getString(why(definition), word);
				tell(doubt == null ? why : why + ". " + doubt);
			}
			case JUMP -> {
				BuiltTrees.Place place = definition.places().get(0);
				String to = place.file().toString();
				host.jump(to.equals(file) ? null : to, place.line() + 1, null);
				if (doubt != null) {
					tell(doubt);
				}
			}
		}
	}

	// Why a name has no place to go to.
	private static int why(@Nullable BuiltTrees.Definition definition) {
		if (definition == null) {
			return R.string.definition_unbuilt;
		}
		return switch (definition.why()) {
			case NOT_COMPILED -> R.string.definition_not_compiled;
			case BROKEN -> R.string.definition_broken;
			case UNKNOWN_TYPE -> R.string.definition_unknown_type;
			default -> R.string.definition_none;
		};
	}

	// Lists the places in the rows of Uses, each file's under its name;
	// a tap goes there.
	private void list(@NonNull String word, @NonNull String file,
			@NonNull List<BuiltTrees.Place> places, @Nullable String doubt) {
		List<WordPlaces.Group> groups = new ArrayList<>();
		for (BuiltTrees.Place place : places) {
			String in = place.file().toString();
			if (groups.isEmpty() ||
					!groups.get(groups.size() - 1).name().equals(in)) {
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
		UsesSheet sheet = new UsesSheet(context,
				ShaderEditorApp.preferences.getFont(), place -> host.jump(
				place.file().equals(file) ? null : place.file(),
				place.line() + 1, null));
		sheet.setOnDismiss(() -> view.post(() -> host.refocus(keyboard)));
		sheet.show(new UsesSheet.Content(word, file, groups, 0, false, false));
		String count = context.getResources().getQuantityString(
				R.plurals.definitions, places.size(), places.size());
		sheet.setCount(doubt == null ? count : count + ". " + doubt);
	}

	private void tell(@NonNull String message) {
		Snackbar.make(view, message, Snackbar.LENGTH_LONG).show();
	}
}
