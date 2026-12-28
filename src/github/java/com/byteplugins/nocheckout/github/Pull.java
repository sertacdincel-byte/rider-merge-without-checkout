package com.byteplugins.nocheckout.github;

import com.intellij.openapi.actionSystem.DataContext;
import git4idea.remote.GitRemoteUrlCoordinates;
import org.jetbrains.plugins.github.api.GHRepositoryCoordinates;
import org.jetbrains.plugins.github.api.data.pullrequest.GHPullRequest;
import org.jetbrains.plugins.github.pullrequest.action.GHPRActionKeys;
import org.jetbrains.plugins.github.pullrequest.data.GHPRIdentifier;
import org.jetbrains.plugins.github.pullrequest.data.provider.GHPRDataProvider;
import org.jetbrains.plugins.github.pullrequest.data.provider.GHPRDetailsDataProvider;
import org.jetbrains.plugins.github.pullrequest.data.service.GHPRRepositoryDataService;
import org.jetbrains.plugins.github.pullrequest.ui.GHPRConnectedProjectViewModel;
import org.jetbrains.plugins.github.pullrequest.ui.details.model.GHPRDetailsLoadingViewModel;

/** The pull request a part of Rider's window belongs to. */
record Pull(Key key, GHPRDetailsDataProvider data, GitRemoteUrlCoordinates here, GHPRDetailsLoadingViewModel view) {
    record Key(GHRepositoryCoordinates repository, long number) {
    }

    /** Null outside of a pull request, and before Rider knows it. */
    static Pull of(DataContext context) {
        GHPRIdentifier id = context.getData(GHPRActionKeys.getPULL_REQUEST_ID());
        GHPRConnectedProjectViewModel vm = context.getData(GHPRActionKeys.getPULL_REQUESTS_CONNECTED_PROJECT_VM());
        GHPRDataProvider provider = id == null || vm == null ? null : vm.getDataContext().getDataProviderRepository$intellij_vcs_github().findDataProvider(id);
        if (provider == null) return null;
        GHPRRepositoryDataService service = vm.getDataContext().getRepositoryDataService();
        return new Pull(new Key(service.getRepositoryCoordinates(), id.getNumber()), provider.getDetailsData(), service.getRemoteCoordinates(), context.getData(GHPRDetailsLoadingViewModel.Companion.getDATA_KEY()));
    }

    GHPullRequest details() {
        return data.getLoadedDetails();
    }

    String headRef() {
        return "refs/pull/" + key.number() + "/head";
    }
}
