package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

import de.markusfisch.android.shadereditor.project.Preparation;

// A prepared project, whose captured bytes are all its images are decoded
// from. textureFix is what its warnings name for a sampler that reads no
// image; tunings replace numbers of the text; heard, if set, hears
// whether a build with them draws instead of the engine's listener.
// unsetGlobal words the warning for a global without a value; null for no
// such warnings.
record PlanShader(
		@NonNull Preparation preparation,
		float quality,
		@NonNull String textureFix,
		@NonNull List<Tuning> tunings,
		@Nullable Tuning.Listener heard,
		@Nullable UniformWarnings.Sentence unsetGlobal) {
	// The build owns which uniforms it has; their values are shared.
	PlanShader {
		tunings = List.copyOf(tunings);
	}

	PlanShader(@NonNull Preparation preparation, float quality,
			@NonNull String textureFix) {
		this(preparation, quality, textureFix, List.of(), null);
	}

	PlanShader(@NonNull Preparation preparation, float quality,
			@NonNull String textureFix, @NonNull List<Tuning> tunings,
			@Nullable Tuning.Listener heard) {
		this(preparation, quality, textureFix, tunings, heard, null);
	}

	@NonNull
	PlanShader warningOfUnset(@NonNull UniformWarnings.Sentence sentence) {
		return new PlanShader(preparation, quality, textureFix, tunings,
				heard, sentence);
	}

	// What its uniforms hold now stays; nobody hears of its builds.
	@NonNull
	PlanShader unheard() {
		return new PlanShader(preparation, quality, textureFix, tunings,
				null, unsetGlobal);
	}

	// How next goes on from this: paused, the same files are not drawn
	// again, unless values of controls may have moved.
	@NonNull
	Playback.Swap goOnTo(@NonNull PlanShader next) {
		return tunings.isEmpty() && next.tunings.isEmpty() &&
				Preparation.sameFiles(preparation.files(),
						next.preparation.files())
				? Playback.Swap.NONE : Playback.Swap.CONTINUED;
	}

	@NonNull
	PlanShader withQuality(float quality) {
		return new PlanShader(preparation, quality, textureFix, tunings,
				heard, unsetGlobal);
	}
}
