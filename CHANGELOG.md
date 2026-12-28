# Changelog

## 0.4.0 — 2026-12-28

- New plugin id, under the BYTE name. Rider sees this version as a new plugin and does not offer it as an update: install it once, then restart Rider. It takes the place of the older version.

## 0.3.1 — 2026-12-28

- The vendor is now shown as BYTE.

## 0.3.0 — 2026-12-27

- In a pull request with conflicts, the files in conflict are red in Rider's own list of changes, with the word "conflict".
- **Show Conflict** in the right-click menu of such a file opens the pull request, the common ancestor and the base branch side by side, read-only. **Show conflicts**, beside Without checkout, lists all of them.
- For binary, Git LFS, deleted and renamed files it says what the conflict is. Looking changes no branch, no file and not the index.
- Plugin icon, and a clearer description with links to the documentation.

## 0.2.0 — 2026-12-27

- In a pull request with conflicts: **Without checkout**, beside Rider's own Resolve. It merges the base branch into the branch of the pull request and loads the view again after the push. Also in the right-click menu of the title.
- Works for branches that were never fetched, and for forks that are a remote of the project.

## 0.1.0 — 2026-12-27

First version.

- **Merge Another Branch into This (No Checkout)...** in the menu of a branch: fetch, merge, solve the conflicts in Rider's three-way merge window, commit and push, without a checkout.
- Nothing but the push changes a branch, and it never forces. When somebody else pushes in the meantime, the merge is made again and answers for unchanged files are kept.
- Binary, Git LFS, deleted, renamed and submodule conflicts are named and stop the merge.
