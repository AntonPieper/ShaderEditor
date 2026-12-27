package de.markusfisch.android.shadereditor.activity.managers;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.util.Supplier;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.snackbar.Snackbar;

import java.util.Objects;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.Message;

/**
 * What a Restart put aside of what the shader keeps comes back with the Undo
 * of the message about it. The message outlives a turn, and goes once
 * another shader or state runs. Main thread only.
 */
public final class RestartUndo {
	/** What a turn keeps. */
	public static final class Model extends ViewModel {
		final Handler main = new Handler(Looper.getMainLooper());
		// The shader whose Restart can be undone, or null.
		@Nullable
		private String undoable;
		// The one that runs.
		@Nullable
		private String shader;
		// The message is still to be shown.
		private boolean untold;
		// What it says: went back to then, null for a Restart.
		@Nullable
		private String wentTo;
	}

	private final AppCompatActivity activity;
	private final ShaderViewManager view;
	// The file in the editor, null where none of a folder is.
	private final Supplier<ProjectFile> open;
	private final Model model;
	@Nullable
	private Snackbar said;
	// A Restart was asked for and is not made yet.
	private boolean restarting;
	// The shader it was asked for, null on a screen made again since.
	@Nullable
	private String asked;
	private boolean destroyed;

	RestartUndo(@NonNull AppCompatActivity activity,
			@NonNull ShaderViewManager view,
			@NonNull Supplier<ProjectFile> open) {
		this.activity = activity;
		this.view = view;
		this.open = open;
		model = new ViewModelProvider(activity).get(Model.class);
		// Of the screen before this one, once this is made.
		model.main.post(this::tell);
	}

	void destroy() {
		destroyed = true;
		// A turn tells it again, as its Undo is not to be lost.
		model.untold |= model.undoable != null && said != null &&
				said.isShownOrQueued();
	}

	/**
	 * What runs is started anew. Returns whether the Undo of the Restart
	 * before still stands or is about to: a second tap is not to take it
	 * away.
	 */
	boolean restarts() {
		boolean again = restarting || model.undoable != null &&
				said != null && said.isShownOrQueued();
		restarting = true;
		asked = inFront();
		return again;
	}

	/** It was: whether what the shader kept is aside, for Undo. */
	void restarted(boolean undoable) {
		restarting = false;
		model.wentTo = null;
		ProjectFile file = open.get();
		if (undoable && file != null &&
				file.getProject().running() != null) {
			model.undoable = shader(file, file.getProject().running());
			model.untold = true;
			tell();
		}
	}

	/** It was not: says what would be lost, and offers it all the same. */
	void held() {
		restarting = false;
		String of = inFront();
		if (destroyed || asked != null && !asked.equals(of)) {
			return;
		}
		// The Undo of one before that still stood stands again after this.
		if (said == null || !said.isShownOrQueued()) {
			model.undoable = null;
		}
		show(activity.getString(R.string.restart_held),
				R.string.restart_anyway, () -> {
			// Another may be in front, with nothing that runs.
			if (Objects.equals(of, inFront())) {
				view.restartAnyway();
			}
		});
		Snackbar held = said;
		held.addCallback(new Snackbar.Callback() {
			@Override
			public void onDismissed(Snackbar bar, int event) {
				if ((event == DISMISS_EVENT_TIMEOUT ||
						event == DISMISS_EVENT_SWIPE) &&
						said == held && model.undoable != null) {
					model.untold = true;
					tell();
				}
			}
		});
	}

	@Nullable
	private String inFront() {
		ProjectFile file = open.get();
		ProjectPath running = file != null
				? file.getProject().running() : null;
		return running != null ? shader(file, running) : null;
	}

	/** What the shader kept went back to then, which can be undone. */
	void wentBack(@NonNull String then) {
		ProjectFile file = open.get();
		if (file != null && file.getProject().running() != null) {
			model.undoable = shader(file, file.getProject().running());
			model.wentTo = then;
			model.untold = true;
			tell();
		}
	}

	/** Another state of the shader runs: what was to be undone ends. */
	void wentElsewhere() {
		restarting = false;
		forget();
	}

	/** The plan of running of file was set. */
	void ran(@NonNull ProjectFile file, @NonNull ProjectPath running) {
		String shader = shader(file, running);
		if (!shader.equals(model.shader)) {
			model.shader = shader;
			restarting = false;
			if (!shader.equals(model.undoable)) {
				forget();
			}
		}
	}

	private void forget() {
		model.undoable = null;
		model.untold = false;
		if (said != null) {
			said.dismiss();
		}
	}

	private void tell() {
		if (destroyed || !model.untold) {
			return;
		}
		model.untold = false;
		show(model.wentTo != null
				? activity.getString(R.string.go_back_went, model.wentTo)
				: activity.getString(R.string.restarted), R.string.undo, () -> {
			model.undoable = null;
			view.undoRestart();
		});
	}

	private void show(@NonNull String text, @StringRes int action,
			@NonNull Runnable then) {
		Snackbar bar = Message.make(activity, text, Snackbar.LENGTH_LONG);
		said = bar;
		Message.hold(bar.setAction(action, v -> then.run()));
	}

	@NonNull
	private static String shader(@NonNull ProjectFile file,
			@NonNull ProjectPath running) {
		return file.getProject().id() + "/" + running;
	}
}
