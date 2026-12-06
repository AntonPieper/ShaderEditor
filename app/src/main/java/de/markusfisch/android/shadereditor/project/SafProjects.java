package de.markusfisch.android.shadereditor.project;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.UriPermission;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.net.Uri;
import android.os.Process;
import android.provider.DocumentsContract;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

import de.markusfisch.android.shadereditor.project.ProjectSessions.Kind;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Locator;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;

/**
 * Opens a folder or a lone document the system picker granted, and
 * keeps those grants across restarts. A folder and a document stay
 * separate projects; a document never borrows a folder's grant. A
 * folder of ShaderEditor's own provider opens as its directory, not
 * through the provider. Open off the main thread.
 */
public final class SafProjects {
	private static final int READ = Intent.FLAG_GRANT_READ_URI_PERMISSION;
	private static final int WRITE = Intent.FLAG_GRANT_WRITE_URI_PERMISSION;

	// files is null when problem keeps it closed; file is the path of a
	// lone document, null for a folder.
	public record Opened(ProjectStore files, ProjectPath file,
			String problem) {
	}

	private SafProjects() {
	}

	// When the picker offered that. Returns whether it is kept.
	public static boolean keepGrant(ContentResolver resolver, Uri uri,
			int resultFlags) {
		int modes = persistableModes(resultFlags);
		if (modes == 0) {
			return false;
		}
		try {
			resolver.takePersistableUriPermission(uri, modes);
			return true;
		} catch (SecurityException e) {
			return false;
		}
	}

	// 0 when the picker offered none.
	static int persistableModes(int resultFlags) {
		return (resultFlags & Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0
				? resultFlags & (READ | WRITE)
				: 0;
	}

	// If there is one.
	public static void releaseGrant(ContentResolver resolver, Uri uri) {
		for (UriPermission permission :
				resolver.getPersistedUriPermissions()) {
			if (permission.getUri().equals(uri)) {
				try {
					resolver.releasePersistableUriPermission(uri,
							(permission.isReadPermission() ? READ : 0) |
									(permission.isWritePermission() ? WRITE : 0));
				} catch (SecurityException e) {
					// Already released.
				}
			}
		}
	}

	// A folder of ShaderEditor's own provider by its canonical path; null
	// when that folder does not exist.
	public static Locator locate(Context context, Uri tree) {
		if (!UserFilesProvider.AUTHORITY.equals(tree.getAuthority())) {
			return new Locator(Kind.TREE, tree.toString());
		}
		try {
			return new Locator(Kind.DIRECTORY, new ProviderDocuments(
					UserFilesProvider.getUserFilesDir(context)).file(
					DocumentsContract.getTreeDocumentId(tree))
					.getCanonicalPath());
		} catch (IOException e) {
			return null;
		}
	}

	// Telling whether it is still there.
	public static Opened open(Context context, Locator locator) {
		if (locator.kind() == Kind.TREE) {
			return openFolder(context, Uri.parse(locator.value()));
		} else if (locator.kind() == Kind.DOCUMENT) {
			return openDocument(context, Uri.parse(locator.value()));
		} else if (locator.kind() != Kind.DIRECTORY) {
			return closed("only folders and documents open here");
		}
		File dir = new File(locator.value());
		return dir.isDirectory()
				? new Opened(new DirectoryProjectFiles(dir), null, null)
				: closed("this folder is no longer available");
	}

	// The folder's name and where it is, to tell it apart in lists; null
	// when it cannot be reached.
	public static String[] describe(Context context, Locator locator) {
		if (locator.kind() == Kind.DOCUMENT) {
			Uri uri = Uri.parse(locator.value());
			Opened opened = openDocument(context, uri);
			return opened.file() != null
					? new String[]{opened.file().getFileName(),
							provider(context, uri)}
					: null;
		} else if (locator.kind() == Kind.DIRECTORY) {
			File dir;
			File root;
			try {
				dir = new File(locator.value()).getCanonicalFile();
				root = UserFilesProvider.getUserFilesDir(context)
						.getCanonicalFile();
			} catch (IOException e) {
				return null;
			}
			StringBuilder location = new StringBuilder(
					UserFilesProvider.TITLE);
			for (File parent = dir.getParentFile();
					parent != null && !parent.equals(root);
					parent = parent.getParentFile()) {
				location.insert(UserFilesProvider.TITLE.length(),
						" / " + parent.getName());
			}
			return dir.equals(root)
					? new String[]{UserFilesProvider.TITLE, ""}
					: new String[]{dir.getName(), location.toString()};
		}
		Uri tree = Uri.parse(locator.value());
		try {
			String name = ContentDocumentResolver.forTree(
					context.getContentResolver(), tree).document(
					DocumentsContract.getTreeDocumentId(tree)).name();
			return new String[]{name, provider(context, tree)};
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	// Where the system picker starts for folder of the project at
	// locator, its root when null; null when it cannot. Reads the disk.
	public static Uri start(Context context, Locator locator,
			ProjectPath folder) {
		if (locator != null && locator.kind() == Kind.TREE) {
			// Another provider's ids below the root are its own.
			return folderDocument(Uri.parse(locator.value()));
		} else if (locator == null || locator.kind() != Kind.DIRECTORY) {
			return null;
		}
		try {
			String id = ProviderDocuments.id(UserFilesProvider.getUserFilesDir(
					context), new File(locator.value()), folder);
			return id != null ? DocumentsContract.buildDocumentUri(
					UserFilesProvider.AUTHORITY, id) : null;
		} catch (IOException e) {
			return null;
		}
	}

	// The document of the root of tree.
	public static Uri folderDocument(Uri tree) {
		return DocumentsContract.buildDocumentUriUsingTree(tree,
				DocumentsContract.getTreeDocumentId(tree));
	}

	// The name of the provider of uri, its authority when it has none.
	private static String provider(Context context, Uri uri) {
		PackageManager manager = context.getPackageManager();
		ProviderInfo provider = manager.resolveContentProvider(
				uri.getAuthority(), 0);
		return provider != null
				? provider.loadLabel(manager).toString()
				: uri.getAuthority();
	}

	// Telling whether its grant is still valid.
	public static Opened openFolder(Context context, Uri tree) {
		String id = DocumentsContract.getTreeDocumentId(tree);
		if (UserFilesProvider.AUTHORITY.equals(tree.getAuthority())) {
			try {
				File dir = new ProviderDocuments(
						UserFilesProvider.getUserFilesDir(context)).file(id);
				return dir.isDirectory()
						? new Opened(new DirectoryProjectFiles(dir), null, null)
						: closed("it is not a folder");
			} catch (FileNotFoundException e) {
				return closed("this folder is no longer available");
			}
		} else if (!granted(context, tree, READ)) {
			return closed(SafProjectFiles.LOST_FOLDER);
		}
		SafProjectFiles files = new SafProjectFiles(
				ContentDocumentResolver.forTree(context.getContentResolver(),
						tree), id, granted(context, tree, WRITE));
		String problem = files.check();
		return problem == null ? new Opened(files, null, null) : closed(problem);
	}

	// As a one-file project, telling whether its grant is still valid.
	public static Opened openDocument(Context context, Uri uri) {
		if (!granted(context, uri, READ)) {
			return closed(DocumentProjectFiles.LOST_FILE);
		}
		DocumentResolver resolver = ContentDocumentResolver.forDocument(
				context.getContentResolver(), uri);
		try {
			String id = DocumentsContract.getDocumentId(uri);
			DocumentProjectFiles files = new DocumentProjectFiles(resolver, id,
					resolver.document(id).name(), granted(context, uri, WRITE));
			return new Opened(files, files.getPath(), null);
		} catch (IOException | RuntimeException e) {
			return closed(SafProjectFiles.reason(e,
					DocumentProjectFiles.LOST_FILE));
		}
	}

	private static boolean granted(Context context, Uri uri, int mode) {
		return context.checkUriPermission(uri, Process.myPid(),
				Process.myUid(), mode) == PackageManager.PERMISSION_GRANTED;
	}

	private static Opened closed(String problem) {
		return new Opened(null, null, problem);
	}
}
