# Changelog

All notable changes to zonks Mermaid are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the project uses
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## 0.4.0 - 2026-12-23

### Added

- Mermaid 13 diagrams: `json` and `yaml` draw data as boxes of key/value rows, `c4-beta` is Mermaid 13's own C4
  language, and `mermaid id["Title"] { … }` embeds a whole diagram in a flowchart or state diagram.
- Diagram headers work without `-beta`: `usecase`, `swimlane`, `treeView`, `architecture`, `radar`, `venn`, `wardley`,
  `cynefin` and `railroad`. The `-beta` forms keep working.
- Math and Font Awesome icons draw in the labels of many more diagram types, and mindmaps draw their `::icon(…)`.
- A diagram can name the themes `classic` and `classic-dark`, Mermaid 13's names for `default` and `dark`.

### Changed

- Built on the [Zonks](https://github.com/LinkeTh/zonks) 0.4.0 engine, which follows Mermaid 13 instead of 12.4.
- Labels follow Mermaid 13: a plain label shows `*x*`, `__x__` and tags other than `<b>`, `<i>`, `<u>`, `<s>`, `<sub>`,
  `<sup>`, `<br>` and links as written; write a Markdown string (`` "`…`" ``) for Markdown. `themeCSS` and `<img>`
  labels are no longer drawn.
- ZenUML reads much more syntax (groups, stereotypes, emoji shortcodes, comments), and many inputs that failed now
  render with a fallback.
- With the lifted limits turned off, Mermaid's edge limit is now 5,000 instead of 500.
- The preview of a diagram file shows the `https` images a diagram names (flowchart image nodes), loaded from their
  server; `http` images, diagrams in the Markdown preview and PNG exports show only the node's label.

## 0.3.1 - 2026-12-20

### Changed

- Built on the [Zonks](https://github.com/LinkeTh/zonks) 0.3.1 engine: the new terminal-style Phosphor theme, Arabic
  text draws joined, characters with combining marks or variation selectors no longer fail the render, and more
  math renders (`\colorbox`, `\raisebox`, `\phantom`, `\llap`/`\rlap`, `\begin{CD}`, labels of `\xrightarrow` and the
  other extensible arrows).

## 0.3.0 - 2026-12-17

### Changed

- Built on the [Zonks](https://github.com/LinkeTh/zonks) 0.3.0 engine: subgraphs are only as large as their nodes
  need and edges run straight through nested subgraphs, diagrams embed only the characters they draw of each font
  (a few KiB instead of whole fonts per preview), Hebrew and Coptic text draws, and
  `containerColors: true` in a diagram's configuration colours subgraphs and other containers with the zonks themes.

## 0.2.6 - 2026-12-14

### Changed

- Built on the [Zonks](https://github.com/LinkeTh/zonks) 0.2.6 engine: wrapped labels break and centre as in the
  browser, Gantt date formats follow Mermaid exactly, C4, ER, use-case and block syntax that used to fail now renders,
  deeply nested block diagrams render in milliseconds, and class and kanban diagrams no longer carry an `undefined`
  class.

## 0.2.5 - 2026-12-13

### Changed

- Built on the [Zonks](https://github.com/LinkeTh/zonks) 0.2.5 engine: diagrams render faster (sequence, C4, gantt
  and other families about twice as fast, large flowcharts about a quarter faster), more ZenUML syntax, CSS Color 4/5
  colours, and characters no font covers draw instead of failing.

## 0.2.4 - 2026-12-12

### Changed

- Built on the [Zonks](https://github.com/LinkeTh/zonks) 0.2.4 engine.

## 0.2.3 - 2026-12-10

### Changed

- Built on the [Zonks](https://github.com/LinkeTh/zonks) 0.2.3 engine.

## 0.2.2 - 2026-12-09

### Changed

- Built on the [Zonks](https://github.com/LinkeTh/zonks) 0.2.2 engine.

## 0.2.1 - 2026-12-08

### Added

- The Markdown preview follows the editor: scrolling the source scrolls the preview to the same place.
- Fenced code is highlighted like the editor, with the IDE's language support and colour scheme.
- Footnotes (`[^1]`) render as numbered links to notes after the document, with back links.
- A link to a section of another file (`other.md#section`) opens that file at the heading.

### Changed

- The Markdown preview shows remote images with an `https` address instead of their alt text.
- Paths starting with `/` resolve against the project root, for images and links.
- Raw HTML keeps `id`/`name` anchors, `align` (centred README logos and headers) and `<mark>`.

### Fixed

- Front matter shows as a table instead of a heading.
- GitHub alerts (`> [!NOTE]` and its siblings) show as coloured callouts instead of plain paragraphs.
- Math (`$x$`, `$$…$$`) shows its source with the dollar signs, as code.

## 0.2.0 - 2026-12-08

### Added

- Settings | Tools | Zonks offers every theme and look the engine ships. New looks such as `cutwork`, `softform`,
  `comic` and `pixel` restyle the node shapes.

### Changed

- Built on the [Zonks](https://github.com/LinkeTh/zonks) 0.2.0 engine.

### Removed

- The hand-drawn look, which the engine no longer draws. A saved hand-drawn choice falls back to `default`.

### Fixed

- The Markdown preview no longer jumps while you edit a diagram: the diagram keeps its previous picture until the new render arrives.
- Closing the IDE with a Markdown preview open no longer reports a memory leak in the plugin.

## 0.1.3 - 2026-12-03

### Added

- Mermaid 12.4 grid layout (`layout: grid`) places nodes in specific rows and columns.
- Flowcharts support the Mermaid 12.4 BPMN shapes: events, activities, gateways and data stores.

### Changed

- Built on the [Zonks](https://github.com/LinkeTh/zonks) 0.1.2 engine.

## 0.1.2 - 2026-12-02

### Changed

- Built on the [Zonks](https://github.com/LinkeTh/zonks) 0.1.1 engine.

### Fixed

- Sequence and ZenUML diagrams show a front matter `title`, like a `title` statement.
- Sequence notes, actor boxes and messages are sized to the font their text is drawn in, so text no longer
  overflows its box. A note over two actors widens to fit its text, unless it wraps.

## 0.1.1 - 2026-12-02

### Changed

- Previews render 30 ms after an edit instead of 300 ms, so diagrams follow your typing.
- The Markdown preview uses the full width of the panel, like the IDE's own Markdown preview, instead of an
  860-pixel column.

### Fixed

- Markdown preview: with several diagrams in one document, editing one of them no longer makes it larger and the
  others smaller. Every diagram is shown at its own size and scaled down only when the panel is narrower.

## 0.1.0 - 2026-12-01

The first release, built on the [Zonks](https://github.com/LinkeTh/zonks) 0.1.0 engine.

### Added

- A **Zonks** editor tab for `.mmd` and `.mermaid` files: source and a live preview side by side, with wheel zoom,
  drag to pan and double-click to fit. A render error keeps the last good diagram and underlines the source position.
- A **Zonks** tab for Markdown documents: the full document with every `mermaid` and `zonks` fence rendered inline as
  you type, with errors shown at the affected fence. Requires the IDE's Markdown plugin.
- PNG export of standalone diagrams and of individual Markdown fences, at 2× natural size.
- Settings under **Settings → Tools → Zonks**: follow the IDE theme or pin a Zonks or Mermaid theme, Classic or
  Hand-drawn style, diagram background, layout width for Gantt and C4, render timeout, and lifted Mermaid text and
  edge limits.
- Fully offline: the WebAssembly engine and its fonts are bundled. Requires an IntelliJ-based IDE 2026.3 or later
  with JCEF.
