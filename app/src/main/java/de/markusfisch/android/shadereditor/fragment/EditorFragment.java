package de.markusfisch.android.shadereditor.fragment;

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
import androidx.core.util.Consumer;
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
import de.markusfisch.android.shadereditor.editor.NewSound;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.BuiltTrees;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectParseResult;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.syntax.Syntax;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.view.SystemBarMetrics;
import de.markusfisch.android.shadereditor.widget.DocsSheet;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.ErrorListModal;
import de.markusfisch.android.shadereditor.widget.LookSheet;
import de.markusfisch.android.shadereditor.widget.MarkdownView;
import de.markusfisch.android.shadereditor.widget.PassesSheet;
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
	private static final String TYPED_ASIDE = "editor_typed_aside";

	/** A Markdown file as a page, which stands where its hidden code is. */
	public interface Page {
		/** Show the text as it is now in view. */
		void fill(@NonNull MarkdownView view);

		/** Show the text again, as the code button does. */
		void leave();
	}

	private CodeViewSourceEditor editor;
	@Nullable
	private ValueSource valueSource;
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
	private int[] pendingScroll;
	private boolean pendingShaderToy;

	/** Hears the text the update delay after the last edit. */
	public interface OnEditPausedListener {
		void onEditPaused(@NonNull CharSequence text);
	}

	/** Hears every edit and every new text. */
	public interface OnTextModifiedListener {
		void onTextModified();
	}

	/** Hears the words to offer at the caret. */
	public interface CodeCompletionListener {
		void onCodeCompletions(@NonNull List<String> completions, int position,
				boolean signs);
	}

	@Nullable
	private OnEditPausedListener editPausedListener;
	@Nullable
	private OnTextModifiedListener textModifiedListener;
	@Nullable
	private CodeCompletionListener codeCompletionListener;
	@Nullable
	private OnSignatureListener signatureListener;
	@Nullable
	private OnNameListener nameListener;
	@Nullable
	private OnMissingListener missingListener;
	@Nullable
	private CodeView.OnComment commentListener;
	@Nullable
	private Consumer<CodeView> linesListener;
	@Nullable
	private Runnable readListener;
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
	// Whether the code had the focus, and the keyboard, as it was set aside.
	private boolean typedBeforeAside;
	private boolean keyboardBeforeAside;
	// Whether the code was set aside while it was typed into, as the screen
	// paused: the sheet is closed by the time the state is saved. And
	// whether the screen before this one left it so, until the sheet is back.
	private boolean typedAside;
	private boolean typedAsideLeft;
	// Whether the code was set aside with the focus, as the screen paused:
	// code that is set aside has none when the state is saved.
	private boolean focusedAside;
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
	// The page of the file shown, and the view for it.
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
		View view = inflater.inflate(R.layout.fragment_code_view, container,
				false);
		CodeView code = view.findViewById(R.id.code_view);
		code.setWritesDocs(true);
		// The released app keeps its keys and menus.
		if (getResources().getBoolean(R.bool.project_mode)) {
			code.setFoldsFunctions(true);
			code.setOnLines(() -> {
				if (linesListener != null) {
					linesListener.accept(code);
				}
			});
		}
		code.setOnComment((from, comment) -> {
			if (commentListener != null) {
				commentListener.onComment(from, comment);
			}
		});
		editor = new CodeViewSourceEditor(code);
		editor.setValueSource(valueSource);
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
		editor.setFileLinks(fileLinks);
		editor.setToLibrary(toLibrary);
		editor.setListener(new CodeViewSourceEditor.Listener() {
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
					int position, boolean signs) {
				if (codeCompletionListener != null) {
					codeCompletionListener.onCodeCompletions(words, position,
							signs);
				}
			}

			@Override
			public void onMissing(@Nullable Runnable insert) {
				if (missingListener != null) {
					missingListener.onMissing(insert);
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
			public void onRead() {
				if (readListener != null) {
					readListener.run();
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
		// Before the text: what it shows is made for them from here on.
		editor.applySettings(ShaderEditorApp.preferences);
		DraftHolder holder = getDraftHolder();
		boolean inMemory = state != null &&
				holder.key != null &&
				holder.key.equals(state.getString(DRAFT_KEY));
		String restored = restoreDraft(state);
		textRestored = restored != null;
		refocusCode = state != null && state.getBoolean(CODE_FOCUSED);
		typedAsideLeft = state != null && state.getBoolean(TYPED_ASIDE);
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
					pendingScroll, pendingShaderToy);
			pendingDocument = null;
			pendingSyntax = null;
			pendingScope = null;
			pendingScroll = null;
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
		outState.putBoolean(CODE_FOCUSED, refocusCode || focusedAside ||
				editor.getView().isFocused());
		outState.putBoolean(TYPED_ASIDE, typedAside);
		if (editor.isLargeFile()) {
			// Its project has the text, the place and the journal.
			holder.key = null;
			holder.text = null;
			return;
		}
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

	public void setOnTextModifiedListener(@Nullable OnTextModifiedListener listener) {
		textModifiedListener = listener;
	}

	public void setOnEditPausedListener(@Nullable OnEditPausedListener listener) {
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
	 * Return whether there is code to find in: where shaders are files,
	 * unless a cover stands where it is. It may be hidden or behind the
	 * passes sheet.
	 */
	public boolean canFind() {
		// The activity can ask before the view is made, and once more after
		// a turn took it down, when what it asked of the storage is there.
		return editor != null && isAdded() &&
				getResources().getBoolean(R.bool.project_mode) &&
				!codeShown.covered();
	}

	/**
	 * Return the code Find finds in, null when there is none or the
	 * passes sheet has set it aside.
	 */
	@Nullable
	public CodeView findableCode() {
		return canFind() && !codeShown.aside() ? editor.getView() : null;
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

	/** See CodeView.Names.describes, for the function the caret is in. */
	public int describes() {
		return editor.names().describes(false);
	}

	/** Go to its description, a new one where it has none. */
	public void describe() {
		editor.names().describe(false);
	}

	/** Return whether goTo can list where to go. */
	public boolean canGoTo() {
		return editor.canGoTo();
	}

	/** List where to go in the file and the files it includes. */
	public void goTo() {
		shownEditor().goTo();
	}

	/**
	 * Give the code the focus, and the keyboard once the window has its own:
	 * as after a sheet or a page closed, where asking at once is dropped.
	 */
	public void showKeyboard() {
		View view = editor.getView();
		view.requestFocus();
		SoftKeyboard.restore(view, true);
	}

	/**
	 * While held, the code takes no focus, so that neither a key nor the
	 * keyboard reaches it; it has the focus again after.
	 */
	public void holdCode(boolean held) {
		View view = editor.getView();
		if (held == view.isFocusable()) {
			view.setFocusable(!held);
			view.setFocusableInTouchMode(!held);
			if (held) {
				// Before its first layout that alone leaves it the focus.
				view.clearFocus();
			} else {
				focusCode();
			}
		}
	}

	/** Give the code the input focus, without the keyboard. */
	public void focusCode() {
		editor.getView().requestFocus();
	}

	/**
	 * Return whether the code has the input focus, or gets it back once its
	 * file is open again.
	 */
	public boolean hasCodeFocus() {
		return editor != null && (editor.getView().isFocused() ||
				refocusCode && !codeShown.hidden());
	}

	public long editedAt() {
		return editor != null
				? editor.editedAt() : CodeViewSourceEditor.NEVER;
	}

	/** Make edit, a change of the text that starts no run of its own. */
	public void withoutRun(@NonNull Runnable edit) {
		editor.withoutRun(edit);
	}

	public void setCodeCompletionListener(@Nullable CodeCompletionListener listener) {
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

	/** Hears the name the caret rests in, see CodeViewSourceEditor.Listener. */
	public interface OnNameListener {
		void onName(@Nullable NameView.Name name);
	}

	public void setOnNameListener(@Nullable OnNameListener listener) {
		nameListener = listener;
	}

	public void setOnLines(@NonNull Consumer<CodeView> listener) {
		linesListener = listener;
	}

	/** Hears each time the text was read, see CodeViewSourceEditor.Listener. */
	public void setOnRead(@NonNull Runnable listener) {
		readListener = listener;
	}

	public void setOnComment(@NonNull CodeView.OnComment listener) {
		commentListener = listener;
	}

	/** Hears of a ';' to put in, see CodeViewSourceEditor.Listener. */
	public interface OnMissingListener {
		void onMissing(@Nullable Runnable insert);
	}

	public void setOnMissingListener(@Nullable OnMissingListener listener) {
		missingListener = listener;
	}

	/** Hears when the text has become a shader from ShaderToy as JSON. */
	public interface OnShaderToyShaderListener {
		void onShaderToyShader(@NonNull String json);
	}

	/** Where the editor asks for the value of a name; kept across views. */
	public void setValueSource(@Nullable ValueSource source) {
		valueSource = source;
		if (editor != null) {
			editor.setValueSource(source);
		}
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
		if (!view.isInTouchMode() && !isUnderDrawer()) {
			focusCode();
		}
	}

	// The focus is the drawer's then, which gives it to the code when it
	// closes.
	private boolean isUnderDrawer() {
		DrawerLayout drawer = requireActivity().findViewById(R.id.drawer_layout);
		return drawer != null && drawer.isDrawerVisible(GravityCompat.START);
	}

	@Override
	public void onResume() {
		super.onResume();
		placeFocusForKeys();
		editor.applySettings(ShaderEditorApp.preferences);
	}

	@Override
	public void onPause() {
		super.onPause();
		typedAside = typedAsideLeft ||
				codeShown.aside() && keyboardBeforeAside;
		focusedAside = codeShown.aside() && typedBeforeAside;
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
	private CodeViewSourceEditor shownEditor() {
		if (isPageShown()) {
			page.leave();
		}
		return editor;
	}

	public void undo() {
		shownEditor().undo();
	}

	/** See {@link CodeViewSourceEditor#lineState}. */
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

	/** Whether {@link #showErrors} has anything to show. */
	public boolean hasProblems() {
		return !(allErrors != null ? allErrors : editor.getErrors()).isEmpty();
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

	public void highlightErrors() {
		editor.markErrors();
	}

	/** Return whether the editor shows error next to its line now. */
	public boolean showsErrorMessage(@NonNull ProjectDiagnostic error) {
		return editor.getView().isShown() && error.line() > 0 &&
				(errorsFile == null || errorsFile.equals(error.file()));
	}

	/** Whether error is of a file other than the one the editor shows. */
	public boolean isOfAnotherFile(@NonNull ProjectDiagnostic error) {
		return error.file() != null && !isOfTextShown(error);
	}

	/** See CodeViewSourceEditor.setBuilt. */
	public void setBuilt(@Nullable List<Integer> off, @Nullable Text text,
			int language, @Nullable BuiltTrees.Located located) {
		if (editor != null) {
			editor.setBuilt(off, text, language, located);
		}
	}

	/** See CodeViewSourceEditor.setUnused. */
	public void setUnused(@NonNull Text text,
			@NonNull List<BuiltTrees.Unused> names) {
		if (editor != null) {
			editor.setUnused(text, names);
		}
	}

	/** See CodeViewSourceEditor.done. */
	public void done() {
		if (editor != null) {
			editor.done();
		}
	}

	/** See CodeViewSourceEditor.forgetBuilt. */
	public void forgetBuilt() {
		if (editor != null) {
			editor.forgetBuilt();
		}
	}

	/** See LineMarks.awaits. */
	public void awaitsWarnings(boolean warnings) {
		editor.awaitsWarnings(warnings);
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

	/** A second tap on the bar's line, see CodeView.closeRow. */
	public boolean closeRowOf(@NonNull ProjectDiagnostic problem) {
		return isCodeVisible() && isOfTextShown(problem) &&
				editor.getView().closeRow(problem.line() - 1);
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

	/** Show the list of from again, once the file it was asked in shows. */
	public void again(@NonNull LookSheet.Origin from) {
		if (editor != null) {
			editor.again(from);
		}
	}

	/** Show content in the sheet Look up explains words in. */
	public void lookUp(@NonNull DocsSheet.Content content) {
		if (editor != null) {
			editor.lookUp(content);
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
		editor.getView().landed();
	}

	/** A file is opened from a line of another, or that ended. */
	public void arriving(boolean arriving) {
		editor.getView().arriving(arriving);
	}

	/** See CodeView.setAwaiting. */
	public void setAwaiting(@Nullable Runnable awaiting) {
		if (editor != null) {
			editor.getView().setAwaiting(awaiting);
		}
	}


	public String getText() {
		// Before the view is made, the text it will show.
		return editor != null ? editor.getCleanText() : pendingText;
	}

	public void setText(String text) {
		setText(new Document(Text.of(text == null ? "" : text)));
	}

	/** Show text as a shader of the database, once prepare has made it. */
	public void setText(@NonNull Document text) {
		if (editor == null) {
			pendingText = text.text().toString();
			pendingDocument = null;
			return;
		}
		clearError();
		editor.setText(text);
	}

	/** See CodeViewSourceEditor.setSyntax. */
	public void setSyntax(@NonNull Syntax syntax) {
		if (editor == null) {
			pendingSyntax = syntax;
		} else {
			editor.setSyntax(syntax);
		}
	}

	/**
	 * Show document itself, with its undo history and selection, without
	 * telling the listeners of a change, with the syntax of its file's
	 * language and with what its file sees of other files; scroll is
	 * what getDocumentState returned for it before, or null. shaderToy
	 * is whether text put in that defines mainImage
	 * and no main is converted from ShaderToy's form.
	 */
	public void showDocument(@NonNull Document document,
			@NonNull Syntax syntax, @NonNull Knowledge.Scope scope,
			@Nullable int[] scroll, boolean shaderToy) {
		if (editor == null) {
			pendingText = null;
			pendingDocument = document;
			pendingSyntax = syntax;
			pendingScope = scope;
			pendingScroll = scroll;
			pendingShaderToy = shaderToy;
			return;
		}
		editor.showDocument(document, syntax, scope, scroll, shaderToy);
	}

	/**
	 * Run shown, which shows document, once what is seen of it first is made;
	 * at once where nothing is to be made. The text before stays until then,
	 * and shown always runs, also after others that were asked for later.
	 * line is where a jump goes to in it, or -1.
	 */
	public void prepare(@NonNull Document document, @NonNull Syntax syntax,
			@Nullable int[] scroll, int line, @NonNull Runnable shown) {
		if (editor == null) {
			shown.run();
		} else {
			editor.prepare(document, syntax, scroll, line, shown);
		}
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
	public int[] getDocumentState() {
		return editor != null ? editor.getDocumentState() : null;
	}

	/** Put in a completion; see CodeViewSourceEditor.complete. */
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

	/** What To library does with the functions selected; null: no such entry. */
	public void setToLibrary(@Nullable Runnable toLibrary) {
		this.toLibrary = toLibrary;
		if (editor != null) {
			editor.setToLibrary(toLibrary);
		}
	}

	public void tab() {
		editor.tab();
	}

	@Nullable
	private FileLinks fileLinks;
	@Nullable
	private Runnable toLibrary;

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

	/** Make edit, one step to undo, and put the caret in its line. */
	public void edit(@NonNull NewSound.Edit edit) {
		int line = shownEditor().edit(edit);
		if (isCodeVisible()) {
			navigateToLine(line);
		}
	}

	/**
	 * As {@link #insertTexture}, to a sampler declared already; returns the
	 * line of its declaration, from 1, or 0.
	 */
	public int attachInput(@NonNull String statement,
			@NonNull String sampler, boolean sampling) {
		int line = shownEditor().attachInput(statement, sampler,
				sampling);
		if (line > 0) {
			navigateToLine(line);
		}
		return line;
	}

	public boolean isCodeVisible() {
		// Set aside behind the passes sheet it is still visible.
		return editor.getView().getVisibility() != View.GONE;
	}

	/**
	 * Whether code, or its page, is shown over the picture: not hidden
	 * with the code button and not covered. Its listener hears every change.
	 */
	public boolean isCodeShown() {
		return codeShown.shown();
	}

	/** The view of the code, in sight or not; null before there is one. */
	@Nullable
	public CodeView codeView() {
		return editor != null ? editor.getView() : null;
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
			view.setVisibility(covered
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
			if (!isUnderDrawer()) {
				focusCode();
			}
		}
	}

	/**
	 * Set the code aside while the passes sheet is open, so that the
	 * pictures are seen as they are and nothing is typed into what
	 * cannot be seen, or give it back: it fades out in 100 ms and back
	 * in 150 ms, at once without animations. Code that was typed into has
	 * the focus and the keyboard again then, and stays where it is while
	 * the keyboard is away: its room is held.
	 */
	@Override
	public void setAside(boolean aside, boolean animate) {
		View view = getView();
		if (view != null && aside && !codeShown.aside()) {
			typedBeforeAside = typedAsideLeft || editor.getView().isFocused();
			keyboardBeforeAside = typedAsideLeft || typedBeforeAside &&
					SoftKeyboard.takesRoom(view);
			if (keyboardBeforeAside) {
				SoftKeyboard.holdRoom(view);
			}
		}
		codeShown.setAside(aside);
		if (view == null) {
			return;
		}
		view.animate().cancel();
		if (aside) {
			SoftKeyboard.hide(getActivity(), view);
		} else if (view.getVisibility() == View.INVISIBLE) {
			view.setVisibility(View.VISIBLE);
		}
		if (!aside && typedBeforeAside) {
			typedBeforeAside = false;
			SoftKeyboard.refocus(editor.getView(), keyboardBeforeAside);
		} else if (!aside && !view.isInTouchMode() && !codeShown.hidden()) {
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

	/** The sheet the code was set aside for is back, or stays away. */
	public void forgetTypedAside() {
		typedAsideLeft = false;
	}

	public boolean toggleCode() {
		boolean visible = isCodeVisible();
		View code = editor.getView();
		if (visible) {
			// Before it goes, which takes the focus.
			refocusCode = code.isFocused();
		}
		code.setVisibility(visible ? View.GONE : View.VISIBLE);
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