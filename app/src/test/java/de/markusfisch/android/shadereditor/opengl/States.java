package de.markusfisch.android.shadereditor.opengl;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;

// Small states for tests of what keeps them, each told by its number.
public final class States {
	private States() {
	}

	// As main.frag, which ran, left it.
	public static ShaderState of(int number) {
		return new ShaderState(null, null, List.of(new ShaderState.Past(
				ProjectPath.of("main.frag"), new RenderPlan.Size(1, 1),
				List.of(Format.R8), 1, new byte[][]{{(byte) number}}, null,
				true)),
				Map.of(), new EngineInputs.Clock(0f, 1, 0, 0f, 1f, 0f, 0f, 0),
				0, null);
	}

	public static StateRefused tooLarge() {
		return StateRefused.tooLarge();
	}

	public static StateRefused overtaken() {
		return StateRefused.overtaken();
	}

	public static int number(ShaderState state) {
		return state.pasts().get(0).completed()[0][0];
	}

	public static int number(byte[] file) throws Exception {
		return number(ShaderStateFile.read(new ByteArrayInputStream(file)));
	}

	public static byte[] file(int number, String from) throws Exception {
		var out = new ByteArrayOutputStream();
		ShaderStateFile.write(of(number), from, out);
		return out.toByteArray();
	}
}
