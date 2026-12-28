package com.byteplugins.nocheckout.github;

import com.intellij.collaboration.ui.codereview.changes.CodeReviewChangeListDataKeys;
import com.intellij.collaboration.util.RefComparisonChange;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.DumbAwareAction;

import java.util.List;

/** Opens the conflict of a marked file in the list of a pull request. */
public final class ShowConflictAction extends DumbAwareAction {
    @Override
    public ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    @Override
    public void update(AnActionEvent e) {
        e.getPresentation().setEnabledAndVisible(selected(e) != null);
    }

    @Override
    public void actionPerformed(AnActionEvent e) {
        RefComparisonChange change = selected(e);
        if (change != null) PullConflicts.of(e.getProject()).show(Pull.of(e.getDataContext()), change, viewer -> {});
    }

    private static RefComparisonChange selected(AnActionEvent e) {
        List<RefComparisonChange> changes = e.getData(CodeReviewChangeListDataKeys.INSTANCE.getSELECTED_CHANGES());
        Pull pull = e.getProject() == null || changes == null || changes.isEmpty() ? null : Pull.of(e.getDataContext());
        if (pull == null) return null;
        PullConflicts conflicts = PullConflicts.of(e.getProject());
        return changes.stream().filter(c -> conflicts.find(pull, c) != null).findFirst().orElse(null);
    }
}
