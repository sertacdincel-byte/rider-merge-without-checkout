# Merge Without Checkout

[Türkçe](README.tr.md)

A Rider plugin that merges one git branch into another, lets you solve the conflicts and pushes the result, without checking the branch out. No file of the project changes, so Unity does not import or compile anything.

## Use

1. Right-click the branch that should **receive** the merge, in the branch popup or in the tree beside the Git log: **Merge Another Branch into This (No Checkout)...**
2. Choose the branch to merge from. The one you are on comes first.
3. The plugin fetches both branches and merges what is on the server. Conflicts are listed; **Resolve...** opens Rider's three-way merge window.
4. Check the message, then **Commit and Push**.

**In a pull request:** when Rider's Pull Requests window says "Branch has conflicts that must be resolved", click **Without checkout** beside Rider's own Resolve. The base branch is merged into the branch of the pull request, and the view is loaded again after the push. The same is in the right-click menu of the title: **Resolve Conflicts Without Checkout...**

**To only look at the conflicts:** the files in conflict are red in the list of changes of the pull request, with the word "conflict". Right-click one and choose **Show Conflict**: the pull request, the common ancestor and the base branch open side by side, read-only. **Show conflicts**, beside Without checkout, lists all of them, also those that are not in the list of changes. The marks follow every new state of the pull request that Rider loads.

Every window shows the direction, such as `feature ← main`: the left one receives.

## Good to know

- Looking at conflicts fetches the missing objects from the server and nothing else: no branch, file or index changes.
- Until the push no branch changes, and cancelling leaves only unreferenced objects that git cleans up by itself. The push never forces.
- When somebody else pushes in the meantime, the merge is made again on top of that. Answers for files that did not change are kept.
- When the target has no commits of its own it is only moved forward (fast-forward), without a merge commit.
- A local branch of the target is moved forward too. The menu item is disabled for a branch that is checked out, here or in another worktree. Unpushed commits on the target stop the merge; unpushed commits on the source are only pointed out.
- **The result is not compiled.** Use this for small conflicts.
- Scenes, prefabs and assets are merged as text, with a warning. Open them in Unity afterwards.
- A file keeps its line endings and byte order mark. Commits are signed when `commit.gpgsign` is on. Commit hooks do not run; push hooks do.
- Not solved, and named in a message instead: binary files, Git LFS files, files deleted, renamed or added differently on both sides, submodules, and text that is not UTF-8 or has mixed line endings. One such conflict stops the whole merge.

- A pull request from a fork works when that fork is a remote of the project; otherwise the plugin says so and stops.
- Rider has no official place for the links and the red marks in a pull request; they are found by the name of that row. After an update of Rider they could be missing until this plugin follows. The menu of a branch does not depend on it.

Needs Rider 2026.3 (build 263) and Git 2.38 or later, installed on Windows itself (not WSL).

## Install

Settings > Plugins > gear > Manage Plugin Repositories, add
`https://github.com/sertacdincel-byte/rider-merge-without-checkout/releases/latest/download/updatePlugins.xml`,
then install *Merge Without Checkout* from the Marketplace tab. Updates arrive by themselves.

Or download the zip from [the latest release](https://github.com/sertacdincel-byte/rider-merge-without-checkout/releases/latest) and use Install Plugin from Disk.

## Build

- `src/main` is the git part. It knows nothing of Rider; `src/test` tries it in throwaway repositories.
- `src/plugin` has the menu item and the windows.
- `src/github` has the links and the red marks in pull requests. It is a module of its own, left out where Rider's GitHub plugin is disabled.
- `./build.ps1 -Probe` also merges inside an isolated Rider, in repositories made for that, and saves pictures of the windows in `build/rider`. Windows may flash up.
