package de.markusfisch.android.shadereditor.community;

import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.project.Projects;

/**
 * Opens the shader of Community that was tapped last: fetched when it is
 * not kept, then a project of its own. One for a screen, on the main
 * thread, where it answers too; it reads nothing there. A shader asked
 * for while another is on its way takes its place.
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
	private Site.Request request;
	// Of the shader asked for last; none when it was answered or cancelled.
	private Object turn;

	public CommunityOpening(Keeper keeper, Executor main) {
		this.keeper = keeper;
		this.main = main;
	}

	/** Open shader, an entry of site, in place of the one on its way. */
	public void open(Site site, Index.Shader shader, Done done) {
		cancel();
		Object mine = new Object();
		turn = mine;
		request = site.shader(shader, (fetched, failure) ->
				main.execute(() -> {
					if (turn != mine) {
						return;
					} else if (failure != null) {
						turn = null;
						done.failed(failure);
						return;
					}
					keeper.keep(fetched, (shown, problem) -> {
						if (turn != mine) {
							return;
						}
						turn = null;
						if (problem != null) {
							done.failed(problem);
						} else {
							done.opened(shown, fetched.shader());
						}
					});
				}));
	}

	/** Nobody is told of the one on its way; call it as the screen goes. */
	public void cancel() {
		turn = null;
		if (request != null) {
			request.cancel();
			request = null;
		}
	}
}
