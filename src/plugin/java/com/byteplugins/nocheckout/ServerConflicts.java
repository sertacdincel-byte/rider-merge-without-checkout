package com.byteplugins.nocheckout;

import com.byteplugins.nocheckout.core.Clash;
import com.byteplugins.nocheckout.core.Clashes;
import com.byteplugins.nocheckout.core.Git;
import com.byteplugins.nocheckout.core.GitException;
import com.byteplugins.nocheckout.core.Merges;
import git4idea.repo.GitRemote;
import git4idea.repo.GitRepository;

import java.util.List;
import java.util.Map;

/** The conflicts between two refs as they are on the server. Nothing but unreferenced git objects is written. */
public final class ServerConflicts {
    public record Found(String target, String source, List<Clash> clashes) {
    }

    private final GitRepository repository;
    private final GitRemote remote;
    private final Git git;

    public ServerConflicts(GitRepository repository, GitRemote remote) throws GitException {
        this.repository = repository;
        this.remote = remote;
        this.git = LocalGit.of(repository);
    }

    /** {@code known}: an earlier answer or null; it is given back while both refs stay where they were. */
    public Found find(String targetRef, String sourceRef, boolean quiet, Found known) throws GitException {
        new Merges(git).requireVersion();
        IdeServer server = new IdeServer(repository, remote, quiet);
        Map<String, String> tips = server.tips(targetRef, sourceRef);
        String target = tip(tips, targetRef), source = tip(tips, sourceRef);
        if (known != null && known.target().equals(target) && known.source().equals(source)) return known;
        if (missing(target) || missing(source)) server.fetchObjects(targetRef, sourceRef);
        if (missing(target) || missing(source)) throw new GitException("The branches changed on the server meanwhile. Try again.");
        return new Found(target, source, new Clashes(git).find(target, source));
    }

    public Clash.View view(Clash clash) throws GitException {
        return new Clashes(git).view(clash);
    }

    private static String tip(Map<String, String> tips, String ref) throws GitException {
        String tip = tips.get(ref);
        if (tip == null) throw new GitException(ref.replace("refs/heads/", "") + " does not exist on the server.");
        return tip;
    }

    private boolean missing(String commit) throws GitException {
        return git.run("cat-file", "-e", commit + "^{commit}").exit() != 0;
    }
}
