# Linux 0.2.0 exact-candidate release authorization

On 2026-12-10 the user signed off the Windows 0.2.0 tag and its production deployment, and asked for the Linux release to proceed. The release preparation is [PR #215](https://github.com/Lotulune/Copperbench/pull/215); the installer brand fix that the Windows release needed followed in [PR #216](https://github.com/Lotulune/Copperbench/pull/216). This authorizes only the following frozen Linux 0.2.0 candidate, after producer and independent consumer verification. Full installed/player acceptance was not repeated for this authorization; `formalSupportClaim=false`.

This report is digest-bound. Record subsequent publication and installation checks separately without changing these frozen bytes.

## Source and verified CI

- Binary source: `bec2c34364a29ff116ade3e3cca83d2a5e602806`, the merge of #216; target tag: `v0.2.0-linux-stable`.
- The Windows tag `v0.2.0` is on the same commit, so the two releases have no source delta. The Windows release was published from [run 48596231825](https://github.com/Lotulune/Copperbench/actions/runs/48596231825) on 2026-12-10.
- The candidate built from the #215 merge `3847e2272` ([run 48574173214](https://github.com/Lotulune/Copperbench/actions/runs/48574173214)) is not used. #216 changed `platform/windows/installer/install.nsi`, a candidate input, and the Windows tag moved to its merge.
- Main producer: [run 48595804194](https://github.com/Lotulune/Copperbench/actions/runs/48595804194).
- Independent consumer: [run 48612226026](https://github.com/Lotulune/Copperbench/actions/runs/48612226026), with its harness on `bec2c3436`.
- Receipts: [producer run](../../evidence/maintenance/2026-12-11/linux-020/candidate-run.json), [producer jobs](../../evidence/maintenance/2026-12-11/linux-020/candidate-jobs.json), [consumer run](../../evidence/maintenance/2026-12-11/linux-020/candidate-consumer-run.json), [consumer jobs](../../evidence/maintenance/2026-12-11/linux-020/candidate-consumer-jobs.json).

All thirteen required candidate steps passed:

- platform/generator and metadata contracts;
- portable/DEB packaging and layout;
- isolated bundled bootstrap;
- JCEF X11 startup;
- graphical installer rendering;
- Fabric/NeoForge 1.21.1 render preflights;
- metadata freezing, provenance and upload.

Optional checks do not extend this classification. The selected 26.3 installed acceptance steps and the NeoForge 26.3 Linux dependency graph job only run on manual dispatch and were skipped in this push run. Minecraft 26.3 was not built or run on Linux for this authorization.

## Frozen bytes

Candidate ID: `sha256:d2f037c67193f03dd91ee8f73f57dca153ed4b3c1c02995b3799a55308ea5725`. The [original metadata](../../evidence/maintenance/2026-12-11/linux-020/consumer/LINUX-CANDIDATE-METADATA.json) keeps its original development/not-certified flags. The separate exact-tuple authorization governs publication.

The independent consumer downloaded and verified:

- every frozen file;
- source and run provenance;
- source-bound documents;
- the application version;
- both UI dependency license notices;
- legacy template and class markers.

[Package inspection](../../evidence/maintenance/2026-12-11/linux-020/consumer/archive-entry-verification.json) and [provenance](../../evidence/maintenance/2026-12-11/linux-020/consumer/provenance/provenance-verification.json) record those checks. Every entry in the consumer's evidence hash manifest was checked again locally. The [candidate manifest](../../evidence/maintenance/2026-12-11/linux-020/consumer/linux-candidate-manifest.json) lists all six Gradle distributions (9.8.2, 9.7.1, 9.7.0, 9.6.1, 9.6.0 and 8.8), and the metadata lists one update component for each. This does not claim that the Linux packages were downloaded or run locally.

| File | Bytes | SHA-256 |
| --- | --- | --- |
| `Copperbench 0.2.0 Linux x86_64 Setup.tar.gz` | 1437248946 | `3b4294fa94c39dd18ba7f26d77d6e5de48089329016d900149e7e0e92a8be655` |
| `copperbench_0.2.0_amd64.deb` | 1342265648 | `3e9708a8cd397030d3973ec717daec7ba9e6f432a81de864f4facccbb1049f40` |
| `Copperbench 0.2.0 Linux x86_64.tar.gz` | 1434394076 | `9943e7a2671d496d90d633ceb4b1749cd45eb447b52f3eff3f4907d14b7737fd` |

## Publication constraints

`maintenance-ci-0.2.0` permits only this source, producer run, tag and exact package digests, together with successful CI receipts, explicit user publication authorization and this report hash. The [previous authorization](../../evidence/maintenance/2026-12-11/linux-020/previous-022-authorization.json) is retained.

These remain required: signed latest-main tags, the production environment, the allowed source delta, provenance and a complete downloaded-draft comparison. The Windows 0.2.0 release was published before this authorization was prepared, so merging it does not move the Windows tag off the latest `main` during a release run.

This authorization does not claim full GNOME/Wayland desktop, real-account CLI or player-controlled gameplay certification. [Release notes](../releases/v0.2.0-linux.md) and [current downloads](../releases/current.md) report the public state separately.
