package com.byteplugins.nocheckout.probe;

import com.intellij.collaboration.ui.Either;
import com.intellij.collaboration.ui.codereview.CodeReviewProgressRendererComponent;
import com.intellij.collaboration.ui.codereview.CodeReviewProgressTreeModelFromDetails;
import com.intellij.collaboration.ui.codereview.changes.CodeReviewChangeListComponentFactory;
import com.intellij.collaboration.ui.codereview.details.CodeReviewDetailsStatusComponentFactory;
import com.intellij.collaboration.ui.codereview.details.model.CodeReviewChangeDetails;
import com.intellij.collaboration.ui.codereview.details.model.CodeReviewChangeListViewModel;
import com.intellij.collaboration.util.RefComparisonChange;
import com.intellij.ide.DataManager;
import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.vcs.FilePath;
import com.intellij.openapi.vcs.LocalFilePath;
import com.intellij.openapi.vcs.changes.ui.AsyncChangesTree;
import com.intellij.openapi.vcs.changes.ui.ChangesBrowserNode;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.ui.tree.ui.CustomBoundsTreeUI;
import com.intellij.ui.ColoredTreeCellRenderer;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.panels.Wrapper;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;
import com.intellij.ui.hover.TreeHoverListener;
import com.intellij.util.ui.UIUtil;
import git4idea.GitRevisionNumber;
import kotlin.Unit;
import kotlinx.coroutines.CoroutineScope;
import kotlinx.coroutines.CoroutineScopeKt;
import kotlinx.coroutines.Dispatchers;
import kotlinx.coroutines.channels.BufferOverflow;
import kotlinx.coroutines.flow.MutableStateFlow;
import kotlinx.coroutines.flow.SharedFlowKt;
import kotlinx.coroutines.flow.StateFlowKt;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.ActionListener;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.RootPaneContainer;
import javax.swing.SwingUtilities;
import javax.swing.tree.TreePath;

/** The marks in Rider's own list of changed files, and looking at the conflicts. */
final class ConflictListProbe {
    private static final List<String> ALL = List.of("Assets/Main.unity", "Assets/Oyuncu.cs", "logo.png", "one.cs", "two.cs");
    private final Probe p;
    private final PullRequestProbe pr;
    private final List<String> viewed = new CopyOnWriteArrayList<>();
    private AsyncChangesTree tree;
    private JComponent row;
    private Wrapper changes;

    ConflictListProbe(Probe p, PullRequestProbe pr) {
        this.p = p;
        this.pr = pr;
    }

    void run() throws Exception {
        String head = Probe.git(p.server, "rev-parse", "look"), untouched = untouched();
        pr.number = 8;
        pr.shown = PullRequestProbe.pull("look", "team/game", head);
        MutableStateFlow<Boolean> conflicts = StateFlowKt.MutableStateFlow(true);
        CoroutineScope scope = CoroutineScopeKt.CoroutineScope(Dispatchers.getMain());
        ToolWindow window = open(scope, conflicts, head);

        p.check(Probe.within(20, () -> marked().equals(ALL)), "files in conflict are marked in Rider's list: " + marked() + " of " + rows());
        p.check(rows().get("Assets/Oyuncu.cs").endsWith("  conflict") && !rows().get("fine.cs").contains("conflict"), "with a word: " + rows());
        draw(tree, "list.png");
        checkbox();
        menu();

        action("Assets/Oyuncu.cs");
        List<String> texts = shownTexts("a\nlook\nc\n");
        p.check(texts.equals(List.of("a\nlook\nc\n", "a\nb\nc\n", "a\nmain\nc\n")), "both sides and what they started from: " + texts);
        p.check(writable() == 0, "nothing can be edited there");
        drawDiff("conflict.png");
        close();
        action("two.cs");
        texts = shownTexts("main\n");
        p.check(texts.equals(List.of("", "base\n", "main\n")) && diffText().contains("Deleted in look, changed in main"), "a deleted file: " + texts + " " + diffText());
        drawDiff("conflict-deleted.png");
        close();
        action("logo.png");
        p.check(Probe.within(15, () -> diffText().contains("binary file")), "a binary file: " + diffText());
        drawDiff("conflict-binary.png");
        close();
        action("Assets/Main.unity");
        p.check(shownTexts("x: look\n").size() == 3, "a scene");
        close();
        chooser();
        p.check(untouched().equals(untouched), "looking moved no branch and left the index alone");

        // The list still shows the old commit, or the new one is there but not looked at yet.
        pr.shown = PullRequestProbe.pull("look", "team/game", "0".repeat(40));
        p.check(marked().isEmpty(), "no marks for another commit than the one that was looked at: " + marked());
        Path other = p.server.resolveSibling("other");
        Probe.git(other, "switch", "-q", "look");
        Files.writeString(other.resolve("one.cs"), "base\n");
        Probe.git(other, "-c", "user.name=o", "-c", "user.email=o@example.com", "commit", "-qam", "takes one.cs back");
        Probe.git(other, "push", "-q", "origin", "look", "look:refs/pull/8/head");
        pr.shown = PullRequestProbe.pull("look", "team/game", Probe.git(p.server, "rev-parse", "look"));
        p.check(marked().isEmpty(), "none before the new commit was looked at: " + marked());
        pr.reload.tryEmit(Unit.INSTANCE);
        p.check(Probe.within(20, () -> marked().equals(List.of("Assets/Main.unity", "Assets/Oyuncu.cs", "logo.png", "two.cs"))), "marks follow a push to the pull request: " + marked());
        AsyncChangesTree old = tree;
        ApplicationManager.getApplication().invokeAndWait(() -> list(scope, model(head)));
        p.check(tree != old && Probe.within(10, () -> marked().equals(List.of("Assets/Main.unity", "Assets/Oyuncu.cs", "logo.png", "two.cs"))), "marks are in a new list that takes the place of the old one: " + marked() + " of " + rows().keySet());

        conflicts.setValue(false);
        p.check(Probe.within(10, () -> marked().isEmpty()), "no marks without a conflict: " + marked());
        pr.reload.tryEmit(Unit.INSTANCE);
        Thread.sleep(1500);
        p.check(marked().isEmpty(), "and none after it is loaded again");
        ApplicationManager.getApplication().invokeAndWait(() -> window.hide());
        CoroutineScopeKt.cancel(scope, null);
    }

    private ToolWindow open(CoroutineScope scope, MutableStateFlow<Boolean> conflicts, String head) {
        ToolWindow window = ToolWindowManager.getInstance(p.project).getToolWindow("Pull Requests");
        ActionListener nothing = e -> {};
        Either<String, ActionListener> resolve = Either.Companion.right(nothing);
        ApplicationManager.getApplication().invokeAndWait(() -> {
            window.show();
            JPanel details = pr.new Details();
            Content c = ContentFactory.getInstance().createContent(details, "#8", false);
            window.getContentManager().addContent(c);
            window.getContentManager().setSelectedContent(c);
            row = CodeReviewDetailsStatusComponentFactory.INSTANCE.createConflictsComponent(scope, conflicts, StateFlowKt.MutableStateFlow(resolve), StateFlowKt.MutableStateFlow(false));
            JPanel statuses = new JPanel(new BorderLayout());
            statuses.add(row);
            details.add(statuses, BorderLayout.SOUTH);
            CodeReviewChangeListViewModel vm = model(head);
            changes = new Wrapper();
            details.add(changes);
            list(scope, vm);
        });
        return window;
    }

    private void list(CoroutineScope scope, CodeReviewChangeListViewModel vm) {
        tree = CodeReviewChangeListComponentFactory.INSTANCE.createIn(scope, vm, new CodeReviewProgressTreeModelFromDetails(scope, (CodeReviewChangeListViewModel.WithDetails) vm), "nothing");
        tree.installPopupHandler((ActionGroup) ActionManager.getInstance().getAction("Github.PullRequest.Changes.Popup"));
        changes.setContent(new JBScrollPane(tree));
        changes.revalidate();
    }

    private CodeReviewChangeListViewModel model(String head) {
        GitRevisionNumber before = new GitRevisionNumber(git("rev-parse", "origin/behind")), after = new GitRevisionNumber(head);
        Map<RefComparisonChange, CodeReviewChangeDetails> details = new LinkedHashMap<>();
        for (String line : Probe.lines(p.server, "diff", "--name-status", "--no-renames", head + "~1", head)) {
            FilePath path = new LocalFilePath(p.repository.getRoot().getPath() + "/" + line.substring(2), false);
            details.put(new RefComparisonChange(before, line.startsWith("A") ? null : path, after, line.startsWith("D") ? null : path), new CodeReviewChangeDetails(false, 0));
        }
        Map<String, Object> answers = Map.of("getProject", p.project, "getChanges", List.copyOf(details.keySet()), "getSelectionRequests", SharedFlowKt.MutableSharedFlow(0, 0, BufferOverflow.SUSPEND),
                "getChangesSelection", StateFlowKt.MutableStateFlow(null), "getDetailsByChange", StateFlowKt.MutableStateFlow(details), "canEdit", true);
        InvocationHandler all = (self, method, args) -> {
            if (method.getName().equals("setViewedState")) for (Object c : (Iterable<?>) args[0]) viewed.add(name((RefComparisonChange) c));
            if (method.getName().equals("hashCode")) return System.identityHashCode(self);
            if (method.getName().equals("equals")) return self == args[0];
            return answers.get(method.getName());
        };
        return (CodeReviewChangeListViewModel) Proxy.newProxyInstance(CodeReviewChangeListViewModel.class.getClassLoader(), new Class<?>[]{CodeReviewChangeListViewModel.WithDetails.class, CodeReviewChangeListViewModel.WithViewedState.class}, all);
    }

    private String git(String... args) {
        return Probe.lines(p.work, args).getFirst();
    }

    private String name(RefComparisonChange c) {
        FilePath path = c.getFilePathAfter() == null ? c.getFilePathBefore() : c.getFilePathAfter();
        return path.getPath().substring(p.repository.getRoot().getPath().length() + 1);
    }

    private String untouched() throws Exception {
        Path fetched = p.work.resolve(".git/FETCH_HEAD");
        return Probe.git(p.work, "for-each-ref") + Probe.git(p.work, "ls-files", "-s") + (Files.exists(fetched) ? Files.getLastModifiedTime(fetched) : "");
    }

    // ---- the list

    private interface Row {
        void visit(RefComparisonChange change, TreePath path, Component rendered);
    }

    private void each(Row todo) {
        ApplicationManager.getApplication().invokeAndWait(() -> {
            for (int i = 0; i < tree.getRowCount(); i++) {
                TreePath path = tree.getPathForRow(i);
                if (path.getLastPathComponent() instanceof ChangesBrowserNode<?> n && n.getUserObject() instanceof RefComparisonChange c)
                    todo.visit(c, path, tree.getCellRenderer().getTreeCellRendererComponent(tree, n, false, false, true, i, false));
            }
        });
    }

    private Map<String, String> rows() {
        Map<String, String> all = new TreeMap<>();
        each((change, path, c) -> all.put(name(change), UIUtil.findComponentOfType((JComponent) c, ColoredTreeCellRenderer.class).getCharSequence(false).toString()));
        return all;
    }

    private List<String> marked() {
        TreeSet<String> all = new TreeSet<>();
        each((change, path, c) -> {
            ColoredTreeCellRenderer text = UIUtil.findComponentOfType((JComponent) c, ColoredTreeCellRenderer.class);
            var first = text.iterator();
            first.next();
            if (com.intellij.ui.SimpleTextAttributes.ERROR_ATTRIBUTES.getFgColor().equals(first.getTextAttributes().getFgColor()) && text.getCharSequence(false).toString().endsWith("conflict")) all.add(name(change));
        });
        return List.copyOf(all);
    }

    private void checkbox() {
        select("one.cs");
        each((change, path, plain) -> {
            if (!name(change).equals("one.cs")) return;
            Rectangle at = ((CustomBoundsTreeUI) tree.getUI()).getActualPathBounds(tree, path);
            TreeHoverListener.DEFAULT.mouseMoved(tree, at.x + 5, at.y + at.height / 2);
            Component c = tree.getCellRenderer().getTreeCellRendererComponent(tree, path.getLastPathComponent(), true, false, true, tree.getRowForPath(path), true);
            if (!(c instanceof CodeReviewProgressRendererComponent own)) return;
            Rectangle box = own.getReadCheckboxBounds(at.getSize());
            if (box == null) return;
            tree.dispatchEvent(new MouseEvent(tree, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0, at.x + (int) box.getCenterX(), at.y + (int) box.getCenterY(), 1, false, MouseEvent.BUTTON1));
        });
        p.check(viewed.equals(List.of("one.cs")), "the check box of a marked file still works: " + viewed);
    }

    private DataContext select(String file) {
        each((change, path, c) -> {
            if (name(change).equals(file)) tree.setSelectionPath(path);
        });
        DataContext[] context = new DataContext[1];
        ApplicationManager.getApplication().invokeAndWait(() -> context[0] = DataManager.getInstance().getDataContext(tree));
        return context[0];
    }

    private void menu() {
        ActionGroup menu = (ActionGroup) ActionManager.getInstance().getAction("Github.PullRequest.Changes.Popup");
        p.check(p.expand(menu, select("one.cs")).containsKey("Show Conflict"), "in the menu of a marked file: " + p.expand(menu, select("one.cs")).keySet());
        p.check(!p.expand(menu, select("fine.cs")).containsKey("Show Conflict"), "and not in that of another: " + p.expand(menu, select("fine.cs")).keySet());
    }

    // ---- the diff window

    private void action(String file) {
        AnAction a = ActionManager.getInstance().getAction("MergeWithoutCheckout.ShowConflict");
        DataContext context = select(file);
        ApplicationManager.getApplication().invokeLater(() -> a.actionPerformed(AnActionEvent.createFromAnAction(a, null, "probe", context)));
    }

    private void chooser() throws Exception {
        ApplicationManager.getApplication().invokeLater(() -> {
            for (ActionLink l : UIUtil.findComponentsOfType(row, ActionLink.class)) if (l.getText().equals("Show conflicts")) l.doClick();
        });
        List<String> items = new CopyOnWriteArrayList<>();
        Probe.within(20, () -> Probe.onScreen(() -> {
            for (Window w : Window.getWindows()) if (w.isShowing() && w instanceof RootPaneContainer c) for (JList<?> l : UIUtil.findComponentsOfType(c.getRootPane(), JList.class)) {
                if (l.getModel().getSize() == 0 || !(l.getModel().getElementAt(0) instanceof com.byteplugins.nocheckout.core.Clash)) continue;
                for (int i = 0; i < l.getModel().getSize(); i++) items.add(((com.byteplugins.nocheckout.core.Clash) l.getModel().getElementAt(i)).path());
                save(c.getRootPane(), "chooser.png");
                l.setSelectedIndex(items.indexOf("one.cs"));
                l.dispatchEvent(new java.awt.event.KeyEvent(l, java.awt.event.KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, java.awt.event.KeyEvent.VK_ENTER, '\n'));
                return true;
            }
            return false;
        }));
        p.check(new TreeSet<>(items).equals(new TreeSet<>(ALL)), "Show conflicts lists them all: " + items);
        List<String> texts = shownTexts("look\n");
        p.check(texts.equals(List.of("look\n", "base\n", "main\n")), "and opens the chosen one: " + texts);
        close();
    }

    private List<Editor> editors() {
        List<Editor> all = new ArrayList<>();
        for (Editor e : EditorFactory.getInstance().getAllEditors()) if (e.getProject() == p.project && e.getComponent().isShowing()) all.add(e);
        all.sort(java.util.Comparator.comparingInt(e -> e.getComponent().getLocationOnScreen().x));
        return all;
    }

    /** From left to right, once {@code expected} is among them. */
    private List<String> shownTexts(String expected) throws Exception {
        List<String> texts = new ArrayList<>();
        Probe.within(20, () -> Probe.onScreen(() -> {
            texts.clear();
            for (Editor e : editors()) texts.add(e.getDocument().getText());
            return texts.size() == 3 && texts.contains(expected);
        }));
        return texts;
    }

    private long writable() {
        long[] n = new long[1];
        ApplicationManager.getApplication().invokeAndWait(() -> n[0] = editors().stream().filter(e -> !e.isViewer() && e.getDocument().isWritable()).count());
        return n[0];
    }

    /** Rider opens it as a tab of the main window or as a window of its own. */
    private JComponent diff() {
        for (Window w : Window.getWindows()) if (w.isShowing() && w instanceof RootPaneContainer c) {
            for (JComponent d : UIUtil.findComponentsOfType(c.getRootPane(), JComponent.class)) if (d.isShowing() && d.getClass().getName().startsWith("com.intellij.diff.impl.DiffRequestProcessor$")) return d;
        }
        return null;
    }

    private String diffText() {
        String[] text = {""};
        ApplicationManager.getApplication().invokeAndWait(() -> {
            JComponent d = diff();
            if (d != null) text[0] = Probe.texts(d);
        });
        return text[0];
    }

    private void drawDiff(String file) throws Exception {
        Thread.sleep(1000);
        ApplicationManager.getApplication().invokeAndWait(() -> {
            if (diff() != null) save(diff(), file);
        });
    }

    private void close() throws Exception {
        ApplicationManager.getApplication().invokeAndWait(() -> {
            var manager = com.intellij.openapi.fileEditor.FileEditorManager.getInstance(p.project);
            for (var f : manager.getOpenFiles()) manager.closeFile(f);
            JComponent d = diff();
            if (d != null) SwingUtilities.getWindowAncestor(d).dispose();
        });
        p.check(Probe.within(5, () -> Probe.onScreen(() -> diff() == null)), "closed");
    }

    private void draw(JComponent c, String file) {
        ApplicationManager.getApplication().invokeAndWait(() -> save(c, file));
    }

    private void save(JComponent c, String file) {
        BufferedImage image = new BufferedImage(Math.max(1, c.getWidth()), Math.max(1, c.getHeight()), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        c.printAll(g);
        g.dispose();
        try {
            ImageIO.write(image, "png", p.pictures.resolve(file).toFile());
        } catch (java.io.IOException e) {
            p.check(false, file + ": " + e);
        }
    }
}
