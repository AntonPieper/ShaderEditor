package de.markusfisch.android.shadereditor.fragment;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.AddPrecision;
import de.markusfisch.android.shadereditor.editor.AttachInput;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.editor.UseBuiltin;
import de.markusfisch.android.shadereditor.opengl.UniformWarnings;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.HostCompletion;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.weather.WeatherKeeper;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.SaidWords;

/**
 * The fixes of the error row: for a file a line names that is not
 * there, Use the nearest name in its folder and Create it, or Add the
 * library that the manifest names and lib/ lacks; then what else offers a
 * fix.
 */
final class FileFixes implements CodeView.RowFix {
	/** What the fixes are of. */
	interface Host {
		/** Return the files around the file shown, or null. */
		@Nullable
		FileLinks links();

		/** Return what a marked message says, or null. */
		@Nullable
		default Said said(@NonNull String message) {
			return null;
		}

		/** Return the document shown. */
		@NonNull
		Document document();
	}

	@NonNull
	private final Context context;
	@NonNull
	private final Host host;
	@NonNull
	private final CodeView.RowFix other;

	FileFixes(@NonNull Context context, @NonNull Host host,
			@NonNull CodeView.RowFix other) {
		this.context = context;
		this.host = host;
		this.other = other;
	}

	@NonNull
	@Override
	public List<CodeView.Fix> fixes(int line,
			@NonNull List<String> messages) {
		String warning = mendable(messages);
		if (warning != null) {
			return ofWarning(warning);
		}
		List<CodeView.Fix> fixes = new ArrayList<>();
		String name = unquoted(messages);
		if (name != null) {
			String quoted = '"' + name + '"';
			fixes.add(use(context.getString(R.string.fix_use, quoted), quoted));
		}
		if (readsItself(messages)) {
			fixes.add(CodeView.Fix.of(context.getString(R.string.fix_use,
					HostDirective.SELF)));
		}
		HostCompletion.Missing missing = missing(line, messages);
		if (missing != null && missing.near() != null) {
			fixes.add(use(context.getString(R.string.fix_use,
					missing.use().text()), missing.use().text()));
		}
		String library = library(missing);
		if (library != null) {
			fixes.add(CodeView.Fix.of(context.getString(
					R.string.library_add_named, library)));
		} else if (missing != null && missing.creatable()) {
			fixes.add(CodeView.Fix.of(context.getString(R.string.fix_create)));
		}
		fixes.addAll(other.fixes(line, messages));
		return fixes;
	}

	// The library to add in place of one file of it.
	@Nullable
	private String library(@Nullable HostCompletion.Missing missing) {
		FileLinks links = host.links();
		return missing != null && links != null &&
				missing.kind() == HostCompletion.Kind.INCLUDE
				? links.missingLibrary(missing.path()) : null;
	}

	// "Use name": where it does not fit, the name is cut in the middle,
	// keeping "Use" and the name's extension.
	@NonNull
	static CodeView.Fix use(@NonNull String label, @NonNull String name) {
		int start = label.lastIndexOf(name);
		if (start < 0) {
			return CodeView.Fix.of(label);
		}
		int slash = name.lastIndexOf('/');
		int dot = name.lastIndexOf('.');
		int end = start + (dot > slash + 1 ? dot : name.length());
		return CodeView.Fix.cutting(label, start, end);
	}

	@Override
	public void apply(int line, @NonNull List<String> messages, int index) {
		String warning = mendable(messages);
		if (warning != null) {
			applyToWarning(warning, index);
			return;
		}
		if (unquoted(messages) != null && index-- == 0) {
			quote(line);
			return;
		}
		if (readsItself(messages) && index-- == 0) {
			Document document = host.document();
			String text = document.text().line(line);
			int from = text.indexOf('"');
			int to = text.indexOf('"', from + 1);
			if (to > from) {
				int start = document.text().lineStart(line);
				document.replace(start + from, start + to + 1,
						Text.of(HostDirective.SELF));
			}
			return;
		}
		HostCompletion.Missing missing = missing(line, messages);
		FileLinks links = host.links();
		if (missing != null && missing.near() != null && index-- == 0) {
			Document document = host.document();
			int start = document.text().lineStart(line);
			HostCompletion.Choice use = missing.use();
			document.replace(start + use.start(), start + use.end(),
					Text.of(use.text()));
		} else if (library(missing) != null && index-- == 0) {
			links.bringLibrary(missing.path());
		} else if (library(missing) == null && missing != null &&
				missing.creatable() && index-- == 0) {
			if (links != null) {
				links.create(missing);
			}
		} else {
			other.apply(line, messages, index);
		}
	}

	@NonNull
	@Override
	public List<String> shown(int line, @NonNull List<String> messages) {
		// The button says what the end of such a warning says.
		String warning = mendable(messages);
		if (warning != null) {
			List<String> said = new ArrayList<>(messages);
			Said what = host.said(warning);
			if (what != null) {
				said.set(said.indexOf(warning),
						SaidWords.of(context, what.withoutFix()));
			}
			return said;
		}
		FileLinks links = host.links();
		if (links == null) {
			return messages;
		}
		List<String> shown = new ArrayList<>(messages.size());
		String text = host.document().text().line(line);
		for (String message : messages) {
			// The line above names the file, the toolbar the folder.
			HostCompletion.Missing missing = HostCompletion.missing(text,
					links.place(), message, links);
			shown.add(missing != null ? notThere(links, missing) : message);
		}
		return shown;
	}

	// What the row says of a file that is not there.
	@NonNull
	private String notThere(@NonNull FileLinks links,
			@NonNull HostCompletion.Missing missing) {
		String library = missing.kind() == HostCompletion.Kind.INCLUDE
				? links.lackingLibrary(missing.path()) : null;
		return library == null
				? context.getString(R.string.file_not_in_folder)
				: context.getString(R.string.library_lacks_file, library,
				missing.path().getFileName());
	}

	// The file name a line has without the quotes it needs.
	@Nullable
	private String unquoted(@NonNull List<String> messages) {
		for (String message : messages) {
			Said said = host.said(message);
			if (said != null && said.kind() == Said.Kind.SOUND_QUOTE_NAME) {
				return String.valueOf(said.values().get(0));
			}
		}
		return null;
	}

	private boolean readsItself(@NonNull List<String> messages) {
		for (String message : messages) {
			Said said = host.said(message);
			if (said != null && (said.kind() == Said.Kind.READS_ITSELF ||
					said.kind() == Said.Kind.READS_ITSELF_PREVIOUS)) {
				return true;
			}
		}
		return false;
	}

	// Puts the quotes around all that follows "sound", as it is written.
	private void quote(int line) {
		Document document = host.document();
		String text = document.text().line(line);
		int word = text.indexOf("sound");
		if (word < 0) {
			return;
		}
		int from = word + "sound".length();
		while (from < text.length() && Character.isWhitespace(
				text.charAt(from))) {
			++from;
		}
		int to = text.length();
		for (String comment : new String[]{"//", "/*"}) {
			int at = text.indexOf(comment, from);
			to = at < 0 ? to : Math.min(to, at);
		}
		while (to > from && Character.isWhitespace(text.charAt(to - 1))) {
			--to;
		}
		// By the text as it is now: nothing if it is quoted meanwhile.
		if (to > from && text.substring(from, to).indexOf('"') < 0) {
			int start = document.text().lineStart(line);
			document.replace(start + from, start + to,
					Text.of('"' + text.substring(from, to) + '"'));
		}
	}

	// The first of a row's messages that is a warning with a fix.
	@Nullable
	private String mendable(@NonNull List<String> messages) {
		for (String message : messages) {
			if (!ofWarning(message).isEmpty()) {
				return message;
			}
		}
		return null;
	}

	// What the row and the list of errors offer for a warning.
	@NonNull
	List<CodeView.Fix> ofWarning(@NonNull String message) {
		Said.Kind weather = weather(message);
		if (weather != null) {
			return List.of(CodeView.Fix.of(context.getString(
					isOfPlace(weather)
							? R.string.weather_set_place
							: R.string.nav_try_again)));
		}
		if (highpFile(message) != null) {
			return List.of(CodeView.Fix.of(
					context.getString(R.string.fix_add_precision_int)));
		}
		String sampler = attachable(message);
		return sampler != null
				? ofSampler(sampler)
				: renaming(message) != null
				? List.of(CodeView.Fix.of(context.getString(R.string.fix_use,
				UniformWarnings.misnamed(message)[1])))
				: List.of();
	}

	// What it says of the weather, or null for another warning.
	@Nullable
	private Said.Kind weather(@NonNull String message) {
		Said said = host.said(message);
		return said == null ? null : switch (said.kind()) {
			case WEATHER_NO_PLACE, WEATHER_NO_PHONE, WEATHER_NO_ANSWER,
					WEATHER_OLD -> said.kind();
			default -> null;
		};
	}

	// Whether another place, or allowing the phone's, is what helps.
	private static boolean isOfPlace(@Nullable Said.Kind weather) {
		return weather == Said.Kind.WEATHER_NO_PLACE ||
				weather == Said.Kind.WEATHER_NO_PHONE;
	}

	// A channel says what it can read; any other sampler is asked.
	@NonNull
	private List<CodeView.Fix> ofSampler(@NonNull String sampler) {
		if (!UniformWarnings.channel(sampler)) {
			return List.of(CodeView.Fix.of(
					context.getString(R.string.add_uniform)));
		}
		CodeView.Fix picture = CodeView.Fix.of(
				context.getString(R.string.fix_picture));
		return !readsMore(sampler) ? List.of(picture) : List.of(
				CodeView.Fix.of(context.getString(R.string.fix_own_picture)),
				picture,
				CodeView.Fix.of(context.getString(R.string.fix_shader)),
				CodeView.Fix.of(context.getString(R.string.passes_microphone)),
				CodeView.Fix.of(context.getString(R.string.passes_playback)));
	}

	// Whether sampler is a channel that can read a picture or a shader: a
	// cube map is a picture only.
	private boolean readsMore(@NonNull String sampler) {
		return UniformWarnings.channel(sampler) &&
				!"samplerCube".equals(AttachInput.type(
						host.document().text().toString(), sampler));
	}

	// Returns whether the text was changed; Add to shader opens a screen.
	boolean applyToWarning(@NonNull String message, int index) {
		Said.Kind weather = weather(message);
		if (isOfPlace(weather)) {
			WeatherSheet.show(context);
			return false;
		} else if (weather != null) {
			WeatherKeeper keeper = WeatherKeeper.get(context);
			if (keeper != null) {
				keeper.tryAgain();
			}
			return false;
		}
		ProjectPath file = highpFile(message);
		if (file != null) {
			return addPrecision(file);
		}
		String sampler = attachable(message);
		if (sampler != null) {
			boolean channel = readsMore(sampler);
			if (channel && index == 0) {
				return readOwnPicture(sampler);
			} else if (channel && index > 2) {
				return hear(sampler, index == 3 ? HostDirective.MICROPHONE
						: HostDirective.PLAYBACK);
			}
			host.links().attachInput(sampler, channel && index == 2);
			return false;
		}
		// By the text as it is now: nothing if the rule no longer holds.
		UseBuiltin.Edit use = renaming(message);
		if (use != null) {
			host.document().replace(use.start(), use.end(),
					Text.of(use.text()));
		}
		return use != null;
	}

	// The file that "precision highp int;" at its top cures, as the message
	// says, or null, also once the file has it: the rows stay until the next
	// build.
	@Nullable
	private ProjectPath highpFile(@NonNull String message) {
		Said said = host.said(message);
		String path = said != null ? said.highpFile() : null;
		ProjectPath file = path != null ? ProjectPath.of(path) : null;
		Document document = file != null ? builtBy(file) : null;
		return document == null || AddPrecision.takesInt(AddPrecision.lines(
				document.text().toString())) ? file : null;
	}

	// The document of file where that is at hand; a shader of the database
	// is the one shown.
	@Nullable
	private Document builtBy(@NonNull ProjectPath file) {
		FileLinks links = host.links();
		return links == null || file.equals(links.file()) ? host.document()
				: links.document(file);
	}

	// Into the file that is built, which another than the one shown opens
	// with, so that it is seen and can be undone. Returns whether that is
	// the one shown.
	private boolean addPrecision(@NonNull ProjectPath file) {
		FileLinks links = host.links();
		if (links == null || file.equals(links.file())) {
			return AddPrecision.applyInt(host.document());
		}
		links.load(List.of(file), problem -> {
			Document document = problem == null ? links.document(file) : null;
			if (document != null) {
				AddPrecision.applyInt(document);
				links.open(file, 1);
			}
		});
		return false;
	}

	// The frame before of the file itself, as one undo step. On Shadertoy
	// only a buffer can read that, so a tab as the conversion wrote it
	// becomes what the import writes for a buffer.
	private boolean readOwnPicture(@NonNull String sampler) {
		AttachInput.Edit edit = AttachInput.edit(
				host.document().text().toString(), sampler,
				"#pragma se input self frame=previous filter=linear\n" +
						"uniform sampler2D " +
						sampler + ";");
		if (edit == null) {
			return false;
		}
		Document document = host.document();
		document.beginBatch();
		document.replace(edit.start(), edit.end(), Text.of(edit.text()));
		// Not where the device is known not to draw half floats.
		if (host.links().drawnFormats().contains(
				HostDirective.Format.RGBA16F)) {
			keepState(document);
		}
		document.endBatch();
		return true;
	}

	// The samples of word as a sound channel of ShaderToy has them, as one
	// undo step; the engine asks for the permission as for every shader.
	private boolean hear(@NonNull String sampler, @NonNull String word) {
		AttachInput.Edit edit = AttachInput.edit(
				host.document().text().toString(), sampler,
				"#pragma se input " + word +
						" form=shadertoy filter=linear\nuniform sampler2D " +
						sampler + ";");
		if (edit == null) {
			return false;
		}
		host.document().replace(edit.start(), edit.end(),
				Text.of(edit.text()));
		return true;
	}

	// Numbers that are negative or above 1 and the alpha stay as drawn.
	private static void keepState(@NonNull Document document) {
		String text = document.text().toString();
		String out = "out vec4 shaderToyColor;";
		String opaque = "shaderToyColor = vec4(color.rgb, 1.0);";
		int at = text.indexOf(out);
		int drawn = text.indexOf(opaque);
		if (at < 0 || drawn < at || text.contains("#pragma se output")) {
			return;
		}
		// The later one first, which leaves the earlier place.
		document.replace(drawn, drawn + opaque.length(),
				Text.of("shaderToyColor = color;"));
		document.replace(at, at,
				Text.of("#pragma se output format=rgba16f\n"));
	}

	// The rename for a likely typo, where the file is a shader of a folder
	// that can be changed (as for Add to shader) or one of the database.
	@Nullable
	private UseBuiltin.Edit renaming(@NonNull String message) {
		String[] names = UniformWarnings.misnamed(message);
		FileLinks links = host.links();
		return names != null && (links == null || links.canAttachInput())
				? UseBuiltin.edit(host.document().text().toString(),
				names[0], names[1])
				: null;
	}

	// The sampler of a message that reads black for want of an input,
	// when one can be attached to it: its declaration is as the build
	// read it, and its file is a shader of a folder that can be changed.
	@Nullable
	private String attachable(@NonNull String message) {
		FileLinks links = host.links();
		String sampler = UniformWarnings.unattached(message);
		return sampler != null && links != null && links.canAttachInput() &&
				AttachInput.offered(host.document().text().toString(), sampler)
				? sampler
				: null;
	}

	@Nullable
	private HostCompletion.Missing missing(int line,
			@NonNull List<String> messages) {
		FileLinks links = host.links();
		if (links == null) {
			return null;
		}
		String text = host.document().text().line(line);
		for (String message : messages) {
			HostCompletion.Missing missing = HostCompletion.missing(text,
					links.place(), message, links);
			ProjectPath to = missing != null
					? links.renamed(missing.path())
					: null;
			HostCompletion.Choice use = to != null
					? HostCompletion.retarget(text, links.place(),
					missing.path(), to, missing.path())
					: null;
			// The file renamed or moved is what the line meant.
			if (use != null) {
				return new HostCompletion.Missing(missing.path(),
						missing.kind(), use.text(), use, missing.text());
			} else if (missing != null) {
				return missing;
			}
		}
		return null;
	}
}
