package io.quarkiverse.roq.editor.runtime.devui.git;

import java.util.List;

/**
 * Information about the Git repository status.
 * <p>
 * {@code newBranchName} is the name to suggest for the content branch when the next publish can start a pull request,
 * null otherwise.
 */
public record GitStatusInfo(
        boolean upToDate,
        boolean hasUnpublished,
        boolean hasRemoteChanges,
        String branch,
        int ahead,
        int behind,
        List<String> pendingFiles,
        boolean authFailed,
        boolean hasConflicts,
        String repositoryState,
        List<String> conflictFiles,
        boolean isSsh,
        String newBranchName) {

    public GitStatusInfo(boolean upToDate, boolean hasUnpublished, boolean hasRemoteChanges, String branch, int ahead,
            int behind, List<String> pendingFiles, boolean authFailed, boolean hasConflicts, String repositoryState,
            List<String> conflictFiles, boolean isSsh) {
        this(upToDate, hasUnpublished, hasRemoteChanges, branch, ahead, behind, pendingFiles, authFailed, hasConflicts,
                repositoryState, conflictFiles, isSsh, null);
    }
}
