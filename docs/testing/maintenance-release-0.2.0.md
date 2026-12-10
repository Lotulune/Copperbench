# Windows 0.2.0 publication

[Windows v0.2.0](https://github.com/Lotulune/Copperbench/releases/tag/v0.2.0) was published at **2026-12-10T17:31:24Z**. It was built from signed source `bec2c34364a29ff116ade3e3cca83d2a5e602806`, the merge of the installer brand fix in [PR #216](https://github.com/Lotulune/Copperbench/pull/216). Since the release preparation in [PR #215](https://github.com/Lotulune/Copperbench/pull/215) (`3847e2272`), only the legacy NSIS script, `CHANGES-FROM-UPSTREAM.md` and this record changed. [Main regression](https://github.com/Lotulune/Copperbench/actions/runs/48595804403) passed on that source. The Linux release ships the same source.

## Public package verification

The [Windows release workflow](https://github.com/Lotulune/Copperbench/actions/runs/48596231825) ran these checks before publication, and they passed:

- release tests and Javadoc;
- preparation of the six packaged Gradle distributions;
- packaging and installer branding;
- SBOM and provenance;
- payload and draft checks.

Its production deployment was approved on the repository owner's instruction. The first run of the tag failed before any release existed; see [Windows release workflow](#windows-release-workflow).

The [independent public verifier](https://github.com/Lotulune/Copperbench/actions/runs/48635900410) did the following:

- downloaded and hashed all 21 public assets;
- checked the checksums, the API digests and the exact source and run provenance;
- inspected the packaged version, the source documents, the UI dependency license notices and the template and class markers.

Its 11 evidence files were hashed again locally, and the 20 entries of `SHA256SUMS.txt` match the release API digests. The published `plugins/generator-1.20.1.zip` has the same SHA-256 as in the Linux candidate.

The release has six more assets than 0.1.22: one `copperbench-update-windows-x64-gradle-*` component for each bundled Gradle distribution (9.8.2, 9.7.1, 9.7.0, 9.6.1, 9.6.0 and 8.8).

| File | Bytes | SHA-256 |
| --- | --- | --- |
| [Copperbench.0.2.0.Windows.64bit.exe](https://github.com/Lotulune/Copperbench/releases/download/v0.2.0/Copperbench.0.2.0.Windows.64bit.exe) | 1033087657 | `979760f087a4688f1408a92bd44300202b1a5b08fb82aeb9572affa583f4b8c0` |
| [Copperbench.0.2.0.Windows.64bit.zip](https://github.com/Lotulune/Copperbench/releases/download/v0.2.0/Copperbench.0.2.0.Windows.64bit.zip) | 1454864709 | `5a1be84de7598187fb53388e2d6ea23f7b115330cc0de56eae167abec83a22dd` |
| [Copperbench.0.2.0.Windows.64bit.msix](https://github.com/Lotulune/Copperbench/releases/download/v0.2.0/Copperbench.0.2.0.Windows.64bit.msix) | 1475984173 | `d9844a5c8a34d8eae521369f13fefd83690dade57eea9ed5f58277d559bc4b37` |

Installation, upgrade, user-file retention and removal results are recorded separately in [public-package acceptance](installed-release-0.2.0.md).

The installed and in-game checks below used a local Windows candidate of the sync branch, built from `35336819c`. It is not the published bytes.

Some things are not inferred from cloud automation:

- Windows packages remain Authenticode unsigned.
- MSIX installation, UAC and full Windows 11 desktop or player acceptance are not established by these checks.

[Linux publication](linux-publication-0.2.0.md) and [current downloads](../releases/current.md) cover the other platform and the public entry points. Tagged and shipped documentation keeps its build-time preparation text; this record does not change released bytes.

## Release preparation

0.2.0 moves the upstream base from MCreator 2026.2.33518 to MCreator 2026.3.49611 and makes Minecraft 26.3 a supported track for Fabric and NeoForge. The project owner started the sync on 2026-12-08 and approved each phase. It was developed on `integration/2026.3` and merged into `main` with [#214](https://github.com/Lotulune/Copperbench/pull/214) on 2026-12-10.

These pull requests were merged into `main` after the 0.1.22 release preparation:

| Pull request | Merged | Change |
| --- | --- | --- |
| [#207](https://github.com/Lotulune/Copperbench/pull/207), [#209](https://github.com/Lotulune/Copperbench/pull/209) | 2026-12-07, 2026-12-08 | 0.1.22 Linux authorization and publication records |
| [#208](https://github.com/Lotulune/Copperbench/pull/208) | 2026-12-08 | Linux acceptance binds packages to their authorized candidate source |
| [#211](https://github.com/Lotulune/Copperbench/pull/211) | 2026-12-08 | Security backports from MCreator 2026.3.49611 |
| [#210](https://github.com/Lotulune/Copperbench/pull/210) | 2026-12-08 | NeoForge 1.20.1 loot tables and trim recipe in the 1.20.1 data folders |
| [#212](https://github.com/Lotulune/Copperbench/pull/212) | 2026-12-10 | Structured food gets the editor's 32-tick use duration |
| [#214](https://github.com/Lotulune/Copperbench/pull/214) | 2026-12-10 | MCreator 2026.3.49611 sync and Minecraft 26.3 |
| [#213](https://github.com/Lotulune/Copperbench/pull/213) | 2026-12-10 | Task records whose owner process ended are settled |

User-visible changes are listed in the [Windows release notes](../releases/v0.2.0.md) and the [Linux release notes](../releases/v0.2.0-linux.md):

- MCreator 2026.3.49611 as the upstream base, with its security fixes;
- Minecraft 26.3 supported for NeoForge (upstream generator) and Fabric (bundled Goldorion generator `26.3-2026.3-2.10.3` with Copperbench template fixes);
- migration of workspaces created with the 26.3 preview, whose lock and verification files are moved and reported, not deleted;
- Minecraft 26.1.2 retired for new workspaces;
- NeoForge 21.1.265 for new NeoForge 1.21.1 workspaces;
- SDK, MCP and headless creation of mobs with spawn eggs on 26.2 and 26.3, and the default food use duration;
- task records whose owner process ended;
- the NeoForge 1.20.1 data folders.

Product identity, first-party release fixtures, About/help and the UI handshake advance to 0.2.0 together. The upstream records move to MCreator 2026.3.49611 at the same time: `compliance/baseline.lock.json`, `UPSTREAM.md`, `CHANGES-FROM-UPSTREAM.md`, `compliance/THIRD_PARTY_NOTICES.md`, `compliance/BRANDING.md` and the license snapshot. The lock file's hashes are the SHA-256 of the files at upstream commit `b3bc648485848dca471679fd5d59fc1cabf9ce30`. `LICENSE.txt` is byte-identical to the 2026.2.33518 copy.

### Source verification

The pull requests recorded their own checks; they are not repeated here. Highlights:

- **#214**, on its merged head `be843ed78`: the Java, UI, MCP conformance, Ubuntu package smoke and release control jobs and the Stage 15 Linux candidate passed. Two failures on earlier heads were fixed in the pull request:
  - the NSIS setup fixtures lacked the JBR properties;
  - the Linux NeoForge 1.21.1 render check still waited for NeoForge 21.1.232.
- **#214, before the pull request**: four local phases on Windows. Phase 1 ran the full Java suite (1839 tests, 0 failures), Javadoc, ui-core, ui-shell, Playwright and MCP conformance. Phase 2 swept six generators with `GeneratorsTest`, and none regressed against `main`. Phase 3 ran 26.3 native delivery for both loaders, `GeneratorsTest` 22/22 for `fabric-26.3` and `neoforge-26.3`, the four 1.x golden builds and the `datapack-26.3.x` GameTests.
- **#213**, on its merged head `791221507`: all checks passed, after a rerun for a transient Maven Central 429. Locally, the new and changed tests failed on `main` (6 of 13) and passed with the change.

#### Local Windows candidate

On 2026-12-09 and 2026-12-10 a Windows candidate of the sync branch was built from `35336819c` and accepted locally. It still carried the 0.1.22 version strings. The [local acceptance record](integration-2026.3-local-acceptance.md) has the details.

- **Installed checks:**
  - isolated installation;
  - desktop start and exit;
  - the new-workspace list;
  - 26.3 creation from another working directory, with the bundled JDKs handed to Gradle;
  - migration of both 26.3 preview fixtures.
- **In game, Fabric 26.3 and NeoForge 26.3:** clients were started through the SDK `run_client` lifecycle, in unique test worlds. All checks passed:
  - HUD;
  - modded entity attributes;
  - a modded mob in a dungeon spawner;
  - ore and plant generation;
  - a block and a food item;
  - save and reopen;
  - Quit Game with lifecycle `succeeded`.
- **Generator selector:** it failed on the candidate. After the fix, it passed in a copy of the installation with only `lib/copperbench.jar` replaced.

Merged after the candidate and covered only by automated tests and CI:

- NeoForge 21.1.265;
- #212 and #213;
- the generator selector fix, apart from the jar-replaced re-check.

#210 was in the candidate, but NeoForge 1.20.1 was not exercised on it.

#### Checks on the preparation source

These checks ran locally on Windows on the preparation source, and all passed:

- **Java:** `dev.copperbench.release.*`, `dev.copperbench.gradle.*` and `ProductIdentityTest` with JBR 25.0.5.1. 28 classes, 64 tests, 0 failures, 3 skipped by their environment gates.
- **Product status:** `node scripts/verify-product-status.mjs`.
- **Node release tests:** `linux-release-authorization` (64), `product-release-history` (3) and `linux-candidate-metadata` (7).
- **Python release tests:** `test_cloud_acceptance` (16), `test_public_assets` (5) and `test_candidate_package` (12).
- **PowerShell tests:** `verify-release-source`, `New-ReleaseMetadata` and `Test-ReleaseAssets`.
- **UI tests:** `npm test --prefix ui-core` (53) and `npm test --prefix ui-shell` (94).
- **Markdown links.**

The baseline hashes were computed from the blobs at the upstream commit, with the method that reproduces the recorded 2026.2.33518 hashes.

### Windows release workflow

The Windows export copies the Gradle distributions named in `platform/windows/windows.gradle` only when it finds them in the build machine's Gradle home, and silently skips the others. The release workflow never prepared them. The 0.1.22 release has no `copperbench-update-windows-x64-gradle-*` components, so its Windows packages carried no Gradle distribution. `UpdatePackageBuilder` writes one such component per bundled distribution. The Linux build downloads all six.

`deploy.yml` now has a "Prepare packaged Gradle distributions" step after the release tests. It reads `GradleDistributionPool.PACKAGED_VERSIONS` (9.8.2, 9.7.1, 9.7.0, 9.6.1, 9.6.0 and 8.8). For each version the build has not already unpacked, it downloads the distribution from `services.gradle.org`, checks it against the published SHA-256 and unpacks it into the layout the Linux build uses. The package step then fails if any version is missing from `build/export/win64/gradle-dists` or has no update component.

Effects:

- New 26.3 workspaces in an installed Windows product find Gradle 9.8.2 and 9.7.1 locally, as on Linux.
- The Windows packages and the release grow by six distributions, about 140 to 165 MB each unpacked. The local candidate's ZIP, which carried four of the versions twice, was 2082656452 bytes, under GitHub's 2 GiB asset limit. The published ZIP is 1454864709 bytes.

The first `v0.2.0` release run ([48574942796](https://github.com/Lotulune/Copperbench/actions/runs/48574942796)) prepared all six distributions, built every package and passed this check. It then failed the distribution brand check, because the upstream 2026.3 install check in the legacy NSIS script named `mcreator.exe` and MCreator. No draft release was created. The check now names Copperbench. The brand check runs only in `deploy.yml`, so pull request CI did not see it; `pwsh -NoProfile -File scripts/stage0/Test-DistributionBrand.ps1` runs its source part locally.

Pull request CI does not run `deploy.yml`. The step's script was run locally once: five versions were already present and were skipped, and Gradle 8.8 was downloaded, matched its published checksum and was unpacked. In the [published run](https://github.com/Lotulune/Copperbench/actions/runs/48596231825) the step prepared all six versions, and the package check found each of them with an update component.

### Not verified

- MSIX installation and upgrade.
- Minecraft 26.3 on Linux. The Linux packages were verified as described in the [Linux publication record](linux-publication-0.2.0.md).
- Creating a workspace with no network. The offline preference does not reach the headless setup build.
- A naturally generated dungeon. Dungeon rooms were placed with the vanilla feature at a prepared location.
- The legacy workspace settings dialog of an existing 26.1.2 workspace, which was not opened in the UI.
- Building or running a migrated preview workspace, and a preview workspace written by a released preview build.
- The food use duration default and the task record fix in an installed product or in game.
- Player-controlled gameplay on 1.20.1, 1.21.1 and 26.2. Those were checked by generator sweeps, golden builds and CI client smokes.

### Known issues

- The legacy About dialog reports the core as `2026.3.99999`; 0.1.22 showed `2026.2.99999` the same way.
- Gradle 9.8.2 reports the `-Porg.gradle.java.installations.*` arguments as deprecated, to be removed in Gradle 10.
- The structured block contract cannot write ore generation fields.
- The Fabric 26.3 workspace template uses Fabric Loom `1.18-SNAPSHOT`, as upstream does. The GameTest host keeps Loom 1.17.21 and Gradle 9.6.0. Revisit when Loom 1.18 is released.
- The known `neoforge-1.20.1` template issues from 0.1.22 remain, apart from the data folders fixed by #210.

### Package and publication boundary

This section records the source state before packaging. The publication records added after release identify the actual bytes.

Workspace data changes:

- Overlay grid fields are renamed as upstream 2026.3 does.
- Opening a workspace runs the upstream 2026.3 format upgrades.
- 26.3 preview workspaces are migrated on first open.

Workspaces saved by 0.2.0 are not guaranteed to open correctly in 0.1.x.

Generated code changes on these tracks:

- the 26.3 tracks;
- NeoForge 1.21.1 for new workspaces;
- the `neoforge-1.20.1` data folders;
- the templates touched by the upstream sync and the phase 2 fixes.

Linux retains `formalSupportClaim=false`. Historical support records keep their original scope.
