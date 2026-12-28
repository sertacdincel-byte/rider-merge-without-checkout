package com.byteplugins.nocheckout.github;

import com.byteplugins.nocheckout.MergeFlow;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import git4idea.remote.GitRemoteUrlCoordinates;
import org.jetbrains.plugins.github.api.data.pullrequest.GHPullRequest;
import org.jetbrains.plugins.github.pullrequest.action.GHPRActionKeys;
import org.jetbrains.plugins.github.pullrequest.data.GHPRDataContext;
import org.jetbrains.plugins.github.pullrequest.data.GHPRIdentifier;
import org.jetbrains.plugins.github.pullrequest.data.provider.GHPRDataProvider;
import org.jetbrains.plugins.github.pullrequest.data.service.GHPRRepositoryDataService;
import org.jetbrains.plugins.github.pullrequest.ui.GHPRConnectedProjectViewModel;
import org.jetbrains.plugins.github.pullrequest.ui.details.model.GHPRDetailsLoadingViewModel;

import javax.swing.Timer;

/** Merges the base of the pull request on the screen into its own branch. */
public final class PullRequestAction extends DumbAwareAction {
    @Override
    public ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    @Override
    public void update(AnActionEvent e) {
        e.getPresentation().setEnabledAndVisible(e.getProject() != null && e.getData(GHPRActionKeys.getPULL_REQUEST_ID()) != null && e.getData(GHPRActionKeys.getPULL_REQUESTS_CONNECTED_PROJECT_VM()) != null);
    }

    @Override
    public void actionPerformed(AnActionEvent e) {
        if (e.getProject() != null) start(e.getProject(), e.getDataContext());
    }

    static void start(Project project, DataContext context) {
        GHPRIdentifier id = context.getData(GHPRActionKeys.getPULL_REQUEST_ID());
        GHPRConnectedProjectViewModel vm = context.getData(GHPRActionKeys.getPULL_REQUESTS_CONNECTED_PROJECT_VM());
        if (project.isDisposed()) return;
        GHPullRequest pr = id == null || vm == null ? null : details(vm.getDataContext(), id);
        if (pr == null) {
            Messages.showInfoMessage(project, "The pull request is still loading. Try again in a moment.", MergeFlow.TITLE);
            return;
        }
        GHPRRepositoryDataService data = vm.getDataContext().getRepositoryDataService();
        GitRemoteUrlCoordinates here = data.getRemoteCoordinates();
        Ends ends = Ends.of(pr, here, data.getRepositoryCoordinates().getRepositoryPath());
        if (ends.problem() != null) {
            Messages.showErrorDialog(project, ends.problem(), MergeFlow.TITLE + ": #" + pr.getNumber());
            return;
        }
        GHPRDetailsLoadingViewModel shown = context.getData(GHPRDetailsLoadingViewModel.Companion.getDATA_KEY());
        MergeFlow.begin(project, here.getRepository(), ends.head(), ends.base(), () -> {
            if (shown == null) return;
            shown.requestReload();
            // GitHub looks for conflicts only after it was asked, and answers "unknown" until then.
            Timer later = new Timer(5000, e -> shown.requestReload());
            later.setRepeats(false);
            later.start();
        });
    }

    private static GHPullRequest details(GHPRDataContext data, GHPRIdentifier id) {
        GHPRDataProvider provider = data.getDataProviderRepository$intellij_vcs_github().findDataProvider(id);
        return provider == null ? null : provider.getDetailsData().getLoadedDetails();
    }
}
