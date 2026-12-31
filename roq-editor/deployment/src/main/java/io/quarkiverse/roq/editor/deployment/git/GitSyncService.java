package io.quarkiverse.roq.editor.deployment.git;

import java.util.List;

import io.quarkiverse.roq.editor.runtime.devui.RoqEditorConfig.SyncConfig.Mode;
import io.quarkiverse.roq.editor.runtime.devui.git.GitStatusInfo;
import io.quarkiverse.roq.editor.runtime.devui.git.GitSyncResult;

/**
 * Interface for Git synchronization operations in the Roq Editor.
 * This service provides methods to retrieve the repository status,
 * sync with remote, and publish local changes.
 */
public interface GitSyncService {

    /**
     * Retrieves the current status of the Git repository.
     *
     * @param skipFetch if true, skip network fetch and return status based on local tracking branches
     * @return an object containing detailed Git status information
     */
    GitStatusInfo getStatus(boolean skipFetch);

    /**
     * Synchronizes the local repository with the remote (git pull).
     * This may involve stashing local changes to ensure a clean sync.
     *
     * @return the result of the synchronization operation
     */
    GitSyncResult sync();

    /**
     * Pushes local commits to the remote repository.
     *
     * @return the result of the push operation
     */
    GitSyncResult push();

    /**
     * Publishes local changes by staging, committing, and pushing them.
     * If the local branch is behind, it will attempt a smart merge before pushing.
     *
     * @param message the commit message
     * @param filePaths (optional) list of files to publish
     * @return the result of the publish operation
     */
    default GitSyncResult publish(String message, List<String> filePaths) {
        return publish(message, filePaths, null, null);
    }

    /**
     * Publishes local changes to the current branch or through a pull request.
     *
     * @param requestedMode the choice of the user, only used when {@code editor.sync.mode} is {@link Mode#ASK}
     * @param branchNameOverride name of the content branch when the publish starts a pull request, generated when null
     */
    GitSyncResult publish(String message, List<String> filePaths, Mode requestedMode, String branchNameOverride);

    /**
     * Publishes local changes and then performs a full synchronization.
     *
     * @param message the commit message
     * @param filePaths (optional) list of files to publish
     * @return the combined result of publish and sync operations
     */
    default GitSyncResult publishAndSync(String message, List<String> filePaths) {
        return publishAndSync(message, filePaths, null, null);
    }

    /**
     * Same as {@link #publish(String, List, Mode, String)}, followed by a full synchronization.
     */
    GitSyncResult publishAndSync(String message, List<String> filePaths, Mode requestedMode, String branchNameOverride);
}
