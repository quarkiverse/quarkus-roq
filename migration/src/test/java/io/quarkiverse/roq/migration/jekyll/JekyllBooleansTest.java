package io.quarkiverse.roq.migration.jekyll;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JekyllBooleansTest {

    @Test
    void rewritesUnquotedBooleanWords() {
        assertThat(JekyllBooleans.rewrite("""
                published: yes   # a comment
                comments: Off
                flags: [on, NO, maybe]
                nested:
                  - toc: No
                  - &a yes
                """)).isEqualTo("""
                published: true   # a comment
                comments: false
                flags: [true, false, maybe]
                nested:
                  - toc: false
                  - &a true
                """);
    }

    @Test
    void keepsKeysQuotedValuesAndTexts() {
        final String yaml = """
                on: push
                answer: "yes"
                other: 'no'
                title: yes we can
                emoji: 😀 no
                text: |
                  enabled: yes
                folded: >
                  no
                """;
        assertThat(JekyllBooleans.rewrite(yaml)).isEqualTo(yaml);
    }

    @Test
    void keepsWhatIsAlreadyFineOrNotYaml() {
        assertThat(JekyllBooleans.rewrite("a: true\nb: False\n")).isEqualTo("a: true\nb: False\n");
        assertThat(JekyllBooleans.rewrite("a: [yes")).isEqualTo("a: [yes");
        assertThat(JekyllBooleans.rewrite("")).isEmpty();
    }

    @Test
    void rewritesAfterCharactersOutsideTheBasicPlane() {
        assertThat(JekyllBooleans.rewrite("title: 😀\ndraft: yes\n")).isEqualTo("title: 😀\ndraft: true\n");
    }

    @Test
    void convertsFrontMattersAndDataFilesOfTheSite(@TempDir Path site) throws IOException {
        final Path post = Files.createDirectories(site.resolve("content/posts")).resolve("a.md");
        Files.writeString(post, "---\ntitle: A\ncomments: no\n---\nSay yes: yes\n");
        final Path data = Files.createDirectories(site.resolve("data")).resolve("nav.yml");
        Files.writeString(data, "- name: Home\n  external: no\n");
        final Path layout = Files.createDirectories(site.resolve("_layouts")).resolve("post.html");
        Files.writeString(layout, "---\nsidebar: on\n---\n<p>on</p>\n");
        final Path workflow = Files.createDirectories(site.resolve(".github/workflows")).resolve("ci.yml");
        Files.writeString(workflow, "with:\n  cache: yes\n");

        new JekyllFrontMatterConverter().convertBooleans(site);

        assertThat(post).hasContent("---\ntitle: A\ncomments: false\n---\nSay yes: yes\n");
        assertThat(data).hasContent("- name: Home\n  external: false\n");
        assertThat(layout).hasContent("---\nsidebar: true\n---\n<p>on</p>\n");
        assertThat(workflow).hasContent("with:\n  cache: yes\n");
    }
}
