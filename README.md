# zonks Mermaid for IntelliJ-based IDEs

zonks Mermaid previews Mermaid diagrams (Mermaid 13 syntax) offline in Markdown documents and standalone diagram files. It runs in RustRover and other IntelliJ-based IDEs with JCEF (2026.3+, build 263). The plugin bundles the Zonks WebAssembly engine and its fonts. Installing the plugin requires only the IDE.

Open a `.mmd` or `.mermaid` file and select the **Zonks** editor tab for source and preview side by side. The preview updates as you type. Use the wheel to zoom, drag to pan and double-click to fit. A render error keeps the last good diagram visible and underlines the source position when Zonks supplies one.

Open a Markdown file and select the **Zonks** editor tab at the bottom. The split view shows the source beside the full document, with each `mermaid` and `zonks` fence rendered inline as you type. Diagram errors appear at the affected fence. The IDE’s ordinary Markdown editor is available in the adjacent tab. Markdown support requires the IDE’s Markdown plugin.


## Appearance and rendering settings

In **Settings → Tools → Zonks**, **Follow IDE** switches diagrams between Zonks Light and Zonks Dark. You can also pin any built-in Zonks or Mermaid theme. A theme specified in a diagram’s front matter or init directive takes precedence. Open previews refresh when you apply settings or change IDE appearance.

The default look is Mermaid's `neo`; the settings offer every look the engine ships. Set a custom diagram background as `#RRGGBB` (blank uses the theme canvas), or set a layout width of 1–100,000 pixels for Gantt and C4 diagrams. The render timeout defaults to five seconds after startup and accepts a positive whole number of seconds.

**Lift Mermaid text and edge limits** is enabled by default. It accepts up to 1 MiB of UTF-8 source and sets Mermaid’s `maxTextSize` to 100,000,000 and `maxEdges` to 1,000,000. Turning it off restores the 256,000-byte input limit and Mermaid’s defaults of 50,000 UTF-16 units of diagram text and 5,000 edges. SVG output is limited to 32 MiB in both modes.

## Export a PNG

For standalone diagrams, use **Export PNG…** in the Zonks preview toolbar. In the Markdown source editor, right-click inside a `mermaid` or `zonks` fence and choose **Export Mermaid Diagram as PNG…**. The save dialog suggests the diagram filename or, for a Markdown fence, a name such as `notes-diagram-2.png`.

Export renders the current editor text, including unsaved edits, with the active settings and background. It captures the full diagram with embedded fonts and HTML labels, independent of pan and zoom. Images export at 2× their natural size, scaled down as needed to fit 8,192 pixels per side and 16 million pixels.

## Build and install

1. Check out [Zonks](https://github.com/LinkeTh/zonks) alongside this repository as `../zonks`. The build uses its current working tree, including local edits. To bundle another checkout, such as a worktree of a release commit, pass `-PzonksPath=/path/to/zonks`.
2. Install JDK 25 and the prerequisites for `cargo xtask wasm build` in the [Zonks WASM build instructions](https://github.com/LinkeTh/zonks/blob/main/crates/zonks-wasm/README.md). These include the Rust WASM target, the wasm-bindgen CLI matching the sibling Cargo.lock and Binaryen's wasm-opt.
3. Run `./gradlew buildPlugin`. Gradle targets RustRover 2026.3.1 by default. To use an installed copy, pass `-PplatformLocalPath=/path/to/RustRover`.
4. In **Settings → Plugins → Install Plugin from Disk**, choose archive and restart when prompted.

If upgrading from the old local plugin (`dev.zonks.intellij`), uninstall it, restart the IDE, and install **zonks Mermaid** by **derZonk** (`dev.zonks.preview`). Keep your IDE configuration directory. The plugin reads your existing appearance and render preferences from `zonks.xml`.

For development, run `./gradlew runIde` and open the files in `examples/`. Gradle rebuilds the WASM package when the engine sources change, so `./gradlew buildPlugin` alone bundles a newer engine. The plugin ZIP includes the generated module, JS bindings, Noto fonts, and notices.

## Rendering

Both previews share one off-screen JCEF browser. A private loopback origin serves static assets from the plugin JAR. Source reaches the Web Worker through the JCEF bridge, and the worker returns SVG with embedded fonts or a structured Zonks error. The Markdown preview loads project-relative images locally (up to 8 MiB each). Remote `https` images load from their server; `http` images appear as alt text. The preview of a diagram file loads the `https` images a diagram names (flowchart image nodes) from their server; diagrams in the Markdown preview and PNG exports leave them out. Rendering a diagram requires no external service. PNG export writes the image to the destination you choose.

PNG export uses a separate off-screen browser to draw the self-contained SVG to a canvas. A render timeout or worker crash discards the engine session so the next request gets a fresh worker.

Run `./gradlew test` for the settings and file-writing tests. Original plugin code uses the [MIT license](LICENSE). The [artwork notice](ARTWORK.md) covers the dragon and hero illustrations. Open `src/test/resources/png.html` in Chromium to check PNG dimensions, background, and HTML labels. To render every diagram type with the bundled engine through both preview pages and the PNG capture, run `python3 -m http.server --bind 127.0.0.1 8000` in the repository root after a build and open `http://127.0.0.1:8000/src/test/resources/engine.html`; it reports `PASS`.
