package de.markusfisch.android.shadereditor.fragment;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.AddPrecision;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Twigl;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyProject;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.ShaderToySource;

/**
 * The fixes of a row that change the file as a whole, each one undo step:
 * Convert from Shadertoy for the row that says a file is its form, as the
 * Shaders do by themselves, Convert from twigl likewise, and Add precision
 * for the row that says a float has none.
 */
final class WholeFileFixes implements CodeView.RowFix {
	@NonNull
	private final Context context;
	@NonNull
	private final FileFixes.Host host;
	@NonNull
	private final CodeView.RowFix other;

	WholeFileFixes(@NonNull Context context,
			@NonNull FileFixes.Host host,
			@NonNull CodeView.RowFix other) {
		this.context = context;
		this.host = host;
		this.other = other;
	}

	@NonNull
	@Override
	public List<CodeView.Fix> fixes(int line,
			@NonNull List<String> messages) {
		List<CodeView.Fix> fixes = new ArrayList<>();
		String text = host.document().text().toString();
		if (convert(messages, text)) {
			fixes.add(CodeView.Fix.of(
					context.getString(R.string.fix_convert_shadertoy)));
		}
		if (twigl(messages, text) != null) {
			fixes.add(CodeView.Fix.of(
					context.getString(R.string.fix_convert_twigl)));
		}
		if (precision(messages, text)) {
			fixes.add(CodeView.Fix.of(
					context.getString(R.string.fix_add_precision)));
		}
		fixes.addAll(other.fixes(line, messages));
		return fixes;
	}

	@Override
	public void apply(int line, @NonNull List<String> messages, int index) {
		String text = host.document().text().toString();
		Twigl twigl = twigl(messages, text);
		if (convert(messages, text) && index-- == 0) {
			convert(messages);
		} else if (twigl != null && index-- == 0) {
			ShaderToySource.replace(host.document(), twigl.text(),
					twigl.code());
		} else if (precision(messages, text) && index-- == 0) {
			AddPrecision.apply(host.document());
		} else {
			other.apply(line, messages, index);
		}
	}

	// Only while the text is still what the row says it is: the rows
	// stay until the next build.
	static boolean convert(@NonNull List<String> messages,
			@NonNull String text) {
		return (messages.contains(ProjectDiagnostic.SHADERTOY_FORM) ||
				messages.contains(ProjectDiagnostic.SHADERTOY_PASS)) &&
				ShaderToySource.needsConversion(text);
	}

	// Likewise: the text converted, or null.
	@Nullable
	static Twigl twigl(@NonNull List<String> messages,
			@NonNull String text) {
		return Collections.disjoint(messages, ProjectDiagnostic.TWIGL_FORMS)
				? null : Twigl.of(text);
	}

	// With the Common tab beside the file, once that is read; not over a
	// text that changed meanwhile.
	private void convert(@NonNull List<String> messages) {
		Document document = host.document();
		FileLinks links = host.links();
		ProjectPath common = links != null ? ProjectPath.resolve(
				links.place(), ShaderToyProject.COMMON).value() : null;
		if (common == null || common.equals(links.place())) {
			write(document, messages, null);
			return;
		}
		int revision = document.revision();
		links.load(List.of(common), problem -> {
			Document beside = problem == null ? links.document(common) : null;
			if (host.document() == document &&
					document.revision() == revision) {
				write(document, messages, beside != null
						? beside.text().toString()
						: null);
			}
		});
	}

	// What the import writes for a tab, as one undo step, the caret on
	// the author's first line.
	static void write(@NonNull Document document,
			@NonNull List<String> messages, @Nullable String common) {
		ShaderToyProject.Tab tab = ShaderToyProject.tab(
				document.text().toString(),
				messages.contains(ProjectDiagnostic.SHADERTOY_PASS), common);
		ShaderToySource.replace(document, tab.text(), tab.code());
	}

	// Likewise: a second tap adds no second block.
	static boolean precision(@NonNull List<String> messages,
			@NonNull String text) {
		if (text.contains(AddPrecision.BLOCK)) {
			return false;
		}
		for (String message : messages) {
			if (ProjectDiagnostic.isNoPrecision(message)) {
				return true;
			}
		}
		return false;
	}
}
