package de.markusfisch.android.shadereditor.fragment;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.adapter.PresetUniformAdapter;
import de.markusfisch.android.shadereditor.opengl.UniformDef;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.ListWords;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.syntax.GlslCompletion;
import de.markusfisch.android.shadereditor.syntax.GlslDocs;
import de.markusfisch.android.shadereditor.syntax.GlslWords;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.syntax.Style;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.DocsSheet;
import de.markusfisch.android.shadereditor.widget.NameView;
import de.markusfisch.android.shadereditor.widget.SignatureView;

/**
 * Explains a word in a sheet: a built-in word of GLSL ES from the docs
 * asset, one of the app's uniforms, or what the file or a file it
 * includes declares. The asset is read on the first request, off the main
 * thread; nothing happens per keystroke.
 */
public final class WordDocs implements CodeView.LookUp, CodeView.RowFix {
	interface Host {
		// Possibly of an older text.
		@NonNull
		Knowledge declared();

		@NonNull
		Knowledge.Scope scope();

		int offset();

		// As GlslSyntax.field says it of word at the offset.
		@Nullable
		List<Knowledge.Symbol> field(@NonNull String word);

		// -1 for nowhere known, as for a completion not written yet.
		int at(@NonNull String word);

		// As the syntax trees of what runs say it.
		void definition(@NonNull String word, int offset);

		/** Show the value of the name at offset, or null for none. */
		@Nullable
		Runnable value(int offset);

		// What waited for the docs can be asked again.
		void onDocsRead();

		// As one undo step.
		void addUniforms(@NonNull List<String> statements);

		// file is null for this one, at -1 for the caret.
		void uses(@NonNull String word, @Nullable String file, int at,
				boolean keyboard, boolean rename);
	}

	private static final Pattern SENTENCE_END = Pattern.compile(
			"[.!?](?=\\s+\\p{Lu}|\\s*$)|\u3002");
	// Of frame= in the lines that read a pass.
	private static final String PREVIOUS = "previous";
	private static final String ASSET = "glsl-docs.txt";
	// A name in single quotes, as compilers quote the undeclared one.
	private static final Pattern QUOTED = Pattern.compile(
			"'([A-Za-z_][A-Za-z0-9_]*)'");
	private static final Map<String, UniformDef> UNIFORMS = new HashMap<>();
	private static final Executor READER = Executors.newSingleThreadExecutor();
	// Read once, on the main thread's word, for the process.
	@Nullable
	private static GlslDocs docs;

	static {
		for (UniformDef uniform : UniformTable.BUILTINS) {
			UNIFORMS.put(uniform.getName(), uniform);
		}
	}

	private final View view;
	private final Host host;
	// Whether Definition, Uses and Rename are offered.
	private final boolean navigates;
	private final Handler handler = new Handler(Looper.getMainLooper());
	private boolean reading;
	// What runs when the docs, once read, lack the word asked.
	@Nullable
	private Runnable unexplained;
	// Where the word of the sheet is written, -1 for nowhere known.
	private int at = -1;
	// The word to explain once the docs are read.
	@Nullable
	private String asked;
	// The sheet shown last, which the screen closes as it goes.
	@Nullable
	private DocsSheet sheet;

	WordDocs(@NonNull View view, @NonNull Host host, boolean navigates) {
		this.view = view;
		this.host = host;
		this.navigates = navigates;
	}

	@NonNull
	static String statement(@NonNull UniformDef uniform) {
		return "uniform " + uniform.getTypeWords() + " " +
				uniform.getDeclarator() + ";";
	}

	@Nullable
	static UniformDef uniform(@NonNull String name) {
		return UNIFORMS.get(name);
	}

	// The line that declares a uniform of the app or samples of sound.
	@NonNull
	static String statement(@NonNull String name) {
		UniformDef uniform = UNIFORMS.get(name);
		return uniform != null
				? statement(uniform)
				: UniformMicrophonePageFragment.samples(name);
	}

	// Those messages say are undeclared and the declarations lack, each
	// once, in the order the messages name them.
	@NonNull
	static List<String> undeclaredUniforms(@NonNull List<String> messages,
			@NonNull Knowledge declarations) {
		List<String> found = new ArrayList<>();
		for (String message : messages) {
			if (!message.toLowerCase(Locale.ROOT)
					.contains("undeclared")) {
				continue;
			}
			Matcher m = QUOTED.matcher(message);
			while (m.find()) {
				String name = m.group(1);
				if ((UNIFORMS.containsKey(name) || isSamples(name)) &&
						!found.contains(name) &&
						declarations.at(-1, name).isEmpty()) {
					found.add(name);
				}
			}
		}
		return found;
	}

	private static boolean isSamples(String word) {
		return HostDirective.MICROPHONE.equals(word) ||
				HostDirective.SOUND.equals(word) ||
				HostDirective.PLAYBACK.equals(word);
	}

	// Without "uniform " and ";", as the fixes say it. Only project mode
	// has samples of sound.
	private List<String> undeclared(List<String> messages) {
		List<String> pairs = new ArrayList<>();
		for (String name : undeclaredUniforms(messages, host.declared())) {
			if (navigates || !isSamples(name)) {
				String statement = statement(name);
				pairs.add(statement.substring("uniform ".length(),
						statement.length() - 1));
			}
		}
		return pairs;
	}

	// and is a format such as "%1$s and %2$s".
	@NonNull
	static String joinAnd(@NonNull List<String> items, @NonNull String and) {
		int last = items.size() - 1;
		if (last < 0) {
			return "";
		}
		StringBuilder head = new StringBuilder(items.get(0));
		for (int i = 1; i < last; ++i) {
			head.append(", ").append(items.get(i));
		}
		return last == 0
				? head.toString()
				: String.format(and, head, items.get(last));
	}

	// One fix adds all of the app's uniforms a line misses: "Add uniform
	// float time", shorter where it does not fit; "Add 2 uniforms" for
	// more than one.
	@NonNull
	@Override
	public List<CodeView.Fix> fixes(int line,
			@NonNull List<String> messages) {
		List<String> pairs = undeclared(messages);
		if (pairs.isEmpty()) {
			return List.of();
		}
		Context context = view.getContext();
		if (pairs.size() == 1) {
			String pair = pairs.get(0);
			int space = pair.lastIndexOf(' ');
			String full = context.getString(R.string.fix_add_uniform,
					pair.substring(0, space), pair.substring(space + 1));
			return List.of(CodeView.Fix.of(full, List.of(full,
					context.getString(R.string.fix_add_uniform_name,
							pair.substring(space + 1).split("\\[")[0]),
					context.getString(R.string.fix_add_uniform_short))));
		}
		return List.of(CodeView.Fix.of(context.getString(
						R.string.a11y_fix_add_uniforms, joinAnd(pairs,
								context.getString(R.string.a11y_list_and))),
				List.of(context.getResources().getQuantityString(
						R.plurals.fix_add_uniforms, pairs.size(),
						pairs.size()))));
	}

	@Override
	public void apply(int line, @NonNull List<String> messages, int index) {
		List<String> statements = new ArrayList<>();
		for (String pair : undeclared(messages)) {
			statements.add("uniform " + pair + ";");
		}
		if (!statements.isEmpty()) {
			host.addUniforms(statements);
		}
	}

	@Override
	public boolean has(@NonNull String word) {
		return UNIFORMS.containsKey(word) ||
				HostDirective.MICROPHONE.equals(word) ||
				HostDirective.SOUND.equals(word) ||
				HostDirective.PLAYBACK.equals(word) ||
				ListWords.LISTS.contains(word) ||
				PREVIOUS.equals(word) ||
				GlslWords.style(word, 0, word.length()) != Style.IDENTIFIER ||
				!declared(word).isEmpty();
	}

	// In the file, else in the files around it, as seen from the caret.
	@NonNull
	private List<Knowledge.Symbol> declared(@NonNull String word) {
		List<Knowledge.Symbol> found = host.declared().at(host.offset(),
				word);
		if (!found.isEmpty()) {
			return found;
		}
		// A member is a field or nothing, never a global of its name.
		List<Knowledge.Symbol> field = host.field(word);
		return field != null ? field : host.scope().find(word);
	}

	// Such a word is what its function declares, also when it is named
	// like one of the app's uniforms.
	static boolean isLocal(@NonNull Knowledge known, int offset,
			@NonNull String word) {
		List<Knowledge.Symbol> here = known.at(offset, word);
		return !here.isEmpty() && !here.equals(known.at(-1, word));
	}

	@Override
	public void lookUp(@NonNull String word) {
		at = host.at(word);
		UniformDef uniform = UNIFORMS.get(word);
		if (uniform != null && host.field(word) == null &&
				!isLocal(host.declared(), host.offset(), word)) {
			showUniform(uniform, !declared(word).isEmpty());
		} else if (!declared(word).isEmpty()) {
			showDeclared(declared(word));
		} else if (HostDirective.MICROPHONE.equals(word) &&
				host.field(word) == null) {
			showSource(word, R.string.docs_microphone_kind,
					R.string.docs_microphone,
					"uniform highp sampler2D " + word + ";");
		} else if (HostDirective.PLAYBACK.equals(word) &&
				host.field(word) == null) {
			showSource(word, R.string.docs_microphone_kind,
					R.string.docs_playback,
					"uniform highp sampler2D " + word + ";");
		} else if (ListWords.LISTS.contains(word) &&
				host.field(word) == null) {
			showSource(word, R.string.docs_microphone_kind,
					PresetUniformAdapter.describes(word),
					"uniform vec4 " + word + "[32];\n" +
							"uniform int " + ListWords.countOf(word) + ";");
		} else if (HostDirective.SOUND.equals(word) &&
				host.field(word) == null) {
			showSource(word, R.string.docs_sound_kind, R.string.docs_sound,
					"#pragma se sound \"Song.frag\"\n" +
							"uniform highp sampler2D soundSamples;");
		} else if (PREVIOUS.equals(word) && host.field(word) == null) {
			showSource(word, R.string.docs_previous_kind,
					R.string.docs_previous, "#pragma se input self " +
							"frame=previous\nuniform sampler2D before;");
		} else if (listsUses(word)) {
			// Declared nowhere the editor knows: its Uses and Rename.
			show(new DocsSheet.Content(word, view.getContext().getString(
					R.string.docs_name), null, null, null, null, null, null),
					null, null, word, null);
		} else if (docs != null) {
			showBuiltin(word);
		} else {
			readDocs(word);
		}
	}

	// With no Definition, which would come back here. none runs for a name
	// without docs, also once the docs are read.
	void explain(@NonNull String word, boolean declared,
			@NonNull Runnable none) {
		at = -1;
		UniformDef uniform = UNIFORMS.get(word);
		if (uniform != null) {
			showUniform(uniform, declared);
		} else if (docs == null) {
			readDocs(word);
			unexplained = none;
		} else if (docs.lookup(word) == null) {
			none.run();
		} else {
			showBuiltin(word);
		}
	}

	private void readDocs(@Nullable String word) {
		if (word != null) {
			asked = word;
			unexplained = null;
		}
		if (reading) {
			return;
		}
		reading = true;
		Context app = view.getContext().getApplicationContext();
		READER.execute(() -> {
			GlslDocs read = read(app);
			handler.post(() -> {
				reading = false;
				String explain = asked;
				Runnable none = unexplained;
				asked = null;
				unexplained = null;
				if (read != null) {
					docs = read;
					if (explain != null && view.isAttachedToWindow()) {
						if (none != null && docs.lookup(explain) == null) {
							none.run();
						} else {
							showBuiltin(explain);
						}
					}
					host.onDocsRead();
				}
			});
		});
	}

	@Nullable
	private static GlslDocs read(@NonNull Context context) {
		try (Reader reader = new InputStreamReader(
				context.getAssets().open(ASSET), StandardCharsets.UTF_8)) {
			return GlslDocs.read(reader);
		} catch (IOException e) {
			// Not shipped in this build, or broken, which a test catches.
			Log.e("WordDocs", "Cannot read " + ASSET, e);
			return null;
		}
	}

	private void showBuiltin(@NonNull String word) {
		GlslDocs.Entry entry = docs.lookup(word);
		if (entry == null) {
			return;
		}
		Context context = view.getContext();
		String kind = context.getString(R.string.docs_kind_versions,
				context.getString(kindName(entry.kind())),
				context.getString(entry.es310()
						? R.string.docs_es_310
						: entry.es100()
						? entry.es300()
						? R.string.docs_es_both
						: R.string.docs_es_100
						: R.string.docs_es_300));
		show(new DocsSheet.Content(word, kind, entry.text(),
				lines(entry.forms()), spoken(context, entry), entry.detail(),
				entry.note(), lines(entry.example())), null, null, null,
				null);
	}

	// Of a file, see file().
	void show(@NonNull DocsSheet.Content content) {
		at = -1;
		show(content, null, null, null, null);
	}

	private void showUniform(@NonNull UniformDef uniform, boolean declared) {
		Context context = view.getContext();
		String name = uniform.getName();
		String statement = statement(uniform);
		show(new DocsSheet.Content(name,
						context.getString(R.string.docs_kind_versions,
								context.getString(R.string.docs_builtin_uniform),
								uniform.getTypeWords()),
						context.getString(uniform.getDescription()),
						statement, null, null,
						declared ? null : context.getString(
								R.string.docs_not_declared), null),
				declared ? null : context.getString(R.string.docs_add_uniform),
				() -> host.addUniforms(List.of(statement)),
				declared ? name : null, null);
	}

	// A word of the #pragma se lines.
	private void showSource(@NonNull String word, @StringRes int kind,
			@StringRes int text, @NonNull String example) {
		Context context = view.getContext();
		show(new DocsSheet.Content(word, context.getString(kind),
				context.getString(text), example,
				null, null, null, null), null, null, null, null);
	}

	// "smoothstep takes edge0, edge1 and x", once for each list of names.
	@Nullable
	static String spoken(@NonNull Context context,
			@NonNull GlslDocs.Entry entry) {
		if (entry.kind() != GlslDocs.Kind.FUNCTION) {
			return null;
		}
		List<String> said = new ArrayList<>();
		for (String form : entry.forms()) {
			List<String> names = GlslDocs.parameterNames(form);
			String sentence = names.isEmpty()
					? context.getString(R.string.a11y_takes_nothing,
					entry.name())
					: context.getString(R.string.a11y_takes, entry.name(),
					list(context, names));
			if (!said.contains(sentence)) {
				said.add(sentence);
			}
		}
		return TextUtils.join(". ", said);
	}

	// Returns "a, b and c".
	@NonNull
	private static String list(@NonNull Context context,
			@NonNull List<String> names) {
		int last = names.size() - 1;
		return last == 0
				? names.get(0)
				: context.getString(R.string.a11y_and,
				TextUtils.join(", ", names.subList(0, last)),
				names.get(last));
	}

	// When it closes, the code view has the focus again, and the keyboard,
	// which the sheet sends down, comes back if it was up, unless a sheet
	// follows, which does that when it goes.
	private void show(@NonNull DocsSheet.Content content,
			@Nullable String action, @Nullable Runnable onAction,
			@Nullable String name, @Nullable String file) {
		boolean keyboard = SoftKeyboard.isOpen(view);
		sheet = new DocsSheet(view.getContext(), content, action, onAction);
		boolean[] handedOn = {false};
		Runnable uses = null;
		Runnable rename = null;
		// Where the sheet's name is written, if it knows that.
		int from = at;
		if (name != null && listsUses(name)) {
			uses = () -> {
				handedOn[0] = true;
				host.uses(name, file, from, keyboard, false);
			};
			rename = () -> {
				handedOn[0] = true;
				host.uses(name, file, from, keyboard, true);
			};
		}
		// Where a name is declared the sheet does not say: the trees
		// of what runs know it, and Definition asks them there.
		sheet.setActions(name != null && from >= 0 && definable(name)
				? view.getContext().getString(R.string.definition) : null,
				() -> host.definition(name, from), uses, rename,
				from >= 0 ? host.value(from) : null);
		sheet.setOnDismiss(() -> {
			if (handedOn[0]) {
				SoftKeyboard.releaseRoom(view);
			} else {
				view.post(() -> refocus(keyboard));
			}
		});
		SoftKeyboard.holdRoom(view);
		sheet.show();
	}

	void close() {
		if (sheet != null) {
			sheet.close();
			SoftKeyboard.releaseRoom(view);
		}
	}

	void refocus(boolean keyboard) {
		SoftKeyboard.refocus(view, keyboard);
	}

	// The names of the parameters of the last function asked for, form
	// by form, so that typing its arguments reads them once.
	@Nullable
	private String formsOf;
	@Nullable
	private Knowledge formsKnown;
	@NonNull
	private List<Form> forms = new ArrayList<>();

	record Form(@NonNull List<String> names, @NonNull List<String> types) {
	}

	// A built-in comes from the docs, which are read at the first call and
	// answer from the next key on.
	@Nullable
	SignatureView.Signature signature(@NonNull String name, int argument,
			@NonNull List<String> types, @NonNull Map<String, String> aliases) {
		// What the file declares may have changed with its text.
		Knowledge known = host.declared();
		if (!name.equals(formsOf) || known != formsKnown) {
			List<Form> read = forms(name);
			if (read == null) {
				return null;
			}
			formsOf = name;
			formsKnown = known;
			forms = read;
		}
		List<String> names = form(forms, argument, types, aliases);
		return names == null ? null
				: new SignatureView.Signature(name, names, argument);
	}

	// The first that has that many parameters and takes the arguments;
	// else the first that has that many, else the one with the most.
	@Nullable
	static List<String> form(@NonNull List<Form> forms, int argument,
			@NonNull List<String> types, @NonNull Map<String, String> aliases) {
		List<String> first = null;
		List<String> longest = null;
		for (Form form : forms) {
			List<String> names = form.names();
			if (names.size() > argument) {
				if (GlslCompletion.takes(form.types(), types, aliases)) {
					return names;
				} else if (first == null) {
					first = names;
				}
			} else if (longest == null || names.size() > longest.size()) {
				longest = names;
			}
		}
		return first != null ? first : longest;
	}

	// The parameter names of every form of name, the file's own first;
	// null while the docs are still being read.
	@Nullable
	private List<Form> forms(@NonNull String name) {
		List<Form> found = new ArrayList<>();
		List<Knowledge.Symbol> own = declared(name);
		boolean functions = true;
		for (Knowledge.Symbol form : own) {
			functions &= form.kind() == Knowledge.Kind.FUNCTION;
			List<String> names = names(form);
			List<String> types = new ArrayList<>();
			for (Knowledge.Symbol part : form.parts()) {
				types.add(part.type());
			}
			if (!names.isEmpty()) {
				found.add(new Form(names, types));
			}
		}
		// A variable of the name hides the built-in.
		if (GlslWords.style(name, 0, name.length()) == Style.IDENTIFIER ||
				!functions) {
			return found;
		}
		if (docs == null) {
			readDocs(null);
			return null;
		}
		GlslDocs.Entry entry = docs.lookup(name);
		// Only GLSL ES 1.00 lets a file add forms to a built-in, so one of
		// a later version's name is the file's alone.
		if (entry != null && entry.kind() == GlslDocs.Kind.FUNCTION &&
				(own.isEmpty() || entry.es100())) {
			int owned = found.size();
			for (String form : entry.forms()) {
				List<String> names = GlslDocs.parameterNames(form);
				List<String> types = GlslDocs.parameterTypes(form);
				boolean redefined = false;
				for (int i = 0; i < owned; ++i) {
					redefined |= found.get(i).types().equals(types);
				}
				if (!names.isEmpty() && !redefined) {
					found.add(new Form(names, types));
				}
			}
		}
		return found;
	}

	private void showDeclared(@NonNull List<Knowledge.Symbol> forms) {
		if (forms.isEmpty()) {
			return;
		}
		Knowledge.Symbol first = forms.get(0);
		show(new DocsSheet.Content(first.name(), view.getContext().getString(
				kindName(first.kind())), documentation(forms), code(forms),
				null, null, null, null), null, null, first.name(),
				first.file());
	}

	/**
	 * What the include file at path holds: the comment it starts with and
	 * each function with the first sentence of its comment; null when it
	 * has neither.
	 */
	@Nullable
	public static DocsSheet.Content file(@NonNull ProjectPath path,
			@Nullable String header,
			@NonNull List<Knowledge.Symbol> declared) {
		// Each form once, with its comment if any of them has one, as
		// after a prototype. The comment on the first lines is the file's,
		// not also that of a function right below it.
		Map<String, String> forms = new LinkedHashMap<>();
		boolean first = true;
		String begins = header != null ? letters(header) : "";
		for (Knowledge.Symbol symbol : declared) {
			if (symbol.kind() != Knowledge.Kind.FUNCTION) {
				continue;
			}
			String comment = symbol.documentation();
			if (first && !begins.isEmpty() && comment != null &&
					letters(comment).startsWith(begins)) {
				comment = null;
			}
			first = false;
			if (forms.get(symbol.detail()) == null) {
				forms.put(symbol.detail(), comment);
			}
		}
		List<DocsSheet.Function> functions = new ArrayList<>();
		for (Map.Entry<String, String> form : forms.entrySet()) {
			functions.add(new DocsSheet.Function(form.getValue() != null
					? sentence(form.getValue()) : null, form.getKey()));
		}
		return header == null && functions.isEmpty() ? null
				: new DocsSheet.Content(path.getFileName(), path.toString(),
				header, null, null, null, null, null, functions);
	}

	// What a comment says however its code is read: as lines in a fence, as
	// words behind each other or as Markdown.
	@NonNull
	private static String letters(@NonNull String comment) {
		return comment.replaceAll("```\\w*", "")
				.replaceAll("[^\\p{L}\\p{N}]+", "");
	}

	// To the first full stop that a new sentence or nothing follows, so
	// that neither "0..1" nor "e.g. this" ends one.
	@NonNull
	static String sentence(@NonNull String text) {
		// A doc comment has a line for each block of its Markdown.
		text = text.split("\n", 2)[0];
		Matcher end = SENTENCE_END.matcher(text);
		return end.find() ? text.substring(0, end.end()) : text;
	}

	// For a built-in, an app uniform the file lacks or a name of a text
	// too large for a tree, no action. Null while the docs a built-in
	// needs are read.
	@Nullable
	NameView.Name name(@NonNull String word, boolean tooLarge) {
		Context context = view.getContext();
		Runnable open = () -> lookUp(word);
		List<Knowledge.Symbol> declared = declared(word);
		// A built-in, unless the file declares a macro of its name.
		if (GlslWords.style(word, 0, word.length()) != Style.IDENTIFIER &&
				declared.isEmpty()) {
			GlslDocs.Entry entry = docs != null ? docs.lookup(word) : null;
			if (docs == null) {
				readDocs(null);
			}
			if (entry == null || entry.forms().isEmpty()) {
				return null;
			}
			String form = entry.forms().get(0);
			if (entry.kind() == GlslDocs.Kind.FUNCTION) {
				form = call(word, GlslDocs.parameterNames(form));
			}
			String spoken = spoken(context, entry);
			return new NameView.Name(word, form,
					spoken != null ? spoken : form, open, null, 0, null,
					null, false);
		}
		UniformDef uniform = UNIFORMS.get(word);
		if (declared.isEmpty() && uniform != null) {
			String form = uniform.getTypeWords() + " " +
					uniform.getDeclarator();
			return new NameView.Name(word, form, form, open, null, 0, null,
					null, false);
		}
		Knowledge.Symbol first = declared.isEmpty() ? null : declared.get(0);
		String form = first == null ? word : first.kind() ==
				Knowledge.Kind.FUNCTION ? call(word, names(first))
				: first.detail();
		// A function as TalkBack says a built-in one: "disc takes p and r".
		List<String> parameters = first != null &&
				first.kind() == Knowledge.Kind.FUNCTION ? names(first) : null;
		String spoken = parameters == null ? form : parameters.isEmpty()
				? context.getString(R.string.a11y_takes_nothing, word)
				: context.getString(R.string.a11y_takes, word,
				list(context, parameters));
		// Declared nowhere, a name has only Definition and Uses to offer.
		if (!definable(word) || tooLarge) {
			return first == null ? null : new NameView.Name(word, form,
					spoken, open, null, 0, null, null, false);
		}
		boolean own = onDeclaration(declared, host.offset());
		return new NameView.Name(word, form, spoken, open,
				context.getString(own ? R.string.uses : R.string.definition),
				R.drawable.ic_arrow_forward,
				context.getString(own ? R.string.a11y_uses_of
						: R.string.a11y_definition_of, word),
				() -> host.definition(word, host.offset()), own);
	}

	// Whether the caret is in the name of the one declaration of this file,
	// where Definition lists the uses. A macro or several keep Definition.
	static boolean onDeclaration(@NonNull List<Knowledge.Symbol> declared,
			int offset) {
		Knowledge.Symbol symbol = declared.size() == 1 ? declared.get(0)
				: null;
		return symbol != null && symbol.file() == null &&
				symbol.kind() != Knowledge.Kind.MACRO &&
				symbol.kind() != Knowledge.Kind.FIELD &&
				offset >= symbol.start() && offset <= symbol.end();
	}

	boolean onDeclaration(@NonNull String word) {
		return onDeclaration(declared(word), host.offset());
	}

	@NonNull
	private static String call(@NonNull String name,
			@NonNull List<String> parameters) {
		return name + "(" + TextUtils.join(", ", parameters) + ")";
	}

	// The names of the parameters of function, of one without a name
	// its type.
	@NonNull
	private static List<String> names(@NonNull Knowledge.Symbol function) {
		List<String> names = new ArrayList<>();
		for (Knowledge.Symbol part : function.parts()) {
			names.add(part.name().isEmpty() && part.type() != null
					? part.type() : part.name());
		}
		return names;
	}

	// Renaming at once when rename; the sheet says why where it cannot.
	void uses(@NonNull String word, boolean rename) {
		if (!listsUses(word)) {
			return;
		}
		host.uses(word, null, -1, SoftKeyboard.isOpen(view), rename);
	}

	// A name of the file or the files around, or declared nowhere.
	boolean listsUses(@NonNull String word) {
		return definable(word);
	}

	// A name of the file or the files around, or declared nowhere.
	boolean definable(@NonNull String word) {
		return navigates && (GlslWords.style(word, 0, word.length()) ==
				Style.IDENTIFIER || !declared(word).isEmpty());
	}

	// A form written as one before, as a prototype and its definition, is
	// not repeated.
	@NonNull
	static String code(@NonNull List<Knowledge.Symbol> forms) {
		StringBuilder sb = new StringBuilder();
		List<String> written = new ArrayList<>();
		for (Knowledge.Symbol form : forms) {
			if (written.contains(form.detail())) {
				continue;
			}
			written.add(form.detail());
			if (sb.length() > 0) {
				sb.append('\n');
			}
			sb.append(form.detail());
			if (form.kind() == Knowledge.Kind.TYPE) {
				sb.append(" {");
				for (Knowledge.Symbol field : form.parts()) {
					sb.append("\n  ").append(field.detail()).append(';');
				}
				sb.append("\n}");
			}
		}
		return sb.toString();
	}

	// The comment of the first form that has one.
	@Nullable
	private static String documentation(
			@NonNull List<Knowledge.Symbol> forms) {
		for (Knowledge.Symbol form : forms) {
			if (form.documentation() != null) {
				return form.documentation();
			}
		}
		return null;
	}

	private static int kindName(@NonNull Knowledge.Kind kind) {
		return switch (kind) {
			case FUNCTION -> R.string.docs_function;
			case UNIFORM -> R.string.docs_uniform;
			case MACRO -> R.string.docs_macro;
			case TYPE -> R.string.docs_struct;
			default -> R.string.docs_variable;
		};
	}

	@Nullable
	private static String lines(@NonNull List<String> lines) {
		return lines.isEmpty() ? null : TextUtils.join("\n", lines);
	}

	private static int kindName(@NonNull GlslDocs.Kind kind) {
		return switch (kind) {
			case FUNCTION -> R.string.docs_builtin_function;
			case TYPE -> R.string.docs_builtin_type;
			case QUALIFIER -> R.string.docs_qualifier;
			case KEYWORD -> R.string.docs_keyword;
			case VARIABLE -> R.string.docs_builtin_variable;
			case CONSTANT -> R.string.docs_builtin_constant;
		};
	}
}
