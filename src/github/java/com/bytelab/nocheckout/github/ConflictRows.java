package com.bytelab.nocheckout.github;

import com.intellij.ide.DataManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.openapi.wm.ex.ToolWindowManagerListener;
import com.intellij.ui.components.ActionLink;

import java.awt.Component;
import java.awt.Container;
import java.awt.event.ActionListener;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.ContainerEvent;
import java.awt.event.ContainerListener;
import javax.swing.CellRendererPane;
import javax.swing.JComponent;

/**
 * Puts a link into "Branch has conflicts that must be resolved" of a pull request, beside Rider's own Resolve, which checks the branch out.
 * Rider has no extension point there, so the row is found by its name. When that changes the link is missing, and the action in the menu remains.
 */
public final class ConflictRows implements ToolWindowManagerListener, ContainerListener {
    static final String TOOL_WINDOW = "Pull Requests", ROW = "Code review status: review has conflicts", TEXT = "Without checkout";
    private final Project project;

    public ConflictRows(Project project) {
        this.project = project;
    }

    @Override
    public void toolWindowShown(ToolWindow window) {
        if (window.getId().equals(TOOL_WINDOW)) visit(window.getComponent());
    }

    /** For a window that was open before this listener was there. */
    @Override
    public void stateChanged(ToolWindowManager manager) {
        ToolWindow window = manager.getToolWindow(TOOL_WINDOW);
        if (window != null && window.isVisible() && !watched(window.getComponent())) visit(window.getComponent());
    }

    private boolean watched(Container c) {
        for (ContainerListener l : c.getContainerListeners()) if (l == this) return true;
        return false;
    }

    /** The row comes once the details are loaded, and again whenever they are built anew. */
    private void visit(Component c) {
        // Lists and trees put their renderers in and out of such a pane while they paint.
        if (!(c instanceof Container all) || c instanceof CellRendererPane) return;
        if (ROW.equals(c.getName()) && c instanceof JComponent row) {
            link(row);
            return;
        }
        if (!watched(all)) all.addContainerListener(this);
        for (Component child : all.getComponents()) visit(child);
    }

    @Override
    public void componentAdded(ContainerEvent e) {
        visit(e.getChild());
    }

    @Override
    public void componentRemoved(ContainerEvent e) {
        leave(e.getChild());
    }

    private void leave(Component c) {
        if (!(c instanceof Container all)) return;
        all.removeContainerListener(this);
        for (Component child : all.getComponents()) leave(child);
    }

    private void link(JComponent row) {
        if (row.getClientProperty(ConflictRows.class) != null) return;
        row.putClientProperty(ConflictRows.class, true);
        ActionLink link = new ActionLink(TEXT, (ActionListener) e -> PullRequestAction.start(project, DataManager.getInstance().getDataContext(row)));
        link.setToolTipText("Merge the base branch into this one, resolve the conflicts and push, without checking the branch out");
        for (Component c : row.getComponents()) {
            if (!(c instanceof ActionLink resolve)) continue;
            // Hidden while GitHub is still looking for conflicts.
            link.setVisible(resolve.isVisible());
            resolve.addComponentListener(new ComponentAdapter() {
                @Override
                public void componentShown(ComponentEvent e) {
                    link.setVisible(true);
                }

                @Override
                public void componentHidden(ComponentEvent e) {
                    link.setVisible(false);
                }
            });
        }
        row.add(link);
        row.revalidate();
    }
}
