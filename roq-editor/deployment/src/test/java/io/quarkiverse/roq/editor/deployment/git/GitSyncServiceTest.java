package io.quarkiverse.roq.editor.deployment.git;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.Status;
import org.eclipse.jgit.lib.BranchTrackingStatus;
import org.eclipse.jgit.lib.RepositoryState;
import org.eclipse.jgit.lib.StoredConfig;
import org.eclipse.jgit.transport.URIish;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.quarkiverse.roq.editor.runtime.devui.RoqEditorConfig;
import io.quarkiverse.roq.editor.runtime.devui.RoqEditorConfig.SyncConfig.Mode;
import io.quarkiverse.roq.editor.runtime.devui.RoqEditorConfig.SyncConfig.PrFlowConfig;
import io.quarkiverse.roq.editor.runtime.devui.RoqEditorConfig.SyncConfig.PrFlowConfig.CommitStrategy;
import io.quarkiverse.roq.editor.runtime.devui.git.GitStatusInfo;
import io.quarkiverse.roq.editor.runtime.devui.git.GitSyncResult;
import io.quarkiverse.roq.frontmatter.runtime.config.RoqSiteConfig;

/**
 * Unit tests for {@link GitSyncServiceImpl}.
 * Validates repository status detection, file filtering, and synchronization flows.
 */
class GitSyncServiceTest {

    private Path localDirectory;
    private Path remoteDirectory;
    private Git localRepository;
    private GitSyncServiceImpl gitSyncService;

    @BeforeEach
    void setUp() throws Exception {
        remoteDirectory = Files.createTempDirectory("roq-git-remote-");
        Git.init().setDirectory(remoteDirectory.toFile()).setBare(true).call().close();

        localDirectory = Files.createTempDirectory("roq-git-local-");
        localRepository = Git.cloneRepository()
                .setURI(remoteDirectory.toUri().toString())
                .setDirectory(localDirectory.toFile())
                .call();

        StoredConfig config = localRepository.getRepository().getConfig();
        config.setString("user", null, "name", "Test User");
        config.setString("user", null, "email", "test@test.com");
        config.setInt("gc", null, "auto", 0);
        String branch = localRepository.getRepository().getBranch();
        config.setString("branch", branch, "remote", "origin");
        config.setString("branch", branch, "merge", "refs/heads/" + branch);
        config.save();

        Files.createDirectories(localDirectory.resolve("content"));
        Files.writeString(localDirectory.resolve("content/init.md"), "initial content\n");
        localRepository.add().addFilepattern("content/init.md").call();
        localRepository.commit().setMessage("Initial commit").call();
        localRepository.push().call();

        gitSyncService = new GitSyncServiceImpl(createEditorConfig(), createSiteConfig(), localDirectory.toFile());
    }

    @AfterEach
    void tearDown() throws IOException {
        if (localRepository != null) {
            localRepository.close();
        }
        cleanDirectory(localDirectory);
        cleanDirectory(remoteDirectory);
    }

    private void cleanDirectory(Path directory) throws IOException {
        if (directory != null && Files.exists(directory)) {
            try (var stream = Files.walk(directory)) {
                stream.sorted(Comparator.reverseOrder())
                        .map(Path::toFile)
                        .forEach(File::delete);
            } catch (UncheckedIOException ignored) {
            }
        }
    }

    @Test
    void shouldReportUpToDateForCleanRepository() {
        GitStatusInfo status = gitSyncService.getStatus(false);
        assertThat(status.upToDate()).isTrue();
        assertThat(status.branch()).isNotBlank();
    }

    @Test
    void shouldDetectNewUntrackedContentFiles() throws IOException {
        Files.writeString(localDirectory.resolve("content/new-post.md"), "# New Post");
        GitStatusInfo status = gitSyncService.getStatus(false);
        assertThat(status.hasUnpublished()).isTrue();
        assertThat(status.upToDate()).isFalse();
    }

    @Test
    void shouldDetectModifiedTrackedFiles() throws IOException {
        Files.writeString(localDirectory.resolve("content/init.md"), "Modified content\n");
        GitStatusInfo status = gitSyncService.getStatus(false);
        assertThat(status.hasUnpublished()).isTrue();
        assertThat(status.upToDate()).isFalse();
    }

    @Test
    void shouldReportAheadStatus() throws Exception {
        Files.writeString(localDirectory.resolve("content/post.md"), "local content");
        localRepository.add().addFilepattern("content/post.md").call();
        localRepository.commit().setMessage("Local commit").call();

        GitStatusInfo status = gitSyncService.getStatus(false);
        assertThat(status.ahead()).isEqualTo(1);
    }

    @Test
    void shouldReportBehindStatus() throws Exception {
        Path otherPersonDir = Files.createTempDirectory("roq-other-person-");
        try (Git otherGit = Git.cloneRepository()
                .setURI(remoteDirectory.toUri().toString())
                .setDirectory(otherPersonDir.toFile())
                .setBranch(localRepository.getRepository().getBranch())
                .call()) {
            Files.writeString(otherPersonDir.resolve("content/remote.md"), "remote content");
            otherGit.add().addFilepattern("content/remote.md").call();
            otherGit.commit().setMessage("Remote commit").call();
            otherGit.push().call();
        }

        GitStatusInfo status = gitSyncService.getStatus(false);
        assertThat(status.behind()).isEqualTo(1);
        cleanDirectory(otherPersonDir);
    }

    @Test
    void shouldReportAheadAndBehindStatus() throws Exception {
        Files.writeString(localDirectory.resolve("content/local.md"), "local content");
        localRepository.add().addFilepattern("content/local.md").call();
        localRepository.commit().setMessage("Local commit").call();

        Path otherPersonDir = Files.createTempDirectory("roq-other-person-");
        try (Git otherGit = Git.cloneRepository()
                .setURI(remoteDirectory.toUri().toString())
                .setDirectory(otherPersonDir.toFile())
                .setBranch(localRepository.getRepository().getBranch())
                .call()) {
            Files.writeString(otherPersonDir.resolve("content/remote.md"), "remote content");
            otherGit.add().addFilepattern("content/remote.md").call();
            otherGit.commit().setMessage("Remote commit").call();
            otherGit.push().call();
        }

        GitStatusInfo status = gitSyncService.getStatus(false);
        assertThat(status.ahead()).isEqualTo(1);
        assertThat(status.behind()).isEqualTo(1);
        cleanDirectory(otherPersonDir);
    }

    @Test
    void shouldReturnSuccessWhenPublishingWithNoChanges() {
        GitSyncResult result = gitSyncService.publish("No changes commit", null);
        assertThat(result.success()).isTrue();
        assertThat(result.message()).matches(m -> m.equals("Nothing to publish") || m.contains("successfully"));
    }

    @Test
    void shouldSuccessfullyPublishNewFiles() throws Exception {
        Files.writeString(localDirectory.resolve("content/post.md"), "# New Post Content");
        GitSyncResult result = gitSyncService.publish("Add new post", null);
        assertThat(result.success()).isTrue();
        assertThat(result.message()).isEqualTo("Changes pushed successfully");
    }

    @Test
    void shouldPublishAndReportSyncedWhenBranchTracksNonOriginRemote() throws Exception {
        Path forkRemoteDirectory = Files.createTempDirectory("roq-git-fork-remote-");
        Git.init().setDirectory(forkRemoteDirectory.toFile()).setBare(true).call().close();

        try (Git forkRemote = Git.open(forkRemoteDirectory.toFile())) {
            String branch = localRepository.getRepository().getBranch();
            localRepository.remoteAdd()
                    .setName("myfork")
                    .setUri(new URIish(forkRemoteDirectory.toUri().toString()))
                    .call();
            localRepository.push().setRemote("myfork").call();

            StoredConfig config = localRepository.getRepository().getConfig();
            config.setString("branch", branch, "remote", "myfork");
            config.setString("branch", branch, "merge", "refs/heads/" + branch);
            config.save();

            Files.writeString(localDirectory.resolve("content/fork-post.md"), "# Fork post");
            GitSyncResult result = gitSyncService.publish("Publish to configured remote", null);

            assertThat(result.success()).isTrue();
            assertThat(forkRemote.getRepository().findRef("refs/heads/" + branch).getObjectId())
                    .isEqualTo(localRepository.getRepository().resolve("HEAD"));
            assertThat(localRepository.getRepository().findRef("refs/remotes/origin/" + branch).getObjectId())
                    .isNotEqualTo(localRepository.getRepository().resolve("HEAD"));

            GitStatusInfo status = gitSyncService.getStatus(true);
            assertThat(status.upToDate()).isTrue();
            assertThat(status.ahead()).isZero();
            assertThat(status.behind()).isZero();
        } finally {
            cleanDirectory(forkRemoteDirectory);
        }
    }

    @Test
    void shouldIgnoreFilePathsOutsideContentDuringPublish() throws Exception {
        Files.writeString(localDirectory.resolve("content/post.md"), "# Post");
        Files.writeString(localDirectory.resolve("outside.md"), "should not be committed");

        GitSyncResult result = gitSyncService.publish("Publish with mixed paths",
                List.of("content/post.md", "outside.md"));

        assertThat(result.success()).isTrue();
        Status status = localRepository.status().call();
        assertThat(status.getUntracked()).contains("outside.md");
        assertThat(status.getUntracked()).doesNotContain("content/post.md");
    }

    @Test
    void shouldSucceedWhenSyncingWithNoRemoteChanges() {
        GitSyncResult result = gitSyncService.sync();
        assertThat(result.success()).isTrue();
    }

    @Test
    void shouldReportConflictsDuringSyncWithUncommittedChanges() throws Exception {
        String fileName = "content/init.md";
        Path otherPersonDir = Files.createTempDirectory("roq-other-person-");
        try (Git otherGit = Git.cloneRepository()
                .setURI(remoteDirectory.toUri().toString())
                .setDirectory(otherPersonDir.toFile())
                .setBranch(localRepository.getRepository().getBranch())
                .call()) {
            Files.writeString(otherPersonDir.resolve(fileName), "remote content\n");
            otherGit.add().addFilepattern(fileName).call();
            otherGit.commit().setMessage("Remote update").call();
            otherGit.push().call();
        }

        Files.writeString(localDirectory.resolve(fileName), "local dirty content\n");
        GitSyncResult result = gitSyncService.sync();
        assertThat(result.success()).isFalse();
        assertThat(result.hasConflicts()).isTrue();
        assertThat(result.conflictFiles()).contains(fileName);
        cleanDirectory(otherPersonDir);
    }

    @Test
    void shouldSucceedSyncWithAutoStashWhenWorktreeIsDirty() throws Exception {
        String fileName = "content/init.md";
        String branch = localRepository.getRepository().getBranch();

        Path otherPersonDir = Files.createTempDirectory("roq-other-person-");
        try (Git otherGit = Git.cloneRepository()
                .setURI(remoteDirectory.toUri().toString())
                .setDirectory(otherPersonDir.toFile())
                .setBranch(branch)
                .call()) {
            Files.writeString(otherPersonDir.resolve(fileName), "initial content\nremote line 2\n");
            otherGit.add().addFilepattern(fileName).call();
            otherGit.commit().setMessage("Remote update").call();
            otherGit.push().call();
        }

        Files.writeString(localDirectory.resolve(fileName), "local line 1\ninitial content\n");
        GitSyncResult result = gitSyncService.sync();
        assertThat(result.success()).isTrue();
        String finalContent = Files.readString(localDirectory.resolve(fileName));
        assertThat(finalContent).contains("local line 1");
        assertThat(finalContent).contains("remote line 2");
        cleanDirectory(otherPersonDir);
    }

    @Test
    void shouldSuccessfullyPerformCombinedPublishAndSync() throws Exception {
        Files.writeString(localDirectory.resolve("content/update.md"), "batch update content");
        GitSyncResult result = gitSyncService.publishAndSync("Full sync test", null);
        assertThat(result.success()).isTrue();
        assertThat(result.message()).containsIgnoringCase("successfully");
    }

    @Test
    void shouldSucceedPublishWhenRemoteChangesExist() throws Exception {
        Files.writeString(localDirectory.resolve("content/new-post.md"), "# New Post");
        Path otherPersonDir = Files.createTempDirectory("roq-other-person-");
        try (Git otherGit = Git.cloneRepository()
                .setURI(remoteDirectory.toUri().toString())
                .setDirectory(otherPersonDir.toFile())
                .setBranch(localRepository.getRepository().getBranch())
                .call()) {
            Files.writeString(otherPersonDir.resolve("content/remote.md"), "remote content\n");
            otherGit.add().addFilepattern("content/remote.md").call();
            otherGit.commit().setMessage("Remote change").call();
            otherGit.push().call();
        }

        GitSyncResult result = gitSyncService.publish("Try to publish", null);
        assertThat(result.success()).isTrue();
        assertThat(result.message()).isEqualTo("Changes pushed successfully");
        cleanDirectory(otherPersonDir);
    }

    @Test
    void shouldDetectConflictsDuringPublish() throws Exception {
        String fileName = "content/init.md";
        String branch = localRepository.getRepository().getBranch();

        Path otherPersonDir = Files.createTempDirectory("roq-other-person-");
        try (Git otherGit = Git.cloneRepository()
                .setURI(remoteDirectory.toUri().toString())
                .setDirectory(otherPersonDir.toFile())
                .setBranch(branch)
                .call()) {
            Files.writeString(otherPersonDir.resolve(fileName), "REMOTE CHANGE\ninitial content\n");
            otherGit.add().addFilepattern(fileName).call();
            otherGit.commit().setMessage("Remote update").call();
            otherGit.push().call();
        }

        Files.writeString(localDirectory.resolve(fileName), "LOCAL CHANGE\ninitial content\n");

        GitSyncResult result = gitSyncService.publish("Local update", null);

        assertThat(result.success()).isFalse();
        assertThat(result.hasConflicts()).isTrue();
        assertThat(result.conflictFiles()).contains(fileName);
        cleanDirectory(otherPersonDir);
    }

    @Test
    void shouldSuccessfullyPublishAfterManualConflictResolution() throws Exception {
        String fileName = "content/init.md";
        String branch = localRepository.getRepository().getBranch();

        Path otherPersonDir = Files.createTempDirectory("roq-other-person-");
        try (Git otherGit = Git.cloneRepository()
                .setURI(remoteDirectory.toUri().toString())
                .setDirectory(otherPersonDir.toFile())
                .setBranch(branch)
                .call()) {
            Files.writeString(otherPersonDir.resolve(fileName), "remote conflicting content\n");
            otherGit.add().addFilepattern(fileName).call();
            otherGit.commit().setMessage("Remote update").call();
            otherGit.push().call();
        }

        Files.writeString(localDirectory.resolve(fileName), "local conflicting content\n");
        gitSyncService.sync();

        Files.writeString(localDirectory.resolve(fileName), "resolved content\n");
        GitSyncResult result = gitSyncService.publish("Resolve conflict", null);

        assertThat(result.success()).isTrue();
        assertThat(result.message()).isEqualTo("Changes pushed successfully");
        cleanDirectory(otherPersonDir);
    }

    @Test
    void shouldSkipRebaseStepWhenNothingToCommit() throws Exception {
        String fileName = "content/init.md";
        String branch = localRepository.getRepository().getBranch();

        Path otherPersonDir = Files.createTempDirectory("roq-other-person-");
        try (Git otherGit = Git.cloneRepository()
                .setURI(remoteDirectory.toUri().toString())
                .setDirectory(otherPersonDir.toFile())
                .setBranch(branch)
                .call()) {
            Files.writeString(otherPersonDir.resolve(fileName), "remote content\n");
            otherGit.add().addFilepattern(fileName).call();
            otherGit.commit().setMessage("Remote update").call();
            otherGit.push().call();
        }

        Files.writeString(localDirectory.resolve(fileName), "local content\n");
        localRepository.add().addFilepattern(fileName).call();
        localRepository.commit().setMessage("Local update").call();

        try {
            localRepository.pull().setRebase(true).call();
        } catch (Exception ignored) {
        }

        Files.writeString(localDirectory.resolve(fileName), "remote content\n");

        GitSyncResult result = gitSyncService.publish("Resolve", null);

        assertThat(result.success()).isTrue();
        assertThat(localRepository.getRepository().getRepositoryState()).isEqualTo(RepositoryState.SAFE);

        cleanDirectory(otherPersonDir);
    }

    @Test
    void shouldDetectConflictsDuringSync() throws Exception {
        String fileName = "content/init.md";
        String branch = localRepository.getRepository().getBranch();

        Path otherPersonDir = Files.createTempDirectory("roq-other-person-");
        try (Git otherGit = Git.cloneRepository()
                .setURI(remoteDirectory.toUri().toString())
                .setDirectory(otherPersonDir.toFile())
                .setBranch(branch)
                .call()) {
            Files.writeString(otherPersonDir.resolve(fileName), "remote change content\n");
            otherGit.add().addFilepattern(fileName).call();
            otherGit.commit().setMessage("Remote update").call();
            otherGit.push().call();
        }

        Files.writeString(localDirectory.resolve(fileName), "local conflicting content\n");
        localRepository.add().addFilepattern(fileName).call();
        localRepository.commit().setMessage("Local update").call();

        GitSyncResult result = gitSyncService.sync();
        assertThat(result.success()).isFalse();
        assertThat(result.hasConflicts()).isTrue();
        assertThat(result.conflictFiles()).contains(fileName);
        cleanDirectory(otherPersonDir);
    }

    @Test
    void shouldReportAuthFailedWhenFetchFailsOnSshRemote() throws Exception {
        StoredConfig config = localRepository.getRepository().getConfig();
        config.setString("remote", "origin", "url", "git@example.com:test/repo.git");
        config.save();

        GitStatusInfo status = authFailingService().getStatus(false);

        assertThat(status.isSsh()).isTrue();
        assertThat(status.authFailed()).isTrue();
    }

    @Test
    void shouldKeepAuthFailedStickyOnSubsequentSkipFetchStatus() throws Exception {
        StoredConfig config = localRepository.getRepository().getConfig();
        config.setString("remote", "origin", "url", "git@example.com:test/repo.git");
        config.save();

        GitSyncServiceImpl service = authFailingService();
        GitStatusInfo fetched = service.getStatus(false);
        assertThat(fetched.authFailed()).isTrue();

        GitStatusInfo skipped = service.getStatus(true);
        assertThat(skipped.authFailed()).isTrue();
        assertThat(skipped.upToDate()).isFalse();
    }

    @Test
    void shouldClearAuthFailedAfterSuccessfulFetch() throws Exception {
        StoredConfig config = localRepository.getRepository().getConfig();
        config.setString("remote", "origin", "url", "git@example.com:test/repo.git");
        config.save();

        AtomicInteger fetchCount = new AtomicInteger(0);
        GitSyncServiceImpl service = new GitSyncServiceImpl(createEditorConfig(), createSiteConfig(),
                localDirectory.toFile()) {
            @Override
            protected boolean tryFetch(Git git, boolean isSsh) {
                return fetchCount.getAndIncrement() == 0;
            }
        };

        GitStatusInfo firstStatus = service.getStatus(false);
        assertThat(firstStatus.authFailed()).isTrue();

        GitStatusInfo recovered = service.getStatus(false);
        assertThat(recovered.authFailed()).isFalse();
    }

    @Test
    void shouldPreserveLocalStatusEvenWhenAuthIsRequired() throws Exception {
        Files.writeString(localDirectory.resolve("content/ahead.md"), "ahead content");
        localRepository.add().addFilepattern("content/ahead.md").call();
        localRepository.commit().setMessage("Ahead commit").call();
        Files.writeString(localDirectory.resolve("content/dirty.md"), "dirty content");

        StoredConfig config = localRepository.getRepository().getConfig();
        config.setString("remote", "origin", "url", "git@example.com:test/repo.git");
        config.save();

        GitStatusInfo status = authFailingService().getStatus(false);

        assertThat(status.isSsh()).isTrue();
        assertThat(status.authFailed()).isTrue();

        assertThat(status.ahead()).isEqualTo(1);
        assertThat(status.hasUnpublished()).isTrue();
        assertThat(status.pendingFiles()).contains("content/dirty.md");
    }

    @Test
    void isAuthenticationErrorClassifiesSshCredentialFailures() {
        assertThat(GitTransportHelper.isAuthenticationError(
                new javax.security.auth.login.FailedLoginException("encrypted key")))
                .isTrue();
        assertThat(GitTransportHelper.isAuthenticationError(
                new org.eclipse.jgit.api.errors.TransportException(
                        "git@host: Cannot log in\npublickey: no keys to try")))
                .isTrue();
        assertThat(GitTransportHelper.isAuthenticationError(
                new java.io.IOException("Connection timed out")))
                .isFalse();
    }

    /**
     * Builds a service whose fetch always reports an SSH authentication failure, so the
     * {@code authFailed} propagation and sticky-state logic can be exercised without hitting
     * a real remote.
     */
    private GitSyncServiceImpl authFailingService() {
        return new GitSyncServiceImpl(createEditorConfig(), createSiteConfig(), localDirectory.toFile()) {
            @Override
            protected boolean tryFetch(Git git, boolean isSsh) {
                return isSsh;
            }
        };
    }

    @Test
    void shouldReportStatusEvenForBranchWithoutUpstream() throws Exception {
        String newBranch = "feature-branch";
        localRepository.branchCreate().setName(newBranch).call();
        localRepository.checkout().setName(newBranch).call();

        Path otherPersonDir = Files.createTempDirectory("roq-other-person-");
        try (Git otherGit = Git.cloneRepository()
                .setURI(remoteDirectory.toUri().toString())
                .setDirectory(otherPersonDir.toFile())
                .call()) {
            otherGit.checkout().setCreateBranch(true).setName(newBranch).call();
            Files.writeString(otherPersonDir.resolve("content/remote-feature.md"), "remote content");
            otherGit.add().addFilepattern("content/remote-feature.md").call();
            otherGit.commit().setMessage("Remote feature commit").call();
            otherGit.push().setRemote("origin").call();
        }

        Files.writeString(localDirectory.resolve("content/local-feature.md"), "local content");
        localRepository.add().addFilepattern("content/local-feature.md").call();
        localRepository.commit().setMessage("Local feature commit").call();

        assertThat(BranchTrackingStatus.of(localRepository.getRepository(), newBranch)).isNull();

        GitStatusInfo status = gitSyncService.getStatus(false);

        assertThat(status.branch()).isEqualTo(newBranch);
        assertThat(status.behind()).isEqualTo(1);
        assertThat(status.ahead()).isEqualTo(1);

        assertThat(BranchTrackingStatus.of(localRepository.getRepository(), newBranch)).isNull();

        cleanDirectory(otherPersonDir);
    }

    @Test
    void shouldAutoConfigureTrackingDuringSync() throws Exception {
        String newBranch = "feature-sync-branch";
        localRepository.branchCreate().setName(newBranch).call();
        localRepository.checkout().setName(newBranch).call();

        Path otherPersonDir = Files.createTempDirectory("roq-other-person-");
        try (Git otherGit = Git.cloneRepository()
                .setURI(remoteDirectory.toUri().toString())
                .setDirectory(otherPersonDir.toFile())
                .call()) {
            otherGit.checkout().setCreateBranch(true).setName(newBranch).call();
            Files.writeString(otherPersonDir.resolve("content/feature.md"), "feature content");
            otherGit.add().addFilepattern("content/feature.md").call();
            otherGit.commit().setMessage("Feature commit").call();
            otherGit.push().setRemote("origin").call();
        }

        assertThat(BranchTrackingStatus.of(localRepository.getRepository(), newBranch)).isNull();

        GitSyncResult result = gitSyncService.sync();

        assertThat(result.success()).isTrue();
        assertThat(BranchTrackingStatus.of(localRepository.getRepository(), newBranch)).isNotNull();

        cleanDirectory(otherPersonDir);
    }

    @Test
    void shouldPreserveUntrackedFilesDuringSyncWithAutoStash() throws Exception {
        String remoteFileName = "content/remote.md";
        String untrackedFileName = "content/new-untracked.md";
        String branch = localRepository.getRepository().getBranch();

        // Remote changes
        Path otherPersonDir = Files.createTempDirectory("roq-other-person-");
        try (Git otherGit = Git.cloneRepository()
                .setURI(remoteDirectory.toUri().toString())
                .setDirectory(otherPersonDir.toFile())
                .setBranch(branch)
                .call()) {
            Files.writeString(otherPersonDir.resolve(remoteFileName), "remote content\n");
            otherGit.add().addFilepattern(remoteFileName).call();
            otherGit.commit().setMessage("Remote update").call();
            otherGit.push().call();
        }

        // Create a new untracked file locally
        Files.writeString(localDirectory.resolve(untrackedFileName), "untracked content\n");

        GitSyncResult result = gitSyncService.sync();

        assertThat(result.success()).isTrue();
        assertThat(Files.exists(localDirectory.resolve(remoteFileName))).isTrue();
        assertThat(Files.exists(localDirectory.resolve(untrackedFileName))).isTrue();
        assertThat(Files.readString(localDirectory.resolve(untrackedFileName))).contains("untracked content");

        cleanDirectory(otherPersonDir);
    }

    @Test
    void shouldHandleConcurrentGitOperationsSafely() throws Exception {
        int threadCount = 5;
        CountDownLatch latch = new CountDownLatch(threadCount);
        AtomicInteger successCount = new AtomicInteger(0);

        for (int i = 0; i < threadCount; i++) {
            new Thread(() -> {
                try {
                    GitStatusInfo status = gitSyncService.getStatus(false);
                    if (status.branch() != null) {
                        successCount.incrementAndGet();
                    }
                } finally {
                    latch.countDown();
                }
            }).start();
        }

        assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        assertThat(successCount.get()).isEqualTo(threadCount);
    }

    @Test
    void shouldCreateContentBranchAndPushOnPublishFromMainInPrMode() throws Exception {
        String mainBranch = localRepository.getRepository().getBranch();
        GitSyncServiceImpl prService = service(Mode.PR, CommitStrategy.NEW_COMMITS);

        Files.writeString(localDirectory.resolve("content/draft.md"), "draft content");

        GitSyncResult result = prService.publish("Add draft", null, null, "my-draft");

        assertThat(result.success()).isTrue();
        assertThat(result.targetBranch()).isEqualTo("content/my-draft");
        assertThat(localRepository.getRepository().getBranch()).isEqualTo("content/my-draft");
        assertThat(localRepository.getRepository().findRef("refs/remotes/origin/content/my-draft")).isNotNull();
        assertThat(localRepository.getRepository().findRef("refs/heads/" + mainBranch)).isNotNull();
    }

    @Test
    void shouldAutoGenerateBranchNameWhenOverrideMissing() throws Exception {
        String mainBranch = localRepository.getRepository().getBranch();
        GitSyncServiceImpl prService = service(Mode.PR, CommitStrategy.NEW_COMMITS);

        Files.writeString(localDirectory.resolve("content/auto-named.md"), "content");

        GitSyncResult result = prService.publish("Update", null, null, null);

        assertThat(result.success()).isTrue();
        assertThat(result.targetBranch()).startsWith("content/update-");
    }

    @Test
    void shouldAddNewCommitWhenPublishingAgainOnContentBranch() throws Exception {
        String mainBranch = localRepository.getRepository().getBranch();
        GitSyncServiceImpl prService = service(Mode.PR, CommitStrategy.NEW_COMMITS);

        Files.writeString(localDirectory.resolve("content/post.md"), "first");
        prService.publish("First", null, null, "feature");

        Files.writeString(localDirectory.resolve("content/post.md"), "second");
        GitSyncResult result = prService.publish("Second", null, null, null);

        assertThat(result.success()).isTrue();
        assertThat(result.targetBranch()).isEqualTo("content/feature");
        int commitsOnBranch = 0;
        for (var ignored : localRepository.log().add(localRepository.getRepository().resolve("content/feature"))
                .not(localRepository.getRepository().resolve(mainBranch)).call()) {
            commitsOnBranch++;
        }
        assertThat(commitsOnBranch).isEqualTo(2);
    }

    @Test
    void shouldAmendPreviousCommitWhenStrategyIsAmend() throws Exception {
        String mainBranch = localRepository.getRepository().getBranch();
        GitSyncServiceImpl prService = service(Mode.PR, CommitStrategy.AMEND);

        Files.writeString(localDirectory.resolve("content/post.md"), "first");
        prService.publish("First", null, null, "amend-test");

        Files.writeString(localDirectory.resolve("content/post.md"), "second");
        GitSyncResult result = prService.publish("Second", null, null, null);

        assertThat(result.success()).isTrue();
        int commitsOnBranch = 0;
        for (var ignored : localRepository.log().add(localRepository.getRepository().resolve("content/amend-test"))
                .not(localRepository.getRepository().resolve(mainBranch)).call()) {
            commitsOnBranch++;
        }
        assertThat(commitsOnBranch).isEqualTo(1);
    }

    @Test
    void shouldSwitchBackToMainAfterSquashMerge() throws Exception {
        String mainBranch = localRepository.getRepository().getBranch();
        GitSyncServiceImpl prService = service(Mode.PR, CommitStrategy.NEW_COMMITS);

        Files.writeString(localDirectory.resolve("content/pr-1.md"), "wip");
        prService.publish("Open PR", null, null, "merged");
        Files.writeString(localDirectory.resolve("content/pr-1.md"), "done");
        prService.publish("Update PR", null, null, null);

        pushAsSomeoneElse(mainBranch, "content/pr-1.md", "done");
        deleteRemoteBranch("content/merged");

        Files.writeString(localDirectory.resolve("content/next.md"), "new cycle");
        GitSyncResult result = prService.publish("Start next", null, null, "next-pr");

        assertThat(result.success()).isTrue();
        assertThat(result.targetBranch()).isEqualTo("content/next-pr");
        assertThat(remoteLog("content/next-pr")).containsExactly("Start next", "Change content/pr-1.md", "Initial commit");
    }

    @Test
    void shouldStayOnContentBranchDeletedWithoutMerge() throws Exception {
        GitSyncServiceImpl prService = service(Mode.PR, CommitStrategy.NEW_COMMITS);
        Files.writeString(localDirectory.resolve("content/pr-1.md"), "published");
        prService.publish("Open PR", null, null, "closed");
        deleteRemoteBranch("content/closed");

        Files.writeString(localDirectory.resolve("content/next.md"), "pending");
        GitSyncResult result = prService.publish("Next", null, null, null);

        assertThat(result.success()).isFalse();
        assertThat(result.message()).contains("content/closed", "not in");
        assertThat(localRepository.getRepository().getBranch()).isEqualTo("content/closed");
        assertThat(localDirectory.resolve("content/pr-1.md")).hasContent("published");
        assertThat(localDirectory.resolve("content/next.md")).hasContent("pending");
    }

    @Test
    void shouldPushContentBranchAgainWhenFirstPushFailed() throws Exception {
        GitSyncServiceImpl prService = service(Mode.PR, CommitStrategy.NEW_COMMITS);
        Files.writeString(localDirectory.resolve("content/draft.md"), "draft");

        String url = setRemoteUrl(localDirectory.resolve("missing").toUri().toString());
        assertThat(prService.publish("Add draft", null, null, "draft").success()).isFalse();
        assertThat(prService.getStatus(true).ahead()).isEqualTo(1);
        setRemoteUrl(url);

        GitSyncResult result = prService.publish(null, null, null, null);

        assertThat(result.success()).isTrue();
        assertThat(localDirectory.resolve("content/draft.md")).hasContent("draft");
        assertThat(remoteLog("content/draft")).containsExactly("Add draft", "Initial commit");
    }

    @Test
    void shouldMergeCommitsOfSomeoneElseOnContentBranch() throws Exception {
        // a Git configuration of the user that refuses merges must not block the editor
        StoredConfig config = localRepository.getRepository().getConfig();
        config.setString("pull", null, "ff", "only");
        config.save();
        GitSyncServiceImpl prService = service(Mode.PR, CommitStrategy.NEW_COMMITS);
        Files.writeString(localDirectory.resolve("content/post.md"), "first");
        prService.publish("First", null, null, "shared");
        pushAsSomeoneElse("content/shared", "content/review.md", "review");

        Files.writeString(localDirectory.resolve("content/post.md"), "second");
        GitSyncResult result = prService.publish("Second", null, null, null);

        assertThat(result.success()).as(result.message()).isTrue();
        assertThat(remoteLog("content/shared")).contains("Second", "Change content/review.md", "First");
        assertThat(localDirectory.resolve("content/review.md")).hasContent("review");
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void shouldKeepCommitsOfSomeoneElseWhenAmending(boolean syncedBefore) throws Exception {
        GitSyncServiceImpl prService = service(Mode.PR, CommitStrategy.AMEND);
        Files.writeString(localDirectory.resolve("content/post.md"), "first");
        prService.publish("First", null, null, "shared");
        pushAsSomeoneElse("content/shared", "content/review.md", "review");
        if (syncedBefore) {
            assertThat(prService.sync().success()).isTrue();
        } else {
            // the status polling fetches the commit, a lease on the remote ref alone would not protect it
            prService.getStatus(false);
        }

        Files.writeString(localDirectory.resolve("content/post.md"), "second");
        GitSyncResult result = prService.publish("Second", null, null, null);

        assertThat(result.success()).as(result.message()).isTrue();
        assertThat(remoteLog("content/shared")).contains("Second", "Change content/review.md", "First");
    }

    @Test
    void shouldPushAmendedCommitAgainWhenPushFailed() throws Exception {
        GitSyncServiceImpl prService = service(Mode.PR, CommitStrategy.AMEND);
        Files.writeString(localDirectory.resolve("content/post.md"), "first");
        prService.publish("First", null, null, "retry");

        Files.writeString(localDirectory.resolve("content/post.md"), "second");
        String url = setRemoteUrl(localDirectory.resolve("missing").toUri().toString());
        assertThat(prService.publish("Second", null, null, null).success()).isFalse();
        setRemoteUrl(url);

        assertThat(prService.publish(null, null, null, null).success()).isTrue();
        assertThat(remoteLog("content/retry")).containsExactly("Second", "Initial commit");
    }

    @Test
    void shouldPushContentBranchToTheRemoteTrackedByMain() throws Exception {
        String mainBranch = localRepository.getRepository().getBranch();
        StoredConfig config = localRepository.getRepository().getConfig();
        config.setString("remote", "upstream", "url", config.getString("remote", "origin", "url"));
        config.setString("remote", "upstream", "fetch", "+refs/heads/*:refs/remotes/upstream/*");
        config.setString("branch", mainBranch, "remote", "upstream");
        config.save();
        setRemoteUrl(localDirectory.resolve("missing").toUri().toString());

        Files.writeString(localDirectory.resolve("content/draft.md"), "draft");
        GitSyncResult result = service(Mode.PR, CommitStrategy.NEW_COMMITS).publish("Add draft", null, null, "draft");

        assertThat(result.success()).as(result.message()).isTrue();
        assertThat(remoteLog("content/draft")).containsExactly("Add draft", "Initial commit");
    }

    @Test
    void shouldFollowTheChoiceOfTheUserInAskMode() throws Exception {
        String mainBranch = localRepository.getRepository().getBranch();
        GitSyncServiceImpl askService = service(Mode.ASK, CommitStrategy.NEW_COMMITS);
        assertThat(askService.getStatus(true).newBranchName()).startsWith("content/update-");

        Files.writeString(localDirectory.resolve("content/direct.md"), "direct");
        assertThat(askService.publish("Direct", null, null, null).success()).isTrue();
        assertThat(remoteLog(mainBranch)).containsExactly("Direct", "Initial commit");

        Files.writeString(localDirectory.resolve("content/pr.md"), "pr");
        assertThat(askService.publish("Reviewed", null, Mode.PR, "pr").targetBranch()).isEqualTo("content/pr");
        assertThat(askService.getStatus(true).newBranchName()).isNull();

        Files.writeString(localDirectory.resolve("content/pr.md"), "pr again");
        assertThat(askService.publish("Again", null, null, null).targetBranch()).isEqualTo("content/pr");
        assertThat(remoteLog(mainBranch)).containsExactly("Direct", "Initial commit");
    }

    @Test
    void shouldFallBackToDirectPushOnUnknownBranchInPrMode() throws Exception {
        String mainBranch = localRepository.getRepository().getBranch();
        GitSyncServiceImpl prService = service(Mode.PR, CommitStrategy.NEW_COMMITS);

        localRepository.checkout().setCreateBranch(true).setName("feature-x").call();
        Files.writeString(localDirectory.resolve("content/foo.md"), "x");

        GitSyncResult result = prService.publish("Push to feature-x", null, null, null);

        assertThat(result.success()).isTrue();
        assertThat(localRepository.getRepository().getBranch()).isEqualTo("feature-x");
    }

    @Test
    void shouldExtractGitHubPrCreationUrlFromPushMessages() {
        String messages = "remote: \n"
                + "remote: Create a pull request for 'content/draft' on GitHub by visiting:\n"
                + "remote:   https://github.com/org/repo/pull/new/content/draft\n"
                + "remote: \n";
        assertThat(GitPrFlowPublisher.extractPrCreationUrl(messages))
                .isEqualTo("https://github.com/org/repo/pull/new/content/draft");
    }

    @Test
    void shouldReturnNullWhenPushMessagesContainNoPrUrl() {
        assertThat(GitPrFlowPublisher.extractPrCreationUrl("remote: Everything up-to-date\n")).isNull();
        assertThat(GitPrFlowPublisher.extractPrCreationUrl(null)).isNull();
    }

    private GitSyncServiceImpl service(Mode mode, CommitStrategy commitStrategy) throws IOException {
        Optional<String> mainBranch = Optional.of(localRepository.getRepository().getBranch());
        return new GitSyncServiceImpl(createEditorConfig(mode, commitStrategy, mainBranch), createSiteConfig(),
                localDirectory.toFile());
    }

    private void pushAsSomeoneElse(String branch, String file, String content) throws Exception {
        Path directory = Files.createTempDirectory("roq-someone-else-");
        try (Git git = Git.cloneRepository().setURI(remoteDirectory.toUri().toString()).setDirectory(directory.toFile())
                .setBranch(branch).call()) {
            Files.writeString(directory.resolve(file), content);
            git.add().addFilepattern(file).call();
            git.commit().setAuthor("Someone Else", "else@test.com").setMessage("Change " + file).call();
            git.push().call();
        } finally {
            cleanDirectory(directory);
        }
    }

    private void deleteRemoteBranch(String branch) throws Exception {
        try (Git git = Git.open(remoteDirectory.toFile())) {
            git.branchDelete().setBranchNames(branch).setForce(true).call();
        }
    }

    private String setRemoteUrl(String url) throws IOException {
        StoredConfig config = localRepository.getRepository().getConfig();
        String previous = config.getString("remote", "origin", "url");
        config.setString("remote", "origin", "url", url);
        config.save();
        return previous;
    }

    private List<String> remoteLog(String branch) throws Exception {
        try (Git git = Git.open(remoteDirectory.toFile())) {
            List<String> messages = new ArrayList<>();
            git.log().add(git.getRepository().resolve("refs/heads/" + branch)).call()
                    .forEach(commit -> messages.add(commit.getShortMessage()));
            return messages;
        }
    }

    private RoqSiteConfig createSiteConfig() {
        return new RoqSiteConfig() {
            @Override
            public Optional<String> urlOptional() {
                return Optional.empty();
            }

            @Override
            public int routeOrder() {
                return 1100;
            }

            @Override
            public Optional<List<String>> ignoredFiles() {
                return Optional.empty();
            }

            @Override
            public List<String> defaultIgnoredFiles() {
                return List.of();
            }

            @Override
            public Optional<List<String>> escapedPages() {
                return Optional.empty();
            }

            @Override
            public Optional<String> pageLayout() {
                return Optional.of("page");
            }

            @Override
            public String contentDir() {
                return "content";
            }

            @Override
            @SuppressWarnings("deprecation")
            public String staticDir() {
                return "static";
            }

            @Override
            public String publicDir() {
                return "public";
            }

            @Override
            public String imagesPath() {
                return "images/";
            }

            @Override
            public boolean generator() {
                return true;
            }

            @Override
            public boolean future() {
                return false;
            }

            @Override
            public Optional<String> theme() {
                return Optional.empty();
            }

            @Override
            public boolean draft() {
                return false;
            }

            @Override
            public String draftDirectory() {
                return "drafts";
            }

            @Override
            public String dateFormat() {
                return "yyyy-MM-dd";
            }

            @Override
            public Optional<String> timeZone() {
                return Optional.empty();
            }

            @Override
            public String defaultLocale() {
                return "en";
            }

            @Override
            public boolean slugifyFiles() {
                return true;
            }

            @Override
            public Map<String, CollectionConfig> collectionsMap() {
                return Map.of();
            }

            @Override
            public String generatedTemplatesOutputDir() {
                return "roq-templates";
            }

            @Override
            public Optional<String> pathPrefix() {
                return Optional.empty();
            }

            @Override
            public String pageLink() {
                return "/:path:ext";
            }

            @Override
            public PageTitleFallback pageTitleFallback() {
                return PageTitleFallback.SOURCE_PATH;
            }
        };
    }

    private RoqEditorConfig createEditorConfig() {
        return createEditorConfig(Mode.DIRECT, CommitStrategy.NEW_COMMITS, Optional.empty());
    }

    private RoqEditorConfig createEditorConfig(Mode mode, CommitStrategy commitStrategy, Optional<String> mainBranchName) {
        return new RoqEditorConfig() {
            @Override
            public Markup pageMarkup() {
                return Markup.MARKDOWN;
            }

            @Override
            public Markup docMarkup() {
                return Markup.MARKDOWN;
            }

            @Override
            public VisualEditorConfig visualEditor() {
                return new VisualEditorConfig() {
                    @Override
                    public boolean enabled() {
                        return true;
                    }

                    @Override
                    public boolean safe() {
                        return true;
                    }
                };
            }

            @Override
            public Map<String, CollectionEditorConfig> collectionsMap() {
                return Map.of();
            }

            @Override
            public SyncConfig sync() {
                return new SyncConfig() {
                    @Override
                    public boolean enabled() {
                        return true;
                    }

                    @Override
                    public Mode mode() {
                        return mode;
                    }

                    @Override
                    public PrFlowConfig prFlow() {
                        return new PrFlowConfig() {
                            @Override
                            public String contentBranchPrefix() {
                                return "content/";
                            }

                            @Override
                            public CommitStrategy commitStrategy() {
                                return commitStrategy;
                            }

                            @Override
                            public Optional<String> mainBranch() {
                                return mainBranchName;
                            }
                        };
                    }

                    @Override
                    public Optional<String> sshPassphrase() {
                        return Optional.empty();
                    }

                    @Override
                    public AutoSyncConfig autoSync() {
                        return new AutoSyncConfig() {
                            @Override
                            public boolean enabled() {
                                return false;
                            }

                            @Override
                            public int intervalSeconds() {
                                return 60;
                            }
                        };
                    }

                    @Override
                    public AutoPublishConfig autoPublish() {
                        return new AutoPublishConfig() {
                            @Override
                            public boolean enabled() {
                                return false;
                            }

                            @Override
                            public int intervalSeconds() {
                                return 300;
                            }
                        };
                    }

                    @Override
                    public CommitMessageConfig commitMessage() {
                        return () -> "Update content via Roq Editor";
                    }
                };
            }

            @Override
            public AiConfig ai() {
                return Optional::empty;
            }
        };
    }
}
