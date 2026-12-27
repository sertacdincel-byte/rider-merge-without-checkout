# Merge Without Checkout: development

[← Back to the README](../README.md)

## Build

```powershell
./build.ps1          # tests, build/distributions/MergeWithoutCheckout-<version>.zip, and a load check in a separate Rider
./build.ps1 -Probe   # also merges inside that Rider, see below
./release.ps1        # GitHub release with the zip and updatePlugins.xml
```

- `src/main` is the git part. It knows nothing of Rider; `src/test` tries it in throwaway repositories.
- `src/plugin` has the menu item and the windows.
- `src/github` has the links and the red marks in pull requests. It is a module of its own, left out where Rider's GitHub plugin is disabled.
- `./build.ps1 -Probe` also merges inside an isolated Rider, in repositories made for that, and saves pictures of the windows in `build/rider`. Windows may flash up.
