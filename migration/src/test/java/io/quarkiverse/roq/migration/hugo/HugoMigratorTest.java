package io.quarkiverse.roq.migration.hugo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;

import io.quarkiverse.roq.migration.FrontMatter;
import io.quarkiverse.roq.migration.engine.MigrationException;
import io.quarkiverse.roq.migration.engine.MigrationOptions;
import io.quarkiverse.roq.migration.engine.MigrationOutput;
import io.quarkiverse.roq.migration.engine.MigrationRunner;
import io.quarkiverse.roq.migration.engine.MigrationRunner.MigrationResult;

class HugoMigratorTest {

    static final MigrationOutput QUIET = new MigrationOutput() {
        @Override
        public void info(String message) {
        }

        @Override
        public void warn(String message) {
        }
    };

    static final String BILINGUAL = """
            defaultContentLanguage = 'pt'

            [languages.pt]
            weight = 1

            [languages.en]
            weight = 2
            """;

    @TempDir
    Path tmp;

    Path site;
    Path out;

    @BeforeEach
    void createSite() throws IOException {
        site = tmp.resolve("my-blog");
        out = tmp.resolve("my-blog-roq");
        Files.createDirectories(site.resolve("content"));
    }

    @Test
    void namesTheProjectAfterTheTitleAndComparesWithThePublishedSite() throws Exception {
        write("hugo.toml", """
                baseURL = 'https://blog.example.org/'
                title = 'Jane Doe'
                theme = 'PaperMod'
                """);

        MigrationResult result = migrate();

        assertThat(result.analysis().projectName()).isEqualTo("jane-doe-website");
        assertThat(result.analysis().referenceSite()).hasToString("https://blog.example.org/");
    }

    @Test
    void readsYamlConfigWhateverTheCaseOfTheKeys() throws Exception {
        write("hugo.yaml", """
                baseurl: https://blog.example.org/
                Title: Jane Doe
                """);

        MigrationResult result = migrate();

        assertThat(result.analysis().projectName()).isEqualTo("jane-doe-website");
        assertThat(result.analysis().referenceSite()).hasToString("https://blog.example.org/");
    }

    @Test
    void namesTheProjectWithoutTheAccentsOfTheTitle() throws Exception {
        write("hugo.toml", "title = 'David Álvarez Rosa'\n");

        assertThat(migrate().analysis().projectName()).isEqualTo("david-alvarez-rosa-website");
    }

    @Test
    void readsTheConfigurationFromTheConfigDirectory() throws Exception {
        write("config/_default/hugo.toml", """
                baseURL = 'https://blog.example.org/'
                title = 'Jane Doe'
                """);

        MigrationResult result = migrate();

        assertThat(result.analysis().projectName()).isEqualTo("jane-doe-website");
        assertThat(result.analysis().referenceSite()).hasToString("https://blog.example.org/");
    }

    @Test
    void readsTheLanguagesFromTheConfigDirectory() throws Exception {
        write("config/_default/hugo.toml", "defaultContentLanguage = 'pt'\n");
        write("config/_default/languages.toml", """
                [pt]
                weight = 1

                [en]
                weight = 2
                """);
        write("content/about.pt.md", "Sobre\n");
        write("content/about.en.md", "About\n");

        migrate();

        assertThat(out.resolve("content/about.md")).hasContent("Sobre\n");
        assertThat(out.resolve("content/about.en.md")).doesNotExist();
    }

    @Test
    void namesTheProjectAfterTheDirectoryWithoutATitle() throws Exception {
        write("config.toml", "baseURL = 'https://blog.example.org/'\n");

        assertThat(migrate().analysis().projectName()).isEqualTo("my-blog-website");
    }

    @Test
    void hasNoSiteToCompareWithWhenTheBaseUrlIsRelative() throws Exception {
        write("hugo.toml", "baseURL = '/'\n");

        assertThat(migrate().analysis().referenceSite()).isNull();
    }

    @Test
    void refusesASiteWithoutConfiguration() {
        assertThatThrownBy(this::migrate).isInstanceOf(MigrationException.class)
                .hasMessageContaining("No Hugo configuration file found in my-blog");
    }

    @Test
    void refusesASiteThatIsConvertedAlready() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("pom.xml", "<project><artifactId>quarkus-roq</artifactId></project>");

        assertThatThrownBy(this::migrate).isInstanceOf(MigrationException.class)
                .hasMessageContaining("converted already");
    }

    @Test
    void reportsAConfigurationItCannotParse() throws Exception {
        write("hugo.toml", "title = \n[unclosed\n");

        assertThatThrownBy(this::migrate).isInstanceOf(MigrationException.class)
                .hasMessageContaining("Cannot parse hugo.toml");
    }

    @Test
    void keepsThePagesInTheDefaultLanguageWithoutTheLanguageSuffix() throws Exception {
        write("hugo.toml", BILINGUAL);
        write("content/about.pt.md", "Sobre\n");
        write("content/about.en.md", "About\n");
        write("content/posts/first/index.pt.md", "Primeiro\n");
        write("content/posts/first/index.en.md", "First\n");
        write("content/posts/first/cover.png", "png");

        migrate();

        assertThat(out.resolve("content/about.md")).hasContent("Sobre\n");
        assertThat(out.resolve("content/posts/first/index.md")).hasContent("Primeiro\n");
        assertThat(out.resolve("content/posts/first/cover.png")).exists();
        assertThat(out.resolve("content/about.pt.md")).doesNotExist();
        assertThat(out.resolve("content/about.en.md")).doesNotExist();
        assertThat(out.resolve("content/posts/first/index.en.md")).doesNotExist();
    }

    @Test
    void keepsTheNameOfAFileInTheDefaultLanguageThatIsNotAPage() throws Exception {
        write("hugo.toml", BILINGUAL);
        write("content/posts/first/index.pt.md", "Primeiro\n![grafico](chart.pt.svg)\n");
        write("content/posts/first/index.en.md", "First\n");
        write("content/posts/first/chart.pt.svg", "<svg/>");
        write("content/posts/first/chart.en.svg", "<svg/>");

        migrate();

        assertThat(out.resolve("content/posts/first/index.md")).exists();
        assertThat(out.resolve("content/posts/first/chart.pt.svg")).exists();
        assertThat(out.resolve("content/posts/first/chart.en.svg")).doesNotExist();
    }

    @Test
    void reportsTheLanguagesItLeftOut() throws Exception {
        write("hugo.toml", BILINGUAL);
        write("content/about.pt.md", "Sobre\n");
        write("content/about.en.md", "About\n");
        write("content/posts/first/index.en.md", "First\n");

        assertThat(migrate().actionItems()).extracting(item -> item.message())
                .anyMatch(message -> message.contains("default language (pt)") && message.contains("en (2 files)"));
    }

    @Test
    void takesTheContentDirectoryTheConfigurationNamesAsTheContentOfTheSite() throws Exception {
        write("hugo.toml", "contentDir = 'content/en'\ndefaultContentLanguage = 'en'\n");
        write("content/en/docs/start.md", "---\ntitle: Start\n---\nBody\n");
        write("content/en/_index.md", "---\ntitle: Home\n---\nHome\n");
        write("content/pt/docs/start.md", "---\ntitle: Comeco\n---\nCorpo\n");

        MigrationResult result = migrate();

        assertThat(out.resolve("content/docs/start.md")).exists();
        assertThat(out.resolve("content/index.md")).exists();
        assertThat(out.resolve("content/en")).doesNotExist();
        assertThat(out.resolve("content/pt")).doesNotExist();
        assertThat(result.actionItems()).extracting(item -> item.message())
                .anyMatch(message -> message.contains("content/pt") && message.contains("removed"));
    }

    @Test
    void readsASuffixAsALanguageOnlyWhenTheSiteConfiguresIt() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("content/notes.v2.md", "Notes\n");
        write("content/ideas.en.md", "Ideas\n");

        migrate();

        assertThat(out.resolve("content/notes.v2.md")).exists();
        assertThat(out.resolve("content/ideas.en.md")).exists();
    }

    @Test
    void replacesTheBuildOutputWithTheStaticFiles() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("public/index.html", "stale");
        write("public/robots.txt", "stale");
        write("resources/_gen/images/cover.png", "cache");
        write(".hugo_build.lock", "");
        write("static/images/duke.svg", "<svg/>");
        write("static/robots.txt", "fresh");

        migrate();

        assertThat(out.resolve("public/images/duke.svg")).exists();
        assertThat(out.resolve("public/robots.txt")).hasContent("fresh");
        assertThat(out.resolve("public/index.html")).doesNotExist();
        assertThat(out.resolve("static")).doesNotExist();
        assertThat(out.resolve("resources")).doesNotExist();
        assertThat(out.resolve(".hugo_build.lock")).doesNotExist();
    }

    @Test
    void convertsTomlFrontMatterToYaml() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("content/posts/hello.md", """
                +++
                title = 'Hello'
                date = 2025-12-13T22:23:00+00:00
                draft = false
                tags = ['java', 'quarkus']

                [sitemap]
                priority = 0.5
                +++
                Body
                """);

        migrate();

        String page = Files.readString(out.resolve("content/posts/hello.md"));
        assertThat(page).startsWith("---\n").endsWith("---\nBody\n").contains("date: \"2025-12-13 22:23:00 +0000\"");
        JsonNode data = frontMatter(page);
        assertThat(data.get("title").asText()).isEqualTo("Hello");
        assertThat(data.get("draft").asBoolean(true)).isFalse();
        assertThat(data.get("tags")).hasToString("[\"java\",\"quarkus\"]");
        assertThat(data.at("/sitemap/priority").asDouble()).isEqualTo(0.5);
    }

    @Test
    void convertsJsonFrontMatterToYaml() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("content/hi.md", "{\n  \"title\": \"Hi\",\n  \"weight\": 3\n}\nBody\n");

        migrate();

        String page = Files.readString(out.resolve("content/hi.md"));
        assertThat(page).startsWith("---\n").endsWith("---\nBody\n");
        assertThat(frontMatter(page).get("title").asText()).isEqualTo("Hi");
        assertThat(frontMatter(page).get("weight").asInt()).isEqualTo(3);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "2020-01-02T10:30:00Z|2020-01-02 10:30:00 +0000",
            "2020-01-02T10:30:00+02:00|2020-01-02 10:30:00 +0200",
            "2020-01-02T10:30:00|2020-01-02 10:30:00",
            "2020-01-02|2020-01-02" })
    void writesDatesInTheFormatRoqReads(String hugo, String roq) throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("content/dated.md", "---\ntitle: Dated\ndate: " + hugo + "\n---\nBody\n");

        migrate();

        assertThat(frontMatter(Files.readString(out.resolve("content/dated.md"))).get("date").asText()).isEqualTo(roq);
    }

    @Test
    void looksUpTheImageOfAPageWhereRoqCanFindItWhenTheSiteHasTheFile() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("assets/images/cover.jpg", "asset");
        write("static/img/logo.png", "static");
        write("content/posts/first/index.md", "---\ntitle: First\nimage: images/cover.jpg\n---\nA\n");
        write("content/posts/second/index.md", "+++\ntitle = 'Second'\nimage = 'img/logo.png'\n+++\nB\n");
        write("content/posts/third/index.md", "---\ntitle: Third\nimage: photo.jpg\n---\nC\n");
        write("content/posts/third/photo.jpg", "bundle");
        write("content/posts/fourth.md", "---\ntitle: Fourth\nimage: https://example.org/x.png\n---\nD\n");

        migrate();

        assertThat(imageOf("content/posts/first/index.md")).isEqualTo("cover.jpg");
        assertThat(imageOf("content/posts/second/index.md")).isEqualTo("/img/logo.png");
        assertThat(imageOf("content/posts/third/index.md")).isEqualTo("photo.jpg");
        assertThat(imageOf("content/posts/fourth.md")).isEqualTo("https://example.org/x.png");
    }

    private String imageOf(String page) throws IOException {
        return frontMatter(Files.readString(out.resolve(page))).get("image").asText();
    }

    @Test
    void readsTheFrontMatterKeysWhateverTheirCaseLikeHugo() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("content/post/old.md", """
                ---
                Title: Old
                Date: 2012-05-02T18:00:00-04:00
                Slug: old
                Url: /post/old
                Layout: wide
                Tags:
                - a
                Custom: Kept
                ---
                Body
                """);

        migrate();

        JsonNode data = frontMatter(Files.readString(out.resolve("content/post/old.md")));
        assertThat(data.get("title").asText()).isEqualTo("Old");
        assertThat(data.get("date").asText()).isEqualTo("2012-05-02 18:00:00 -0400");
        assertThat(data.get("slug").asText()).isEqualTo("old");
        assertThat(data.get("link").asText()).isEqualTo("/post/old");
        assertThat(data.get("tags")).hasToString("[\"a\"]");
        assertThat(data.get("custom").asText()).isEqualTo("Kept");
        assertThat(data.has("layout") || data.has("Layout") || data.has("Url") || data.has("url")).isFalse();
    }

    @Test
    void turnsTheUrlOfAPageIntoALink() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("content/about-me.md", "---\ntitle: About\nurl: /about/\n---\nBody\n");

        migrate();

        JsonNode data = frontMatter(Files.readString(out.resolve("content/about-me.md")));
        assertThat(data.get("link").asText()).isEqualTo("/about/");
        assertThat(data.has("url")).isFalse();
    }

    @Test
    void keepsALinkParameterOutOfTheWayOfTheUrlRoqReadsFromLink() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("content/project.md", "---\nTitle: Project\nLink: http://vim.example.org\n---\nBody\n");
        write("content/both.md", "---\ntitle: Both\nurl: /both/\nlink: https://example.org\n---\nBody\n");

        MigrationResult result = migrate();

        JsonNode project = frontMatter(Files.readString(out.resolve("content/project.md")));
        assertThat(project.has("link")).isFalse();
        assertThat(project.get("hugo-link").asText()).isEqualTo("http://vim.example.org");
        JsonNode both = frontMatter(Files.readString(out.resolve("content/both.md")));
        assertThat(both.get("link").asText()).isEqualTo("/both/");
        assertThat(both.get("hugo-link").asText()).isEqualTo("https://example.org");
        assertThat(result.actionItems()).extracting(item -> item.message())
                .anyMatch(message -> message.contains("hugo-link") && message.contains("2 pages"));
    }

    @Test
    void dropsTheLayoutOfAPageBecauseItNamesAHugoTemplate() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("content/a.md", "---\ntitle: A\nlayout: wide\n---\nA\n");
        write("content/b.md", "+++\ntitle = 'B'\nlayout = 'wide'\n+++\nB\n");
        write("content/c.md", "---\ntitle: C\n---\nC\n");

        MigrationResult result = migrate();

        assertThat(frontMatter(Files.readString(out.resolve("content/a.md"))).has("layout")).isFalse();
        assertThat(frontMatter(Files.readString(out.resolve("content/b.md"))).has("layout")).isFalse();
        assertThat(result.actionItems()).extracting(item -> item.message())
                .anyMatch(message -> message.contains("layout") && message.contains("2 pages"));
    }

    @Test
    void leavesAlonePagesThatNeedNoChange() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        String yaml = "---\ntitle: Hello\ndate: 2020-01-02\ntags: [a, b]\n---\nBody\n";
        write("content/hello.md", yaml);
        write("content/plain.md", "No front matter\n");

        migrate();

        assertThat(out.resolve("content/hello.md")).hasContent(yaml);
        assertThat(out.resolve("content/plain.md")).hasContent("No front matter\n");
    }

    @Test
    void reportsFrontMatterItCannotParseAndLeavesThePage() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        String broken = "+++\ntitle = \n[unclosed\n+++\nBody\n";
        write("content/bad.md", broken);

        MigrationResult result = migrate();

        assertThat(out.resolve("content/bad.md")).hasContent(broken);
        assertThat(result.actionItems()).extracting(item -> item.message())
                .anyMatch(message -> message.contains("content/bad.md"));
    }

    @Test
    void movesTheSectionPagesToIndexPages() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("content/_index.md", "---\ntitle: Home\n---\nWelcome\n");
        write("content/docs/_index.md", "---\ntitle: Docs\n---\nAll the docs\n");
        write("content/docs/intro.md", "---\ntitle: Intro\n---\nIntro\n");

        migrate();

        assertThat(out.resolve("content/index.md")).content().contains("Welcome");
        assertThat(out.resolve("content/docs/index.md")).content().contains("All the docs");
        assertThat(out.resolve("content/_index.md")).doesNotExist();
        assertThat(out.resolve("content/docs/_index.md")).doesNotExist();
        assertThat(out.resolve("content/docs/intro.md")).exists();
    }

    @Test
    void movesTheSectionPageOfTheDefaultLanguage() throws Exception {
        write("hugo.toml", BILINGUAL);
        write("content/_index.pt.md", "---\ntitle: Inicio\n---\nBem-vindo\n");
        write("content/_index.en.md", "---\ntitle: Home\n---\nWelcome\n");

        migrate();

        assertThat(out.resolve("content/index.md")).content().contains("Bem-vindo");
        assertThat(out.resolve("content/_index.en.md")).doesNotExist();
    }

    @Test
    void writesAHomePageWithTheSiteTitleWhenTheThemeBuiltIt() throws Exception {
        write("hugo.toml", "title = 'Jane \"JD\" Doe'\n");
        write("content/posts/hello.md", "---\ntitle: Hello\n---\nHello\n");

        MigrationResult result = migrate();

        JsonNode home = frontMatter(Files.readString(out.resolve("content/index.md")));
        assertThat(home.get("title").asText()).isEqualTo("Jane \"JD\" Doe");
        assertThat(result.actionItems()).extracting(item -> item.message())
                .anyMatch(message -> message.contains("content/index.md") && message.contains("home page"));
    }

    @Test
    void writesAHomePageEvenWhenOnlyASectionHasAnIndexPage() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("content/docs/_index.md", "---\ntitle: Docs\n---\nAll the docs\n");

        migrate();

        assertThat(out.resolve("content/index.md")).exists();
        assertThat(out.resolve("content/docs/index.md")).content().contains("All the docs");
    }

    @Test
    void copiesTheAssetsThatAreNotStylesheetsOrScriptsToThePublicDirectory() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("assets/images/cover.jpg", "asset");
        write("assets/css/main.css", "body {}");
        write("assets/js/app.js", "run()");
        write("static/images/cover.jpg", "static wins");
        write("static/images/logo.svg", "<svg/>");

        MigrationResult result = migrate();

        assertThat(out.resolve("public/images/cover.jpg")).hasContent("static wins");
        assertThat(out.resolve("public/images/logo.svg")).exists();
        assertThat(out.resolve("public/css/main.css")).doesNotExist();
        assertThat(out.resolve("public/js/app.js")).doesNotExist();
        assertThat(result.actionItems()).extracting(item -> item.message())
                .anyMatch(message -> message.contains("2 stylesheets and scripts") && message.contains("assets/"));
    }

    @Test
    void copiesAnAssetImageWhenTheSiteHasNoStaticDirectory() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("assets/images/cover.jpg", "asset");

        migrate();

        assertThat(out.resolve("public/images/cover.jpg")).hasContent("asset");
    }

    @Test
    void stopsIgnoringPublicAndIgnoresTarget() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write(".gitignore", "/public/\n/resources/_gen/\n.hugo_build.lock\n");

        migrate();

        assertThat(out.resolve(".gitignore")).content().doesNotContain("/public/").contains("/resources/_gen/")
                .contains("target/");
    }

    @Test
    void configuresTheSiteUrlAndTheQuteSyntaxOfTheContent() throws Exception {
        write("hugo.toml", "baseURL = 'https://blog.example.org/'\n");

        migrate();

        assertThat(out.resolve("config/application.properties")).content()
                .contains("site.url=https://blog.example.org/").contains("quarkus.qute.alt-expr-syntax=true");
    }

    @Test
    void setsNoSiteUrlWhenTheBaseUrlIsRelative() throws Exception {
        write("hugo.toml", "baseURL = '/'\n");

        migrate();

        assertThat(out.resolve("config/application.properties")).content().doesNotContain("site.url");
    }

    @Test
    void replacesTheHugoConfigDirectory() throws Exception {
        write("config/_default/hugo.toml", "baseURL = 'https://blog.example.org/'\n");
        write("config/production/hugo.toml", "baseURL = 'https://example.org/'\n");

        migrate();

        assertThat(out.resolve("config/_default")).doesNotExist();
        assertThat(out.resolve("config/production")).doesNotExist();
        assertThat(out.resolve("config/application.properties")).content().contains("site.url=https://blog.example.org/");
    }

    @Test
    void turnsAHeadingAttributeIntoAnAnchorWhenRoqWouldNotGiveTheSameId() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("content/about.md", """
                ---
                title: About
                ---
                Intro
                ## Experience {#experience}

                ## Licenses &amp; certifications {#licenses-and-certifications}

                ## Plain {.lead}
                """);

        migrate();

        assertThat(out.resolve("content/about.md")).content()
                .contains("\n## Experience\n")
                .doesNotContain("<a id=\"experience\">")
                .contains("<a id=\"licenses-and-certifications\"></a>\n\n## Licenses &amp; certifications\n")
                .contains("\n## Plain\n")
                .doesNotContain("{");
    }

    @Test
    void escapesWhatQuteWouldReadAsItsOwnSyntax() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("content/notes.md", """
                ---
                title: Notes
                ---
                See {#myid} and {/if} and {!c!} and {@x}.

                ```
                ## Code {#id}
                {#each x}
                hardstatus string '%{= kG}[ %{G}%H ]'
                ```

                Kept: \\{#kept} {{< custom abc >}} {name}
                """);

        migrate();

        assertThat(out.resolve("content/notes.md")).content()
                .contains("See \\{#myid} and \\{/if} and \\{!c!} and \\{@x}.")
                .contains("## Code \\{#id}\n\\{#each x}\nhardstatus string '%\\{= kG}[ %{G}%H ]'\n")
                .contains("Kept: \\{#kept} {{< custom abc >}} {name}");
    }

    @Test
    void leavesAPageThatStartsWithAShortcodeAlone() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("content/video.md", "{{< custom abc >}}\n");

        MigrationResult result = migrate();

        assertThat(out.resolve("content/video.md")).hasContent("{{< custom abc >}}\n");
        assertThat(result.actionItems()).extracting(item -> item.message())
                .noneMatch(message -> message.contains("video.md") && message.contains("front matter"));
    }

    private static JsonNode frontMatter(String page) throws IOException {
        return FrontMatter.read(new YAMLMapper(), page);
    }

    private String page(String body) {
        return "---\ntitle: T\n---\n" + body + "\n";
    }

    @Test
    void turnsARefIntoTheUrlOfThePageWhateverTheFormOfThePath() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("content/posts/a/index.md", page("""
                [1]({{< ref "/posts/b" >}}) [2]({{% relref "b/index.md" %}}) [3]({{< ref "../c.md#part" >}})
                [4]({{< ref path="/posts/b/index.pt.md" >}}) [5]({{< ref "c" >}})
                """));
        write("content/posts/b/index.md", page("B"));
        write("content/posts/c.md", page("C"));
        write("content/_index.md", page("Home"));

        migrate();

        assertThat(out.resolve("content/posts/a/index.md")).content()
                .contains("[1]({=site.page('posts/b/index.md').url})")
                .contains("[2]({=site.page('posts/b/index.md').url})")
                .contains("[3]({=site.page('posts/c.md').url}#part)")
                .contains("[4]({=site.page('posts/b/index.md').url})")
                .contains("[5]({=site.page('posts/c.md').url})");
    }

    @Test
    void leavesARefToAMissingPageAsItIsAndReportsIt() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("content/posts/a.md", page("[x]({{< ref \"/posts/gone\" >}}) and {{< ref path=\"/posts/b\" lang=\"de\" >}}"));
        write("content/posts/b.md", page("B"));

        MigrationResult result = migrate();

        assertThat(out.resolve("content/posts/a.md")).content().contains("[x]({{< ref \"/posts/gone\" >}})")
                .contains("{{< ref path=\"/posts/b\" lang=\"de\" >}}");
        assertThat(result.actionItems()).extracting(item -> item.message())
                .anyMatch(message -> message.contains("content/posts/a.md") && message.contains("/posts/gone"))
                .anyMatch(message -> message.contains("content/posts/a.md") && message.contains("lang"));
    }

    @Test
    void embedsAYoutubeAndAVimeoVideoWithAnIframe() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("content/v.md", page("""
                {{< youtube Q7LuaSyJM7o >}}

                {{% youtube id="abc" start=30 end=60 title="A talk" %}}

                {{< vimeo 19899678 >}}
                """));

        MigrationResult result = migrate();

        assertThat(out.resolve("content/v.md")).content()
                .contains("src=\"https://www.youtube.com/embed/Q7LuaSyJM7o\"")
                .contains("src=\"https://www.youtube.com/embed/abc?start=30&end=60\"")
                .contains("title=\"A talk\"")
                .contains("src=\"https://player.vimeo.com/video/19899678\"")
                .doesNotContain("{{");
        assertThat(result.actionItems()).extracting(item -> item.message()).noneMatch(message -> message.contains("youtube"));
    }

    @Test
    void turnsAHighlightShortcodeIntoAFencedCodeBlock() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("content/h.md", page("""
                {{< highlight php "linenos=table" >}}
                <?php echo "{=x}"; ?>
                {{< /highlight >}}
                """));

        migrate();

        assertThat(out.resolve("content/h.md")).content().contains("```php\n<?php echo \"\\{=x}\"; ?>\n```\n")
                .doesNotContain("highlight");
    }

    @Test
    void turnsAFigureIntoHtmlWithItsCaption() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("content/f.md",
                page("{{< figure src=\"/img/a.png\" alt=\"An \\\"A\\\"\" caption=\"Seen <here>\" link=\"/x\" >}}"));

        migrate();

        assertThat(out.resolve("content/f.md")).content()
                .contains("<figure><a href=\"/x\"><img src=\"/img/a.png\" alt=\"An &quot;A&quot;\"></a>"
                        + "<figcaption>Seen &lt;here&gt;</figcaption></figure>")
                .doesNotContain("{{");
    }

    @Test
    void leavesTheOtherShortcodesAsTheyAreAndNamesThemWithTheirPages() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("content/a.md", page("{{< tabs >}}{{< tab \"X\" >}}one{{< /tab >}}{{< /tabs >}} {{% param \"k\" %}}"));
        write("content/b.md", page("{{< tabs >}}"));

        MigrationResult result = migrate();

        assertThat(out.resolve("content/a.md")).content().contains("{{< tabs >}}{{< tab \"X\" >}}one{{< /tab >}}{{< /tabs >}}");
        assertThat(result.actionItems()).extracting(item -> item.message())
                .anyMatch(message -> message.contains("tabs") && message.contains("content/a.md")
                        && message.contains("content/b.md"))
                .anyMatch(message -> message.contains("param") && message.contains("content/a.md"));
    }

    @Test
    void leavesShortcodesInCodeAndShowsTheEscapedOnesAsHugoDoes() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("content/c.md", page("""
                Write {{</* youtube id */>}} to embed.

                ```
                {{</* ref "x" */>}}
                {{< youtube abc >}}
                ```
                """));

        migrate();

        assertThat(out.resolve("content/c.md")).content()
                .contains("Write {{< youtube id >}} to embed.")
                .contains("```\n{{< ref \"x\" >}}\n{{< youtube abc >}}\n```");
    }

    @Test
    void doesNotEscapeTheExpressionItGeneratesButEscapesTheOneAround() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("content/b.md", page("B"));
        write("content/a.md", page("{=x} [b]({{< ref \"b\" >}}) {=y}"));

        migrate();

        assertThat(out.resolve("content/a.md")).content().contains("\\{=x} [b]({=site.page('b.md').url}) \\{=y}");
    }

    private void write(String name, String content) throws IOException {
        Path file = site.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    private MigrationResult migrate() throws MigrationException {
        return new MigrationRunner(new HugoMigrator(), site,
                target -> Files.writeString(target.dir().resolve("pom.xml"), "<project/>"), target -> {
                }, new MigrationOptions(out, false, QUIET)).run();
    }

    @Test
    void keepsTheFieldsAfterADashLineInsideAYamlValue() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("content/a.md", "---\ndate: 2020-01-02T10:00:00+02:00\nsummary: Use --- for rules\ntags: [a]\n---\nBody\n");

        migrate();

        assertThat(Files.readString(out.resolve("content/a.md"))).contains("2020-01-02 10:00:00 +0200")
                .contains("Use --- for rules").contains("tags:");
    }

    @Test
    void readsAPageAndAConfigurationThatStartWithAByteOrderMark() throws Exception {
        write("hugo.toml", "\uFEFFtitle = 'Jane Doe'\n");
        write("content/a.md", "\uFEFF+++\ntitle = 'A'\n+++\nBody\n");

        migrate();

        assertThat(frontMatter(Files.readString(out.resolve("content/a.md"))).get("title").asText()).isEqualTo("A");
    }

    @Test
    void reportsAPageThatIsNotUtf8AndMigratesTheOthers() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("content/ok.md", "+++\ntitle = 'Ok'\n+++\nBody\n");
        Files.write(site.resolve("content/latin.md"), new byte[] { 'C', 'a', 'f', (byte) 0xE9 });

        MigrationResult result = migrate();

        assertThat(frontMatter(Files.readString(out.resolve("content/ok.md"))).get("title").asText()).isEqualTo("Ok");
        assertThat(result.actionItems()).extracting(item -> item.message())
                .anyMatch(message -> message.contains("content/latin.md") && message.contains("UTF-8"));
    }

    @Test
    void doesNotWriteThroughASymbolicLinkToAFileOutsideTheSite() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        Path outside = tmp.resolve("outside.md");
        Files.writeString(outside, "+++\ntitle = 'Outside'\n+++\nBody\n");
        try {
            Files.createSymbolicLink(site.resolve("content/link.md"), outside);
        } catch (IOException | UnsupportedOperationException e) {
            Assumptions.abort("Symbolic links are not available");
        }

        MigrationResult result = migrateInPlace();

        assertThat(Files.readString(outside)).startsWith("+++");
        assertThat(result.actionItems()).extracting(item -> item.message())
                .anyMatch(message -> message.contains("content/link.md") && message.contains("symbolic link"));
    }

    @Test
    void keepsBothPagesWhenTheDefaultLanguageHasThePageAlreadyWithoutASuffix() throws Exception {
        write("hugo.toml", BILINGUAL);
        write("content/about.md", "Sem sufixo\n");
        write("content/about.pt.md", "Com sufixo\n");

        MigrationResult result = migrate();

        assertThat(out.resolve("content/about.md")).hasContent("Sem sufixo\n");
        assertThat(out.resolve("content/about.pt.md")).exists();
        assertThat(result.actionItems()).extracting(item -> item.message())
                .anyMatch(message -> message.contains("content/about.pt.md") && message.contains("about.md"));
    }

    @Test
    void reportsAStaticDirectoryThatIsASymbolicLink() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        Path shared = tmp.resolve("shared");
        Files.createDirectories(shared);
        Files.writeString(shared.resolve("logo.svg"), "<svg/>");
        try {
            Files.createSymbolicLink(site.resolve("static"), shared);
        } catch (IOException | UnsupportedOperationException e) {
            Assumptions.abort("Symbolic links are not available");
        }

        MigrationResult result = migrate();

        assertThat(out.resolve("public/logo.svg")).exists();
        assertThat(Files.exists(shared.resolve("logo.svg"))).isTrue();
    }

    @Test
    void leavesAPageWithoutFrontMatterThatStartsWithAShortcodeAlone() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("content/a.md", "{{< custom src=\"a.png\" >}}\n");

        MigrationResult result = migrate();

        assertThat(out.resolve("content/a.md")).hasContent("{{< custom src=\"a.png\" >}}\n");
        assertThat(result.actionItems()).extracting(item -> item.message())
                .noneMatch(message -> message.contains("Could not read the front matter"));
    }

    @Test
    void stopsIgnoringThePublicDirectoryWhereRoqKeepsTheStaticFiles() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write(".gitignore", "/public/\nresources/_gen\n");
        write("static/logo.svg", "<svg/>");

        migrate();

        assertThat(Files.readAllLines(out.resolve(".gitignore"))).doesNotContain("/public/").contains("target/");
    }

    @Test
    void usesTheContentDirectoryWhenTheConfiguredOneIsTheSiteItselfOrOutsideIt() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\ncontentDir = '.'\n");
        write("content/a.md", "---\ntitle: A\n---\nBody\n");

        MigrationResult result = migrateInPlace();

        assertThat(site.resolve("hugo.toml")).exists();
        assertThat(site.resolve("content/a.md")).exists();
        assertThat(result.actionItems()).extracting(item -> item.message())
                .anyMatch(message -> message.contains("contentDir") && message.contains("'.'"));
    }

    @Test
    void keepsTheLastOfTwoFrontMatterKeysThatDifferOnlyInCaseAndReportsIt() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("content/a.md", "---\nTitle: First\ntitle: Second\n---\nBody\n");

        MigrationResult result = migrate();

        assertThat(frontMatter(Files.readString(out.resolve("content/a.md"))).get("title").asText()).isEqualTo("Second");
        assertThat(result.actionItems()).extracting(item -> item.message())
                .anyMatch(message -> message.contains("content/a.md") && message.contains("title"));
    }

    @Test
    void doesNotSpendMinutesOnAHeadingWithAHugeRunOfSpaces() {
        String heading = "# " + " ".repeat(20_000) + "{\n";

        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> HugoQuteSyntax.convertBody(heading));
    }

    @Test
    void keepsTheAccentsOfAHeadingId() {
        assertThat(HugoQuteSyntax.convertBody("## Caf\u00e9 {#caf\u00e9-bar}\n")).contains("<a id=\"caf\u00e9-bar\"></a>");
    }

    @Test
    void escapesTheBraceAfterAnEvenNumberOfBackslashesAndNotAfterAnOddOne() {
        assertThat(HugoQuteSyntax.convertBody("\\\\{#y} \\{#z}\n")).isEqualTo("\\\\\\{#y} \\{#z}\n");
    }

    @Test
    void escapesTheBraceThatStartsAnUnparsedQuteSection() {
        assertThat(HugoQuteSyntax.convertBody("Use {| here\n")).isEqualTo("Use \\{| here\n");
    }

    @Test
    void doesNotCopyASymbolicLinkInAssetsIntoTheStaticFiles() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        Path secret = tmp.resolve("secret.txt");
        Files.writeString(secret, "secret");
        Files.createDirectories(site.resolve("assets"));
        try {
            Files.createSymbolicLink(site.resolve("assets/leak.txt"), secret);
        } catch (IOException | UnsupportedOperationException e) {
            Assumptions.abort("Symbolic links are not available");
        }
        write("assets/logo.svg", "<svg/>");

        migrateInPlace();

        assertThat(site.resolve("public/logo.svg")).exists();
        assertThat(site.resolve("public/leak.txt")).doesNotExist();
    }

    @Test
    void reportsTheConfigurationDirectoryItReplaced() throws Exception {
        write("config/_default/hugo.toml", "title = 'Jane Doe'\n[params]\n  author = 'Jane'\n");

        MigrationResult result = migrate();

        assertThat(result.actionItems()).extracting(item -> item.message())
                .anyMatch(message -> message.contains("config/_default") && message.contains("removed"));
    }

    @Test
    void reportsASectionPageThatRoqWouldIgnoreBecauseThePageHasAnIndexAlready() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("content/docs/index.md", "---\ntitle: Docs\n---\nOne\n");
        write("content/docs/_index.md", "---\ntitle: Docs list\n---\nTwo\n");

        MigrationResult result = migrate();

        assertThat(result.actionItems()).extracting(item -> item.message())
                .anyMatch(message -> message.contains("content/docs/_index.md") && message.contains("index.md"));
    }

    @Test
    void startsTheSiteUrlOnItsOwnLineWhenThePropertiesHaveNoTrailingNewline() throws Exception {
        write("hugo.toml", "baseURL = 'https://example.org/'\n");
        write("config/application.properties", "quarkus.foo=bar");

        migrate();

        assertThat(Files.readAllLines(out.resolve("config/application.properties"))).contains("quarkus.foo=bar",
                "site.url=https://example.org/");
    }

    private MigrationResult migrateInPlace() throws MigrationException {
        return new MigrationRunner(new HugoMigrator(), site,
                target -> Files.writeString(target.dir().resolve("pom.xml"), "<project/>"), target -> {
                }, new MigrationOptions(site, false, QUIET)).run();
    }
}
