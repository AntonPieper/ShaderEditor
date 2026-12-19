package de.markusfisch.android.shadereditor.fragment;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;
import de.markusfisch.android.shadereditor.adapter.NavigationAdapter;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.InsertTexture;
import de.markusfisch.android.shadereditor.editor.ShaderInputs;
import de.markusfisch.android.shadereditor.graphics.OldPlaceholder;
import de.markusfisch.android.shadereditor.navigation.Face;
import de.markusfisch.android.shadereditor.navigation.Finding;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Notice;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Tap;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.Previews;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;

/**
 * The shaders beside and below the file edited, which it can read as a
 * texture, as the drawer shows files. The names come from the listing;
 * a file is read only while its row is on screen.
 */
public class UniformShaderPageFragment extends AddUniformPageFragment
		implements NavigationAdapter.Listener {
	// As Go to file: more names fill a small heap.
	private static final int MOST = 50_000;

	// What is read of a file: its picture, and whether it reads edited.
	private record Look(@Nullable byte[] png, boolean reads) {
	}

	private final Handler handler = new Handler(Looper.getMainLooper());
	private final List<ProjectPath> found = new ArrayList<>();
	private final List<Item> items = new ArrayList<>();
	private final Map<ProjectPath, Look> looks = new HashMap<>();
	// The files of the rows on screen.
	private final Map<RecyclerView.ViewHolder, ProjectPath> bound =
			new HashMap<>();
	// Those of the view there is.
	private ExecutorService walk;
	private ExecutorService reader;
	private NavigationAdapter adapter;
	private TextView message;
	private boolean reading;
	private String query = "";
	// Why nothing is listed, once that is known.
	@Nullable
	private String none;
	private Projects projects;
	private String key;
	private ProjectPath edited;
	private String text;
	private Set<ProjectPath> already;
	private ShaderInputs inputs;

	@Override
	public View onCreateView(
			@NonNull LayoutInflater inflater,
			ViewGroup container,
			Bundle state) {
		View view = inflater.inflate(R.layout.fragment_uniform_shader_page,
				container, false);
		message = view.findViewById(R.id.no_shaders);
		adapter = new NavigationAdapter(NavigationAdapter.bitmaps(), this) {
			@Override
			public void onBindViewHolder(
					@NonNull RecyclerView.ViewHolder holder, int position) {
				ProjectPath path = path(items.get(position));
				// What was read of it since it was listed.
				items.set(position, item(path));
				super.onBindViewHolder(holder, position);
				bound.put(holder, path);
				handler.post(() -> look());
			}

			@Override
			public void onViewRecycled(
					@NonNull RecyclerView.ViewHolder holder) {
				bound.remove(holder);
			}
		};
		RecyclerView list = view.findViewById(R.id.shaders);
		list.setLayoutManager(new LinearLayoutManager(getContext()));
		list.setItemAnimator(null);
		list.setAdapter(adapter);

		Intent intent = requireActivity().getIntent();
		key = intent.getStringExtra(AddUniformActivity.PROJECT);
		edited = ProjectPath.parse(intent.getStringExtra(
				AddUniformActivity.FILE)).value();
		projects = new Projects(requireContext());
		ExecutorService walk = Executors.newSingleThreadExecutor();
		this.walk = walk;
		reader = Executors.newSingleThreadExecutor();
		// The screen below has it open, and closes it.
		projects.look(key, opened -> {
			OpenProject project = opened.project();
			if (project != null && !walk.isShutdown()) {
				project.load(edited, ProjectStore.UNKNOWN, problem -> {
					if (!walk.isShutdown()) {
						list(project);
					}
				});
			} else if (!walk.isShutdown()) {
				say(getString(R.string.inputs_unread));
			}
		});
		return view;
	}

	@Override
	public void onDestroyView() {
		super.onDestroyView();
		walk.shutdownNow();
		reader.shutdownNow();
		found.clear();
		items.clear();
		looks.clear();
		bound.clear();
		reading = false;
		none = null;
	}

	@Override
	protected void onSearch(@Nullable String query) {
		this.query = query != null ? query : "";
		items.clear();
		show(found);
	}

	private void list(@NonNull OpenProject project) {
		Document document = project.document(edited);
		if (document == null) {
			say(getString(R.string.inputs_unread));
			return;
		}
		text = document.text().toString();
		String name = edited.getFileName();
		if (!InsertTexture.Target.of(project, edited, text).isShader()) {
			say(getString(R.string.inputs_not_shader, name));
			return;
		} else if (project.isSingleFile()) {
			say(getString(R.string.inputs_single_file, name));
			return;
		}
		already = InsertTexture.inputs(text, edited, false);
		inputs = ShaderInputs.of(project);
		ProjectPath folder = ShaderInputs.folder(edited);
		String in = folder != null
				? folder.getFileName()
				: project.name() != null
				? project.name()
				: UserFilesProvider.TITLE;
		ExecutorService walk = this.walk;
		walk.execute(() -> {
			int[] read = {0};
			boolean[] unread = {false};
			project.walk(folder, listed -> {
				List<ProjectPath> shaders = ShaderInputs.among(
						listed.items(), edited);
				post(walk, () -> {
					found.addAll(shaders);
					show(shaders);
				});
				unread[0] |= listed.problem() != null;
				read[0] += listed.items().size();
				return read[0] < MOST && !walk.isShutdown();
			});
			post(walk, () -> say(unread[0]
					? getString(R.string.inputs_unread)
					: getString(R.string.inputs_none, in)));
		});
	}

	// While the view that executor reads for is there.
	private void post(@NonNull ExecutorService executor,
			@NonNull Runnable task) {
		handler.post(() -> {
			if (!executor.isShutdown()) {
				task.run();
			}
		});
	}

	// Seen while nothing is listed.
	private void say(@NonNull String why) {
		none = why;
		show(List.of());
	}

	// Those of more whose path holds what is searched, below the others.
	private void show(@NonNull List<ProjectPath> more) {
		for (ProjectPath path : more) {
			Item item = item(path);
			if (Finding.at(item.row().name(), query) > -1) {
				items.add(item);
			}
		}
		if (none != null) {
			message.setText(found.isEmpty()
					? none
					: getString(R.string.nav_search_none, query));
		}
		message.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
		adapter.setItems(items, false, null);
	}

	// Named as the code will say it.
	@NonNull
	private Item item(@NonNull ProjectPath path) {
		Look look = looks.get(path);
		Row.Picture face = Face.of(Row.Kind.SHADER, path.getFileName(),
				look != null ? look.png() : null);
		boolean read = already.contains(path);
		int says = read
				? R.string.inputs_reads_already
				: look != null && look.reads()
				? R.string.inputs_last_frame
				: 0;
		return new Item(null, new Row(path.toString(), Row.Kind.SHADER,
				read ? face.dimmed() : face, InsertTexture.relative(
						edited.toString(), path.toString()),
				says != 0 ? getString(says, edited.getFileName()) : null, 0,
				null, Set.of(), Set.of()), false, Set.of(),
				read ? Tap.NOTHING : Tap.OPEN);
	}

	@NonNull
	private static ProjectPath path(@NonNull Item item) {
		return ProjectPath.parse(item.row().key()).value();
	}

	// Reads one file of a row on screen, then the next.
	private void look() {
		for (ProjectPath path : bound.values()) {
			if (reading) {
				return;
			} else if (looks.containsKey(path)) {
				continue;
			}
			reading = true;
			Context context = requireContext().getApplicationContext();
			ExecutorService reader = this.reader;
			reader.execute(() -> {
				Previews previews = projects.previews(key);
				Previews.Picture kept = previews != null
						? previews.get(path)
						: null;
				Look look = new Look(kept != null
						? OldPlaceholder.real(context, kept.png())
						: null, inputs.reads(path, edited));
				post(reader, () -> {
					reading = false;
					looks.put(path, look);
					for (var row : bound.entrySet()) {
						int at = row.getKey().getBindingAdapterPosition();
						if (at > -1 && row.getValue().equals(path)) {
							adapter.notifyItemChanged(at);
						}
					}
					look();
				});
			});
		}
	}

	// What its file reads may not be known yet.
	@Override
	public void onTap(@NonNull Item item) {
		ProjectPath path = path(item);
		ExecutorService reader = this.reader;
		reader.execute(() -> {
			boolean previous = inputs.reads(path, edited);
			post(reader, () -> {
				InsertTexture.Lines lines = InsertTexture.of(text,
						edited.toString(), path.toString(), previous);
				requireActivity().setResult(AddUniformActivity.RESULT_OK,
						new Intent().putExtra(AddUniformActivity.STATEMENT,
								lines.statement()).putExtra(
								AddUniformActivity.SAMPLER, lines.name()));
				requireActivity().finish();
			});
		});
	}

	@Override
	public void onLongPress(@NonNull Item item, @NonNull View view) {
	}

	@Override
	public void onNewShader() {
	}

	@Override
	public void onShowExamples() {
	}

	@Override
	public void onNotice(@NonNull Notice.Action action) {
	}
}
