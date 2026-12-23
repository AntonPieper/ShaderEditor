package de.markusfisch.android.shadereditor.git;

import android.view.View;
import android.widget.TextView;

import androidx.annotation.RequiresApi;

import com.google.android.material.progressindicator.LinearProgressIndicator;

import de.markusfisch.android.shadereditor.R;

/** The bar and the line of a clone that runs, in Git's own words. */
@RequiresApi(26)
final class CloneProgress {
	private final View view;
	private final LinearProgressIndicator bar;
	private final TextView line;

	CloneProgress(View view) {
		this.view = view;
		bar = view.findViewById(R.id.git_progress);
		line = view.findViewById(R.id.git_step);
	}

	View view() {
		return view;
	}

	void show(Repo.Step step, int done, int total, String host) {
		boolean counted = step != Repo.Step.CONNECTING && total > 0;
		// The indicator changes between the two kinds only while hidden.
		if (bar.isIndeterminate() == counted) {
			bar.setVisibility(View.INVISIBLE);
			bar.setIndeterminate(!counted);
			bar.setVisibility(View.VISIBLE);
		}
		if (counted) {
			bar.setMax(total);
			bar.setProgressCompat(done, false);
		}
		line.setText(!counted
				? view.getResources().getString(R.string.git_connecting, host)
				: view.getResources().getString(switch (step) {
					case RESOLVING -> R.string.git_resolving;
					case CHECKING_OUT -> R.string.git_checking_out;
					default -> R.string.git_receiving;
				}, done, total));
	}
}
