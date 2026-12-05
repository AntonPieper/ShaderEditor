package de.markusfisch.android.shadereditor.fragment;

import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.util.TypedValue;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.EditCommands;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.syntax.Syntax;
import de.markusfisch.android.shadereditor.view.UndoRedo;
import de.markusfisch.android.shadereditor.widget.ShaderEditor;

/** The editor built on EditText, with the app's undo history. */
final class EditTextSourceEditor implements SourceEditor {
	private static final String SELECTION = "edit_text_selection";

	@NonNull
	private final ShaderEditor shaderEditor;
	@NonNull
	private final UndoRedo undoRedo;

	EditTextSourceEditor(@NonNull ShaderEditor shaderEditor) {
		this.shaderEditor = shaderEditor;
		undoRedo = new UndoRedo(shaderEditor, ShaderEditorApp.editHistory);
		shaderEditor.setUndoRedo(undoRedo);
	}

	@NonNull
	@Override
	public View getView() {
		return shaderEditor;
	}

	@Override
	public int getLineHeight() {
		return shaderEditor.getLineHeight();
	}

	@Override
	public void setListener(@NonNull Listener listener) {
		shaderEditor.setOnEditPausedListener(listener::onEditPaused);
		shaderEditor.setOnTextModifiedListener(listener::onTextModified);
		shaderEditor.setOnCompletionsListener(listener::onCompletions);
	}

	@NonNull
	@Override
	public String getText() {
		CharSequence text = shaderEditor.getText();
		return text == null ? "" : text.toString();
	}

	@NonNull
	@Override
	public String getCleanText() {
		return shaderEditor.getCleanText();
	}

	@Override
	public void setText(@NonNull String text) {
		undoRedo.clearHistory();
		undoRedo.stopListeningForChanges();
		shaderEditor.setTextHighlighted(text);
		undoRedo.listenForChanges();
	}

	// The undo history is the process's.
	@Nullable
	@Override
	public Object getRetainedState() {
		return null;
	}

	@Override
	public void saveInstanceState(@NonNull Bundle state) {
		state.putIntArray(SELECTION, new int[]{
				shaderEditor.getSelectionStart(),
				shaderEditor.getSelectionEnd()});
	}

	// Its text is the EditText's own; it is never used where the
	// shaders are files, which are documents.
	@Override
	public void showDocument(@NonNull Document document,
			@NonNull Syntax syntax, @NonNull Knowledge.Scope scope,
			@Nullable Object state, boolean shaderToy) {
	}

	@Nullable
	@Override
	public Object getDocumentState() {
		return null;
	}

	@Override
	public void restoreText(@NonNull String text, @Nullable Object retained,
			@Nullable Bundle state) {
		// Without clearing the undo history, like EditText's own restore
		// did. The undo listener only starts in resume().
		shaderEditor.setTextHighlighted(text);
		int[] selection = state != null ? state.getIntArray(SELECTION) : null;
		int length = text.length();
		if (selection != null && selection.length == 2 &&
				selection[0] >= 0 && selection[0] <= length &&
				selection[1] >= 0 && selection[1] <= length) {
			shaderEditor.setSelection(selection[0], selection[1]);
		}
	}

	@Override
	public void insert(@NonNull CharSequence text) {
		shaderEditor.insert(text);
	}

	// The rest of the name behind the caret goes too, as a keyboard's
	// suggestion takes it: selected, the insert replaces it.
	@Override
	public void complete(@NonNull String word, int typed) {
		Editable e = shaderEditor.getText();
		int head = shaderEditor.getSelectionStart();
		if (typed < 1 || head != shaderEditor.getSelectionEnd() || e == null) {
			SourceEditor.super.complete(word, typed);
			return;
		}
		shaderEditor.setSelection(head, EditCommands.nameEnd(e, head));
		SourceEditor.super.complete(word, typed);
		// The replace keeps the selection's start; the caret goes behind.
		shaderEditor.setSelection(head + word.length() - typed);
	}

	@Override
	public void tab() {
		shaderEditor.insert("\t");
	}

	@Override
	public void addUniform(@NonNull String statement) {
		shaderEditor.addUniform(statement);
	}

	@Override
	public void setAddsByFileRule(boolean byFileRule) {
		shaderEditor.setAddsByFileRule(byFileRule);
	}

	@Override
	public void navigateToLine(int line) {
		shaderEditor.navigateToLine(line);
	}

	@NonNull
	@Override
	public List<ProjectDiagnostic> getErrors() {
		return shaderEditor.getErrors();
	}

	@Override
	public void setErrors(@NonNull List<ProjectDiagnostic> errors) {
		shaderEditor.setErrors(errors);
	}

	@Override
	public void markErrors() {
		shaderEditor.updateErrorHighlighting();
	}

	@Override
	public boolean keepsErrorsUntilResult() {
		return false;
	}

	@Override
	public boolean showsErrorMessages() {
		return false;
	}

	@Override
	public void updateHighlighting() {
		shaderEditor.updateHighlighting();
	}

	@Override
	public boolean canUndo() {
		return undoRedo.canUndo();
	}

	@Override
	public void undo() {
		undoRedo.undo();
	}

	@Override
	public boolean canRedo() {
		return undoRedo.canRedo();
	}

	@Override
	public void redo() {
		undoRedo.redo();
	}

	@Override
	public void setShowLineNumbers(boolean show) {
		shaderEditor.setShowLineNumbers(show);
	}

	@Override
	public void applySettings(@NonNull Preferences preferences) {
		shaderEditor.setUpdateDelay(preferences.getUpdateDelay());
		shaderEditor.setTextSize(TypedValue.COMPLEX_UNIT_SP,
				preferences.getTextSize());
		Typeface font = preferences.getFont();
		shaderEditor.setTypeface(font);
		String features = shaderEditor.getFontFeatureSettings();
		boolean isMono = font == Typeface.MONOSPACE;
		// Don't touch font features for the default MONOSPACE font as
		// this can impact performance.
		if (!isMono || features != null) {
			shaderEditor.setFontFeatureSettings(isMono ? null :
					preferences.useLigatures() ? "normal" : "calt off");
		}
	}

	@Override
	public void resume() {
		// Only start listening after EditText restored its content
		// to make sure the initial change is not recorded.
		undoRedo.listenForChanges();
	}

	@Override
	public void destroy() {
		undoRedo.detachListener();
	}
}
