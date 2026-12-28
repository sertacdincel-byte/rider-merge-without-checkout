package com.byteplugins.nocheckout;

import com.byteplugins.nocheckout.core.Preview;
import com.byteplugins.nocheckout.core.Preview.Kind;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.util.ui.JBUI;

import java.awt.BorderLayout;
import java.awt.event.ActionEvent;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.event.DocumentEvent;

/** The last look before the push. */
final class ConfirmDialog extends DialogWrapper {
    static final int BACK = NEXT_USER_EXIT_CODE;

    private final MergeFlow flow;
    private final String error;
    private final boolean forward;
    private final JBTextArea message;

    ConfirmDialog(MergeFlow flow, String error) {
        super(flow.project, true);
        this.flow = flow;
        this.error = error;
        this.forward = flow.preview.kind() == Kind.FAST_FORWARD;
        this.message = new JBTextArea(flow.message, 4, 60);
        setTitle(MergeFlow.TITLE);
        setOKButtonText(error != null ? "Retry" : forward ? "Push" : "Commit and Push");
        init();
        message.getDocument().addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(DocumentEvent e) {
                refresh();
            }
        });
        refresh();
    }

    private void refresh() {
        setOKActionEnabled(forward || !message.getText().isBlank());
    }

    String message() {
        return message.getText();
    }

    @Override
    protected JComponent createCenterPanel() {
        Preview p = flow.preview;
        String summary = MergeFlow.count(p.commits(), "commit") + (p.conflicts().isEmpty() ? "" : ", " + MergeFlow.count(p.conflicts().size(), "resolved file")) + ", " + MergeFlow.count(p.files(), p.conflicts().isEmpty() ? "changed file" : "other changed file");
        JPanel all = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        JPanel top = Parts.header(flow, summary);
        if (error != null) top.add(Parts.error(error));
        all.add(top, BorderLayout.NORTH);
        if (forward) all.add(new JBLabel("Fast-forward: " + flow.targetName() + " has no commits of its own, so no merge commit is needed."), BorderLayout.CENTER);
        else {
            JPanel m = new JPanel(new BorderLayout(0, JBUI.scale(4)));
            JBLabel label = new JBLabel("Commit message:");
            label.setLabelFor(message);
            message.setLineWrap(true);
            message.setWrapStyleWord(true);
            m.add(label, BorderLayout.NORTH);
            m.add(new JBScrollPane(message), BorderLayout.CENTER);
            all.add(m, BorderLayout.CENTER);
        }
        all.add(Parts.warning(forward ? "This goes straight to the server." : "The result has not been compiled. It goes straight to the server."), BorderLayout.SOUTH);
        return all;
    }

    @Override
    protected Action[] createLeftSideActions() {
        if (flow.preview.conflicts().isEmpty()) return new Action[0];
        return new Action[]{new DialogWrapperAction("Back") {
            @Override
            protected void doAction(ActionEvent e) {
                close(BACK);
            }
        }};
    }

    @Override
    public JComponent getPreferredFocusedComponent() {
        return forward ? null : message;
    }

    @Override
    public void doCancelAction() {
        if (Parts.discard(flow)) super.doCancelAction();
    }
}
