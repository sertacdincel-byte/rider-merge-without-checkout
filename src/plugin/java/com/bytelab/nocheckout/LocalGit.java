package com.bytelab.nocheckout;

import com.bytelab.nocheckout.core.Git;
import com.bytelab.nocheckout.core.GitException;
import git4idea.config.GitExecutable;
import git4idea.config.GitExecutableManager;
import git4idea.repo.GitRepository;

/** The git Rider is set to use, for commands that stay on this computer. */
final class LocalGit {
    private LocalGit() {
    }

    static Git of(GitRepository repository) throws GitException {
        GitExecutable git = GitExecutableManager.getInstance().getExecutable(repository.getProject());
        if (!(git instanceof GitExecutable.Local)) throw new GitException("This only works with a git installed on this computer, not with " + git + ".");
        return new Git(git.getExePath(), repository.getRoot().toNioPath());
    }
}
