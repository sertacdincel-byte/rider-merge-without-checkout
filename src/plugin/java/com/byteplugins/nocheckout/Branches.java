package com.byteplugins.nocheckout;

import git4idea.GitBranch;
import git4idea.GitLocalBranch;
import git4idea.GitRemoteBranch;
import git4idea.repo.GitBranchTrackInfo;
import git4idea.repo.GitRepository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** How local branches and those on a server belong together. */
final class Branches {
    private Branches() {
    }

    /**
     * The branch on the server: itself, or the one of the same name. A local branch often tracks the branch it was made from;
     * that one is somebody else's business and must never be pushed to because of it.
     */
    static GitRemoteBranch remote(GitRepository repository, GitBranch branch) {
        if (branch instanceof GitRemoteBranch r) return r;
        if (branch == null) return null;
        GitBranchTrackInfo info = repository.getBranchTrackInfo(branch.getName());
        // The branch it tracked may be deleted; its name is then no longer among the remote ones.
        Collection<GitRemoteBranch> all = repository.getBranches().getRemoteBranches();
        if (info != null && info.getRemoteBranch().getNameForRemoteOperations().equals(branch.getName())) return all.contains(info.getRemoteBranch()) ? info.getRemoteBranch() : null;
        List<GitRemoteBranch> same = all.stream().filter(r -> r.getNameForRemoteOperations().equals(branch.getName())).toList();
        return same.size() == 1 ? same.getFirst() : null;
    }

    static Set<GitLocalBranch> locals(GitRepository repository, GitRemoteBranch remote) {
        Set<GitLocalBranch> found = new LinkedHashSet<>();
        for (GitLocalBranch local : repository.getBranches().getLocalBranches()) if (remote.equals(remote(repository, local))) found.add(local);
        return found;
    }

    /** What can be merged into {@code target}: the branch in use first, then the main ones, then by name. */
    static List<GitRemoteBranch> sources(GitRepository repository, GitRemoteBranch target) {
        GitRemoteBranch current = remote(repository, repository.getCurrentBranch());
        List<String> main = List.of("main", "master", "develop", "development");
        List<GitRemoteBranch> all = new ArrayList<>(repository.getBranches().getRemoteBranches());
        all.removeIf(b -> b.equals(target) || b.getNameForRemoteOperations().equals("HEAD"));
        all.sort(Comparator.comparing((GitRemoteBranch b) -> b.equals(current) ? -1 : main.contains(b.getNameForRemoteOperations()) ? main.indexOf(b.getNameForRemoteOperations()) : main.size())
                .thenComparing(GitRemoteBranch::getName, String.CASE_INSENSITIVE_ORDER));
        return all;
    }

    /** Without "origin/" while there is only one server. */
    static String label(GitRepository repository, GitRemoteBranch branch) {
        return repository.getRemotes().size() > 1 ? branch.getName() : branch.getNameForRemoteOperations();
    }
}
