package com.bytelab.nocheckout;

import com.bytelab.nocheckout.core.Git;
import com.bytelab.nocheckout.core.GitException;
import com.bytelab.nocheckout.core.Merges;
import com.bytelab.nocheckout.core.Preview;
import com.bytelab.nocheckout.core.Preview.Conflict;
import com.bytelab.nocheckout.core.Preview.Kind;
import com.bytelab.nocheckout.core.Preview.Resolution;
import com.bytelab.nocheckout.core.Preview.Sides;
import com.bytelab.nocheckout.core.Push;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vcs.VcsNotifier;
import com.intellij.ui.ColoredListCellRenderer;
import git4idea.GitLocalBranch;
import git4idea.GitRemoteBranch;
import git4idea.config.GitExecutable;
import git4idea.config.GitExecutableManager;
import git4idea.repo.GitRepository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javax.swing.JList;

/** One merge, from choosing the source to the push. Until the push nothing but unreferenced git objects is written. */
public final class MergeFlow {
    public static final String TITLE = "Merge Without Checkout";
    private static final String ID = "merge.without.checkout";

    final Project project;
    private final GitRepository repository;
    private final GitRemoteBranch target, source;
    private final Merges merges;
    private final Runnable changed;

    /** Answers by path. They survive a new preview as long as the three versions of the file stay the same. */
    final Map<String, Resolution> resolved = new LinkedHashMap<>();
    final Map<Conflict, Sides> sides = new HashMap<>();
    /** Shown in every window from here on. */
    final List<String> notes = new ArrayList<>();
    Preview preview;
    String message;

    private MergeFlow(Project project, GitRepository repository, GitRemoteBranch target, GitRemoteBranch source, Git git, Runnable changed) {
        this.project = project;
        this.repository = repository;
        this.target = target;
        this.source = source;
        this.merges = new Merges(git);
        this.changed = changed;
        this.message = "Merge branch '" + source.getNameForRemoteOperations() + "' into " + target.getNameForRemoteOperations();
    }

    static void start(Project project, GitRepository repository, GitRemoteBranch target) {
        List<GitRemoteBranch> sources = Branches.sources(repository, target);
        if (sources.isEmpty()) {
            Messages.showInfoMessage(project, "There is no other branch on the server.", TITLE);
            return;
        }
        JBPopupFactory.getInstance().createPopupChooserBuilder(sources)
                .setTitle("Merge into " + Branches.label(repository, target) + " from")
                .setRenderer(new ColoredListCellRenderer<>() {
                    @Override
                    protected void customizeCellRenderer(JList<? extends GitRemoteBranch> list, GitRemoteBranch b, int index, boolean selected, boolean focus) {
                        setIcon(AllIcons.Vcs.Branch);
                        append(Branches.label(repository, b));
                    }
                })
                .setNamerForFiltering(b -> Branches.label(repository, b))
                .setSelectedValue(sources.getFirst(), true)
                .setItemChosenCallback(b -> begin(project, repository, target, b, () -> {}))
                .createPopup().showCenteredInCurrentWindow(project);
    }

    /** With both branches chosen. On the UI thread. {@code changed} runs there too, once the target on the server contains the source. */
    public static void begin(Project project, GitRepository repository, GitRemoteBranch target, GitRemoteBranch source, Runnable changed) {
        GitExecutable git = GitExecutableManager.getInstance().getExecutable(project);
        if (!(git instanceof GitExecutable.Local)) {
            Messages.showErrorDialog(project, "This only works with a git installed on this computer, not with " + git + ".", TITLE);
            return;
        }
        new MergeFlow(project, repository, target, source, new Git(git.getExePath(), repository.getRoot().toNioPath()), changed).prepare();
    }

    String targetName() {
        return Branches.label(repository, target);
    }

    String sourceName() {
        return Branches.label(repository, source);
    }

    String direction() {
        return targetName() + " \u2190 " + sourceName();
    }

    private interface Work {
        /** What to do on the UI thread afterwards. */
        Runnable run(ProgressIndicator indicator) throws GitException;
    }

    private void background(String title, Runnable cancelled, Consumer<String> failed, Work work) {
        ProgressManager.getInstance().run(new Task.Backgroundable(project, title, true) {
            private Runnable then;

            @Override
            public void run(ProgressIndicator indicator) {
                indicator.setIndeterminate(true);
                try {
                    then = work.run(indicator);
                } catch (GitException e) {
                    then = () -> failed.accept(e.getMessage());
                }
            }

            @Override
            public void onSuccess() {
                if (then != null) then.run();
            }

            @Override
            public void onCancel() {
                cancelled.run();
            }
        });
    }

    private void stop(String why) {
        Messages.showErrorDialog(project, why, TITLE + ": " + direction());
    }

    private void prepare() {
        // The second time there may be answers to lose. The old merge is harmless: trying to push it leads here again.
        boolean again = preview != null;
        background("Preparing " + direction(), () -> {
            if (again) confirm("Cancelled while the merge was made again.");
        }, e -> {
            if (again) confirm(e);
            else stop(e);
        }, indicator -> {
            merges.requireVersion();
            indicator.setText("Fetching " + targetName());
            new IdeServer(repository, target.getRemote()).fetch(target.getNameForRemoteOperations());
            indicator.setText("Fetching " + sourceName());
            new IdeServer(repository, source.getRemote()).fetch(source.getNameForRemoteOperations());
            indicator.setText("Merging");
            repository.update();
            String to = merges.commit(target.getFullName()), from = merges.commit(source.getFullName());

            for (GitLocalBranch local : Branches.locals(repository, target)) {
                String used = merges.checkedOut(local.getName());
                if (used != null) throw new GitException(local.getName() + " is checked out in " + used + ".\nUse the normal merge there.");
                int ahead = merges.commits(to, local.getFullName());
                if (ahead > 0) throw new GitException("Your local branch " + local.getName() + " has " + count(ahead, "commit") + " that " + (ahead == 1 ? "is" : "are") + " not pushed.\nPush or drop " + (ahead == 1 ? "it" : "them") + " first, else the local branch and the server would part ways.");
            }
            notes.removeIf(n -> n.contains("not pushed"));
            for (GitLocalBranch local : Branches.locals(repository, source)) {
                int ahead = merges.commits(from, local.getFullName());
                if (ahead > 0) notes.add(count(ahead, "commit") + " of your local " + local.getName() + (ahead == 1 ? " is" : " are") + " not pushed and will not be part of this merge.");
            }

            Preview p = merges.preview(to, from);
            Map<Conflict, Sides> read = new HashMap<>();
            for (Conflict c : p.conflicts()) read.put(c, merges.sides(c));
            return () -> {
                preview = p;
                sides.clear();
                sides.putAll(read);
                resolved.values().removeIf(r -> !p.conflicts().contains(r.conflict()));
                show();
            };
        });
    }

    private void show() {
        switch (preview.kind()) {
            case UP_TO_DATE -> {
                VcsNotifier.getInstance(project).notifySuccess(ID, TITLE, escape(targetName() + " already contains everything of " + sourceName() + "."));
                changed.run();
            }
            case UNSUPPORTED -> unsupported();
            case CONFLICTS -> conflicts();
            case CLEAN, FAST_FORWARD -> confirm(null);
        }
    }

    private void unsupported() {
        StringBuilder b = new StringBuilder("These conflicts cannot be solved without a checkout:\n\n");
        List<Preview.Blocker> all = preview.blockers();
        for (Preview.Blocker x : all.subList(0, Math.min(all.size(), 12))) b.append(x.path()).append("\n    ").append(x.reason()).append('\n');
        if (all.size() > 12) b.append("... and ").append(all.size() - 12).append(" more\n");
        b.append("\nNothing was changed. Merge ").append(targetName()).append(" after checking it out, or in a second folder: \"New Worktree from...\" in the menu of the branch.");
        Messages.showWarningDialog(project, b.toString(), TITLE + ": " + direction());
    }

    private void conflicts() {
        if (new ConflictsDialog(this).showAndGet()) confirm(null);
    }

    /** {@code error}: why the last push did not work. */
    private void confirm(String error) {
        ConfirmDialog d = new ConfirmDialog(this, error);
        d.show();
        message = d.message();
        if (d.getExitCode() == ConfirmDialog.BACK) conflicts();
        else if (d.isOK()) push();
    }

    private void push() {
        Preview p = preview;
        List<Resolution> answers = List.copyOf(resolved.values());
        String text = message;
        background("Pushing " + direction(), () -> confirm("Cancelled. If the push had already reached the server, trying again will notice."), this::confirm, indicator -> {
            String commit;
            Push.Report r;
            try {
                commit = merges.write(p, answers, text);
                r = Push.run(new IdeServer(repository, target.getRemote()), target.getNameForRemoteOperations(), p.target(), commit);
            } catch (GitException e) {
                // Nothing is lost: the answers stay and the window comes back.
                return () -> confirm(e.getMessage());
            }
            return switch (r.outcome()) {
                case DONE -> {
                    List<String> moved = new ArrayList<>();
                    for (GitLocalBranch local : Branches.locals(repository, target)) {
                        try {
                            if (merges.advance(local.getName(), commit)) moved.add(local.getName());
                        } catch (GitException e) {
                            // The merge is on the server; the local branch can be updated at any time.
                        }
                    }
                    repository.update();
                    yield () -> done(commit, p, moved);
                }
                case MOVED -> () -> {
                    notes.removeIf(n -> n.contains("meanwhile"));
                    notes.add("Somebody pushed to " + targetName() + " meanwhile. The merge has to be made again on top of that; answers for unchanged files are kept.");
                    prepare();
                };
                case GONE -> () -> stop(r.message() + "\nNothing was pushed.");
                case FAILED -> () -> confirm(r.message());
            };
        });
    }

    private void done(String commit, Preview p, List<String> moved) {
        VcsNotifier.getInstance(project).notifySuccess(ID, escape(targetName() + " \u2190 " + sourceName()),
                escape((p.kind() == Kind.FAST_FORWARD ? "Fast-forwarded to " : "Merged and pushed as ") + commit.substring(0, 8) + "." + (moved.isEmpty() ? "" : " Your local " + String.join(", ", moved) + " was updated too.")));
        changed.run();
    }

    static String count(int n, String what) {
        return n + " " + what + (n == 1 ? "" : "s");
    }

    static String escape(String s) {
        return StringUtil.escapeXmlEntities(s);
    }
}
