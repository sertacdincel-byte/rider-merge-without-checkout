package com.byteplugins.nocheckout;

import com.byteplugins.nocheckout.core.GitException;
import com.byteplugins.nocheckout.core.Push;
import com.intellij.openapi.progress.ProcessCanceledException;
import git4idea.commands.Git;
import git4idea.commands.GitCommand;
import git4idea.commands.GitCommandResult;
import git4idea.commands.GitLineHandler;
import git4idea.repo.GitRemote;
import git4idea.repo.GitRepository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Talks to the server through Rider's git, which asks for passwords and shows the commands in its console. */
final class IdeServer implements Push.Server {
    private final GitRepository repository;
    private final GitRemote remote;
    private final boolean quiet;

    IdeServer(GitRepository repository, GitRemote remote) {
        this(repository, remote, false);
    }

    /** {@code quiet}: stays out of the console. */
    IdeServer(GitRepository repository, GitRemote remote, boolean quiet) {
        this.repository = repository;
        this.remote = remote;
        this.quiet = quiet;
    }

    private GitCommandResult run(GitCommand command, Collection<String> urls, String... args) {
        GitLineHandler h = new GitLineHandler(repository.getProject(), repository.getRoot(), command);
        h.setUrls(urls);
        h.addParameters(args);
        h.setSilent(quiet);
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

    private static GitException failure(GitCommandResult r) {
        return r.isAuthenticationFailed() ? new LoginException(error(r)) : new GitException(error(r));
    }

    void fetch(String branch) throws GitException {
        GitCommandResult r = run(GitCommand.FETCH, remote.getUrls(), "--no-tags", remote.getName(), "refs/heads/" + branch);
        if (!r.success()) throw new GitException(error(r));
    }

    /** Brings the commits of these refs, while no branch here moves, not even one of the server. */
    void fetchObjects(String... refs) throws GitException {
        List<String> args = new ArrayList<>(List.of("--no-tags", "--no-write-fetch-head", "--no-recurse-submodules", "--refmap=", remote.getName()));
        args.addAll(List.of(refs));
        GitCommandResult r = run(GitCommand.FETCH, remote.getUrls(), args.toArray(String[]::new));
        if (!r.success()) throw failure(r);
    }

    Map<String, String> tips(String... refs) throws GitException {
        List<String> args = new ArrayList<>(List.of(remote.getName()));
        args.addAll(List.of(refs));
        GitCommandResult r = run(GitCommand.LS_REMOTE, remote.getUrls(), args.toArray(String[]::new));
        if (!r.success()) throw failure(r);
        Map<String, String> found = new HashMap<>();
        for (String line : r.getOutput()) {
            int tab = line.indexOf('\t');
            if (tab > 0) found.put(line.substring(tab + 1), line.substring(0, tab));
        }
        return found;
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
