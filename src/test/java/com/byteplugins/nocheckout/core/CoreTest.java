package com.byteplugins.nocheckout.core;

import com.byteplugins.nocheckout.core.Preview.Conflict;
import com.byteplugins.nocheckout.core.Preview.Kind;
import com.byteplugins.nocheckout.core.Preview.Resolution;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Merges in throwaway repositories. Run by build.ps1; needs no test library, only git. */
public final class CoreTest {
    private final Path dir;
    private final List<String> failures = new ArrayList<>();
    private int checks;
    private Path work;
    private Git git;
    private Merges merges;

    private interface Scenario {
        void run(CoreTest t) throws Exception;
    }

    private CoreTest(Path dir) {
        this.dir = dir;
    }

    public static void main(String[] args) throws Exception {
        Map<String, Scenario> all = new TreeMap<>(Map.of(
                "conflict", CoreTest::conflict, "simple kinds", CoreTest::simpleKinds, "unsupported", CoreTest::unsupported, "unsupported alone", CoreTest::unsupportedAlone,
                "text", CoreTest::text, "renamed", CoreTest::renamed, "push", CoreTest::push, "local branch", CoreTest::localBranch, "again", CoreTest::again, "history", CoreTest::history));
        all.putAll(Map.of("look", CoreTest::look, "look at names", CoreTest::lookAtNames));
        Path temp = Files.createTempDirectory("nocheckout-test");
        int failed = 0, checks = 0;
        try (ExecutorService pool = Executors.newFixedThreadPool(5)) {
            Map<String, Future<CoreTest>> running = new TreeMap<>();
            for (Map.Entry<String, Scenario> e : all.entrySet()) running.put(e.getKey(), pool.submit((Callable<CoreTest>) () -> {
                CoreTest t = new CoreTest(Files.createDirectory(temp.resolve(e.getKey().replace(' ', '-'))));
                t.repository();
                e.getValue().run(t);
                return t;
            }));
            for (Map.Entry<String, Future<CoreTest>> e : running.entrySet()) {
                try {
                    CoreTest t = e.getValue().get();
                    checks += t.checks;
                    failed += t.failures.size();
                    t.failures.forEach(f -> System.out.println("FAILED " + e.getKey() + ": " + f));
                } catch (java.util.concurrent.ExecutionException x) {
                    failed++;
                    System.out.println("FAILED " + e.getKey());
                    x.getCause().printStackTrace(System.out);
                }
            }
        }
        try (var files = Files.walk(temp)) {
            for (Path p : files.sorted(Comparator.reverseOrder()).toList()) {
                p.toFile().setWritable(true);
                Files.deleteIfExists(p);
            }
        }
        System.out.println(failed == 0 ? checks + " core checks passed" : failed + " of " + checks + " core checks FAILED");
        if (failed > 0) System.exit(1);
    }

    private void check(boolean ok, String what) {
        checks++;
        if (!ok) failures.add(what);
    }

    private void equal(Object actual, Object expected, String what) {
        check(expected == null ? actual == null : expected.equals(actual), what + ": expected <" + expected + ">, got <" + actual + ">");
    }

    // A server, a clone "work" on branch main, and a branch "feature" that is never checked out by the code under test.

    private void repository() throws Exception {
        work = dir.resolve("work");
        raw(dir, "init", "-q", "--bare", "-b", "main", "server.git");
        raw(dir, "init", "-q", "-b", "main", "work");
        for (String[] c : new String[][]{{"user.name", "Test Şahıs"}, {"user.email", "t@example.com"}, {"core.autocrlf", "false"}, {"commit.gpgsign", "false"}, {"core.hooksPath", "none"}}) git("config", c[0], c[1]);
        git("remote", "add", "origin", "../server.git");
        git = new Git("git", work);
        merges = new Merges(git);
    }

    private static String raw(Path in, String... args) throws Exception {
        List<String> c = new ArrayList<>(List.of("git"));
        c.addAll(List.of(args));
        Process p = new ProcessBuilder(c).directory(in.toFile()).redirectErrorStream(true).start();
        p.getOutputStream().close();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0) throw new IOException(String.join(" ", c) + "\n" + out);
        return out.stripTrailing();
    }

    private String git(String... args) throws Exception {
        return raw(work, args);
    }

    private void write(String file, String content) throws IOException {
        Path p = work.resolve(file);
        Files.createDirectories(p.getParent());
        Files.write(p, content.getBytes(StandardCharsets.UTF_8));
    }

    private void commit(String message) throws Exception {
        git("add", "-A");
        git("commit", "-q", "--allow-empty", "-m", message);
    }

    private interface Edit {
        void run() throws Exception;
    }

    /** base on both, then one edit each; ends on main with everything pushed. */
    private void diverge(Edit base, Edit feature, Edit main) throws Exception {
        base.run();
        commit("base");
        git("switch", "-q", "-c", "feature");
        feature.run();
        commit("on feature");
        git("switch", "-q", "main");
        main.run();
        commit("on main");
        git("push", "-q", "-u", "origin", "main", "feature");
    }

    private Preview preview() throws Exception {
        return merges.preview(merges.commit("refs/remotes/origin/feature"), merges.commit("refs/remotes/origin/main"));
    }

    private Resolution resolve(Conflict c, String text) throws Exception {
        return new Resolution(c, merges.sides(c).result(text));
    }

    private String content(String commit, String path) throws Exception {
        return new String(git.blob(git("rev-parse", commit + ":" + path)), StandardCharsets.UTF_8);
    }

    /** Everything a checkout or a careless command would change. */
    private String state() throws Exception {
        StringBuilder s = new StringBuilder(git("for-each-ref") + "\n" + git("symbolic-ref", "HEAD") + "\n" + git("--no-optional-locks", "status", "--porcelain") + "\n");
        try (var files = Files.walk(work)) {
            for (Path p : files.filter(Files::isRegularFile).sorted().toList()) {
                String rel = work.relativize(p).toString().replace('\\', '/');
                if (!rel.startsWith(".git/objects/")) s.append(rel).append(' ').append(Files.getLastModifiedTime(p)).append(' ').append(Files.size(p)).append('\n');
            }
        }
        return s.toString();
    }

    private void conflict() throws Exception {
        String ş = "Klasör ğış/Oyuncu Adı.cs";
        diverge(() -> {
            write(ş, "a\nb\nc\n");
            write("both.txt", "1\n2\n3\n4\n5\n6\n7\n8\n9\n");
            write("Main.unity", "x: 1\n");
            write("untouched.txt", "u\n");
        }, () -> {
            write(ş, "a\nfeature\nc\n");
            write("both.txt", "one\n2\n3\n4\n5\n6\n7\n8\n9\n");
            write("Main.unity", "x: 2\n");
        }, () -> {
            write(ş, "a\nmain\nc\n");
            write("both.txt", "1\n2\n3\n4\n5\n6\n7\n8\nnine\n");
            write("Main.unity", "x: 3\n");
            write("new.txt", "n\n");
        });
        write("untouched.txt", "edited and not committed\n");
        git("status");
        String before = state();
        Preview p = preview();
        equal(p.kind(), Kind.CONFLICTS, "kind");
        equal(p.conflicts().stream().map(Conflict::path).sorted().toList(), List.of(ş, "Main.unity").stream().sorted().toList(), "conflicts");
        equal(p.files(), 2, "files without a conflict");
        equal(p.commits(), 1, "commits");
        Conflict cs = p.conflicts().stream().filter(c -> c.path().equals(ş)).findFirst().orElseThrow(), scene = p.conflicts().stream().filter(c -> !c.equals(cs)).findFirst().orElseThrow();
        check(scene.unityYaml() && !cs.unityYaml(), "the scene is told apart");
        equal(merges.sides(cs).ours().text() + merges.sides(cs).base().text() + merges.sides(cs).theirs().text(), "a\nfeature\nc\na\nb\nc\na\nmain\nc\n", "sides");
        try {
            merges.write(p, List.of(resolve(cs, "x")), "m");
            check(false, "written with an open conflict");
        } catch (GitException e) {
            check(e.getMessage().contains("Main.unity"), "says which one is open: " + e.getMessage());
        }
        String c = merges.write(p, List.of(resolve(cs, "a\nikisi de ğ\nc\n"), resolve(scene, "x: 4\n")), "\nMerge: ışık\n\n# not a comment\n\n");
        List<String> was = before.lines().toList(), is = state().lines().toList();
        equal(is.stream().filter(l -> !was.contains(l)).toList(), List.of(), "nothing but objects was written");
        equal(was.stream().filter(l -> !is.contains(l)).toList(), List.of(), "nothing was removed");
        equal(content(c, ş), "a\nikisi de ğ\nc\n", "resolved file");
        equal(content(c, "Main.unity"), "x: 4\n", "resolved scene");
        equal(content(c, "both.txt"), "one\n2\n3\n4\n5\n6\n7\n8\nnine\n", "merged by git");
        equal(content(c, "untouched.txt"), "u\n", "local edits stay out");
        equal(content(c, "new.txt"), "n\n", "new file of the source");
        equal(git("log", "-1", "--format=%P", c), p.target() + " " + p.source(), "parents, target first");
        equal(git("log", "-1", "--format=%an|%B", c), "Test Şahıs|Merge: ışık\n\n# not a comment", "author and message");
        equal(git("diff", "--name-only", c, "origin/feature").lines().count(), 4L, "changed files");
        equal(merges.write(p, List.of(resolve(cs, "a\nikisi de ğ\nc\n"), resolve(scene, "x: 4\n")), "m").length(), c.length(), "can be written again");
    }

    private void simpleKinds() throws Exception {
        diverge(() -> write("f.txt", "1\n"), () -> write("g.txt", "g\n"), () -> write("h.txt", "h\n"));
        Preview p = preview();
        equal(p.kind(), Kind.CLEAN, "clean");
        equal(p.files(), 1, "one file changes");
        String c = merges.write(p, List.of(), "clean merge");
        equal(content(c, "g.txt") + content(c, "h.txt"), "g\nh\n", "clean result");
        equal(merges.preview(c, p.source()).kind(), Kind.UP_TO_DATE, "merged already");
        Preview ff = merges.preview(p.target(), c);
        equal(ff.kind(), Kind.FAST_FORWARD, "fast-forward");
        equal(ff.commits(), 2, "commits of a fast-forward");
        equal(merges.write(ff, List.of(), ""), c, "no commit for a fast-forward");
        merges.requireVersion();
        try {
            merges.commit("refs/remotes/origin/nothing");
            check(false, "missing branch");
        } catch (GitException e) {
            check(e.getMessage().contains("does not exist"), "missing branch: " + e.getMessage());
        }
        git("config", "commit.gpgsign", "true");
        git("config", "gpg.program", "no-such-gpg");
        try {
            merges.write(p, List.of(), "signed");
            check(false, "commit.gpgsign was ignored");
        } catch (GitException e) {
            check(true, "signs");
        }
    }

    private void unsupported() throws Exception {
        diverge(() -> {
            write("bin.png", "\0base");
            write("deleted.cs", "d\n");
            write("moved.txt", "1\n2\n3\n4\n5\n6\n7\n");
            write("ok.cs", "1\n");
            write("lfs.dat", "version https://git-lfs.github.com/spec/v1\noid sha256:0\nsize 1\n");
            write("mixed.cs", "a\r\nb\nc\n");
        }, () -> {
            write("bin.png", "\0feature");
            Files.delete(work.resolve("deleted.cs"));
            Files.move(work.resolve("moved.txt"), work.resolve("movedF.txt"));
            write("ok.cs", "2\n");
            write("lfs.dat", "version https://git-lfs.github.com/spec/v1\noid sha256:1\nsize 1\n");
            write("mixed.cs", "F\r\nb\nc\n");
            write("both.cs", "f\n");
            write("latin.cs", "l\n");
        }, () -> {
            write("bin.png", "\0main");
            write("deleted.cs", "changed\n");
            Files.move(work.resolve("moved.txt"), work.resolve("movedM.txt"));
            write("ok.cs", "3\n");
            write("lfs.dat", "version https://git-lfs.github.com/spec/v1\noid sha256:2\nsize 1\n");
            write("mixed.cs", "M\r\nb\nc\n");
            write("both.cs", "m\n");
        });
        Preview p = preview();
        equal(p.kind(), Kind.UNSUPPORTED, "kind");
        Map<String, String> why = new TreeMap<>();
        p.blockers().forEach(b -> why.put(b.path(), b.reason()));
        equal(why.get("bin.png"), "binary file", "binary");
        equal(why.get("deleted.cs"), "deleted on one side, changed on the other", "deleted");
        equal(why.get("lfs.dat"), "stored in Git LFS", "lfs");
        equal(why.get("mixed.cs"), "mixed line endings", "mixed");
        equal(why.get("both.cs"), "added on both sides", "added twice");
        check(why.getOrDefault("moved.txt", "").startsWith("renamed"), "renamed: " + why);
        equal(p.conflicts().stream().map(Conflict::path).toList(), List.of("ok.cs"), "the rest could be solved");
        try {
            merges.write(p, List.of(resolve(p.conflicts().getFirst(), "4\n")), "m");
            check(false, "an unsupported merge was written");
        } catch (GitException e) {
            check(true, "refused");
        }
    }

    /** Each alone, so that one cannot hide that another is missed. */
    private void unsupportedAlone() throws Exception {
        write("f.cs", "0\n");
        commit("root");
        String root = git("rev-parse", "HEAD");
        Edit[][] cases = {
                {() -> write("a.cs", "1\n"), () -> Files.delete(work.resolve("a.cs")), () -> write("a.cs", "2\n")},
                {() -> write("a.cs", "1\n"), () -> write("a.cs", "3\n"), () -> Files.delete(work.resolve("a.cs"))},
                {() -> write("a.cs", "1\n2\n3\n4\n"), () -> Files.move(work.resolve("a.cs"), work.resolve("b.cs")), () -> Files.move(work.resolve("a.cs"), work.resolve("c.cs"))},
                {() -> write("a.cs", "1\n2\n3\n4\n"), () -> Files.move(work.resolve("a.cs"), work.resolve("b.cs")), () -> Files.delete(work.resolve("a.cs"))},
                {() -> write("a.cs", "1\n"), () -> write("x", "file\n"), () -> write("x/in.cs", "folder\n")},
                {() -> write("a.cs", "1\n"), () -> write("n.cs", "2\n"), () -> write("n.cs", "3\n")}};
        for (int i = 0; i < cases.length; i++) {
            Edit[] c = cases[i];
            git("switch", "-q", "--detach", root);
            c[0].run();
            commit("base");
            String base = git("rev-parse", "HEAD");
            c[1].run();
            commit("target");
            String target = git("rev-parse", "HEAD");
            git("switch", "-q", "--detach", base);
            c[2].run();
            commit("source");
            Preview p = merges.preview(target, git("rev-parse", "HEAD"));
            check(p.kind() == Kind.UNSUPPORTED && !p.blockers().isEmpty() && p.conflicts().isEmpty(), "case " + i + ": " + p);
        }
        // A submodule moved to different commits; no repository behind it is needed.
        String[] ids = new String[3];
        for (int i = 0; i < 3; i++) {
            git("switch", "-q", "--detach", i == 0 ? root : ids[0]);
            git("update-index", "--add", "--cacheinfo", "160000," + String.valueOf((char) ('a' + i)).repeat(40) + ",sub");
            git("commit", "-q", "-m", "sub " + i);
            ids[i] = git("rev-parse", "HEAD");
        }
        Preview p = merges.preview(ids[1], ids[2]);
        check(p.kind() == Kind.UNSUPPORTED && p.blockers().getFirst().reason().equals("submodule"), "submodule: " + p);
    }

    private void text() throws Exception {
        String bom = "\uFEFF";
        diverge(() -> {
            write("crlf.cs", bom + "a\r\nb\r\nc\r\n");
            write("eol.cs", "a\nb\n");
        }, () -> {
            write("crlf.cs", bom + "a\r\nF\r\nc\r\n");
            write("eol.cs", "a\r\nF\r\n");
        }, () -> {
            write("crlf.cs", bom + "a\r\nM\r\nc\r\n");
            write("eol.cs", "a\nM\n");
        });
        Preview p = preview();
        equal(p.conflicts().size(), 2, "conflicts " + p.blockers());
        List<Resolution> r = new ArrayList<>();
        for (Conflict c : p.conflicts()) {
            check(merges.sides(c).ours().text().equals("a\nF\n" + (c.path().equals("crlf.cs") ? "c\n" : "")), "shown without \\r and mark: " + c.path());
            r.add(resolve(c, "a\nFM\nyeni\n"));
        }
        String c = merges.write(p, r, "m");
        equal(content(c, "crlf.cs"), bom + "a\r\nFM\r\nyeni\r\n", "keeps mark and line endings");
        equal(content(c, "eol.cs"), "a\r\nFM\r\nyeni\r\n", "keeps the target's line endings");
        equal(Text.problem("ş".getBytes("ISO-8859-9"), false), "not saved as UTF-8", "Latin-5");
        equal(Text.problem("a\rb".getBytes(), false), "unusual line endings", "lone \\r");
        equal(Text.problem("a\r\nb\n".getBytes(), false), null, "mixed is fine where nothing is written");
        equal(new String(Text.of("one".getBytes()).write("1\n2", Text.of("a\r\nb".getBytes()))), "1\r\n2", "a single line takes the other side's ending");
        equal(new String(Text.of(new byte[0]).write("", Text.of(new byte[0]))), "", "empty");
    }

    private void renamed() throws Exception {
        String body = "1\n2\n3\n4\n5\n6\n7\n8\n";
        diverge(() -> {
            write("old.cs", body);
            write("run.sh", "a\n");
        }, () -> {
            Files.move(work.resolve("old.cs"), work.resolve("new.cs"));
            write("new.cs", body.replace("4", "F"));
            write("run.sh", "f\n");
        }, () -> {
            write("old.cs", body.replace("4", "M"));
            write("run.sh", "m\n");
            git("add", "run.sh");
            git("update-index", "--chmod=+x", "run.sh");
            git("config", "core.fileMode", "false");
        });
        Preview p = preview();
        equal(p.kind(), Kind.CONFLICTS, "renamed on one side can be solved: " + p.blockers());
        List<Resolution> r = new ArrayList<>();
        for (Conflict c : p.conflicts()) r.add(resolve(c, "done\n"));
        String c = merges.write(p, r, "m");
        equal(git("ls-tree", "-r", "--name-only", c), "new.cs\nrun.sh", "files");
        check(git("ls-tree", c, "run.sh").startsWith("100755"), "the new file mode is taken: " + git("ls-tree", c, "run.sh"));
    }

    private Push.Server server(Runnable beforePush) {
        return new Push.Server() {
            @Override
            public String tip(String branch) throws GitException {
                String s = git.text("ls-remote", "origin", "refs/heads/" + branch);
                return s.isEmpty() ? null : s.split("\\s")[0];
            }

            @Override
            public String push(String commit, String branch) throws GitException {
                beforePush.run();
                Git.Result r = git.run("push", "--porcelain", "origin", commit + ":refs/heads/" + branch);
                return r.exit() == 0 ? null : r.err();
            }
        };
    }

    /** Someone else's commit on the server. */
    private void other(String file) {
        try {
            Path o = dir.resolve("other");
            if (!Files.exists(o)) raw(dir, "clone", "-q", "-b", "feature", "server.git", "other");
            Files.writeString(o.resolve(file), "other\n");
            raw(o, "add", "-A");
            raw(o, "-c", "user.name=o", "-c", "user.email=o@o", "commit", "-q", "-m", "other");
            raw(o, "push", "-q", "origin", "HEAD:feature");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private void push() throws Exception {
        diverge(() -> write("f.txt", "1\n"), () -> write("g.txt", "g\n"), () -> write("h.txt", "h\n"));
        Preview p = preview();
        String c = merges.write(p, List.of(), "m");
        equal(Push.run(server(() -> other("race.txt")), "feature", p.target(), c).outcome(), Push.Outcome.MOVED, "pushed in between");
        check(raw(dir.resolve("server.git"), "log", "--format=%s", "feature").startsWith("other"), "the other commit is still there");
        equal(Push.run(server(() -> check(false, "pushed although the branch moved")), "feature", p.target(), c).outcome(), Push.Outcome.MOVED, "moved before");
        git("fetch", "-q");
        p = preview();
        c = merges.write(p, List.of(), "m");
        Path hook = dir.resolve("server.git/hooks/pre-receive");
        Files.writeString(hook, "#!/bin/sh\necho 'protected branch' >&2\nexit 1\n");
        hook.toFile().setExecutable(true);
        Push.Report r = Push.run(server(() -> {}), "feature", p.target(), c);
        check(r.outcome() == Push.Outcome.FAILED && r.message().contains("protected branch"), "refused by the server: " + r);
        Files.delete(hook);
        equal(Push.run(server(() -> {}), "feature", p.target(), c).outcome(), Push.Outcome.DONE, "again");
        equal(git("rev-parse", "origin/feature"), c, "the remote branch follows");
        equal(Push.run(server(() -> check(false, "pushed twice")), "feature", p.target(), c).outcome(), Push.Outcome.DONE, "there already");
        raw(dir.resolve("server.git"), "branch", "-D", "feature");
        equal(Push.run(server(() -> check(false, "a deleted branch came back")), "feature", c, c).outcome(), Push.Outcome.GONE, "deleted");
    }

    private void localBranch() throws Exception {
        diverge(() -> write("f.txt", "1\n"), () -> write("g.txt", "g\n"), () -> write("h.txt", "h\n"));
        Preview p = preview();
        String c = merges.write(p, List.of(), "m");
        equal(merges.checkedOut("main") != null, true, "main is checked out");
        equal(merges.checkedOut("feature"), null, "feature is not");
        check(merges.advance("feature", c), "moves forward");
        equal(git("rev-parse", "feature"), c, "is there");
        equal(git("rev-parse", "--abbrev-ref", "feature@{upstream}"), "origin/feature", "still follows its remote branch");
        equal(git("status", "--porcelain"), "", "working tree clean");
        check(!merges.advance("feature", p.source()), "never sideways");
        check(!merges.advance("main", c), "not the branch in use");
        git("worktree", "add", "-q", "../second", "feature");
        String next = merges.write(merges.preview(c, git("commit-tree", p.source() + "^{tree}", "-p", p.source(), "-m", "x")), List.of(), "n");
        check(merges.checkedOut("feature") != null && !merges.advance("feature", next), "not one that another worktree uses");
        equal(git("rev-parse", "feature"), c, "unmoved");
    }

    /** After somebody else pushed, answers for unchanged conflicts still fit and others do not. */
    private void again() throws Exception {
        diverge(() -> {
            write("a.cs", "1\n");
            write("b.cs", "1\n");
        }, () -> {
            write("a.cs", "2\n");
            write("b.cs", "2\n");
        }, () -> {
            write("a.cs", "3\n");
            write("b.cs", "3\n");
        });
        Preview first = preview();
        other("b.cs");
        git("fetch", "-q");
        Preview second = preview();
        check(!first.target().equals(second.target()), "the target moved");
        Conflict a = first.conflicts().getFirst(), b = first.conflicts().getLast();
        check(second.conflicts().contains(a), "the answer for a.cs still fits");
        check(!second.conflicts().contains(b) && second.conflicts().size() == 2, "b.cs has to be looked at again");
        try {
            merges.write(second, List.of(resolve(a, "4\n"), resolve(b, "4\n")), "m");
            check(false, "an old answer was used");
        } catch (GitException e) {
            check(e.getMessage().contains("b.cs"), "asks for b.cs: " + e.getMessage());
        }
    }

    private Map<String, Clash> clashes() throws Exception {
        Map<String, Clash> found = new TreeMap<>();
        for (Clash c : new Clashes(git).find("origin/feature", "origin/main")) found.put(c.path(), c);
        return found;
    }

    private Clash.View view(Clash c) throws Exception {
        return new Clashes(git).view(c);
    }

    private void look() throws Exception {
        diverge(() -> {
            write("text.cs", "a\r\nb\r\nc\n");
            write("bin.png", "\0base");
            write("gone here.cs", "1\n");
            write("gone there.cs", "there\n");
            write("lfs.dat", "version https://git-lfs.github.com/spec/v1\noid sha256:0\n");
            write("clean.cs", "1\n2\n3\n4\n5\n6\n7\n");
        }, () -> {
            write("text.cs", "a\r\nfeature\r\nc\n");
            write("bin.png", "\0feature");
            Files.delete(work.resolve("gone here.cs"));
            write("gone there.cs", "2\n");
            write("lfs.dat", "version https://git-lfs.github.com/spec/v1\noid sha256:1\n");
            write("clean.cs", "one\n2\n3\n4\n5\n6\n7\n");
            write("Klasör/yeni ğ.cs", "feature\n");
        }, () -> {
            write("text.cs", "a\r\nmain\r\nc\n");
            write("bin.png", "\0main");
            write("gone here.cs", "3\n");
            Files.delete(work.resolve("gone there.cs"));
            write("lfs.dat", "version https://git-lfs.github.com/spec/v1\noid sha256:2\n");
            write("clean.cs", "1\n2\n3\n4\n5\n6\nseven\n");
            write("Klasör/yeni ğ.cs", "main\n");
        });
        write("clean.cs", "edited and not committed\n");
        git("status");
        String before = state();
        Map<String, Clash> all = clashes();
        equal(new ArrayList<>(all.keySet()), List.of("Klasör/yeni ğ.cs", "bin.png", "gone here.cs", "gone there.cs", "lfs.dat", "text.cs"), "files in conflict");
        equal(view(all.get("text.cs")), new Clash.View("a\nb\nc\n", "a\nfeature\nc\n", "a\nmain\nc\n", null, "mixed line endings"), "three versions");
        equal(all.get("text.cs").reason(), "changed on both sides", "plain conflict");
        equal(view(all.get("Klasör/yeni ğ.cs")), new Clash.View(null, "feature\n", "main\n", null, null), "added on both sides");
        equal(view(all.get("gone here.cs")), new Clash.View("1\n", null, "3\n", null, null), "deleted in the target");
        equal(view(all.get("gone there.cs")), new Clash.View("there\n", "2\n", null, null, null), "deleted in the source");
        equal(view(all.get("bin.png")).obstacle(), "binary file", "binary");
        equal(view(all.get("lfs.dat")).obstacle(), "stored in Git LFS", "lfs");
        equal(state(), before, "looking changes nothing");
        equal(new Clashes(git).find("origin/feature~1", "origin/main"), List.of(), "no conflict");
    }

    private void lookAtNames() throws Exception {
        String body = "1\n2\n3\n4\n5\n6\n7\n8\n";
        diverge(() -> {
            write("renamed there.cs", body);
            write("renamed here.cs", body + "x\n");
            write("twice.cs", body + "y\n");
        }, () -> {
            write("renamed there.cs", body.replace("4", "F"));
            Files.move(work.resolve("renamed here.cs"), work.resolve("new here.cs"));
            write("new here.cs", body.replace("4", "F") + "x\n");
            Files.move(work.resolve("twice.cs"), work.resolve("twice F.cs"));
            write("thing", "file\n");
        }, () -> {
            Files.move(work.resolve("renamed there.cs"), work.resolve("new there.cs"));
            write("new there.cs", body.replace("4", "M"));
            write("renamed here.cs", body.replace("4", "M") + "x\n");
            Files.move(work.resolve("twice.cs"), work.resolve("twice M.cs"));
            write("thing/in.cs", "folder\n");
        });
        Map<String, Clash> all = clashes();
        equal(new ArrayList<>(all.keySet()), List.of("new here.cs", "renamed there.cs", "thing", "twice F.cs"), "the names a pull request shows");
        check(all.get("renamed there.cs").names().contains("new there.cs"), "with the name of the source: " + all.get("renamed there.cs"));
        check(all.get("new here.cs").names().contains("renamed here.cs"), "with the old name: " + all.get("new here.cs"));
        check(all.get("twice F.cs").names().containsAll(List.of("twice.cs", "twice M.cs")) && all.get("twice F.cs").reason().startsWith("renamed"), "one conflict of three names: " + all.get("twice F.cs"));
        equal(view(all.get("twice F.cs")), new Clash.View(body + "y\n", body + "y\n", body + "y\n", null, null), "all versions of a file renamed twice");
        equal(view(all.get("renamed there.cs")).theirs(), body.replace("4", "M"), "the renamed version");
        equal(view(all.get("thing")).ours(), "file\n", "a file where the source has a folder");
    }

    private void history() throws Exception {
        write("a", "1\n");
        commit("one");
        git("switch", "-q", "--orphan", "island");
        write("b", "1\n");
        commit("two");
        try {
            Preview p = merges.preview("main", "island");
            check(false, "unrelated histories: " + p);
        } catch (GitException e) {
            check(e.getMessage().contains("unrelated"), "unrelated histories: " + e.getMessage());
        }
    }
}
