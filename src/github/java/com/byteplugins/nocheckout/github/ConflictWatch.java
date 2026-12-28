package com.byteplugins.nocheckout.github;

import com.intellij.ide.DataManager;
import com.intellij.openapi.project.Project;
import kotlinx.coroutines.Job;

import java.awt.Component;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.beans.PropertyChangeListener;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.Timer;

/** Keeps the marks of a pull request up to date as long as its status is in the window. */
final class ConflictWatch extends ComponentAdapter {
    private final Project project;
    private final JComponent row;
    private final Component resolve;
    private final JLabel status;
    private final PropertyChangeListener answered = e -> later();
    private final Timer soon = new Timer(300, e -> look());
    private Pull pull;
    private Job signals;

    /** {@code resolve} is only visible while there is a conflict; {@code status} is empty until GitHub has answered. */
    ConflictWatch(Project project, JComponent row, Component resolve, JLabel status) {
        this.project = project;
        this.row = row;
        this.resolve = resolve;
        this.status = status;
        soon.setRepeats(false);
    }

    void start() {
        resolve.addComponentListener(this);
        if (status != null) status.addPropertyChangeListener("text", answered);
        later();
    }

    void stop() {
        resolve.removeComponentListener(this);
        if (status != null) status.removePropertyChangeListener("text", answered);
        soon.stop();
        if (signals != null) signals.cancel(null);
        signals = null;
    }

    @Override
    public void componentShown(ComponentEvent e) {
        later();
    }

    @Override
    public void componentHidden(ComponentEvent e) {
        later();
    }

    private void later() {
        soon.restart();
    }

    private void look() {
        if (project.isDisposed()) return;
        if (pull == null) pull = Pull.of(DataManager.getInstance().getDataContext(row));
        if (pull == null) return;
        PullConflicts conflicts = PullConflicts.of(project);
        if (signals == null) signals = conflicts.listen(pull, this::later);
        boolean known = status == null || status.getText() != null && !status.getText().isEmpty();
        if (resolve.isVisible() && known) conflicts.check(pull);
        else conflicts.forget(pull);
    }
}
