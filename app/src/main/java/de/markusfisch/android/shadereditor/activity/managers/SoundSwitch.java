package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.snackbar.Snackbar;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.hardware.SoundPlayer.Loss;
import de.markusfisch.android.shadereditor.widget.BarSign;
import de.markusfisch.android.shadereditor.widget.ControlPanel;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.SoundSign;

/**
 * Whether the shader that runs is heard: the switch in the bar, for one with
 * a sound that this device can make, and beside the keys while it is heard.
 * One with controls has it first in their panel instead, so that the bar
 * gets one sign for what a shader offers.
 * Each shader starts silent, and so does one that was out of sight or
 * covered. That it has a sound is said until one was let out for the first
 * time. What else silences it is said, with the way back. Main thread, but
 * for {@link #onSilenced}.
 */
final class SoundSwitch implements ShaderViewManager.SoundListener {
	/** Whether nothing is over the shader, and nothing wrong with it. */
	interface Bare {
		boolean is();
	}

	/** What a turn keeps; the end of the process does not. */
	public static final class State extends AndroidViewModel {
		// What runs, equal for the edits and the other files of a shader.
		@Nullable
		private Object picture;
		private boolean has;
		private boolean on;
		// Opened, and not said yet that it has a sound.
		private boolean untold;
		// What took the sound and is not said yet, or 0.
		@StringRes
		private volatile int loss;
		// The newest screen's, to say it.
		private Runnable tell;
		// Also while nothing sounds, as paused, or no screen is there.
		private final BroadcastReceiver headphones = new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {
				loss = R.string.sound_off_headphones;
				tell.run();
			}
		};

		public State(@NonNull Application app) {
			super(app);
		}

		private void turn(boolean on) {
			if (on == this.on) {
				return;
			}
			this.on = on;
			if (on) {
				ContextCompat.registerReceiver(getApplication(), headphones,
						new IntentFilter(
								AudioManager.ACTION_AUDIO_BECOMING_NOISY),
						ContextCompat.RECEIVER_NOT_EXPORTED);
			} else {
				getApplication().unregisterReceiver(headphones);
			}
		}

		@Override
		protected void onCleared() {
			turn(false);
		}
	}

	private final AppCompatActivity activity;
	private final ShaderViewManager shaders;
	private final FullScreen fullScreen;
	private final AudioManager audio;
	private final SoundSign inBar;
	private final SoundSign inKeys;
	private final ControlPanel panel;
	private final BarSign adjust;
	private final View picture;
	private final Bare bare;
	private final State state;
	private final Handler main = new Handler(Looper.getMainLooper());
	@Nullable
	private Snackbar said;
	// That it has a sound, while that is said.
	@Nullable
	private Snackbar hint;
	private boolean turned;
	// Before the first plan of a screen nothing ran on it yet.
	private boolean ran;
	private boolean covered;
	// Whether what runs has controls, so that the switch is with them.
	private boolean controls;
	// The action of the picture, while it is alone, and what it says.
	private int action;
	@StringRes
	private int acts;

	SoundSwitch(@NonNull AppCompatActivity activity,
			@NonNull ShaderViewManager shaders,
			@NonNull FullScreen fullScreen, @NonNull Bare bare) {
		this.bare = bare;
		this.activity = activity;
		this.shaders = shaders;
		this.fullScreen = fullScreen;
		audio = activity.getSystemService(AudioManager.class);
		inBar = activity.findViewById(R.id.bar_sound);
		inKeys = activity.findViewById(R.id.tool_sound);
		panel = activity.findViewById(R.id.control_panel);
		adjust = activity.findViewById(R.id.bar_adjust);
		picture = activity.findViewById(R.id.preview);
		state = new ViewModelProvider(activity).get(State.class);
		state.tell = this::tellLoss;
		// Also before anything sounds.
		activity.setVolumeControlStream(AudioManager.STREAM_MUSIC);
		inBar.setOnClickListener(v -> turn(!state.on));
		inKeys.setOnClickListener(v -> turn(!state.on));
		panel.setOnSound((button, on) -> {
			if (on != state.on) {
				turn(on);
			}
		});
		shaders.setSoundListener(this);
		// The engine of a screen made again is a new one.
		shaders.setAudible(state.on && state.loss == 0);
		main.post(this::tellLoss);
		update();
	}

	// By a person.
	private void turn(boolean on) {
		if (on) {
			ShaderEditorApp.preferences.setSoundLetOut();
		}
		set(on);
	}

	private void set(boolean on) {
		state.loss = 0;
		state.turn(on);
		shaders.setAudible(on);
		if (said != null) {
			Message.dismiss(said);
			said = null;
		}
		update();
		if (on && audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) {
			audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
					AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI);
			said = say(R.string.sound_volume_zero);
			said.show();
		}
	}

	@NonNull
	private Snackbar say(@StringRes int text) {
		return Message.make(activity, activity.getText(text),
				Snackbar.LENGTH_LONG);
	}

	@Override
	public void onPlan(@Nullable Object picture) {
		ran |= picture != null;
		if (ran && picture != state.picture) {
			state.picture = picture;
			state.has = false;
			state.untold = picture != null;
			set(false);
		}
	}

	@Override
	public void onSound(boolean has) {
		state.has = has;
		if (!has) {
			set(false);
		} else {
			update();
		}
	}

	// Kept, not posted alone: a turn may come before it is said.
	@Override
	public void onSilenced(@NonNull Loss why) {
		state.loss = why == Loss.APP
				? R.string.sound_off_app
				: R.string.sound_off_failed;
		main.post(this::tellLoss);
	}

	private void tellLoss() {
		int why = state.loss;
		if (why == 0 || turned) {
			return;
		}
		boolean was = state.on;
		set(false);
		if (!was) {
			return;
		}
		said = say(why);
		Message.hold(said.setAction(R.string.turn_on, v -> turn(true)));
	}

	// Once for each opening of a shader, as long as nobody let a sound out:
	// a speaker alone tells a newcomer too little.
	private void tellSound(boolean there) {
		boolean fits = there && !state.on && bare.is();
		if (hint != null && !fits) {
			Message.dismiss(hint);
			hint = null;
		}
		if (!fits || !state.untold || state.loss != 0 ||
				Message.isHeld() || !activity.hasWindowFocus()) {
			return;
		}
		state.untold = false;
		if (!ShaderEditorApp.preferences.wasSoundLetOut()) {
			hint = say(R.string.sound_there);
			Message.hold(hint.setAction(R.string.turn_on, v -> turn(true)));
		}
	}

	/** The screen goes out of sight, or is made again where it turns. */
	void leave(boolean turns) {
		turned = turns;
		state.untold = false;
		if (hint != null) {
			Message.dismiss(hint);
			hint = null;
		}
		if (!turns && state.on) {
			set(false);
		}
	}

	/** The shader is hidden, and rests, or is seen again: then silent. */
	void setCovered(boolean covered) {
		this.covered = covered;
		if (covered) {
			set(false);
		} else {
			update();
		}
	}

	/** Take whether what runs has controls. */
	void setControls(boolean controls) {
		this.controls = controls;
		update();
	}

	/** Show what holds now, as when a picture or Full screen came or went. */
	void update() {
		boolean there = state.has && !covered && shaders.showsPicture();
		inBar.setWanted(there && !controls);
		inKeys.setWanted(there && state.on);
		inBar.setChecked(state.on);
		inKeys.setChecked(state.on);
		panel.showSound(there, state.on);
		adjust.setSound(there, state.on);
		describe(!there || !fullScreen.isActive() ? 0
				: state.on ? R.string.sound_turn_off
				: R.string.sound_turn_on);
		tellSound(there);
	}

	// A screen reader reaches the bar only once it is called.
	private void describe(@StringRes int acts) {
		if (acts == this.acts) {
			return;
		}
		if (this.acts != 0) {
			ViewCompat.removeAccessibilityAction(picture, action);
		}
		this.acts = acts;
		if (acts != 0) {
			action = ViewCompat.addAccessibilityAction(picture,
					activity.getText(acts), (v, args) -> {
						turn(!state.on);
						return true;
					});
		}
	}
}
