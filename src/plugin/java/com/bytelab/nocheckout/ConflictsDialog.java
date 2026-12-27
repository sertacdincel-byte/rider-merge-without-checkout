package com.bytelab.nocheckout;

import com.bytelab.nocheckout.core.Preview.Conflict;
import com.bytelab.nocheckout.core.Preview.Resolution;
import com.bytelab.nocheckout.core.Preview.Sides;
import com.intellij.diff.DiffManager;
import com.intellij.diff.DiffRequestFactory;
import com.intellij.diff.InvalidDiffRequestException;
import com.intellij.diff.merge.MergeResult;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.fileTypes.PlainTextFileType;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.ui.ColoredTableCellRenderer;
import com.intellij.ui.DoubleClickListener;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;

import java.awt.BorderLayout;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;

/** The files in conflict. Rider's own list wants files on disk, and Unity would notice those. */
final class ConflictsDialog extends DialogWrapper {
    private final MergeFlow flow;
    private final List<Conflict> conflicts;
    private final JBTable table;
    private final JButton resolve = new JButton("Resolve...");

    private final AbstractTableModel model = new AbstractTableModel() {
        @Override
        public int getRowCount() {
            return conflicts.size();
        }

        @Override
        public int getColumnCount() {
            return 2;
        }

        @Override
        public String getColumnName(int column) {
            return column == 0 ? "File" : "State";
        }

        @Override
        public Object getValueAt(int row, int column) {
            return column == 0 ? conflicts.get(row).path() : resolved(conflicts.get(row)) ? "Resolved" : "Conflict";
        }
    };

    ConflictsDialog(MergeFlow flow) {
        super(flow.project, true);
        this.flow = flow;
        this.conflicts = flow.preview.conflicts();
        this.table = new JBTable(model);
        setTitle("Resolve Conflicts");
        setOKButtonText("Continue");
        init();
        int open = 0;
        while (open < conflicts.size() - 1 && resolved(conflicts.get(open))) open++;
        table.setRowSelectionInterval(open, open);
        refresh();
    }

    private boolean resolved(Conflict c) {
        return flow.resolved.containsKey(c.path());
    }

    @Override
    protected JComponent createCenterPanel() {
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setShowGrid(false);
        table.getColumnModel().getColumn(1).setMaxWidth(JBUI.scale(130));
        table.getColumnModel().getColumn(1).setPreferredWidth(JBUI.scale(110));
        table.getColumnModel().getColumn(0).setCellRenderer(new ColoredTableCellRenderer() {
            @Override
            protected void customizeCellRenderer(JTable t, Object value, boolean selected, boolean focus, int row, int column) {
                String path = conflicts.get(row).path();
                int slash = path.lastIndexOf('/');
                setIcon(FileTypeManager.getInstance().getFileTypeByFileName(path.substring(slash + 1)).getIcon());
                append(path.substring(slash + 1));
                if (slash > 0) append("  " + path.substring(0, slash), SimpleTextAttributes.GRAYED_ATTRIBUTES);
                setToolTipText(path);
            }
        });
        table.getColumnModel().getColumn(1).setCellRenderer(new ColoredTableCellRenderer() {
            @Override
            protected void customizeCellRenderer(JTable t, Object value, boolean selected, boolean focus, int row, int column) {
                boolean done = resolved(conflicts.get(row));
                setIcon(done ? AllIcons.General.InspectionsOK : AllIcons.General.Error);
                append((String) value, done ? SimpleTextAttributes.REGULAR_ATTRIBUTES : SimpleTextAttributes.ERROR_ATTRIBUTES);
            }
        });
        table.getSelectionModel().addListSelectionListener(e -> refresh());
        table.registerKeyboardAction(e -> open(), KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), JComponent.WHEN_FOCUSED);
        new DoubleClickListener() {
            @Override
            protected boolean onDoubleClick(MouseEvent e) {
                open();
                return true;
            }
        }.installOn(table);
        resolve.addActionListener((ActionEvent e) -> open());

        JPanel side = new JPanel(new BorderLayout());
        side.setBorder(JBUI.Borders.emptyLeft(8));
        side.add(resolve, BorderLayout.NORTH);
        JPanel all = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        all.add(Parts.header(flow, summary()), BorderLayout.NORTH);
        JBScrollPane scroll = new JBScrollPane(table);
        scroll.setPreferredSize(JBUI.size(620, 200));
        all.add(scroll, BorderLayout.CENTER);
        all.add(side, BorderLayout.EAST);
        List<String> scenes = conflicts.stream().filter(Conflict::unityYaml).map(c -> c.path().substring(c.path().lastIndexOf('/') + 1)).toList();
        if (!scenes.isEmpty()) all.add(Parts.warning(String.join(", ", scenes) + ": a wrong line can break a scene, prefab or asset. Open it in Unity afterwards."), BorderLayout.SOUTH);
        return all;
    }

    private String summary() {
        int files = flow.preview.files();
        return files == 0 ? "No other file changes." : MergeFlow.count(files, "other file") + (files == 1 ? " changes" : " change") + " without a conflict.";
    }

    private void refresh() {
        int row = table.getSelectedRow();
        resolve.setEnabled(row >= 0);
        resolve.setText(row >= 0 && resolved(conflicts.get(row)) ? "Reopen..." : "Resolve...");
        setOKActionEnabled(conflicts.stream().allMatch(this::resolved));
    }

    private void open() {
        int row = table.getSelectedRow();
        if (row < 0) return;
        Conflict c = conflicts.get(row);
        Sides s = flow.sides.get(c);
        String name = c.path().substring(c.path().lastIndexOf('/') + 1);
        // Not a file: whatever is typed here stays in memory.
        Document result = EditorFactory.getInstance().createDocument(s.base().text());
        try {
            DiffManager.getInstance().showMerge(flow.project, DiffRequestFactory.getInstance().createMergeRequest(flow.project, type(name), result,
                    List.of(s.ours().text(), s.base().text(), s.theirs().text()), c.path() + "   " + flow.direction(),
                    List.of("Target: " + flow.targetName(), "Result", "Source: " + flow.sourceName()), r -> {
                        if (r == MergeResult.CANCEL) return;
                        String text = r == MergeResult.LEFT ? s.ours().text() : r == MergeResult.RIGHT ? s.theirs().text() : result.getText();
                        flow.resolved.put(c.path(), new Resolution(c, s.result(text)));
                    }));
        } catch (InvalidDiffRequestException e) {
            Messages.showErrorDialog(flow.project, "The merge window cannot show this file: " + e.getMessage(), MergeFlow.TITLE);
        }
        model.fireTableRowsUpdated(row, row);
        for (int i = 0; i < conflicts.size(); i++)
            if (resolved(c) && !resolved(conflicts.get(i))) {
                table.setRowSelectionInterval(i, i);
                break;
            }
        refresh();
    }

    /** Rider's backend fails on a scene that is not a file, so those are shown as plain text. */
    private static FileType type(String name) {
        FileType t = FileTypeManager.getInstance().getFileTypeByFileName(name);
        return t.equals(FileTypeManager.getInstance().getFileTypeByFileName("x.unity")) ? PlainTextFileType.INSTANCE : t;
    }

    @Override
    public JComponent getPreferredFocusedComponent() {
        return table;
    }

    @Override
    public void doCancelAction() {
        if (Parts.discard(flow)) super.doCancelAction();
    }

    @Override
    protected String getDimensionServiceKey() {
        return "MergeWithoutCheckout.Conflicts";
    }
}
