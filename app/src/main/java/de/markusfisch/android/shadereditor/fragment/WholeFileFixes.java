package de.markusfisch.android.shadereditor.fragment;

import android.content.Context;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.AddPrecision;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.ShaderToySource;

/**
 * The fixes of a row that change the file as a whole, each one undo step:
 * Convert from Shadertoy for the row that says a file is its form, as the
 * Shaders do by themselves, and Add precision for the row that says a
 * float has none.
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
		if (convert(messages, text) && index-- == 0) {
			ShaderToySource.convert(host.document());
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
		return messages.contains(ProjectDiagnostic.SHADERTOY_FORM) &&
				ShaderToySource.needsConversion(text);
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
