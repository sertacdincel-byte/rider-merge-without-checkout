<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="src/plugin/resources/META-INF/pluginIcon_dark.svg">
  <img src="src/plugin/resources/META-INF/pluginIcon.svg" width="96" height="96" alt="Merge Without Checkout icon">
</picture>

# Merge Without Checkout

**Merge a branch, solve its conflicts and push, without leaving the branch you are on.**

[![Latest release](https://img.shields.io/github/v/release/sertacdincel-byte/rider-merge-without-checkout?label=release&color=3574F0)](https://github.com/sertacdincel-byte/rider-merge-without-checkout/releases/latest) ![Rider 2026.3+](https://img.shields.io/badge/Rider-2026.3%2B-6C707E)

<b>English</b> · <a href="README.tr.md">Türkçe</a>

[Install](#install) · [Usage](#usage) · [Troubleshooting](#troubleshooting) · [Changelog](CHANGELOG.md)

</div>

<div align="center">
  <img src="docs/images/conflicts.png" width="640" alt="The list of conflicts of a merge in a sample repository">
  <br>
  <sub>The list of conflicts of a merge in a sample repository</sub>
</div>

## What it does

Switching branches in a Unity project means importing assets and compiling again. This plugin merges one Git branch into another in the background: no file of your project changes, so Unity has nothing to do.

## Features

| Feature | What you get |
|---|---|
| **Merge from the branch menu** | Right-click the branch that should receive the merge |
| **Pull request support** | **Without checkout** beside Rider's own Resolve merges the base branch into the pull request |
| **Conflicts at a glance** | Files in conflict are red in the pull request's list of changes; **Show Conflict** opens both sides and their common ancestor |
| **Rider's merge window** | Conflicts are solved in the three-way window you already know |
| **Safe by design** | No branch changes until the push, and the push never forces |

## Requirements

| What | Version or detail |
|---|---|
| **Rider** | 2026.3 (build 263) or later |
| **Git** | 2.38 or later, installed on Windows itself (not WSL) |

## Install

### Recommended: from the plugin repository

Set it up once, and updates arrive through Rider by themselves.

1. In Rider, open **Settings → Plugins**, click the **⚙** icon at the top and choose **Manage Plugin Repositories…**
2. Press **+**, paste this address and press **OK**:

   ```
   https://github.com/sertacdincel-byte/rider-merge-without-checkout/releases/latest/download/updatePlugins.xml
   ```

3. In the **Marketplace** tab, search for **Merge Without Checkout** and press **Install**.
4. Restart Rider.

**Have a version older than 0.4.0?** Rider does not update it by itself, because 0.4.0 has a new plugin id. Follow the steps above once; the new version takes the place of the old one.

**Does it work?** Right-click a branch other than the current one in the branch popup. **Merge Another Branch into This (No Checkout)...** should be in the menu.

<details>
<summary><b>Install from a zip file</b></summary>

<br>

1. Download `MergeWithoutCheckout-<version>.zip` from the [latest release](https://github.com/sertacdincel-byte/rider-merge-without-checkout/releases/latest). Do not unzip it.
2. Choose **Settings → Plugins → ⚙ → Install Plugin from Disk…** and pick the zip.
3. Restart Rider.

Updates do not arrive by themselves this way.

</details>

<details>
<summary><b>Uninstall</b></summary>

<br>

**Settings → Plugins → Installed → Merge Without Checkout → Uninstall**, then restart Rider.

</details>

## Usage

**Merge two branches**

1. Right-click the branch that should **receive** the merge, in the branch popup or in the tree beside the Git log, and choose **Merge Another Branch into This (No Checkout)...**
2. Choose the branch to merge from. The one you are on comes first.
3. If there are conflicts, select a file and press **Resolve...**
4. Check the message and press **Commit and Push**.

<div align="center"><img src="docs/images/confirm.png" width="480" alt="The last step before the push"></div>

Every window shows the direction, such as `feature ← main`: the left one receives.

**Solve the conflicts of a pull request**

When the Pull Requests window says "Branch has conflicts that must be resolved", click **Without checkout**. The view is loaded again after the push. The same is in the right-click menu of the title: **Resolve Conflicts Without Checkout...**

**Only look at the conflicts**

<div align="center"><img src="docs/images/pull-request.png" width="400" alt="Files in conflict in the list of changes of a pull request"></div>

Right-click a red file and choose **Show Conflict**. **Show conflicts**, beside Without checkout, lists all of them.

## Good to know

- **The result is not compiled.** Use this for small conflicts.
- **Scenes, prefabs and assets are merged as text,** with a warning. Open them in Unity afterwards.
- **Not solved:** binary files, Git LFS files, files deleted, renamed or added differently on both sides, submodules, and text that is not UTF-8 or has mixed line endings. The plugin names them, and one such conflict stops the whole merge.
- When somebody else pushes in the meantime, the merge is made again on top of that. Your answers for unchanged files are kept.
- When the target has no commits of its own, it is only moved forward (fast-forward), without a merge commit. A local branch of the target is moved forward too.
- Unpushed commits on the target stop the merge; on the source they are only pointed out.
- Looking at conflicts only fetches missing objects from the server. Cancelling leaves nothing that Git does not clean up by itself.
- Line endings and byte order marks are kept. Commits are signed when `commit.gpgsign` is on. Commit hooks do not run; push hooks do.
- A pull request from a fork works when that fork is a remote of the project.

## Troubleshooting

| Symptom | What to do |
|---|---|
| The menu item is disabled | The branch is checked out, here or in another worktree. Merge into it the normal way. |
| The links or red marks in a pull request are missing | Rider has no official place for them, so a Rider update can hide them until the plugin follows. The branch menu does not depend on it. |
| The merge stops and names files | Those conflicts are of a kind the plugin does not solve, see *Good to know*. Check out the branch for them. |
| *Merge Without Checkout* is not in the Marketplace tab | Check the address under **Manage Plugin Repositories…**, and that your computer can reach github.com. |

Still stuck? Open **Help → Show Log in Explorer**, search `idea.log` for `nocheckout` and [open an issue](https://github.com/sertacdincel-byte/rider-merge-without-checkout/issues).

## Development

Building, releasing and how the code works: [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md). What changed in each version: [CHANGELOG.md](CHANGELOG.md).
