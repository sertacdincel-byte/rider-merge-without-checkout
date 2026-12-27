package com.bytelab.nocheckout.core;

import com.bytelab.nocheckout.core.Preview.Blocker;
import com.bytelab.nocheckout.core.Preview.Conflict;
import com.bytelab.nocheckout.core.Preview.Kind;
import com.bytelab.nocheckout.core.Preview.Resolution;
import com.bytelab.nocheckout.core.Preview.Sides;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Merges two commits inside the object database: neither the working tree nor the index nor a branch is touched. */
public final class Merges {
    private final Git git;

    public Merges(Git git) {
        this.git = git;
    }

    /** {@code git merge-tree --write-tree} came with 2.38. */
    public void requireVersion() throws GitException {
        String v = git.text("version");
        Matcher m = Pattern.compile("(\\d+)\\.(\\d+)").matcher(v);
        if (!m.find()) throw new GitException("Unknown git version: " + v);
        int major = Integer.parseInt(m.group(1)), minor = Integer.parseInt(m.group(2));
        if (major < 2 || major == 2 && minor < 38) throw new GitException("Git 2.38 or later is needed, this is " + v.replace("git version ", "") + ".");
    }

    public String commit(String ref) throws GitException {
        Git.Result r = git.run("rev-parse", "--verify", "--quiet", ref + "^{commit}");
        if (r.exit() != 0) throw new GitException(ref + " does not exist.");
        return r.text().strip();
    }

    public boolean ancestor(String a, String b) throws GitException {
        Git.Result r = git.run("merge-base", "--is-ancestor", a, b);
        if (r.exit() > 1) Git.checked(r, "merge-base");
        return r.exit() == 0;
    }

    /** How many commits {@code of} has that {@code without} lacks. */
    public int commits(String without, String of) throws GitException {
        return Integer.parseInt(git.text("rev-list", "--count", without + ".." + of));
    }

    /** The folder in which a branch is checked out, or null. */
    public String checkedOut(String branch) throws GitException {
        String path = null;
        for (String line : git.text("worktree", "list", "--porcelain").lines().toList()) {
            if (line.startsWith("worktree ")) path = line.substring(9);
            if (line.equals("branch refs/heads/" + branch)) return path;
        }
        return null;
    }

    public Preview preview(String target, String source) throws GitException {
        if (ancestor(source, target)) return new Preview(Kind.UP_TO_DATE, target, source, null, List.of(), List.of(), 0, 0);
        int commits = commits(target, source);
        if (ancestor(target, source)) return new Preview(Kind.FAST_FORWARD, target, source, null, List.of(), List.of(), commits, changed(target, source).size());

        Git.Result r = git.run("merge-tree", "--write-tree", "-z", "--messages", target, source);
        if (r.exit() != 0 && r.exit() != 1) Git.checked(r, "merge-tree");
        Parsed p = parse(r.text());
        List<Conflict> conflicts = new ArrayList<>();
        Map<String, String> blocked = new LinkedHashMap<>();
        // Only what is known to be a plain conflict between two texts is offered; everything else stops the merge.
        for (Map.Entry<String, String> e : p.conflicts.entrySet()) if (!e.getValue().equals(CONTENTS)) blocked.put(e.getKey(), reason(e.getValue()));
        for (Map.Entry<String, Stage[]> e : p.stages.entrySet()) {
            String path = e.getKey();
            Stage base = e.getValue()[1], ours = e.getValue()[2], theirs = e.getValue()[3];
            if (blocked.containsKey(path)) continue;
            String why = p.related.get(path);
            if (why == null) why = !CONTENTS.equals(p.conflicts.get(path)) ? "unknown kind of conflict" : base == null && ours != null && theirs != null ? "added on both sides"
                    : base == null || ours == null || theirs == null ? "missing on one side" : null;
            for (Stage s : e.getValue()) if (why == null && s != null && !s.mode.startsWith("100")) why = s.mode.equals("160000") ? "submodule" : "symbolic link";
            if (why == null) why = Text.problem(git.blob(ours.blob), true);
            if (why == null) why = Text.problem(git.blob(theirs.blob), false);
            if (why == null) why = Text.problem(git.blob(base.blob), false);
            if (why != null) blocked.put(path, why);
            else conflicts.add(new Conflict(path, base.mode.equals(ours.mode) ? theirs.mode : ours.mode, base.blob, ours.blob, theirs.blob));
        }
        if (r.exit() == 1 && blocked.isEmpty() && conflicts.isEmpty()) throw new GitException("git reports a conflict but does not say where:\n" + String.join("\n", p.conflicts.values()));
        for (String path : p.conflicts.keySet())
            if (!blocked.containsKey(path) && conflicts.stream().noneMatch(c -> c.path().equals(path))) blocked.put(path, "unknown kind of conflict");
        List<Blocker> blockers = blocked.entrySet().stream().map(e -> new Blocker(e.getKey(), e.getValue())).toList();
        List<String> changed = new ArrayList<>(changed(target, p.tree));
        changed.removeAll(p.stages.keySet());
        return new Preview(!blockers.isEmpty() ? Kind.UNSUPPORTED : !conflicts.isEmpty() ? Kind.CONFLICTS : Kind.CLEAN, target, source, p.tree, List.copyOf(conflicts), blockers, commits, changed.size());
    }

    private List<String> changed(String from, String to) throws GitException {
        return git.text("diff-tree", "-r", "-z", "--name-only", "--no-renames", from, to).transform(s -> s.isEmpty() ? List.<String>of() : List.of(s.split("\0")));
    }

    public Sides sides(Conflict c) throws GitException {
        return new Sides(Text.of(git.blob(c.base())), Text.of(git.blob(c.ours())), Text.of(git.blob(c.theirs())));
    }

    /** Writes what has to be pushed: the source itself for a fast-forward, else a new merge commit that no branch points to yet. */
    public String write(Preview p, Collection<Resolution> resolutions, String message) throws GitException {
        if (p.kind() == Kind.FAST_FORWARD) return p.source();
        if (p.kind() != Kind.CLEAN && p.kind() != Kind.CONFLICTS) throw new GitException("Nothing to commit.");
        Map<Conflict, byte[]> decided = new HashMap<>();
        for (Resolution r : resolutions) decided.put(r.conflict(), r.content());
        for (Conflict c : p.conflicts()) if (!decided.containsKey(c)) throw new GitException(c.path() + " is still in conflict.");
        if (message.isBlank()) throw new GitException("The commit message is empty.");
        String tree = p.conflicts().isEmpty() ? p.tree() : tree(p, decided);
        List<String> args = new ArrayList<>(List.of("commit-tree", tree, "-p", p.target(), "-p", p.source(), "-F", "-"));
        // commit-tree leaves this setting to its caller.
        if (git.run("config", "--type=bool", "--get", "commit.gpgsign").text().strip().equals("true")) args.add("-S");
        String[] a = args.toArray(String[]::new);
        return Git.checked(git.run((message.strip() + "\n").getBytes(StandardCharsets.UTF_8), Map.of(), a), a).text().strip();
    }

    private String tree(Preview p, Map<Conflict, byte[]> decided) throws GitException {
        Path dir = null;
        try {
            dir = Files.createTempDirectory("merge-without-checkout");
            Map<String, String> env = Map.of("GIT_INDEX_FILE", dir.resolve("index").toString());
            byte[] none = new byte[0];
            // A split index would leave a file beside the real one.
            Git.checked(git.run(none, env, "-c", "core.splitIndex=false", "read-tree", p.tree()), "read-tree");
            StringBuilder lines = new StringBuilder();
            for (Conflict c : p.conflicts()) {
                String blob = Git.checked(git.run(decided.get(c), Map.of(), "hash-object", "-w", "--stdin"), "hash-object").text().strip();
                lines.append(c.mode()).append(' ').append(blob).append('\t').append(c.path()).append('\0');
            }
            Git.checked(git.run(lines.toString().getBytes(StandardCharsets.UTF_8), env, "-c", "core.splitIndex=false", "update-index", "-z", "--index-info"), "update-index");
            return Git.checked(git.run(none, env, "write-tree"), "write-tree").text().strip();
        } catch (IOException e) {
            throw new GitException("No temporary folder: " + e.getMessage(), e);
        } finally {
            if (dir != null) try {
                for (String f : List.of("index", "index.lock")) Files.deleteIfExists(dir.resolve(f));
                Files.deleteIfExists(dir);
            } catch (IOException e) {
                // Only a file in the temp folder.
            }
        }
    }

    /** Moves a local branch forward to a pushed commit. False when that is not a plain step forward, or git refuses, as it does for a branch in use. */
    public boolean advance(String branch, String commit) throws GitException {
        String ref = "refs/heads/" + branch;
        if (checkedOut(branch) != null || !ancestor(ref, commit)) return false;
        return git.run("branch", "--no-track", "-f", branch, commit).exit() == 0;
    }

    private static final String CONTENTS = "CONFLICT (contents)";

    private record Stage(String mode, String blob) {
    }

    /** {@code conflicts}: the first path of each message, with the worst type; {@code related}: why the other paths of a message are blocked. */
    private record Parsed(String tree, Map<String, Stage[]> stages, Map<String, String> conflicts, Map<String, String> related) {
    }

    /** The format of {@code merge-tree -z}: the tree, "mode blob stage TAB path" for each stage, an empty field, then messages of count, paths, type and text. */
    private static Parsed parse(String out) throws GitException {
        String[] f = out.split("\0", -1);
        Parsed p = new Parsed(f[0].strip(), new LinkedHashMap<>(), new LinkedHashMap<>(), new HashMap<>());
        try {
            int i = 1;
            for (; i < f.length && !f[i].isEmpty(); i++) {
                int tab = f[i].indexOf('\t');
                String[] s = f[i].substring(0, tab).split(" ");
                p.stages.computeIfAbsent(f[i].substring(tab + 1), k -> new Stage[4])[Integer.parseInt(s[2])] = new Stage(s[0], s[1]);
            }
            for (i++; i < f.length && !f[i].isBlank(); ) {
                int n = Integer.parseInt(f[i++].strip());
                List<String> paths = List.of(f).subList(i, i + n);
                String type = f[i + n];
                i += n + 2;
                if (!type.startsWith("CONFLICT") && !type.startsWith("ERROR")) continue;
                String first = paths.isEmpty() ? "" : paths.getFirst();
                p.conflicts.merge(first, type, (a, b) -> a.equals(CONTENTS) ? b : a);
                if (!type.equals(CONTENTS)) for (String other : paths) p.related.putIfAbsent(other, reason(type));
            }
        } catch (RuntimeException e) {
            throw new GitException("The answer of git merge-tree could not be read.", e);
        }
        return p;
    }

    private static String reason(String type) {
        String t = type.replaceAll("^\\w+ \\(?|\\)$", "");
        if (t.startsWith("binary")) return "binary file";
        if (t.contains("submodule")) return "submodule";
        if (t.equals("modify/delete")) return "deleted on one side, changed on the other";
        if (t.contains("rename")) return "renamed or moved differently (" + t + ")";
        return t;
    }
}
