package com.byteplugins.nocheckout.core;

import com.byteplugins.nocheckout.core.Clash.Version;
import com.byteplugins.nocheckout.core.Clash.View;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Finds the conflicts of a merge to look at them, those that cannot be solved here included. Writes only unreferenced objects. */
public final class Clashes {
    private final Git git;

    public Clashes(Git git) {
        this.git = git;
    }

    public List<Clash> find(String target, String source) throws GitException {
        MergeTree merge = MergeTree.of(git, target, source);
        if (merge.clean()) return List.of();
        Collection<Draft> drafts = drafts(merge);
        if (drafts.isEmpty()) throw new GitException("git reports a conflict but does not say where.");
        List<Change> changes = changes(target, source);
        List<Clash> found = new ArrayList<>();
        for (Draft d : drafts) found.add(d.finish(changes));
        return List.copyOf(found);
    }

    public View view(Clash c) throws GitException {
        String obstacle = null, note = null;
        String[] texts = new String[3];
        Version[] versions = {c.base(), c.ours(), c.theirs()};
        for (int i = 0; i < versions.length; i++) {
            if (versions[i] == null) continue;
            if (versions[i].submodule()) return new View(null, null, null, "submodule", null);
            byte[] content = git.blob(versions[i].blob());
            String problem = Text.problem(content, true);
            if (Text.BINARY.equals(problem) || Text.LFS.equals(problem)) obstacle = problem;
            else if (problem != null) note = problem;
            texts[i] = Text.of(content).text().replace('\r', '\n');
        }
        if (obstacle != null) return new View(null, null, null, obstacle, null);
        if (texts[0] == null && texts[1] == null && texts[2] == null) return new View(null, null, null, c.reason(), null);
        return new View(texts[0], texts[1], texts[2], null, note);
    }

    /** The paths of one message belong together, such as the three names of a file that was renamed twice. */
    private static Collection<Draft> drafts(MergeTree merge) {
        Map<String, Draft> byPath = new LinkedHashMap<>();
        for (String path : merge.stages().keySet()) byPath.put(path, new Draft(path));
        for (MergeTree.Message m : merge.messages()) {
            if (m.paths().isEmpty()) continue;
            Draft d = byPath.computeIfAbsent(m.paths().getFirst(), Draft::new);
            if (!m.type().equals(MergeTree.CONTENTS)) d.reason = d.reason == null ? MergeTree.reason(m.type()) : d.reason;
            for (String path : m.paths()) {
                Draft other = byPath.put(path, d);
                if (other != null && other != d) {
                    d.names.addAll(other.names);
                    for (String name : other.names) byPath.put(name, d);
                }
                d.names.add(path);
            }
        }
        Set<Draft> all = new LinkedHashSet<>(byPath.values());
        for (Draft d : all) for (String name : d.names) d.take(merge.stages().get(name));
        return all;
    }

    private record Change(String before, String after, String old, String now) {
    }

    /** The files the target changed, as a pull request lists them, with renames. */
    private List<Change> changes(String target, String source) throws GitException {
        String[] f = git.text("diff-tree", "-r", "-z", "--raw", "--no-abbrev", "-M", git.text("merge-base", target, source).lines().findFirst().orElseThrow(), target).split("\0");
        List<Change> all = new ArrayList<>();
        for (int i = 0; i + 1 < f.length; i++) {
            String[] s = f[i].split(" ");
            String before = f[++i];
            all.add(new Change(before, s[4].startsWith("R") || s[4].startsWith("C") ? f[++i] : before, s[2], s[3]));
        }
        return all;
    }

    private static final class Draft {
        private final Set<String> names = new LinkedHashSet<>();
        private final Version[] versions = new Version[4];
        private String reason;

        private Draft(String path) {
            names.add(path);
        }

        private void take(MergeTree.Stage[] stages) {
            for (int i = 1; stages != null && i < stages.length; i++) if (versions[i] == null && stages[i] != null) versions[i] = new Version(stages[i].mode(), stages[i].blob());
        }

        private Clash finish(List<Change> changes) {
            Change listed = changes.stream().filter(c -> names.contains(c.after)).findFirst()
                    .or(() -> changes.stream().filter(c -> names.contains(c.before)).findFirst())
                    .or(() -> changes.stream().filter(this::same).findFirst()).orElse(null);
            String path = listed == null ? names.iterator().next() : listed.after;
            if (listed != null) names.addAll(List.of(listed.before, listed.after));
            String why = reason != null ? reason : versions[1] == null ? "added on both sides" : "changed on both sides";
            return new Clash(path, Set.copyOf(names), why, versions[1], versions[2], versions[3]);
        }

        /** The source renamed the file, so only the contents tell which one it is in the target. */
        private boolean same(Change c) {
            return versions[2] != null && c.now.equals(versions[2].blob()) && (versions[1] == null || c.old.equals(versions[1].blob()));
        }
    }
}
