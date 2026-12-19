package de.markusfisch.android.shadereditor.fragment;

import android.content.Context;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.ShaderToySource;

/**
 * The fix of the row that says a file is Shadertoy's form: convert it,
 * as the Shaders do by themselves, as one undo step.
 */
final class ShaderToyFix implements CodeView.RowFix {
	@NonNull
	private final Context context;
	@NonNull
	private final Supplier<Document> document;
	@NonNull
	private final CodeView.RowFix other;

	ShaderToyFix(@NonNull Context context,
			@NonNull Supplier<Document> document,
			@NonNull CodeView.RowFix other) {
		this.context = context;
		this.document = document;
		this.other = other;
	}

	@NonNull
	@Override
	public List<CodeView.Fix> fixes(int line,
			@NonNull List<String> messages) {
		List<CodeView.Fix> fixes = new ArrayList<>(
				other.fixes(line, messages));
		if (offered(messages)) {
			fixes.add(0, CodeView.Fix.of(
					context.getString(R.string.fix_convert_shadertoy)));
		}
		return fixes;
	}

	@Override
	public void apply(int line, @NonNull List<String> messages, int index) {
		if (!offered(messages)) {
			other.apply(line, messages, index);
		} else if (index == 0) {
			ShaderToySource.convert(document.get());
		} else {
			other.apply(line, messages, index - 1);
		}
	}

	private boolean offered(@NonNull List<String> messages) {
		return messages.contains(ProjectDiagnostic.SHADERTOY_FORM) &&
				offered(messages, document.get().text().toString());
	}

	// Only while the text is still what the row says it is.
	static boolean offered(@NonNull List<String> messages,
			@NonNull String text) {
		return messages.contains(ProjectDiagnostic.SHADERTOY_FORM) &&
				ShaderToySource.needsConversion(text);
	}
}
