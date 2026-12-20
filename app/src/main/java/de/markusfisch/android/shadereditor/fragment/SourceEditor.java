package de.markusfisch.android.shadereditor.fragment;

import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.BuiltTrees;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.syntax.Syntax;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.NameView;
import de.markusfisch.android.shadereditor.widget.SignatureView;

/**
 * What EditorFragment needs of the view that edits the shader's source.
 */
interface SourceEditor {
	interface Listener {
		/** Called after every edit and after a new text. */
		void onTextModified();

		/**
		 * Called with the text the update delay after the last edit,
		 * and at once after a new text.
		 */
		void onEditPaused(@NonNull CharSequence text);

		/**
		 * Called with the words to offer at the caret and how many
		 * characters of the word before the caret each repeats.
		 */
		void onCompletions(@NonNull List<String> words, int position);

		/**
		 * Called once when the text has become a shader from ShaderToy
		 * as JSON, in a file whose text is converted from ShaderToy's
		 * form: no file can hold its passes, so it is not converted
		 * in place.
		 */
		void onShaderToyShader(@NonNull String json);

		/**
		 * Called with the call the caret is an argument of while the
		 * strip shows its keys, and with null when there is none.
		 */
		default void onSignature(
				@Nullable SignatureView.Signature signature) {
		}

		/**
		 * Called with the name the caret rests in, moved there, not
		 * typed, as the strip shows it; with null when there is none.
		 */
		default void onName(@Nullable NameView.Name name) {
		}

		/**
		 * Called to show file, a path of the project of the document
		 * shown, at line, from 1: where a name is declared.
		 */
		default void onOpenFile(@NonNull String file, int line) {
		}

		/**
		 * Called when the caret was moved, not typed, onto a number of
		 * the code that can be tuned, with its text, and with null when
		 * it moves off it.
		 */
		default void onTunable(@Nullable String number) {
		}

		/** Return whether what is shown can be tuned. */
		default boolean canTune() {
			return false;
		}
	}

	/** Return the view that shows the text and takes the keyboard. */
	@NonNull
	View getView();

	/** Return the height of one line of the text, in pixels. */
	int getLineHeight();

	void setListener(@NonNull Listener listener);

	/** Return the text as it is. */
	@NonNull
	String getText();

	/**
	 * Return the text without white space at the ends of its lines:
	 * what is saved, run and shared.
	 */
	@NonNull
	String getCleanText();

	/** Show text in place of the old one, without history and errors. */
	void setText(@NonNull String text);

	/**
	 * Show document itself, with its selection and undo history, in
	 * place of the text shown, without telling the listener: showing it
	 * is no edit. Edits go into document from then on. syntax is how
	 * the language of its file is coloured, completed and indented.
	 *
	 * @param scope     what the file sees of other files: the names
	 *                  they declare complete here
	 * @param state     what getDocumentState returned when it was shown
	 *                  before, or null
	 * @param shaderToy whether text the user puts in that defines
	 *                  mainImage and no main is converted from
	 *                  ShaderToy's form, as the text of a shader of the
	 *                  database is
	 */
	void showDocument(@NonNull Document document, @NonNull Syntax syntax,
			@NonNull Knowledge.Scope scope, @Nullable Object state,
			boolean shaderToy);

	/**
	 * Set whether text the user puts into the document shown is
	 * converted from ShaderToy's form, when that is known only after
	 * the document was shown.
	 */
	default void setShaderToy(boolean shaderToy) {
	}

	/**
	 * Return what the view keeps of the document shown besides the
	 * document itself, such as where it scrolled to, or null.
	 */
	@Nullable
	Object getDocumentState();

	/**
	 * Return what is kept in memory over a configuration change besides
	 * the text, such as the undo history, or null.
	 */
	@Nullable
	Object getRetainedState();

	/**
	 * Put what is restored after the process ended besides the text into
	 * state; never the text, which can be too large for it.
	 */
	void saveInstanceState(@NonNull Bundle state);

	/**
	 * Show the text the editor showed before its view was made again,
	 * keeping the undo history.
	 *
	 * @param retained what getRetainedState returned then, if still in
	 *                 memory
	 * @param state    the saved instance state, if any
	 */
	void restoreText(@NonNull String text, @Nullable Object retained,
			@Nullable Bundle state);

	/** Replace the selection by text. */
	void insert(@NonNull CharSequence text);

	/**
	 * Put in a word offered last, of which typed characters are typed
	 * already before the caret.
	 */
	default void complete(@NonNull String word, int typed) {
		insert(word.substring(Math.min(typed, word.length())));
	}

	/**
	 * Complete the lines that name files from links, or not when null;
	 * an editor that cannot need not.
	 */
	default void setFileLinks(@Nullable FileLinks links) {
	}

	/** Do what the Tab key does, for a Tab key on the screen. */
	void tab();

	/** Add a uniform statement, in place of one of the same uniform. */
	void addUniform(@NonNull String statement);

	/**
	 * Attach the input statement adds to sampler, which the text declares:
	 * returns its line, from 1, or 0 where that cannot be.
	 */
	default int attachInput(@NonNull String statement,
			@NonNull String sampler) {
		return 0;
	}

	/**
	 * Add statements by the rule files have (AddUniform), as project
	 * mode does; an editor that always does need not be told.
	 */
	default void setAddsByFileRule(boolean byFileRule) {
	}

	/**
	 * Make edit, a change of the text that is not the user's typing and
	 * starts no run of its own: the one who makes it runs it.
	 */
	default void withoutRun(@NonNull Runnable edit) {
		edit.run();
	}

	/**
	 * Return the lexer state line of the text starts in, as the editor
	 * keeps it for its colours, or -1 when it keeps none.
	 */
	default int lineState(int line) {
		return -1;
	}

	/** Return whether lookUp explains word; none does by default. */
	default boolean hasDocs(@NonNull String word) {
		return false;
	}

	/** Explain word, if it can. */
	default void lookUp(@NonNull String word) {
	}

	/** Put the caret at the start of line, from 1, unless it is in it. */
	void navigateToLine(int line);

	/**
	 * Put the caret at column, from 0, of line, from 1, as above for -1,
	 * at the start of the wave of its error for EditorFragment.AT_ERROR;
	 * by default as above.
	 */
	default void navigateTo(int line, int column) {
		navigateToLine(line);
	}

	/** Return whether goTo can list where to go; none can by default. */
	default boolean canGoTo() {
		return false;
	}

	/**
	 * List the declarations of the file and of the files it includes,
	 * and go to the one chosen, or to a line.
	 */
	default void goTo() {
	}

	@NonNull
	List<ProjectDiagnostic> getErrors();

	/** Remember errors; markErrors marks their lines. */
	void setErrors(@NonNull List<ProjectDiagnostic> errors);

	/** Mark the lines of the errors last set, and no others. */
	void markErrors();

	/**
	 * Take the lines of the file shown that the last build does not
	 * compile on OpenGL ES glesVersion, as of text, the text it read;
	 * null for off forgets them. located places the errors of the build
	 * in text.
	 */
	default void setBuilt(@Nullable List<Integer> off, @Nullable Text text,
			int glesVersion, @Nullable BuiltTrees.Located located) {
	}

	/**
	 * The last build no longer holds for the other files it read:
	 * forget where it placed errors; the lines it did not compile stay
	 * until the project tells them for the files as they are now.
	 */
	default void forgetBuilt() {
		setBuilt(null, null, 0, null);
	}

	/**
	 * Return the fixes the row of the line of error, of those last set,
	 * offers; none where the editor has no rows.
	 */
	@NonNull
	default List<CodeView.Fix> fixes(@NonNull ProjectDiagnostic error) {
		return List.of();
	}

	/**
	 * Apply fix index of fixes(error). Returns whether it only mended the
	 * text of a warning, so that the list of errors stays for the others.
	 */
	default boolean applyFix(@NonNull ProjectDiagnostic error, int index) {
		return false;
	}

	/**
	 * Return whether the editor keeps showing the errors of the last
	 * run until the result of the next one replaces them, instead of
	 * having them cleared when an edit runs the text again.
	 */
	boolean keepsErrorsUntilResult();

	/**
	 * Return whether the editor shows the messages of errors next to
	 * their lines now, so that the screen need not show them.
	 */
	boolean showsErrorMessages();

	/** Colour the text again, after the settings changed. */
	void updateHighlighting();

	boolean canUndo();

	void undo();

	boolean canRedo();

	void redo();

	void setShowLineNumbers(boolean show);

	/**
	 * Apply the settings of the editor's appearance and behaviour, after
	 * they may have changed.
	 */
	void applySettings(@NonNull Preferences preferences);

	/** Called when the fragment resumes, after the text is restored. */
	void resume();

	/** Called when the view goes; the editor is not used after it. */
	void destroy();
}
