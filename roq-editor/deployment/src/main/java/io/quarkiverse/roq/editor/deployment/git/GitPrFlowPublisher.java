package io.quarkiverse.roq.editor.deployment.git;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.PushCommand;
import org.eclipse.jgit.api.TransportCommand;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.ReflogReader;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.RepositoryState;
import org.eclipse.jgit.lib.StoredConfig;
import org.eclipse.jgit.merge.MergeStrategy;
import org.eclipse.jgit.merge.Merger;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.revwalk.RevWalkUtils;
import org.eclipse.jgit.transport.CredentialsProvider;
import org.eclipse.jgit.transport.PushResult;
import org.eclipse.jgit.transport.RefLeaseSpec;
import org.eclipse.jgit.transport.RemoteRefUpdate;
import org.jboss.logging.Logger;

import io.quarkiverse.roq.editor.runtime.devui.RoqEditorConfig;
import io.quarkiverse.roq.editor.runtime.devui.RoqEditorConfig.SyncConfig.PrFlowConfig.CommitStrategy;
import io.quarkiverse.roq.editor.runtime.devui.git.GitSyncResult;

/**
 * Publish flow that routes edits through a content branch and a PR.
 */
public class GitPrFlowPublisher {

    private static final Logger LOG = Logger.getLogger(GitPrFlowPublisher.class);

    private static final String MSG_NOTHING_TO_PUBLISH = "Nothing to publish";
    private static final String MSG_PUSH_SUCCESS = "Changes pushed successfully";
    private static final String MSG_RESTORE_STASH_AFTER_SYNC = "Restoring local changes after sync.";

    private static final DateTimeFormatter BRANCH_TIMESTAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm");
    private static final Pattern PR_URL_PATTERN = Pattern.compile(
            "https?://\\S+?(?:pull/new/|pull-requests/new|merge_requests/new)\\S*");

    @FunctionalInterface
    public interface PullExecutor {
        GitSyncResult pull(Git git, Repository repository) throws Exception;
    }

    @FunctionalInterface
    public interface DirectPublisher {
        GitSyncResult publish(Git git, Repository repository, String commitMessage, List<String> filePaths) throws Exception;
    }

    private final RoqEditorConfig editorConfig;
    private final GitOperationHelper operationHelper;
    private final GitCredentialHelper credentialHelper;
    private final String configuredPassphrase;
    private final PullExecutor pullExecutor;
    private final DirectPublisher directPublisher;

    public GitPrFlowPublisher(RoqEditorConfig editorConfig, GitOperationHelper operationHelper,
            GitCredentialHelper credentialHelper, String configuredPassphrase,
            PullExecutor pullExecutor, DirectPublisher directPublisher) {
        this.editorConfig = editorConfig;
        this.operationHelper = operationHelper;
        this.credentialHelper = credentialHelper;
        this.configuredPassphrase = configuredPassphrase;
        this.pullExecutor = pullExecutor;
        this.directPublisher = directPublisher;
    }

    /**
     * Publishes the edits by routing on the current branch:
     * <ul>
     * <li>Main: create a content branch, commit, push and surface the PR link.</li>
     * <li>Content branch that is on the remote, or was never pushed: commit (or amend), merge the remote commits, push.</li>
     * <li>Content branch deleted on the remote after a merge: return to main and start a new cycle.</li>
     * <li>Content branch deleted on the remote without a merge: stop, so that its commits are not left behind.</li>
     * <li>Any other branch: fall back to direct publish.</li>
     * </ul>
     *
     * @param branchNameOverride name of the content branch to create, generated when blank
     */
    public GitSyncResult publish(Git git, Repository repository, String commitMessage, List<String> filePaths,
            String branchNameOverride) throws Exception {
        String mainBranch = resolveMainBranch(repository);
        String currentBranch = repository.getBranch();

        if (isContentBranch(repository)) {
            String remote = resolveRemote(repository, currentBranch, mainBranch);
            fetchAndPrune(git, repository, remote);
            if (!wasPushed(repository, currentBranch) || remoteHead(repository, remote, currentBranch) != null) {
                return publishOnContentBranch(git, repository, commitMessage, filePaths, currentBranch, mainBranch, remote);
            }
            if (!isMergedIntoMain(repository, currentBranch, mainBranch, remote)) {
                return failure(("Branch '%1$s' was deleted on the remote, but its changes are not in '%2$s'. Nothing was"
                        + " published and you are still on '%1$s'. Run 'git push -u %3$s %1$s' to restore the branch,"
                        + " or 'git switch %2$s' to leave it.").formatted(currentBranch, mainBranch, remote));
            }
            GitSyncResult switched = switchBackToMain(git, repository, mainBranch);
            if (!switched.success()) {
                return switched;
            }
            currentBranch = mainBranch;
        }

        if (currentBranch.equals(mainBranch)) {
            return startContentBranchCycle(git, repository, commitMessage, filePaths, branchNameOverride, mainBranch);
        }

        LOG.debugf("PR flow: '%s' is neither the main branch nor a content branch, publishing directly", currentBranch);
        return directPublisher.publish(git, repository, commitMessage, filePaths);
    }

    public boolean isContentBranch(Repository repository) throws IOException {
        String branch = repository.getBranch();
        return branch.startsWith(editorConfig.sync().prFlow().contentBranchPrefix())
                && !branch.equals(resolveMainBranch(repository));
    }

    /**
     * Returns the name to suggest for the content branch when the next publish can start one, null otherwise.
     */
    public String suggestBranchName(Repository repository) throws IOException {
        String mainBranch = resolveMainBranch(repository);
        if (repository.getRepositoryState() != RepositoryState.SAFE || !mainBranch.equals(repository.getBranch())) {
            return null;
        }
        return resolveNewBranchName(repository, null, resolveRemote(repository, mainBranch, mainBranch));
    }

    /**
     * Counts the commits of a content branch whose first push did not succeed. Such a branch has no remote ref to
     * compare with, so it would otherwise look synchronized.
     */
    public int countNeverPushedCommits(Repository repository) throws IOException {
        String branch = repository.getBranch();
        if (!isContentBranch(repository) || wasPushed(repository, branch)) {
            return 0;
        }
        String mainBranch = resolveMainBranch(repository);
        ObjectId mainHead = mainHead(repository, mainBranch, resolveRemote(repository, branch, mainBranch));
        return mainHead == null ? 0 : countCommitsBeyond(repository, repository.resolve("HEAD"), mainHead);
    }

    private GitSyncResult startContentBranchCycle(Git git, Repository repository, String commitMessage,
            List<String> filePaths, String branchNameOverride, String mainBranch) throws Exception {
        operationHelper.stageChanges(git, repository, filePaths);
        if (!operationHelper.hasStagedChanges(git) && repository.getRepositoryState() == RepositoryState.SAFE) {
            return nothingToPublish();
        }

        String remote = resolveRemote(repository, mainBranch, mainBranch);
        String newBranch = resolveNewBranchName(repository, branchNameOverride, remote);
        git.checkout().setCreateBranch(true).setName(newBranch).call();

        GitSyncResult stateResult = operationHelper.finalizeState(git, repository, commitMessage);
        if (stateResult != null) {
            return stateResult;
        }

        return pushContentBranch(git, repository, newBranch, remote);
    }

    private GitSyncResult publishOnContentBranch(Git git, Repository repository, String commitMessage,
            List<String> filePaths, String branchName, String mainBranch, String remote) throws Exception {
        operationHelper.stageChanges(git, repository, filePaths);

        if (operationHelper.hasStagedChanges(git) && canAmend(repository, branchName, mainBranch, remote)) {
            git.commit().setMessage(operationHelper.resolveCommitMessage(commitMessage)).setAmend(true).call();
        } else {
            GitSyncResult stateResult = operationHelper.finalizeState(git, repository, commitMessage);
            if (stateResult != null) {
                return stateResult;
            }
        }

        if (hasUnseenRemoteCommits(repository, branchName, remote)) {
            GitSyncResult pullResult = pullExecutor.pull(git, repository);
            if (!pullResult.success()) {
                return pullResult;
            }
        }

        if (repository.resolve("HEAD").equals(remoteHead(repository, remote, branchName))) {
            return nothingToPublish();
        }
        return pushContentBranch(git, repository, branchName, remote);
    }

    /**
     * Only the last commit of the user can be amended: never one that is on main, comes from someone else, or has
     * commits of someone else on top of it.
     */
    private boolean canAmend(Repository repository, String branchName, String mainBranch, String remote)
            throws IOException {
        if (editorConfig.sync().prFlow().commitStrategy() != CommitStrategy.AMEND
                || repository.getRepositoryState() != RepositoryState.SAFE
                || hasUnseenRemoteCommits(repository, branchName, remote)) {
            return false;
        }
        ObjectId head = repository.resolve("HEAD");
        ObjectId mainHead = mainHead(repository, mainBranch, remote);
        if (mainHead == null || countCommitsBeyond(repository, head, mainHead) == 0) {
            return false;
        }
        RevCommit commit = repository.parseCommit(head);
        return commit.getParentCount() == 1
                && commit.getAuthorIdent().getEmailAddress().equals(new PersonIdent(repository).getEmailAddress());
    }

    /**
     * Checks whether the remote branch has commits to merge before pushing. When amending, a remote head found in the
     * local reflog is a commit that was amended here since, which is safe to replace (same rule as
     * {@code git push --force-if-includes}).
     */
    private boolean hasUnseenRemoteCommits(Repository repository, String branchName, String remote) throws IOException {
        ObjectId remoteHead = remoteHead(repository, remote, branchName);
        if (remoteHead == null || isAncestor(repository, remoteHead, repository.resolve("HEAD"))) {
            return false;
        }
        if (editorConfig.sync().prFlow().commitStrategy() != CommitStrategy.AMEND) {
            return true;
        }
        ReflogReader reflog = repository.getRefDatabase().getReflogReader("refs/heads/" + branchName);
        return reflog == null
                || reflog.getReverseEntries().stream().noneMatch(entry -> remoteHead.equals(entry.getNewId()));
    }

    /**
     * Pushes the content branch and extracts the PR creation URL from the messages of the remote. A rewritten branch
     * is forced with a lease on the last fetched commit, so that a commit pushed in the meantime is never dropped.
     */
    private GitSyncResult pushContentBranch(Git git, Repository repository, String branchName, String remote)
            throws Exception {
        String ref = "refs/heads/" + branchName;
        PushCommand push = git.push().setRemote(remote).add(ref);
        ObjectId remoteHead = remoteHead(repository, remote, branchName);
        if (remoteHead != null && !isAncestor(repository, remoteHead, repository.resolve("HEAD"))) {
            push.setForce(true).setRefLeaseSpecs(new RefLeaseSpec(ref, remoteHead.name()));
        }

        String prUrl = null;
        for (PushResult pushResult : configureTransport(push, repository).call()) {
            for (RemoteRefUpdate update : pushResult.getRemoteUpdates()) {
                RemoteRefUpdate.Status updateStatus = update.getStatus();
                if (updateStatus != RemoteRefUpdate.Status.OK
                        && updateStatus != RemoteRefUpdate.Status.UP_TO_DATE) {
                    return failure("Push failed: " + updateStatus + " (" + update.getMessage() + ")");
                }
            }
            if (prUrl == null) {
                prUrl = extractPrCreationUrl(pushResult.getMessages());
            }
        }

        configureBranchTracking(repository, branchName, remote);
        return new GitSyncResult(true, MSG_PUSH_SUCCESS, false, Collections.emptyList(), false, prUrl, branchName);
    }

    private GitSyncResult switchBackToMain(Git git, Repository repository, String mainBranch) throws Exception {
        boolean wasDirty = !git.status().call().isClean();
        if (wasDirty) {
            git.stashCreate().setIncludeUntracked(true).call();
        }

        git.checkout().setName(mainBranch).call();

        GitSyncResult pullResult = pullExecutor.pull(git, repository);
        return wasDirty ? operationHelper.restoreStash(git, pullResult, MSG_RESTORE_STASH_AFTER_SYNC) : pullResult;
    }

    private void fetchAndPrune(Git git, Repository repository, String remote) {
        try {
            configureTransport(git.fetch().setRemote(remote).setRemoveDeletedRefs(true), repository).call();
        } catch (Exception e) {
            LOG.debug("Fetch+prune failed (will continue with cached refs): " + e.getMessage());
        }
    }

    /**
     * The tracking configuration of a content branch is written after its first successful push, which tells a branch
     * that was never pushed from one that was deleted on the remote.
     */
    private boolean wasPushed(Repository repository, String branchName) {
        return ("refs/heads/" + branchName).equals(repository.getConfig().getString("branch", branchName, "merge"));
    }

    private String resolveRemote(Repository repository, String branchName, String mainBranch) {
        return GitTransportHelper.resolveTrackingRemote(repository,
                wasPushed(repository, branchName) ? branchName : mainBranch);
    }

    private ObjectId remoteHead(Repository repository, String remote, String branchName) throws IOException {
        Ref ref = repository.exactRef("refs/remotes/" + remote + "/" + branchName);
        return ref == null ? null : ref.getObjectId();
    }

    private ObjectId mainHead(Repository repository, String mainBranch, String remote) throws IOException {
        ObjectId remoteHead = remoteHead(repository, remote, mainBranch);
        return remoteHead != null ? remoteHead : repository.resolve("refs/heads/" + mainBranch);
    }

    /**
     * Squash and rebase merges leave no common commit, so a branch also counts as merged when merging it again would
     * not change main.
     */
    private boolean isMergedIntoMain(Repository repository, String branchName, String mainBranch, String remote)
            throws IOException {
        ObjectId branchHead = repository.resolve("refs/heads/" + branchName);
        ObjectId mainHead = mainHead(repository, mainBranch, remote);
        if (mainHead == null) {
            return false;
        }
        if (isAncestor(repository, branchHead, mainHead)) {
            return true;
        }
        Merger merger = MergeStrategy.RECURSIVE.newMerger(repository, true);
        return merger.merge(mainHead, branchHead)
                && merger.getResultTreeId().equals(repository.parseCommit(mainHead).getTree());
    }

    private boolean isAncestor(Repository repository, ObjectId ancestor, ObjectId descendant) throws IOException {
        try (RevWalk walk = new RevWalk(repository)) {
            return walk.isMergedInto(walk.parseCommit(ancestor), walk.parseCommit(descendant));
        }
    }

    private int countCommitsBeyond(Repository repository, ObjectId head, ObjectId base) throws IOException {
        try (RevWalk walk = new RevWalk(repository)) {
            return RevWalkUtils.count(walk, walk.parseCommit(head), walk.parseCommit(base));
        }
    }

    private static GitSyncResult failure(String message) {
        return new GitSyncResult(false, message, false, Collections.emptyList(), false);
    }

    private static GitSyncResult nothingToPublish() {
        return new GitSyncResult(true, MSG_NOTHING_TO_PUBLISH, false, Collections.emptyList(), false);
    }

    private String resolveMainBranch(Repository repository) throws IOException {
        return editorConfig.sync().prFlow().mainBranch()
                .filter(b -> !b.isBlank())
                .orElseGet(() -> detectDefaultBranch(repository));
    }

    private String detectDefaultBranch(Repository repository) {
        try {
            Ref head = repository.findRef("refs/remotes/origin/HEAD");
            if (head != null && head.isSymbolic()) {
                String target = head.getTarget().getName();
                String prefix = "refs/remotes/origin/";
                if (target.startsWith(prefix)) {
                    return target.substring(prefix.length());
                }
            }
            if (repository.findRef("refs/heads/main") != null) {
                return "main";
            }
            if (repository.findRef("refs/heads/master") != null) {
                return "master";
            }
        } catch (IOException ignored) {
        }
        return "main";
    }

    private String resolveNewBranchName(Repository repository, String override, String remote) throws IOException {
        String prefix = editorConfig.sync().prFlow().contentBranchPrefix();
        String base;
        if (override != null && !override.isBlank()) {
            String sanitized = override.replaceAll("[^A-Za-z0-9._/-]", "-");
            base = sanitized.startsWith(prefix) ? sanitized : prefix + sanitized;
        } else {
            base = prefix + "update-" + LocalDateTime.now().format(BRANCH_TIMESTAMP);
        }

        String candidate = base;
        int suffix = 2;
        while (branchNameTaken(repository, candidate, remote)) {
            candidate = base + "-" + suffix++;
        }
        return candidate;
    }

    private boolean branchNameTaken(Repository repository, String name, String remote) throws IOException {
        return repository.findRef("refs/heads/" + name) != null
                || remoteHead(repository, remote, name) != null;
    }

    private void configureBranchTracking(Repository repository, String branchName, String remote) throws IOException {
        if (!wasPushed(repository, branchName)) {
            StoredConfig config = repository.getConfig();
            config.setString("branch", branchName, "remote", remote);
            config.setString("branch", branchName, "merge", "refs/heads/" + branchName);
            config.save();
        }
    }

    static String extractPrCreationUrl(String pushMessages) {
        if (pushMessages == null || pushMessages.isEmpty()) {
            return null;
        }
        Matcher matcher = PR_URL_PATTERN.matcher(pushMessages);
        return matcher.find() ? matcher.group() : null;
    }

    private <C extends TransportCommand<C, ?>> C configureTransport(C cmd, Repository repository) {
        cmd.setTransportConfigCallback(GitTransportHelper.createTransportCallback(configuredPassphrase));
        if (!GitTransportHelper.isSsh(repository)) {
            CredentialsProvider cp = credentialHelper.getCredentials(repository);
            if (cp != null) {
                cmd.setCredentialsProvider(cp);
            }
        }
        return cmd;
    }
}
