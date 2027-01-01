---
title: AsciiDoc JRuby
description: Full AsciiDoctor via JRuby with support for all extensions and macros
layout: marketplace-plugin
icon: fa-solid fa-file-lines
install-name: asciidoc-jruby
tags: [content, markup]
source: https://github.com/quarkiverse/quarkus-roq/tree/main/roq-plugin/asciidoc-jruby
search-boost: 1.2
---

Full-featured Asciidoctor implementation based on [AsciidoctorJ](https://github.com/asciidoctor/asciidoctorj). Offers the complete AsciiDoc feature set including all extensions. Slower startup than the [Java variant](/plugin/asciidoc/) but covers all advanced AsciiDoc options.

Add the `.adoc` or `.asciidoc` file extension to pages and they will be processed using Asciidoctor.

### Use Qute in AsciiDoc files

Qute parsing is disabled by default on AsciiDoc files, to enable it:

```properties
quarkus.asciidoc.qute=true
```

> You can also use the `:qute:` AsciiDoc header attribute to enable Qute parsing (or not `:qute: false`) per page.

### AsciiDoc includes

You may use includes from anywhere in the site directory. Make sure the included file is ignored by Roq by prefixing the file or directory with `_`.

```asciidoc
include::_includes/attributes.adoc[]
```

{|
An include path is relative to the page. To include a file from elsewhere in the site, whatever the depth of the page, start the path with the `{site-root}` attribute:

```asciidoc
include::{site-root}/public/examples/script.sh[]
```

Roq reads the document header for the page data without `{site-root}`, so an include in the header that sets page attributes, such as `:description:`, must use a path relative to the page.
|}

An include outside the site directory is refused. When the site is packaged in the app (in `src/main/resources`) or comes from a dependency, includes are only resolved from the classpath, never from the filesystem of the host. Set `quarkus.asciidoc.safe-mode=UNSAFE` to lift these restrictions.

### Headers

AsciiDoc headers are parsed by Roq and used as page data:

- `= Title` is used as page title
- author is available through `page.data.author` and `page.data.author-email`
- revision is available through `page.data.revision.number`, `page.data.revision.date` and `page.data.revision.remark`
- attribute `:description:` is used as page description
- attributes starting with `page-` will be used as page data (`:page-image:` becomes `image` in the data)
- all other header attributes are also available in `page.data.attributes`

> You can also use FrontMatter headers to set the page data like any other page.

### Roq attributes

{|
| Name | Description |
|---|---|
| `{site-url}` | The full site url (e.g. `https://my-site.com/blog/`) |
| `{site-path}` | The site path (e.g. `/blog/`) |
| `{site-root}` | The absolute path of the site directory, with forward slashes (e.g. `/home/me/my-site`) |
| `{page-url}` | The full page url (e.g. `https://my-site.com/blog/about/`) |
| `{page-path}` | The page path (e.g. `/blog/about`) |
|}

### AsciiDoc attributes configuration

Attributes can be configured globally:

```properties
quarkus.asciidoc.attributes.source-highlighter=highlight.js
quarkus.asciidoc.attributes.icons=font
```

For boolean AsciiDoc attributes (flags that are either on or off, such as `sectanchors` or `sectnums`), use `true` as the value:

```properties
quarkus.asciidoc.attributes.sectanchors=true
quarkus.asciidoc.attributes.sectnums=true
quarkus.asciidoc.attributes.experimental=true
```

> Roq converts `true` to an empty string before passing to AsciidoctorJ, so these behave the same as `:sectanchors:` in an AsciiDoc header. This convention is needed because SmallRye Config does not support empty-string map values.

Or as an include file in the AsciiDoc headers, or as part of the Frontmatter data `asciidoc-attributes` in a page or layout:

```yaml
---
asciidoc-attributes:
  notitle: true
---
```

### Table of Contents (TOC)

To add a Table of Contents, use the `page-content-toc` attribute in your AsciiDoc header:

```asciidoc
:page-content-toc: true
:page-content-toc-title: Contents
:page-content-toc-levels: 2
```

This works with the default Roq theme and creates a dynamic sidebar TOC that highlights the current section as you scroll.

### AsciiDoc Data Conversion

Convert data containing AsciiDoc into HTML using the `asciidocToHtml` template extension:

{|
```html
---
bar: |
    == Hello
    * that's nice
    * I can use asciidoc in the data
---

{=page.data.foo.asciidocToHtml}
```
|}