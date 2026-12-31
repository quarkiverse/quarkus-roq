package io.quarkiverse.roq.editor.deployment.ui;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.StoredConfig;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.AriaRole;

import io.quarkus.test.QuarkusDevModeTest;

/**
 * Drives the editor in the Dev UI with a browser, on a site that is a Git clone of a local bare repository.
 */
public class RoqEditorUiTest {

    private static final int PORT = 9391;
    private static final String EDITOR_URL = "http://localhost:" + PORT + "/q/dev-ui/quarkus-roq-editor/roq-editor";
    private static final String SITE_DIR = "src/main/resources/editor-site";
    private static final String FIRST_POST = "content/posts/2024-01-01-first-post.html";
    private static final String SECOND_POST = "content/posts/2024-02-01-second-post.html";

    @RegisterExtension
    static final QuarkusDevModeTest devMode = new QuarkusDevModeTest()
            .withApplicationRoot(jar -> jar
                    // QuarkusDevModeTest copies the resources to src/main/resources of its temporary project,
                    // which makes the site a local directory the editor can write to
                    .addAsResource("editor-site")
                    .addAsResource(new StringAsset("quarkus.http.port=" + PORT + "\n"
                            + "quarkus.roq.dir=" + SITE_DIR + "\n"
                            + "editor.sync.enabled=true\n"), "application.properties"));

    static Playwright playwright;
    static Browser browser;
    @TempDir
    Path remote;
    Path site;
    Page page;

    @BeforeAll
    static void launchBrowser() {
        playwright = Playwright.create();
        browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true));
    }

    @AfterAll
    static void closeBrowser() {
        if (browser != null) {
            browser.close();
        }
        if (playwright != null) {
            playwright.close();
        }
    }

    // QuarkusDevModeTest starts a new application in a new temporary project for each test
    @BeforeEach
    void setUp() throws Exception {
        // there is no accessor for that project
        var deploymentDir = QuarkusDevModeTest.class.getDeclaredField("deploymentDir");
        deploymentDir.setAccessible(true);
        Path project = (Path) deploymentDir.get(devMode);
        site = project.resolve(SITE_DIR);

        Git.init().setDirectory(remote.toFile()).setBare(true).setInitialBranch("main").call().close();
        try (Git git = Git.init().setDirectory(project.toFile()).setInitialBranch("main").call()) {
            configure(git);
            Files.writeString(project.resolve(".gitignore"), "target/\n");
            git.add().addFilepattern(".").call();
            git.commit().setMessage("Initial site").call();
            git.push().setRemote("origin").add("main").call();
        }

        page = browser.newPage();
        page.navigate(EDITOR_URL);
    }

    @AfterEach
    void closePage() {
        if (page != null) {
            page.close();
        }
    }

    @Test
    void listsTheSitePagesAndTheGitStatus() {
        assertThat(card("First Post")).isVisible();
        assertThat(card("Second Post")).isVisible();
        assertThat(page.getByText("Git is synced")).isVisible();

        page.getByText("Pages", new Page.GetByTextOptions().setExact(true)).click();
        assertThat(card("About")).isVisible();
    }

    @Test
    void savesAnEditedPostAndPublishesIt() throws Exception {
        String edited = "---\ntitle: First Post Edited\nlayout: post\n---\n\n<p>Edited in the editor</p>\n";

        edit("First Post", edited);
        assertEquals(edited, Files.readString(site.resolve(FIRST_POST)));

        page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Publish").setExact(true)).click();
        Locator message = page.locator("#prompt-input input");
        assertThat(message).hasValue("Update content via Roq Editor");
        message.fill("Edit the first post");
        page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("OK").setExact(true)).click();

        assertThat(page.getByText("Git is synced")).isVisible();
        try (Git git = Git.open(remote.toFile())) {
            RevCommit head = git.log().setMaxCount(1).call().iterator().next();
            assertEquals("Edit the first post", head.getFullMessage().strip());
            assertEquals(edited, read(git.getRepository(), head, SITE_DIR + "/" + FIRST_POST));
        }
    }

    @Test
    void publishesThroughAPullRequest() throws Exception {
        String edited = "---\ntitle: First Post Reviewed\nlayout: post\n---\n\n<p>To review</p>\n";
        edit("First Post", edited);

        page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Publish").setExact(true)).click();
        assertThat(page.locator("#prompt-branch input")).not().isVisible();
        page.locator("#prompt-pull-request").getByRole(AriaRole.CHECKBOX).check();
        page.locator("#prompt-branch input").fill("content/first-post");
        page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("OK").setExact(true)).click();

        assertThat(page.getByText("Pushed to content/first-post")).isVisible();
        assertThat(page.getByText("Git is synced")).isVisible();
        assertThat(page.locator(".branch-name")).hasText("content/first-post");
        try (Git git = Git.open(remote.toFile())) {
            Repository repository = git.getRepository();
            RevCommit pushed = repository.parseCommit(repository.resolve("refs/heads/content/first-post"));
            assertEquals(edited, read(repository, pushed, SITE_DIR + "/" + FIRST_POST));
            assertEquals(repository.resolve("refs/heads/main"), pushed.getParent(0).getId());
        }
    }

    @Test
    void syncPullsTheChangesOfTheRemote(@TempDir Path other) throws Exception {
        assertThat(page.getByText("Git is synced")).isVisible();

        String changed = "---\ntitle: Second Post From Remote\nlayout: post\n---\n\n<p>Changed by someone else</p>\n";
        try (Git git = Git.cloneRepository().setURI(remote.toUri().toString()).setDirectory(other.toFile()).call()) {
            configure(git);
            Files.writeString(other.resolve(SITE_DIR).resolve(SECOND_POST), changed);
            git.add().addFilepattern(".").call();
            git.commit().setMessage("Change the second post").call();
            git.push().call();
        }

        page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Refresh").setExact(true)).click();

        assertThat(page.getByText("Content synchronized successfully")).isVisible();
        assertEquals(changed, Files.readString(site.resolve(SECOND_POST)));

        // this site has no live reload (it comes with the Web Bundler), the next page load applies the change
        page.reload();
        assertThat(card("Second Post From Remote")).isVisible();
    }

    private void edit(String title, String content) {
        card(title).click();
        page.locator(".cm-content").click();
        page.keyboard().press("ControlOrMeta+A");
        page.keyboard().insertText(content);
        page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Save").setExact(true)).click();
        assertThat(page.getByText("New content to publish")).isVisible();
    }

    private Locator card(String title) {
        return page.locator("qwc-page-card h2").getByText(title, new Locator.GetByTextOptions().setExact(true));
    }

    private void configure(Git git) throws IOException {
        StoredConfig config = git.getRepository().getConfig();
        // keep the test independent of the Git configuration of the machine
        config.setString("user", null, "name", "Roq Test");
        config.setString("user", null, "email", "roq@test.local");
        config.setBoolean("commit", null, "gpgsign", false);
        config.setString("remote", "origin", "url", remote.toUri().toString());
        config.setString("remote", "origin", "fetch", "+refs/heads/*:refs/remotes/origin/*");
        config.setString("branch", "main", "remote", "origin");
        config.setString("branch", "main", "merge", "refs/heads/main");
        config.save();
    }

    private static String read(Repository repository, RevCommit commit, String path) throws IOException {
        try (TreeWalk walk = TreeWalk.forPath(repository, path, commit.getTree())) {
            ObjectId id = walk.getObjectId(0);
            return new String(repository.open(id).getBytes(), StandardCharsets.UTF_8);
        }
    }
}
