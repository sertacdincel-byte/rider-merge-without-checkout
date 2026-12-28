package com.byteplugins.nocheckout.github;

import com.intellij.collaboration.util.RefComparisonChange;
import com.intellij.ide.DataManager;
import com.intellij.openapi.vcs.changes.ui.ChangesBrowserNode;
import com.intellij.openapi.vcs.changes.ui.ChangesTree;
import com.intellij.ui.ColoredTreeCellRenderer;
import com.intellij.ui.SimpleColoredComponent;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.util.ui.UIUtil;

import java.awt.Component;
import java.awt.event.HierarchyEvent;
import java.util.function.Predicate;
import javax.swing.JComponent;
import javax.swing.JTree;
import javax.swing.tree.TreeCellRenderer;

/** Paints the files in conflict red in Rider's list of a pull request. Everything else is left to Rider's own renderer. */
final class ConflictMarks implements TreeCellRenderer {
    static final String TEXT = "conflict";
    private final TreeCellRenderer original;
    private final Predicate<RefComparisonChange> conflict;

    private ConflictMarks(TreeCellRenderer original, Predicate<RefComparisonChange> conflict) {
        this.original = original;
        this.conflict = conflict;
    }

    static void install(ChangesTree tree) {
        if (tree.getCellRenderer() instanceof ConflictMarks) return;
        Pull pull = Pull.of(DataManager.getInstance().getDataContext(tree));
        if (pull == null) return;
        PullConflicts conflicts = PullConflicts.of(tree.getProject());
        conflicts.paint(tree);
        tree.setCellRenderer(new ConflictMarks(tree.getCellRenderer(), change -> conflicts.find(pull, change) != null));
    }

    static void installOnceShown(ChangesTree tree) {
        install(tree);
        if (tree.getCellRenderer() instanceof ConflictMarks) return;
        tree.addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && tree.isShowing()) install(tree);
        });
    }

    @Override
    public Component getTreeCellRendererComponent(JTree tree, Object value, boolean selected, boolean expanded, boolean leaf, int row, boolean focus) {
        // The same component has to come back: Rider looks for its own when the check box is clicked.
        Component c = original.getTreeCellRendererComponent(tree, value, selected, expanded, leaf, row, focus);
        if (value instanceof ChangesBrowserNode<?> node && node.getUserObject() instanceof RefComparisonChange change && conflict.test(change) && c instanceof JComponent all) {
            ColoredTreeCellRenderer text = UIUtil.findComponentOfType(all, ColoredTreeCellRenderer.class);
            if (text != null) mark(text);
        }
        return c;
    }

    private static void mark(ColoredTreeCellRenderer text) {
        SimpleColoredComponent.ColoredIterator name = text.iterator();
        if (name.hasNext()) {
            name.next();
            name.setTextAttributes(SimpleTextAttributes.ERROR_ATTRIBUTES);
        }
        text.append("  " + TEXT, SimpleTextAttributes.ERROR_ATTRIBUTES);
    }
}
