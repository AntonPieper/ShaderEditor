package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import de.markusfisch.android.shadereditor.hardware.InputLog;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

/**
 * One uniform of the running shader that the host sets: while numbers
 * of the text are tuned, a build has each replaced by the name of one,
 * and each new value is set with the next frame instead of building
 * again. Only programs whose text uses the name declare it. One uniform
 * may be part of several builds of a session, with the same value.
 *
 * The value may be set on any thread. The GL thread writes it only when
 * the host asks (ShaderEngine.applyTuning()), so a frame without a
 * change costs nothing for it.
 */
public final class Tuning {
	/** A scalar: one number literal is tuned at a time. */
	public enum Type {
		FLOAT,
		INT,
		// A literal with a u suffix; only in GLSL ES 3.00.
		UINT,
		// A colour of a control: a vec3 of its own name (SPEC 3.3).
		VEC3;

		@NonNull
		String glsl() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	/** Told on the GL thread what became of a build with uniforms. */
	public interface Listener {
		/** The build draws now; values set from now on show. */
		void onLive();

		/**
		 * The build did not compile or link, for example because the
		 * text needs a constant where a number is. The build before
		 * keeps drawing; nothing was reported to the engine's listener.
		 */
		void onRefused(@NonNull List<ProjectDiagnostic> errors);
	}

	/**
	 * Macros the engine reads from the text itself: a number in one is
	 * not compiled, so it cannot become a uniform.
	 */
	public static final Set<String> HOST_MACROS = Set.of(
			PlanSource.FTIME_PERIOD);

	@NonNull
	final String name;
	@NonNull
	final Type type;
	// One number, or the three of a VEC3; another array once it is set.
	private volatile double[] value;
	@Nullable
	private volatile InputLog log;

	/**
	 * name is unused by the text; value is the number's own, so the first
	 * frame shows what the text shows. A double holds every int and uint
	 * exactly; one outside its range is written with the language's
	 * 32-bit wrap.
	 */
	public Tuning(@NonNull String name, @NonNull Type type,
			@NonNull double... value) {
		this.name = name;
		this.type = type;
		this.value = value;
	}

	@NonNull
	float[] colour() {
		var now = value;
		return new float[]{(float) now[0], (float) now[1], (float) now[2]};
	}

	@NonNull
	public String name() {
		return name;
	}

	@NonNull
	public Type type() {
		return type;
	}

	/** Any thread. The value the next applyTuning() writes. */
	public void set(@NonNull double... value) {
		this.value = value;
		var log = this.log;
		if (log != null) {
			log.add(name, this, log.now(), value);
		}
	}

	// What was applied last, and from here on each value as it is set.
	void writeDown(@NonNull InputLog log, @NonNull Tuning applied) {
		this.log = log;
		log.begin(name, this, applied.value);
	}

	// With the values of now, whatever is set later.
	@NonNull
	static List<Tuning> copies(@NonNull List<Tuning> tunings) {
		var copies = new ArrayList<Tuning>();
		for (var tuning : tunings) {
			copies.add(new Tuning(tuning.name, tuning.type, tuning.value));
		}
		return copies;
	}

	double value() {
		return value[0];
	}

	// The lines that declare it, highp where the fragment shader has it,
	// as the template does: the same in GLSL ES 1.00 and 3.00, where
	// GL_FRAGMENT_PRECISION_HIGH is always defined.
	@NonNull
	List<String> declaration() {
		String declared = type.glsl() + " " + name + ";";
		return List.of(
				"#ifdef GL_FRAGMENT_PRECISION_HIGH",
				"uniform highp " + declared,
				"#else",
				"uniform mediump " + declared,
				"#endif");
	}
}
