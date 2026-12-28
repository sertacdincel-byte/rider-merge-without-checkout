package com.byteplugins.nocheckout.github;

import com.byteplugins.nocheckout.ConflictViewer;
import com.byteplugins.nocheckout.LoginException;
import com.byteplugins.nocheckout.MergeFlow;
import com.byteplugins.nocheckout.ServerConflicts;
import com.byteplugins.nocheckout.ServerConflicts.Found;
import com.byteplugins.nocheckout.core.Clash;
import com.byteplugins.nocheckout.core.GitException;
import com.intellij.collaboration.util.RefComparisonChange;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vcs.FilePath;
import kotlin.Unit;
import kotlinx.coroutines.CoroutineScope;
import kotlinx.coroutines.Job;
import kotlinx.coroutines.flow.Flow;
import kotlinx.coroutines.flow.FlowKt;
import org.jetbrains.plugins.github.api.data.pullrequest.GHPullRequest;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import javax.swing.JComponent;

/** What is in conflict in the pull requests on the screen. Changed on the UI thread only. */
@Service(Service.Level.PROJECT)
public final class PullConflicts {
    private static final Logger LOG = Logger.getInstance(PullConflicts.class);

    private final Project project;
    private final CoroutineScope scope;
    private final Map<Pull.Key, Found> found = new ConcurrentHashMap<>();
    /** Only the answer to the last question about a pull request is kept. */
    private final Map<Pull.Key, Integer> turns = new HashMap<>();
    /** Where the login was refused: not asked again before the user does. */
    private final Set<Pull.Key> refused = new HashSet<>();
    private final Set<JComponent> marked = Collections.newSetFromMap(new WeakHashMap<>());

    public PullConflicts(Project project, CoroutineScope scope) {
        this.project = project;
        this.scope = scope;
    }

    static PullConflicts of(Project project) {
        return project.getService(PullConflicts.class);
    }

    void paint(JComponent view) {
        marked.add(view);
    }

    Job listen(Pull pull, Runnable reloaded) {
        Flow<Unit> signals = FlowKt.merge(pull.data().getDetailsNeedReloadSignal(), pull.data().getMergeabilityNeedsReloadSignal());
        return FlowKt.launchIn(FlowKt.onEach(signals, (signal, next) -> {
            onScreen(reloaded);
            return Unit.INSTANCE;
        }), scope);
    }

    /** Null too when the answer is for another commit than the one listed. */
    Clash find(Pull pull, RefComparisonChange change) {
        Found f = found.get(pull.key());
        GHPullRequest pr = f == null ? null : pull.details();
        return pr == null || !f.target().equals(pr.getHeadRefOid()) ? null : among(f.clashes(), pull, change);
    }

    private static Clash among(List<Clash> clashes, Pull pull, RefComparisonChange change) {
        String after = path(pull, change.getFilePathAfter()), before = path(pull, change.getFilePathBefore());
        for (Clash c : clashes) if (after != null && c.names().contains(after)) return c;
        for (Clash c : clashes) if (before != null && c.names().contains(before)) return c;
        return null;
    }

    private static String path(Pull pull, FilePath path) {
        String root = pull.here().getRepository().getRoot().getPath() + "/";
        return path == null || !path.getPath().startsWith(root) ? null : path.getPath().substring(root.length());
    }

    void forget(Pull pull) {
        turns.merge(pull.key(), 1, Integer::sum);
        put(pull, null);
    }

    void check(Pull pull) {
        GHPullRequest pr = pull.details();
        if (pr == null || refused.contains(pull.key())) return;
        int turn = turns.merge(pull.key(), 1, Integer::sum);
        Found known = found.get(pull.key());
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            Found now = null;
            boolean login = false;
            try {
                now = ask(server(pull), pull, pr, true, known);
            } catch (GitException e) {
                login = e instanceof LoginException;
                LOG.info("No conflicts to mark in #" + pull.key().number() + ": " + e.getMessage());
            }
            Found answer = now;
            boolean stop = login;
            onScreen(() -> {
                if (stop) refused.add(pull.key());
                if (turns.get(pull.key()) == turn) put(pull, answer);
            });
        });
    }

    void show(Pull pull, RefComparisonChange change, Consumer<ConflictViewer> then) {
        GHPullRequest pr = pull.details();
        if (pr == null) {
            Messages.showInfoMessage(project, "The pull request is still loading. Try again in a moment.", MergeFlow.TITLE);
            return;
        }
        String target = Ends.label(pr), source = pr.getBaseRefName();
        int turn = turns.merge(pull.key(), 1, Integer::sum);
        Found known = found.get(pull.key());
        new Task.Backgroundable(project, "Looking for conflicts in " + target, true) {
            private ServerConflicts server;
            private Found now;
            private String problem;

            @Override
            public void run(ProgressIndicator indicator) {
                indicator.setIndeterminate(true);
                try {
                    server = server(pull);
                    now = ask(server, pull, pr, false, known);
                } catch (GitException e) {
                    problem = e.getMessage();
                }
            }

            @Override
            public void onSuccess() {
                if (problem != null) {
                    Messages.showErrorDialog(project, problem, MergeFlow.TITLE + ": #" + pr.getNumber());
                    return;
                }
                refused.remove(pull.key());
                if (turns.get(pull.key()) == turn) put(pull, now);
                Clash chosen = change == null ? null : among(now.clashes(), pull, change);
                boolean moved = !now.target().equals(pr.getHeadRefOid());
                if (pull.view() != null && (moved || now.clashes().isEmpty())) pull.view().requestReload();
                if (now.clashes().isEmpty() || change != null && chosen == null) {
                    Messages.showInfoMessage(project, (change == null ? target + " and " + source : "This file") + " no longer " + (change == null ? "have" : "has") + " a conflict on the server.", MergeFlow.TITLE + ": #" + pr.getNumber());
                    return;
                }
                ConflictViewer viewer = new ConflictViewer(project, server::view, now.clashes(), target, source);
                if (chosen != null) viewer.open(chosen);
                else then.accept(viewer);
            }
        }.queue();
    }

    private static ServerConflicts server(Pull pull) throws GitException {
        return new ServerConflicts(pull.here().getRepository(), pull.here().getRemote());
    }

    private static Found ask(ServerConflicts server, Pull pull, GHPullRequest pr, boolean quiet, Found known) throws GitException {
        return server.find(pull.headRef(), "refs/heads/" + pr.getBaseRefName(), quiet, known);
    }

    private void put(Pull pull, Found now) {
        Found before = now == null ? found.remove(pull.key()) : found.put(pull.key(), now);
        if (before != now) marked.forEach(JComponent::repaint);
    }

    private void onScreen(Runnable r) {
        ApplicationManager.getApplication().invokeLater(r, ModalityState.any(), project.getDisposed());
    }
}
