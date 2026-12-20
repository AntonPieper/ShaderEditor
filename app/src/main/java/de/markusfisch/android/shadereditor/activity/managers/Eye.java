package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.project.ShaderLanguage;

/**
 * Whether the code stays hidden by the toolbar's eye as files come and
 * go. Hidden code leaves its place to the picture, which every shader
 * shares, or to the page of a Markdown file, which is that file's alone:
 * another file starts as text, but for the page a page leads to. A file
 * is told by its folder and path, a shader of the database by "".
 * <p>
 * In a place that comes from elsewhere (the examples) a tap shows the
 * picture alone, and any other way to a file shows its text. What the
 * person had set the eye to before they went there is kept, and is the
 * eye at the next file of their own that a tap opens.
 */
final class Eye {
	@NonNull
	private String file = "";
	private boolean restores;
	// Shows as a page once it is shown.
	@Nullable
	private String page;
	// The eye is in a place from elsewhere, and the person's own state,
	// hidden or not, kept for their own files.
	private boolean away;
	private boolean ownHidden;

	/** Whether the eye shows file as a page rather than the picture. */
	static boolean renders(@NonNull String file) {
		return ShaderLanguage.of(file) == ShaderLanguage.MARKDOWN;
	}

	/** The screen before had the code of file hidden. */
	void restore(@NonNull String file) {
		this.file = file;
		restores = true;
	}

	/**
	 * File is about to be shown by a link of a page or by going back to
	 * one; null when what is about to be shown comes another way.
	 */
	void follow(@Nullable String file) {
		page = file;
	}

	/** Whether what was restored has not been shown yet. */
	boolean restores() {
		return restores;
	}

	/** What a screen made again keeps: the file, whether away, own state. */
	@NonNull
	String file() {
		return file;
	}

	boolean away() {
		return away;
	}

	boolean ownHidden() {
		return ownHidden;
	}

	void restoreState(@NonNull String file, boolean away, boolean ownHidden) {
		this.file = file;
		this.away = away;
		this.ownHidden = ownHidden;
	}

	/** File is shown, with the code hidden or not: return what it is now. */
	boolean show(@NonNull String file, boolean hidden) {
		return show(file, hidden, false, false);
	}

	/**
	 * File is shown, with the code hidden or not: return what it is now.
	 *
	 * @param elsewhere whether file is of a place that comes from
	 *                  elsewhere and has a picture to show
	 * @param tap       whether a tap opened it
	 */
	boolean show(@NonNull String file, boolean hidden, boolean elsewhere,
			boolean tap) {
		boolean same = file.equals(this.file);
		boolean stays = same || !renders(file) && !renders(this.file);
		boolean markdown = renders(file) && file.equals(page);
		boolean hides;
		if (elsewhere) {
			if (!away) {
				away = true;
				ownHidden = hidden;
			}
			hides = renders(file)
					? markdown
					: tap || (hidden || restores) && same;
		} else if (away && !renders(file) && tap) {
			away = false;
			hides = ownHidden;
		} else if (away && !tap) {
			// Shown by something else, as the copy that was saved: the
			// screen does not change.
			hides = hidden;
		} else {
			away = false;
			hides = (hidden || restores) && stays || markdown;
		}
		if (file.equals(page)) {
			page = null;
		}
		this.file = file;
		restores = false;
		return hides;
	}
}
