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
	/** What a person can do about it. */
	public enum Why {
		OTHER_SHADER, OTHER_SIZE, UNREADABLE, NEWER, ELSE
	}

	@StringRes
	final int text;
	private final Object[] args;
	// Whether the size that comes next may take it.
	boolean bySize;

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
	public Why why() {
		return text == R.string.state_other_shader ? Why.OTHER_SHADER
				: text == R.string.state_other_target ? Why.OTHER_SIZE
				: text == R.string.state_none ||
						text == R.string.state_damaged ? Why.UNREADABLE
				: text == R.string.state_newer ? Why.NEWER
				: Why.ELSE;
	}

	// What ran is gone: the shader started anew.
	public boolean isLost() {
		return text == R.string.state_started_anew;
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

	// The state goes on nowhere, as another shader or text was set, another
	// state asked for, or the view went: nothing to tell a person.
	public boolean isOvertaken() {
		return text == R.string.state_overtaken;
	}

	@NonNull
	static StateRefused overtaken() {
		return new StateRefused(R.string.state_overtaken);
	}

	// The shader it is for does not run.
	@NonNull
	static StateRefused noShader() {
		return new StateRefused(R.string.state_no_shader);
	}

	// Found out too late to keep what ran.
	@NonNull
	static StateRefused startedAnew() {
		return new StateRefused(R.string.state_started_anew);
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

	// follows: the target has the size of the screen.
	@NonNull
	static StateRefused otherTarget(@NonNull ShaderState.Past was,
			@NonNull PassTarget is, boolean follows) {
		var refused = new StateRefused(R.string.state_other_target, was.file(),
				target(was.size(), was.locations(), was.formats(),
						was.levels()),
				target(is.size(), is.read(), is.formats(), is.levels()));
		refused.bySize = follows && !was.size().equals(is.size());
		return refused;
	}

	// All that is compared: the size, each output read, by its location
	// but for the first alone, and levels= as it is written.
	@NonNull
	static String target(@NonNull RenderPlan.Size size, int locations,
			@NonNull List<Format> formats, int levels) {
		var text = new StringBuilder(size.width() + " × " + size.height());
		for (int slot = 0, at = 0; slot < formats.size(); ++at) {
			if ((locations & 1 << at) != 0) {
				text.append(slot > 0 ? ", " : " ")
						.append(locations != 1 ? at + ": " : "")
						.append(formats.get(slot++).name()
								.toLowerCase(Locale.ROOT));
			}
		}
		return text.append(levels > 1 ? " levels=" + levels : "").toString();
	}
}
