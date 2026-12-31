---
title: "Roq 2.3.0 (Quarkus 4.0)"
layout: release
description: Requires Quarkus 4.0. Jackson 3 and YAML 1.2, page title fallback, editor page creation, GitLab social link, and RSS and AsciiDoc improvements.
author: ia3andy
tags: release, minor, breaking
date: 2026-12-31 12:00:00 +0000
released-version: 2.3.0
---

> **Important:** Roq 2.3.0 requires **Quarkus 4.0.1 or later** and moves to Jackson 3. See the migration guide below.

**Highlights:**

- **Quarkus 4 and Jackson 3**
- **YAML 1.2**: front matter and data files are now read with the standard YAML 1.2 rules
- **`site.page-title-fallback=pretty-file-name`**: pages without a title get one from their file name (`2024-01-01-my-post.md` becomes "My post")
- **Editor**: create and delete pages from the Pages tab, Git sync works when the site is not at the project root
- **Images**: a path starting with `/` in `image:` or `page.image()` is looked up in `public/images/` first, then from the site root
- **RSS**: the self link uses the real feed URL, posts without a description get an excerpt, relative links are made absolute
- **SEO**: `article:published_time` is written as ISO 8601
- **AsciiDoc**: a `site-root` attribute for includes from anywhere in the site
- **Markdown twin**: each twin ends with a link to the site's `llms.txt`
- **GitLab** social link in the default theme
- **`roq migrate`**: Gatsby sites get Roq's SEO tags and better JSX and image handling, Jekyll `yes/no/on/off` values are rewritten as booleans
- **Generation logs**: generated files are logged at debug, with a summary at the end
- **Native mode**: startup failures introduced in 2.2.x are fixed (recorded pages and data, hybrid plugin cache)
- Ignored pages are skipped before their layout is looked up

Welcome to our new contributors @Aeriss99 and @mkallfass!

## Migration guide

| Applies to | Before | After | Action |
|---|---|---|---|
| Everyone | Quarkus 3.x | Quarkus 4.0.1+ | Run `roq update` |
| Java code using Jackson | `com.fasterxml.jackson.core`, `.databind` and `.dataformat` | `tools.jackson.core`, `.databind` and `.dataformat`. Annotations stay in `com.fasterxml.jackson.annotation` | Update imports, including a custom `quarkus.roq.jackson.property-naming-strategy` class |
| Custom front matter and data | `yes`, `no`, `on`, `off` are booleans | They are text. Roq's own keys (`draft`, ...) still accept them | Write `true` / `false`, or use `{page.data.myFlag.asBoolean}` |
| Custom front matter and data | `014` is octal (12) | `014` is 14 | Check numbers with a leading zero |
| Custom front matter and data | `1_000` and `0b101` are numbers | They are text | Write plain numbers |
| Custom front matter and data | Tags such as `!!timestamp` accepted | They fail the build | Remove them |
| Templates reading `article:published_time` | Previous date format | ISO 8601 | Good to know |
| Extension developers | `RoqJacksonBuildItem` exposes Jackson 2 mappers | Jackson 3 mappers | Update imports |
| Extension developers | `LargeRecordBuildItem` takes the classes to register, `RoqFrontMatterOutputBuildItem.pageIdsByPathResource()` | No classes to register, `recordedPageIdsByPath()` (a `RuntimeValue`), and `LargeRecords.deserialize` is called at static init | Update recorders |

See the [GitHub Release](https://github.com/quarkiverse/quarkus-roq/releases/tag/2.3.0) for the full changelog.
