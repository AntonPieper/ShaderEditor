package de.markusfisch.android.shadereditor.project;

import java.io.IOException;
import java.text.Normalizer;

import de.markusfisch.android.shadereditor.project.ProjectStore.Change;
import de.markusfisch.android.shadereditor.project.ProjectStore.Refusal;
import de.markusfisch.android.shadereditor.project.ProjectStore.Refused;

/**
 * What the stores of a tree say when they refuse a change: the refusal
 * and the reason for the user. Anything else thrown is a failure.
 */
public final class StoreProblem extends IOException {
	private final Refusal refusal;

	private final Said said;

	StoreProblem(Refusal refusal, Said said) {
		super(said.english());
		this.refusal = refusal;
		this.said = said;
	}

	StoreProblem(Refusal refusal, Said.Kind kind, String... values) {
		this(refusal, Said.of(kind, values));
	}

	Said said() {
		return said;
	}

	/** What e says: a store's own words, else its message. */
	public static Said said(IOException e) {
		if (e instanceof StoreProblem problem) {
			return problem.said;
		}
		Said system = Said.system(e);
		// One of the app's own sentences is worded, too.
		return system != null ? system
				: e.getMessage() != null ? Said.told(e.getMessage())
						: Said.reason(null);
	}

	static Change refused(Exception e, Said said) {
		return new Refused(e instanceof StoreProblem problem
				? problem.refusal
				: Refusal.FAILED, said);
	}

	static String nfc(String name) {
		return Normalizer.normalize(name, Normalizer.Form.NFC);
	}

	static String[] segments(ProjectPath path) {
		return path.toString().split("/");
	}
}
