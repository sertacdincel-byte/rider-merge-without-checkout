# Changelog

## 0.1.0 — 2026-12-27

First version.

- **Merge Another Branch into This (No Checkout)...** in the menu of a branch: fetch, merge, solve the conflicts in Rider's three-way merge window, commit and push, without a checkout.
- Nothing but the push changes a branch, and it never forces. When somebody else pushes in the meantime, the merge is made again and answers for unchanged files are kept.
- Binary, Git LFS, deleted, renamed and submodule conflicts are named and stop the merge.
