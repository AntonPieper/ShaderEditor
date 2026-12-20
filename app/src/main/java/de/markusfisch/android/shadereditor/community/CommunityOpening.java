package de.markusfisch.android.shadereditor.community;

import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.project.Projects;

/**
 * Opens the shader of Community that was tapped last: fetched when it is
 * not kept, then a project of its own. One for a screen, on the main
 * thread, where it answers too; it reads nothing there. A shader asked
 * for while another is on its way takes its place. However one ends,
 * opened, failed or cancelled, whoever shows that it is on its way is
 * told.
 */
public final class CommunityOpening {
	/** Where a fetched shader becomes a project; Projects::community. */
	public interface Keeper {
		void keep(Site.Fetched fetched, Kept done);
	}

	public interface Kept {
		/** Exactly one of the two is null. */
		void done(Projects.Shown shown, Site.Failure failure);
	}

	public interface Done {
		/**
		 * Show and run the file shown names, as one that was tapped;
		 * shader is the entry the site has now.
		 */
		void opened(Projects.Shown shown, Index.Shader shader);

		/** Nothing was opened. */
		void failed(Site.Failure failure);
	}

	private final Keeper keeper;
	private final Executor main;
	private final Runnable changed;
	private Site.Request request;
	// The shader asked for last; none when it was answered or cancelled.
	private Turn turn;

	private record Turn(Index.Shader shader) {
	}

	/** @param changed told whenever {@link #loading} is another */
	public CommunityOpening(Keeper keeper, Executor main, Runnable changed) {
		this.keeper = keeper;
		this.main = main;
		this.changed = changed;
	}

	/** The shader on its way, or null when none is. */
	public Index.Shader loading() {
		return turn != null ? turn.shader() : null;
	}

	/** Open shader, an entry of site, in place of the one on its way. */
	public void open(Site site, Index.Shader shader, Done done) {
		stop();
		Turn mine = new Turn(shader);
		turn = mine;
		changed.run();
		request = site.shader(shader, (fetched, failure) ->
				main.execute(() -> {
					if (turn != mine) {
						return;
					} else if (failure != null) {
						end();
						done.failed(failure);
						return;
					}
					keeper.keep(fetched, (shown, problem) -> {
						if (turn != mine) {
							return;
						}
						end();
						if (problem != null) {
							done.failed(problem);
						} else {
							done.opened(shown, fetched.shader());
						}
					});
				}));
	}

	/** The one on its way is not wanted anymore: it opens nothing. */
	public void cancel() {
		if (turn != null) {
			stop();
			changed.run();
		}
	}

	private void end() {
		turn = null;
		changed.run();
	}

	private void stop() {
		turn = null;
		if (request != null) {
			request.cancel();
			request = null;
		}
	}
}
