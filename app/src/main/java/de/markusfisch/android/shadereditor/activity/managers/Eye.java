package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.project.ShaderLanguage;

/**
 * Whether the toolbar's eye keeps showing the page of a Markdown file in
 * place of its text as files come and go. The page is that file's alone:
 * another file starts as text, but for the page a page leads to. The code
 * of a shader is hidden only while its controls are adjusted, which no
 * screen made again goes on with. A file is told by its folder and path,
 * a shader of the database by "".
 */
final class Eye {
	@NonNull
	private String file = "";
	private boolean restores;
	private boolean paged;
	// Shows as a page once it is shown.
	@Nullable
	private String page;

	/** Whether file has a page, and with it the eye. */
	static boolean renders(@NonNull String file) {
		return ShaderLanguage.of(file) == ShaderLanguage.MARKDOWN;
	}

	/** The screen before showed the page of file, if it has one. */
	void restore(@NonNull String file) {
		this.file = file;
		paged = renders(file);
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
		return show(file, renders(file), hidden);
	}

	/** As above, for a file that has a page though its name says none. */
	boolean show(@NonNull String file, boolean paged, boolean hidden) {
		boolean hides = paged
				? file.equals(page) ||
						(hidden || restores) && file.equals(this.file)
				: hidden && !this.paged;
		if (file.equals(page)) {
			page = null;
		}
		this.file = file;
		this.paged = paged;
		restores = false;
		return hides;
	}
}
