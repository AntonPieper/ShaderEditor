# Editor language tooling

Status: accepted on 2026-11-11; one answer was reversed on 2026-11-15: the editor gets a parser, see section 8, which wins over what the sections before it say about parsing and about the outline. This is the design for the editor's tokenizer, highlighting and completion, and for the lexical layer it shares with project mode. The work is track L of the plan.

The owner asked: "Should the syntax highlighting, lexer and parser (which is currently inline in the lexer somewhat) be rewritten and overhauled from first principles to be architected better, fix the bugs, integrate better and support future filetypes better?"

## Answer

Partly, and not where the question points.

- **Tokenizer: yes, replace it.** It is 2,040 lines for what about 400 can do, it knows the wrong GLSL dialect, and it cannot colour the lines project mode is built around (`#include "..."`, `#pragma se input "..."`). The replacement is small because most of the old code is a keyword table and a token type per keyword.
- **Parser: no.** (Reversed on 2026-11-15, section 8: the features this bullet calls unrequested were then asked for.) There is no parser today, only about twelve lines of guessing inside the tokenizer. Nothing the app needs, now or in project mode, requires a GLSL parser. A shallow scan of top-level declarations covers every real need, and only when the first feature asks for it.
- **The bugs users reported are not in the tokenizer.** Lost colours (upstream issue 192), missing completions and the slow editor (issues 31, 125, 176) come from how colours are applied to the text and from the text widget. A rewrite of the tokenizer alone would fix none of them. They need five small fixes that can go upstream now, before any rewrite.
- **Integrate better: yes, by sharing one lexical layer with project mode.** Today the editor and the project scanner decide independently what a comment and a directive are, and they disagree on inputs I ran. The shared part is small: comments, directive lines, positions.
- **Future file types: one interface with two methods.** More than that is speculation; the only second file type that exists is a JSON file with two keys.

The rest of this document supports that, proposes the target design, and orders the work as small pull requests.

## 1. What exists and what is wrong with it

### The design in a paragraph

`highlighter/Lexer` is a hand-written GLSL tokenizer over a `String`. It returns mutable `Token` objects that carry a `TokenType` (about 230 constants, one per keyword and operator of desktop GLSL 4.60), a category (`NORMAL`, `PREPROC`, `TRIVIA`) and six position fields. Keywords and directive names live in two tries. `Highlight.from` maps the 230 types to 20 colour classes in a 250-line switch. The editor widget (`widget/ShaderEditor`) re-tokenizes the whole text on a single background thread after every edit. One second after the last keystroke (the "update delay" preference) it compares the new token list with the list it highlighted last time (`Lexer.diff`, longest common prefix and suffix of token type and length) and sets one `ForegroundColorSpan` per token in the changed range. Completions come from the same tries: the editor finds the token under the cursor and offers keywords that start with its text.

### "The parser inline in the lexer"

It is not a parser. It is three pieces of state in `Lexer.nextToken`:

1. An identifier after `.` becomes `FIELD_SELECTION`; an identifier after `struct` becomes `TYPE_NAME`.
2. When two identifiers follow each other, the first one is changed to `TYPE_NAME` **after it was produced**. To make that work, `nextToken()` returns each token one call late: a local variable named `previous` shadows the field of the same name, so `return previous` returns the token of the previous call. The constructor calls `nextToken()` once to prime this. I read that line as a bug at first, and "fixing" it would break highlighting. A type name separated from its variable by a comment is still mutated after it was handed out.
3. "Are we inside a preprocessor line" is carried from token to token and reset when the line count changed while skipping whitespace.

### Defects and fragilities

"Ran" means I executed the compiled classes of this checkout with the input shown, in a throwaway JVM program that is deleted. "Read" means I reasoned from the source.

| # | Defect | Input or scenario | Result | Evidence |
| --- | --- | --- | --- | --- |
| 1 | Inserted text stays uncoloured when it looks like its neighbours | `vec3(1.0, 1.0)` becomes `vec3(1.0, 1.0, 1.0)`; or a new line `y = 2.0;` under `x = 1.0;` | `Lexer.diff` returns a changed range that ends before it starts (start 5, end 3 for the first input): its common prefix and common suffix overlap, so the editor's loop over the changed tokens is empty. The new `1.0` stays white instead of green | Ran the diff. Effect on spans read |
| 2 | Colours lost after deleting and retyping (upstream 192) | `vec4`, delete `ec4`, type `ec4` again within the update delay | Token lists before and after are identical, so nothing is re-applied; the span had shrunk to `v` and does not grow back | Ran the diff. Span behaviour read |
| 3 | No completions when the cursor touches the next token | `vec3(no▮)`, `x = fl▮;` | The token under the cursor is `)` or `;`, prefix is empty, no completions. Works only with whitespace or end of text after the cursor | Ran |
| 4 | Wrong dialect | `true false attribute varying gl_FragColor texture2D textureCube samplerExternalOES` | None is a keyword or builtin; each gets whatever the identifier guess of defect 10 gives it. `HIGHLIGHT_BOOL_LITERAL` can never be produced. `samplerbuffer` (not GLSL) is a keyword, `samplerBuffer` is not; `uimage1DArray` is missing because `iimage1DArray` was inserted twice. Completion for `gl_Frag` offers `gl_FragCoord, gl_FragDepth` only, for `tex` no `texture2D`, for `res` only `restrict` | Ran |
| 5 | Paths in directives are not strings | `#pragma se input "a.png"`, `#include "a//b.glsl"` | `"` is an invalid token (red), `a` an identifier, `.png` a field selection; `//b.glsl"` is a comment | Ran |
| 6 | Directive detection depends on comments | `/* a` newline ` b */ #define X 1`; `#define A /* c */ b c`; `#/**/pragma se input` | `#` is invalid (red) and `define` a type name; after a comment inside a directive the rest of the line is ordinary code; `pragma` is not a directive | Ran |
| 7 | Line continuation changes meaning with a space | `#define A 1 \` newline `+ b c` against the same without the space before `\` | With the space, the continued line is ordinary code and `b` becomes a type name; without it, the line belongs to the directive and the token `1` covers the backslash and newline | Ran |
| 8 | A token can end outside the text | Text ending in an unpaired surrogate | Token range 2 to 4 in a text of length 3. `setSpan` rejects ranges beyond the text, so this would crash the UI thread. Commit `9bcaebc` already fixed one crash from a token past the end | Range ran. Crash read |
| 9 | Half of `Token` is dead and wrong | Emoji in code against emoji in a comment; CRLF; 40,001 lines | `start`/`end` count neither chars nor code points (they differ between the two emoji cases); `line` counts CRLF twice; `line` and `column` are `short` and read −25535 at 40,001. Nothing outside `Token` reads these four fields | Ran |
| 10 | The type guess is inconsistent | `Ray r = Ray(o, d); Ray[2] rs;` and `x = y` newline `z = 1;` | First `Ray` is a type (amber), the other two plain. `y` becomes a type whenever a statement lacks its semicolon, which is the normal state while typing | Ran |
| 11 | The background tokenizer cannot restart | Editor view detached, then any text change | `onDetachedFromWindow` shuts the executor down for good; the next `update` throws `RejectedExecutionException`. Whether the app ever re-attaches the view I did not establish. Highlighting also waits on the background task with a blocking `get()` on the UI thread | Ran `TokenListUpdater` on the JVM |
| 12 | A regex over the whole text runs on every keystroke, on the UI thread | Any edit; `convertShaderToySource` in `afterTextChanged` | 16.6 ms on a desktop JVM for a 5,290-line text, about seven times the cost of tokenizing it. Quadratic in line length: 65 ms for one 5,000-character line, 1.3 s for one of 20,000 | Ran the same pattern |
| 13 | The keyword table costs memory | Class load | 1,718 trie nodes, 1,440 of them with a 127-slot child array: at least 0.7 MB retained for about 350 words | Ran the count |

Two more facts belong here although they are not defects of this code:

- **There are no tests** for the tokenizer, the diff, or the completion logic. `app/src/test` has none for `highlighter` or `widget`.
- **Four parts of the app each understand GLSL text in their own way.** The highlighter's `Lexer`; the project scanner (`PreprocessorScan`, plus a regex tokenizer in `HostDirectives` and an argument splitter in `HostDirective`); the regexes of `LegacyShaderConverter`, `PassGraph` and the old `ShaderSourcePreparer`; and four regexes in `ShaderEditor` itself (where to insert a uniform, the last `#endif`, `void main(`, `void mainImage(`). On this checkout the first two disagree: for a `//` comment continued by a backslash onto a `#pragma se input` line, the highlighter sees a comment and the scanner a directive; for `#/**/pragma` and for a directive after a comment that closes on its line, it is the other way round (ran).

### What has been fixed repeatedly

`git log` for `highlighter/` shows three functional changes since the lexer arrived in November 2023 (keyword lookup for the suggestion bar in `ac24b7c`, completions in `4993782`, one comparison operator in `acd9d75`); the rest is reformatting. All repeated fixes are in the widget, at the hand-off between tokenizer and UI:

| Area | Commits |
| --- | --- |
| Null text | `5d4e195`, `dba635c`, `6146790`: "check getText() for null", three times |
| Token outside the text | `9bcaebc` |
| Threads | `402143b` (completions ran on the background thread), `be36de7` (executor never shut down), `a5f4059` (NPE after cancel) |
| Completion state | `3a72eb2`, `acd9d75` (stale results, wrong insertion offset, end of buffer) |

The tokenizer was left alone because nothing tests it, not because it is right. The hand-off was patched five times because mutable tokens, a revision counter and a blocking wait are hard to get right by inspection.

### Upstream issues

| Issue | Cause |
| --- | --- |
| 31, Unresponsive editor (2016) | The widget. The maintainer measured it in the thread: for 1,124 lines on a Nexus 4, clearing spans took 242 ms and setting about 1,330 spans 265 ms; all regexes together 5 ms. Still the design: one span per coloured token over the whole document, in an `EditText` laid out at full height inside a `ScrollView` |
| 45, Keywords in comments get highlighted (2016) | Lexing, in the regex highlighter of the time. The current lexer returns a comment as one token (ran), so this should be closed after a look on a device |
| 75, Syntax highlighting disappeared (2018) | Cannot be determined. The code it was reported against was replaced in 2023. The same symptom exists today through defects 1 and 2 |
| 125, Editor gets slower (2022) | Not the lexer: reported with highlighting disabled, before the lexer existed. Candidates today are defect 12, the span count, and `LineNumberEditText.onDraw`, which draws the number of every line of the document on every frame. Which one dominates cannot be determined without a device |
| 176, Slow text deleting (2024) | Most likely the widget: deleting a range that holds thousands of spans. Not determined without a device |
| 192, Highlighting synchronization (2024) | How spans are applied (defect 2). Not the lexer |

## 2. What the app needs from language tooling

"Exact positions" below means character offsets into the text. No consumer needs columns: compiler logs and project diagnostics carry a file and a line.

| Consumer | Tokens | Comments kept | Positions | Preprocessor structure | Declarations | Incremental | Real? |
| --- | --- | --- | --- | --- | --- | --- | --- |
| Highlighting | yes | yes, they are coloured | offsets | which lines are directives; strings in them | only for user type names | span updates, not lexing | Real, exists |
| Completion (keywords, builtins; plan item E14 adds builtin uniforms) | the word at the cursor | to stay silent inside them | offsets | to offer directive names | no | no | Real, exists |
| Completion of the file's own names | yes | yes | offsets | macro names | top level | no | Wanted by nobody yet; cheap once the outline exists |
| Completion in host directives (`se` commands, option keys, file paths) | yes | yes | offsets | yes | no | no | Foreseen in DECISIONS ("easy to extend completion after `se `"); needs the file list of plan item M10 |
| Error markers | no | no | line starts | no | no | no | Real. Plan item M6 adds the file |
| Include and directive processing (`project/`) | no | where they start and end | physical lines | directive name, argument, conditional depth | one `uniform` after an input directive | no | Real, exists, being fixed |
| Converter for old shaders | no | yes: the `///` comments carry the settings | lines | conditional blocks, macro bodies | top-level sampler uniforms | no | Real, exists, being fixed |
| Add texture, Add uniform, Add include (M12) | no | yes | line to insert at | conditional depth | declared names, to suggest an unused one | no | Real, planned. Done with two regexes today |
| Warnings for uniforms without a provider (E13) | no | no | no | no | no | no | Needs GL reflection, not text |
| A file list with several file types | per type | per type | offsets | no | no | no | `.glsl` is real. JSON for a two-key manifest is marginal. Scripts are a sentence in the spec about "a later version" |
| Scope-aware completion, signature help, squiggles before compiling, formatting, rename | full syntax tree | yes | offsets | macro expansion | all scopes | yes | Speculative. Nobody asked, and the driver's compiler reports the authoritative errors a second after typing stops |

**On incremental updates.** Tokenizing the whole text is cheap; applying spans is not.

| Work, 5,290 lines, 122,720 chars (bundled samples repeated) | Desktop JVM, median |
| --- | --- |
| Full tokenization (28,711 tokens) | 2.5 ms |
| `Lexer.diff` of two full lists | 0.1 ms |
| `PreprocessorScan.scan` of the same text | 0.6 ms |
| ShaderToy regex, run per keystroke today | 16.6 ms |

I did not measure on a phone. Even at twenty times slower, a full tokenization is 50 ms on a background thread for a document far larger than a typical shader; a 300-line shader is under 5 ms. Incremental lexing would add state and bugs for no visible gain. The same document needs 9,441 coloured spans when it is loaded, and by the maintainer's 2016 figures a span costs about 0.2 ms to set on an old phone. So the editor must be incremental in **which spans it touches**, and for large files in how many it holds at all.

## 3. Options

| Option | Build | Review upstream | Keep | Makes possible |
| --- | --- | --- | --- | --- |
| A. Leave it, fix bugs in place | Defects 1 to 3, 8, 11, 12 are a few lines each. Defects 4 to 7 mean editing the 1,048-line lexer and adding token types | Easy for the first group; the second touches code no test covers | 2,040 lines, two scanners, the delayed-return trick | Fixes what users reported. Does not give project mode coloured directive lines or one definition of a comment |
| **B. New tokenizer, shared; shallow outline later** | About 400 lines in two PRs, replacing 2,000. Outline about 200 lines when needed | Small files, pure functions, tests in the same PR | One tokenizer, one word list of two arrays | Everything in section 2 that is real |
| C. Hand-written recursive-descent parser | 2,000 to 3,000 lines for GLSL ES 3.00 with error recovery; eight or more PRs | Hard: grammar code is long and uniform | A grammar to track for every language revision | The speculative row of section 2, unreliably: GLSL is preprocessed, and macros and `#if` halves break any parser that runs on unpreprocessed text |
| D. Generated parser (ANTLR or similar) | A grammar file, a build plugin, a runtime library, generated classes in the APK | The maintainer reviews a grammar and trusts a generator | A new dependency and build step in an app that has six libraries | As C, and not tolerant of half-typed code, which is what an editor sees most of the time |
| E. tree-sitter | A native library per ABI, JNI bindings, an NDK build. The app builds no native code today. `tree-sitter-glsl` extends the C grammar; one package page reports about 150,000 lines of generated C. The Android binding I found says in its README that it is no longer maintained | A native toolchain and a foreign grammar | Native crashes, ABI splits, F-Droid build recipe | Incremental, error-tolerant syntax trees. Its strength, incremental parsing, solves a problem the measurements say this app does not have |
| F. TextMate grammar | A regex engine with Oniguruma semantics (a Java port exists) and a grammar interpreter, or a whole editor widget that bundles them | A JSON grammar of regexes, which is what the app left in 2023 | A second regex dialect | Highlighting only. Nothing for completion, includes or the converter. Wins when many languages are needed, which is not the case |

How much of GLSL has to be understood for which benefit:

- **A tokenizer is enough** for colours, comment awareness, finding directive lines and their arguments, the completion prefix and context, "does this file mention `backbuffer`", and "does it define `mainImage`".
- **A scan of top-level declarations** (track brace depth; at depth zero recognise `struct Name`, `type name(`, `type name;` and `#define NAME`) is enough for completing the file's own names, colouring user types consistently, choosing an unused name and an insertion line for Add texture, attaching an input directive to its `uniform`, and the converter's sampler declarations. It needs no expressions and no statements.
- **Only a full parser** gives scope-aware completion, checking member access and swizzles, signature help, errors before compiling, formatting and rename. None is requested.

One option outside this list deserves a sentence because it is the honest answer to issues 31 and 125: replacing `EditText` with a code-editor widget that draws only visible lines. That is a decision about the widget, not about language tooling; it is decision 4 below.

## 4. Recommendation

Option B, with the user-visible fixes of option A done first in the existing code.

### The types

All in one new package without Android imports (I call it `syntax` here), so `project/` can use it and it runs in JVM tests.

| Type | Responsibility |
| --- | --- |
| `Tokens` | The immutable result of tokenizing one text: for each token its start offset, end offset, style and an "inside a directive" flag, in parallel `int` arrays; the start offset of every line; `indexAt(offset)` by binary search. No token objects, nothing mutable after it is returned |
| `GlslLexer` | `static Tokens lex(CharSequence)`. The only code in the app that knows what a comment, a line continuation, a number, a directive line and a quoted path are. Total: it accepts any input, never throws, and every token lies inside the text. Gone since stage 5 of the syntax tree: that only code is now the tree's lexer, which the editor reads through `GlslSyntax` and the build through `RawLine` (9.1) |
| `GlslWords` | The word list: a few string arrays (control flow, types, qualifiers, builtins) and `matching(prefix)`. Replaces the two tries, `TokenType`, and the switch in `Highlight` |
| `Style` | About twenty colour classes, as `Highlight` has today but without resource ids. The widget maps a style to a colour |
| `Syntax` | The seam for file types (below) |
| `Outline` (later) | `static Outline of(Tokens, CharSequence)`: top-level declarations with name, kind and range |

Design points that answer the defects:

- **Positions have one owner.** A token's range is in UTF-16 offsets of exactly the text that was lexed, which is what `Editable` and `String` use. Lines come from the line table; `\n`, `\r\n` and `\r` each end one line, the same rule `SourceText` applies. Columns are computed on demand. There is no code-point index and no `short`.
- **Comment state has one owner.** A comment is a token, also when it is unterminated. Whoever needs "the text without comments" blanks those ranges; nobody scans for `/*` again.
- **Directive lines are a mode of the lexer**, entered at a `#` that is first on its line apart from whitespace and comments, and left at the end of the logical line. In that mode a `"` starts a string token that runs to the closing quote. That is what makes `#include "lib/noise.glsl"` and `#pragma se input "textures/paper.png"` one coloured string, and it is the rule `PreprocessorScan` already uses to protect `//` inside a path.
- **The type guess becomes a visible step.** The three rules of today (after `.`, after `struct`, identifier followed by identifier) are applied while the arrays are still private to the lexer. No delayed return, no mutation after publishing. When the outline exists, declared struct names are coloured everywhere they appear.
- **Punctuation needs no types.** All operators have one colour, and today that colour equals the text colour. One style, one token per character; the 45 operator types and the 200-line switch over them go. A consumer that needs `{` reads the character.
- **A token never spans a line continuation**, except a comment. `flo\` newline `at` is two identifiers. The old lexer joins them, as GLSL ES 3.00 does; I recommend dropping that because it complicates every character read and nobody writes it. A continuation between tokens keeps the directive open, which is the case that matters (multi-line `#define`).

A sketch of the seam, to show its size:

```java
interface Syntax {
	Tokens lex(CharSequence text);                                   // any thread
	List<String> complete(Tokens tokens, CharSequence text, int cursor);
}
```

### How the editor updates

1. On every edit the widget records the **dirty range**: the smallest range of the current text that covers everything typed or deleted since colours were last applied. This is arithmetic in `onTextChanged`.
2. It tokenizes the whole text on the background thread and posts the immutable `Tokens` with its revision. A result for an older revision is dropped. Nothing on the UI thread waits for the background thread.
3. When colours are applied, the range to restyle is the union of the dirty range and the range in which old and new tokens differ (common prefix and suffix, without the overlap of defect 1), widened to whole tokens. Spans in that range are cleared and set again for coloured tokens only.

The dirty range repairs what editing did to spans (issue 192). The token comparison catches effects at a distance, such as typing `/*`. Step 3 is a pure function of two `Tokens` and a range, so it is tested on the JVM without Android.

Whether colours are applied after the pause, as today, or as soon as tokens arrive, is decision 3. Whether spans exist only for the visible lines is decision 4.

### How a second file type plugs in

The editor holds one `Syntax`, chosen where a file is opened from the language of the file. The language comes from the file's name through the one table of SPEC 2.1, which today gives GLSL for every text file. That is one lookup, not a registry. A JSON syntax for the manifest would be about fifty lines if someone wants it; I would not write it now. A script language gets a lexer and a word list of its own and reuses `Tokens`, `Style` and all of the editor. Nothing else should be built for file types that do not exist.

**As built.** The editor came to colour line by line (EDITOR.md), so the seam is the line lexer and what hangs off it, not the sketch above. `syntax/Syntax` is an interface of four methods, and the editor knows a language only through it (the second row as section 8 changed it):

| Method | What the editor does with it |
| --- | --- |
| `lexLine(line, breakFollows, state, out)` | `LineStyles` colours the visible lines with it and continues in the background; the state a line passes on is one byte, so a language has 256 states |
| `knowledge(maxSymbols, maxChars)` | `Analysis` reads the whole text with the builder it returns, off the main thread, and keeps the `Knowledge` it builds (section 8); `null` means the language knows nothing of a text, which is then not tokenized for it |
| `complete(line, column, lineStart, known, current, extraWords, offer)` | the strip above the keyboard; the words reach the host through `offer`, so there is no result type per language. The editor calls a form that also takes what `names` read of the last analysed text and where the current text stops being that one, if the caret is before that place, or if the two differ, and the text goes on up to the caret, only in what opens or closes no scope: anything but `{`, `}`, `;`, `#`, `/`, a quote or a backslash. A reading keys old is then asked there, or where the caret's word starts if that is earlier, which it reads as the text is. A `(` or `)` changes scopes only where `type name (` stands in a function's body, which the compiler refuses anyway, and the next analysis corrects that. Where they differ in anything else (a brace, a `;`, a comment, a directive), the strip offers no names of the text until the analysis of the text arrives, since any of these can open or close a scope before the caret |
| `indentation()` | `AutoIndent`: the line comment a new line continues, the characters that add a level at the end of a line, and those that open and close one anywhere |

`LineStyles` holds the file's one syntax; `Analysis`, completion and the indentation of `EditCommands` take it from there. The tokens of a line (`LineTokens`, `LexedLine`), the styles (`Style`) and what a language knows of a text (`Knowledge`, section 8) are shared by every language. `GlslSyntax` is GLSL's implementation; it hands each call to GLSL's own classes (the syntax tree's lexer through `RawLine` since stage 4 of section 9, `GlslKnowledge.builder`, `GlslCompletion`). The characters of a word, for double-tap selection and the completion prefix, are the same for every language today (letters, digits, `_`) and are not part of the seam. A test keeps the generic classes free of GLSL names. A database shader is always GLSL; a file of a folder gets the syntax of its language.

**JSON, the second language.** `JsonSyntax` is 150 lines with its checks of numbers and escapes: strings with their escapes, numbers by JSON's grammar, `true`, `false` and `null`, punctuation, and the invalid style for what cannot be JSON, an unterminated string or a bad escape among it. A JSON string holds no line break, so every line starts in the same state and nothing is carried. It completes nothing, collects nothing, and indents after `{` and `[` until they close. Markdown and the shading languages v1 does not run get `PlainSyntax`: no colours, no completions, the indentation of the line before. All three are rows of the one table (SPEC 2.1), the same rows that tell the build what may run; there is no second table from names to languages.

**The manifest.** `shader-project.json` in a folder's root is JSON with completions: in a string where a key stands, the two keys SPEC 1 knows; in the string after `"entry":`, the files in the root that may be shaders by their names (text by the name hint, a language that runs). `OpenProject.syntax(path)` decides this, because only the project knows which file is the root's manifest; it lists the root once, off the main thread, and the names arrive in the syntax when listed. Any other `.json`, a `shader-project.json` deeper in the tree or opened alone, is plain JSON; whether a deeper one, which SPEC 1 makes a manifest, gets the same help is not decided. The manifest's errors are the build's: the parser reports an unknown key, a wrong version or a bad entry with its line, the build carries it like a compile error, and the editor marks the line and shows the message under it when the manifest is the open file, after the same delay. When nothing runs, the build still reads the manifest and reports what is wrong with it, since an invalid manifest is then often the reason. The manifest's language does not run, so Run this file is not offered on it.

**What a script language would add.** A lexer whose state carries more than GLSL's comment and directive bits: a template string that goes on over lines (and the expressions inside it), and whether a `/` after the previous token starts a regular expression or divides, which needs the kind of the last token as GLSL's type guess already does. A word list for its keywords and builtins, and an outline builder if its declarations should complete. Both fit the 256 states of a line and the four methods. What the seam does not give, and no implementation can add: types, scopes and go-to-definition. The editor asks a language for the words that may follow a prefix, never what a name refers to.

The seam costs no allocation per line: a line was tokenized into the same reused `LineTokens` before, through one static call, and now through one interface call. Measured on a desktop JVM before and after, for 50,855 lines (bundled samples repeated): colouring all of them in the background 18 ms both times, colouring 5,000 visible lines 2 ms, one keypress in the middle with 50 lines shown 0.08 ms, the analysis 25 ms.

### How the project-mode scanner relates to it: one shared layer

With the fix that is in review now (fork PR 39 and the `prepare-fix-*` PRs stacked on it), the build decides host directives from one scan of each file, in `PreprocessorScan`, and carries a record per line through assembly instead of scanning assembled text again. That is the right shape, and it leaves exactly one place in `project/` that decides what a comment and a directive are: about 70 lines in `PreprocessorScan` (`stripComments` and `parse`).

I recommend that those 70 lines read `GlslLexer`'s tokens instead of scanning characters themselves. (Since stage 5 of the syntax tree they read the tree's lexer, `RawLine`, and `GlslLexer` is gone.) `PreprocessorScan` keeps its API (lines, directives, conditional depth) and everything above it stays as it is: `HostDirective` keeps its argument grammar, `SourceAssembly` its line records, the strict rules of the spec (one physical line per host directive, no block comments on it) stay in `project/`, where they are policy and not lexing.

Why one layer and not two that stay separate:

- The defects the review found in `project/` had one cause: text was understood more than once. Two tokenizers in one app are the same cause one level up, and they already disagree on three inputs.
- The editor is about to show project files. What it colours as a directive, a path or a comment should be what the build treats as one. With one lexer that holds by construction.
- The cost is one refactoring PR of about 60 lines each way, guarded by the 200-odd existing project tests.

Why the sharing stops there: assembly works in lines and must reject what it does not support; the editor works in offsets and must tolerate anything. Forcing both onto one data model above the lexer would couple them for no gain. Further consumers move to tokens only when that deletes more code than it adds; candidates are the regex tokenizer in `HostDirectives.declaration`, the `backbuffer` regex in `PassGraph`, and the converter's sampler regex, where "is this declaration inside a comment or a macro body" (review findings 2 and 24) becomes a lookup.

This is the last step of the core sequence and the one with the least user-visible value. It can be declined without affecting the others (decision 2).

### Builtin uniforms (plan item E14)

`UniformTable.BUILTINS` is a list of 39 `UniformDef` entries with name, GLSL type and description; the Add Uniform list already reads it. For completion, the widget passes the table's names to the completion step as extra words. That is the planned small change and it needs nothing from the rewrite: it works against `Lexer.completeKeyword` today and against `GlslWords.matching` afterwards. Two cautions:

- Fix defect 3 first. A builtin uniform is mostly typed inside an expression (`gl_FragCoord.xy / res▮;`), which is exactly where completion is silent today.
- Do not colour builtin uniform names by name. `time`, `offset`, `light`, `frame`, `linear`, `second` and `date` are ordinary variable names in shaders that do not declare the uniform. Colour them only when the file declares that `uniform`, which is a job for the outline.

## 5. Delivery

I call this track L, next to E, M and X of the existing plan. Every PR follows that plan's rules: one idea, at most about 350 added production lines, refactoring apart from behaviour change, ★ marks a PR that changes behaviour. Line counts are estimates.

**How behaviour is pinned first.** L1 adds tests and changes no production code. A helper turns a source text into a string of the same length with one letter per character for its colour class, so a test reads:

```java
assertStyles(
		"float x = 1.0; // hi",
		"ppppp.....nnn..ccccc");
```

About forty such cases cover ordinary code and every input of section 1, with the wrong ones marked as wrong. Two properties run over every bundled sample: tokens are ordered, disjoint and inside the text; and, while both lexers exist, old and new produce the same string. `Lexer.diff` and the completion lookup get direct tests. From then on the behaviour change of any PR in this track is the diff of those expectation strings, which a reviewer can read. This is text for a pure function, not golden-image infrastructure.

| PR | Change | Users see | Tested how | When |
| --- | --- | --- | --- | --- |
| L1 | Tests that pin tokenizer, diff and completion lookup as they are | Nothing | They are the tests | Now |
| L2 ★ | The diff's prefix and suffix may not overlap (defect 1) | Inserted text that resembles its neighbours is coloured | JVM: the two inputs of defect 1 | Now |
| L3 ★ | Restyle the edited range, from a dirty range kept by the widget (defect 2) | Issue 192 is gone | JVM for the range arithmetic; emulator for both reproductions in the issue | Now |
| L4 ★ | The completion prefix is the word that ends at the cursor (defect 3); none inside comments | Completions appear inside parentheses and before `;` | JVM | Now, before E14 |
| L5 | Skip the ShaderToy regex unless the text contains `mainImage` (defect 12) | Nothing but speed | JVM: same conversions as before | Now |
| L6 | `syntax` package: `Tokens`, `Style`, `GlslWords` with today's word list, `GlslLexer`. Unused. Two PRs if it exceeds the limit: the word list, then the lexer | Nothing | L1's cases run against both lexers; each intended difference is listed in the test; a fixed-seed random-input test for "never throws, tokens inside the text" | Any time after L1 |
| L7 ★ | The editor uses `GlslLexer`. Removes `Lexer`, `Token`, `TokenType`, `TrieNode`, `CharIterator` and the switch in `Highlight`: about 2,000 lines | Paths in directives are one coloured string; directives after comments and continued macros are coloured correctly (defects 5 to 7); no crash on a trailing surrogate (8) | The expectation diff of L1; emulator, bundled samples by eye | After L6. Before M10 |
| L8 ★ | The word list is GLSL ES 1.00 and 3.00 for fragment shaders (defect 4) | `gl_FragColor`, `texture2D`, `true`, `attribute`, `varying` and the rest are coloured and completed; names that do not exist on this platform are no longer offered | Expectation diff | After L7 |
| L9 | Test: `PreprocessorScan` and `GlslLexer` agree on comments and directive lines for the bundled examples and the tricky inputs | Nothing | It is the test | After L6 and after the scanner fix has merged |
| L10 | `PreprocessorScan` reads comments and directives from `GlslLexer` | Nothing | The existing project tests, unchanged | After L9 |
| L11 | `Outline`, and declared type names coloured everywhere | User types are coloured consistently (defect 10) | JVM | After L8 |
| L12 ★ | Completion offers the file's own functions, globals, macros and types | As stated | JVM | After L11 |
| L13 | Measure typing, scrolling and deleting with a 5,000-line shader on the emulator and a real device, before and after L5 | Nothing | A written measurement | After L5 |
| L14 | Superseded by EDITOR.md: colouring only visible lines is a property of the new editor view, not built on the old widget | — | — | — |
| L15 | Superseded by EDITOR.md: colours follow typing in the new editor view | — | — | — |

Notes:

- **What can go now.** L1 to L5 touch only `highlighter/` and `widget/ShaderEditor.java`. Both are byte-identical to upstream `master` on this branch, and no open PR touches them. Each fixes something a user can see in the released app.
- **What must wait.** L9 and L10 wait for the scanner fix (fork PR 39 and the `prepare-fix-*` PRs stacked on it), because they read and then change `PreprocessorScan`. Nothing else in this track depends on `project/`.
- **E14** goes after L4. If it lands before L7, L7 carries it over; the seam is "a list of extra words".
- **M10** (file list, per-file text) should find L7 merged, so that choosing a `Syntax` per file lands on the new seam and is part of M10, about 30 lines.
- **Completion inside host directives** (commands, option keys, file paths) belongs to M12, where the file list and Add texture arrive. It needs the directive tokens of L7 and the option names from `HostDirective`.
- **Removed along the way.** `ShaderEditor`'s regexes for `main` and `mainImage` and for the uniform insertion point become outline lookups in L11 or M12. `ShaderSourcePreparer` and its regexes are already scheduled for deletion in E17.
- Every ★ PR is checked on the emulator by its author, as the standing rules require.

Net effect of L1 to L10: about 700 production lines added, about 2,100 removed.

## 6. Decisions taken

| Question | Decision |
| --- | --- |
| Scope | Fix the reported bugs in the existing code first, then replace the tokenizer. No parser, no native or generated parser |
| One lexical layer or two | One: `PreprocessorScan` reads the new tokenizer's output (L9, L10) |
| Where the early fixes go | L1 to L5 are proposed directly to upstream `master` as ordinary bug fixes, and land on the integration branch as well |
| Large files | Measure on a device after L5; then colour only the visible lines and draw only visible line numbers |
| When colours update | The update delay exists because highlighting is slow. Once that cause is fixed and measured, colours update as tokens arrive and the delay no longer applies to highlighting. Checked on a real device with several keyboards before it ships |
| Outline | Built right after the new tokenizer (L11, L12 follow L8), not deferred to M12 |

## 7. What was checked when this was written

Checked in this session:

- Read in full: every file in `highlighter/`; `widget/ShaderEditor.java`, `LineNumberEditText.java`, `LineNumbers.java`; `adapter/CompletionsAdapter.java`; `fragment/EditorFragment.java`; `project/PreprocessorScan`, `SourceText`, `SourceMap`, `SourceLocation`, `SourceAssembly`, `HostDirectives` as they are on this checkout; `opengl/UniformTable.java`; the review `project-chain.md`; the plan `IMPLEMENTATION.md`; SPEC 1 to 3, 8, 9; UX 3, 4, 6; ENGINE 2.2 and 4; EXAMPLES 3. Searched, not read in full: `HostDirective`, `LegacyShaderConverter`, `ShaderSourcePreparer`, `PassGraph` (their regexes and scanner use).
- Ran, against the classes compiled from this checkout: every row of the defect table marked "ran"; the scanner disagreement; the timings; the trie count; `TokenListUpdater` after shutdown. The programs lived outside the repository and are deleted.
- Upstream issues 24, 31, 45, 54, 75, 82, 125, 176, 192 and 237, with comments, and the list of open issues.
- `git log` for `highlighter/` and `ShaderEditor.java`, and the diffs of the fix commits named above. `git diff upstream/master..HEAD` for the editor files is empty.
- The description and file list of fork PR 39, to know the shape of the scanner fix, and the file lists of all open fork PRs: none touches the editor or the highlighter.
- The debug APK: 12.4 MB; the only native libraries in it come from CameraX.

Not checked:

- **Nothing ran on a phone or emulator.** Every statement about spans, crashes in `setSpan`, keyboards and drawing cost is reasoned from the code and from the maintainer's 2016 measurement. Timings are from a desktop JVM; the phone estimates are a stated multiplier, not a measurement.
- Whether the editor view is ever detached and re-attached (defect 11).
- The GLSL ES specifications themselves. That 3.00 processes line continuation before tokens and comments, and that 1.00 under the ES 2.0 API need not support it, comes from a web search (an ANGLE commit message), not from the spec text.
- tree-sitter and TextMate: I built neither. The statements about `tree-sitter-glsl` and the Android binding come from one web search ([tree-sitter-glsl](https://www.github.com/tree-sitter-grammars/tree-sitter-glsl), [android-tree-sitter](https://awesome.ecosyste.ms/projects/github.com%2FAndroidIDEOfficial%2Fandroid-tree-sitter), [ANGLE line continuation](https://android.googlesource.com/platform/external/angle/+/26e355b83%5E%21/)). Library sizes for ANTLR and for a TextMate interpreter, and the existence of a Java port of the Oniguruma regex engine, are from memory; no sizes are stated for that reason.
- The scanner fix beyond PR 39's description. L9 and L10 assume `PreprocessorScan` remains the one per-file scan; if the merged fix differs, L10 is re-planned against it.
- The line estimates for the new code and for options C and D. I wrote no implementation.
- The release APK size, and the old lexer's behaviour for inputs other than those listed.

## 8. Code knowledge: a parser after all (2026-11-15)

The owner asked for what section 2 called speculative: documentation for built-ins and for one's own functions, help with a call's arguments, go to definition, usages and rename, struct fields after a `.`, an outline. A study with a measured prototype (branch `spike/code-knowledge` on the fork, not merged) answered what the editor can know about code, how fast, and through which seam. Decided on its numbers: **the editor gets a hand-written, error-tolerant GLSL parser, behind one seam, in two halves.** This section wins over the "Parser: no" of the Answer, over option C's verdict in section 3 and over the "Scope" row of section 6.

### 8.1 Why the answer changed

- **The features are requested now.** A tokenizer and a scan of top-level names cannot choose between the forms of `mix` by its arguments, cannot say which declaration a name means inside a function, and so cannot rename.
- **It is cheap.** Measured on a desktop JVM (a phone is about ten times slower), a full parse of a whole file with the type of every expression: 0.7 ms at 1,000 lines, 3.8 ms at 5,000, 38 ms at 50,000. The analysis it replaces, which lists top-level names, takes 0.4, 2 and 21 to 23 ms: two thirds of either is making the tokens. A keypress costs the main thread 3.5 to 6 µs at any size and stays there, because parsing runs where the analysis runs: off the main thread, after typing pauses.
- **Section 3 feared macros and `#if` halves.** Measured: all 56 bundled shaders and examples parse without a problem and 99.8 % of their expressions get a type; of a file written in the roughest ShaderToy style, 297 of 300. What stays unknown is a macro that expands to code that is no expression, and what is unknown shows as nothing, never as an error.
- **It is more tolerant than the scan it replaces.** The outline counted braces and waited: below a missing `}` it found 18 of 34 functions in one test and 75 of 151 in another. The parser's rules (8.3) keep all of them. 2,127 half-typed and 20,000 randomly damaged texts: no failure.
- **No dependency.** Hand-written, about 2,500 lines for both halves. A generated parser's runtime alone (ANTLR 4.13.2: 326 KB) is three times the size of all of it, and is not made for half-typed code.

What stays as decided: no incremental parsing (a whole file of 5,000 lines is milliseconds, one function is microseconds), no macro expansion (it would move every position), no error marks of the editor's own (its knowledge is more generous than the compiler's and blind behind some macros: it helps, it does not judge).

### 8.2 The seam

`Syntax` keeps four methods. `outline(…)` became `knowledge(maxSymbols, maxChars)`: it returns a builder that `Analysis` feeds the text line by line, as before, and that builds a `syntax/Knowledge`: what the language knows about that version of the text. A knowledge never changes; the editor holds the one of the last analysis and knows for which revision it was made. `complete(…)` takes it where it took the outline.

| `Knowledge` | Answers | Used for |
| --- | --- | --- |
| `symbols()` | The declarations of the text in its order, each a `Symbol` | The outline, Go to name where the scope cannot tell what the programs compile (`Scope.compiled()`, below). The names completion offers come from the syntax tree since stage 4 (`ShaderTree.declarations`), the struct names that are coloured since stage 4's first PR. Completion offers neither a macro's parameters inside its replacement text nor a local that a macro's expansion declares, before stage 4 or since |
| `at(offset, word)` | What `word`, which stands at `offset`, refers to: a function with every form it is declared in, else one symbol, or nothing. Since stage 4 the tree's `Meanings` say it (9.12) | Look up, go to definition, the call in the strip |
| `links()` | The files the text includes (its text is part of this one) | Files knowing each other (8.5), following a path |

`folds()` was removed in stage 4: nothing asked it. Since then `Syntax.knowledge(reading)` makes the knowledge from what `Syntax.names` read, the syntax tree; the builder fed line by line is gone.

For the strip `Syntax` has a fifth method, `call(lines, line, column)`: the call the caret is an argument of, as the name called and the number of the argument, from the tokens before the caret alone, on the main thread, per keystroke. GLSL scans back to the open parenthesis that follows a name, over at most 20 lines and 400 tokens, so its work does not grow with the file (0.2 µs on a desktop JVM); a name right behind a type or another name on its line is a function being declared, so there is no call (`float ring(vec2 p`), but in a directive, where a macro's name comes first; a language without calls answers null. What is called is then asked of the knowledge and the scope, and for a built-in of the docs.

Beside it stands `Knowledge.Scope`: what is declared outside of a text and known in it. The editor is given one with the document it shows and asks it at the moment it needs to: `names()` for completion, `find(word)` for what a word refers to in another file, `compiled()` for what the text itself declares in the arms the programs compile with what its includes define, which Go to lists before the included files (null where no program compiles it with another file; then Go to lists `symbols()`). Plain text and a shader of the database have the empty one.

A `Symbol` is a name, a kind (function, variable, uniform, constant, macro, type, parameter, field, include), its **detail** (how the language writes it: `vec2 flow(vec2 p)`, `uniform vec2 resolution`, the line of a macro), its **documentation** (the comment that belongs to it, 8.4), the place of its name and of the whole declaration, its **parts** (the parameters of a function or macro, the fields of a struct) and, once it is handed to another file, the file it comes from.

Three points of its shape:

- **`at` takes the word and the offset.** The editor always has the word, from the line's tokens. The offset says from where the word is seen; until names have scopes (half 2) it is not needed, and it lets a knowledge of an older text still answer while the user types.
- **Usages are not part of it yet.** `occurrences(symbol)` needs scopes to be right (a local hides a global), so it arrives with half 2 and not as a method that is wrong until then.
- **Nothing of it is GLSL.** JSON and plain text build no knowledge and the editor holds `Knowledge.NONE`; a language that only knows its brackets would answer `folds()` and nothing else.

### 8.3 The parser, in two halves

**Half 1, declarations** (this change set). It reads top-level declarations: functions with every overload and their parameters, global variables, uniforms and constants, structs with their fields, `#define` names with their text and parameters (not expanded), the comment that belongs to each, and exact ranges. Function bodies are not read, only their braces are matched. It replaces the outline's scan; there is one model of a file's structure.

**Half 2, statements and expressions** (later): scopes, the type of every expression, overloads chosen by argument types, usages, rename, members after a `.`.

Both read the text one top-level declaration at a time from the line lexer's tokens, so memory does not grow with the file: what is kept is the declarations, bounded as the outline was (10,000 symbols, 524,288 characters of their names, texts and comments).

Since stage 4's PR 4 the syntax tree reads all of this, and half 1 (`GlslDeclarations`, `GlslStatement`, `GlslSymbols`, `GlslLocals`) is gone; see 9.12. Half 1 as built (`GlslDeclarations`, `GlslKnowledge`), against the scan it replaced, on a desktop JVM with the bundled shaders repeated: 0.46 ms for 1,000 lines (the scan: 0.40), 2.5 ms for 5,000 (2.0), 27 ms for 50,000 (22), of which the line lexer alone is 15. It keeps 39 KB, 192 KB and 1.9 MB (the scan: 5, 84 and 828 KB), because a symbol now carries how it is written, its comment and its parts.

The rules that make it tolerant, each a thing GLSL cannot mean:

1. **A function head inside a body ends that body.** GLSL has no nested functions, so `float f(vec2 p) {` inside a body means the body lost its `}`. Everything below a missing brace stays known.
2. **A declaration that lost its `;` ends where a new line starts another**: at a declaration's keyword, or at a type or name that follows a name, a number or a closing bracket, which no declaration continues after.
3. **A name needs a type before it to be declared.** `x = y` on one line and `z = 1;` on the next declare nothing.
4. **After `#else` the nesting is what it was at `#if`**, so a function head written once per branch with one body counts its brace once. Code between `#if 0` and its `#else` or `#endif` is not read; every other branch is, so the outline has the names of all of them.

#### How the reader is built

Three classes, each with one job:

| Class | What it is | Lives for |
| --- | --- | --- |
| `GlslStatement` | The tokens of one statement: what each is, its text once with single spaces, where it stood. Answers where the words it starts with, a pair of brackets or a declarator end, and which of its words is the name it declares | One statement |
| `GlslSymbols` | A function from a statement's tokens to what they declare: function with parameters, variables, struct with fields, block. Reads nothing else and keeps nothing | A call |
| `GlslDeclarations` | The reader: one pass over the lines, fills the statement, asks `GlslSymbols` when it ends, keeps the symbols within the budget | One text |

**The name a statement declares** is the last of the words it starts with, if it is a name and a type or another name stands before it; what stands before those two qualifies them, whether GLSL knows the word or not. So `uniform PREC float speed;`, `COMPAT_VARYING vec4 TEX0;`, `static const float x = 1.0;` and `inline float2 f()` declare `speed`, `TEX0`, `x` and `f`: macros for a precision or a qualifier and words of other shading languages cost no name. The same rule reads a parameter and a field. The scan this parser replaced took "the last name before `;`, `,`, `=`, `[` or `(` that a word precedes"; over a macro-heavy corpus (libretro's GLSL shaders, 604 files, 29,287 names) the parser now finds every name the scan found and 25 more.

The reader is one state machine and stays one class: its parts read the same token stream and must agree on its order. Every token is a comment, part of a directive, or code, tried in that order:

| Part | Its state | Ends |
| --- | --- | --- |
| Comment | The comment lines right above the line being read; whether the line before left a comment open, which the lexer tells | A line of code or an empty line |
| Directive | What the directive expects next, as one enum (`COMMAND`, `DEFINE`, `MACRO`, `PARAMETERS`, `TEXT`, `IF`, `IF_ZERO`, `INCLUDE`, `PRAGMA`, `HOST`, ...); the macro being defined. Per open `#if`: where the code reader was, and the level `#if 0` disabled code at | With its line, unless the lexer tells that it goes on; `#endif` |
| Code | The mode, the statement, how many of its brackets are open, the comment above its first token; in braces their depth and the function whose body is read. Beside it the words read last, from one that began a line or a statement on, with the end of the code before them, their line and the comment above them | The end of the declaration |

What each event keeps and clears:

| Event | Effect |
| --- | --- |
| A line ends | The comment above is cleared unless the line was nothing but comment. A directive that does not go on ends: its macro is declared, `#if 0` starts to disable code |
| `{` outside of an initializer | `TOP` to `BODY` for a function (declared at once, its range grows with the body) or for nothing, to `FIELDS` for a struct or block (the statement goes on). Open brackets are forgotten: no `{` stands in them |
| `}` that closes the fields | `FIELDS` to `TOP`; the statement goes on to its `;` |
| `}` that closes the body | `BODY` to `TOP`, the function ends there |
| Recovery, see below | `FIELDS` or `BODY` to `TOP`; in `TOP` the statement before the words is declared. The words become the statement, with their comment |
| `#else`, `#elif` | The mode, the depth and the function are what they were at `#if`; the statement and the words read last are dropped if it began in a body. Open brackets are not restored |
| The text ends | A directive, a body and a statement end where the last code did |

**Recovery is one rule with one way out.** What is being read (a body, the fields of a struct, a declaration that did not end) is left only for what can start a declaration outside of it **and** cannot go on with it; and never for a line that merely looks like a declaration, since a parameter list, a struct and a body all go on with `type name` lines of their own. Two things qualify:

- a function head, `type name (` with any qualifiers before it, that began a line or a statement. Among fields any such head counts, since a field has no `(`. In a body and in a declaration that did not end, the type must be a built-in or a struct declared above, since an unknown word before `name(` may be a macro there;
- `uniform`, `varying` or `attribute` at the start of a line or a statement.

`recover()` then ends what was being read at the end of the code before those words and goes on with them as the statement. Besides that rule, two things are no recovery but belong to it: a `{` inside `(` or `[` outside of an initializer means they lost their closing ones (`float f(vec3 p {` is a function), and a declaration that lost its `;` ends where a new line starts another (rule 2). The acceptance table is `GlslRecoveryTest`: 39 rows over an expression, parameters, fields, a body, conditional branches and statements, each context once written over several lines as it may be, where nothing must be left, and once with its delimiter missing, with a comment before the candidate, and at the end of the text; every row is also read cut at every character.

Known gaps of recovery:

- A function head among fields or in a body must begin its line or statement; behind a stray character on its line it is not seen.
- A declaration that a conditional cuts in two goes on from its last branch: a parameter list with one parameter per branch declares the function with the parameters of the last one. A declaration that a branch began and did not end ends with the branch, and what it says so far is declared, so each branch declares its own.
- In a body, an `#else` that the first branch closed a brace before cannot open that scope again: what was declared in it is not seen in the second branch.
- A statement keeps 2,048 tokens and 16,384 characters. A token it does not keep inside brackets declares nothing, so a table of numbers may be as long as it likes; one outside of brackets, among fields or in the declaration of a body, may be a name that is lost, and the knowledge then says that it is not complete: nothing exact is answered from it.
- The fields of a struct without a name (`struct { float x; } s;`) are kept nowhere; the knowledge says that it is not complete.

Closed with half 2: a type and a name before `=` or `;` at the start of a line leave an open bracket (`float x = sin(` above `float y = 2.0;` declares both), since no parameter and no argument goes on like that; and `struct S` with no brace yet is a type, so `S` is coloured where it is used while its fields are still being written.

#### The caps, and what is shown beyond them

| Cap | Where | Beyond it |
| --- | --- | --- |
| 100,000 tokens, some 11,000 lines of code, however they are cut into lines (since the syntax tree, 9.4; before: 10,000 symbols, 524,288 characters, and 65,536 characters in a line) | the new editor, and what files know of each other | nothing of the text is known; what asks for a name says that the text is too large |

In every case the knowledge is of the text it was made of: a text that outgrows a cap gets its own, smaller knowledge, never the one of the text before. The editor may ask a knowledge of an older revision while the next is made; that is what `at`'s word is for, and nothing is drawn from it as fact.

#### Half 2: what was settled before its code

Half 2 reads the statements of bodies and answers three things half 1 cannot: what a name means at a place (a local hides a global), what type an expression has (the overload a call means, the members after a `.`), and where a declaration is used. These were its entry conditions; each is a decision, with what was rejected.

1. **What survives a statement: the type, as text, on the symbol.** `Symbol` gets `type`: for a variable, parameter or field its type as GLSL writes it without qualifiers (`vec3`, `float[2]`, `Ray`), for a function what it returns. It is not cut, unlike `detail`, and it crosses files with the symbol, so an included function is chosen by its argument types and an included struct has its fields. A parameter without a name is a part with an empty name, so a signature is whole: `float f(float, vec3)` has two parameters. A declaration's identity is its file and where its name stands; for a function, its name and the types of its parameters, so a prototype and its definition are one. Rejected: a syntax tree or type objects in the seam. Nothing but the language reads a type, and text is what it compares.
2. **Scopes are kept; uses are not.** A knowledge keeps, for every local and parameter, its name, its type, where its name stands, from where it is visible (behind its declarator, as GLSL says) and where its scope ends: six values in flat arrays, sorted by name, so "what does `p` mean here" is a binary search and a few comparisons. It keeps nothing per use. **Occurrences are computed when asked for**, by reading the file again with its knowledge: rename and "find usages" are rare and explicit, a keypress never needs them, and kept uses would cost memory with every use in every file. "Memory does not grow with the file" was said of half 1 and is now: it grows with declarations, locals included, under a cap.
3. **The type of an expression is computed when asked for, from tokens.** `GlslExpression` reads the tokens of one expression in a `GlslStatement` and answers its type as text, asking a scope what a name is. Nothing is stored. Per keypress it types what the call scan already bounds: the arguments of the call at the caret (20 lines, 400 tokens) or the expression before a `.` on the caret's line. **Gone since stage 4:** the syntax tree's expression nodes are typed when asked (`GlslTyper`, 9.11), and `GlslExpression` went with that.
4. **The budget and truncation.** Locals have a cap of their own, as many as symbols (10,000), and their names and types count against the three quarters of the characters that are not for names of declarations, so no local can cost a declaration its name. A knowledge says whether it is `complete()`: false when any cap cut it short or a statement had more tokens than it keeps. An exact answer (occurrences) is refused for a knowledge that is not complete or not of the text given; an approximate one (Look up, completion, the strip) is given from what there is.
5. **Who asks `at` by name only, and who from a place.** By name, offset -1: the Add uniform fix ("does the file declare it") and what a file asks of the files around it. From a place: Look up, the strip, and the types above. Only the second kind sees locals. While the user types, the knowledge is of the text a moment ago and the place is off by what was typed since; that is good enough to find the function around the caret, and a local declared a moment ago is known a moment later. Occurrences take the text and its knowledge together and say nothing otherwise.
6. **Positions stay UTF-16 offsets** into the text a knowledge was made of.
7. **Bodies are read by the same statement and the same recogniser.** A statement of a body that starts as a declaration does (`type name` and then `=`, `,`, `;` or `[`) is collected in the `GlslStatement` the reader already has, and `GlslSymbols` says what it declares; any other statement is dropped at its second or third token, so reading bodies costs their declarations, not their expressions. Scopes are the braces, the header of a `for`, and the parameters for the body. **The window of two words that half 1 first had in bodies is gone since half 1's rework and is not coming back**: what remains beside the statement is the one recovery candidate of all contexts (the words since the start of a line or statement), which also has to see a function head at the start of a line in the middle of a statement, where no statement begins. Every reader reads bodies; the mode without locals that the editor release builds ship once asked for went with stage 4, when that editor's completion moved to the syntax tree.
8. **No scope type in the seam beyond `Knowledge.Scope`**, which is what a file sees of other files. Scopes inside a text stay inside its knowledge.
9. **`tuning/ConstantContext` stays its own scan.** It asks, for one offset, what kind of bracket encloses it (the header of a `for`, `layout(...)`, an array size, a `case` label). The reader keeps declarations and scopes, not the roles of brackets; the one fact it could give, "inside a function", is three lines of that scan. (Since stage 3 of the syntax tree the scan is gone: the tree's CONSTANT nodes answer it, 9.9.)

#### Half 2, reworked: certain means proven

An independent review of half 2's first shape (18 findings) showed that its uses called places certain that were not: it asked a knowledge that reads every branch of every conditional, with scopes that ended at the wrong token, and a second, partial reading of directives beside it. A rename will change the user's text at the certain places, so this is the rule above all others, and the model that follows from it. It was written before the code.

**The rule. A place is certain only if it is proven: the program the compiler sees has that token there, and in that program the token means that declaration.** Whatever the model does not execute, cannot bound or cannot read is not certain: it is listed with its reason, or the question is not answered at all (null). No answer is better than a wrong certain one. This is enforced in one place, where a use gets its kind (`GlslUses.kind`, and `GlslUses.both` where one place is read more than once), and nowhere is a kind upgraded afterwards.

What follows is the model as it was written before the code, corrected where building it showed it to be wrong or too coarse; those places say so.

**State: the reader, the types and the editor's three features are built on it; the exact resolver is not landed.** A second independent review found the editor's side safe and the resolver still calling places certain that are not: each time in something it reasons about instead of executing (the arguments of a macro, a type written with a macro, a `#define` continued over a line end, what the app does to a text before it compiles it, a cut by a budget of its own, a symbol of an older text). Its next shape turns the rule around, a place is certain only when a short list of positive conditions holds, and is written down before it is built.

**One reader, two feeds.** The reader of declarations stays one reader, and the statement and the recogniser stay what it is made of.

- *For the editor* it is fed the lines as they are and reads every branch of every conditional, because an outline and completion want the names of all of them. What it says of a place then is approximate, and only Look up asks it; word completion, members after a `.` and the strip's argument types read the syntax tree since stage 4. Where it cannot know it says nothing rather than something likely: of several declarations of a name outside of functions a place means the one declared last before it (a macro defined behind a variable of its name, a variable declared behind the `#undef` of one); a type that is written with a macro (`VEC v`, also `vec3` when a `#define vec3` exists) is not known, and neither is a function with such a type. What it still gets wrong is a conditional that is decided off by anything but a literal `0`: after `#ifdef MISSING` it shows the local declared in that branch. That goes with the one preprocessor both feeds are to share, see the state below.
- *For an exact question* it is fed **the program**: the lines of one translation unit after the preprocessor ran, a root file with its includes in place and only the lines that are compiled. No conditional is left in that feed, so no declaration of one branch can be seen in another, and an include supplies its names from where it is included and only if that line is compiled. Nothing exact is ever asked of the editor's knowledge.

**The preprocessor is executed**, in order, by `GlslUses` in front of that feed:

- An environment of macros: a `#define` and an `#undef` take effect where they stand and only if their line is compiled; a macro is object-like or function-like (a `(` right behind its name), and a function-like one is used only before a `(`. `GL_ES`, `__VERSION__`, `__LINE__`, `__FILE__` and what the host says it defines (`SHADER_EDITOR`) are defined; another name the program never defines is undefined, except one that starts with `GL_`, which the compiler may define and is not known.
- A condition is read whole: every token of the directive over its continuation lines, without its comments. `#if` and `#elif` evaluate integer literals, `defined(X)` and `defined X`, `!`, `&&`, `||` and parentheses; `#ifdef` and `#ifndef` ask the environment. Anything else (a comparison, a macro as a number) is **not decided**.
- A branch that is decided off is not fed; a use in it is `INACTIVE`, and so is another `#define` of the name in it, which is what the name would be if the branch were compiled. Of a conditional that is not decided, the first branch that may be compiled is fed, so that the code keeps its shape; every place in any of its branches is listed as `CONDITIONAL`, and what the branches may have changed is not trusted behind it: a name that a branch defines or undefines is `CONDITIONAL` wherever it is used afterwards, and a name that a branch so much as mentions, since it may declare it, is listed from the conditional to the end of the function (or of the program, outside of one).
- **A conditional that is not decided has to stand between two statements, and each of its branches has to be whole statements**: it closes the brackets it opened and no others, and its code ends with a `;`, a `{` or a `}`. Then the code behind it is in the same scopes whichever branch is compiled. Otherwise, or if a branch includes a file, everything behind it to the end of the program is listed. (Corrected while building: the model first asked only that the branches open and close the same number of brackets. That is not enough: `if (c)` in one branch and nothing in the other have the same brackets, and decide whether the statement behind them is a scope of its own.)
- The payload of `#pragma`, `#error`, `#extension`, `#version` and `#line` is not code and holds no use. A word beside `##` is a fragment of another name and is never offered.

**Macros are not expanded**, so what an invocation may do is bounded from its text:

- What an invocation may do is told from the macro's text and from the text of every macro that text names, as they are defined where it is invoked.
- A name that stands in the text of a macro (not as its parameter) is `IN_MACRO` there. Where that macro is invoked and its text is more than an expression, the name is listed from there to the end of the function (of the program, outside of one), since the invocation may declare it and so hide it. (Corrected while building: an invocation whose text is an expression declares nothing, so `#define TWICE (x * 2.0)` leaves `x` certain behind `TWICE`.)
- An argument of a function-like macro is a use like any other only if the macro's text is an expression: no type, no keyword of a statement, no `{`, `}` or `;`, no `#` or `##`, and no two words in a row. Otherwise the argument is `IN_MACRO`, and its name is listed to the end of the function.
- An invocation of a macro whose text has `{`, `}` or `;` or a keyword of a statement may change where statements and scopes end: every place from there to the end of the function is listed; if its brackets do not balance, to the end of the program.

**A word is a use only where code refers to something.** In a body that is every name that is not being declared there. Outside of bodies it is a name behind the one being declared, in its initializer or its brackets; a name in square brackets before it (`float[N] a`); and, for a struct, the type before a name. The name of another declaration, of a parameter, a field or a block, and a word in the parentheses of a `layout` are no uses, whatever is declared under that name. (Added while building: without it a global `n` was "used" by a field `float n;`.) A function head with the name and the parameter types of the function asked about is another declaration of it, as a prototype and its definition are.

**Scopes belong to whole statements.** In a body the reader keeps a stack of frames, one for each statement that is not finished: a block; a `for` or a `while` with its header, whose declarations (also a `while (bool x = ...)`) are seen to the end of its whole substatement; an `if` with its condition, its statement and, if an `else` follows, that statement too; a `do` to the `;` behind its `while (...)`; a `switch`. A statement that ends ends every frame it was the last part of. This replaces the two special states a `for` had. Not read: a struct declared inside a function; it makes the knowledge incomplete.

**A conditional checkpoint is the whole continuation of the reader** (editor feed only; the exact feed has no conditional): at `#if` the reader keeps where it is, mode, depths, the function, the statement's size, the frames and how many locals there are; at `#else` and `#elif` all of it is put back, in every mode alike, and what the branch before declared in scopes that are still open is seen no further than that `#else`.

**What a declaration means is kept apart from how much of it is shown.** The parameters of a function become the locals of its body from the tokens of its head, whatever the budget does to the symbol's parts. And every limit that drops something makes the knowledge say that it is not complete: the caps of symbols, locals and characters, a symbol whose parts or texts were cut, a statement with more tokens than it keeps, more parameters or fields than a symbol keeps, frames or conditionals nested deeper than is tracked, and every place where the reader had to guess (a lost `;`, `)` or `}`, a text that ends inside a body). An incomplete program answers no exact question.

**Types:** a type that is not known never chooses a form and is never replaced by a likely one. A matrix that is not square is computed as GLSL says (`mat2x3 * vec2` is a `vec3`, `transpose` swaps), or not at all.

**Across programs.** A file may be compiled in several programs: every file that no file includes is the root of one. `Syntax.uses(sources, roots, symbol)` reads each program that may come to include the declaring file, and a place that more than one of them has is one place: certain only if it is certain in all of them; if it means the declaration in one and is not declared in another it is `NOT_INCLUDED`, if it means something else in another it is `REDECLARED`. A use that is certain but stands in a file that does not include the declaring file where it is read is listed as `NOT_INCLUDED` all the same, with the program that includes both, since the next program may include it without. A use that means another declaration of the name, made outside of functions in another file, is `REDECLARED`; that declaration itself is no place. If no program compiles the declaration (its include is switched off, or the files only include each other), its file is read as a program of its own. An include that cannot be found, or includes nested deeper than 16, leave the question unanswered.

**What is not modelled, and how it degrades:**

| Not modelled | Outcome |
| --- | --- |
| Macro expansion, `##`, `#` | The three rules above; a name built with `##` is not found |
| Comparisons, arithmetic and macros in `#if` | Not decided: both branches listed, what they touch listed behind them |
| What the compiler defines beyond `GL_ES` | Not known: not decided |
| A struct declared in a function, a struct without a name | Incomplete: no answer |
| A macro that opens or closes a brace the text does not | Everything behind it listed; in practice the reader cannot read what follows: no answer |
| A conditional that is not decided in the middle of a statement, or with a branch that is not whole statements | Everything behind it listed |
| Whether a new name is taken (`taken`) | Asked of the editor's knowledge, which reads every branch: a clash is a warning, and one too many is one |
| Text the reader has to recover from | Incomplete: no answer |
| Implicit conversions | GLSL ES has none; an argument fits a parameter only by the same type |
| Which form an unknown argument chooses | `AMBIGUOUS` |
| A member of a value of unknown type | `UNTYPED` |

**The review, finding by finding:** all eighteen are agreed with; two get another fix than the one proposed.

| Finding | Judgement |
| --- | --- |
| F1 a `for` ends at the first `;`, F2 `while` conditions | Agreed. Frames owned by whole statements |
| F3 a branch's local hides the other branch's global | Agreed, **other fix**: not branch identities inside the editor's knowledge, but exact questions asked of the preprocessed program, where the other branch does not exist; the editor's reader gets the coherent checkpoint |
| F4 macros and names conflated, F5 defines not executed, F6 conditions not read whole, F7 pragma payload, F8 `##` | Agreed. The executed preprocessor above |
| F9 matrices that are not square, F10 a default type for an unknown sampler | Agreed. Computed right; unknown stays unknown |
| F11 token cap, F12 budget drops parameters, F14 parts cap | Agreed. Identity apart from presentation; every cap makes incomplete |
| F13 an include reached is not an include executed | Agreed, **other fix** than an ordered scope: the include is fed in place |
| F15 argument types read the whole line | Agreed. Starts at the call's token |
| F16 a lookup walks every local of the name | Agreed. Each local knows the one of its name it hides; a lookup walks outward, at most as deep as scopes nest |
| F17 the other files are asked although the text knew | Agreed. Asked only when the text has no answer; answers kept per word |
| F18 places and clashes read a line and a file again for each use | Agreed. Texts, knowledge and line ends kept for one request |
| The reader's model (continuation, statements, identity apart from budget) | Agreed on all three. Kept: one reader, the statement, the recogniser. No class is added for the frames; they are the reader's state for bodies |

### 8.4 The comment that belongs to a declaration

1. The comment lines directly above it, with no empty line and nothing but comments between: `//` lines or a `/* */` block, their marks removed, joined.
2. Else a comment behind it on the line it ends on (the usual place for uniforms).

The Markdown of a doc comment (EDITOR 4.3) is read as `MarkdownRender` does: its words without their marks, a line for each block and each tag (`DocComment.words`).

A `#pragma se control` or `input` line between does not part them: the comment belongs to the declaration below it, unless one stands behind the declaration on its line, which then wins: what stands above such a line may be about the file.

A doc comment at file level that no declaration has by this rule describes the file (`GlslKnowledge.descriptions`): one with an empty line below, or directly above a directive other than `#define`, or above `precision`. One inside a function or struct, behind code, in code that is off or without its `*/` does not. `DocWriter` puts its Markdown back with its marks and indentation, and breaks only changed paragraphs anew; a new one goes on the first line or below `#version`.

A comment separated by an empty line is about the file or a section. This is what the bundled examples already do: functions have their lines above, uniforms their words behind.

### 8.5 Files know each other

A shader is several files: `#include` pulls text in, an input names another pass. The language knows no paths: what a file sees of the others is read as the build reads it, in the programs that compile the file (`project/IncludedNames`, from `BuiltTrees`): each pass with its includes put in where the build puts them, so an include is read with the macros its includer defined above the `#include` line, as Mesa reads it, and what an arm that is off declares is not there. A file several programs compile, or one included twice with other macros, declares what any of them compiles. From that:

- **Down:** a file sees what the files it includes declare, directly or through other includes: their names complete (after the language's own words, with the app's uniforms; a function with its parenthesis), and a word is found with its declaration, its comment and its file. A declaration crosses between files as its `Symbol`, whose detail is the declaration as text; no types are shared.
- **Up:** a file also completes what the programs that include it declare before its `#include` line: in the includer above that line and in the files included earlier, as the compiler has read them there (`main.frag` includes `common.glsl`, then `use.glsl`: `use.glsl` completes `common.glsl`'s names). A name declared after the line is not offered; past the cap of 2,000 names the includes' come first. As a fallback, a library that uses a name its includer declares anywhere finds it among the declarations of the files that include it.
- **Not across passes:** an input is another program. It is a file to open, not a source of names.
- **Which programs:** those of what runs when one of them compiles the file; else the file's own, prepared as Run this file would prepare it (a file opened on its own, a pass of a shader that does not run, an include that what runs does not reach, read with no includer's macros).
- **Not from the last build:** it is read on the project's worker from the texts as they are now (a document's text, else its journal, else storage), whether or not the shader can run. A preparation error (a half-typed `#include`, a missing file) leaves out what it cannot put together and reads the rest (`Preparation.programs`); the tree recovers from GLSL errors. The editor asks the scope to read after each analysis of the file it shows (`Knowledge.Scope.read`): one reading per analysis, about 50 ms after the last change, which while one types can be about one per key, never more. The project reads again by itself when another file's document changes (a rename that edits it, an undo through a link), when it looked for changes made elsewhere, renamed a file, or what runs changed. A reading asked while another waits replaces it, so at most one waits. A shader of one file is read, but nothing of it is gathered: there is no other file to tell of. Each program's tree is read again from the one before, with the build's and Go to definition's, so only what an edit reaches is read again. At 5,000 lines with a 6,000-line include a reading takes 15–27 ms on the desktop JVM; a completion's lookups on the main thread 0.08 ms. A build, also one for tuning, reads nothing for it.
- Look up's fallback ignores order: a name declared below the `#include` line counts as visible inside the include. The editor is then more generous than the compiler, which is harmless while its knowledge marks no errors.

Rename across files does not use it: it reads every shader of the folder that compiles a file of the rename (`BuiltTrees.uses`, 8.6).

### 8.6 How half 2 will rename a name declared in an include

Rename is not built. This is the answer it will give, written down so that half 1's index is the right base.

A name is declared in file D, say `#define STEPS 48` in `lib/march.glsl`. It can mean that declaration in D and in every file that includes D, directly or through other includes. That set comes from the index's edges read backwards, and it must be **every such file of the project folder, not only the files of the running shader**: another pass, or a shader that is not running, may include D too. So when rename is asked for, the project reads every text file of the folder once on its worker into the same index (the structure is the same; half 1 only feeds it less).

**Certain, renamed without asking:** the places in D and in the files that include it where the word is code, in a branch the file compiles as far as its text tells, and where it means that declaration: for a macro every use below its `#define` (or below the `#include` line that brings it in) up to an `#undef`; for a function or a global every use that no local of the same name hides.

**Listed, to tick before anything changes:**

- uses inside the body of another `#define`: the editor reads a macro's body as text and cannot tell where it expands;
- uses in an `#if` branch that is not compiled as far as the file tells;
- files that declare the same name themselves: which declaration a use there means depends on order;
- files that use the word and do not include D but are included after D by a common includer: there the name reaches them through the includer, and through another includer it may not.

Comments and strings are not touched. Before the first change every file's revision is checked against the knowledge the places came from; each file changes through its document in one undo step.

### 8.7 State

| Part | State |
| --- | --- |
| The seam: `Knowledge`, `Syntax.knowledge`, `complete` reading it | Built |
| Half 1 of the parser | Built, and replaced by the syntax tree in stage 4: the outline, Look up and the include links read the tree since its PR 4 (9.12), completion and colour since its first PRs |
| Files know each other | Built for the files of the running shader as the last build read them: completion, and `Scope.find` for Look up and the call in the strip |
| Look up for one's own names | Built, in project mode: the declaration, its comment, and the way to its line or its file |
| The call in the strip | Built, in project mode: the form chosen by the number of arguments, and by their types as the syntax tree has them (9.11) |
| Half 2, usages, rename | Not built |

## 9. The syntax tree (2026-11-25)

Five reviews of "go to definition from the tokenizer" each found new kinds of wrong answers, and all of them came from reading text the compiler reads differently: through a macro, behind an `#if`, across a line continuation. The owner's decision: one reading of the shader text that the features share, of the family of tree-sitter (it keeps every character, it recovers from errors with ERROR and MISSING nodes, it re-reads only what an edit touches), and one that runs the directives, since in a language with `#define` no reading of the raw text alone can say what a name means. It is built in Java in the package `tree`, in stages; nothing of the build reads it yet, and the reader of section 8 stays until the tree has taken over its jobs.

| Layer | State |
| --- | --- |
| 0: the text as tokens | Built (9.1) |
| 1: the directives run, every compiled token mapped to where it is written | Built (9.2) |
| 2: the tree, ERROR and MISSING nodes, what every name means | Built (9.3) |
| Re-reading only what an edit touches | Built (9.4) |
| Several files: the programs of a build | Built (9.5) |

### 9.1 Layer 0: tokens

`Lexer` reads a text into `RawTokens`: kind, start, end, flags and a symbol for each, in arrays. What lies between two tokens is white space, comments and line continuations, so the text and its tokens lose nothing. A symbol (`Symbols`) is the number of a spelling: the layers above compare ints and there is no String per token.

It reads as a compiler does. The rules were checked against Mesa's `glsl_compiler`, for `#version 100` and `300 es`, but those where Mesa leaves GLSL ES, which follow the spec (owner, 2026-12-21, on probes of five phones; `app/src/debug/assets/driver-probes/`): `##` first on a line, quotes, and comments in `#pragma` and `#error` lines, also in arms that are off. A comparison with Mesa leaves these out.

- **A backslash that ends its line joins the next line before anything else is read.** `k\`⏎`2` is the name `k2`, `+\`⏎`=` is `+=`, `/\`⏎`/` starts a comment, and a `#` at the start of a line that continues code starts no directive. The token covers the continuation; its symbol is the joined spelling. A line feed and a carriage return in either order end one line, and a backslash at the very end of the text ends a line too, since the engine compiles the text with a line end behind it.
- **A comment is white space, and a block comment does not end a directive's line**: in `#define A /* c`⏎` */ 1.0` the macro is `1.0`.
- **The tokens are those of the language**: `1.0foo` is `1.0f` and `oo`, `0x` is `0` and `x`. But a decimal integer that starts with `0` and has an `8` or a `9` (`019`) and an exponent without digits (`1e`, `1e+`) are no token, as `GlslLexer` upstream reads them.
- **But the preprocessor takes a number and what follows it without a gap for one number, and expands nothing in it.** With `const int A = 2;` and `#define A 9`, `0x1e+A` is 32 and `0x1e +A` is 39. So a name that starts inside such a number has its own kind, `GLUED_NAME`: a name to the parser, never a macro to the preprocessor.
- **A continuation is no space between two tokens.** `#define F\`⏎`(x) x` takes an argument and `#define F  (x) x` does not, so every token says whether white space or a comment stands before it (`SPACED`).
- **A `#` first on a line starts a directive, also before a second `#`**, which is then no token: no directive has that name. Elsewhere `##` is one operator.
- **What a compiler cannot read is white space**, as in the text the engine compiles (`CompiledSource`): `0xA１` with a full-width digit is `0xA`. Behind a backslash that ends a line of code such characters are left out and the line goes on, as `CompiledSource` does it; in a comment they are a space there, and the comment ends with its line.
- **A quote starts a path only in `#include` and `#pragma se`.** There it runs to the next quote or the end of the line.
- **Anywhere else a quote is a character no token starts with**: GLSL ES has none, so `/*` or `//` behind it starts a comment, in a `#define`, `#pragma` or `#error` line too.

**The build reads comments and directive lines with this lexer (stage 5).** `PreprocessorScan` reads each line with `RawLine`, one per thread, from the state the line before ends in, and skips the lexer for a line that starts in that state 0 and has no `/`, `#` or `\`, where nothing can start (`PreprocessorScanTest.theFastPathReadsAsTheLexer`). A directive's last line (`Directive.end`) is the first line from its own that ends in state 0: past a block comment, a continued `//` comment or a backslash that joins the next line to it; the `#version` line and the declarations `PlanSource` adds after the last `#extension` go behind it.

**The editor colours with this lexer, a line at a time (stage 4).** `RawLine` reads one line from the state the line before ends in, one byte: in which comment the line ends (a block comment, or a `//` comment a backslash continues), whether the line goes on behind a backslash (a `#` there starts no directive), whether a `/` or, in a block comment, a `*` stands right before that backslash, and how far into a directive line it is (the `#`, `# pragma`, the name or more, or a line where a quote starts a path). `GlslSyntax.lexLine` adds one bit: the last token of code was a `.`, so a name first on the next line is a member. A line's comments are tokens of it. Reading a text line by line gives the tokens of the whole text cut at line ends (`RawLineTest`), but for a token written across a continuation (`k\`⏎`2`), which each line has its half of: a line's colours depend only on the line and its start state, as `LineStyles` needs. Whole texts (tuning, `WordPlaces`) are read the same way, line by line (`GlslSyntax.lex`), so they and the editor paint alike.

A token's colour comes from its kind (number, punctuator, path (painted as a string), a character no token starts with), from `GlslWords` for a word of the language, from its place (the `#` and the name of a directive have the directive's colour), and for any other name from what is around it: behind a `.` it is a member, and a name in the document's type set is a type. The type set is read from the syntax tree of the whole text (`Syntax.names`, kept by `ShaderTree.edit` on the analysis thread): the names the tree reads where a type stands, unless the text declares them or uses them as a value (so a variable typed above a statement, `color`⏎`x = 2.0;`, stays a variable), a struct's and a block's name, and, by the owner's decision 2b, a macro whose text is one word, painted as that word (`F1` as `float`, `RET` as `return`, also in its `#define` line). The guesses the editor's tokenizer made before (a name followed by a name is a type, the name after `struct` is one) are gone. An operator is a token per character in `LineTokens`, as the readers of lines that came before the tree (`GlslDeclarations`, tuning) take them.

**What makes re-reading possible is tested as two properties of the lexer:** the tokens read so far depend on the text only as far as it was looked at (`reach`; a `;` or `}` looks no further than itself), and reading may start behind any `;` or `}` that is not in a directive line and gives the same tokens from there.

**A symbol table never forgets a spelling**, and every prefix of a name being typed is one. `Symbols.characters` counts what it holds; the reading that keeps a table over many edits (9.4) starts a fresh one when that has grown far beyond the text.

### 9.2 Layer 1: the directives, run

`Preprocessor` pulls raw tokens from the lexer and gives `CompiledTokens`: the tokens the compiler parses. Conditionals are decided, macros are expanded as the C preprocessor does it (each argument expanded once before it is put in, the result read again together with what follows, no macro inside its own expansion until an invocation reads its closing parenthesis behind that expansion's end; the test is example 3 of ISO C 6.10.3.5, and for the last rule Mesa's results for `A()()()()` and `f(2.)(9.)`).

What the language and the app define is defined: `GL_ES`, `__VERSION__`, `GL_FRAGMENT_PRECISION_HIGH` from version 300 on, and `SHADER_EDITOR`, which the engine defines in every program it compiles. In code they are their numbers, as for the compiler. `Environment` is what the directives before a place have set up, and what a reading carries on: the version, the macros in force, the conditionals that are open.

A macro takes arguments when the parenthesis stands right behind its name (the lexer's `SPACED`), and a `GLUED_NAME` is never expanded.

**Every compiled token says where it is written:** the raw token that spells it, or, for a token out of a macro's text, which token of which macro; and the raw token that names the outermost invocation it came through. So a name in an argument (`DECL(k)`) is at the place one sees, and a node made only of a macro's text lies on its invocation. Every invocation in the text is written down with its first and last raw token (`invocations`; the last is where the reading stands once all it expands to is read, so with `#define DEBUG LOG` the `(k)` of `DEBUG(k)` belongs to it), since one that expands to nothing (`#define UNUSED(a)`) has no compiled token to show for it.

**What it does with a name that is not compiled as a name it writes down when it does it** (`uses`): the name was expanded as a macro, also one in another macro's text that vanishes on the way; `defined` or `#ifdef` asked for it, and it is a macro or nothing defines it; or it is a name of the language, the app or the driver (`GL_ES`, `__VERSION__`, `__LINE__`, a `GL_…` name in a condition). Each entry says where it happened, where the name is written (a raw token, or which token of which macro's text), and whether it is a guess: inside a conditional that could not be decided, or asked for and not defined where a driver may define it (a name with `__`). A name that is written and never read (the text of a macro nothing invokes, a parameter, an argument its macro leaves out) has no entry. Which `#define` line was in force is not kept as a place, since a piece outlives the line (9.4); it is what the `#define` and `#undef` lines before the entry say, in order, and that is how the reading had it. A `#define` the same as the one in force (`Macro.expandsAs`) goes on with that macro, as the language allows: the uses behind it and its own name are of the first line, so the two lines are renamed together.

**What a driver may declare** (`maybe`): the names in an arm that is off but that a driver may compile, since its condition could not be decided, with how many tokens were compiled before the arm. Only names outside the braces the arm opens and closes can outlive it; an arm whose braces do not match may declare for all that follows.

**The operands of `#line` are expanded**, as Mesa expands them, so a macro named there is used there. They declare nothing: a macro that is a guess, which in code also says what a driver may declare, says nothing there. Where the budget (below) stops their expansion, every macro named in them is used as a guess.

**It never refuses.** What it cannot do as written it does in a stated way and writes down as a doubt:

| What | What it does |
| --- | --- |
| A condition it cannot decide: a name only the driver knows (`GL_…`), `__LINE__`, an undefined name, a value that does not fit an int, a division by zero, where the condition evaluates it; or `defined` out of a macro, or anything else it did not read as written | False, so an `#else` is compiled. Every token of that conditional is marked UNDECIDED, and so is every name an arm of it defines or undefines: a later condition that asks for one is undecided too, and such a name in code is a doubt, expanded or not |
| A condition that asks whether a name is defined that the text does not define, behind a compiled `#include` line (`#ifdef ENABLE_FOG`, `defined(ENABLE_FOG)`) | Not defined, as the file alone reads; the included file may define it, so the conditional is marked UNDECIDED, as for a name with two underscores below. Word completion offers every name an arm of an undecided conditional holds outside braces and parentheses (so not a function's parameters), in the scope open where it stands (`Piece.maybe`); `#if ENABLE_FOG` is undecided by the row above |
| A condition that asks whether a name with two underscores in a row is defined, which nothing in the text defines (`#ifdef __FAST__`, `defined(__FAST__)`) | Not defined, as Mesa compiles it; a driver may define such a name, so the conditional is marked UNDECIDED like one that cannot be decided, with the arm compiled that Mesa compiles. Not a guess: an include guard, `#ifndef X` with `#define X` as its next line, which asks nothing of a driver |
| An invocation whose parenthesis is not closed before the next directive, the end, or 4,096 tokens | A plain name |
| The arguments of a name that came out of a macro, behind the end of the line | Not read: a plain name. Mesa reads none there (`#define g f`, then `g`⏎`(2.)` calls the function `f`), the C preprocessor does. Behind a name written in the text they may go over lines for both. A line does not end where Mesa joins it to the next: from the name of a macro that takes arguments, written in the text, to where its parentheses close (`h(1)(ID`⏎`(2.))` is one line) |
| A wrong number of arguments | Expanded with what it has |
| `#` or `##` in a macro's text (GLSL ES has neither) | Expands to nothing |
| An invocation that would make more than 131,072 tokens, or more than what is left of 1,048,576 for the whole reading, or arguments nested deeper than 32 | Left as written, name and arguments; what stands in its arguments is expanded by itself. Work stops with the budget: twenty-four `SQ(` in each other are read in milliseconds, and once nothing is left a macro's name is passed on as written without any work. The budget is the same for every text: it bounds what a reading holds in memory, and one that grew with the text would be another for every piece at every key, so that no piece that had too little could be taken over. The most macro-heavy text of the corpus makes one token per character; a megabyte of that kind runs short, and says so (`TOO_LARGE`) |
| `#else` or `#endif` without `#if`, a second `#else`, a `#define` without a name | Passed over |

`GL_FRAGMENT_PRECISION_HIGH` is defined from version 300 on and undecided in 100: the usual precision lines of a 1.00 shader are neither on nor off.

Raw tokens of a branch that is not compiled are marked OFF, and the tokens of a directive line also OFF_BEFORE when the code before it is not compiled, which an `#else` or `#endif` that closes a branch that is off is not itself. The editor's dimmed lines are these marks, line by line (`ShaderTree.offLines`, EDITOR.md 15).

**Conditions as Mesa decides them.** The right side of `||` behind what is true, and of `&&` behind what is false, is not evaluated, so `defined(N) && N > 2` is false and decided where `N` is not defined. Values are computed as Mesa computes them and are undecided where a result leaves the range of an int.

**Checked against Mesa** with the record that `tools/directives/oracle.sh` keeps for the dimming (`directives/mesa.txt`: every program the engine compiles for the examples, the bundled shaders, the ShaderToy fixtures and the directive probes, and 600 generated texts): no line Mesa compiles has a token that is off, and no line Mesa skips has one that is on, outside what is marked UNDECIDED. Of 157,000 tokens, 99,000 are judged; the undecided ones are mostly in the generated texts, whose conditions are made to contain errors. Making the test pass found three rules that are now in the table: `__LINE__` in a condition, values beyond an int, and the names an undecided conditional defines.

**Where an item of the program may end.** `Preprocessor.run` stops behind a `}` that closes the outermost brace, or a `;` outside every brace, parenthesis and bracket, when no expansion goes on. That is where the reading of 9.4 tries to end a piece; whether an item does end there is the parser's to say. While a brace is open, as in a block that is being typed, there is no such place; there `run` stops after a given number of tokens, between two tokens of the text.

### 9.3 Layer 2: the tree, and what names mean

`Parser` reads compiled tokens into `Nodes`: a kind and the tokens it covers for each, children before their parent. It is a hand-written parser of GLSL ES 1.00, 3.00 and what 3.10 adds to a fragment shader, that never stops. Where the grammar does not allow what stands there it writes an ERROR node over tokens it skips, or an empty MISSING node where a token should be, and reads on. A MISSING `;` is a kind of its own where the parser is sure that the `;` is missing there (9.10, the semicolon fix). Where GLSL needs a constant expression it writes a CONSTANT node over it (9.9).

**It recovers by facts of the language, not by guesses:**

- A function cannot stand in a function. A function's head (`type name ( … ) {`) at the start of a statement means that braces are missing: every block that is open ends there.
- A word that only starts an item outside functions (`uniform`, `varying`, `attribute`, `layout`, and in 3.00 `in`, `out` and the interpolation words) means the same.
- Otherwise nothing is skipped for a token that is missing, and a token that fits nowhere is skipped alone. Outside functions, what starts no item is skipped up to where an item ends or must start.

**What the text leaves open stays in scope.** A scope that does not end by itself ends where the text does: a function or a block without its `}`, a `for` or a `while` whose head, body or `;` is not written yet, with or without braces, and the scopes in them. Every name they declare is seen to the end of the text, a loop's `i` as well as the function's locals; the parser marks the scope (`Names.CUT`) and the declarations walk reads the mark. A word that only starts an item outside functions (`in` while `int` is typed) ends the scopes it cuts at the end of that word, not before it. What is written to its end ends where it ends: a `for` with its body, a prototype with its `;`.

**It needs no table of names.** Whether a name is a type shows in the text: two names in a row are a declaration, a name before `(` is called (a function or a struct's constructor; the difference is not syntax), and outside functions a name before `;`, or before brackets and `;`, is a type (`S;` and `S[2];` declare nothing, and a compiler takes them; so it takes `float[2];` in a body of 3.00). A name after `precision` and its qualifier is a type as well: a type of an extension, as `sampler3D` of `GL_OES_texture_3D`, is a name in GLSL ES 1.00. So the tree of an item depends on its tokens alone, unless it ends by recovery: then it has also looked at tokens behind its end, as at the head of the function it stops before. That is what lets a piece of the tree be read by itself (9.4), which counts what was looked at.

Statements, expressions and structs nest at most 100 deep; what is deeper is skipped token by token. Valid text can reach that, so those ERROR nodes are counted apart (`Piece.deep`): a limit of this parser, not a sign that the text is wrong. (Before stage 3a's fix round they were plain ERROR nodes.) A whole shader of calls in calls is read on a stack of 256 KB. What it does with names the parser writes down as steps, in order (`Names`): a scope opens or closes, a token declares a variable, a function, a struct or a field, a token is used as a type, a value, a call or a member of the value of an earlier step.

**What a name means** follows from those steps and the rules of the language (`Meanings`): the nearest declaration around the place that stands before it; a variable is declared behind its initializer; a member is the field of the struct of its value, through variables, calls, fields, indexing and `?:`. Only a function or a struct is called, and only a struct is a type: a variable named `step` does not take the calls of `step(…)`.

**A function may have several heads:** prototypes, definitions, other forms. The name in a head means that head. A call means the heads that take as many arguments as it has (all heads, if none does), every one of them: which of two forms with as many parameters is meant, the types of the arguments say, and the tree works out no types. A prototype and a definition whose parameters are spelled alike, their names apart (`float pick(float);` and `float pick(float x) { … }`), are one function: a call means its definition, also one that comes later in the text, and a prototype without one its first. `in` and a precision change nothing of a parameter, as for Mesa (`in highp float x` is `float x`), and are left out of the spelling; any other difference, `const`, `out` or `inout` among them, Mesa refuses. (Before stage 2's fix round `in float x` and `float x` stayed two functions, and a rename of one left the other.) The prototype's own name means that definition too (since stage 2: a rename has to find the prototype with its function, and Go to definition from a prototype lands on the body).

**A name a driver may declare otherwise is a guess.** Where an arm that is off may be compiled by a driver (9.2), every later use of a name written in it is marked a guess, as far as a declaration there would reach: to the end of the scope the arm stands in, and in the scopes inside it up to a declaration of their own. So is what follows from the type of such a name. The arm is not parsed: any name in it counts, which errs towards "guess".

In place of a declaration the answer can be: a name of the language; not declared; a member of a value whose type the text does not say (cannot tell); inside an ERROR node (not read); or **declared twice in one scope** (cannot tell). No text a compiler takes declares a name twice in one scope. In a text with a brace missing a function's body may end early, so that its locals stand outside it, beside a global of the same name; then neither the first nor the second can be said to be meant, and saying one would be a wrong answer.

**A function with the name of one the language has adds a form to it** (GLSL ES 1.00 allows `float max(vec3 v)`; 3.00 refuses it). Which form a call means, its arguments say, and the tree knows no types: such a call means "the shader's function or the language's" (`Declared.orLanguage`).

A `Piece` is one or more whole items with everything read of them: raw tokens, compiled tokens, nodes, steps. It never changes, and its offsets and indices count from its own start.

**Checked against Mesa** (`tools/tree/oracle.sh`, `MeaningOracle`): in each case every declaration the tree found gets a new name, at its declaration and at every place the tree says means it, all at once; if the tree is right, Mesa compiles the renamed text to the same program. The cases are the programs the engine compiles for the examples, the bundled shaders and the ShaderToy fixtures, the directive probes, the generated texts, and the 45 probe shaders of the reviews of Go to definition (`tree/probes`).

| | Recorded cases | The libretro corpus (not in the repository), GLSL ES texts |
| --- | --- | --- |
| Mesa compiles the text, and agrees with every name | 174 | 256 |
| Mesa does not compile the text as it is | 494 (479 of them generated with errors on purpose) | 134 |
| Mesa disagrees | 0 | 0 |
| Declarations renamed, names renamed | 2,190 / 5,963 | 7,569 / 31,100 |
| Deliberately wrong renames (one name of a class left out) that Mesa saw | 415 of 415 | 758 of 758 |

A text Mesa compiles has no ERROR or MISSING node and no name without a declaration: the oracle counts either as a disagreement. `MeaningsOracleTest` checks without Mesa that the tree still reads every recorded case as it did when Mesa judged it; when a reading changes, the script has to be run again. Of the 45 probes of the reviews of Go to definition, 41 agree (the three with a name across a line continuation among them) and Mesa refuses 4 (a name declared twice in one scope, a parameter without a type). The 26 shaders of the review of this layer are cases too: 18 agree, among them the three that add a form to `max` and `pow`, and Mesa refuses 8. A class is left as it is only where one of its places is not to be renamed: a writing in a macro's text that means the language in one expansion, or a call that may mean the language's function. All heads of a function's name are renamed together. That keeps the program, and it is why this oracle cannot see a call sent to the wrong form: the rule about heads has a test of its own.

**Recovery, tested as the study measured it** (`ParserTest`, on the programs above; a name of the language counts as a meaning): with one function's body broken in one of five ways, no name outside that function gets another meaning (1,056 broken texts: 0, and in 1 some names lose theirs). The generator does not make the shape that the review of this layer found, a brace deleted or doubled before a local with a global's name, a local struct with a global struct's name, or a local named `step`; those three are a test of their own, and the rule about names declared twice is what answers them.

With one token broken anywhere, heads and declarations included, 2 of 1,176 broken texts give a name outside the broken item another meaning and 5 lose some; the limit agreed is 0.5 %. In both of the 2 a stray `(` or `{` in a declaration makes the ERROR run on over the prototype of a function, up to the next function's head: the calls then mean the function by its definition instead of its prototype, which is the same function.

### 9.4 The tree, and re-reading after an edit

`ShaderTree` is the tree of one text: `ShaderTree.read(text)`, and `tree.edit(text, start, oldEnd, newEnd)` for the tree of what the text has become. A tree never changes; it is a list of pieces (9.3), each one or more whole items.

**Where a piece ends is the parser's decision.** The preprocessor runs to a place where an item may end (9.2), or 1,024 tokens on where no such place comes. The parser reads the tokens so far as items and says for each whether it looked at the end of the tokens (`Parser.settled`): an item that did not is what it would be with any tokens behind it. The piece ends behind the last such item, if what follows can be read from there as if nothing had been read: no directive behind the place has been run, the place is not inside a macro's expansion or arguments, and the lexer can start there (behind a `;` or `}`, or before a gap). Otherwise the preprocessor runs on. So a function whose closing brace is missing ends its piece before the next function, as its node does, and what is typed in a block that is open is read again alone.

By this a piece's items are the items a reading of the whole text has, and **a piece is a function of four things only**: its text as far as the lexer looked (`reach`, at least its length), where it stands (at the start of the text or not), what the directives before it have set up (the version, the open conditionals, the macros in force), and how much the pieces before it have left of the budget of expansions (9.2), if that is less than its reading used.

**A piece holds no place in another piece.** A token out of a macro's text says the macro's name and which token of its text, not where that is: the `#define` line may move while the piece stays. `ShaderTree.written` looks it up in the tree as it is: the last line before the invocation that has a text for the name. A guess made of a macro (9.2) has no text of its own; its text is that line's.

**After an edit** the reading goes through the new text from the start. Wherever it stands at a place where a piece of the old tree started, and that piece's text as far as it was looked at lies outside what changed, and it stood at the start of the text or not as now, and the version and the open conditionals are what it was read with, and every macro that either reading has defined or undefined since the two last agreed is the same in both (`Macro.expandsAs`: the same parameters, the same tokens of the same kinds, as much a guess; a name is a `GLUED_NAME` behind a number and a `NAME` behind a space, and only the second is expanded or stands for a parameter), and as much is left of the budget as its reading used with what it read behind its end (`Piece.needs`), or exactly as much as there was in the old tree at that place, the old piece is taken over. A reading is a function of what is left of the budget, so with exactly as much a piece is what it was, also one that had too little; with any other amount such a piece is read again. Behind what changed, the first piece taken over takes all that follow with it, if the budget is enough for all of them or is what it was there. Everything else is read as in a reading from nothing. A change to a `#define` therefore reads again what stands behind it, until a later line makes the macros the same again; that could be narrowed to the pieces that name the macro, and is not.

**The symbol table** of a tree is shared by the trees made of it by edits, and never forgets a spelling. When it holds more than four times the text and 64 KB, `edit` reads from nothing with a new table.

`ShaderTree.around(offset)` gives the nodes what is written there is compiled in, and `isCounted(name)` whether a name stands, also through macros, in the value of other constants and in arms that are off, where another value may not compile. Tune asks both before it makes a number a control (`ToControl`, UX 8), and reads the changed text with `edit` before it offers it.

**Tested** (`ShaderTreeTest`):

- *The tree after edits is the tree read from nothing*: 6,000 random edits (keys, deletions, pastes, pieces that change how the rest is read) on the engine's programs, compared in every token and where it is written, node, step, definition, invocation and doubt. For each condition of taking a piece over there is a test that fails without it.
- *A text read piece by piece is the text read whole*: the same comparison, with offsets counted from the start, between the pieces and one reading of the whole text as a single piece, on the programs, on each damaged six times over, and on 2,000 random texts; and on texts made for each condition of where a piece may end. This is the test that found a fault in the parser of 9.3: every 64th, 128th, … step the link from a scope to its closing step was lost.

**`edit` is not for the main thread.** A key costs a fraction of a millisecond when the pieces behind it are taken over, and a whole reading when they are not: a key in a `#define` line, a `/*`, an `#if`. Whoever holds a tree reads and edits it on a worker and answers only from the tree of the text as it is.

**Time on the Android 6 emulator** (API 23, a build that is not debuggable; `TreeTimes`). The limits that would stop this design are 4 ms for a key at 50 KB and 1 s for a paste of 1 MB:

| Text | Read whole | One key anywhere, median (99 %) | One key while a brace is open, median | A `#define` typed at the top |
| --- | --- | --- | --- | --- |
| 50 KB | 2.9 ms | 0.16 ms (2.5) | 0.14 ms | 2.8 ms |
| 1 MB | 73 ms | 0.74 ms (largest 55) | 0.86 ms | 88 ms |

**Time on a desktop JVM** (`tools/tree/times.sh`):

| Text | Read whole | One key anywhere, median (90 %) | One key while a brace is open |
| --- | --- | --- | --- |
| 21.5 KB, the longest program in the tests | 0.4 ms | 0.02 ms (0.2) | 0.02 ms (0.2) |
| 50 KB | 1.0 ms | 0.06 ms (0.4) | 0.09 ms (0.2) |
| 1 MB | 36 ms | 0.2 ms (0.8) | 0.2 ms (0.7) |

### 9.5 Several files: the trees of a build

The tree is read of **the text the engine compiles** (`CompiledSource`), not of a file: with the includes in it where the build puts them, the host lines blanked, the engine's own lines in. So there is no second reader of `#include`, and a name means what it means to the compiler, in whatever file it is declared. `BuiltTrees` (in `project`, the one class that knows both files and trees) reads the programs of a `RenderPlan` and answers for a place in a file: every compiled line that comes from that line of that file, in every program, is asked (`ShaderTree.meanings`), and the places found go back to files by the origin of their lines. A file that several programs compile, or that is included twice, is read in each place and the answers are put together.

`ShaderTree.meanings(offset)` gives what the name written there means, once for every place where it is compiled: a name in a macro's text is compiled wherever the macro is invoked, and may mean one declaration here and another there. **It answers from what the reading wrote down and from nothing else:** the compiled tokens that are written there (what each means, 9.3); the uses of the name as a macro or as a name of the language (9.2); and, for the name of a `#define` or `#undef` line, the line. A name none of these has is not compiled. For a name in a macro's text only the readings count for which that line was in force.

| Answer | When |
| --- | --- |
| One place or several | The declarations, or the `#define` of a macro. Several: a name in a macro's text that means one thing here and another there, programs that differ, or a call that several heads of a function fit |
| `LANGUAGE` | A name of the language, or one declared in a line the engine wrote |
| `NOT_COMPILED` | In a branch that is off, in the text of a macro nothing invokes, a macro's parameter, an argument its macro leaves out, in a file no program compiles |
| `NOT_DECLARED` | Nothing before the place declares it, and the text has no error. Also a name a condition asks for (`defined(X)`, `#ifdef X`) that nothing defines |
| `BROKEN` | Not declared or not read, and the text has an ERROR or MISSING node or a doubt: the declaration may only not have been read. Also a name its scope declares twice |
| `orLanguage` beside places | The name may as well be the language's: a call of a function that has the name of one of the language, or a name that is the language's in another place where the text is compiled (`sin` in a file two passes include, one of which defines `sin`; `.x` of a struct in one pass and of a vector in the other) |
| `UNKNOWN_TYPE` | A member of a value whose type the text does not say |
| `guess` beside any of them | A conditional that could not be decided has a part in it: the name stands in one, is invoked in one, a macro on the way is a guess, or a driver may declare the name otherwise (9.3). A condition's own names are no guess: it reads them before it is decided or not |

**Columns** are those of the file. The compiled text has one space for every character a compiler cannot read, also where the editor counts two (a surrogate pair), so columns are counted over by the line as it is written, in both directions. Of a name that goes on in the next line behind a backslash the place is its part in the first line. A column before a line is no place.

**Cost.** What the names of a program mean is read once per tree, when first asked for, and kept with the tree: on a desktop JVM a lookup in a text of 1 MB then takes 0.1 to 0.6 ms, also for a line that is included 64 times (before: 390 ms and 787 MiB), and 4,096 places of one macro's text take 2.5 ms. A program whose lines did not change is kept whole by the next build, tree and all; one whose text is the same in another place keeps its tree.

**Not for a temporary build.** The trees are those of the build of the texts as they are. A build that tuning makes has uniforms the engine adds (`se_tune0`) which this text lacks, and columns that differ from the file's: it is not read here, and a consumer asks the build of the texts.

`BuiltTrees.of(plan, before)` reads again from the trees of an earlier build: the compiled text of each program is compared with what it was, and the tree is edited by what changed (9.4).

### 9.6 The consumer: Go to definition

`OpenProject.definition(path, line, column)` is the one place the app asks: it reads what runs from the texts of the documents as they are (also while a number is tuned), each pass with what its assembly could put together (`Preparation.programs`, which is the plan's programs where there is a plan), reads `BuiltTrees` from them and from the trees before, and answers. **A file what runs does not compile** (another shader, an include that what runs does not reach) is read as Run this file would read it, with the programs completion reads for it (8.5, Which programs); a place in an arm that is off in what runs stays not compiled. **The trees belong to the project's worker**: they are made, read again and asked there and nowhere else, so two threads never share the symbols of a tree (9.4). **The answer is of the current text or does not come**: each change of a text counts the project's generation, the trees are read again when it differs from the one they were read at, and an answer whose generation is no longer the project's is dropped on the main thread. The reading that tells completion and Look up what a file sees of the others reads the same trees through the same rule, so the two share one read of the texts of one generation. **What cannot be put together** (a missing include, a cycle, a broken `#include` line) is read as far as it can be: a name found there is an answer; a program that is not whole never says a name is declared nowhere: where it lacks a file it cannot read (`RenderPlan.Program.lacks`) the name may be declared there (UNREAD, which names the file), else its text has errors (BROKEN). It answers null only where nothing of these programs can be read. Over the examples, with each file a shader is made of but the one that runs made unreadable in turn, no name the whole program declares is said to be declared nowhere (`LookUpOracle.unread`).

`WordDefinition` turns the answer into what the editor does (EDITOR.md, "Go to definition"): one place is gone to, several are listed, none says why, a name of the language is looked up. It has no other source: the strip's key, F12, a click with Ctrl, TalkBack's action and Look up's button all end there, and Look up's sheet no longer names a file and a line of its own.

Not done here: a parameter of a macro in the macro's own text has no answer (it is not compiled as written); a project whose build has errors of its own (a missing include, a cycle) is read only as far as it can be put together, so what the missing part would declare or define has no answer; `#line` is not followed, so a condition on `__LINE__` or `__FILE__` stays undecided and what hangs on it is a guess (which number a line has after `#line` differs between versions of the language, and a piece would have to know its line); a call is not matched to a form by the types of its arguments.

### 9.7 The consumers: Uses and Rename

Uses lists the places a word is written, as it did (`WordPlaces`, by spelling, in every GLSL file of the folder): the rows of the sheet. What each row says comes from the trees, which are the authority for references: `ShaderTree.references(word)` is one pass over a reading that finds every compiled token spelled as the word (one for each place a macro's text is compiled), every use the directives made of it and its `#define` and `#undef` lines, each with what it means and where it is written, and, as not compiled, every other place the word is written. `BuiltTrees.uses` maps those to the files through the origin of each compiled line, in one pass over each program for each word, and looks each row up by its place: a row with no reference at its place is NOT_COMPILED where no program compiles its file, else NO_NAME, which the sheet says as "Cannot tell" (and, in a comment, as nothing). A word of a directive that reads no names, as `#extension`, tells nothing. An answer with places can also carry a reason: a program where the name is compiled could not tell, or found it declared nowhere, where another found a declaration; the sheet then says it cannot tell. `OpenProject.uses` reads the trees from the texts the rows were found in (`FolderTexts` keeps the project as it was then for every other file), so rows and answers are of one moment; it answers null only where nothing runs or what runs cannot be put together. A name that goes on behind a backslash is a reference written across two lines: Go to definition lands on its first line, and no row of the old lexer is at its place.

Rename ticks by meaning (stage 2, PR 3), from the same call: `BuiltTrees.uses(builds, places, anchor, uniforms)`. **The class is one of declarations:** those the name at the caret means, and every declaration that one reference of the word means together with one of the class. So a macro's text that means two locals makes them one class, since the text has to keep meaning both; so does a place in a file that means one thing in one program and another in another; and a prototype joins its function, since its own name now means the definition, as a call of it does (9.3). The declarations are put together by union-find over what each reference means, linear in the references, on the project's worker: 22 ms on a desktop JVM for 2,048 declarations and 4,095 places, the index included, where the loop over rows before took 499 ms on the main thread. A declaration is itself a reference that means it, so **the edit is every reference of the class in every program read**, where it is written. The class ticks nothing, and the sheet names the line that says why (EDITOR.md, Rename in Uses), where:

- the name at the caret is not compiled, or has no exact answer;
- a reference of the class is not written as one name at a row: split by a backslash, pasted by a macro, written by the engine;
- a reference of the class is inexact: a guess, maybe the language's, or a reason (a program could not tell, or found no declaration);
- any reference of the word is a guess, of the class or not: an arm only the device decides may be compiled, and there the name may mean anything it can;
- a declaration of the class is global and has the name of a uniform the app sets (`Builtins.names`): renamed, it would no longer get its value;
- a shader that compiles a file of the class cannot be put together.

**The programs read** are the running build's and every other entry shader of the folder (a runnable file that no file of the folder includes, prepared as Run this file prepares it) that compiles, through its includes, the file asked or a file of the class. Each program read can add references and so files: `OpenProject.uses` reads entries until none is left that reaches the files, and never ticks past one it could not prepare. A library's places then say what they mean in each program. Overloads with as many parameters as each other are one class, since a call means all of them (9.3): the set is renamed together and keeps working, and one alone is not renamed. Places that are not compiled and could mean the name (an arm that is off, a file of the folder the build does not compile) the sheet counts. Rows, trees and the check before writing are of one snapshot: Rename writes only if every file of the folder still has the text it had when Uses found the rows, and finds them again otherwise.

Mesa judges the rename as it judges the meanings: `RenameClasses` reads each case as the one file of a project and asks the rename at every place of a name not yet in a class, as the sheet would. `MeaningOracle` judges **each class on its own**: the text with that class given a new name against the text as it is, by Mesa's IR (one function per signature, so that renaming one overload compares) and, where the text links with a plain vertex shader, by linking. It then leaves one place of up to three classes of a case as it was, which Mesa must see. Each case's verdict is recorded in `tree/mesa.txt` (`rename AGREES` and the like), and `MeaningsOracleTest` fails on a recorded `WRONG`. On the 174 cases Mesa compiles it agrees on every text, 0 WRONG, with 2,134 classes and 5,851 names renamed. Mesa sees 424 of 434 wrong renames; the 10 it does not see leave a place where the program comes out the same: an `#undef` with no use of the macro behind it, `0 * defined(AA)`, an `#ifdef MODE` whose two arms declare the same `int x;`. Asked at each place, Rename ticks nothing at 580 places that are not compiled, 780 that may be the language's (swizzles, `GL_ES`, `__VERSION__`, the engine's `SHADER_EDITOR`; a call that may be the built-in function), 1,129 it cannot tell (a guess, a word of a directive), 594 global names of app uniforms, and 3 not written as one name (the three continuation probes).

Before the fix round the judge renamed every class of a case at once, so that a wrong class could hide behind another, and nothing was recorded; it counted 2,463 classes and 6,564 names. Of the 329 classes fewer, 116 are the engine's `#define SHADER_EDITOR 1`, a line the case texts hold and no file of a folder does, now refused as the language's; 210 are in the 71 cases with global names of app uniforms (`time`, `resolution`, `mouse`, …), which a rename would cut off from their values; 3 are not dropped but joined: a `#define` the same as the one in force goes on with its macro (9.2), so its two lines are one class. On the 256 GLSL ES texts of the libretro corpus Mesa compiles (`DEFINE=FRAGMENT`), this judge agrees on every text, 0 WRONG, with 11,040 classes and 41,920 names renamed, and sees 768 of 768 wrong renames.

### 9.8 The consumer: Run this file

Whether a file can run (`ShaderLanguage.runnable`: a tap on a `.glsl` or unlisted file runs it, Uses reads it as an entry; Run this file and the tap on a `.frag` do not ask, SPEC 2.1) is the tree's answer about the file's own text, read alone: **a function `main` with a body, where the text is compiled** (`ShaderTree.definesMain`). It replaces a walk over the lexer's tokens that skipped only `#if 0` and counted braces. So a `main` in any arm that is off does not count, nor one in a comment, a prototype, a field or a variable named `main`, nor a `#define` whose text would make one that nothing invokes; a `main` a macro names (`void ENTRY() {}`) counts.

**An arm that only the device decides** (a condition on `GL_OES_standard_derivatives`, 9.2) counts: where such an arm may declare `main` (`Piece.maybe`, the names it may declare in the scope around it), the file can run, and its build says whether the device compiles it. The other choice would hide Run on a file that runs on the device; this one offers it on a file whose build may then say that `main` is missing. A `main` named only through a macro whose `#define` is in such an arm (`#ifdef GL_OES_standard_derivatives`, `#define E main`, then `void E() {}`) does not count: counting every macro such an arm may define would make 139 of the 668 recorded cases and 11 corpus texts runnable with `main` renamed away.

**The text of its own, not with its includes.** The answer decides which files of a folder are entries (Uses, Rename, the tap), and an entry that takes its `main` from an include is as before (NAVIGATION.md §10): it is run by hand. Reading the includes would cost a build's assembly per file of the folder and make the answer depend on other files' revisions.

**Cost.** Uses reads every text of the folder this way. On a desktop JVM, Uses on a folder of 100 entry shaders of 2 KB each took 3.3 to 5.0 ms before (median of 41) and 7.3 to 7.7 ms with the tree. Per document revision asked, `OpenProject.runs` reads the text once on the worker, as before, and only the newest: a read that starts after a newer revision was asked does nothing. Twenty keys into a 1 MB text, each asking, queued 20 reads (about 465 ms of the worker on a desktop JVM) and now read 1 (about 23 ms), or 2 where the worker takes the first before the next key.

**Checked against Mesa** (`tools/tree/main.sh`, `MainOracle`): each text is linked with a plain vertex shader; Mesa says "no main" where it reports the fragment shader lacks one, "main" where it compiles the text and does not. Besides each text as it is, each with every word `main` renamed, and each with all but its `#version` line inside `#if 0`.

| | Recorded cases (668) | The libretro corpus, GLSL ES texts (390) |
| --- | --- | --- |
| As it is: Mesa "main", the tree main | 174 | 256 |
| `main` renamed: Mesa "no main", the tree none | 174 | 256 |
| Inside `#if 0`: Mesa "no main", the tree none | 666 | 390 |
| Mesa refuses the text (the tree's answer not judged) | 494 + 494 + 2 | 134 + 134 + 0 |
| The tree disagrees with Mesa | 0 | 0 |

The lexer walk it replaces, on the same texts: agreed with the tree on all but 5 of the recorded cases. In all 5 the walk said no `main` and the tree one: a probe with `struct S{int x;}; void main(){...}` on one line, which Mesa compiles with its `main`, and 4 generated texts whose directives the walk misread (an `#if` inside a block comment, a condition continued over two lines) and which Mesa refuses for their preprocessor errors. On the corpus and every variant the two agree.

### 9.9 The consumer: tuning's constants

Whether a number of the code can be tuned as a uniform (EDITOR.md §16) is the tree's answer about the programs that compile its file, read with the uniform in the number's place (`TunedPreparation`, once for each build that has a uniform, on the worker): `ShaderTree.placeOf(name, readAsText)` finds every compiled token of the uniform's name and says **CONSTANT** where one stands in a **CONSTANT node**. The parser writes that node over each expression GLSL needs as a constant: an array's size (behind a type, a name, a constructor's type, in a parameter, a field or a block's instance), a value in `layout()`, a `case` label, the initializer of a `const` or of a global variable, the offset of `textureOffset` and its kin, and in GLSL ES 1.00 an index and the header of a `for` loop, which Appendix A asks to be constant and a driver may enforce. A number in a directive other than `#define` (`#if`, `#line`) is constant too, and so is one in the text of a macro the app reads itself (`FTIME_PERIOD`).

It replaces `tuning/ConstantContext`, a walk over the lexer's tokens of the one file that kept a stack of brackets and looked for `const`, `=` and `case` in the statement so far. What the tree adds: a number in a macro's text counts wherever the macro is invoked (`#define N 3` and `float a[N];`), also through a macro's arguments; a number that is in the file but in no program's compiled text is known; the version is each program's, not the file's.

**A number in an arm that is surely off** (`#if 0`, `#ifdef` of a name nothing defines) is **NOT_COMPILED**: no program compiles it. Tuning keeps it a uniform that nothing reads, so its value changes nothing and costs no build, and the bar says so under the ruler ("Not compiled: an #if leaves this number out, so the picture stays as it is"). Every build reads it again for every uniform, so the note follows an arm that a number built as text turns on or off (`#define MODE 1` read by `#if MODE == 1`). An arm only the device decides is not surely off: the number is tried as any other and the device's compiler judges.

**What the tree cannot see** stays the compiler's to judge, as before: a macro read by an `#if` condition (`#define MODE 2` and `#if MODE == 2`), whose number as a uniform breaks the condition. Its build fails, and the number is built as text from then on.

**Checked against Mesa** (`tools/tree/constants.sh`, `ConstantOracle`): a number is replaced by a uniform of its type, declared as the engine declares it, and Mesa says whether it takes the text so. The texts are the recorded cases (668) and the libretro corpus' GLSL ES texts (390): 64,694 numbers, of which the tree calls 13,639 constant, 44,672 free and 6,383 not compiled.

**Against the old walk**, on every number: the two agree on 62,379 (the tree's NOT_COMPILED counts as not constant). Of the 2,315 where they differ, 1,703 are in texts Mesa refuses as they are (most generated with errors on purpose); Mesa judged the other 612:

| Old walk | Tree | Mesa with a uniform there | Numbers | Who is right |
| --- | --- | --- | --- | --- |
| constant | not compiled | takes it | 382 | the tree: an arm that is off (the corpus' vertex arm, `#if __VERSION__ >= 130` inside it) |
| free | constant | refuses it | 28 | the tree: a macro used as an array's size or a const initializer (`#define BG_TEXTURE_SIZE 2048.0`), a block's instance array, `T[2](t, t)` |
| free | constant | takes it | 201 | by design: 199 indices and loop headers of GLSL ES 1.00 reached through macros (Appendix A, which Mesa does not ask); 2 numbers in a continued `#elif` of generated texts that Mesa never reads |
| constant | free | takes it | 1 | the tree: `const m = 1.0;` without a type, an ERROR node |

So no number the old walk called constant correctly is free now, and the tree calls no number free that Mesa refuses among the 612.

**A sample of 2,500 numbers where the two agree** (the same on every run), judged the same way: both constant and Mesa refuses 172; both constant and Mesa takes 624 (392 `#pragma parameter` lines, which Mesa ignores and tuning never offers, and indices and loop headers of GLSL ES 1.00); both free and Mesa takes 1,521, and 180 more the tree calls not compiled; **both free and Mesa refuses 3**, each a macro read by an `#if` (`#define COMPOSITE 0`, `#define N 44`, `#define SHADER_EDITOR 1`). That last kind costs the user a build that fails and a rebuild with the number as text, as it did before: about 0.2 % of free numbers.

The script itself judges the tree alone, on a sample of 3,000 numbers of all of them (the same on every run): constant and Mesa refuses 198, constant and Mesa takes 749 (directive lines tuning never offers, and Appendix A), free and Mesa takes 1,781, not compiled and Mesa takes 268, free and Mesa refuses 4.

**Cost.** On a desktop JVM, for a file of 2,000 lines (48 KB): the walk took 0.57 ms for each number tried; the tree takes 2.7 ms for each program that compiles the file (1.55 ms to make the text the driver gets, `CompiledSource`, and 1.05 ms to read it), once for each build that tries a new uniform, on the worker after the preparation. A drag sets uniforms and builds nothing; a constant's build when the finger rests tries no uniform and reads no tree.

### 9.10 The consumer: errors at the token

When the driver refuses a build, the new editor underlines where the trees place the error (EDITOR.md 14, rule 8). The driver's message stays the message; the trees add only a place, and only for an error the driver reported.

**Where.** `ShaderTree.firstError` is the first ERROR or MISSING node of a text: the first token an ERROR node skips, or, for a MISSING node, the empty place right behind the token before it (where a `;`, `)` or `}` that is missing belongs). Of an ERROR and a MISSING node at one place, the ERROR's token, which is what does not fit. It is read with the build's trees, on the worker (`BuiltTrees.of`). Nothing, and so what is shown today, where:

- the token comes through a macro, its text or an argument of its invocation; but a token missing right behind an invocation stands behind the invocation's last token, its `)` or the macro's name;
- the text has a directive that was not read as written (an `#if` left open, an `#endif` without `#if`, an invocation not closed, a wrong number of arguments, `#` or `##`): a compiler may refuse that first, and it has no token to stand at;
- a `#line` is compiled, or may be: it renumbers the lines a compiler reports;
- a condition only the driver decides, or a macro it may change, anywhere in the text: the driver may read another arm than the tree. But for an `#if` that only chooses the default precision, before any code of its piece: each arm holds whole `precision` statements and no directive but conditionals, as the template's `#ifdef GL_FRAGMENT_PRECISION_HIGH`, so the text reads the same with either;
- the parser reached its limit of depth (9.3): valid text may do that.
- the text is of GLSL ES 3.20 or later: the parser reads up to 3.10, and may put the first node on a correct token before the driver's error.

**For which error.** `BuiltTrees.located(file, line, gles)` takes the line of the first error the driver reported in the file shown, and answers only if every program that compiles that line on the device's OpenGL ES has its first node written in that file, at or before that line, and at the same place. A program in which the line is surely off (its off lines, 9.2) has no say; one that compiles the line twice (a file included twice) answers nothing, as which of the two the driver meant cannot be told. It is asked only for an error read from the compiler's log (`ProjectDiagnostic.fromCompiler`), not for one the app refuses the build with (a target the device lacks, `FTIME_PERIOD`), and only for the newest report of the build whose trees these are (`ShaderEngine.reported`): an older result never takes a newer build's place. The editor then compares the line as shown, up to the end of the place, with the line as it was compiled: where they differ (a byte order mark in front; any conversion that changes the line before the place) nothing is placed. A line a backslash continues counts as the line it continues, as Mesa counts it (Mesa numbers `3.0` in `float a = 1.0 + \`⏎`2.0 3.0;` with the first line, and the lines after it as they are). A node behind the driver's line, in another file, or one where programs differ is an error the driver did not report first: nothing is placed.

**Checked against Mesa** (`tools/tree/errors.sh`, `ErrorOracle`): every text Mesa compiles of the recorded cases (174) and of the libretro corpus (256 GLSL ES texts, `DEFINE=FRAGMENT`) is broken as the study broke them (seed 7, twelve times each): one function's body in one of five ways (a token deleted, doubled, replaced by punctuation, the body cut off up to its last token, the last token deleted), and one token anywhere in one of three. Mesa gives the line of its first error and the column of its token; the tree gives `firstError`. "At the break" is from the end of the token before the change to the start of the token after it.

| | Body broken, recorded | Body broken, corpus | Token anywhere, recorded | Token anywhere, corpus |
| --- | --- | --- | --- | --- |
| Broken texts Mesa refuses | 1,626 | 882 | 1,790 | 1,969 |
| The place on Mesa's line | 1,131 | 628 | 1,395 | 1,209 |
| … before it | 342 | 192 | 37 | 24 |
| … after it | **0** | **0** | **0** | **0** |
| A node, no place (a macro, a directive not read as written, a condition or macro the driver decides, the limit of depth) | 50 | 9 | 55 | 42 |
| No node (the break left valid syntax: a type error, an undeclared name) | 103 | 53 | 303 | 694 |
| The place at the break | 1,319 of 1,473 | 726 of 820 | 1,336 of 1,432 | 1,168 of 1,233 |
| The place at Mesa's token (an ERROR's token, or the token behind a MISSING node) | 907 | 232 | 1,259 | 962 |

Before stage 3a's fix round, which added the conditions and macros the driver decides and the limit of depth to what places nothing, the place was on Mesa's line 1,142, 628, 1,421 and 1,251 times, and at the break 4,626 times of 5,045 (now 4,549 of 4,958). Without the exception for a choice of precision, which the template and 22 bundled samples make, it would be 1,891 of 2,063: nothing would be placed in a shader made from the template.

"Before" is mostly a `}` that is missing: the place is behind the last statement of the function, where Mesa complains only at the `{` of the next one, or at the end of the text. Before the rule about directives, 6 texts placed an error behind Mesa's line: the body was cut off with the `#endif` of an `#if` in it, and Mesa's first error is "Unterminated #if" at that line; before the rule about continued lines, 6 more: a name continued by a backslash, which Mesa counts on its first line.

**Where recovery reads otherwise.** The place is not at the break in 409 of the 4,958 placed (154, 94, 96 and 65 above): the parser recovers into another reading than the one the text was broken from. `invariant uv` with its `;` deleted before a `uniform` underlines `uv`, and a `}` deleted puts the gap behind a later global instead of behind the function's last statement. It is the cost of any recovering parser; the place still stands at or before the driver's line. No one simple rule was found that removes such a class without moving places that are at the break now, so it is left.

What it cannot see: the generator breaks syntax, so a type error with a syntax error after it (which a driver that checks as it parses reports first) is not produced; nor are drivers whose messages or line numbers differ from Mesa's, a `#line`, or an include (the cases are whole programs; `BuiltTreesTest` covers an error in an included file).

**The semicolon fix (2026-12-03).** When a fragment compile fails, the engine (`GlDevice`) reads the tree of the source it compiled, on the GL thread, and asks `ShaderTree.missingSemicolon`: the token a `;` is missing behind, if the tree's first ERROR or MISSING node is a MISSING `;`. If that place is on or before the driver's first error line, and its line is compiled once (a file included twice is one edit for both copies, and the trial would put the `;` in one), the engine compiles the text once more with the `;` put there; if that compiles, or its first error is on a later line, a warning "';' is missing after 'x'" follows the driver's error, on the line of the place. Nothing of the trial is kept: the program is the one compiled before, byte for byte. The lexer's guess that proposed the place before (`MissingSemicolon`) is gone, and so is the editor's second guess of it: "Insert ';'" takes the place from the build's trees, as the error wave does (`BuiltTrees.located` for the warning; EDITOR.md 14, rule 9).

The trial compile cannot tell a `;` that was missing from one that compiles but means something else, or that stands in another place than the one that is missing. So the parser writes a MISSING `;` only where three rules make it sure, and a plain MISSING node elsewhere (`Parser.end`); where in doubt, the hint abstains:

1. **Written next to each other.** The token before the gap is written in the text, not out of a macro, and the next token compiled is the next token written: between them stand only blanks and comments, no directive, no invocation of a macro (also one that makes no token), no arm that is off. Any of those may hold the `;` that is missing: a macro's text, which another invocation needs as it is (`color = F(1.0)`; `PAINT()` whose text starts with the `;`); the line of a conditional, where the `;` may belong in one arm or behind all of them, as one shared by two arms (`color =` before an `#ifdef` with a value in each arm, also with an empty macro ending an arm).
2. **Both statements do something.** A `;` that leaves a statement without effect is never what was meant. The one before must be a declaration, an assignment, a call or a jump (`return`, `break`, …); a function's head without a body is a prototype that lacks its `;`. The one after must be a declaration, an assignment as the next rule allows, a block, a statement of a word of the language (`if`, `return`, …), or `}` or `else`; outside functions, any item, which the trial compile judges. So nothing is placed in `float t = time 2.0;` or `false true` (an operator missing: `time; 2.0;` and `false; true;` would compile), nor in `color.r v.x = 1.0` (a `=` missing: `color.r; v.x = 1.0;` would drop the write to red). A `++` or `--` alone is not counted: 8 of 104,171 `;` in the corpus end one. Between two fields of a struct declared in a function nothing is placed either, as no statement follows; the lexer's guess found that place, and a struct is rarely declared in a function.
3. **A `;`, not a `,` or a `=`.** Where a `,` or a `=` in its place joins both statements into one that compiles, the `;` is in doubt. Between two expressions in a block a `,` means what a `;` does, and the `;` is placed. In the body of an `if`, an `else` or a loop that is no block, a `,` would keep the assignment behind in the body (`if (c) a = 1.0, b = 2.0;`), and behind `return` in the return: only a declaration or a statement of the language may follow. Behind a declaration, a `,` before `b = …` or `b[i] = …` starts a declarator, which shadows a `b` of an outer scope that the `;` would assign to: nothing is placed, unless `b` is declared in the same scope, which a declarator cannot declare again (`vec2 v = vec2(0.0)`⏎`v = vec2(1.0);`); before `b.x = …` or `b += …` no declarator stands. And where the statement ends in a name, a field, an element or parentheses, as its value, the value of its last `=` or the last arm of `?:`, or in a declarator without a value, a `=` could take the assignment behind as its value (`a = b = c = 1.0` with the second `=` missing): nothing is placed before an assignment. An assignment behind counts only where its own `;` ends it: one that a `:` follows may be the middle arm of a `?:` whose `?` is missing (`any(bvec2(hit))`⏎`color.r = 1.0`⏎`: color.g = 1.0;`, where the `;` behind `)` would compile up to the `:`).

- **Whatever the directives elsewhere.** `firstError` places nothing where the text is read in doubt (a condition or a macro the driver decides, a `#line`, the limit of depth); `missingSemicolon` places anyway, since the trial compile decides.
- **Not in GLSL ES 3.20 and later**, which the parser does not read, and not behind a token a backslash goes on in, whose end is not in the line it starts in.
- **Cost.** One reading of the compiled source on the GL thread, only when a fragment compile fails. On the desktop JVM, for a failing shader: 50 KB 0.84 ms (the lexer's guess took 0.99 ms), 1 MB 18.4 ms (19.1 ms). On the Android 6 emulator a whole read is 2.9 ms for 50 KB and 73 ms for 1 MB (9.4); the trial compile after it compiles the whole text again. The three rules cost nothing measurable against the second version (alternating runs, 50 KB and 1 MB).

**Compared with Mesa** (`tools/tree/errors.sh`: the texts above, each without one `;` at a time, up to twelve per text, seed 7. "Finds" is: proposes the deleted place, and Mesa compiles the text with the `;` put there. The corpus is the 256 GLSL ES texts of a copy of the libretro corpus, with `FRAGMENT` defined, read after the recorded texts; the lexer's guess is measured on the same deletions):

| | Recorded | Corpus |
| --- | --- | --- |
| Texts with a `;` deleted that Mesa refuses | 1,280 | 2,900 |
| The lexer's guess finds the place | 888 | 1,330 |
| The tree, first version (no abstain but the operator) | 1,204 | 2,867 |
| The tree, second version (an abstention for each case a review found) | 1,063 | 2,546 |
| **The tree now (the three rules)** | **1,038** | **2,126** |
| A proposal elsewhere that the trial would show | 0 | 0 |

Against the second version, the rules give up 61 finds on the recorded texts and 467 on the corpus, and win 36 and 47, of which 15 and 46 by the name of the same scope in rule 3. Rule 1 accounts for about 36 and 280 of the losses: the corpus spells its storage words through macros (`COMPAT_VARYING vec4 TEX0`). The other losses are where rule 3 doubts a `=`: a value that ends in a field of a call (`texture(t, uv).rgb`) or in parentheses around no name is taken as one an assignment could have, which it is not.

**Places only the lexer's guess finds**, by what stands before and behind the place:

| | Recorded | Corpus |
| --- | --- | --- |
| A declaration before an assignment to a name declared outside (rule 3) | 27 | 6 |
| The next token comes out of a macro (rule 1) | 0 | 47 |
| The end of a macro's invocation | 7 | 17 |
| An assignment that ends in a name or a field, before an assignment (rule 3) | 8 | 14 |
| A `++` before `}` (rule 2) | 1 | 0 |
| Other: a prototype, the `while` of a `do`, and four the parser reads otherwise | 6 | 0 |
| **All** | **49** | **84** |

**Where a `;` would be wrong** (`tools/tree/errors.sh` as well: each text broken where no `;` is missing, so each proposal the engine would show is wrong; the variants are of texts Mesa compiles, and must compile themselves; a variant Mesa refuses is left out, 4 to 65 per class):

| A text that loses | Recorded: broken | second version shows | now | Corpus: broken | second version shows | now |
| --- | --- | --- | --- | --- | --- | --- |
| a binary operator between two operands (up to 12 per text) | 710 | 0 | 0 | 2,288 | 0 | 0 |
| an operator before a literal or a type | 48 | 0 | 0 | 211 | 0 | 0 |
| the operator of a statement put in, before `true`, `float(…)` or `float[2](…)` | 1,548 | 0 | 0 | 1,478 | 0 | 0 |
| the `,` of `if (true) e, e;` or `else e, e;` | 623 | 0 | 0 | 752 | 0 | 0 |
| the `;` of a macro's text, the macro in place of an expression statement and invoked twice | 628 | 0 | 0 | 739 | 0 | 0 |
| the `;` behind an `#endif`, of an assignment whose value is in both arms | 591 | 0 | 0 | 748 | 0 | 0 |
| the same, with an empty macro ending an arm | 591 | 587 | 0 | 748 | 722 | 0 |
| the `;` that starts a macro's text, its invocation behind a statement and invoked again | 624 | 570 | 0 | 739 | 690 | 0 |
| a `=` of a chain of assignments, or a `.` before a field | 3,120 | 3,045 | 0 | 3,695 | 3,695 | 0 |

The first version showed 901, 572, 536 and 587 of the recorded texts in the third to sixth rows; the second version held those with a rule for each, and a review found the last three rows beside them.

What the generator cannot produce: two `;` missing (on one line the first is proposed, and the trial compile still fails on that line, so nothing is shown, as before); a `;` missing in a `for` header; a driver other than Mesa (the message's words no longer matter); an include or a `#line` (the engine's source is the assembled one; a `#line` the author writes renumbers the driver's line and may keep a place from being tried; `BuiltTreesTest` covers a line included twice); a `,` missing behind `return` or in a declarator list, or a declarator that shadows (no `,` is deleted in a declaration: test rows show the declarator and the name of the same scope); a macro whose text ends in a `;` and is used in an expression, as `PAINT()` before `+ vec4(0.5)`; a `;` deleted inside a macro's argument; a `++` or `--` statement; and any type the variants would need beyond what Mesa takes.

**Whole numbers where floats belong (2027-01-02).** GLSL ES converts nothing, so `iTime * 3`, `float s = 2;` and `max(x, 0)` do not compile, and each driver words that differently. Where no `;` is proposed, the engine asks `WholeNumbers` for the numbers of the expressions on the driver's first error line that the types say have to be floats: beside a float, a vector or a matrix in arithmetic and comparisons, as the value of a float that is declared, assigned or returned, as an argument of a function, a struct or a `float[]` that takes a float, and through signs, parentheses, `?:` and arithmetic of whole numbers alone. If the text with `.0` behind all of them compiles, or its first error is on a later line, the hint names them. The driver's words are not read.

- **Never** in an index or a shift, in a constructor of a vector (which takes both), nor a number out of a macro's text; an argument of a macro is written where it stands and counts.
- **A counter** in the head of a `for` is a variable like any other: `for (float t = 0; t < 3; t += 1)` names 0, 3 and 1, and one declared `int` keeps its whole numbers.
- **In doubt nothing:** a name that is not declared, several functions of the name with as many parameters, `3u`, `0x10` or `010`, numbers on more than one line, a line compiled twice.
- **Cost.** One trial at most for a failed build, however many of its passes fail and whichever hint it is for (`GlDevice.beginBuild`, `HintTrialsTest`): the first failing pass with something to try gets it, as passes that include one file all fail of its one mistake. It is the same compile of the whole text as the semicolon's. Before, such a build had none. Reading the types too makes the reading about 2.4 times that for the `;` alone (desktop JVM, medians of 41 pairs: 0.9 ms for the `;` at 50 KB, 3.6 ms at 200 KB).

**A `{` without its `}` (2027-01-02).** The parser closes a function where the next one starts, so its MISSING node blames the function, whatever block in it is open. `ShaderTree.openBrace` (`OpenBrace`) asks the indentation: it takes each `{` of the function counting leaves open as the one without its `}`, puts that `}` before the first line not indented deeper, and looks whether every other `}` then stands as its `{` does and every line deeper than the block it is in. If that holds for one `{` and for no other, the trial compile with the `}` put there decides, as for the `;`. An error on a line before that place is another one. What goes on in parentheses is read as part of the line they open in. Nothing is said where tabs and spaces mix, where two `{` in one line are open, for an empty block, and where a macro or a condition the driver decides holds a brace. The time grows with the length of the function (desktop JVM, 800 blocks in 33 KB: 1.3 ms).

**Measured** (`tools/tree/hints.sh`: the 167 programs of the app, its examples, libraries, docs and test texts that Mesa compiles, damaged in one place at a time, up to 25 places of a kind per text, seed 7, Mesa as the driver):

| Damage | Mesa refuses | right | silent | wrong |
| --- | --- | --- | --- | --- |
| one float written as a whole number | 1,469 | 1,456 | 13 | 0 |
| one `}` deleted | 1,147 | 1,081 | 66 | 0 |

Silent for a number: 10 in the text of a macro, 3 behind a line a backslash continues or a macro makes. For a brace: most are a struct or a block on one line, or a text that is not indented so; 2 where the trial refuses it, the `do` of a `while`. All floats of a line at once (661 lines) got one hint each. Of other damage, a sign taken out or a type changed, the hint said nothing that is not so; but a number that lost its dot (`1.0` as `10`) is offered as `10.0`, as no text tells it from one that never had a dot.


### 9.11 The consumer: members and argument types

Behind a `.`, the new editor's strip offers the members of the value before it, and the signature strip shows the types of the arguments before the caret. Both read the tree since stage 4 (PR 3): `GlslTyper` types the tree's expression nodes. Before, `GlslExpression` read the tokens of the caret's line a second time and asked Look up's knowledge, which reads every arm of every conditional; it is gone, with `GlslKnowledge.names()` and the old `GlslCompletion.members` and `argumentTypes`.

- **The tree's expressions.** `ShaderTree.valueBefore(offset)` gives the innermost expression whose last compiled token is the one read last before offset (or before the `.` read last there, for a member on the next line), and `callAt(offset)` the call whose name starts at offset. An `Expression` is a view of a node: its kind (`Nodes`), the spellings of its own tokens, where it starts and ends, and its parts. The token is found by a binary search over where the compiled tokens are written (those of an invocation stand where its name does), and the node by another, as node ends never decrease; the expression is built in one pass over its nodes. So the cost does not grow with the code behind the caret in the same function, and grows linearly with the value up to a bound: a value of more than 400 compiled tokens, or a call of more than 2,000, is not given. The text of a macro whose invocation goes on over the offset is neither before nor behind it. A macro that puts its arguments in another order (`#define mul(a, b) (b * a)`) is read in the order of the text. A value that comes out of one macro's text inside another macro's arguments has no place of its own, and is not given; nor is one that the compiled token written at the offset does not follow, inside an invocation that goes on over it, as behind an argument a macro drops (`#define KEEP(x, y) x`, then `KEEP(a, b.|)`: the `.` follows nothing compiled). A value out of an inner macro does have members where the `.` follows it in what is compiled (`ID(FIRST(sun, 1.).|ray)`).
- **The declared types.** The declarations walk (`ShaderTree.declarations`) gives each variable, parameter and function its type word (with `[]` for an array), how many parameters each head has, and each struct and block its fields with their types. A step that names a type of the language now names `-2 - t`, t the token of its word (`Names`), so nothing reads the tokens again to find it. `GlslCompletion.Scopes` keeps the types beside the names: "the type of `p` here" is the binary search that completion already does. It keeps the fields of each struct by that struct's declaration (two structs named alike in two functions are two structs), those of a block by its name, and each head with the types of its parameters, the named ones as the walk tells them; a head with a parameter without a name has as many parameters, each of a type not known.
- **The typer.** A name has the type of the declaration seen where it is written, else of what the files around declare, else of a variable of the language (`gl_FragCoord` and the others). A type word means the struct seen where the word is written, not where the value is used: a variable's at its declaration, a function's at its head, a field's in its struct. A call constructs a type of the language or a struct (its name), or returns what the heads that take its arguments return, if they all return the same: the heads of the text seen there and the forms of the files around, chosen by the types of their parameters (a type not known fits). If none takes them, a function of the language of that name does (GLSL ES 1.00 lets the text overload `clamp`), else what every head returns. A variable seen there hides the function: the call has no type. A member is a field, a swizzle, or `length()`'s `int`; an index gives the element type. Arithmetic goes through `GlslTypes.arithmetic`, comparisons give `bool`, `,` its right side, `?:` an arm. A type that cannot be told is null; nothing is guessed.
- **Includes.** What the text does not declare is asked of `Knowledge.Scope`, the knowledge of the files around it, as before: types and fields cross files on the symbol (8.3, half 2, decision 1). So a struct or a function of an included file still types.
- **The signature strip** chooses among the forms by the argument types. A form's parameter spelled with a macro whose text is one word (`#define Pixel vec4`) is the type it stands for (`ShaderTree.oneWordMacros`, as the tree leaves them at the end of the text). An array whose size the tree does not keep (`vec2[]`) fits one of that element type of any size; two sizes that are both written must be equal. Forms that differ only by an array's size stay apart only where the argument's size is written.
- **An older tree.** As for words (`AnalysisScheduler.alike`), a value is typed only if its `.` stands at or before where the texts stop being alike. An argument is typed only if the `,` or `)` behind it does too, and that is not its own end (the argument is still being typed). Otherwise nothing is told until the analysis arrives.

**Oracle** (`tools/tree/complete.sh` with `PLACES=1`; `CompletionOracleTest` for the recorded cases). It counts every member written in the recorded cases and in the 256 libretro texts with `FRAGMENT` defined, and calls a place offered when the strip, asked behind the `.`, offers the member written there:

| | Recorded | Corpus |
| --- | --- | --- |
| Member places | 639 | 29,626 |
| Offered by `GlslExpression` | 613 | 17,712 |
| **Offered by the typer** | **630** | **26,622** |
| Missed: a swizzle the list does not spell (`zw`, `bgr`, `xxxx`) | 6 | 2,970 |
| Missed: a value out of a macro's text inside another macro's arguments | 0 | 34 |
| Missed: a struct declared twice (`d01`), a variable of a struct without a name (`e09`) | 3 | 0 |
| Offered before and not now | 1 (`d01`) | 0 |

The one member of an extension's type the text does not declare (`c01_ext_types_es100.frag:7`) is offered: `GlslTypes` knows what `texture2DLodEXT` returns. Argument types: at every argument of a call of the text's own function with a definition, the typer gives the parameter's type at 445 of 445 places in the recorded cases (240 calls), and at 29,033 of 29,056 in the corpus. Of the rest, 6 are not told and 17 are an `int` where the parameter is a `float`; both are `int` mixed with `float`, which only desktop GLSL converts. `CompletionOracleTest` lists every place not told, as it lists the members missed. Of the corpus calls, the signature strip shows the form base showed at all but one, `hash` in `reinder-wolfenstein3d.glsl`, where it now shows the `vec2` form that the argument takes.

What the generator cannot produce: a member being typed with a tree a key old (the stale rule is tested by hand, `LineCompletionTest`); a member of a value of a file included in project mode (the oracle reads single files; tested by hand); a swizzle the strip does not list; two structs or two heads named alike (no corpus text has them; tested by hand); the time a key takes.

**Cost.** Main thread, desktop JVM, in one long `main` with and without a macro on every line, at its top and its bottom: opening the strip behind a `.` takes 0.001 to 0.009 ms median at 5,000 lines and 0.001 to 0.002 ms at 1 MiB, and argument types 0.001 to 0.004 ms; before the tree it was 0.001 to 0.011 ms. A value of more than 400 compiled tokens, or a call of more than 2,000, is not typed. At its bound a value takes at most 0.06 ms (a sum of calls to a function with four overloads) and a call 0.08 ms (calls to that function as arguments up to the caret, as far behind the `(` as the strip still finds the call); past it, at most 0.013 ms. Before the tree, at most 200 tokens before the `.` and 400 from the name called to the caret were read. The bound of a call is larger because only its arguments before the caret are typed, so the rest of it costs only the reading, and a call of the corpus whose first arguments base typed has up to 599 tokens. Worker: the whole analysis, against the reader before, paired and alternating, is +0.0 ms at 50 KB, +0.07 ms at 5,000 lines (5.6 ms) and +0.0 to +0.8 ms at 1 MiB (38 ms); the declarations walk with types, fields and parameters is +0.03, +0.06 and +0.4 ms of that.

### 9.12 The consumers: Look up, the outline and the include links

Since stage 4 (PR 4) `GlslKnowledge` answers from the document's syntax tree, the one the analysis keeps for colour and completion (`Syntax.knowledge(reading)`). The reader of half 1 is gone with it: `GlslDeclarations`, `GlslStatement`, `GlslSymbols`, `GlslLocals`, `Knowledge.folds()` and the builder `Analysis` fed line by line, with its budget of 10,000 symbols and 524,288 characters. No editor feature reads `GlslLexer` any more; `PreprocessorScan` does, for the build, until stage 5.

- **What the tree tells.** The declarations walk (`ShaderTree.declarations`) tells, besides each name's scope and type, where its name is written as a `Meaning` has it (in a `#define` line for a name a macro's text writes), where it is written (`written`: the declarator, parameter, head of a function or type of a struct, the declaration that holds it, and where the white space and comments before it start), each `#define` that is compiled (`defined`: its line, where its parameters are written) and each `#include` path that may be compiled (`included`). `GlslKnowledge` makes the symbols from that and the text: a detail is the text of the declaration up to its declarator, white space and comments made one space (GLSL code has no strings, so a `//` or `/*` there starts a comment). The parameters of a function's head are the parts of its parentheses between commas, in their order; one without a name has the type written there.
- **`symbols()`**, the outline: what the compiler sees outside of functions, in the order of the text. What an arm that is off declares is not in it, nor is a `#define` in an arm the tree cannot decide and guesses off (the tree keeps only that the name may change); a declaration a macro makes is, at the name the macro is given or its text writes. A local prototype and a variable behind `#if 1 … #else #endif` inside a function are not outside of functions. An unnamed parameter is one, in its place, with its type (`vec2 g(float, float y)` has the parts `float` and `float y`). An array's type has no size (`vec3[]`); the detail still spells it. A variable declared with a struct body spells the body in its detail. The instance of a struct without a name is a variable with the struct's fields as parts, as a block's instance is; a block instance's detail and kind come from what stands before the block's brace.
- **`at(offset, word)`**: the tree's `Meanings` at offset, then the declaration whose name is written where the meaning says. A function answers with every form, those the tree says the call may mean first (declared before it, with as many parameters as it has arguments), then the others in the order of the text. A parameter of a macro answers in its `#define` line. A name in a macro's text means once per invocation; each declaration it means is told once. Where the word is not written at offset as code, in a comment or a quoted path, or not at all (an offset of a text a key newer), and where the tree says it is not compiled (an arm that is off or one only the device decides, the text of a macro not invoked yet, a `#pragma` line), the declaration of that name seen there that was read last answers, else the first outside of functions; offset -1 asks by name only. So Look up says what the name means where it is compiled; Go to definition says it is not compiled there. A name the tree says means something of the language, nothing it can tell, or something declared twice answers nothing.
- **Declared only in an arm the device decides.** A name declared only in an `#ifdef` only the device decides (`#ifdef GL_OES_standard_derivatives float aa(float d) {…} #endif`) is offered by completion, and Go to definition says "aa may be declared in an #if only the device decides", but the outline leaves it out and Look up shows the sheet of a name declared nowhere: the tree keeps no place for such a name, and the `tree` package has no room for one.
- **Documentation** is the comment in the gap before the declaration: the comments on the lines right above it with no empty line between, else the comment behind it on its last line (8.4). A directive between is not a comment, so the gap ends at it.
- **`links()`** are the `#include` paths that may be compiled; one in an arm that is off is not one (the build splices it all the same; the compiler does not see it).
- **Uses** scopes a rename of a local with the analysis' knowledge when it is that of the text, else with a knowledge of the text read once.

**Oracle and tests.** Run on the 668 recorded cases (`MeaningOracle.cases()`), base against head, with a probe that needs the old reader, so it does not stay in the repository:

| Outline: kind, name, line, type, detail, parts, comment | Rows | Not generated | Judged |
| --- | --- | --- | --- |
| Alike in every field | 7,676 | | |
| Only before: in an arm that is off | 3,134 | 10 | The tree follows the compiler |
| Only before: a `#define` in an arm the tree cannot decide and guesses off | 2,140 | 0 | The tree keeps no text there |
| Only before: other | 17 | 5 | Two local prototypes and a local behind `#if 1 … #else` (not outside of functions), a name across a continuation (now `k2`), a macro around a name (now what it makes); 12 generated behind an `#elif` after `#else`, or words of a comment that continues a directive |
| Only now: made by a macro's invocation in the line | 8 | 8 | Declarations the old reader could not see |
| Only now: other | 4 | 2 | A struct after a `#if 1` function the old reader lost, the name across a continuation |
| A type differs | 17 | 17 | Arrays without their size; the type of a block's instance told |
| Parts differ | 4 | 4 | Array sizes; a block's field from the arm that is compiled |
| A detail differs | 3 | 3 | The struct body spelled |
| A comment differs | 137 | 0 | A comment inside a `#define` line continued by a block comment is not behind it |

| Rename scope at every name (`WordPlaces.functionOf`) | Places | Not generated | Judged |
| --- | --- | --- | --- |
| Alike | 8,920 | | |
| Only before: a member behind `.` | 18 | 18 | The old reader scoped a swizzle or field to a parameter named alike |
| Only before: in a line that is off or undecided | 4,328 | 13 | Not compiled in that program; a name there that has a declaration seen there is scoped as before (783 places) |
| Only before: a macro defined inside a function, in its lines or comments | 533 | 0 | A macro is not a local |
| Only before: other | 246 | 14 | Globals, the function's own name and a call of the language scoped as locals (6); a local a macro's text declares, whose name is written in the `#define` line outside of the function (5); a parameter declared twice (2); a field of a global struct (1); the rest generated macros |
| Only now | 48 | 45 | Locals the old reader missed: structs and their fields inside functions, names that are words of another version, locals made by a macro's invocation, names across continuations, local prototypes |

A field behind a `.` whose struct another file declares is told by the type of the value before it, as completion behind the `.` types it (`GlslSyntax.field`). Such a member never answers with a global of its name, where it is compiled: in a line switched off by `#if 0` the tree says nothing of it, and Look up answers by the name alone, so a global of that name answers.

`tools/tree/lookup.sh` (`LookUpOracle`, and `LookUpOracleTest` for the examples): at every name of every file of the examples' programs, Look up's declaration against Go to definition's place. Alike at 2,055; at 16 Go to definition goes to an included file and Look up finds the same declaration there by the name; at 169 Go to definition has no name to go to (a comment, a path in `#pragma se input`, a word of a `#pragma` line) and Look up answers by what is seen there, as before; no other class, and `LookUpOracleTest` fails on any other, "include: other" too. `GlslKnowledgeTest` holds the rules, each re-seeded broken and caught: the meaning at the name, each declaration once for a name in a macro's text, the fallback in a comment and where the tree says not compiled, the comment above and behind, links in an arm that is off, parameters in their order with an unnamed one's type, types, a block instance's array type and its name, a struct without a name, a macro's parameter places (not in a comment), and the name place of a declaration a macro makes. Positions hunted: a name at the very start and end of the text, inside a macro's invocation, in a `#define` line, a parameter, a field, a local hiding a global, a comment separated by an empty line or a directive, an `#include` in an arm that is off, a knowledge a key behind the text. What the generator cannot produce: a doc comment of an included file's function as the project reads it (tested by hand, `IncludedNamesTest` and the device), declarations in arms a driver decides of a real shader (none in the corpus but the precision template), and the time a key takes.

**Cost.** Desktop JVM, paired and alternating, two rounds, on corpus code (libretro's procedural shaders run together): the whole analysis after a key drops by 0.50 to 0.55 ms at 50 KB (of 2.2), 1.6 to 1.9 ms at 5,000 lines (of 6.5 to 7.8) and 10.2 to 12.3 ms at 1 MiB (of 39): the second reading of the text is gone. On a text dense with declarations (10,200 generated functions, each with a uniform and a doc comment, 20,400 outline symbols, 1 MiB) it rises from 48 to 53 to 54 ms: making a symbol, its detail and its comment for every declaration costs more there than the old reader's statement guesses did, and the meanings are read ahead on the worker (5 to 9 ms) so the main thread never reads them; at 5,000 generated lines it is even (3.4 ms), and at 50 KB of one real shader 2.1 ms drop to 0.6. On the main thread Look up takes 0.01 ms median (p90 0.05) at 5,000 lines and 0.03 ms (p90 0.07 to 0.15) at 1 MiB, the outline's 543 and 3,782 symbols 0.01 and 0.03 ms. A name in a macro's text is told once per declaration however often the macro is invoked: on `f0` in `#define CALL(v) f0(v)` invoked 1,660 times in 5,816 lines Look up takes 1.4 ms, and 8.5 ms at 22,000 invocations in 1.4 MB; what is left is the tree's meanings, which scan every invocation. On emulator-5556 (Android 6), there, at 1,430 invocations in 5,010 lines, the name strip takes 1.5 to 1.9 ms, and 0.19 ms on the function's own declaration. At the 5,000-line shader, opening it: the analysis takes 122 to 157 ms (median 151) against the base's 184 to 213 ms (median 196). On its main thread the name strip takes 0.04 to 0.34 ms, Look up's knowledge 0.02 to 0.44 ms of the 5 to 13 ms the sheet takes to build (the base: 0.01 to 0.48 of 5.5 to 10), the outline's 531 rows 1.1 to 2.1 ms.
