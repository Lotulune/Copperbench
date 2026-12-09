# Moving a 26.3 preview workspace

[中文](preview-26.3-migration.md) · [User guide](README.md)

This note is for workspaces created with the **Minecraft 26.3 preview track** of earlier Copperbench releases. That track had to be opted into, and offered five element types for Fabric and NeoForge: item, block, recipe, function and code.

## What changed

26.3 is now the supported latest stable track, and both generators come from upstream:

| Generator ID | Before (preview) | Now |
| --- | --- | --- |
| `fabric-26.3` | Copperbench native preview plugin | Bundled Goldorion Fabric generator `26.3-2026.3-2.10.3` |
| `neoforge-26.3` | Copperbench native preview plugin | MCreator 2026.3 NeoForge 26.3 generator |

The generator IDs are the same, so a preview workspace opens under the new generator directly, and preview negotiation is no longer needed. You edit elements with every type and field the generator supports, as on the other supported tracks.

## What Copperbench does on the first open

The preview template wrote dependency locks and a dependency verification file into the workspace. The new template does not use them. Left in place, Gradle would verify the new template's dependencies against the preview's list and the build would fail (`Dependency verification failed`).

On the first open of a preview workspace, whether from the desktop, headless, MCP or the SDK, Copperbench:

1. Moves these files to `.copperbench/migrations/preview-26.3/preview-files/`, keeping their relative paths:
   - `gradle.lockfile`
   - `gradle/verification-metadata.xml`
   - `gradle/normalize-local-minecraft.gradle` (Fabric)
   - `gradle/linux.lockfile` (NeoForge)
2. Copies the preview versions of `build.gradle`, `settings.gradle`, `gradle.properties` and `gradle/wrapper/gradle-wrapper.properties` to the same folder.
3. Applies the new generator's workspace template, then schedules Gradle setup and code regeneration.
4. Writes `.copperbench/migrations/preview-26.3/report.json`.

Nothing is deleted, and this happens once. If a step fails, the moved files go back, the workspace opens as before, and the next open tries again.

## What is kept

- Every element definition (`elements/*.mod.json`) and the Copperbench element metadata.
- Code elements and their extra source files. Code elements hold locked code, which regeneration does not overwrite.
- Every other file in the workspace, including textures, sounds and hand-written sources.

## After opening

- **Read `report.json`.**
  - If `unsupported` is empty and `complete` is `true`, nothing needs your attention.
  - Otherwise each entry has a `code`:

    | `code` | Meaning |
    | --- | --- |
    | `ELEMENT_TYPE_NOT_GENERATED` | The new generator does not generate that type. |
    | `ELEMENT_DEFINITION_UNREADABLE` | The definition did not load. |
    | `PREVIEW_VALUES_WITHOUT_FIELD` | Preview values have no field in the new definition; they stay in the metadata. |
    | `CODE_FILE_MISSING` | A source file listed for a code element is missing. |
- **Check the workspace doctor.** Its `preview_retirement` finding gives the same result:
  - `PREVIEW_26_3_RETIREMENT_PENDING` before the first open;
  - `PREVIEW_26_3_RETIRED` after it.
- **Carry over build file edits.** If you edited the preview's `build.gradle`, for example to add dependencies, compare it with the copy in the backup folder and add your changes to the new template. The new template declares dependencies differently, so do not copy the old file over it.
- **Expect a slower first build.** It downloads the Gradle distribution and the dependencies the new template needs.

## SDK, MCP and agent clients

Send 26.3 commands, acceptance runs and version copies as on any supported track. A preview request for `fabric-26.3` or `neoforge-26.3` (`opt_in`, `command` or `acceptance` through the preview contract) is rejected with `PREVIEW_TARGET_UNKNOWN`, and the preview catalog lists no target with `previewRequired: true`.

## Going back to the preview

Current releases no longer include the preview plugins. To go back:

1. Use an earlier Copperbench release.
2. Move the files from the backup folder back to their original places.
3. Delete `report.json`.
