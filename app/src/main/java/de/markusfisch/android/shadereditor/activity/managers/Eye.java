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
 */
final class Eye {
	@NonNull
	private String file = "";
	private boolean restores;
	// Shows as a page once it is shown.
	@Nullable
	private String page;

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

	/** File is shown, with the code hidden or not: return what it is now. */
	boolean show(@NonNull String file, boolean hidden) {
		boolean stays = file.equals(this.file) ||
				!renders(file) && !renders(this.file);
		boolean hides = (hidden || restores) && stays ||
				renders(file) && file.equals(page);
		if (file.equals(page)) {
			page = null;
		}
		this.file = file;
		restores = false;
		return hides;
	}
}
