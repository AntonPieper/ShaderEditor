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

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;
import de.markusfisch.android.shadereditor.adapter.NavigationAdapter;
import de.markusfisch.android.shadereditor.editor.InsertTexture;
import de.markusfisch.android.shadereditor.editor.ShaderInputs;
import de.markusfisch.android.shadereditor.graphics.OldPlaceholder;
import de.markusfisch.android.shadereditor.navigation.Face;
import de.markusfisch.android.shadereditor.navigation.Finding;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Notice;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Tap;
import de.markusfisch.android.shadereditor.project.Previews;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.Message;

/**
 * The shaders of the folder, the nearest first, which the file edited
 * can read as a texture, as the drawer shows files. The names come
 * from the listing; a file is read only while its row is on screen.
 */
public class UniformShaderPageFragment extends AddUniformPageFragment
		implements NavigationAdapter.Listener {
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
	// Of the view there is.
	private FolderInputs folder;
	private NavigationAdapter adapter;
	private TextView message;
	private boolean reading;
	private String query = "";
	// Why nothing is listed, once that is known.
	@Nullable
	private String none;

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

		folder = new FolderInputs(requireContext(),
				requireActivity().getIntent());
		folder.open(ShaderInputs::among,
				new FolderInputs.Listener() {
					@Override
					public void onFound(@NonNull List<ProjectPath> files) {
						// Its own last frame first: the folder the shader
						// is in is the first that is read.
						List<ProjectPath> more = new ArrayList<>(files);
						if (more.remove(folder.edited())) {
							more.add(0, folder.edited());
						}
						found.addAll(more);
						show(more);
					}

					@Override
					public void onNone(@NonNull String why) {
						say(why);
					}
				});
		return view;
	}

	@Override
	public void onDestroyView() {
		super.onDestroyView();
		folder.close();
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
					: getString(R.string.search_none, query));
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
		boolean read = folder.already().contains(path);
		int says = read
				? R.string.inputs_reads_already
				: path.equals(folder.edited())
				? R.string.previous_frame
				: look != null && look.reads()
				? R.string.inputs_last_frame
				: 0;
		return new Item(null, new Row(path.toString(), Row.Kind.SHADER,
				read ? face.dimmed() : face, InsertTexture.relative(
						folder.edited().toString(), path.toString()),
				says != 0 ? getString(says, folder.edited().getFileName())
						: null, 0,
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
			ExecutorService reader = folder.reader();
			reader.execute(() -> {
				Previews previews = folder.previews();
				Previews.Picture kept = previews != null
						? previews.get(path)
						: null;
				Look look = new Look(kept != null
						? OldPlaceholder.real(context, kept.png())
						: null, Boolean.TRUE.equals(folder.inputs().reads(path,
						folder.edited())));
				folder.post(reader, () -> {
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
		ExecutorService reader = folder.reader();
		reader.execute(() -> {
			Boolean previous = folder.inputs().reads(path, folder.edited());
			folder.post(reader, () -> {
				if (previous == null) {
					Message.show(requireActivity(), getString(
							R.string.names_too_large_in, path));
					return;
				}
				InsertTexture.Lines lines = InsertTexture.of(folder.text(),
						folder.edited().toString(), path.toString(), previous);
				((AddUniformActivity) requireActivity()).answer(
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
