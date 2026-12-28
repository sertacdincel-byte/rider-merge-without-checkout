package com.byteplugins.nocheckout;

import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.Project;
import git4idea.GitBranch;
import git4idea.GitLocalBranch;
import git4idea.GitRemoteBranch;
import git4idea.GitWorkingTree;
import git4idea.actions.branch.GitSingleBranchAction;
import git4idea.repo.GitBranchTrackInfo;
import git4idea.repo.GitRepository;

import java.util.List;

/** In the menu of a branch, wherever Rider shows one: that branch receives the merge. */
public final class MergeIntoAction extends GitSingleBranchAction {
    @Override
    protected boolean isEnabledForRef(GitBranch branch, List<? extends GitRepository> repositories) {
        return repositories.size() == 1 && super.isEnabledForRef(branch, repositories);
    }

    @Override
    public void updateIfEnabledAndVisible(AnActionEvent e, Project project, List<? extends GitRepository> repositories, GitBranch branch) {
        String why = obstacle(repositories.getFirst(), branch);
        e.getPresentation().setEnabled(why == null);
        e.getPresentation().setDescription(why == null ? "Merge another branch into " + branch.getName() + " and push it, without checking it out" : why);
    }

    /** What is known without asking git; {@link MergeFlow} asks again. */
    private static String obstacle(GitRepository repository, GitBranch branch) {
        GitRemoteBranch remote = Branches.remote(repository, branch);
        if (remote == null) {
            GitBranchTrackInfo followed = repository.getBranchTrackInfo(branch.getName());
            return branch.getName() + " is not on a server" + (followed == null ? "" : ". It follows " + followed.getRemoteBranch().getName() + "; right-click that branch to merge into it");
        }
        for (GitLocalBranch local : Branches.locals(repository, remote)) {
            if (local.equals(repository.getCurrentBranch())) return local.getName() + " is checked out: use the normal merge";
            for (GitWorkingTree tree : repository.getWorkingTreeHolder().getWorkingTrees())
                if (tree.getCurrentBranch() != null && tree.getCurrentBranch().getName().equals(local.getName())) return local.getName() + " is checked out in " + tree.getPath().getPath();
        }
        return null;
    }

    @Override
    public void actionPerformed(AnActionEvent e, Project project, List<? extends GitRepository> repositories, GitBranch branch) {
        GitRemoteBranch target = Branches.remote(repositories.getFirst(), branch);
        if (target != null) MergeFlow.start(project, repositories.getFirst(), target);
    }
}
