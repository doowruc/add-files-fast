# Add Files Fast

[![JetBrains Marketplace version](https://img.shields.io/jetbrains/plugin/v/37305)](https://plugins.jetbrains.com/plugin/37305-add-files-fast)
[![JetBrains Marketplace downloads](https://img.shields.io/jetbrains/plugin/d/37305)](https://plugins.jetbrains.com/plugin/37305-add-files-fast)

A plugin for JetBrains Rider, ported from Mads Kristensen's Visual Studio extension
[Add Any File](https://github.com/madskristensen/AddAnyFile). It isn't affiliated with or
endorsed by its author. Right-click in the Solution Explorer and choose **Add > Files...**,
then type:

| Input | Creates |
|---|---|
| `Customer.cs` | `Customer.cs` from the C# class template |
| `scripts/app.js` | the `scripts` folder if needed, then `app.js` |
| `widget.(html,js,css)` | `widget.html`, `widget.js`, `widget.css` |
| `a.cs, b.cs` | both files |
| `folder/` | a folder |
| `sln/README.md`, `prj/notes.md` | the file at the solution or project root |

The dialog checks names against Windows rules too, so they work for everyone.

## Install

In Rider, open **Settings > Plugins > Marketplace** and search for **Add Files Fast**, or install it
from its [JetBrains Marketplace page](https://plugins.jetbrains.com/plugin/37305-add-files-fast).

## Templates

A new file's content comes from the first match among:

1. `.templates` folders in the file's folder and each folder above it (nearest first)
2. `~/.vs/.templates`, shared with the Visual Studio extension
3. the built-in templates in `src/main/resources/templates`

Matching tries the exact file name (`Dockerfile` uses `dockerfile.txt`), then the end of the
name (`DataRepository.cs` uses `repository.txt`), then the extension (`Test.cs` uses `.cs.txt`).
Names like `IThing`, `ColourEnum` and, in MVC projects, `HomeController` use the
`-interface`, `-enum` and `-controller` variants when there is one.

Tokens: `{itemname}`, `{namespace}` and `{mvcprojectnamespace}`. A `$` marks where the cursor goes.

## Differences from the Visual Studio extension

- **No default shortcut.** Shift+F2 is "Previous Highlighted Error" in Rider. Bind one in
  Settings | Keymap (search for "Add Files Fast").
- **Files at the solution root go into "Solution Items".** Rider's own Add > File doesn't
  allow this; the plugin creates the "Solution Items" solution folder if needed, as the
  original did. Files added to a solution folder go into that folder.
- **New files are added to the project** the way Rider's own New File does. That should
  also include them in old-style `.csproj` projects that list each file (not yet tested).
- **Folders typed at the solution root are created on disk only**, not as solution folders.
  A file typed as `docs/readme.md` there goes into "Solution Items" itself.
- **Undoing an add takes one undo per change.** Rider records each change to the solution
  as its own undo step, separate from creating the file. For a file at the solution root, the
  first undo removes it from "Solution Items", and the next removes "Solution Items" if the
  add created it. Deleting the file should be a further undo (not yet tested). After an undo,
  Solution Explorer can keep showing the removed node until you reopen the solution.
- **Adding to the solution uses Rider's undocumented project-model API.** If a future Rider
  changes it, files are still created on disk and a warning lists the ones not added.
- **The namespace comes from the project file on disk.** `<RootNamespace>` in the `.csproj`,
  otherwise the project file name. Values set in `Directory.Build.props` are not seen.
- **Files are UTF-8 without a byte-order mark** and use the project's line-separator setting.

## Building

Needs JDK 25. With Rider 2026.2 or later installed, the build compiles against it rather
than downloading the SDK; set `riderLocalPath` in `~/.gradle/gradle.properties` if Rider
isn't at `/Applications/Rider.app`. Without one, it downloads `riderVersion` (several GB).

```bash
./gradlew test buildPlugin   # plugin zip in build/distributions
./gradlew runIde             # opens a sandboxed Rider with the plugin loaded
```

Install the zip with Settings | Plugins | ⚙ | Install Plugin from Disk.

## Releasing

1. Update `pluginVersion` in `gradle.properties` and add a section at the top of `CHANGELOG.md`
   (it becomes the Marketplace change notes), in a PR.
2. After it merges, tag `main` with `v<version>` and push the tag. The **Release** workflow tests,
   verifies, signs and publishes to the JetBrains Marketplace. Each version is then reviewed by
   JetBrains before it appears.

The workflow needs the `PUBLISH_TOKEN` secret, and `CERTIFICATE_CHAIN`, `PRIVATE_KEY` and
`PRIVATE_KEY_PASSWORD` to sign (the PEM text as-is, not Base64). Version 0.1.0 was uploaded by hand
on the Marketplace website, so never tag `v0.1.0`: the first workflow release is 0.1.1 or later.

## Licence

Apache 2.0, as the original. See `LICENSE` and `NOTICE`.
