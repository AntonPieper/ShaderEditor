package de.markusfisch.android.shadereditor.community;

import java.util.function.Consumer;

import de.markusfisch.android.shadereditor.project.Projects;

/**
 * A shader that a link names, from the link to the shader running: the
 * list is waited for ({@link Arrival}), the shader fetched if it is not
 * on the phone, and then it is opened, or it is said that it cannot be.
 * It outlives a screen: until one of those ends, a screen made again
 * (the phone was turned) goes on with it, and a level left in the drawer
 * does not let it go. Only another link or a tap on another shader does.
 *
 * Call it on the main thread.
 */
public final class Link {
	/** What lives as long as the process of the screens: the id, or null. */
	public static final class Held {
		private String id;

		public Held() {
		}
	}

	/** Fetches and opens a shader of the site, as a tap in Explore does. */
	public interface Fetch {
		/** Exactly one of opened and failed is called; why is told by it. */
		void open(String id, Consumer<Projects.Shown> opened, Runnable failed);
	}

	public interface Out {
		void opened(Projects.Shown shown);

		/**
		 * Nothing was opened.
		 *
		 * @param failure why the site could not be asked, or null
		 * @param told    whether why was told already, as for a fetch
		 */
		void failed(String id, Site.Failure failure, boolean told);
	}

	private final Held held;
	private final Fetch fetch;
	private final Out out;
	private final Arrival arrival;
	private boolean fetching;

	public Link(Catalog catalog, Held held, Fetch fetch, Out out) {
		this.held = held;
		this.fetch = fetch;
		this.out = out;
		arrival = new Arrival(catalog, new Arrival.Then() {
			@Override
			public void open(String id) {
				fetching = true;
				Link.this.fetch.open(id, shown -> {
					end();
					Link.this.out.opened(shown);
				}, () -> {
					end();
					Link.this.out.failed(id, null, true);
				});
			}

			@Override
			public void missing(String id, Site.Failure failure) {
				end();
				Link.this.out.failed(id, failure, false);
			}
		});
	}

	/** A link comes in, in place of the one before it. */
	public void start(String id) {
		held.id = id;
		fetching = false;
		arrival.start(id);
	}

	/** A screen made again goes on with what the one before waited for. */
	public void resume() {
		if (held.id != null && !fetching && arrival.waiting() == null) {
			arrival.start(held.id);
		}
	}

	/** The catalog is different. */
	public void changed() {
		arrival.changed();
	}

	/** Whether a shader is named that is neither opened nor given up. */
	public boolean isPending() {
		return held.id != null;
	}

	/** The id of the shader still waited for until its list is read. */
	public String waiting() {
		return arrival.waiting();
	}

	/**
	 * Whether what is on its way may be stopped because a level was left
	 * or another file came into the editor: not the shader of a link.
	 */
	public boolean mayStop() {
		return held.id == null;
	}

	/** Another shader was asked for: the link is forgotten. */
	public void replace() {
		held.id = null;
		fetching = false;
		arrival.cancel();
	}

	/** The screen is gone; the next one goes on. */
	public void leave() {
		fetching = false;
		arrival.cancel();
	}

	private void end() {
		fetching = false;
		held.id = null;
	}
}
