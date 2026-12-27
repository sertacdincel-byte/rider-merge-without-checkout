package com.bytelab.nocheckout;

import com.bytelab.nocheckout.core.GitException;
import com.bytelab.nocheckout.core.Push;
import com.intellij.openapi.progress.ProcessCanceledException;
import git4idea.commands.Git;
import git4idea.commands.GitCommand;
import git4idea.commands.GitCommandResult;
import git4idea.commands.GitLineHandler;
import git4idea.repo.GitRemote;
import git4idea.repo.GitRepository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Talks to the server through Rider's git, which asks for passwords and shows the commands in its console. */
final class IdeServer implements Push.Server {
    private final GitRepository repository;
    private final GitRemote remote;

    IdeServer(GitRepository repository, GitRemote remote) {
        this.repository = repository;
        this.remote = remote;
    }

    private GitCommandResult run(GitCommand command, Collection<String> urls, String... args) {
        GitLineHandler h = new GitLineHandler(repository.getProject(), repository.getRoot(), command);
        h.setUrls(urls);
        h.addParameters(args);
        GitCommandResult r = Git.getInstance().runCommand(h);
        com.intellij.openapi.progress.ProgressManager.checkCanceled();
        return r;
    }

    private static String error(GitCommandResult r) {
        List<String> lines = new ArrayList<>(r.getErrorOutput());
        // Where --porcelain says which branch was refused, and why.
        r.getOutput().stream().filter(l -> l.startsWith("!")).forEach(lines::add);
        String s = String.join("\n", lines).strip();
        return s.isEmpty() ? "git ended with " + r.getExitCode() + " and said nothing." : s;
    }

    void fetch(String branch) throws GitException {
        GitCommandResult r = run(GitCommand.FETCH, remote.getUrls(), "--no-tags", remote.getName(), "refs/heads/" + branch);
        if (!r.success()) throw new GitException(error(r));
    }

    @Override
    public String tip(String branch) throws GitException {
        GitCommandResult r = run(GitCommand.LS_REMOTE, remote.getUrls(), remote.getName(), "refs/heads/" + branch);
        if (!r.success()) throw new GitException(error(r));
        for (String line : r.getOutput()) if (line.endsWith("\trefs/heads/" + branch)) return line.substring(0, line.indexOf('\t'));
        return null;
    }

    @Override
    public String push(String commit, String branch) throws ProcessCanceledException {
        GitCommandResult r = run(GitCommand.PUSH, remote.getPushUrls().isEmpty() ? remote.getUrls() : remote.getPushUrls(), "--porcelain", "--no-follow-tags", remote.getName(), commit + ":refs/heads/" + branch);
        return r.success() ? null : error(r);
    }
}
