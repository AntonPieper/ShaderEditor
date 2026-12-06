# Markdown check

Each construct of the README sheet once. *Emphasis*, **strong**,
***both***, a `code span`, and a snake_case_name that stays as it is.

## Links

- A file of the examples: [Shapes](../examples/Shapes.frag)
- A name with a blank: [Back camera](../examples/Back%20camera.frag)
- A folder: [Bloom](../examples/Bloom/)
- A web link: [the GLSL ES reference](https://registry.khronos.org/OpenGL/specs/es/3.0/GLSL_ES_Specification_3.00.pdf)
  - nested once, with `code`
    - deeper, shown as once

1. First
2. Second
7. Third, numbered on from the first

### A heading of level three

#### Level four, shown as three

```glsl
precision mediump float;
uniform vec2 resolution;
void main() {
	vec2 uv = gl_FragCoord.xy / resolution.xy;
	gl_FragColor = vec4(uv, 0.5 + 0.5 * sin(uv.x * 20.0), 1.0);
}
```

> A quote over two lines,
> with *emphasis* in it.

---

## Pictures

A picture of the folder:

![Sky strip](../examples/textures/sky.png)

![Noise](../examples/textures/noise.png)

A picture on the web, never loaded:

![Diagram of the passes](https://example.org/img/flow.png)

A file that is not there:

![Missing](textures/missing.png)

## Shown as text

| Input | Example |
| --- | --- |
| Tilt | Tilt.frag |

<p align="center">HTML stays text</p>

~~Struck~~ and [an anchor](#links) stay text.
