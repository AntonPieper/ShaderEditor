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
final class StoreProblem extends IOException {
	private final Refusal refusal;

	StoreProblem(Refusal refusal, String reason) {
		super(reason);
		this.refusal = refusal;
	}

	static Change refused(Exception e, String reason) {
		return new Refused(e instanceof StoreProblem problem
				? problem.refusal
				: Refusal.FAILED, reason);
	}

	static String nfc(String name) {
		return Normalizer.normalize(name, Normalizer.Form.NFC);
	}

	static String[] segments(ProjectPath path) {
		return path.toString().split("/");
	}
}
