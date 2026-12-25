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
	private final int title;
	@StringRes
	final int text;
	private final Object[] args;
	// Whether the size that comes next may take it.
	boolean bySize;
	// Where only the picture is the other way round: what says so, with the
	// name of the state. Else 0.
	@StringRes
	private int turn;

	private StateRefused(@StringRes int title, @StringRes int text,
			Object... args) {
		this.title = title;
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

	// Over that where it is not opened, with the name of the state.
	@StringRes
	public int title() {
		return title;
	}

	@StringRes
	public int turn() {
		return turn;
	}

	// The file is of no use to anybody.
	public boolean isUnreadable() {
		return title == R.string.state_unreadable_title;
	}

	// What ran is gone: the shader started anew.
	public boolean isLost() {
		return text == R.string.state_started_anew;
	}

	@NonNull
	static StateRefused noState() {
		return new StateRefused(R.string.state_unreadable_title,
				R.string.state_none);
	}

	@NonNull
	public static StateRefused damaged() {
		return new StateRefused(R.string.state_unreadable_title,
				R.string.state_damaged);
	}

	@NonNull
	static StateRefused newer() {
		return new StateRefused(R.string.state_newer_title,
				R.string.state_newer);
	}

	@NonNull
	public static StateRefused tooLarge() {
		return new StateRefused(R.string.state_not_opened_title,
				R.string.state_too_large);
	}

	public boolean isTooLarge() {
		return text == R.string.state_too_large;
	}

	// The state goes on nowhere, as another shader or text was set, another
	// state asked for, or the view went: nothing to tell a person.
	public boolean isOvertaken() {
		return text == R.string.state_overtaken;
	}

	@NonNull
	static StateRefused overtaken() {
		return new StateRefused(R.string.state_not_opened_title,
				R.string.state_overtaken);
	}

	// The shader it is for does not run.
	@NonNull
	static StateRefused noShader() {
		return new StateRefused(R.string.state_not_opened_title,
				R.string.state_no_shader);
	}

	// Found out too late to keep what ran.
	@NonNull
	static StateRefused startedAnew() {
		return new StateRefused(R.string.state_not_opened_title,
				R.string.state_started_anew);
	}

	// name was saved from the shader from.
	@NonNull
	public static StateRefused notFrom(@NonNull String name,
			@NonNull String from) {
		return new StateRefused(R.string.state_not_from_title,
				R.string.state_not_from, name, from);
	}

	// What runs could not be put away: full, as the phone is.
	@NonNull
	public static StateRefused notKept(boolean full) {
		return new StateRefused(R.string.state_not_opened_title, full
				? R.string.state_not_kept_full : R.string.state_not_kept);
	}

	// The storage does not give the file.
	@NonNull
	public static StateRefused notRead() {
		return new StateRefused(R.string.state_not_opened_title,
				R.string.state_not_read);
	}

	@NonNull
	static StateRefused device() {
		return new StateRefused(R.string.state_not_opened_title,
				R.string.state_device);
	}

	// Only one of them, the state or the shader, has a past of file.
	@NonNull
	static StateRefused otherShader(@NonNull ProjectPath file) {
		return new StateRefused(R.string.state_no_fit_title,
				R.string.state_other_shader, file);
	}

	// follows: the target has the size of the screen.
	@NonNull
	static StateRefused otherTarget(@NonNull ShaderState.Past was,
			@NonNull PassTarget is, boolean follows) {
		var refused = new StateRefused(R.string.state_no_fit_title,
				R.string.state_other_target, was.file(),
				target(was.size(), was.locations(), was.formats(),
						was.levels()),
				target(is.size(), is.read(), is.formats(), is.levels()));
		refused.bySize = follows && !was.size().equals(is.size());
		int then = was.size().width() - was.size().height();
		int now = is.size().width() - is.size().height();
		if (follows && Integer.signum(then) * Integer.signum(now) < 0 &&
				was.formats().equals(is.formats()) &&
				was.locations() == is.read() &&
				was.levels() == is.levels()) {
			refused.turn = then < 0 ? R.string.state_saved_upright
					: R.string.state_saved_sideways;
		}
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
