package de.markusfisch.android.shadereditor.opengl;

import android.content.res.Resources;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;

import java.util.List;
import java.util.Locale;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;

/** Why a shader's state is not saved, or not gone on from. */
public final class StateRefused extends Exception {
	@StringRes
	final int text;
	private final Object[] args;

	private StateRefused(@StringRes int text, Object... args) {
		this.text = text;
		this.args = args;
	}

	// Made in frames, and not a fault: without a stack.
	@NonNull
	@Override
	public synchronized Throwable fillInStackTrace() {
		return this;
	}

	// In words for a person.
	@NonNull
	public String say(@NonNull Resources resources) {
		return resources.getString(text, args);
	}

	@NonNull
	static StateRefused noState() {
		return new StateRefused(R.string.state_none);
	}

	@NonNull
	static StateRefused damaged() {
		return new StateRefused(R.string.state_damaged);
	}

	@NonNull
	static StateRefused newer() {
		return new StateRefused(R.string.state_newer);
	}

	@NonNull
	static StateRefused tooLarge() {
		return new StateRefused(R.string.state_too_large);
	}

	@NonNull
	static StateRefused device() {
		return new StateRefused(R.string.state_device);
	}

	// Only one of them, the state or the shader, has a past of file.
	@NonNull
	static StateRefused otherShader(@NonNull ProjectPath file) {
		return new StateRefused(R.string.state_other_shader, file);
	}

	@NonNull
	static StateRefused otherTarget(@NonNull ShaderState.Past was,
			@NonNull RenderPlan.Size size, @NonNull List<Format> formats) {
		return new StateRefused(R.string.state_other_target, was.file(),
				target(was.size(), was.formats()), target(size, formats));
	}

	private static String target(RenderPlan.Size size, List<Format> formats) {
		var text = new StringBuilder(size.width() + " × " + size.height());
		for (int i = 0; i < formats.size(); ++i) {
			text.append(i > 0 ? ", " : " ").append(
					formats.get(i).name().toLowerCase(Locale.ROOT));
		}
		return text.toString();
	}
}
