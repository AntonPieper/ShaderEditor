# Community shaders

What the owner decided about shared shaders, the gallery site and `pocket-shaders`. The app's side is in NAVIGATION 6.2.2 and FILES 5.1d.

## Requirements

- No hosting cost, open source, and intuitive. A repository of shaders makes sense on its own, not only to a machine. One huge unorganized list is not acceptable (2026-12-20).
- **GitHub without lock-in.** It is the first host of every part and the requirement of none, because the owner does not want to be tied to one ecosystem. So ids are the author's name in our list and a path, never a host; an author's repository may be at any git address; the scripts use no API of GitHub's; the app reads one static site and follows where it says an entry moved.
- **Reactions and comments** are wanted. They live in issues, one per shader, which other forges import with their comments and reactions, unlike Discussions. No view counter, as it needs a server or a tracker.

## Publishing

- Shaders live in **their authors' own repositories**. One pull request adds an author to the list; what they change later needs none.
- What an author changes goes online **by itself**: no nightly pull request and no routine approval, which would be work without value. A person acts only on a report: the label `hide` takes one shader off.
- Every place that shows a shader (issue, page, app) answers at a glance: what it looks like (picture), where the code is, who made it (with a link) and its tags (labels in the issues).
- The list and gallery were set up under `AntonPieper` without an announcement. When they work, the maintainer hears of them from a short note the owner posts on upstream issue #34.

## Examples and `pocket-shaders`

- Examples are community shaders: the official ones are bundled and work offline, in the same place as everybody's (NAVIGATION, Explore). Somebody without a network has the examples. The online shaders must not be hidden.
- 32 shaders come with the app; twelve live in the public repository `AntonPieper/pocket-shaders`, listed under the author `AntonPieper` (EXAMPLES).

## The web site

- The page runs **the app's own engine** (the Java core), so that no engine feature is written twice. What the browser does itself (sensors, camera, microphone, fingers, the player's size steps) stays TypeScript and feeds the app's classes.
- Sensor readings have to be accurate, stable and reliable in the app and on the page.
- A shader's page opens the shader in the app (NAVIGATION 6.2.2).
