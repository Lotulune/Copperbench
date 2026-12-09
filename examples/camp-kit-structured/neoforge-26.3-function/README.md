# NeoForge 26.3 function acceptance fixture

[Version copy delivery](../../../sdk/python/version_copy_delivery.py) installs this fixture in the copied `neoforge-26.3` target workspace, builds it and runs this independent host against the final JAR. The fixture contains only test code and resources; the function body is created in the 26.2 source through the Native API and must arrive unchanged in the copy.

The [fixed manifest](required-cases.json) contains only T13 under `camp-kit-function-v1`, minimum 1, SHA-256 `0631c25a606d553a868fed4c0e02adda1d95852f1ac9cd26e6097a3c367d02c1`.

The [host](src/gametest/java/copperbench/acceptance/AcceptanceTests.java) loads the generated function from the final JAR and executes it through the real server function manager. It independently reads score `camp_probe / camp_count = 11` and the gold block at `(8,80,8)`. It also preserves the real parser's line-1 diagnostics for an unknown command and missing item reference; these negatives do not increase the business case count.

```powershell
pwsh -NoProfile -File scripts/run-gradle-external.ps1 runVersionCopyDelivery '-Pp263Generator=neoforge-26.3' '-Pp263GradleHome=C:/Users/Administrator/.gradle' --no-daemon --console=plain
```

The structured 26.3 element harnesses that used this fixture with the native preview were retired on 2026-12-09, when the adopted upstream and Goldorion 26.3 generators made 26.3 a supported track. Element generation for 26.3 is now covered by the GeneratorsTest sweep and the nightly 26.3 delivery job.
