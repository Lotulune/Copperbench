# Title-bar close button on an inactive window (Windows, 2026-11-29)

**Result: not reproduced.** Nine single clicks on the custom title bar's close button closed the window every time,
including the foreground states from the original report. No product code was changed.

## Report under investigation

During the ADR-0020 step 4 desktop check on 2026-11-28, one close click was lost, at 21:34:53. The Gradle project
window had just been launched, and `open_application("Java")` (computer use) was the only step that brought it
forward; it had received no click inside. A second click closed the window. Nothing was logged for the first. In an
earlier run (21:31:15), the window had just received a click inside the page, and the close button worked on the first
click. A foreground probe that printed at 21:35:06 showed a `java` window with an empty title, but it printed after
the second click, so it does not show the state before the first one. That build was the same source as commit
`2ea896fc0`; nothing on the paths below changed between it and the tested commit.

## How the close click is handled

- The close button is a web button. `FramelessTitlebar.tsx` reports it with `data-window-chrome-kind="client"`, so
  the native hit test answers `HTCLIENT` for it. The `HTCLOSE`, `WM_NCLBUTTONDOWN` and `WM_SYSCOMMAND` handling in
  `WindowsWindowChromeController` is not on this path. The frame only receives `WM_NCHITTEST` for points outside its
  child windows, and the JCEF child covers the whole client area.
- Path: Chromium's child window → page `pointerdown`/`pointerup`/`click` → React `onClick` → `windowBridge.close()` →
  `cefQuery("copperbench:window:close")` → `JcefWindowBridgeTransport.perform("close")` → the window's close action.
  For a project window that is `GradleProjectWindow.closeWindow()`, whose `confirmClose` asks only when there are
  unsaved drafts or a running Agent task.
- `windowBridge` is bound once when the page module loads, so a missing native host would break every click, not
  only the first. A failed `cefQuery` logs `Native window action failed` through the console handler.
- The title-bar pointer handler treats presses within 8 CSS px of the window edge as a resize. In the current skin the
  bar is 48 px high with 8 px right padding and the close button is 36 × 34 px, so the button lies outside both bands
  except for its top pixel row.
- Window tree in WR mode (from `window-tree.ps1`): `SunAwtFrame` and `SunAwtCanvas` on the AWT thread;
  `CefBrowserWindow` (`WS_EX_NOACTIVATE`), `Chrome_WidgetWin_1` and `Chrome_RenderWidgetHostHWND` on the CEF UI thread.
  Hidden top-level CEF windows with empty titles: `Client_TempWindow` and `Chrome_WidgetWin_0`. Hover tooltips are
  top-level `Chrome_WidgetWin_1` popups with an empty title (`WS_EX_NOACTIVATE | WS_EX_TRANSPARENT | WS_EX_TOPMOST`).

## Setup

- Source `1c1962dcd` (main after PR #190), `jar` built with `scripts/run-gradle-external.ps1`, started with the JBR 25
  `java` launcher, `-Dcopperbench.productShell=true` and a new `COPPERBENCH_HOME`. JCEF 137 in WR mode.
- Windows 11 Pro 26100, 125 % scaling (120 DPI), same machine as the report.
- Workspace: a copy of a Fabric 1.21.1 workspace. Projects: a copy of the adopted `emberkit` Gradle project and, for
  trials 8–9, a copy inside a new git repository with the `.gitignore` decision still open (as in the report).
- Input: computer-use synthetic clicks, the same tool as the report, aimed at the centre of the close button.
- Before each click, `GetForegroundWindow` and the window tree were recorded with `window-tree.ps1`.

## Trials

| # | Window clicked | Foreground before the click | One click closed it |
| --- | --- | --- | --- |
| 1 | workspace | Notepad (other process) | yes |
| 2 | workspace | Gradle project window (same process) | yes |
| 3 | Gradle project | Notepad | yes |
| 4 | Gradle project | hidden `Client_TempWindow` (same process, empty title), left in front by closing the workspace window while its page had focus | yes |
| 5 | Gradle project, freshly launched, never activated | Notepad | yes |
| 6 | Gradle project, freshly launched | hidden `Chrome_WidgetWin_0` (same process, empty title), set with `SetForegroundWindow` | yes |
| 7 | Gradle project, freshly launched | the project window itself after `open_application("Java")`, clicked at the report's coordinates (1219, 89) | yes |
| 8 | Gradle project with the open `.gitignore` decision, diagnostic build | as in trial 7 | yes |
| 9 | as in trial 8 | as in trial 7, after one click on an empty part of the title bar | yes |

Trial 8, from the product log of the diagnostic build (`close-click-diagnostics.patch`):

```text
02:40:55 frame msg=0x210 wParam=0x201                      WM_PARENTNOTIFY: Windows delivered the press
02:40:55 pointerdown t=25757 target=svg@window-close-btn
02:40:55 pointerup   t=25758 target=svg@window-close-btn
02:40:55 click       t=25758 target=svg@window-close-btn
02:40:55 bridge action close
```

Trial 9 showed the title-bar press taking and releasing pointer capture (`gotpointercapture` → `pointerup` →
`lostpointercapture`) before the close click, so a stuck title-bar capture did not swallow the next press.

## Observations

- Synthetic press and release reach the page about 1 ms apart. A layout change cannot land between them, so a lost
  synthetic click is lost before the page (the press never reaches Chromium) or aimed at another element.
- Closing a window while its page has keyboard focus leaves the foreground on the hidden `Client_TempWindow`. The
  remaining Copperbench window is not activated, although the next click on it still works (trial 4).

## Limits

- Only synthetic input from computer use (`SendInput`) was used; a physical mouse was not tested.
- The report's state just before its first click cannot be rebuilt: there is no foreground reading between
  `open_application` and that click, and its build logged no input events. In trials 7–8 `open_application`
  activated the project frame itself (checked with `window-tree.ps1`); whether it did so in the report is unknown.
- A project argument does not create a second native window: the start page is constructed but stays
  non-displayable, and the window trees showed no other `SunAwtFrame`.

## If it happens again

Apply `close-click-diagnostics.patch` (`git apply`), build, start with `-Dcopperbench.diag.closeClick=true`, and read the
`[cbdiag]` lines in the product log for the lost click:

- no `frame msg=0x210 wParam=0x201`: Windows did not deliver the press to this window;
- a press but no `click` on `window-close-btn`: the click was lost in the page;
- a `click` but no `bridge action close`: the request was lost between the page and Java.
