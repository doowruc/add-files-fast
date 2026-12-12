# add-files-fast

**Add Files Fast** (plugin ID `io.github.doowruc.addfilesfast`, which must never change once published):
an unofficial JetBrains Rider port of Mads Kristensen's Visual Studio extension
[Add Any File](https://github.com/madskristensen/AddAnyFile), written in Kotlin on the IntelliJ Platform.

## This repo is public

Keep personal details out of everything committed: no names, hostnames, home-folder paths, emails,
account details, keys or tokens. Local overrides (such as `riderLocalPath`) go in `~/.gradle/gradle.properties`.

## Layout

- `InputParser`, `NameValidator`, `Templates` (`TemplateEngine`) and `ProjectLocator` are plain Kotlin with
  no IntelliJ imports, so they are unit-tested directly.
- `AddFilesFastAction` is the menu action: dialog, file creation (one write command), opening editors.
- `RiderProjectModel` holds every call to Rider's undocumented project-model API. Each call is guarded, so a
  Rider change leaves files on disk with a warning rather than failing. Keep Rider API use in this file.
- Built-in templates are in `src/main/resources/templates`, listed in `index.txt` (jar resources can't be listed).

## Building and testing

- `./gradlew test buildPlugin verifyPluginStructure verifyPlugin` — what CI runs.
- Releases: bump `pluginVersion`, add a `CHANGELOG.md` section, merge, then push tag `v<version>`; the Release
  workflow publishes with repository secrets. Never put tokens or signing keys in the repo.
- `./gradlew runIde` — a sandboxed Rider with the plugin. The menu entry, the target folder and adding to the
  solution can only be checked there; test in a throwaway solution, since adding to "Solution Items" edits the `.sln`.
- The build compiles against the installed Rider at `riderLocalPath`; without one it downloads `riderVersion`.
- Plugin ID and name must not contain "Rider" (JetBrains' plugin checks reject it).
- Kotlin stays on the minor version Rider bundles (2.4 for 2026.2); Dependabot only proposes Kotlin patch updates.
