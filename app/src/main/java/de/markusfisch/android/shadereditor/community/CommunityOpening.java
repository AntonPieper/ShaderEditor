package de.markusfisch.android.shadereditor.community;

import androidx.core.util.Consumer;

import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.project.Projects;

/**
 * Opens the shader of Community that was tapped last: where the version
 * opened last is an older one that holds something of the person's own,
 * that one, else the entry's, fetched when it is not kept, then a project
 * of its own; without an answer the version that is on the phone. One for a screen, on the main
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

	/** The versions on the phone, as the projects' queue knows them. */
	public interface Phone {
		/** See {@link CommunityShaders#versions}. */
		void versions(Index.Shader shader,
				Consumer<CommunityShaders.Versions> done);

		/** See {@link CommunityShaders#reopen}. */
		void reopen(String session, Consumer<Projects.Shown> done);
	}

	public interface Kept {
		/** Exactly one of the two is null. */
		void done(Projects.Shown shown, Site.Failure failure);
	}

	public interface Done {
		/**
		 * Show and run the file shown names, as one that was tapped;
		 * shader is the entry the site has now, or null where it is an
		 * older version from the phone.
		 */
		void opened(Projects.Shown shown, Index.Shader shader);

		/** Nothing was opened. */
		void failed(Site.Failure failure);

		/** After opened: an older version ran, though there is an update. */
		default void updateWaits() {
		}

		/** After opened: it is an update of the one of session older. */
		default void updated(String older) {
		}
	}

	private final Keeper keeper;
	private final Phone phone;
	private final Executor main;
	private final Runnable changed;
	private Site.Request request;
	// The shader asked for last; none when it was answered or cancelled.
	private Turn turn;

	private record Turn(Index.Shader shader) {
	}

	/** @param changed told whenever {@link #loading} is another */
	public CommunityOpening(Keeper keeper, Phone phone, Executor main,
			Runnable changed) {
		this.keeper = keeper;
		this.phone = phone;
		this.main = main;
		this.changed = changed;
	}

	/** The shader on its way, or null when none is. */
	public Index.Shader loading() {
		return turn != null ? turn.shader() : null;
	}

	/** Open shader, an entry of site, in place of the one on its way. */
	public void open(Site site, Index.Shader shader, Done done) {
		Turn mine = start(shader);
		phone.versions(shader, versions -> {
			if (turn != mine) {
				return;
			} else if (versions.waits() && versions.changed()) {
				older(versions.older(), mine, () -> fetch(site, mine,
						versions, done), shown -> {
					done.opened(shown, null);
					done.updateWaits();
				});
			} else {
				fetch(site, mine, versions, done);
			}
		});
	}

	/** Open the version shader names, whatever else is on the phone. */
	public void openEntry(Site site, Index.Shader shader, Done done) {
		fetch(site, start(shader), null, done);
	}

	private Turn start(Index.Shader shader) {
		stop();
		Turn mine = new Turn(shader);
		turn = mine;
		changed.run();
		return mine;
	}

	private void older(String session, Turn mine, Runnable gone,
			Consumer<Projects.Shown> opened) {
		phone.reopen(session, shown -> {
			if (turn != mine) {
				return;
			} else if (shown == null) {
				gone.run();
				return;
			}
			end();
			opened.accept(shown);
		});
	}

	// versions: what the phone holds, null where that is not asked.
	private void fetch(Site site, Turn mine,
			CommunityShaders.Versions versions, Done done) {
		request = site.shader(mine.shader(), (fetched, failure) ->
				main.execute(() -> {
					if (turn != mine) {
						return;
					} else if (failure != null) {
						failed(mine, versions, failure, done);
						return;
					}
					keeper.keep(fetched, (shown, problem) -> {
						if (turn != mine) {
							return;
						}
						end();
						if (problem != null) {
							done.failed(problem);
							return;
						}
						done.opened(shown, fetched.shader());
						if (versions != null && versions.waits()) {
							done.updated(versions.older());
						}
					});
				}));
	}

	private void failed(Turn mine, CommunityShaders.Versions versions,
			Site.Failure failure, Done done) {
		Runnable told = () -> {
			end();
			done.failed(failure);
		};
		if (failure.why() == Site.Failure.Why.OFFLINE && versions != null &&
				versions.waits()) {
			older(versions.older(), mine, told,
					shown -> done.opened(shown, null));
		} else {
			told.run();
		}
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
