package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.R;

/**
 * Whether the shader is heard: a speaker, crossed out while it is silent.
 * Never lit, as that says where one is.
 */
public final class SoundSign extends BarSwitch {
	private boolean heard;
	private boolean wanted;
	private boolean givesWay;

	public SoundSign(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs, R.string.passes_sound, R.string.sound_turn_on,
				R.string.sound_turn_off);
		setSign(R.drawable.ic_volume_off);
		tell();
	}

	/** Take whether there is a sound to let out or to silence. */
	public void setWanted(boolean wanted) {
		this.wanted = wanted;
		setVisibility(wanted && !givesWay ? VISIBLE : GONE);
	}

	/** Take whether there is no room for it; returns whether that is new. */
	public boolean setGivesWay(boolean givesWay) {
		if (givesWay == this.givesWay) {
			return false;
		}
		this.givesWay = givesWay;
		setWanted(wanted);
		return wanted;
	}

	/** Take whether the shader is heard. */
	public void setChecked(boolean heard) {
		if (heard != this.heard) {
			this.heard = heard;
			setSign(heard ? R.drawable.ic_volume_up
					: R.drawable.ic_volume_off);
			tell();
		}
	}

	@Override
	public boolean isChecked() {
		return heard;
	}
}
