# Linux 0.1.22 exact-candidate release authorization

On 2026-12-07 the user signed off the Windows 0.1.22 tag and its production deployment, and asked for the Linux release to proceed at the same time. The release preparation is [PR #205](https://github.com/Lotulune/Copperbench/pull/205); the local package check followed in [PR #206](https://github.com/Lotulune/Copperbench/pull/206). This authorizes only the following frozen Linux 0.1.22 candidate, after producer and independent consumer verification. Full installed/player acceptance was not repeated for this authorization; `formalSupportClaim=false`.

This report is digest-bound. Record subsequent publication and installation checks separately without changing these frozen bytes.

## Source and verified CI

- Binary source: `b2da4d8ab8fd96e44632e15f59decb4f6116f4b2`, the merge of #205; target tag: `v0.1.22-linux-stable`.
- The Windows tag `v0.1.22` is on `e23f55ea2`, the merge of #206. Between the two commits only `docs/testing/maintenance-release-0.1.22.md` and `product-status.json` changed, which the allowed source delta permits after freezing. #206 did not start a new Linux candidate because it changed no build inputs.
- Main producer: [run 47677357278](https://github.com/Lotulune/Copperbench/actions/runs/47677357278).
- Independent consumer: [run 47824644264](https://github.com/Lotulune/Copperbench/actions/runs/47824644264), with its harness on `e23f55ea2`.
- Receipts: [producer run](../../evidence/maintenance/2026-12-07/linux-0122/candidate-run.json), [producer jobs](../../evidence/maintenance/2026-12-07/linux-0122/candidate-jobs.json), [consumer run](../../evidence/maintenance/2026-12-07/linux-0122/candidate-consumer-run.json), [consumer jobs](../../evidence/maintenance/2026-12-07/linux-0122/candidate-consumer-jobs.json).

All thirteen required candidate steps passed:

- platform/generator and metadata contracts;
- portable/DEB packaging and layout;
- isolated bundled bootstrap;
- JCEF X11 startup;
- graphical installer rendering;
- Fabric/NeoForge 1.21.1 render preflights;
- metadata freezing, provenance and upload.

Optional checks do not extend this classification.

## Frozen bytes

Candidate ID: `sha256:15d82efff86818d4c9d741bf4ff19ec9bb244024a8b001df39f265271fa346ab`. The [original metadata](../../evidence/maintenance/2026-12-07/linux-0122/consumer/LINUX-CANDIDATE-METADATA.json) keeps its original development/not-certified flags. The separate exact-tuple authorization governs publication.

The independent consumer downloaded and verified:

- every frozen file;
- source and run provenance;
- source-bound documents;
- the application version;
- both UI dependency license notices;
- legacy template and class markers.

[Package inspection](../../evidence/maintenance/2026-12-07/linux-0122/consumer/archive-entry-verification.json) and [provenance](../../evidence/maintenance/2026-12-07/linux-0122/consumer/provenance/provenance-verification.json) record those checks. Every entry in the consumer's evidence hash manifest was checked again locally. The packaged `plugins/generator-1.20.1.zip` has the same SHA-256 as in the local Windows package built from `b2da4d8ab` for the [0.1.22 package check](maintenance-release-0.1.22.md#local-package-check). This does not claim that all Linux packages were downloaded or run locally.

| File | Bytes | SHA-256 |
| --- | --- | --- |
| `Copperbench 0.1.22 Linux x86_64 Setup.tar.gz` | 1117065627 | `f5f4867bd70bd386e444614af9c467d54d675c096cf6eeb0302be1abb51503c2` |
| `copperbench_0.1.22_amd64.deb` | 1031541874 | `9c2aa6858a7b77f8333facb4a78158ac9a08d4adef515175597ce842e1d1f3eb` |
| `Copperbench 0.1.22 Linux x86_64.tar.gz` | 1114076571 | `eff358f2561e1f0639ccf5a6677c76d84e550690f53f5166278f4869ab0a1cd0` |

## Publication constraints

`maintenance-ci-0.1.22` permits only this source, producer run, tag and exact package digests, together with successful CI receipts, explicit user publication authorization and this report hash. The [previous authorization](../../evidence/maintenance/2026-12-07/linux-0122/previous-021-authorization.json) is retained.

These remain required: signed latest-main tags, the production environment, the allowed source delta, provenance and a complete downloaded-draft comparison. This authorization is merged only after the Windows 0.1.22 release is published, because the Windows release requires its tag to stay on the latest `main`.

This authorization does not claim full GNOME/Wayland desktop, real-account CLI or player-controlled gameplay certification. [Release notes](../releases/v0.1.22-linux.md) and [current downloads](../releases/current.md) report the public state separately.
