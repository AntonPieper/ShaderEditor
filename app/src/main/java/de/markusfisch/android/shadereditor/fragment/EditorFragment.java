package de.markusfisch.android.shadereditor.fragment;

import android.app.Activity;
import android.os.Bundle;
import android.os.Parcelable;
import android.os.StrictMode;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.view.GravityCompat;
import androidx.core.view.ViewCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.adapter.ErrorAdapter;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.BuiltTrees;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectParseResult;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.syntax.Syntax;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.view.SystemBarMetrics;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.ErrorListModal;
import de.markusfisch.android.shadereditor.widget.MarkdownView;
import de.markusfisch.android.shadereditor.widget.PassesSheet;
import de.markusfisch.android.shadereditor.widget.ShaderEditor;
import de.markusfisch.android.shadereditor.widget.NameView;
import de.markusfisch.android.shadereditor.widget.SignatureView;

public class EditorFragment extends Fragment implements ErrorListModal.Host,
		PassesSheet.Code {
	public static final String TAG = "EditorFragment";
	/**
	 * The column of navigateTo that puts the caret at the start of the
	 * wave under the line's error, or in the line where it has none.
	 */
	public static final int AT_ERROR = -2;

	private static final String DRAFT_KEY = "editor_draft_key";
	private static final String CODE_FOCUSED = "editor_code_focused";

	/** A Markdown file as a page, which stands where its hidden code is. */
	public interface Page {
		/** Show the text as it is now in view. */
		void fill(@NonNull MarkdownView view);

		/** Show the text again, as the code button does. */
		void leave();
	}

	private View editorContainer;
	private SourceEditor editor;
	// Which editor the view was made with.
	private boolean newEditor;
	// What runs once Find can find in the code, or null.
	@Nullable
	private FindableCode whenFindable;
	// Text set before the view exists, for example from an intent
	// that started the activity.
	@Nullable
	private String pendingText;
	// A document to show once the view exists, and its view state.
	@Nullable
	private Document pendingDocument;
	@Nullable
	private Syntax pendingSyntax;
	private Knowledge.Scope pendingScope;
	@Nullable
	private Object pendingDocumentState;
	private boolean pendingShaderToy;

	@Nullable
	private ShaderEditor.OnEditPausedListener editPausedListener;
	@Nullable
	private ShaderEditor.OnTextModifiedListener textModifiedListener;
	@Nullable
	private ShaderEditor.CodeCompletionListener codeCompletionListener;
	@Nullable
	private OnSignatureListener signatureListener;
	@Nullable
	private OnNameListener nameListener;
	@Nullable
	private OnShaderToyShaderListener shaderToyShaderListener;
	/** Hears the number the caret is on that can be tuned. */
	public interface OnTunableListener {
		void onTunable(@Nullable String number);

		boolean canTune();
	}

	@Nullable
	private OnTunableListener tunableListener;
	@Nullable
	private EditorDraft draft;
	@Nullable
	private DraftHolder draftHolder;
	private boolean textRestored;
	// Whether the code had the input focus when the screen was saved, or
	// when the code button hid it: what covers it then takes the
	// platform's one try to give it back, and showing it gives it back.
	private boolean refocusCode;
	private boolean placed;
	// The diagnostics of every file while the editor shows a file of a
	// folder, else null: then all are of the text shown.
	@Nullable
	private List<ProjectDiagnostic> allErrors;
	// The file of the folder whose errors the editor marks, or null.
	@Nullable
	private ProjectPath errorsFile;
	// Whether the picture is the last that worked, not of these errors.
	private boolean showsLastPicture;
	@Nullable
	private ErrorAdapter.OnItemClickListener errorListener;
	// What the list of errors can show of the current build.
	private final ListedErrors listed = new ListedErrors();
	// Whether code is shown over the picture, for its brightness limit.
	private final CodeShown codeShown = new CodeShown();
	// The page of the file shown, and the new editor's view for it.
	@Nullable
	private Page page;
	@Nullable
	private MarkdownView pageView;

	/**
	 * The text at the last onSaveInstanceState(), kept in memory over a
	 * configuration change so that a rotation reads no file.
	 */
	public static final class DraftHolder extends ViewModel {
		@Nullable
		private String key;
		@Nullable
		private String text;
		// What the editor keeps in memory besides text.
		@Nullable
		private Object retained;
	}

	@Override
	public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle state) {
		View view;
		newEditor = ShaderEditorApp.preferences.useNewEditor();
		if (newEditor) {
			view = inflater.inflate(R.layout.fragment_code_view, container,
					false);
			editorContainer = view.findViewById(R.id.code_view);
			editor = new CodeViewSourceEditor((CodeView) editorContainer);
			pageView = view.findViewById(R.id.markdown_page);
			int side = pageView.getPaddingLeft();
			ViewCompat.setOnApplyWindowInsetsListener(pageView,
					(v, insets) -> {
						Insets cutout = SystemBarMetrics.cutoutBesideBars(
								insets);
						v.setPadding(side + cutout.left, side,
								side + cutout.right, side);
						return insets;
					});
			// The old editor's history is of a text the new one may change.
			ShaderEditorApp.editHistory.clear();
		} else {
			view = inflater.inflate(R.layout.fragment_editor, container, false);
			editor = new EditTextSourceEditor(view.findViewById(R.id.editor));
			editorContainer = view.findViewById(R.id.editor_container);
			ViewCompat.setOnApplyWindowInsetsListener(editorContainer,
					(v, insets) -> {
						Insets cutout = SystemBarMetrics.cutoutBesideBars(
								insets);
						v.setPadding(cutout.left, 0, cutout.right, 0);
						return insets;
					});
		}
		editor.setAddsByFileRule(addsByFileRule);
		editor.setFileLinks(fileLinks);
		editor.setListener(new SourceEditor.Listener() {
			@Override
			public void onTextModified() {
				if (textModifiedListener != null) {
					textModifiedListener.onTextModified();
				}
				// As when the file is read again.
				if (isPageShown()) {
					page.fill(pageView);
				}
			}

			@Override
			public void onEditPaused(@NonNull CharSequence text) {
				if (editPausedListener != null) {
					editPausedListener.onEditPaused(text);
				}
			}

			@Override
			public void onCompletions(@NonNull List<String> words,
					int position) {
				if (codeCompletionListener != null) {
					codeCompletionListener.onCodeCompletions(words, position);
				}
			}

			@Override
			public void onShaderToyShader(@NonNull String json) {
				if (shaderToyShaderListener != null) {
					shaderToyShaderListener.onShaderToyShader(json);
				}
			}

			@Override
			public void onSignature(
					@Nullable SignatureView.Signature signature) {
				if (signatureListener != null) {
					signatureListener.onSignature(signature);
				}
			}

			@Override
			public void onName(@Nullable NameView.Name name) {
				if (nameListener != null) {
					nameListener.onName(name);
				}
			}

			// A file is shown at a line as an error of the list leads
			// to its file.
			@Override
			public void onOpenFile(@NonNull String file, int line) {
				ProjectParseResult<ProjectPath> path = ProjectPath.parse(
						file);
				if (errorListener != null && path.isSuccess()) {
					errorListener.onItemClick(path.value(), line);
				}
			}

			@Override
			public void onTunable(@Nullable String number) {
				if (tunableListener != null) {
					tunableListener.onTunable(number);
				}
			}

			@Override
			public boolean canTune() {
				return tunableListener != null && tunableListener.canTune();
			}
		});
		setShowLineNumbers(ShaderEditorApp.preferences.showLineNumbers());
		DraftHolder holder = getDraftHolder();
		boolean inMemory = state != null &&
				holder.key != null &&
				holder.key.equals(state.getString(DRAFT_KEY));
		String restored = restoreDraft(state);
		textRestored = restored != null;
		refocusCode = state != null && state.getBoolean(CODE_FOCUSED);
		if (restored != null) {
			editor.restoreText(restored, inMemory ? holder.retained : null,
					state);
			pendingText = null;
		} else if (pendingText != null) {
			setText(pendingText);
			pendingText = null;
		}
		if (pendingDocument != null) {
			editor.showDocument(pendingDocument, pendingSyntax, pendingScope,
					pendingDocumentState, pendingShaderToy);
			pendingDocument = null;
			pendingSyntax = null;
			pendingScope = null;
			pendingDocumentState = null;
		}

		return view;
	}

	@Override
	public void onSaveInstanceState(@NonNull Bundle outState) {
		super.onSaveInstanceState(outState);
		if (editor == null) {
			return;
		}
		DraftHolder holder = getDraftHolder();
		String text = editor.getText();
		if (holder.key == null || !text.equals(holder.text)) {
			holder.key = UUID.randomUUID().toString();
			holder.text = text;
			// Write now: the process may be killed as soon as this
			// returns.
			StrictMode.ThreadPolicy policy = StrictMode.allowThreadDiskWrites();
			try {
				getDraft().write(holder.key, text);
			} finally {
				StrictMode.setThreadPolicy(policy);
			}
		}
		holder.retained = editor.getRetainedState();
		outState.putString(DRAFT_KEY, holder.key);
		View code = editor.getView();
		outState.putBoolean(CODE_FOCUSED, refocusCode ||
				(code != null && code.isFocused()));
		editor.saveInstanceState(outState);
	}

	@Override
	public void onDestroy() {
		super.onDestroy();
		if (getActivity() != null && getActivity().isFinishing()) {
			// Nothing will be restored from it.
			StrictMode.ThreadPolicy policy = StrictMode.allowThreadDiskWrites();
			try {
				getDraft().delete();
			} finally {
				StrictMode.setThreadPolicy(policy);
			}
		}
	}

	public boolean isTextRestored() {
		return textRestored;
	}

	@Nullable
	private String restoreDraft(@Nullable Bundle state) {
		String key = state == null ? null : state.getString(DRAFT_KEY);
		if (key == null) {
			return null;
		}
		DraftHolder holder = getDraftHolder();
		if (key.equals(holder.key)) {
			return holder.text;
		}
		// The process was killed in the background. This is one read of
		// a small file, once, and the text must be in place before the
		// first layout so that the scroll views restore their position.
		StrictMode.ThreadPolicy policy = StrictMode.allowThreadDiskReads();
		String text;
		try {
			text = getDraft().read(key);
		} finally {
			StrictMode.setThreadPolicy(policy);
		}
		if (text != null) {
			holder.key = key;
			holder.text = text;
		}
		return text;
	}

	@NonNull
	private DraftHolder getDraftHolder() {
		if (draftHolder == null) {
			draftHolder = new ViewModelProvider(this).get(DraftHolder.class);
		}
		return draftHolder;
	}

	@NonNull
	private EditorDraft getDraft() {
		if (draft == null) {
			draft = new EditorDraft(requireContext().getNoBackupFilesDir());
		}
		return draft;
	}

	public void setOnTextModifiedListener(@Nullable ShaderEditor.OnTextModifiedListener listener) {
		textModifiedListener = listener;
	}

	public void setOnEditPausedListener(@Nullable ShaderEditor.OnEditPausedListener listener) {
		editPausedListener = listener;
	}

	/**
	 * Tell listener the number the caret was moved onto that can be
	 * tuned, and null when it leaves it.
	 */
	public void setOnTunableListener(
			@Nullable OnTunableListener listener) {
		tunableListener = listener;
	}

	/**
	 * Return whether there is code to find in: the new editor's where
	 * shaders are files, unless a cover stands where it is. It may be
	 * hidden or behind the passes sheet.
	 */
	public boolean canFind() {
		// No editor yet: the activity can ask before the view is made,
		// when the fragment may not be attached either.
		return editor != null &&
				getResources().getBoolean(R.bool.project_mode) &&
				!codeShown.covered();
	}

	/**
	 * Return the code Find finds in, null when there is none or the
	 * passes sheet has set it aside.
	 */
	@Nullable
	public CodeView findableCode() {
		return canFind() && !codeShown.aside()
				? (CodeView) editor.getView()
				: null;
	}

	/**
	 * Run found with the code Find finds in once there is one, now or
	 * when what covers the code goes, as after the screen was made
	 * again; in place of what was to run before.
	 */
	public void whenFindable(@NonNull FindableCode found) {
		CodeView code = findableCode();
		if (code != null) {
			found.found(code);
		} else {
			whenFindable = found;
		}
	}

	/** Takes the code Find finds in. */
	public interface FindableCode {
		void found(@NonNull CodeView code);
	}

	/** Return whether goTo can list where to go. */
	public boolean canGoTo() {
		return editor.canGoTo();
	}

	/** List where to go in the file and the files it includes. */
	public void goTo() {
		shownEditor().goTo();
	}

	/** Give the code the focus and the keyboard. */
	public void showKeyboard() {
		SoftKeyboard.show(getActivity(), editor.getView());
	}

	/** Give the code the input focus, without the keyboard. */
	public void focusCode() {
		View view = editor.getView();
		if (view != null) {
			view.requestFocus();
		}
	}

	/** Make edit, a change of the text that starts no run of its own. */
	public void withoutRun(@NonNull Runnable edit) {
		editor.withoutRun(edit);
	}

	public void setCodeCompletionListener(@Nullable ShaderEditor.CodeCompletionListener listener) {
		codeCompletionListener = listener;
	}

	/** Hears the call being written, and null when there is none. */
	public interface OnSignatureListener {
		void onSignature(@Nullable SignatureView.Signature signature);
	}

	public void setOnSignatureListener(
			@Nullable OnSignatureListener listener) {
		signatureListener = listener;
	}

	/** Hears the name the caret rests in, see SourceEditor.Listener. */
	public interface OnNameListener {
		void onName(@Nullable NameView.Name name);
	}

	public void setOnNameListener(@Nullable OnNameListener listener) {
		nameListener = listener;
	}

	/** Hears when the text has become a shader from ShaderToy as JSON. */
	public interface OnShaderToyShaderListener {
		void onShaderToyShader(@NonNull String json);
	}

	public void setOnShaderToyShaderListener(
			@Nullable OnShaderToyShaderListener listener) {
		shaderToyShaderListener = listener;
	}

	@Override
	public void onDestroyView() {
		super.onDestroyView();
		editor.destroy();
	}

	// The first time the code is shown with keys in use, before anyone has
	// chosen a place, the focus is on it: the first key types there.
	private void placeFocusForKeys() {
		View view = getView();
		if (placed || view == null || view.getVisibility() != View.VISIBLE ||
				codeShown.covered() || codeShown.hidden()) {
			return;
		}
		placed = true;
		DrawerLayout drawer = requireActivity().findViewById(R.id.drawer_layout);
		if (!view.isInTouchMode() &&
				!(drawer != null && drawer.isDrawerVisible(GravityCompat.START))) {
			focusCode();
		}
	}

	@Override
	public void onResume() {
		super.onResume();
		placeFocusForKeys();
		if (newEditor != ShaderEditorApp.preferences.useNewEditor()) {
			// The draft keeps the text while the other editor is made.
			// Once the screen has resumed: made again from within its
			// onResume, the picture of the new screen stayed black on
			// Android 6.
			requireView().post(() -> {
				Activity activity = getActivity();
				if (activity != null) {
					activity.recreate();
				}
			});
			return;
		}
		editor.applySettings(ShaderEditorApp.preferences);
		editor.resume();
	}

	/**
	 * Take the page the code button shows in place of the code of the
	 * file shown, or null where it shows the picture.
	 */
	public void setPage(@Nullable Page page) {
		this.page = page;
		codeShown.setPage(page != null);
		showPage();
	}

	/** Where the page is read, to be shown again by restorePage. */
	@Nullable
	public Parcelable pageState() {
		return pageView.getLayoutManager().onSaveInstanceState();
	}

	/** The page shows as pageState was, as it is filled. */
	public void restorePage(@Nullable Parcelable state) {
		pageView.setPlace(state);
	}

	/** Return whether the code button shows a page. */
	public boolean hasPage() {
		return page != null;
	}

	private boolean isPageShown() {
		return page != null && pageView != null && codeShown.hidden();
	}

	// Filled when the code is hidden and dropped when it shows, so that a
	// page costs nothing while the text is edited.
	private void showPage() {
		if (isPageShown()) {
			pageView.setVisibility(View.VISIBLE);
			page.fill(pageView);
		} else if (pageView != null) {
			pageView.setVisibility(View.GONE);
			pageView.clear();
		}
	}

	// What acts on the code goes back to it from the page first: every
	// such call from outside the editor comes through here.
	@NonNull
	private SourceEditor shownEditor() {
		if (isPageShown()) {
			page.leave();
		}
		return editor;
	}

	public void undo() {
		shownEditor().undo();
	}

	/** See {@link SourceEditor#lineState}. */
	public int lineState(int line) {
		return editor.lineState(line);
	}

	public boolean canUndo() {
		return editor.canUndo();
	}

	public void redo() {
		shownEditor().redo();
	}

	public boolean canRedo() {
		return editor.canRedo();
	}

	public boolean hasErrors() {
		return ProjectDiagnostic.anyError(allErrors != null
				? allErrors
				: editor.getErrors());
	}

	/**
	 * What a run reported is gone: a run starts, or nothing runs. What
	 * the next build reports is not known yet.
	 */
	public void clearError() {
		allErrors = null;
		errorsFile = null;
		editor.setErrors(Collections.emptyList());
		listed.unknown();
		listedErrorsChanged();
	}

	public void updateHighlighting() {
		editor.updateHighlighting();
	}

	public void highlightErrors() {
		editor.markErrors();
	}

	/**
	 * Called when the text is run again after an edit: clear the errors
	 * unless the editor keeps them until the result.
	 */
	public void runningEdit() {
		if (hasErrors() && !editor.keepsErrorsUntilResult()) {
			clearError();
			highlightErrors();
		}
	}

	/** Return whether the editor shows error next to its line now. */
	public boolean showsErrorMessage(@NonNull ProjectDiagnostic error) {
		return editor.showsErrorMessages() && error.line() > 0 &&
				(errorsFile == null || errorsFile.equals(error.file()));
	}

	/** See SourceEditor.setBuilt. */
	public void setBuilt(@Nullable List<Integer> off, @Nullable Text text,
			int glesVersion, @Nullable BuiltTrees.Located located) {
		if (editor != null) {
			editor.setBuilt(off, text, glesVersion, located);
		}
	}

	/** See SourceEditor.forgetBuilt. */
	public void forgetBuilt() {
		if (editor != null) {
			editor.forgetBuilt();
		}
	}

	/** A build reported errors, perhaps none. */
	public void setErrors(@NonNull List<ProjectDiagnostic> errors) {
		allErrors = null;
		errorsFile = null;
		editor.setErrors(errors);
		highlightErrors();
		listed.reported(!errors.isEmpty());
		listedErrorsChanged();
	}

	/**
	 * Set the diagnostics of every file of a folder; the editor marks
	 * the lines of those of file, the one it shows, and the list offers
	 * them all.
	 */
	public void setErrors(@NonNull List<ProjectDiagnostic> errors,
			@NonNull ProjectPath file) {
		markErrors(errors, file);
		listed.reported(!errors.isEmpty());
		listedErrorsChanged();
	}

	/**
	 * Show file with the diagnostics of the last build of its folder;
	 * reportFollows is whether a build of it reports next, which then
	 * decides when nothing was kept.
	 */
	public void keepErrors(@NonNull List<ProjectDiagnostic> errors,
			@NonNull ProjectPath file, boolean reportFollows) {
		markErrors(errors, file);
		listed.kept(!errors.isEmpty(), reportFollows);
		listedErrorsChanged();
	}

	// A text of its own: nothing kept, and a build may report next.
	public void keepNoErrors(boolean reportFollows) {
		listed.kept(false, reportFollows);
		listedErrorsChanged();
	}

	private void markErrors(@NonNull List<ProjectDiagnostic> errors,
			@NonNull ProjectPath file) {
		List<ProjectDiagnostic> inFile = new ArrayList<>();
		for (ProjectDiagnostic error : errors) {
			if (file.equals(error.file())) {
				inFile.add(error);
			}
		}
		allErrors = errors;
		errorsFile = file;
		editor.setErrors(inFile);
		highlightErrors();
	}

	/**
	 * Call listener for an error chosen in the list while the editor
	 * shows a file of a folder.
	 */
	public void setOnErrorSelectedListener(
			@Nullable ErrorAdapter.OnItemClickListener listener) {
		errorListener = listener;
	}

	/**
	 * Whether the picture shown is the last that worked, while the
	 * errors are of a newer build; the list of errors says so.
	 */
	public void setShowsLastPicture(boolean shows) {
		if (showsLastPicture != shows) {
			showsLastPicture = shows;
			listedErrorsChanged();
		}
	}

	// A child, so that the system makes the list again with this
	// fragment after a recreate, and the list asks it for its errors.
	public void showErrors() {
		new ErrorListModal().show(getChildFragmentManager(),
				ErrorListModal.TAG);
	}

	@NonNull
	@Override
	public ListedErrors.State getListedState() {
		return listed.state();
	}

	@NonNull
	@Override
	public List<ProjectDiagnostic> getListedErrors() {
		if (allErrors != null && errorListener != null) {
			return allErrors;
		}
		return editor != null ? editor.getErrors() : List.of();
	}

	@Override
	public boolean showsLastPicture() {
		return showsLastPicture;
	}

	@Override
	public void onErrorChosen(@Nullable ProjectPath file, int line) {
		if (allErrors != null && errorListener != null) {
			errorListener.onItemClick(file, line);
		} else {
			// The editor shows a single file, so the file is ignored.
			navigateTo(line, AT_ERROR);
		}
	}

	@Override
	public boolean isInShownFile(@NonNull ProjectDiagnostic error) {
		return isOfTextShown(error);
	}

	@NonNull
	@Override
	public List<CodeView.Fix> getFixes(@NonNull ProjectDiagnostic error) {
		return editor != null && isOfTextShown(error)
				? editor.fixes(error)
				: List.of();
	}

	@Override
	public boolean applyFix(@NonNull ProjectDiagnostic error, int index) {
		return editor != null && isOfTextShown(error) &&
				editor.applyFix(error, index);
	}

	// Whether error is of the text the editor shows, whose lines it
	// marks.
	private boolean isOfTextShown(@NonNull ProjectDiagnostic error) {
		return errorsFile == null || errorsFile.equals(error.file());
	}

	// The list of errors, if open, shows them as they are now.
	private void listedErrorsChanged() {
		if (!isAdded()) {
			return;
		}
		Fragment list = getChildFragmentManager().findFragmentByTag(
				ErrorListModal.TAG);
		if (list instanceof ErrorListModal modal) {
			modal.update();
		}
	}

	/** Return whether lookUp explains word. */
	public boolean hasDocs(@NonNull String word) {
		return editor != null && editor.hasDocs(word);
	}

	/** Explain word, if the editor can. */
	public void lookUp(@NonNull String word) {
		if (editor != null) {
			editor.lookUp(word);
		}
	}

	public void navigateToLine(int lineNumber) {
		shownEditor().navigateToLine(lineNumber);
	}

	/** Put the caret at column, from 0, of line, from 1, or in it for -1. */
	public void navigateTo(int line, int column) {
		shownEditor().navigateTo(line, column);
	}

	/**
	 * The file just shown was opened from a line of another, with its
	 * caret where it was: a screen reader hears the line it is on.
	 */
	public void landed() {
		if (editor.getView() instanceof CodeView code) {
			code.landed();
		}
	}

	/** A file is opened from a line of another, or that ended. */
	public void arriving(boolean arriving) {
		if (editor.getView() instanceof CodeView code) {
			code.arriving(arriving);
		}
	}


	public String getText() {
		// Before the view is made, the text it will show.
		return editor != null ? editor.getCleanText() : pendingText;
	}

	public void setText(String text) {
		if (editor == null) {
			pendingText = text;
			pendingDocument = null;
			return;
		}
		clearError();
		editor.setText(text == null ? "" : text);
	}

	/**
	 * Show document itself, with its undo history and selection, without
	 * telling the listeners of a change, with the syntax of its file's
	 * language and with what its file sees of other files; state is
	 * what getDocumentState returned for it before, or null. shaderToy
	 * is whether text put in that defines mainImage
	 * and no main is converted from ShaderToy's form.
	 */
	public void showDocument(@NonNull Document document,
			@NonNull Syntax syntax, @NonNull Knowledge.Scope scope,
			@Nullable Object state, boolean shaderToy) {
		if (editor == null) {
			pendingText = null;
			pendingDocument = document;
			pendingSyntax = syntax;
			pendingScope = scope;
			pendingDocumentState = state;
			pendingShaderToy = shaderToy;
			return;
		}
		editor.showDocument(document, syntax, scope, state, shaderToy);
	}

	/**
	 * Set whether text put into the document shown is converted from
	 * ShaderToy's form, when that is known only after it was shown.
	 */
	public void setShaderToy(boolean shaderToy) {
		if (editor == null) {
			pendingShaderToy = shaderToy;
		} else {
			editor.setShaderToy(shaderToy);
		}
	}

	/** Return what the view keeps of the document shown, or null. */
	@Nullable
	public Object getDocumentState() {
		return editor != null ? editor.getDocumentState() : null;
	}

	/** Put in a completion; see SourceEditor.complete. */
	public void complete(@NonNull String word, int typed) {
		editor.complete(word, typed);
	}

	/** Complete the lines naming files from links, none when null. */
	public void setFileLinks(@Nullable FileLinks links) {
		fileLinks = links;
		if (editor != null) {
			editor.setFileLinks(links);
		}
	}

	public void tab() {
		editor.tab();
	}

	/** Add statements by the rule files have; see ShaderEditor. */
	public void setAddsByFileRule(boolean byFileRule) {
		addsByFileRule = byFileRule;
		if (editor != null) {
			editor.setAddsByFileRule(byFileRule);
		}
	}

	// Whether statements are added by the rule files have.
	private boolean addsByFileRule;
	@Nullable
	private FileLinks fileLinks;

	public void addUniform(@Nullable String statement) {
		if (statement != null) {
			shownEditor().addUniform(statement);
		}
	}

	/**
	 * Add statement, which declares the sampler name, as
	 * {@link #addUniform} does, one step to undo, and put the caret on
	 * the sampler's line.
	 */
	public void insertTexture(@NonNull String statement,
			@NonNull String name) {
		addUniform(statement);
		String text = getText();
		int at = text != null
				? text.indexOf("uniform sampler2D " + name + ";")
				: -1;
		if (at < 0 && text != null) {
			at = text.indexOf("uniform samplerCube " + name + ";");
		}
		if (at < 0 && text != null) {
			at = text.indexOf("uniform highp sampler2D " + name + ";");
		}
		if (at > -1) {
			int line = 1;
			for (int i = 0; i < at; ++i) {
				if (text.charAt(i) == '\n') {
					++line;
				}
			}
			navigateToLine(line);
		}
	}

	/** As {@link #insertTexture}, to a sampler declared already. */
	public void attachInput(@NonNull String statement,
			@NonNull String sampler) {
		int line = shownEditor().attachInput(statement, sampler);
		if (line > 0) {
			navigateToLine(line);
		}
	}

	public boolean isCodeVisible() {
		// Set aside behind the passes sheet it is still visible.
		return editorContainer.getVisibility() != View.GONE;
	}

	/**
	 * Whether code, or its page, is shown over the picture: not hidden
	 * with the code button and not covered. Its listener hears every change.
	 */
	public boolean isCodeShown() {
		return codeShown.shown();
	}

	/** Whether nothing is open, so that no picture runs behind. */
	public boolean isCovered() {
		return codeShown.covered();
	}

	/** Whether a touch on the picture is for the shader. */
	public boolean isPictureBare() {
		return codeShown.bare();
	}

	/** Return the height of one line of code, in pixels; 0 before any. */
	public int getLineHeight() {
		return editor != null ? editor.getLineHeight() : 0;
	}

	/** Tell listener whether code is shown, now and on every change. */
	public void setOnCodeShownListener(@Nullable CodeShown.Listener listener) {
		codeShown.listen(listener);
	}

	/**
	 * With nothing open a cover stands where the code is: the editor's
	 * view goes, and comes back when something is open.
	 */
	public void setCovered(boolean covered) {
		View view = getView();
		if (view != null) {
			// In the old editor the view is the code, which the code
			// button may have hidden.
			view.setVisibility(covered ||
					(view == editorContainer && codeShown.hidden())
					? View.GONE
					: codeShown.aside() ? View.INVISIBLE : View.VISIBLE);
		}
		codeShown.setCovered(covered);
		FindableCode found = whenFindable;
		CodeView code = findableCode();
		if (found != null && code != null) {
			whenFindable = null;
			found.found(code);
		}
		if (!covered) {
			placeFocusForKeys();
		}
		if (!covered && refocusCode && !codeShown.hidden()) {
			refocusCode = false;
			focusCode();
		}
	}

	/**
	 * Set the code aside while the passes sheet is open, so that the
	 * pictures are seen as they are and nothing is typed into what
	 * cannot be seen, or give it back: it fades out in 100 ms and back
	 * in 150 ms, at once without animations.
	 */
	@Override
	public void setAside(boolean aside, boolean animate) {
		codeShown.setAside(aside);
		View view = getView();
		if (view == null) {
			return;
		}
		view.animate().cancel();
		if (aside) {
			SoftKeyboard.hide(getActivity(), view);
		} else if (view.getVisibility() == View.INVISIBLE) {
			view.setVisibility(View.VISIBLE);
		}
		if (!aside && !view.isInTouchMode() && !codeShown.hidden()) {
			// Keys are in use: the next one types into the code.
			focusCode();
		}
		Runnable put = () -> {
			if (codeShown.aside() && view.getVisibility() == View.VISIBLE) {
				view.setVisibility(View.INVISIBLE);
			}
		};
		if (!animate) {
			view.setAlpha(aside ? 0f : 1f);
			put.run();
			return;
		}
		view.animate().alpha(aside ? 0f : 1f)
				.setDuration(aside ? 100 : 150)
				.setInterpolator(aside
						? new LinearInterpolator()
						: new DecelerateInterpolator())
				.withEndAction(put);
	}

	public boolean toggleCode() {
		boolean visible = isCodeVisible();
		View code = editor.getView();
		if (visible) {
			// Before it goes, which takes the focus.
			refocusCode = code != null && code.isFocused();
		}
		editorContainer.setVisibility(visible
				? View.GONE
				: editorContainer == getView() && codeShown.aside()
						? View.INVISIBLE
						: View.VISIBLE);
		if (visible) {
			SoftKeyboard.hide(getActivity(), code);
		}
		codeShown.setHidden(visible);
		showPage();
		if (!visible && refocusCode && !codeShown.covered()) {
			refocusCode = false;
			focusCode();
		}
		return visible;
	}

	public void setShowLineNumbers(boolean showLineNumbers) {
		editor.setShowLineNumbers(showLineNumbers);
	}
}