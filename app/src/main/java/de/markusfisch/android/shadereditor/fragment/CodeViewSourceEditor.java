package de.markusfisch.android.shadereditor.fragment;

import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.view.WindowInsetsCompat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

import android.view.View;
import com.google.android.material.snackbar.Snackbar;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.AddUniform;
import de.markusfisch.android.shadereditor.editor.NewSound;
import de.markusfisch.android.shadereditor.editor.Analysis;
import de.markusfisch.android.shadereditor.editor.AttachInput;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.DimmedLines;
import de.markusfisch.android.shadereditor.editor.GreyNames;
import de.markusfisch.android.shadereditor.editor.EditCommands;
import de.markusfisch.android.shadereditor.editor.LineMarks;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.MarkdownTool;
import de.markusfisch.android.shadereditor.editor.NameFilter;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.opengl.UniformDef;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.project.ListWords;
import de.markusfisch.android.shadereditor.project.BuiltTrees;
import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.HostCompletion;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.ProjectParseResult;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.syntax.FunctionDoc;
import de.markusfisch.android.shadereditor.syntax.GlslCompletion;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.syntax.LexedLine;
import de.markusfisch.android.shadereditor.syntax.Style;
import de.markusfisch.android.shadereditor.syntax.Syntax;
import de.markusfisch.android.shadereditor.tree.ShaderTree;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.view.SystemBarMetrics;
import de.markusfisch.android.shadereditor.widget.DocsSheet;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.GoToSheet;
import de.markusfisch.android.shadereditor.widget.LookSheet;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.NameView;
import de.markusfisch.android.shadereditor.widget.SignatureView;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyJson;
import de.markusfisch.android.shadereditor.widget.ShaderToySource;

/**
 * The editor built on CodeView: one document, its colours and its line
 * marks, made again for every new text.
 */
final class CodeViewSourceEditor {
	// The edit of a text in which there was none.
	static final long NEVER = Long.MIN_VALUE / 2;
	/** What hears the editor. */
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
		 * characters of the word before the caret each repeats; signs
		 * says whether the signs of the language can follow.
		 */
		void onCompletions(@NonNull List<String> words, int position,
				boolean signs);

		/**
		 * Called with what puts in the ';' the last build misses in the
		 * line of the caret, and with null where it misses none.
		 */
		void onMissing(@Nullable Runnable insert);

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
		void onSignature(
				@Nullable SignatureView.Signature signature);

		/**
		 * Called with the name the caret rests in, moved there, not
		 * typed, as the strip shows it; with null when there is none.
		 */
		void onName(@Nullable NameView.Name name);

		/**
		 * Called to show file, a path of the project of the document
		 * shown, at line, from 1: where a name is declared.
		 */
		void onOpenFile(@NonNull String file, int line);

		/**
		 * Called when the caret was moved, not typed, onto a number of
		 * the code that can be tuned, with its text, and with null when
		 * it moves off it.
		 */
		void onTunable(@Nullable String number);

		/** Return whether what is shown can be tuned. */
		boolean canTune();

		/** Called once the text was read: what folds in it is known. */
		void onRead();
	}

	private static final String SELECTION = "code_view_selection";
	private static final Pattern TRAILING_WHITE_SPACE = Pattern.compile(
			"[\\t ]+$", Pattern.MULTILINE);
	private static final List<String> BUILTIN_UNIFORMS = new ArrayList<>();
	// A shader of the database is GLSL.
	private static final Syntax GLSL = GlslSyntax.INSTANCE;

	static {
		for (UniformDef uniform : UniformTable.BUILTINS) {
			BUILTIN_UNIFORMS.add(uniform.getName());
		}
		var named = new ArrayList<>(ListWords.LISTS);
		named.addAll(ListWords.SAMPLES);
		for (String name : named) {
			if (!BUILTIN_UNIFORMS.contains(name)) {
				BUILTIN_UNIFORMS.add(name);
			}
		}
		Collections.sort(BUILTIN_UNIFORMS);
	}

	@NonNull
	private final CodeView view;
	private final ValueRow values;
	private final Runnable editPaused = this::editPaused;
	// What the edits put in since the last analysis.
	private final ArrayList<Text> inserted = new ArrayList<>();
	private final Document.Listener documentListener = new Document.Listener() {
		@Override
		public void onChange(Document.Change change, Text before) {
			inserted.add(change.inserted());
		}

		@Override
		public void onUpdate() {
			updated();
		}

		@Override
		public void onRefused(String reason) {
			Message.show(view, R.string.text_too_large);
		}

		// What this screen did is undone by what is on it now.
		@Override
		public void onUndoLinked(Document.Link link) {
			if (link instanceof WordUses.Rename rename) {
				if (uses != null) {
					uses.undo(rename);
				}
			} else if (links != null) {
				links.undo(link);
			}
		}
	};
	@Nullable
	private Listener listener;
	private Document document;
	private static final int LARGE = 1_000_000;
	// The document of a file shown last.
	@Nullable
	private Document shownFile;
	// Told that no name of it is known, as this device has not the memory.
	@Nullable
	private Document givenUp;
	private LineStyles styles;
	private LineMarks marks;
	private DimmedLines dimmed;
	private GreyNames grey;
	// Says what Remove took out, with Undo, until the next edit.
	@Nullable
	private Snackbar removed;
	// The OpenGL ES major of the dimmed lines, and whether an edit made
	// some stale, which is asked about once the edit is done.
	private int language;
	private boolean staleLines;
	// Where the last build's trees place its errors, in the text it read.
	@Nullable
	private BuiltTrees.Located located;
	private Text builtText;
	private int revision;
	// While a change is made that starts no run: its maker runs it.
	private boolean withoutRun;
	// When an edit of the text shown last asked for a run.
	private long editedAt = NEVER;
	// The number the strip offers to tune, or null.
	@Nullable
	private String tunable;
	private int updateDelay = 400;
	private int inputType = -1;
	// The text converted from ShaderToy's form last.
	@Nullable
	private Text converting;
	// Whether ShaderToy's form is converted, which a file is only in
	// the library's root.
	private boolean convert = true;
	// Whether the listener was told that the text is ShaderToy's JSON.
	private boolean toldJson;
	@NonNull
	private List<ProjectDiagnostic> errors = Collections.emptyList();
	private final WordDocs docs;
	// Go to, Definition, Uses, Rename and the strip's keys are not in
	// release builds yet.
	private final boolean projectMode;
	// What the file shown sees of other files, and the words completion
	// offers besides the language's own: the names they declare, then
	// the app's uniforms, made again when those names change.
	@NonNull
	private Knowledge.Scope scope = Knowledge.Scope.NONE;
	@NonNull
	private List<String> outside = Collections.emptyList();
	@NonNull
	private List<String> extraWords = BUILTIN_UNIFORMS;
	// The call the strip shows, or null.
	@Nullable
	private SignatureView.Signature signature;
	// Where the name it calls is written.
	private int callAt;
	private final FileFixes fixes;
	// In project mode.
	@Nullable
	private final WordUses uses;
	// What waits for an analysis of the document's text now.
	private final List<WordUses.Analysed> analysedWaits = new ArrayList<>();
	@Nullable
	private final WordDefinition definition;
	// The Go to sheet shown last, or null.
	@Nullable
	private GoToSheet goTo;
	// The files a file of a folder names, or null.
	@Nullable
	private FileLinks links;
	// The list to show again once the file it was asked in shows, or null:
	// a turn may come before that.
	@Nullable
	private LookSheet.Origin again;
	// What was offered last in a line naming files, for which revision
	// and caret, or null.
	@Nullable
	private HostCompletion.Offer hostOffer;
	private int hostRevision;
	private int hostCaret;
	// Whether the caret was in a path of a line naming files.
	private boolean inPath;
	// The revision and caret complete saw last, and whether the last
	// update between them was an edit: while the caret only moves, a
	// path it rests in is shown, while typing it is completed.
	private int seenRevision = -1;
	private int seenCaret = -1;
	private boolean typing;

	CodeViewSourceEditor(@NonNull CodeView view) {
		this.view = view;
		// The screen keeps it clear of the system bars and the keyboard;
		// it keeps its text out of the cutout beside them.
		view.setOnApplyWindowInsetsListener((v, insets) -> {
			Insets cutout = SystemBarMetrics.cutoutBesideBars(
					WindowInsetsCompat.toWindowInsetsCompat(insets, v));
			v.onApplyWindowInsets(new WindowInsetsCompat.Builder()
					.setInsets(WindowInsetsCompat.Type.systemBars(), cutout)
					.build().toWindowInsets());
			return insets;
		});
		values = new ValueRow(view);
		view.setAnalysisListener(this::analysed);
		projectMode = view.getResources().getBoolean(R.bool.project_mode);
		docs = new WordDocs(view, new WordDocs.Host() {
			@NonNull
			@Override
			public Knowledge declared() {
				return view.getAnalysis().knowledge();
			}

			@NonNull
			@Override
			public Knowledge.Scope scope() {
				return scope;
			}

			@Override
			public int offset() {
				return document.selection().start();
			}

			@Nullable
			@Override
			public List<Knowledge.Symbol> field(@NonNull String word) {
				return GlslSyntax.field(view.getAnalysis().reading(),
						offset(), word, scope);
			}

			@Override
			public int at(@NonNull String word) {
				Document.Selection selection = document.selection();
				Text text = document.text();
				int start = selection.start();
				int n = text.lineOf(start);
				int lineStart = text.lineStart(n);
				if (word.equals(nameAt(styles.runs(n).line(),
						start - lineStart, lineStart)) &&
						(selection.isEmpty() || word.equals(text.substring(
								start, selection.end())))) {
					return start;
				}
				return signature != null &&
						word.equals(signature.name()) ? callAt : -1;
			}

			@Override
			public void definition(@NonNull String word, int offset) {
				again = null;
				definition.go(word, offset);
			}

			@Nullable
			@Override
			public Runnable value(int offset) {
				return offersValue(offset)
						? () -> askValue(offset)
						: null;
			}

			// The call the caret is in can be shown now.
			@Override
			public void onDocsRead() {
				complete();
			}

			@Override
			public void addUniforms(@NonNull List<String> statements) {
				addMarked(statements);
			}

			@Override
			public void uses(@NonNull String word, @Nullable String file,
					int at, boolean keyboard, boolean rename) {
				again = null;
				uses.show(word, file, at, keyboard, rename);
			}
		}, projectMode);
		FileFixes.Host fileHost = new FileFixes.Host() {
			@Nullable
			@Override
			public FileLinks links() {
				return links;
			}

			@Nullable
			@Override
			public Said said(@NonNull String message) {
				return view.said(message);
			}

			@NonNull
			@Override
			public Document document() {
				return document;
			}
		};
		fixes = new FileFixes(view.getContext(), fileHost,
				new WholeFileFixes(view.getContext(), fileHost,
						new HintFix(docs)));
		if (projectMode) {
			WordUses.Host host = new WordUses.Host() {
				@Nullable
				@Override
				public FileLinks links() {
					return links;
				}

				@NonNull
				@Override
				public Document document() {
					return document;
				}

				@Nullable
				@Override
				public Knowledge known() {
					Analysis analysis = view.getAnalysis();
					return analysis.revision() == document.revision()
							? analysis.knowledge() : null;
				}

				@Override
				public void jump(@Nullable String file, int line,
						int column, @Nullable LookSheet.Origin from) {
					CodeViewSourceEditor.this.jump(file, line, column, from);
				}

				@Override
				public void look(@NonNull String file, int line, int column,
						@Nullable String note,
						@Nullable LookSheet.Origin from) {
					links.look(ProjectPath.of(file), line, column, note,
							from);
				}

				@Override
				public boolean unused(int offset) {
					return grey.at(offset >= 0 ? offset
							: document.selection().start()) != null;
				}

				@Override
				public void refocus(boolean keyboard) {
					docs.refocus(keyboard);
				}

				// As a pause in typing does, now.
				@Override
				public void run() {
					view.removeCallbacks(editPaused);
					editPaused();
				}

				@Override
				public void whenAnalysed(@NonNull WordUses.Analysed then) {
					Analysis analysis = view.getAnalysis();
					if (analysis.revision() == document.revision()) {
						then.run(analysis);
					} else {
						analysedWaits.add(then);
					}
				}

				@Override
				public void onAnalysisThread(@NonNull Runnable task) {
					view.onAnalysisThread(task);
				}
			};
			uses = new WordUses(view, host);
			definition = new WordDefinition(view, host, docs);
		} else {
			uses = null;
			definition = null;
		}
		show(new Document(Text.EMPTY), GLSL);
	}

	/** Return the view that shows the text and takes the keyboard. */
	@NonNull
	public CodeView getView() {
		return view;
	}

	/** Return the height of one line of the text, in pixels. */
	public int getLineHeight() {
		return view.getLineHeight();
	}

	public void setListener(@NonNull Listener listener) {
		this.listener = listener;
	}

	/** Return the text as it is. */
	@NonNull
	public String getText() {
		return document.text().toString();
	}

	/**
	 * Return the text without white space at the ends of its lines:
	 * what is saved, run and shared.
	 */
	@NonNull
	public String getCleanText() {
		return TRAILING_WHITE_SPACE.matcher(getText()).replaceAll("");
	}

	/**
	 * Whether it shows a file, which its project keeps, of a text too
	 * long to be copied on the main thread.
	 */
	public boolean isLargeFile() {
		return shownFile == document && document.text().length() > LARGE;
	}

	/** Show text in place of the old one, without history and errors. */
	public void setText(@NonNull Document text) {
		show(text, GLSL);
		view.setVersion(scope.version());
		convert = true;
		inserted.add(document.text());
		if (listener != null) {
			listener.onTextModified();
			listener.onEditPaused(pausedText());
		}
	}

	/**
	 * Show document itself, with its selection and undo history, in
	 * place of the text shown, without telling the listener: showing it
	 * is no edit. Edits go into document from then on. syntax is how
	 * the language of its file is coloured, completed and indented.
	 *
	 * @param scope     what the file sees of other files: the names
	 *                  they declare complete here
	 * @param scroll    what getDocumentState returned when it was shown
	 *                  before, or null
	 * @param shaderToy whether text the user puts in that defines
	 *                  mainImage and no main is converted from
	 *                  ShaderToy's form, as the text of a shader of the
	 *                  database is
	 */
	public void showDocument(@NonNull Document document,
			@NonNull Syntax syntax, @NonNull Knowledge.Scope scope,
			@Nullable int[] scroll, boolean shaderToy) {
		show(document, syntax);
		shownFile = document;
		this.scope = scope;
		view.setVersion(scope.version());
		if (uses != null) {
			showAgain();
		}
		// The text as it is now is not the user's doing: only what is
		// put in after is converted.
		converting = shaderToy ? document.text() : null;
		convert = shaderToy;
		if (scroll != null) {
			view.restoreScroll(scroll);
		} else {
			view.bringCaretIntoView();
		}
	}

	/** The document shown is of another language now. */
	public void setSyntax(@NonNull Syntax syntax) {
		LineStyles before = styles;
		styles = new LineStyles(document, syntax, LineStyles.BUDGET);
		styles.setDimmed(dimmed);
		styles.setGrey(grey);
		dressFor(syntax);
		view.setStyles(styles);
		view.setRowFix(syntax == GLSL ? fixes : null);
		before.close();
		offerTuning(false);
		complete();
	}

	// GLSL's words, in GLSL only.
	private void dressFor(@NonNull Syntax syntax) {
		view.setLookUp(syntax == GLSL ? docs : null);
		view.setToLibrary(syntax == GLSL ? toLibrary : null);
		view.setNames(syntax == GLSL ? names : null);
		view.setLineLink(syntax == GLSL ? lineLink : null);
	}

	/** Run shown once what showDocument will show is made: CodeView.prepare. */
	public void prepare(@NonNull Document document, @NonNull Syntax syntax,
			@Nullable int[] scroll, int line, @NonNull Runnable shown) {
		view.prepare(document, syntax, scroll, line, shown);
	}

	// What is in the document now is as it was written; only what is
	// put in from here on is converted.
	public void setShaderToy(boolean shaderToy) {
		if (shaderToy != convert) {
			converting = shaderToy ? document.text() : null;
			convert = shaderToy;
		}
	}

	/**
	 * Return where the view is in the document shown, see
	 * CodeView.scroll(), besides what the document keeps itself.
	 */
	@NonNull
	public int[] getDocumentState() {
		return view.scroll();
	}

	// What is kept in memory over a rotation: the history, and the list of
	// Uses or of definitions shown, or null.
	private record Retained(@NonNull Document.History history,
			@Nullable LookSheet.Origin listed) {
	}

	@Nullable
	private LookSheet.Origin listed() {
		LookSheet.Origin kept = again != null ? again : uses.kept();
		return kept != null ? kept : definition.kept();
	}

	/** Show the list of from again, once the file it was asked in shows. */
	public void again(@NonNull LookSheet.Origin from) {
		again = from;
		showAgain();
	}

	private void showAgain() {
		LookSheet.Origin from = again;
		if (from == null || from.asking() != document) {
			return;
		}
		// Once the file links know the file shown too.
		view.post(() -> {
			// Not when asked anew, or gone with the screen.
			if (again == from) {
				again = null;
				if (!uses.again(from)) {
					definition.again(from);
				}
			}
		});
	}

	/**
	 * Return what is kept in memory over a configuration change besides
	 * the text, such as the undo history, or null.
	 */
	@Nullable
	public Object getRetainedState() {
		return new Retained(document.history(),
				uses != null ? listed() : null);
	}

	/**
	 * Put what is restored after the process ended besides the text into
	 * state; never the text, which can be too large for it.
	 */
	public void saveInstanceState(@NonNull Bundle state) {
		Document.Selection selection = document.selection();
		state.putIntArray(SELECTION, new int[]{selection.anchor(),
				selection.head()});
	}

	/**
	 * Show the text the editor showed before its view was made again,
	 * keeping the undo history.
	 *
	 * @param retained what getRetainedState returned then, if still in
	 *                 memory
	 * @param state    the saved instance state, if any
	 */
	public void restoreText(@NonNull String text, @Nullable Object retained,
			@Nullable Bundle state) {
		Document restored = new Document(Text.of(text));
		int[] selection = state != null ? state.getIntArray(SELECTION) : null;
		int length = restored.text().length();
		if (retained instanceof Retained kept && uses != null) {
			again = kept.listed();
		}
		if (!(retained instanceof Retained kept &&
				restored.restore(kept.history())) &&
				selection != null && selection.length == 2 &&
				selection[0] >= 0 && selection[0] <= length &&
				selection[1] >= 0 && selection[1] <= length) {
			restored.select(selection[0], selection[1]);
		}
		show(restored, GLSL);
		convert = true;
		inserted.add(document.text());
		view.bringCaretIntoView();
	}

	/** Replace the selection by text. */
	private void insert(@NonNull CharSequence text) {
		Document.Selection selection = document.selection();
		int start = selection.start();
		int end = selection.end();
		document.replace(start, end,
				document.incoming(start, end, Text.of(text)));
		view.bringCaretIntoView();
	}

	/**
	 * Put in a word offered last, of which typed characters are typed
	 * already before the caret.
	 */
	public void complete(@NonNull String word, int typed) {
		if (view.drops()) {
			return;
		}
		HostCompletion.Offer offer = hostOffer;
		HostCompletion.Choice choice = offer != null &&
				hostRevision == document.revision() &&
				hostCaret == document.selection().head() &&
				document.selection().isEmpty()
				? offer.choice(word)
				: null;
		if (choice == null) {
			Document.Selection at = document.selection();
			if (typed == 0 && word.length() == 1) {
				// A key of the strip is typed, as one of the keyboard, but
				// an opening bracket goes around a selection.
				if (!new EditCommands(document).wrap(word)) {
					document.type(at.start(), at.end(), Text.of(word));
				}
				view.bringCaretIntoView();
			} else if (new EditCommands(document).complete(word, typed)) {
				view.bringCaretIntoView();
			} else {
				insert(word.substring(Math.min(typed, word.length())));
			}
			return;
		}
		int lineStart = document.text().lineStart(
				document.text().lineOf(hostCaret));
		document.beginBatch();
		document.replace(lineStart + choice.start(),
				lineStart + choice.end(), Text.of(choice.text()));
		document.select(lineStart + choice.caret(),
				lineStart + choice.caret());
		document.endBatch();
		view.bringCaretIntoView();
	}

	/** Move the functions selected into a library, or not when null. */
	public void setToLibrary(@Nullable Runnable toLibrary) {
		this.toLibrary = toLibrary;
		view.setToLibrary(styles != null && styles.syntax() == GLSL
				? toLibrary : null);
	}

	/** Complete the lines that name files from links, or not when null. */
	public void setFileLinks(@Nullable FileLinks links) {
		if (this.links != null) {
			this.links.point(null, 0);
			this.links.setListener(null);
		}
		this.links = links;
		hostOffer = null;
		if (links != null) {
			// A folder listed may name the file a missing one is near.
			links.setListener(() -> {
				complete();
				view.fixesChanged();
				view.tellComment();
			});
		}
		view.setTargets(() -> {
			List<String> targets = new ArrayList<>(links != null
					? links.targets() : List.of());
			targets.add(MarkdownTool.ADDRESS);
			return targets;
		});
		view.fixesChanged();
	}

	/** The names in the code, for what is done with the one selected. */
	@NonNull
	public CodeView.Names names() {
		return names;
	}

	/** Do what the Tab key does, for a Tab key on the screen. */
	public void tab() {
		view.tab();
	}

	/** Add a uniform statement, in place of one of the same uniform. */
	public void addUniform(@NonNull String statement) {
		AddUniform.apply(document, statement);
		view.bringCaretIntoView();
	}

	/**
	 * Attach the input statement adds to sampler, which the text declares:
	 * returns its line, from 1, or 0 where that cannot be. With sampling it
	 * is read as statement says, also where it had an input.
	 */
	public int attachInput(@NonNull String statement,
			@NonNull String sampler, boolean sampling) {
		AttachInput.Edit edit = AttachInput.edit(document.text().toString(),
				sampler, statement, sampling);
		if (edit == null || !document.replace(edit.start(), edit.end(),
				Text.of(edit.text()))) {
			return 0;
		}
		return document.text().lineOf(edit.declaration()) + 1;
	}

	/** Make edit, and return the line it is in, from 1. */
	public int edit(@NonNull NewSound.Edit edit) {
		document.replace(edit.start(), edit.end(), Text.of(edit.text()));
		// An added line begins or ends with a line break.
		int at = edit.start() + (edit.text().startsWith("\n") ? 1 : 0);
		return document.text().lineOf(at) + 1;
	}

	// Adds statements as Add uniform does, for a fix, as one undo step:
	// marks their lines until the next edit and says where they went.
	private void addMarked(@NonNull List<String> statements) {
		int[] at = AddUniform.apply(document, statements);
		int[] lines = new int[at.length];
		List<String> added = new ArrayList<>();
		List<String> numbers = new ArrayList<>();
		for (int i = 0; i < at.length; ++i) {
			lines[i] = document.text().lineOf(at[i]);
			String statement = statements.get(i);
			added.add(statement.substring(0, statement.length() - 1));
			numbers.add(String.valueOf(lines[i] + 1));
		}
		view.markLines(lines);
		android.content.res.Resources res = view.getResources();
		String and = res.getString(R.string.a11y_list_and);
		view.announceForAccessibility(lines.length == 1
				? res.getString(R.string.a11y_added_uniform, added.get(0),
				lines[0] + 1)
				: res.getString(R.string.a11y_added_uniforms,
				WordDocs.joinAnd(added, and),
				WordDocs.joinAnd(numbers, and)));
	}

	/** Return whether lookUp explains word. */
	public boolean hasDocs(@NonNull String word) {
		return styles.syntax() == GLSL && docs.has(word);
	}

	/** Explain word, if it can. */
	public void lookUp(@NonNull String word) {
		if (hasDocs(word)) {
			docs.lookUp(word);
		}
	}

	void lookUp(@NonNull DocsSheet.Content content) {
		docs.show(content);
	}

	// Go to comes with Definition: in project mode, in GLSL.
	public boolean canGoTo() {
		return projectMode && styles.syntax() == GLSL;
	}

	/**
	 * List the declarations of the file and of the files it includes,
	 * and go to the one chosen, or to a line.
	 */
	public void goTo() {
		if (!canGoTo()) {
			return;
		}
		Text text = document.text();
		String file = links != null ? links.file().toString() : "";
		String folder = file.substring(0, file.lastIndexOf('/') + 1);
		Context context = view.getContext();
		goTo = new GoToSheet(context, GoToSheet.outline(
				view.getAnalysis().knowledge(), text, scope, folder,
				context.getString(R.string.go_to_functions),
				context.getString(R.string.go_to_values),
				context.getString(R.string.go_to_types)),
				folder, text, ShaderEditorApp.preferences.getFont(),
				row -> jump(row.file(), row.line() + 1));
		goTo.show();
	}

	// Goes to line, from 1, or where the caret is for 0, of file, a path
	// of the project, or of the file shown for null, as Open does: the
	// strip's key leads back.
	private void jump(@Nullable String file, int line) {
		jump(file, line, -1, null);
	}

	// As above, with the caret at column, from 0, of the line, as above
	// for -1; the key back leads to the list from too.
	private void jump(@Nullable String file, int line, int column,
			@Nullable LookSheet.Origin from) {
		ProjectParseResult<ProjectPath> path = file != null
				? ProjectPath.parse(file)
				: null;
		if (links != null && (path == null || path.isSuccess())) {
			links.open(path != null ? path.value() : links.file(),
					Math.max(0, line), column, from);
		} else if (file == null) {
			navigateTo(line, column);
		} else if (listener != null) {
			listener.onOpenFile(file, line);
		}
	}

	/** Put the caret at the start of line, from 1, unless it is in it. */
	public void navigateToLine(int line) {
		navigateTo(line, -1);
	}

	/**
	 * Put the caret at column, from 0, of line, from 1, as above for -1,
	 * at the start of the wave of its error for EditorFragment.AT_ERROR.
	 */
	public void navigateTo(int line, int column) {
		// The message chosen, which can stand below its wave.
		int chosen = column == EditorFragment.AT_ERROR ? line - 1 : -1;
		int[] wave = chosen > -1 ? marks.waveOf(chosen) : null;
		if (wave != null) {
			line = wave[0] + 1;
			column = wave[1];
		} else if (column == EditorFragment.AT_ERROR) {
			column = -1;
		}
		Text text = document.text();
		if (line < 1 || line > text.lineCount()) {
			return;
		}
		int start = text.lineStart(line - 1);
		int end = start + text.line(line - 1).length();
		Document.Selection selection = document.selection();
		view.jumping();
		if (column > -1) {
			int at = text.offsetOf(line - 1, column);
			document.select(at, at);
		} else if (selection.start() < start || selection.end() > end) {
			document.select(start, start);
		}
		view.openRow(chosen);
		view.jumped();
	}

	@NonNull
	public List<ProjectDiagnostic> getErrors() {
		return errors;
	}

	/** Remember errors; markErrors marks their lines. */
	public void setErrors(@NonNull List<ProjectDiagnostic> errors) {
		this.errors = errors;
	}

	/** See LineMarks.awaits. */
	public void awaitsWarnings(boolean warnings) {
		marks.awaits(warnings);
	}

	/** Mark the lines of the errors last set, and no others. */
	public void markErrors() {
		marks.set(document.revision(), errors);
		// The first error, if the compiler of the build reported it, and
		// what its row says a compile showed, where the trees place them.
		for (ProjectDiagnostic error : errors) {
			if (error.severity() == ProjectDiagnostic.Severity.ERROR) {
				BuiltTrees.Place at = error.fromCompiler() ? placed(error) : null;
				if (at != null) {
					marks.locate(error.line() - 1, at.line(), at.start(), at.end());
				}
				break;
			}
		}
		int hint = errors.isEmpty() ? -1 : marks.hintFor(errors.get(0).line() - 1);
		BuiltTrees.Place place = hint >= 0 ? placed(errors.get(1)) : null;
		if (place != null && place.line() == hint &&
				!errors.get(1).isOpenBrace()) {
			marks.placeHint(errors.get(1).isMissingSemicolon() ? place.end()
					: place.start());
		}
		view.marksChanged();
		offerSemicolon();
	}

	// Where the trees of the build place what it reported: only in the
	// text the build read, and where the line as shown up to the place
	// is the line it compiled (a pasted BOM is not).
	@Nullable
	private BuiltTrees.Place placed(@NonNull ProjectDiagnostic diagnostic) {
		BuiltTrees.Place at = located != null && document.text() == builtText
				? located.at(diagnostic) : null;
		return at != null && document.text().line(at.line())
				.regionMatches(0, at.code(), 0, at.end()) ? at : null;
	}

	/**
	 * Take the lines of the file shown that the last build does not
	 * compile on a context of this language, as of text, the text it read;
	 * null for off forgets them. located places the errors of the build
	 * in text.
	 */
	public void setBuilt(@Nullable List<Integer> off, @Nullable Text text,
			int language, @Nullable BuiltTrees.Located located) {
		this.located = located;
		builtText = text;
		boolean set = off != null && text != null && dimmed.set(text, off);
		if (!set) {
			dimmed.clear();
		}
		this.language = language;
		view.invalidate();
	}

	/** Take the names of the file shown that nothing uses, as of text. */
	public void setUnused(@NonNull Text text,
			@NonNull List<BuiltTrees.Unused> names) {
		List<GreyNames.Name> found = new ArrayList<>();
		for (BuiltTrees.Unused name : names) {
			BuiltTrees.Place at = name.at();
			// As in placed: not behind a pasted BOM.
			if (text.line(at.line()).regionMatches(0, at.code(), 0, at.end())) {
				found.add(new GreyNames.Name(at.code().substring(at.start(),
						at.end()), text.lineStart(at.line()) + at.start(),
						name.from(), name.to(), false));
			}
		}
		grey.set(text, found);
		view.invalidate();
		complete();
	}

	/** The user ran the text: what is unused in the caret's line shows. */
	public void done() {
		if (grey.done()) {
			view.invalidate();
			complete();
		}
	}

	// The unused name at the caret that can be taken out, or null.
	@Nullable
	private GreyNames.Name removable() {
		return grey.removable(document.selection().head());
	}

	// Nothing where it cannot go anymore.
	private void removeUnused() {
		GreyNames.Name name = removable();
		Document edited = document;
		if (name == null || view.drops() ||
				!edited.replace(name.from(), name.to(), Text.EMPTY)) {
			return;
		}
		view.bringCaretIntoView();
		removed = Message.make(view, view.getContext().getString(
				R.string.unused_removed, name.word()), Snackbar.LENGTH_LONG)
				.setAction(R.string.undo, v -> {
					if (document == edited) {
						undo();
					}
				});
		Message.keepClear(removed, view, bottom -> {
			// The tuning bar's cover is its own.
			View tuning = view.getRootView().findViewById(R.id.tuning_bar);
			if (tuning == null || !tuning.isShown()) {
				view.setCover(bottom);
			}
		});
		Message.hold(removed);
	}

	// Its Undo would take back another edit.
	private void dismissRemoved() {
		if (removed != null) {
			Message.dismiss(removed);
			removed = null;
		}
	}

	/**
	 * The last build no longer holds for the other files it read:
	 * forget where it placed errors; the lines it did not compile stay
	 * until the project tells them for the files as they are now.
	 */
	public void forgetBuilt() {
		located = null;
		builtText = null;
		grey.unsure();
		if (dimmed.allStale()) {
			askOff();
		}
	}

	// Asks what the files as they are now leave off, after the edit, as
	// the project counts it then; the answer counts only for the same
	// text. The stale lines stay as they are until then.
	private void askOff() {
		staleLines = false;
		DimmedLines lines = dimmed;
		Text text = document.text();
		if (!scope.off(language, off -> {
			if (dimmed == lines && lines.answer(text, off)) {
				view.invalidate();
			}
		})) {
			lines.clear();
		}
	}

	/** Return the fixes the row of the line of error, of those last set, offers. */
	@NonNull
	public List<CodeView.Fix> fixes(@NonNull ProjectDiagnostic error) {
		// By the message: an error on its line leaves it no row.
		if (error.severity() == ProjectDiagnostic.Severity.WARNING) {
			return fixes.ofWarning(error.message());
		}
		int line = marks.lineOf(error.line() - 1, error.message());
		return line >= 0 ? view.fixesOf(line) : List.of();
	}

	/**
	 * Apply fix index of fixes(error). Returns whether it only mended the
	 * text of a warning, so that the list of errors stays for the others.
	 */
	public boolean applyFix(@NonNull ProjectDiagnostic error, int index) {
		if (error.severity() == ProjectDiagnostic.Severity.WARNING) {
			return fixes.applyToWarning(error.message(), index);
		}
		int line = marks.lineOf(error.line() - 1, error.message());
		if (line >= 0) {
			view.applyFixOf(line, index);
		}
		return false;
	}

	public boolean canUndo() {
		return document.canUndo();
	}

	public void undo() {
		if (view.drops()) {
			return;
		}
		view.tell(R.string.a11y_undone, document::undo);
		view.bringCaretIntoView();
	}

	public boolean canRedo() {
		return document.canRedo();
	}

	public void redo() {
		if (view.drops()) {
			return;
		}
		view.tell(R.string.a11y_redone, document::redo);
		view.bringCaretIntoView();
	}

	public void setShowLineNumbers(boolean show) {
		view.setShowLineNumbers(show);
	}

	/**
	 * Apply the settings of the editor's appearance and behaviour, after
	 * they may have changed.
	 */
	public void applySettings(@NonNull Preferences preferences) {
		updateDelay = preferences.getUpdateDelay();
		view.applyAppearance(preferences);
		view.setTabIndents(preferences.useTabForIndent());
		int type = preferences.hideNativeSuggestions()
				? CodeView.INPUT_TYPE_NO_SUGGESTIONS
				: CodeView.INPUT_TYPE_TEXT;
		if (type != inputType) {
			inputType = type;
			view.setInputType(type);
		}
	}

	/** Called when the view goes; the editor is not used after it. */
	public void destroy() {
		view.removeCallbacks(editPaused);
		// Its sheets go with the screen, once what they show is kept: a
		// sheet left showing over a rotation leaks the screen.
		docs.close();
		if (uses != null) {
			again = null;
			uses.close();
			definition.close();
		}
		if (goTo != null) {
			goTo.close();
		}
		// A file's document outlives this screen.
		release();
	}

	private void show(@NonNull Document document, @NonNull Syntax syntax) {
		view.removeCallbacks(editPaused);
		if (this.document != null) {
			release();
		}
		if (uses != null) {
			uses.leave(document);
		}
		this.document = document;
		inserted.clear();
		analysedWaits.clear();
		revision = document.revision();
		seenRevision = -1;
		typing = false;
		editedAt = NEVER;
		errors = Collections.emptyList();
		// The name of the file before is not under the caret.
		if (listener != null) {
			listener.onName(null);
		}
		styles = new LineStyles(document, syntax, LineStyles.BUDGET);
		dressFor(syntax);
		marks = new LineMarks(document);
		staleLines = false;
		dimmed = new DimmedLines(document, () -> staleLines = true);
		styles.setDimmed(dimmed);
		grey = new GreyNames(document);
		styles.setGrey(grey);
		view.setDocument(document, styles, marks);
		view.setRowFix(syntax == GLSL ? fixes : null);
		document.addListener(documentListener);
		// A file's document keeps its caret: a tap where it already is
		// moves nothing, so its number is offered now.
		offerTuning(false);
		// JSON that is there when a file is opened is not put in.
		toldJson = beginsAsJson();
	}

	void setValueSource(@Nullable ValueSource source) {
		values.setSource(source);
	}

	// Of the text that runs alone: its lines are the build's.
	private boolean offersValue(int offset) {
		return values.offered(document, offset) && builtText != null &&
				document.text() == builtText;
	}

	private void askValue(int offset) {
		if (offersValue(offset)) {
			// The handles of a long press would lie over the value.
			var selection = document.selection();
			if (!selection.isEmpty()) {
				document.select(selection.head(), selection.head());
			}
			values.ask(document, offset);
		}
	}

	private void release() {
		values.close();
		// An analysis may still end after this: it asks nobody.
		scope.close();
		scope = Knowledge.Scope.NONE;
		document.removeListener(documentListener);
		styles.close();
		marks.close();
		dimmed.close();
		grey.close();
		dismissRemoved();
	}

	private void updated() {
		values.updated(document);
		if (staleLines) {
			askOff();
		}
		if (grey.reveal()) {
			view.invalidate();
		}
		boolean edited = document.revision() != revision;
		// The number to tune first: the strip shows it, not the call.
		offerTuning(edited);
		complete();
		if (!edited) {
			return;
		}
		dismissRemoved();
		revision = document.revision();
		if (listener != null) {
			listener.onTextModified();
		}
		if (withoutRun) {
			return;
		}
		editedAt = SystemClock.uptimeMillis();
		view.removeCallbacks(editPaused);
		view.postDelayed(editPaused, updateDelay);
	}

	/**
	 * When the text shown was last edited so that it runs after a pause,
	 * in uptime milliseconds; NEVER for a text just shown.
	 */
	public long editedAt() {
		return editedAt;
	}

	/**
	 * Make edit, a change of the text that is not the user's typing and
	 * starts no run of its own: the one who makes it runs it.
	 */
	public void withoutRun(@NonNull Runnable edit) {
		withoutRun = true;
		try {
			edit.run();
		} finally {
			withoutRun = false;
		}
	}

	/**
	 * Return the lexer state line of the text starts in, as the editor
	 * keeps it for its colours, or -1 when it keeps none.
	 */
	public int lineState(int line) {
		return styles != null && styles.syntax() == GLSL &&
				line < document.text().lineCount()
				? styles.state(line)
				: -1;
	}

	// The strip offers to tune the number the caret was moved onto, or
	// that an edit other than typing left it on, such as Undo or the
	// bar's Done, by the tokens of the caret's line only; typing offers
	// nothing.
	private void offerTuning(boolean edited) {
		String number = null;
		Document.Selection selection = document.selection();
		if (!(edited && document.isTyping()) && listener != null &&
				listener.canTune() && styles.syntax() == GLSL &&
				selection.isEmpty()) {
			Text text = document.text();
			int caret = selection.head();
			int n = text.lineOf(caret);
			LexedLine line = styles.runs(n).line();
			int column = caret - text.lineStart(n);
			boolean onNumber = false;
			for (int i = 0, size = line.size(); i < size; ++i) {
				onNumber |= line.style(i) == Style.NUMBER &&
						line.start(i) <= column && column <= line.end(i);
			}
			// The number as the bar tunes it, with the minus that
			// belongs to it, from the caret's line alone; on a directive
			// line only a #define's, not one the host reads, such as
			// #pragma se.
			de.markusfisch.android.shadereditor.tuning.TunedPlace place =
					onNumber
							? de.markusfisch.android.shadereditor.tuning
							.TunedPlace.at(line.text(), column)
							: null;
			number = place != null ? place.literalWithSign() : null;
		}
		if (listener != null && !java.util.Objects.equals(number, tunable)) {
			tunable = number;
			listener.onTunable(number);
		}
	}

	// Only of the text now.
	private void analysed(@NonNull Analysis analysis) {
		if (analysis.isGivenUp() && document != givenUp) {
			givenUp = document;
			Message.show(view, R.string.names_too_large);
		}
		List<WordUses.Analysed> waiting = new ArrayList<>(analysedWaits);
		analysedWaits.clear();
		for (WordUses.Analysed then : waiting) {
			then.run(analysis);
		}
		if (listener != null) {
			listener.onRead();
		}
		complete();
		// What other files declare follows the text as the analysis does.
		scope.read(() -> {
			view.setVersion(scope.version());
			complete();
		});
		// Only if an edit put its mainImage() in (#122): the text is copied
		// for it.
		if (convert && !inserted.isEmpty() &&
				isShaderToySource(analysis.knowledge())) {
			String source = getText();
			// Not again after the conversion was undone.
			Text now = document.text();
			String converted = now == converting || converting != null &&
					source.equals(converting.toString())
					? null
					: ShaderToySource.convert(document, source, inserted,
					projectMode);
			if (converted != null) {
				converting = now;
				view.bringCaretIntoView();
			}
		}
		// Used up also when nothing was converted.
		inserted.clear();
		tellShaderToyJson();
	}

	// A shader from ShaderToy as JSON begins as JSON does, below any
	// comments, which no shader does: only then is the whole text looked
	// at. Told once, when the text
	// becomes it.
	private void tellShaderToyJson() {
		String json = convert && listener != null && beginsAsJson()
				? getText()
				: null;
		boolean isJson = json != null && ShaderToyJson.recognizes(json);
		if (isJson && !toldJson) {
			listener.onShaderToyShader(json);
		}
		toldJson = isJson;
	}

	private boolean beginsAsJson() {
		Text text = document.text();
		// Only as much as the comments on top take is copied.
		for (int length = 64; ; length *= 2) {
			String head = text.substring(0, Math.min(text.length(), length));
			int at = ShaderToyJson.start(head);
			// A "/" at the cut may begin one more comment.
			if (head.length() == text.length() || at < head.length() &&
					!(at == head.length() - 1 && head.charAt(at) == '/')) {
				return at < head.length() &&
						(head.charAt(at) == '{' || head.charAt(at) == '[');
			}
		}
	}

	// Offers the completions for the caret, from its line and the last
	// analysis; nothing while text is selected.
	private void complete() {
		Document.Selection selection = document.selection();
		if (listener == null) {
			return;
		}
		if (links != null) {
			links.offerLibrary(false);
		}
		offerSemicolon();
		if (!selection.isEmpty()) {
			signature(-1, 0);
			point(null);
			listener.onName(null);
			// The keys, whose Tab indents the lines selected.
			if (projectMode && styles.syntax() == GLSL) {
				listener.onCompletions(GlslCompletion.KEYS, 0, true);
			}
			return;
		}
		Text text = document.text();
		int caret = selection.head();
		if (document.revision() != seenRevision) {
			typing = seenRevision >= 0;
		} else if (caret != seenCaret) {
			typing = false;
		}
		seenRevision = document.revision();
		seenCaret = caret;
		int n = text.lineOf(caret);
		int lineStart = text.lineStart(n);
		Analysis analysis = view.getAnalysis();
		Knowledge known = analysis.knowledge();
		LexedLine line = styles.runs(n).line();
		int column = caret - lineStart;
		if (completeHostLine(line, column, caret)) {
			listener.onName(null);
			return;
		}
		NameView.Name name = !typing && analysis.revision() ==
				document.revision() ? name(line, column, lineStart) : null;
		listener.onName(name);
		if (name != null) {
			signature(-1, 0);
			// Behind the name the keys wait, not the completions of
			// before, which would show for a moment when it goes.
			listener.onCompletions(GlslCompletion.KEYS, 0, true);
			return;
		}
		// Functions with their parenthesis, unless one follows already.
		boolean parentheses = styles.syntax() == GLSL &&
				(column == line.text().length() ||
						line.text().charAt(column) != '(');
		int alike = view.getAnalysedAlike();
		styles.syntax().complete(line, column, lineStart, known,
				analysis.reading(), alike, extraWords(), scope,
				(words, position) -> {
					// The call shows behind the keys, not behind words,
					// nor on a number, which offers to tune it instead:
					// one thing at the end of the strip.
					signature(words == GlslCompletion.KEYS && tunable == null
							? n : -1, column);
					// What stands behind a "." is a member, no call.
					int before = column - position - 1;
					// The keys go as they are: the strip knows them.
					listener.onCompletions(words != GlslCompletion.KEYS &&
							parentheses && (before < 0 ||
							line.text().charAt(before) != '.')
							? GlslCompletion.withParentheses(words,
									analysis.reading(), GlslCompletion.place(
											caret - position, alike), scope)
							: words, position, true);
				});
	}

	// As the row of the error, while the caret is in its line.
	private void offerSemicolon() {
		if (listener == null) {
			return;
		}
		Text text = document.text();
		int caret = text.lineOf(document.selection().head());
		int line = marks.hintFor(caret) >= 0 ? caret : -1;
		// The row stands under the line the compiler named, which can be
		// the one below.
		for (int next = caret + 1; line < 0 && next < Math.min(
				text.lineCount(), caret + 2); ++next) {
			line = marks.hintFor(next) == caret ? next : -1;
		}
		int at = line;
		listener.onMissing(at < 0 || marks.hintColumn() < 0 ||
				marks.hintChanged() ||
				!marks.hint().isMissingSemicolon() ? null : () -> view.applyFixOf(at, 0));
	}

	// The name the caret at column of line, which starts at lineStart,
	// rests in, as the strip shows it, or null: in GLSL, for an
	// identifier, a built-in function or variable; not for a field,
	// behind a "." or where its struct declares it, nor a qualifier in
	// "layout(...)", nor in a directive but #define.
	// Lookups only, as on every caret move.
	@Nullable
	private NameView.Name name(@NonNull LexedLine line, int column,
			int lineStart) {
		String word = nameAt(line, column, lineStart);
		NameView.Name name = word != null
				? docs.name(word, tooLarge(false)) : null;
		return name == null || removable() == null ? name
				: new NameView.Name(word, name.form(), name.spoken(),
				name.open(), view.getContext().getString(R.string.nav_remove),
				R.drawable.ic_delete, view.getContext().getString(
				R.string.a11y_remove_name, word), this::removeUnused);
	}

	// The word of that name, or null.
	@Nullable
	private String nameAt(@NonNull LexedLine line, int column,
			int lineStart) {
		// Only GLSL has names: Markdown colours a link's words like one.
		return styles.syntax() != GLSL ? null : NameFilter.nameAt(line, column,
				lineStart, view.getAnalysis().knowledge(), document.text());
	}

	// The name the caret rests in, typed or not, for keys and TalkBack;
	// none while the analysis is of an older text, as for the strip.
	private final CodeView.Names names = new CodeView.Names() {
		@Nullable
		@Override
		public String name() {
			Document.Selection selection = document.selection();
			if (!selection.isEmpty() ||
					view.getAnalysis().revision() != document.revision()) {
				return null;
			}
			Text text = document.text();
			int n = text.lineOf(selection.head());
			int lineStart = text.lineStart(n);
			return nameAt(styles.runs(n).line(), selection.head() - lineStart,
					lineStart);
		}

		@Override
		public void definition() {
			String word = name();
			if (word != null && !tooLarge(true)) {
				again = null;
				definition.go(word, document.selection().head());
			}
		}

		@Override
		public boolean offersValue() {
			return name() != null && CodeViewSourceEditor.this.offersValue(
					document.selection().head());
		}

		@Override
		public boolean showsValue() {
			return values.isOpen();
		}

		@Override
		public void value() {
			if (values.isOpen()) {
				values.close();
			} else {
				askValue(document.selection().head());
			}
		}

		@Override
		public void uses(boolean rename) {
			String word = name();
			if (word != null && !tooLarge(true)) {
				docs.uses(word, rename);
			}
		}

		@Override
		public void lookUp() {
			String word = name();
			if (word != null) {
				docs.lookUp(word);
			}
		}

		@Override
		public boolean definable() {
			String word = name();
			return word != null && docs.definable(word);
		}

		@Override
		public boolean onDeclaration() {
			String word = name();
			return word != null && docs.onDeclaration(word);
		}

		@Override
		public boolean listsUses() {
			String word = name();
			return word != null && docs.listsUses(word);
		}

		@Override
		public boolean unused() {
			return name() != null &&
					grey.at(document.selection().head()) != null;
		}

		@Override
		public boolean remove(boolean now) {
			boolean can = name() != null && removable() != null;
			if (can && now) {
				removeUnused();
			}
			return can;
		}

		@Override
		public int describes(boolean named) {
			FunctionDoc doc = functionDoc(named);
			return doc == null ? 0 : doc.before() != null
					? R.id.describe : R.id.description_change;
		}

		@Override
		public void describe(boolean named) {
			FunctionDoc doc = functionDoc(named);
			if (doc != null) {
				doc.apply(document);
				view.bringCaretIntoView();
			}
		}

		@Override
		public boolean back() {
			return links != null && links.back();
		}

		@Nullable
		@Override
		public String wayBack() {
			return links != null ? links.wayBack() : null;
		}
	};

	// How to describe the function the selection is in, or in whose doc
	// comment, or its name when named; null for none, and while the analysis
	// is of an older text.
	@Nullable
	private FunctionDoc functionDoc(boolean named) {
		Analysis analysis = view.getAnalysis();
		if (!canGoTo() || document.isReadOnly() ||
				analysis.revision() != document.revision()) {
			return null;
		}
		Document.Selection selection = document.selection();
		return FunctionDoc.of(analysis.knowledge().symbols(),
				document.text(), selection.start(), selection.end(), named);
	}

	// Whether the analysis found the text too large for a tree: no name of
	// it is gone to, nor are its uses listed; says so when tell.
	private boolean tooLarge(boolean tell) {
		Analysis analysis = view.getAnalysis();
		ShaderTree tree = GlslSyntax.tree(analysis.reading());
		boolean large = analysis.isGivenUp() || tree != null && tree.large();
		if (large && tell) {
			Message.show(view, R.string.names_too_large);
		}
		return large;
	}

	// Tells the listener the call the caret at column of line is an
	// argument of, when it changed; none for a line of -1. The call is
	// found from the tokens of at most twenty lines, and what it calls
	// by two lookups, so a keypress pays microseconds for it.
	private void signature(int line, int column) {
		SignatureView.Signature found = null;
		if (line > -1 && styles.syntax() == GLSL) {
			Syntax.Call call = styles.syntax().call(
					n -> styles.runs(n).line(), line, column);
			if (call != null) {
				callAt = document.text().lineStart(call.line()) +
						call.start();
				// The form by the types of the arguments before the
				// caret, as the last analysis read them.
				Syntax.Names reading = view.getAnalysis().reading();
				found = docs.signature(call.name(), call.argument(),
						styles.syntax().argumentTypes(callAt,
								document.text().lineStart(line) + column,
								reading, view.getAnalysedAlike(), scope),
						styles.syntax().typeAliases(reading));
			}
		}
		if (!Objects.equals(found, signature)) {
			signature = found;
			listener.onSignature(found);
		}
	}

	// The names other files declare for this one, then the app's
	// uniforms. The scope gives the same list until the names change,
	// so a keypress makes no list.
	@NonNull
	private List<String> extraWords() {
		List<String> names = scope.names();
		if (names != outside) {
			outside = names;
			if (names.isEmpty()) {
				extraWords = BUILTIN_UNIFORMS;
			} else {
				List<String> joined = new ArrayList<>(names);
				joined.addAll(BUILTIN_UNIFORMS);
				extraWords = joined;
			}
		}
		return extraWords;
	}

	// Offers what a line naming files takes at the caret, from its text
	// and the listings links has; returns whether it is such a line.
	private boolean completeHostLine(@NonNull LexedLine line, int column,
			int caret) {
		hostOffer = null;
		String text = line.text();
		enter(text, column);
		int hash = text.indexOf('#');
		int index = hash >= 0 ? line.indexAt(hash) : -1;
		// HostCompletion.owns is the rule between these lines and the
		// language; where it holds, no call shows behind the keys.
		if (links == null || styles.syntax() != GLSL ||
				!HostCompletion.owns(text, column,
						index >= 0 && line.inDirective(index))) {
			point(null);
			return false;
		}
		signature(-1, 0);
		HostCompletion.Path path = HostCompletion.pathAt(text, column);
		links.offerLibrary(path != null && !path.closed() &&
				path.kind() == HostCompletion.Kind.INCLUDE &&
				text.charAt(path.start() - 1) == '<');
		HostCompletion.Named named = typing
				? null
				: HostCompletion.named(text, column, links.place(), links);
		point(named);
		if (named != null) {
			return true;
		}
		HostCompletion.Offer offer = HostCompletion.offer(text, column,
				links.place(), links, links.drawnFormats(), scope.stage());
		if (offer.choices().isEmpty()) {
			// A name typed whole is shown as if the caret rested in it.
			HostCompletion.Named whole = HostCompletion.named(text, column,
					links.place(), links);
			if (whole != null) {
				point(whole);
				return true;
			}
		}
		hostOffer = offer;
		hostRevision = document.revision();
		hostCaret = caret;
		listener.onCompletions(offer.stripWords(),
				offer.choices().isEmpty() ? 0 : offer.typed(), false);
		return true;
	}

	@Nullable
	private Runnable toLibrary;
	private final CodeView.LineLink lineLink = new CodeView.LineLink() {
		@Nullable
		@Override
		public String name(int line) {
			HostCompletion.Named named = namedOn(line);
			return named != null ? named.path().getFileName() : null;
		}

		@Override
		public void open(int line) {
			HostCompletion.Named named = namedOn(line);
			if (named != null) {
				links.look(named.path(), 0, 0, null);
			}
		}
	};

	// The file the path of line names, as the strip shows it with the caret
	// in the path; a picture is not opened from a line there either.
	@Nullable
	private HostCompletion.Named namedOn(int line) {
		if (links == null || document == null) {
			return null;
		}
		HostCompletion.Named named = HostCompletion.namedOn(
				document.text().line(line), links.place(), links);
		return named != null && (named.kind() == HostCompletion.Kind.INCLUDE ||
				FileKind.hint(named.path().getFileName(), null) !=
						FileKind.PICTURE)
				? named
				: null;
	}

	// Tells links which file the caret rests in the path of, if any.
	private void point(@Nullable HostCompletion.Named named) {
		if (links != null) {
			links.point(named, document.text().lineOf(
					document.selection().end()));
		}
	}

	// Lets links list again when the caret enters a path, once.
	private void enter(@NonNull String text, int column) {
		boolean path = links != null &&
				HostCompletion.pathAt(text, column) != null;
		if (path && !inPath) {
			links.refresh();
		}
		inPath = path;
	}

	// Whether the text defines mainImage and no main, as ShaderToy's do;
	// ShaderToySource has the last word.
	private static boolean isShaderToySource(@NonNull Knowledge knowledge) {
		boolean mainImage = false;
		for (Knowledge.Symbol declaration : knowledge.symbols()) {
			if (declaration.kind() != Knowledge.Kind.FUNCTION) {
				continue;
			}
			if ("main".equals(declaration.name())) {
				return false;
			}
			mainImage |= "mainImage".equals(declaration.name());
		}
		return mainImage;
	}

	private void editPaused() {
		if (listener != null) {
			listener.onEditPaused(pausedText());
		}
	}

	// The text as it is now, copied only when it is read: where files
	// run, a pause needs no copy of it.
	@NonNull
	private CharSequence pausedText() {
		Text text = document.text();
		return new CharSequence() {
			@Override
			public int length() {
				return text.length();
			}

			@Override
			public char charAt(int index) {
				return text.substring(index, index + 1).charAt(0);
			}

			@NonNull
			@Override
			public CharSequence subSequence(int start, int end) {
				return text.substring(start, end);
			}

			@NonNull
			@Override
			public String toString() {
				return text.toString();
			}
		};
	}

	// What cures the first error as a compile showed, Insert ';' or Write
	// 3.0, then the other fixes.
	private final class HintFix implements CodeView.RowFix {
		private final CodeView.RowFix other;

		HintFix(CodeView.RowFix other) {
			this.other = other;
		}

		@NonNull
		@Override
		public List<CodeView.Fix> fixes(int line,
				@NonNull List<String> messages) {
			List<CodeView.Fix> fixes = new ArrayList<>(
					other.fixes(line, messages));
			if (offered(line)) {
				Context context = view.getContext();
				ProjectDiagnostic hint = marks.hint();
				if (hint.isMissingSemicolon()) {
					fixes.add(0, CodeView.Fix.of(context.getString(
							R.string.fix_insert_semicolon)));
					return fixes;
				}
				String floats = (String) hint.said().values().get(1);
				String label = context.getString(R.string.fix_write, floats);
				if (hint.said().kind() == Said.Kind.WHOLE_NUMBERS) {
					fixes.add(0, CodeView.Fix.of(label, List.of(label,
							context.getString(R.string.fix_write_short))));
					return fixes;
				}
				// One of many digits is cut in the middle.
				int from = label.indexOf(floats);
				fixes.add(0, CodeView.Fix.cutting(label, from,
						from + floats.length()));
			}
			return fixes;
		}

		// Inserts at the column the trees gave, while the hint's line is
		// as built; else it does nothing until the next result.
		@Override
		public void apply(int line, @NonNull List<String> messages,
				int index) {
			if (!offered(line) || index > 0) {
				other.apply(line, messages, offered(line) ? index - 1 : index);
			} else if (!marks.hintChanged()) {
				int at = document.text().lineStart(marks.hintFor(line)) +
						marks.hintColumn();
				if (marks.hint().isMissingSemicolon()) {
					document.replace(at, at, Text.of(";"));
				} else {
					writeFloats(marks.hintFor(line));
				}
			}
		}

		// All in one edit, so that one Undo takes it back.
		private void writeFloats(int line) {
			String code = document.text().line(line);
			StringBuilder floats = new StringBuilder();
			int from = marks.hintColumn();
			int done = from;
			for (int column : marks.hint().wholeNumberColumns()) {
				int end = code.offsetByCodePoints(0, column);
				while (end < code.length() && code.charAt(end) >= '0' &&
						code.charAt(end) <= '9') {
					++end;
				}
				floats.append(code, done, end).append(".0");
				done = end;
			}
			int start = document.text().lineStart(line);
			document.replace(start + from, start + done,
					Text.of(floats.toString()));
		}

		// Where the trees of the build placed what the row of line says.
		private boolean offered(int line) {
			return marks.hintFor(line) >= 0 && marks.hintColumn() >= 0;
		}
	}
}
