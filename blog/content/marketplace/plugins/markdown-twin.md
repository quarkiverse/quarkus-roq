---
title: Markdown Twin
description: Publish a Markdown twin of every page for AI agents
layout: marketplace-plugin
icon: fa-solid fa-robot
install-name: markdown-twin
tags: [seo, ai]
source: https://github.com/quarkiverse/quarkus-roq/tree/main/roq-plugin/markdown-twin
search-boost: 1.2
---

Publish a Markdown twin of every page, built from the source at build time, so AI agents can read your content without
parsing HTML. A page at `/docs/basics/` gets its twin at `/docs/basics/index.md`; a page with a file name, such as
`/404.html`, gets `/404.html.md`.

- Markdown pages: the Markdown source, with the front matter title as its heading.
- AsciiDoc pages: converted in-process to GitHub-Flavored Markdown, includes and attributes resolved.
- HTML pages and paginated listing pages: no twin.

The conversion comes from the plugin that renders the page: the Markdown plugin and the AsciiDoc plugins each
contribute the converter of their markup, and the twin plugin only decides which pages get a twin, where it lives,
and publishes it. A plugin can add a converter for another markup with a `RoqMarkdownConverterBuildItem`, and can read
every twin, converted once, from the `RoqPageMarkdownBuildItem` list.

Every page that got a twin advertises it in its head, so an agent that fetches the HTML page finds the Markdown:

```html
<link rel="alternate" type="text/markdown" href="https://example.com/docs/basics/index.md" />
```

The plugin adds the link to the page's `seoAlternates` data, which the `seoAlternates` tag inside the `seo` tag renders.
A site whose layout writes its head without the `seo` tag, or that overrides `tags/seo.html`, needs the line
{|`{#seoAlternates page /}`|} in its head to show it. Set `seoAlternates: false` in the FM data to keep the link off a
page; the page still gets its twin. Templates read the twin's URL as `page.data.markdownTwin`.

A twin has the content of its page but not the navigation around it. On a site that has an `llms.txt` page, such as
`content/llms.txt`, each twin therefore ends with a thematic break and a line that links to it, so an agent that reads
a twin finds the list of the other pages:

```markdown
---

For the list of all pages on this site, see [llms.txt](https://example.com/llms.txt).
```

The line is in English, and its URL is absolute when `site.url` is set. Set
`quarkus.roq.plugin.markdown-twin.llms-txt-link=false` to leave the line out. A site without that page gets none; an
`llms.txt` served from `public/` is not a page.

Add the dependency and every page gets a twin. Use `mdtwin: false` in the FM data to keep a page out:

```yaml
---
title: My page
mdtwin: false
---
```

`no-index-all: true` keeps a page out of the twins too, as it does for the sitemap, llms.txt and search. Set
`mdtwin: true` on the same page to publish its twin anyway.

These build-time options under `quarkus.roq.plugin.markdown-twin` control the generation, which runs on every dev-mode
restart:

| Option | Default | What it does |
| --- | --- | --- |
| `enabled` | `true` | Generates twins. `%dev.quarkus.roq.plugin.markdown-twin.enabled=false` skips them in dev mode; no page advertises a twin then. |
| `include` | unset | Page paths to twin, such as `/guides/**`. Unset means every eligible page. |
| `exclude` | unset | Page paths to skip, such as `/version/**`. Applied after `include`. |
| `llms-txt-link` | `true` | Ends each twin with a link to the site's `llms.txt` page, when the site has one. |

A pattern is a glob unless it starts with `regex:`, and a `glob:` prefix is accepted too, as in `site.ignored-files`.
A leading or trailing slash is ignored, and a tree pattern such as `/guides/**` covers the landing page `/guides/` too.
The values are comma-separated lists, so a comma inside a glob, as in `/guides/{http,rest}-*`, must be written as
`\\,` in `application.properties`. In the same list, each backslash of a `regex:` pattern is written four times, so
`\d` becomes `\\\\d`.

A page the converter cannot handle gets no twin and a warning in the build log; the build never fails because of a
twin. Twins are static files, so with the hybrid plugin a page scheduled for a later date gets its twin at the first
build after that date. The twins resolve the same `quarkus.asciidoc.attributes.*` and `asciidoc-attributes` front matter as the rendered
pages, and an `include::` may only read files outside the site directory when `quarkus.asciidoc.safe-mode` is `UNSAFE`,
as for the pages themselves.
