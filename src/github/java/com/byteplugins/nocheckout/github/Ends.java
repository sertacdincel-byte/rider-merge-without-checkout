package com.byteplugins.nocheckout.github;

import com.intellij.openapi.util.text.StringUtil;
import git4idea.GitRemoteBranch;
import git4idea.GitStandardRemoteBranch;
import git4idea.remote.GitRemoteUrlCoordinates;
import git4idea.remote.hosting.GitHostingUrlUtil;
import git4idea.remote.hosting.GitRemoteBranchesUtil;
import git4idea.remote.hosting.HostedGitRepositoryRemote;
import git4idea.repo.GitRemote;
import org.jetbrains.plugins.github.api.GHRepositoryPath;
import org.jetbrains.plugins.github.api.data.GHRepository;
import org.jetbrains.plugins.github.api.data.pullrequest.GHPullRequest;
import org.jetbrains.plugins.github.pullrequest.ui.details.model.GHPRBranchesViewModel;

import java.net.URI;

/**
 * The two branches of a pull request. {@code head} is the one the pull request comes from: it receives the merge and the push. Or {@code problem}: why they are not known for certain.
 */
public record Ends(GitRemoteBranch head, GitRemoteBranch base, String problem) {
    /** {@code here} and {@code path}: the remote whose pull requests Rider shows, and its repository on GitHub. */
    public static Ends of(GHPullRequest pr, GitRemoteUrlCoordinates here, GHRepositoryPath path) {
        if (pr.getHeadRepository() == null) return problem("The repository this pull request comes from no longer exists.");
        if (pr.getBaseRepository() == null) return problem("GitHub did not say which repository this pull request goes to.");
        GHPRBranchesViewModel.Companion descriptors = GHPRBranchesViewModel.Companion;
        GitRemote head = remote(pr.getHeadRepository(), descriptors.getHeadRemoteDescriptor(pr, here), here, path);
        if (head == null) return problem("This pull request comes from " + pr.getHeadRepository().getNameWithOwner() + ", which is not a remote of this project.\nAdd it under Git > Manage Remotes first.");
        GitRemote base = remote(pr.getBaseRepository(), descriptors.getBaseRemoteDescriptor(pr, here), here, path);
        if (base == null) return problem("This pull request goes to " + pr.getBaseRepository().getNameWithOwner() + ", which is not a remote of this project.");
        // Not looked up by name: a branch nobody fetched yet is unknown here, and a fork may have one of the same name.
        return new Ends(new GitStandardRemoteBranch(head, pr.getHeadRefName()), new GitStandardRemoteBranch(base, pr.getBaseRefName()), null);
    }

    /** The branch of a pull request, with its owner when it comes from a fork. */
    static String label(GHPullRequest pr) {
        GHRepository from = pr.getHeadRepository(), to = pr.getBaseRepository();
        boolean fork = from != null && to != null && !from.getNameWithOwner().equalsIgnoreCase(to.getNameWithOwner());
        return fork ? from.getOwner().getLogin() + ":" + pr.getHeadRefName() : pr.getHeadRefName();
    }

    private static Ends problem(String why) {
        return new Ends(null, null, why);
    }

    private static GitRemote remote(GHRepository repository, HostedGitRepositoryRemote descriptor, GitRemoteUrlCoordinates here, GHRepositoryPath path) {
        if (repository.getNameWithOwner().equalsIgnoreCase(path.getOwner() + "/" + path.getRepository())) return here.getRemote();
        GitRemote found = descriptor == null ? null : GitRemoteBranchesUtil.INSTANCE.findRemote(here.getRepository(), descriptor);
        // It is content with an address that ends the same, such as xteam/game for team/game.
        URI uri = found == null || found.getFirstUrl() == null ? null : GitHostingUrlUtil.getUriFromRemoteUrl(found.getFirstUrl());
        String at = uri == null || uri.getPath() == null ? "" : StringUtil.trimEnd(StringUtil.trimEnd(StringUtil.trimStart(uri.getPath(), "/"), "/"), ".git");
        return at.equalsIgnoreCase(repository.getNameWithOwner()) ? found : null;
    }
}
