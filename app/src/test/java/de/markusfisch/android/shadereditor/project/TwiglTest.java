package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import de.markusfisch.android.shadereditor.tree.ShaderTree;

/** twigl's short form, found and converted. All texts are our own. */
public class TwiglTest {
	private static final Map<String, String> FORMS = new LinkedHashMap<>();

	static {
		FORMS.put("geekest", "vec2 p=(FC.xy*2.-r)/r.y;" +
				"gl_FragColor+=vec4(hsv(t*.1,.6,.1/length(p-m)),1);");
		FORMS.put("geekest-300", "vec2 p=(FC.xy*2.-r)/r.y;\n" +
				"for(float i=0.;i++<9.;o+=vec4(hsv(i/9.+t,.5,.01/abs(" +
				"length(p*rotate2D(i+f*.01))-i*.1)),1));// rings");
		FORMS.put("geekest-main", "float d(vec3 q){return length(q)-PI/PI2;}\n" +
				"void main(){vec2 p=(FC.xy*2.-r)/r.y;" +
				"o=vec4(d(vec3(p,sin(t))));}");
		FORMS.put("geekest-two", "vec2 p=FC.xy/r;o1=texture(b1,p)*.9+" +
				"vec4(step(length(p-m),.1));o0=o1+texture(b0,p)*.1;");
		FORMS.put("geekest-noise", "vec3 p=vec3(FC.xy/r,t);" +
				"o+=snoise2D(p.xy)+snoise3D(p*rotate3D(t,vec3(1)))+" +
				"snoise4D(vec4(p,1))+fsnoise(p.xy)+fsnoiseDigits(p.yx);");
		FORMS.put("geekest-noise-100", "vec3 p=vec3(FC.xy/r,t);" +
				"gl_FragColor=vec4(snoise2D(p.xy),snoise3D(p)," +
				"snoise4D(vec4(p,1)),1);");
		FORMS.put("geekest-macro", "#define F(x) fract(x*9.+t)\n" +
				"vec2 u=FC.xy/r;o=vec4(F(u.x),F(u.y),s,1);\n");
		FORMS.put("geeker", "void main(){vec2 p=gl_FragCoord.xy/r;" +
				"gl_FragColor=texture2D(b,p)*.9+vec4(.1*sin(t+p.x*9.));}");
		FORMS.put("geeker-300", "void main(void) {\n\tfloat r_=r.x/r.y;\r\n" +
				"\to=mix(texture(b,gl_FragCoord.xy/r),vec4(m,f,r_),.1);\n}\n");
		FORMS.put("geeker-two", "void main(){o0=vec4(r.x);o1=vec4(t);}");
	}

	@Test
	public void eachFormIsConvertedAroundTheAuthorsCode() {
		for (Map.Entry<String, String> form : FORMS.entrySet()) {
			String src = form.getValue();
			Twigl twigl = Twigl.of(src);
			assertNotNull(form.getKey(), twigl);
			assertTrue(twigl.text().startsWith(src, twigl.code()));
			assertEquals(form.getKey().equals("geekest-macro"), twigl.sound());
			assertTrue(ShaderTree.read(twigl.text()).definesMain());
			Preparation ready = prepare(twigl.text());
			assertEquals(form.getKey(), List.of(), ready.diagnostics());
			assertNotNull(ready.plan());
			assertNull("twice", Twigl.of(twigl.text()));
		}
	}

	@Test
	public void onlyWhatItUsesStandsAboveIt() {
		assertEquals("""
				#version 300 es
				precision highp float;
				precision highp int;

				// twigl's names, filled from the app's in main().
				uniform vec2 resolution;
				vec2 r;
				uniform float time;
				float t;
				out vec4 o;

				#define FC gl_FragCoord

				void main() {
					r = resolution;
					t = time;
					o = vec4(0.0);

				o+=sin(t+FC.x/r.x);
				}
				""", Twigl.of("o+=sin(t+FC.x/r.x);").text());
		assertEquals("""
				precision highp float;
				precision highp int;

				// twigl's names, filled from the app's in main().
				uniform float time;
				float t;

				void twiglMain();

				void main() {
					t = time;
					gl_FragColor = vec4(0.0);
					twiglMain();
				}

				#define main twiglMain

				void main(){gl_FragColor+=sin(t);}""",
				Twigl.of("void main(){gl_FragColor+=sin(t);}").text());
	}

	@Test
	public void aNameOfTheAuthorsOwnIsNotTwigls() {
		String text = Twigl.of(
				"vec2 m=FC.xy/r;float t=m.x,PI=3.;o+=t*PI;").text();
		assertTrue(!text.contains("mouse") && !text.contains("time") &&
				!text.contains("const float PI"));
	}

	@Test
	public void theRowStandsWhereTheFirstNameDoes() {
		String src = "// rings\nfloat k=2.;\no+=k*t;";
		Preparation ready = prepare(src);
		assertEquals(List.of(new ProjectDiagnostic(
				ProjectDiagnostic.Severity.ERROR,
				Said.of(Said.Kind.TWIGL_FORM), ProjectPath.of("main.frag"),
				3)), ready.diagnostics());
		assertEquals(Said.Kind.TWIGL_SOUND, prepare("o+=s;")
				.diagnostics().get(0).said().kind());
		assertEquals(Said.Kind.TWIGL_FORM, prepare(FORMS.get("geeker"))
				.diagnostics().get(0).said().kind());
	}

	@Test
	public void whatMayBeSomethingElseIsNotTwigls() {
		for (String src : new String[]{"", "o", "o+=", "o+=t", "o+=k*t;",
				"float k;\n", "float f(vec2 p){return p.x;}\n",
				"float f(vec2 r){return r.x;}\no+=t;",
				"vec2 uv=FC.xy/r;", "void main(){", "void main(){}",
				"void main(){gl_FragColor=vec4(r,g,b,1);}",
				"void main(){gl_FragColor=vec4(1);}",
				"void main(){vec2 p=gl_FragCoord.xy/r;gl_FragColor=vec4(p,t,1);",
				"uniform float time;\nvoid main(){gl_FragColor=vec4(r,t,1);}",
				"precision highp float;\nvoid main(){gl_FragColor=vec4(t);}",
				"#include \"a.glsl\"\no+=t;", "a note: o is for t.",
				"o+=vec4(hsb(t,1.,1.),1);", "gl_FragColor=vec4(1,0,0,1);",
				"o0+=t;o+=t;", "gl_FragColor+=t;o+=t;",
				"float time;void main(){o+=t;}"}) {
			assertNull(src, Twigl.of(src));
		}
	}

	// As it is while somebody types or cuts it: an answer, never a fault.
	@Test
	public void anyBeginningOfAFormIsReadOrLeft() {
		for (String src : FORMS.values()) {
			for (int end = 0; end < src.length(); ++end) {
				String cut = src.substring(0, end);
				Twigl twigl = Twigl.of(cut);
				assertTrue(twigl == null ||
						twigl.text().startsWith(cut, twigl.code()));
			}
		}
	}

	// What the app ships, whole and as it is while somebody types it.
	@Test
	public void nothingOfOursIsTwigls() throws IOException {
		List<String> found = new ArrayList<>();
		int count = 0;
		for (String folder : new String[]{"src/main/res/raw",
				"src/debug/assets", "src/test/resources/shadertoy"}) {
			try (Stream<Path> files = Files.walk(new File(folder).toPath())) {
				for (Path file : files.filter(f -> f.toString()
						.matches(".*\\.(glsl|frag|vert|json|md)")).toList()) {
					String src = Files.readString(file);
					++count;
					for (int i = 1; i <= 11; ++i) {
						if (Twigl.of(src.substring(0,
								(int) (src.length() * (long) i / 11))) != null) {
							found.add(file + " cut at " + i);
						}
					}
				}
			}
		}
		assertEquals(List.of(), found);
		assertTrue("" + count, count > 300);
	}

	private static Preparation prepare(String text) {
		return Preparation.prepare(new MemoryProjectFiles()
						.put("main.frag", text), ProjectPath.of("main.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL);
	}
}
