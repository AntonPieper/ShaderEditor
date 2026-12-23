package de.markusfisch.android.shadereditor.community;

/**
 * A shader that a link names, waiting for the list to say whether the
 * site has it. The list is read and, if it does not hold the shader, the
 * site is asked for it anew once, even if what stands is of today: the
 * page the link was on may be newer. Then the shader is opened as a tap
 * in Explore opens it, or it is said why not.
 *
 * Call it on the main thread, where the catalog answers too. Its owner
 * has {@link #changed} called whenever the catalog does.
 */
public final class Arrival {
	public interface Then {
		/** The site has the shader: open it. */
		void open(String id);

		/**
		 * It cannot be had.
		 *
		 * @param failure why the site could not be asked, or null if it
		 *                answered and does not have the shader
		 */
		void missing(String id, Site.Failure failure);
	}

	private final Catalog catalog;
	private final Then then;
	private String id;
	private boolean asked;

	public Arrival(Catalog catalog, Then then) {
		this.catalog = catalog;
		this.then = then;
	}

	/** Waits for id instead of the shader it waited for. */
	public void start(String id) {
		this.id = id;
		asked = false;
		// The page the link was on may be newer than what was answered.
		catalog.reopen();
		catalog.look(true);
		step();
	}

	/** Forgets the shader it waited for. */
	public void cancel() {
		id = null;
	}

	/** The id it waits for, or null. */
	public String waiting() {
		return id;
	}

	/** The catalog is different. */
	public void changed() {
		step();
	}

	private void step() {
		if (id == null || catalog.isReading()) {
			return;
		} else if (catalog.isAsking()) {
			// An answer that comes now is the newest there is.
			asked = true;
			return;
		}
		String wanted = id;
		if (catalog.find(wanted) == null && !asked) {
			asked = true;
			catalog.askNow();
			if (catalog.isAsking()) {
				return;
			}
		}
		id = null;
		if (catalog.find(wanted) != null) {
			then.open(wanted);
		} else {
			then.missing(wanted, catalog.failure());
		}
	}
}
