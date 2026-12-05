# Public installer lifecycle — 0.1.21

[Cloud replay 46742492217](https://github.com/Lotulune/Copperbench/actions/runs/46742492217) passed for the **published Windows EXE and the Linux graphical Setup.tar.gz**. It upgraded from the published 0.1.20 installers. The product packages were downloaded and verified against their public digests and signed source/run provenance. The harness did not rebuild or replace any product binary.

- **Binary source:** `18fa33ee559e92eb956b5a5d6cb2e7a033af2aa0`.
- **Harness:** `c577abbfaaa2bb4ca0a2043cb21f283fcac617a0`, the merge of the Linux authorization. The run was dispatched after both releases existed.
- **Scope:** the published-package checks use `packs_only=true`, so this is installation plus selected Core and data-pack acceptance, not a full mod or desktop certification.
- **Attempts:** both jobs passed on the first attempt.

## Passed checks

- **Provenance:** public package and metadata provenance and the extracted installer identity were checked for 0.1.21 and 0.1.20, together with the bilingual language and theme component checks and offscreen previews.
- **Fresh installation:** per-user installation, OS registration and the installed application bytes were checked, along with a smoke test of installed Core data packs: create, edit and export, including the prepared legacy-wrapper migration.
- **Fresh uninstall:** user additions, preferences and the external workspace sentinel were preserved.
- **Upgrade:** 0.1.20 was installed and then upgraded to 0.1.21. The version and registration were confirmed. The installed JAR matches the new public payload and differs from the old application hash.
- **After the upgrade:** the user-file, preference, workspace and export sentinels were kept. The installed Core exported data-pack ZIPs. Normal shutdown worked, and the upgraded uninstall finished with user data retained.

| Variant | Lifecycle checkpoints | Installed 0.1.21 JAR SHA-256 | Upgraded-from 0.1.20 JAR SHA-256 |
| --- | --- | --- | --- |
| windows-setup | 16 passed | `e0778b4d24d4aed7689e854168493072fbef421cdfd894a7d2f2a29ec9fbd223` | `7a5dd1802f2c4320240e16efe8938f018d8f59ed5363b6bcac37c2c167082126` |
| linux-setup | 16 passed | `3f32412d2fb7fb0565749f999a00b4ddaee96e88223fe82dfc28cdbfbd07098e` | `11538ce1342669e87bb8ab08c721eaaa3610e92965da06d03e1887513e16e7ec` |

The installed 0.1.21 JAR hashes also match the independent inspections of two packages:

- the public Windows portable ZIP ([verifier 46725697495](https://github.com/Lotulune/Copperbench/actions/runs/46725697495));
- the frozen Linux portable tarball ([consumer 46725687778](https://github.com/Lotulune/Copperbench/actions/runs/46725687778)).

The 0.1.20 hashes are the same as those recorded in [the 0.1.20 acceptance](installed-release-0.1.20.md).

Every downloaded evidence-file digest was checked locally: 163 Windows files and 148 Linux files. Raw results, previews, command logs, task receipts and hash manifests stay in the workflow artifacts.

## Scope

The runners were Windows Server 2025, and Ubuntu 24.04 under Xvfb. The Windows result lists non-ASCII installation paths as unverified, because of how the external Java test driver encodes its arguments.

This run does not certify:

- a Windows 11 interactive desktop, UAC, or MSIX or DEB installation;
- full GNOME Wayland/Xorg sessions;
- real-account CLI workflows;
- full installed Fabric/NeoForge acceptance;
- player controls or saving and reopening a world.

It does not exercise adopted Gradle projects either; those were checked before tagging on a locally built portable package (see the [Windows record](maintenance-release-0.1.21.md#local-package-check)). Linux `formalSupportClaim=false` is unchanged.
