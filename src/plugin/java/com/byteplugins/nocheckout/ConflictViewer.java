package com.byteplugins.nocheckout;

import com.byteplugins.nocheckout.core.Clash;
import com.byteplugins.nocheckout.core.GitException;
import com.intellij.diff.DiffContentFactory;
import com.intellij.diff.DiffDialogHints;
import com.intellij.diff.DiffManager;
import com.intellij.diff.chains.DiffRequestProducer;
import com.intellij.diff.chains.SimpleDiffRequestChain;
import com.intellij.diff.chains.SimpleDiffRequestProducer;
import com.intellij.diff.contents.DiffContent;
import com.intellij.diff.requests.DiffRequest;
import com.intellij.diff.requests.MessageDiffRequest;
import com.intellij.diff.requests.SimpleDiffRequest;
import com.intellij.diff.util.DiffUserDataKeys;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.popup.JBPopup;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.ui.ColoredListCellRenderer;
import com.intellij.ui.EditorNotificationPanel;
import com.intellij.ui.SimpleTextAttributes;

import java.util.List;
import javax.swing.JList;

/** Shows conflicts in Rider's own diff window, where nothing can be edited. */
public final class ConflictViewer {
    public interface Reader {
        Clash.View read(Clash clash) throws GitException;
    }

    private final Project project;
    private final Reader reader;
    private final List<Clash> clashes;
    private final String target, source;

    public ConflictViewer(Project project, Reader reader, List<Clash> clashes, String target, String source) {
        this.project = project;
        this.reader = reader;
        this.clashes = clashes;
        this.target = target;
        this.source = source;
    }

    public JBPopup chooser() {
        return JBPopupFactory.getInstance().createPopupChooserBuilder(clashes)
                .setTitle("Conflicts: " + direction())
                .setRenderer(new ColoredListCellRenderer<>() {
                    @Override
                    protected void customizeCellRenderer(JList<? extends Clash> list, Clash c, int index, boolean selected, boolean focus) {
                        int slash = c.path().lastIndexOf('/');
                        setIcon(FileTypeManager.getInstance().getFileTypeByFileName(name(c)).getIcon());
                        append(name(c));
                        if (slash > 0) append("  " + c.path().substring(0, slash), SimpleTextAttributes.GRAYED_ATTRIBUTES);
                        append("  " + state(c), SimpleTextAttributes.ERROR_ATTRIBUTES);
                    }
                })
                .setNamerForFiltering(Clash::path)
                .setSelectedValue(clashes.getFirst(), true)
                .setItemChosenCallback(this::open)
                .createPopup();
    }

    public void open(Clash clash) {
        List<DiffRequestProducer> all = clashes.stream().map(c -> SimpleDiffRequestProducer.create(c.path(), () -> request(c))).toList();
        DiffManager.getInstance().showDiff(project, SimpleDiffRequestChain.fromProducers(all, Math.max(0, clashes.indexOf(clash))), DiffDialogHints.DEFAULT);
    }

    private DiffRequest request(Clash c) throws GitException {
        Clash.View v = reader.read(c);
        String title = c.path() + "   " + direction();
        if (v.obstacle() != null) return new MessageDiffRequest(title, c.path() + " is in conflict and cannot be shown as text: " + v.obstacle() + "." + (state(c).equals(v.obstacle()) ? "" : "\n" + sentence(state(c))));
        SimpleDiffRequest r = new SimpleDiffRequest(title, List.of(content(c, v.ours()), content(c, v.base()), content(c, v.theirs())),
                List.of(side("Pull request: " + target, v.ours()), side("Common ancestor", v.base()), side("Base branch: " + source, v.theirs())));
        r.putUserData(DiffUserDataKeys.FORCE_READ_ONLY, true);
        r.putUserData(DiffUserDataKeys.THREESIDE_DIFF_COLORS_MODE, DiffUserDataKeys.ThreeSideDiffColors.MERGE_CONFLICT);
        boolean plain = v.base() != null && v.ours() != null && v.theirs() != null && c.names().size() == 1;
        if (!plain || v.note() != null) {
            String text = sentence(state(c)) + (c.names().size() == 1 ? "" : " Names: " + String.join(", ", c.names().stream().sorted().toList()) + ".") + (v.note() == null ? "" : " " + sentence(v.note()));
            r.putUserData(DiffUserDataKeys.NOTIFICATION_PROVIDERS, List.of(viewer -> new EditorNotificationPanel(EditorNotificationPanel.Status.Warning).text(text)));
        }
        return r;
    }

    private DiffContent content(Clash c, String text) {
        return DiffContentFactory.getInstance().create(project, text == null ? "" : text, FileTypes.of(name(c)));
    }

    private static String side(String title, String text) {
        return text == null ? title + " (no such file)" : title;
    }

    private String state(Clash c) {
        if (c.base() == null || (c.ours() == null) == (c.theirs() == null)) return c.reason();
        return c.ours() == null ? "deleted in " + target + ", changed in " + source : "changed in " + target + ", deleted in " + source;
    }

    private String direction() {
        return target + " \u2190 " + source;
    }

    private static String name(Clash c) {
        return c.path().substring(c.path().lastIndexOf('/') + 1);
    }

    private static String sentence(String s) {
        return s.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + s.substring(1) + ".";
    }
}
