package de.markusfisch.android.shadereditor.activity.managers;

import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import de.markusfisch.android.shadereditor.R;

/**
 * The large button that turns the sound of a shader on, for somebody who does
 * not know that it has one. With the code shown it has a strip of its own
 * between that and its files, so that it hides neither. In Full screen it
 * stands over the picture and stays when the bar goes.
 */
final class SoundOffer {
	private final View strip;
	private final View over;
	private boolean offers;

	/** foot has what stands over the picture in Full screen. */
	SoundOffer(@NonNull AppCompatActivity activity,
			@NonNull ViewGroup layout, @NonNull View foot) {
		var strip = new FrameLayout(activity);
		strip.setId(R.id.sound_strip);
		activity.getLayoutInflater().inflate(R.layout.sound_offer, strip);
		strip.setVisibility(View.GONE);
		layout.addView(strip, layout.indexOfChild(
				layout.findViewById(R.id.file_row)),
				new LinearLayout.LayoutParams(
						ViewGroup.LayoutParams.MATCH_PARENT,
						ViewGroup.LayoutParams.WRAP_CONTENT));
		this.strip = strip;
		over = foot.findViewById(R.id.sound_over);
	}

	/** Take what lets the sound out, and what hides the button. */
	void setActions(@NonNull Runnable on, @NonNull Runnable hide) {
		for (View at : new View[]{strip, over}) {
			at.findViewById(R.id.sound_offer_on).setOnClickListener(
					v -> on.run());
			at.findViewById(R.id.sound_offer_hide).setOnClickListener(
					v -> hide.run());
		}
	}

	void setOffers(boolean offers) {
		this.offers = offers;
	}

	/** Take whether the code, or the picture alone, has room for it. */
	void place(boolean code, boolean alone) {
		show(strip, code && offers);
		show(over, alone && offers);
	}

	boolean hasStrip() {
		return strip.getVisibility() == View.VISIBLE;
	}

	private static void show(@NonNull View view, boolean shown) {
		int visibility = shown ? View.VISIBLE : View.GONE;
		if (view.getVisibility() != visibility) {
			view.setVisibility(visibility);
		}
	}
}
