package io.quarkiverse.roq.migration.hugo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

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
    void reportsTheLanguagesItLeftOut() throws Exception {
        write("hugo.toml", BILINGUAL);
        write("content/about.pt.md", "Sobre\n");
        write("content/about.en.md", "About\n");
        write("content/posts/first/index.en.md", "First\n");

        assertThat(migrate().actionItems()).extracting(item -> item.message())
                .anyMatch(message -> message.contains("default language (pt)") && message.contains("en (2 files)"));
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
    void turnsTheUrlOfAPageIntoALink() throws Exception {
        write("hugo.toml", "title = 'Jane Doe'\n");
        write("content/about-me.md", "---\ntitle: About\nurl: /about/\n---\nBody\n");

        migrate();

        JsonNode data = frontMatter(Files.readString(out.resolve("content/about-me.md")));
        assertThat(data.get("link").asText()).isEqualTo("/about/");
        assertThat(data.has("url")).isFalse();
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

    private static JsonNode frontMatter(String page) throws IOException {
        return FrontMatter.read(new YAMLMapper(), page);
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
    void takesTheContentDirectoryTheConfigurationNamesAsTheContentOfTheSite() throws Exception {
        write("hugo.toml", "contentDir = 'content/en'\ndefaultContentLanguage = 'en'\n");
        write("content/en/docs/start.md", "---\ntitle: Start\n---\nBody\n");
        write("content/en/index.md", "---\ntitle: Home\n---\nHome\n");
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
        write("content/a.md", "{{< figure src=\"a.png\" >}}\n");

        MigrationResult result = migrate();

        assertThat(out.resolve("content/a.md")).hasContent("{{< figure src=\"a.png\" >}}\n");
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

    private MigrationResult migrateInPlace() throws MigrationException {
        return new MigrationRunner(new HugoMigrator(), site,
                target -> Files.writeString(target.dir().resolve("pom.xml"), "<project/>"), target -> {
                }, new MigrationOptions(site, false, QUIET)).run();
    }
}
