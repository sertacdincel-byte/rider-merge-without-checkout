package com.byteplugins.nocheckout.probe;

import com.byteplugins.nocheckout.github.ConflictRows;
import com.byteplugins.nocheckout.github.Ends;
import com.intellij.collaboration.ui.Either;
import com.intellij.collaboration.ui.codereview.details.CodeReviewDetailsStatusComponentFactory;
import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.DataSink;
import com.intellij.openapi.actionSystem.UiDataProvider;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;
import com.intellij.util.ui.UIUtil;
import git4idea.remote.GitRemoteUrlCoordinates;
import git4idea.repo.GitRemote;
import kotlin.Unit;
import kotlinx.coroutines.CoroutineScope;
import kotlinx.coroutines.CoroutineScopeKt;
import kotlinx.coroutines.Dispatchers;
import kotlinx.coroutines.channels.BufferOverflow;
import kotlinx.coroutines.flow.MutableSharedFlow;
import kotlinx.coroutines.flow.MutableStateFlow;
import kotlinx.coroutines.flow.SharedFlowKt;
import kotlinx.coroutines.flow.StateFlowKt;
import org.jetbrains.plugins.github.api.GHRepositoryCoordinates;
import org.jetbrains.plugins.github.api.GHRepositoryPath;
import org.jetbrains.plugins.github.api.GithubServerPath;
import org.jetbrains.plugins.github.api.data.GHRepository;
import org.jetbrains.plugins.github.api.data.GHRepositoryOwnerName;
import org.jetbrains.plugins.github.api.data.pullrequest.GHPullRequest;
import org.jetbrains.plugins.github.pullrequest.action.GHPRActionKeys;
import org.jetbrains.plugins.github.pullrequest.data.GHPRDataContext;
import org.jetbrains.plugins.github.pullrequest.data.GHPRDataProviderRepository;
import org.jetbrains.plugins.github.pullrequest.data.GHPRIdentifier;
import org.jetbrains.plugins.github.pullrequest.data.provider.GHPRDataProvider;
import org.jetbrains.plugins.github.pullrequest.data.provider.GHPRDetailsDataProvider;
import org.jetbrains.plugins.github.pullrequest.data.service.GHPRRepositoryDataService;
import org.jetbrains.plugins.github.pullrequest.ui.GHPRConnectedProjectViewModel;
import org.jetbrains.plugins.github.pullrequest.ui.details.model.GHPRDetailsLoadingViewModel;

import java.awt.BorderLayout;
import java.awt.Graphics2D;
import java.awt.event.ActionListener;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.JPanel;

/** The link in a pull request. Rider builds the row and the tool window; what GitHub would have answered is made up, for there is no account here. */
final class PullRequestProbe {
    private static final GHRepositoryPath PATH = new GHRepositoryPath("team", "game");
    private final Probe p;
    private final AtomicInteger reloads = new AtomicInteger();
    volatile GHPullRequest shown;
    long number = 7;
    final MutableSharedFlow<Unit> reload = SharedFlowKt.MutableSharedFlow(1, 0, BufferOverflow.DROP_OLDEST);

    PullRequestProbe(Probe p) {
        this.p = p;
    }

    void run() throws Exception {
        ends();
        ActionGroup menu = (ActionGroup) ActionManager.getInstance().getAction("Github.PullRequest.Details.Popup");
        p.check(menu != null && java.util.Arrays.stream(((com.intellij.openapi.actionSystem.DefaultActionGroup) menu).getChildActionsOrStubs()).anyMatch(a -> "MergeWithoutCheckout.PullRequest".equals(ActionManager.getInstance().getId(a))), "in the menu of a pull request");
        link();
        new ConflictListProbe(p, this).run();
    }

    private GitRemoteUrlCoordinates here() {
        return new GitRemoteUrlCoordinates("https://github.com/team/game.git", p.repository.getRemotes().iterator().next(), p.repository);
    }

    private void ends() throws Exception {
        GitRemoteUrlCoordinates here = here();
        Ends e = Ends.of(pull("pull", "team/game"), here, PATH);
        p.check(e.problem() == null && e.head().getName().equals("origin/pull") && e.base().getName().equals("origin/main"), "head receives, base gives: " + e);
        e = Ends.of(pull("feature", "Team/Game"), here, PATH);
        p.check(e.problem() == null && e.head().equals(p.repository.getBranches().findRemoteBranch("origin/feature")), "equal to the branch Rider knows");
        e = Ends.of(pull("feature", "somebody/game"), here, PATH);
        p.check(e.head() == null && e.problem().contains("somebody/game"), "a branch of the same name in a fork is not ours: " + e.problem());
        e = Ends.of(pull("feature", null), here, PATH);
        p.check(e.head() == null && e.problem().contains("no longer exists"), "a deleted fork: " + e.problem());

        // A fork that is a remote, and one whose address only ends the same.
        for (String at : List.of("somebody/game", "xsomebody/game")) {
            Probe.git(p.work, "remote", "add", "fork", "https://github.com/" + at + ".git");
            p.repository.update();
            GitRemote fork = p.repository.getRemotes().stream().filter(r -> r.getName().equals("fork")).findFirst().orElseThrow();
            e = Ends.of(pull("feature", "somebody/game"), here, PATH);
            p.check(at.startsWith("x") ? e.head() == null : e.head() != null && e.head().getRemote().equals(fork) && e.base().getName().equals("origin/main"), "fork while the remote is " + at + ": " + e);
            Probe.git(p.work, "remote", "remove", "fork");
            p.repository.update();
        }
    }

    private void link() throws Exception {
        MutableStateFlow<Boolean> conflicts = StateFlowKt.MutableStateFlow(true);
        CoroutineScope scope = CoroutineScopeKt.CoroutineScope(Dispatchers.getMain());
        JComponent[] row = new JComponent[1];
        ToolWindow[] window = new ToolWindow[1];
        JPanel details = new Details();
        ActionListener nothing = e -> {};
        Either<String, ActionListener> resolve = Either.Companion.right(nothing);
        ApplicationManager.getApplication().invokeAndWait(() -> {
            window[0] = ToolWindowManager.getInstance(p.project).getToolWindow("Pull Requests");
            if (window[0] == null) return;
            window[0].setAvailable(true);
            window[0].show();
            Content c = ContentFactory.getInstance().createContent(details, "#7", false);
            window[0].getContentManager().addContent(c);
            window[0].getContentManager().setSelectedContent(c);
        });
        p.check(window[0] != null, "Rider has the tool window");
        if (window[0] == null) return;
        // As in Rider, the row comes later than the tool window.
        ApplicationManager.getApplication().invokeAndWait(() -> {
            row[0] = CodeReviewDetailsStatusComponentFactory.INSTANCE.createConflictsComponent(scope, conflicts, StateFlowKt.MutableStateFlow(resolve), StateFlowKt.MutableStateFlow(false));
            JPanel statuses = new JPanel(new BorderLayout());
            statuses.add(row[0]);
            details.add(statuses);
        });
        p.check(Probe.within(10, () -> links(row[0]).equals(List.of("Resolve", "Without checkout", "Show conflicts"))), "the links are in Rider's row, once: " + links(row[0]) + " in " + Probe.texts(row[0]));
        draw(row[0], 420, "row-420.png");
        draw(row[0], 300, "row-300.png");
        ApplicationManager.getApplication().invokeAndWait(() -> {
            var parent = row[0].getParent();
            parent.remove(row[0]);
            parent.add(row[0]);
        });
        p.check(links(row[0]).size() == 3, "still once after the view was built anew");
        conflicts.setValue(false);
        p.check(Probe.within(10, () -> links(row[0]).isEmpty()), "hidden with Resolve: " + links(row[0]));
        conflicts.setValue(true);
        p.check(Probe.within(10, () -> links(row[0]).size() == 3), "and back with it: " + links(row[0]));

        // Nobody fetched "pull" here yet.
        p.check(p.repository.getBranches().findRemoteBranch("origin/pull") == null, "the branch is unknown here before");
        p.notifications.clear();
        String old = Probe.git(p.server, "rev-parse", "pull"), main = Probe.git(p.server, "rev-parse", "main");
        shown = pull("pull", "team/game");
        p.expect("Resolve Conflicts", d -> {
            p.check(Probe.texts(d).contains("pull \u2190 main"), "direction: " + Probe.texts(d));
            return Probe.press(d, "Resolve...");
        });
        p.expect("one.cs", d -> Probe.press(d, "Accept Left"));
        p.expect("Resolve Conflicts", d -> Probe.press(d, "Continue"));
        p.expect("Merge Without Checkout", d -> Probe.press(d, "Commit and Push"));
        click(row[0]);
        p.check(Probe.within(40, () -> p.notifications.stream().anyMatch(n -> n.contains("Merged and pushed as"))), "pushed from the pull request: " + p.notifications);
        p.check(Probe.git(p.server, "log", "-1", "--format=%P", "pull").equals(old + " " + main) && Probe.git(p.server, "rev-parse", "main").equals(main), "into the pull request's branch, and main stayed as it was");
        p.check(Probe.within(10, () -> reloads.get() == 2), "the pull request is loaded again: " + reloads);

        // Never fetched either, but there is a local branch of it with a commit of its own.
        shown = pull("parted", "team/game");
        p.expect("Merge Without Checkout", d -> {
            p.check(Probe.texts(d).contains("1 commit that is not pushed"), "own commits stop it here too: " + Probe.texts(d));
            return Probe.press(d, "OK");
        });
        click(row[0]);
        p.check(Probe.within(30, p.script::isEmpty), "unpushed commits of an unfetched branch");
        shown = null;
        p.expect("Merge Without Checkout", d -> Probe.press(d, "OK"));
        click(row[0]);
        p.check(Probe.within(30, p.script::isEmpty), "says so while the details are loading");
        ApplicationManager.getApplication().invokeAndWait(() -> window[0].hide());
        CoroutineScopeKt.cancel(scope, null);
    }

    private void click(JComponent row) {
        ApplicationManager.getApplication().invokeLater(() -> {
            for (ActionLink l : UIUtil.findComponentsOfType(row, ActionLink.class)) if (l.getText().equals("Without checkout")) l.doClick();
        });
    }

    private static List<String> links(JComponent row) {
        List<String> found = new ArrayList<>();
        ApplicationManager.getApplication().invokeAndWait(() -> {
            for (ActionLink l : UIUtil.findComponentsOfType(row, ActionLink.class)) if (l.isVisible()) found.add(l.getText());
        });
        return found;
    }

    private void draw(JComponent row, int width, String file) throws Exception {
        BufferedImage[] image = new BufferedImage[1];
        ApplicationManager.getApplication().invokeAndWait(() -> {
            var parent = row.getParent();
            parent.setSize(width, row.getPreferredSize().height);
            parent.doLayout();
            row.doLayout();
            for (var c : row.getComponents()) c.doLayout();
            image[0] = new BufferedImage(width, parent.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = image[0].createGraphics();
            parent.printAll(g);
            g.dispose();
        });
        ImageIO.write(image[0], "png", p.pictures.resolve(file).toFile());
        p.check(true, file + ": wants " + row.getPreferredSize().width + ", " + java.util.Arrays.stream(row.getComponents()).map(c -> c.getX() + "+" + c.getWidth()).toList());
    }

    /** What Rider's own details view offers to actions. */
    final class Details extends JPanel implements UiDataProvider {
        Details() {
            super(new BorderLayout());
        }

        @Override
        public void uiDataSnapshot(DataSink sink) {
            GHPRDetailsDataProvider details = fake(GHPRDetailsDataProvider.class, Map.of("getDetailsNeedReloadSignal", reload, "getMergeabilityNeedsReloadSignal", reload), "getLoadedDetails");
            GHPRDataProvider provider = fake(GHPRDataProvider.class, Map.of("getDetailsData", details), null);
            GHPRDataContext data = make(GHPRDataContext.class, Map.of(
                    "dataProviderRepository", fake(GHPRDataProviderRepository.class, Map.of("findDataProvider", provider), null),
                    "repositoryDataService", fake(GHPRRepositoryDataService.class, Map.of("getRemoteCoordinates", here(), "getRepositoryCoordinates", new GHRepositoryCoordinates(GithubServerPath.DEFAULT_SERVER, PATH)), null)));
            sink.set(GHPRActionKeys.getPULL_REQUEST_ID(), new GHPRIdentifier("id", number));
            sink.set(GHPRActionKeys.getPULL_REQUESTS_CONNECTED_PROJECT_VM(), fake(GHPRConnectedProjectViewModel.class, Map.of("getDataContext", data), null));
            sink.set(GHPRDetailsLoadingViewModel.Companion.getDATA_KEY(), fake(GHPRDetailsLoadingViewModel.class, Map.of(), null));
        }
    }

    <T> T fake(Class<T> type, Map<String, Object> answers, String pullRequest) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (self, method, args) -> {
            if (method.getName().equals(pullRequest)) return shown;
            if (method.getName().equals("requestReload")) reloads.incrementAndGet();
            if (method.getName().equals("hashCode")) return System.identityHashCode(self);
            if (method.getName().equals("equals")) return self == args[0];
            return answers.get(method.getName());
        }));
    }

    static GHPullRequest pull(String head, String from) {
        return pull(head, from, "");
    }

    static GHPullRequest pull(String head, String from, String commit) {
        Map<String, Object> values = new java.util.HashMap<>(Map.of("headRefName", head, "baseRefName", "main", "baseRepository", repository("team/game"), "number", 7L, "headRefOid", commit));
        if (from != null) values.put("headRepository", repository(from));
        return make(GHPullRequest.class, values);
    }

    private static GHRepository repository(String name) {
        return make(GHRepository.class, Map.of("owner", new GHRepositoryOwnerName(name.substring(0, name.indexOf('/'))), "nameWithOwner", name, "url", "https://github.com/" + name, "sshUrl", "git@github.com:" + name + ".git"));
    }

    /** With only the fields that matter here. */
    private static <T> T make(Class<T> type, Map<String, Object> values) {
        try {
            Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            T made = type.cast(((sun.misc.Unsafe) f.get(null)).allocateInstance(type));
            for (var v : values.entrySet()) {
                Field field = null;
                for (Class<?> c = type; field == null; c = c.getSuperclass()) for (Field x : c.getDeclaredFields()) if (x.getName().equals(v.getKey())) field = x;
                field.setAccessible(true);
                field.set(made, v.getValue());
            }
            return made;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
