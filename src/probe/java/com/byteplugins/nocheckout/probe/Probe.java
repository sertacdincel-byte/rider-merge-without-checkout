package com.byteplugins.nocheckout.probe;

import com.byteplugins.nocheckout.MergeFlow;
import com.intellij.ide.impl.ProjectUtil;
import com.intellij.notification.Notification;
import com.intellij.notification.Notifications;
import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionUiKind;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.actionSystem.impl.PresentationFactory;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.actionSystem.impl.Utils;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ModernApplicationStarter;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vcs.ProjectLevelVcsManager;
import com.intellij.openapi.vcs.VcsDirectoryMapping;
import com.intellij.util.ui.UIUtil;
import com.intellij.vcs.git.actions.GitSingleRefActions;
import git4idea.GitRemoteBranch;
import git4idea.GitReference;
import git4idea.actions.branch.GitBranchActionsDataKeys;
import git4idea.repo.GitRepository;
import git4idea.repo.GitRepositoryManager;
import kotlin.Unit;
import kotlin.coroutines.Continuation;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.Graphics2D;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.RootPaneContainer;
import javax.swing.text.JTextComponent;

/** nocheckoutProbe &lt;report&gt; &lt;folder with work and server.git, made by build.ps1&gt;: merges there the way a user would, in Rider's own windows. */
public final class Probe extends ModernApplicationStarter {
    private PrintStream out;
    private int problems;
    /** The script no longer fits what is on the screen: waiting for more is pointless. */
    private static volatile boolean lost;
    Path work, server, pictures;
    Project project;
    GitRepository repository;
    final List<String> notifications = new CopyOnWriteArrayList<>(), dialogs = new CopyOnWriteArrayList<>();

    @Override
    public boolean isHeadless() {
        return true;
    }

    @Override
    public Object start(List<String> args, Continuation<? super Unit> continuation) {
        int exit = 1;
        try (PrintStream report = new PrintStream(args.get(1), StandardCharsets.UTF_8)) {
            out = report;
            try {
                pictures = Path.of(args.get(1)).getParent();
                work = Path.of(args.get(2)).resolve("work");
                server = Path.of(args.get(2)).resolve("server.git");
                run();
            } catch (Throwable e) {
                problems++;
                out.println("PROBLEM " + e);
                for (StackTraceElement at : e.getStackTrace()) if (at.getClassName().contains("nocheckout")) out.println("        " + at);
            }
            out.println(problems == 0 ? "OK" : problems + " PROBLEMS");
            exit = problems == 0 ? 0 : 1;
        } catch (Exception e) {
            e.printStackTrace();
        }
        Runtime.getRuntime().halt(exit);
        return Unit.INSTANCE;
    }

    void check(boolean ok, String what) {
        if (!ok) problems++;
        if (!ok && what.startsWith("window without")) lost = true;
        out.println((ok ? "ok      " : "PROBLEM ") + what);
        out.flush();
    }

    private void run() throws Exception {
        classes();
        project = ProjectUtil.openOrImport(work.resolve("probe.sln"));
        check(project != null, "Rider opens probe.sln");
        ApplicationManager.getApplication().invokeAndWait(() -> ProjectLevelVcsManager.getInstance(project).setDirectoryMappings(List.of(new VcsDirectoryMapping(work.toString().replace('\\', '/'), "Git"))));
        check(within(30, () -> !GitRepositoryManager.getInstance(project).getRepositories().isEmpty()), "Rider sees the repository");
        repository = GitRepositoryManager.getInstance(project).getRepositories().getFirst();
        project.getMessageBus().connect().subscribe(Notifications.TOPIC, new Notifications() {
            @Override
            public void notify(Notification n) {
                notifications.add(n.getTitle() + " | " + n.getContent());
            }
        });
        watch();
        menus();

        // Unity watches the files; nothing below may touch one.
        Map<String, String> before = files();
        merge();
        failures();
        kinds();
        new PullRequestProbe(this).run();
        Map<String, String> after = files();
        check(before.equals(after), "no file of the project changed, and none was written again");
        check(git(work, "status", "--porcelain").equals("M other.cs") || git(work, "status", "--porcelain").equals(" M other.cs"), "the uncommitted edit is as it was: " + git(work, "status", "--porcelain"));
        check(git(work, "branch", "--show-current").equals("main"), "still on main");
        check(script.isEmpty(), "every expected window came: " + script.size() + " missing");
    }

    // ---- menus

    private void menus() throws Exception {
        String wanted = "Merge Another Branch into This (No Checkout)...";
        for (String[] c : new String[][]{{"feature", "enabled"}, {"origin/feature", "enabled"}, {"main", "disabled"}, {"origin/main", "disabled"}, {"only-local", "disabled"}, {"other-name", "disabled"}}) {
            GitReference ref = repository.getBranches().findBranchByName(c[0]);
            Map<String, Presentation> shown = expand((ActionGroup) ActionManager.getInstance().getAction("Git.Branch"), ref);
            Presentation p = shown.get(wanted);
            check(p != null && p.isEnabled() == c[1].equals("enabled"), "menu of " + c[0] + ": " + (p == null ? "missing in " + shown.keySet() : (p.isEnabled() ? "enabled" : "disabled") + ", " + p.getDescription()));
        }
        popup(wanted);
        logTree(wanted);
        chooser();
    }

    /** The action itself, up to the list of branches to merge from. */
    private void chooser() throws Exception {
        AnAction action = ActionManager.getInstance().getAction("MergeWithoutCheckout.MergeInto");
        DataContext context = SimpleDataContext.builder().add(CommonDataKeys.PROJECT, project).add(GitBranchActionsDataKeys.AFFECTED_REPOSITORIES, List.of(repository))
                .add(GitBranchActionsDataKeys.SELECTED_REPOSITORY, repository).add(GitSingleRefActions.SELECTED_REF_DATA_KEY, repository.getBranches().findBranchByName("feature")).build();
        ApplicationManager.getApplication().invokeLater(() -> action.actionPerformed(com.intellij.openapi.actionSystem.AnActionEvent.createFromAnAction(action, null, "probe", context)));
        List<String> items = new CopyOnWriteArrayList<>();
        within(10, () -> onScreen(() -> {
            for (Window w : Window.getWindows()) if (w.isShowing()) for (javax.swing.JList<?> l : UIUtil.findComponentsOfType((JComponent) ((RootPaneContainer) w).getRootPane(), javax.swing.JList.class)) {
                for (int i = 0; i < l.getModel().getSize(); i++) items.add(String.valueOf(l.getModel().getElementAt(i)).replace("refs/remotes/", ""));
                items.add("selected " + String.valueOf(l.getSelectedValue()).replace("refs/remotes/", ""));
                w.dispose();
                return true;
            }
            return false;
        }));
        check(!items.isEmpty() && items.getFirst().equals("origin/main") && !items.contains("origin/feature") && items.getLast().equals("selected origin/main"), "branches to merge from, the one in use first: " + items);
    }

    private Map<String, Presentation> expand(ActionGroup group, GitReference ref) {
        DataContext context = SimpleDataContext.builder().add(CommonDataKeys.PROJECT, project).add(GitBranchActionsDataKeys.AFFECTED_REPOSITORIES, List.of(repository))
                .add(GitBranchActionsDataKeys.SELECTED_REPOSITORY, repository).add(GitSingleRefActions.SELECTED_REF_DATA_KEY, ref).build();
        return expand(group, context);
    }

    Map<String, Presentation> expand(ActionGroup group, DataContext context) {
        PresentationFactory looks = new PresentationFactory();
        Map<String, Presentation> shown = new TreeMap<>();
        ApplicationManager.getApplication().invokeAndWait(() -> {
            for (AnAction a : Utils.expandActionGroup(group, looks, Utils.createAsyncDataContext(context), "probe", ActionUiKind.POPUP)) if (looks.getPresentation(a).getText() != null) shown.put(looks.getPresentation(a).getText(), looks.getPresentation(a));
        });
        return shown;
    }

    /** What a click on a branch in the branch widget opens. */
    private void popup(String wanted) throws Exception {
        List<String> texts = new ArrayList<>();
        ApplicationManager.getApplication().invokeAndWait(() -> {
            try {
                ClassLoader l = GitSingleRefActions.class.getClassLoader();
                Object holder = null, companion = Class.forName("com.intellij.vcs.git.branch.popup.GitDefaultBranchesPopupStep", true, l).getField("Companion").get(null);
                Class<?> h = Class.forName("com.intellij.vcs.git.repo.GitRepositoriesHolder", true, l);
                for (var m : h.getDeclaredClasses()) if (m.getSimpleName().equals("Companion")) {
                    Object c = h.getField("Companion").get(null);
                    holder = Arrays.stream(m.getMethods()).filter(x -> x.getName().equals("getInstance")).findFirst().orElseThrow().invoke(c, project);
                }
                List<?> models = (List<?>) h.getMethod("getAll").invoke(holder);
                var create = Arrays.stream(companion.getClass().getMethods()).filter(m -> m.getName().equals("create")).findFirst().orElseThrow();
                Object[] a = new Object[create.getParameterCount()];
                for (int i = 0; i < a.length; i++) {
                    Class<?> t = create.getParameterTypes()[i];
                    a[i] = t == Project.class ? project : t == List.class ? models : t == java.util.Set.class ? java.util.Set.of() : t == boolean.class ? (Object) false : models.getFirst();
                }
                Object step = create.invoke(companion, a);
                Object next = Arrays.stream(step.getClass().getMethods()).filter(m -> m.getName().equals("onChosen") && m.getParameterCount() == 2).findFirst().orElseThrow().invoke(step, repository.getBranches().findBranchByName("feature"), false);
                for (Object v : ((com.intellij.openapi.ui.popup.ListPopupStep<?>) next).getValues()) texts.add(String.valueOf(v));
            } catch (ReflectiveOperationException e) {
                texts.add("" + e + " " + e.getCause());
            }
        });
        check(texts.stream().anyMatch(t -> t.contains(wanted)), "popup of the branch widget: " + texts);
    }

    /** The tree beside the Git log. It only fills in a real window, so its menu gets the data that a selected branch there would give. */
    private void logTree(String wanted) throws Exception {
        ClassLoader l = GitRepository.class.getClassLoader();
        String p = "git4idea.ui.branch.dashboard.";
        Object info = Arrays.stream(Class.forName(p + "BranchInfo", true, l).getConstructors()).filter(c -> c.getParameterCount() == 5).findFirst().orElseThrow()
                .newInstance(repository.getBranches().findBranchByName("feature"), false, false, Class.forName("com.intellij.vcs.git.branch.GitInOutCountersInProject", true, l).getConstructor(Map.class).newInstance(Map.of()), List.of(repository));
        Object branch = Arrays.stream(Class.forName(p + "BranchNodeDescriptor$Branch", true, l).getConstructors()).filter(c -> c.getParameterCount() == 2).findFirst().orElseThrow().newInstance(info, "feature");
        javax.swing.tree.TreePath[] paths = {new javax.swing.tree.TreePath(Class.forName(p + "BranchTreeNode", true, l).getConstructors()[0].newInstance(branch))};
        Object companion = Class.forName(p + "BranchesDashboardTreeController", true, l).getField("Companion").get(null);
        var keys = Arrays.stream(companion.getClass().getMethods()).filter(m -> m.getName().startsWith("snapshotSelectionActionsKeys")).findFirst().orElseThrow();
        DataContext context = com.intellij.openapi.actionSystem.CustomizedDataContext.withSnapshot(SimpleDataContext.getProjectContext(project), sink -> {
            try {
                keys.invoke(companion, sink, paths);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
        ActionGroup menu = (ActionGroup) Class.forName(p + "BranchesDashboardActions$BranchesTreeActionGroup", true, l).getConstructor().newInstance();
        Map<String, Presentation> shown = expand(menu, context);
        check(shown.containsKey(wanted) && shown.get(wanted).isEnabled(), "branch tree of the Log: " + shown.keySet());
    }

    // ---- merging

    private void merge() throws Exception {
        String old = git(server, "rev-parse", "feature"), otherName = git(work, "rev-parse", "other-name");
        expect("Resolve Conflicts", d -> {
            check(!enabled(d, "Continue"), "Continue waits for the conflicts: " + texts(d));
            check(texts(d).contains("Main.unity: a wrong line"), "warns about the scene");
            draw(d, "conflicts.png");
            return press(d, "Resolve...");
        });
        expect("Main.unity", d -> press(d, "Accept Right"));
        expect("Resolve Conflicts", d -> {
            draw(d, "conflicts-2.png");
            return press(d, "Resolve...");
        });
        expect("Oyuncu.cs", d -> {
            draw(d, "merge.png");
            check(texts(d).contains("Target: feature") && texts(d).contains("Source: main"), "titles of the merge window: " + texts(d));
            result(d, "a\nboth ğ\nc\n");
            return press(d, "Apply Changes");
        });
        // Rider asks because the conflict was not decided with its own arrows.
        expect("Apply Changes", d -> press(d, "Apply Changes and Mark Resolved"));
        expect("Resolve Conflicts", d -> press(d, "Continue"));
        expect("Merge Without Checkout", d -> {
            draw(d, "confirm.png");
            check(git(server, "rev-parse", "feature").equals(old), "nothing is pushed before the confirmation");
            type(d, "Merge: ışık ğüş");
            return press(d, "Commit and Push");
        });
        begin("feature", "main");
        check(within(40, () -> notifications.stream().anyMatch(n -> n.contains("Merged and pushed as"))), "says that it is done: " + notifications + "\n" + String.join("\n", dialogs));
        check(git(server, "show", "feature:Assets/Oyuncu.cs").equals("a\nboth ğ\nc"), "the resolved script is on the server: " + git(server, "show", "feature:Assets/Oyuncu.cs"));
        check(git(server, "show", "feature:Assets/Main.unity").equals("x: main"), "the scene is the source's");
        check(git(server, "log", "-1", "--format=%s|%P", "feature").equals("Merge: ışık ğüş|" + old + " " + git(work, "rev-parse", "origin/main")), "message and parents: " + git(server, "log", "-1", "--format=%s|%P", "feature"));
        check(git(work, "rev-parse", "feature").equals(git(server, "rev-parse", "feature")), "the local branch followed");
        check(git(work, "rev-parse", "other-name").equals(otherName), "a branch of another name that follows it neither blocked the merge nor moved");
    }

    private void failures() throws Exception {
        String old = git(server, "rev-parse", "refused");
        notifications.clear();
        // The server says no, then somebody else is faster, then it works.
        expect("Resolve Conflicts", d -> press(d, "Resolve..."));
        expect("one.cs", d -> press(d, "Accept Left"));
        expect("Resolve Conflicts", d -> press(d, "Resolve..."));
        expect("two.cs", d -> press(d, "Accept Left"));
        expect("Resolve Conflicts", d -> press(d, "Continue"));
        Path hook = server.resolve("hooks/pre-receive");
        Files.writeString(hook, "#!/bin/sh\necho 'this branch is protected' >&2\nexit 1\n");
        expect("Merge Without Checkout", d -> press(d, "Commit and Push"));
        expect("Merge Without Checkout", d -> {
            draw(d, "refused.png");
            check(texts(d).contains("this branch is protected"), "the server's reason is shown: " + texts(d));
            check(git(server, "rev-parse", "refused").equals(old), "nothing was pushed");
            Files.delete(hook);
            git(server.resolveSibling("other"), "push", "-q", "origin", "HEAD:refused");
            // The next fetch fails too, as without a network.
            git(server, "branch", "-m", "main", "away");
            return press(d, "Retry");
        });
        expect("Merge Without Checkout", d -> {
            check(texts(d).contains("refs/heads/main") && texts(d).contains("2 resolved files"), "a failed fetch keeps the answers: " + texts(d));
            git(server, "branch", "-m", "away", "main");
            return press(d, "Retry");
        });
        expect("Resolve Conflicts", d -> {
            draw(d, "moved.png");
            check(texts(d).contains("Somebody pushed to refused meanwhile") && !enabled(d, "Continue"), "made again on the new commit: " + texts(d));
            return press(d, "Resolve...");
        });
        expect("two.cs", d -> press(d, "Accept Left"));
        expect("Resolve Conflicts", d -> press(d, "Continue"));
        expect("Merge Without Checkout", d -> press(d, "Commit and Push"));
        begin("refused", "main");
        check(within(60, () -> notifications.stream().anyMatch(n -> n.contains("Merged and pushed as"))), "pushed in the end: " + notifications);
        check(git(server, "log", "--format=%s", "refused").contains("somebody else") && git(server, "show", "refused:two.cs").equals("somebody"), "with the other commit in it");

        // Closing the merge window, going back, and giving up.
        String before = git(server, "for-each-ref"), local = git(work, "for-each-ref");
        expect("Resolve Conflicts", d -> press(d, "Resolve..."));
        expect("one.cs", d -> press(d, "Cancel"));
        expect("Resolve Conflicts", d -> {
            check(!enabled(d, "Continue"), "a closed merge window leaves the file open: " + texts(d));
            return press(d, "Resolve...");
        });
        expect("one.cs", d -> press(d, "Accept Right"));
        expect("Resolve Conflicts", d -> press(d, "Continue"));
        expect("Merge Without Checkout", d -> press(d, "Back"));
        expect("Resolve Conflicts", d -> {
            check(enabled(d, "Continue"), "Back keeps the answers");
            return press(d, "Cancel");
        });
        expect("Merge Without Checkout", d -> press(d, "Cancel the Merge"));
        begin("cancelled", "main");
        check(within(40, script::isEmpty), "cancelled: " + script.size() + " windows missing");
        Thread.sleep(500);
        check(git(server, "for-each-ref").equals(before) && git(work, "for-each-ref").equals(local), "cancelling leaves every branch as it was");
    }

    private void kinds() throws Exception {
        notifications.clear();
        expect("Merge Without Checkout", d -> {
            draw(d, "unsupported.png");
            check(texts(d).contains("logo.png") && texts(d).contains("binary file"), "a binary conflict is named: " + texts(d));
            return press(d, "OK");
        });
        begin("binary", "main");
        check(within(30, script::isEmpty), "binary");

        expect("Merge Without Checkout", d -> {
            check(texts(d).contains("Fast-forward"), "fast-forward: " + texts(d));
            draw(d, "forward.png");
            return press(d, "Push");
        });
        begin("behind", "main");
        check(within(30, () -> notifications.stream().anyMatch(n -> n.contains("Fast-forwarded to"))) && git(server, "rev-parse", "behind").equals(git(server, "rev-parse", "main")), "fast-forwarded: " + notifications);

        begin("behind", "main");
        check(within(30, () -> notifications.stream().anyMatch(n -> n.contains("already contains everything"))), "up to date: " + notifications);

        expect("Merge Without Checkout", d -> {
            check(texts(d).contains("1 commit that is not pushed"), "own commits stop it: " + texts(d));
            return press(d, "OK");
        });
        begin("ahead", "main");
        check(within(30, script::isEmpty), "unpushed commits");

        expect("Merge Without Checkout", d -> {
            check(texts(d).contains("local ahead is not pushed"), "a source with unpushed commits warns: " + texts(d));
            return press(d, "Cancel");
        });
        begin("clean", "ahead");
        check(within(30, script::isEmpty), "source with unpushed commits");
    }

    private void begin(String target, String source) {
        GitRemoteBranch to = repository.getBranches().findRemoteBranch("origin/" + target), from = repository.getBranches().findRemoteBranch("origin/" + source);
        ApplicationManager.getApplication().invokeAndWait(() -> MergeFlow.begin(project, repository, to, from, () -> {}));
    }

    // ---- windows

    interface Answer {
        boolean give(Dialog d) throws Exception;
    }

    record Step(Predicate<Dialog> window, Answer answer) {
    }

    final ConcurrentLinkedQueue<Step> script = new ConcurrentLinkedQueue<>();

    void expect(String title, Answer answer) {
        // A merge window is ready once its result can be applied.
        expect(d -> String.valueOf(d.getTitle()).contains(title) && (buttons(d).stream().noneMatch(b -> "Apply Changes".equals(b.getText())) || enabled(d, "Apply Changes")), answer);
    }

    private void expect(Predicate<Dialog> window, Answer answer) {
        script.add(new Step(window, answer));
    }

    /** Plays the script; a window nobody expects is reported and closed. */
    private void watch() {
        Thread t = new Thread(() -> {
            Dialog last = null;
            int patience = 0;
            while (true) {
                Dialog top = null;
                for (Window w : Window.getWindows()) if (w instanceof Dialog d && d.isShowing() && d.isModal()) top = d;
                if (top != null) {
                    Dialog d = top;
                    patience = d == last ? patience + 1 : 0;
                    last = d;
                    boolean tired = patience > 60;
                    // Not invokeAndWait: a button opens the next window and only returns when that is closed.
                    java.util.concurrent.CountDownLatch looked = new java.util.concurrent.CountDownLatch(1);
                    ApplicationManager.getApplication().invokeLater(() -> {
                        try {
                            if (!d.isShowing()) return;
                            // Rider's own survey, which a new Rider shows at some point.
                            if (String.valueOf(d.getTitle()).contains("Feedback")) {
                                d.dispose();
                                return;
                            }
                            Step s = script.peek();
                            boolean fits = s != null && s.window.test(d);
                            if (!fits && !tired) return;
                            dialogs.add(d.getTitle() + ": " + texts(d));
                            if (fits) script.poll();
                            looked.countDown();
                            if (!fits || !s.answer.give(d)) {
                                check(false, "window without an answer: " + dialogs.getLast());
                                d.dispose();
                            }
                        } catch (Exception e) {
                            check(false, "in " + d.getTitle() + ": " + e);
                            d.dispose();
                        } finally {
                            looked.countDown();
                        }
                    }, ModalityState.any());
                    try {
                        looked.await(5, java.util.concurrent.TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                try {
                    Thread.sleep(150);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }, "window watch");
        t.setDaemon(true);
        t.start();
    }

    private static List<JButton> buttons(Dialog d) {
        return UIUtil.findComponentsOfType((JComponent) ((RootPaneContainer) d).getContentPane(), JButton.class);
    }

    private static boolean enabled(Dialog d, String text) {
        return buttons(d).stream().anyMatch(b -> text.equals(b.getText()) && b.isEnabled());
    }

    static boolean press(Dialog d, String text) {
        for (JButton b : buttons(d)) if (text.equals(b.getText()) && b.isEnabled()) {
            b.doClick();
            return true;
        }
        return false;
    }

    private static void type(Dialog d, String text) {
        for (JTextComponent t : UIUtil.findComponentsOfType((JComponent) ((RootPaneContainer) d).getContentPane(), JTextComponent.class)) if (t.isEditable()) t.setText(text);
    }

    /** Types into the middle of the merge window. */
    private void result(Dialog d, String text) {
        for (Editor e : EditorFactory.getInstance().getAllEditors())
            if (javax.swing.SwingUtilities.isDescendingFrom(e.getComponent(), d) && !e.isViewer() && e.getDocument().isWritable()) {
                WriteCommandAction.runWriteCommandAction(project, () -> e.getDocument().setText(text));
                return;
            }
        check(false, "the merge window has an editor to type in");
    }

    static String texts(Component c) {
        StringBuilder b = new StringBuilder();
        if (c instanceof JTextComponent t) b.append(t.getText().replaceAll("<[^>]*>", " ").replaceAll("\\s+", " ")).append(' ');
        else if (c instanceof JLabel l && l.getText() != null) b.append(l.getText().replaceAll("<[^>]*>", " ")).append(' ');
        else if (c instanceof AbstractButton k && k.getText() != null && !k.getText().isEmpty()) b.append(k.isEnabled() ? "[" : "[-").append(k.getText()).append("] ");
        if (c instanceof Container x) for (Component child : x.getComponents()) b.append(texts(child));
        return b.toString();
    }

    private void draw(Dialog d, String file) throws Exception {
        BufferedImage image = new BufferedImage(Math.max(1, d.getWidth()), Math.max(1, d.getHeight()), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        d.printAll(g);
        g.dispose();
        ImageIO.write(image, "png", pictures.resolve(file).toFile());
    }

    // ---- helpers

    /** Loads every class of the plugin and what its members mention, as Rider would when it needs them. */
    private void classes() throws Exception {
        int n = 0;
        for (Class<?> one : List.of(MergeFlow.class, com.byteplugins.nocheckout.github.ConflictRows.class)) try (var jar = new java.util.jar.JarFile(com.intellij.openapi.application.PathManager.getJarPathForClass(one))) {
            for (var e : java.util.Collections.list(jar.entries())) {
                if (!e.getName().endsWith(".class")) continue;
                try {
                    Class<?> c = Class.forName(e.getName().replace('/', '.').replaceAll("\\.class$", ""), true, one.getClassLoader());
                    c.getDeclaredMethods();
                    c.getDeclaredFields();
                    c.getDeclaredConstructors();
                    n++;
                } catch (LinkageError x) {
                    check(false, e.getName() + ": " + x);
                }
            }
        }
        check(n > 10, n + " classes load in Rider");
    }

    /** Time and size of every file outside .git, and of git's own index. Rider's project settings are its own business. */
    private Map<String, String> files() throws Exception {
        Map<String, String> all = new TreeMap<>();
        try (var s = Files.walk(work)) {
            for (Path p : s.filter(Files::isRegularFile).toList()) {
                String rel = work.relativize(p).toString().replace('\\', '/');
                if (!rel.startsWith(".git/") && !rel.startsWith(".idea/")) all.put(rel, Files.getLastModifiedTime(p) + " " + Files.size(p));
            }
        }
        return all;
    }

    static String git(Path in, String... args) throws Exception {
        List<String> c = new ArrayList<>(List.of("git"));
        c.addAll(List.of(args));
        Process p = new ProcessBuilder(c).directory(in.toFile()).redirectErrorStream(true).start();
        p.getOutputStream().close();
        String s = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).stripTrailing();
        p.waitFor();
        return s;
    }

    static List<String> lines(Path in, String... args) {
        try {
            return git(in, args).lines().toList();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static boolean onScreen(BooleanSupplier test) {
        boolean[] answer = {false};
        ApplicationManager.getApplication().invokeAndWait(() -> answer[0] = test.getAsBoolean());
        return answer[0];
    }

    static boolean within(int seconds, BooleanSupplier done) throws InterruptedException {
        for (int i = 0; i < seconds * 10; i++, Thread.sleep(100)) {
            if (done.getAsBoolean()) return true;
            if (lost) throw new IllegalStateException("stopped: a window was not answered");
        }
        return done.getAsBoolean();
    }
}
