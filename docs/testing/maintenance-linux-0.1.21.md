# Linux 0.1.21 exact-candidate release authorization

On 2026-12-02 the user asked for the 0.1.21 release to be completed on their behalf, after the release preparation of [PR #197](https://github.com/Lotulune/Copperbench/pull/197) was merged and Windows 0.1.21 was published. This authorizes only the following frozen Linux 0.1.21 candidate, after producer and independent consumer verification. Full installed/player acceptance was not repeated for this authorization; `formalSupportClaim=false`.

This report is digest-bound. Record subsequent publication and installation checks separately without changing these frozen bytes.

## Source and verified CI

- Binary source: `18fa33ee559e92eb956b5a5d6cb2e7a033af2aa0`; target tag: `v0.1.21-linux-stable`.
- Main producer: [run 46710986971](https://github.com/Lotulune/Copperbench/actions/runs/46710986971).
- Independent consumer: [run 46725687778](https://github.com/Lotulune/Copperbench/actions/runs/46725687778).
- Receipts: [producer run](../../evidence/maintenance/2026-12-02/linux-0121/candidate-run.json), [producer jobs](../../evidence/maintenance/2026-12-02/linux-0121/candidate-jobs.json), [consumer run](../../evidence/maintenance/2026-12-02/linux-0121/candidate-consumer-run.json), [consumer jobs](../../evidence/maintenance/2026-12-02/linux-0121/candidate-consumer-jobs.json).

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

Candidate ID: `sha256:af9a2f95a4f39f7fababe77cbf9893654e54bfdd22866649c37509799ef98cf1`. The [original metadata](../../evidence/maintenance/2026-12-02/linux-0121/consumer/LINUX-CANDIDATE-METADATA.json) keeps its original development/not-certified flags. The separate exact-tuple authorization governs publication.

The independent consumer downloaded and verified:

- every frozen file;
- source and run provenance;
- source-bound documents;
- the application version;
- both UI dependency license notices;
- legacy template and class markers.

[Package inspection](../../evidence/maintenance/2026-12-02/linux-0121/consumer/archive-entry-verification.json) and [provenance](../../evidence/maintenance/2026-12-02/linux-0121/consumer/provenance/provenance-verification.json) record those checks. Every entry in the consumer's evidence hash manifest was checked again locally. This does not claim that all Linux packages were downloaded or run locally.

| File | Bytes | SHA-256 |
| --- | --- | --- |
| `Copperbench 0.1.21 Linux x86_64 Setup.tar.gz` | 1117019860 | `b373f2e8ace756de7d69dd54c959c789baeaaf76c732caa9c21e40f667f4d608` |
| `copperbench_0.1.21_amd64.deb` | 1031502474 | `4c161abf61f127b2efc4d05d88ee18b3449075d541fa6138b8aa5b9d09d2939e` |
| `Copperbench 0.1.21 Linux x86_64.tar.gz` | 1114014776 | `78a89c711323539bbc463058fac463fb72db5aad8ddf8ab8ed0f6104e31394b2` |

## Publication constraints

`maintenance-ci-0.1.21` permits only this source, producer run, tag and exact package digests, together with successful CI receipts, explicit user publication authorization and this report hash. The [previous authorization](../../evidence/maintenance/2026-12-02/linux-0121/previous-020-authorization.json) is retained.

These remain required: signed latest-main tags, the production environment, the allowed source delta, provenance and a complete downloaded-draft comparison.

This authorization does not claim full GNOME/Wayland desktop, real-account CLI or player-controlled gameplay certification. [Release notes](../releases/v0.1.21-linux.md) and [current downloads](../releases/current.md) report the public state separately.
