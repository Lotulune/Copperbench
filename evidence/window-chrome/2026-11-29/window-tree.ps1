# Lists the foreground window, every top-level window of java.exe and the child tree of visible SunAwtFrame windows, with owning thread ids. Usage: pwsh -NoProfile -File window-tree.ps1
$ErrorActionPreference = 'Stop'
Add-Type -Namespace Probe -Name T -MemberDefinition @'
public delegate bool EnumProc(System.IntPtr hWnd, System.IntPtr lParam);
[DllImport("user32.dll")] public static extern System.IntPtr GetForegroundWindow();
[DllImport("user32.dll")] public static extern uint GetWindowThreadProcessId(System.IntPtr hWnd, out uint processId);
[DllImport("user32.dll", CharSet = CharSet.Unicode)] public static extern int GetWindowText(System.IntPtr hWnd, System.Text.StringBuilder text, int count);
[DllImport("user32.dll", CharSet = CharSet.Unicode)] public static extern int GetClassName(System.IntPtr hWnd, System.Text.StringBuilder text, int count);
[DllImport("user32.dll")] public static extern bool EnumWindows(EnumProc proc, System.IntPtr lParam);
[DllImport("user32.dll")] public static extern bool EnumChildWindows(System.IntPtr parent, EnumProc proc, System.IntPtr lParam);
[DllImport("user32.dll")] public static extern bool IsWindowVisible(System.IntPtr hWnd);
[DllImport("user32.dll")] public static extern System.IntPtr GetParent(System.IntPtr hWnd);
[DllImport("user32.dll")] public static extern System.IntPtr GetWindow(System.IntPtr hWnd, uint cmd);
[DllImport("user32.dll")] public static extern int GetWindowLongW(System.IntPtr hWnd, int index);
[DllImport("user32.dll")] public static extern bool GetWindowRect(System.IntPtr hWnd, out RECT rect);
[StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left, Top, Right, Bottom; }
'@
function D([IntPtr] $h) {
  $p = 0; $tid = [Probe.T]::GetWindowThreadProcessId($h, [ref]$p)
  $t = New-Object System.Text.StringBuilder 256; [void][Probe.T]::GetWindowText($h, $t, 256)
  $c = New-Object System.Text.StringBuilder 256; [void][Probe.T]::GetClassName($h, $c, 256)
  $r = New-Object Probe.T+RECT; [void][Probe.T]::GetWindowRect($h, [ref]$r)
  $owner = [Probe.T]::GetWindow($h, 4)
  'hwnd=0x{0:X} tid={1} vis={2} class="{3}" title="{4}" style=0x{5:X8} ex=0x{6:X8} owner=0x{7:X} rect=({8},{9})-({10},{11})' -f $h.ToInt64(), $tid, [int][Probe.T]::IsWindowVisible($h), $c, $t, [Probe.T]::GetWindowLongW($h,-16), [Probe.T]::GetWindowLongW($h,-20), $owner.ToInt64(), $r.Left, $r.Top, $r.Right, $r.Bottom
}
'{0} FOREGROUND {1}' -f (Get-Date -Format 'HH:mm:ss.fff'), (D ([Probe.T]::GetForegroundWindow()))
$java = @(Get-Process java -ErrorAction SilentlyContinue | ForEach-Object Id)
$top = New-Object System.Collections.Generic.List[IntPtr]
[void][Probe.T]::EnumWindows({ param($h, $l) $top.Add($h); $true }, [IntPtr]::Zero)
foreach ($h in $top) {
  $p = 0; [void][Probe.T]::GetWindowThreadProcessId($h, [ref]$p)
  if ($java -notcontains $p) { continue }
  $c = New-Object System.Text.StringBuilder 256; [void][Probe.T]::GetClassName($h, $c, 256)
  if ($c.ToString() -match '^(IME|MSCTFIME UI|GDI\+ Hook Window Class)$') { continue }
  'TOP ' + (D $h)
  if ($c.ToString() -eq 'SunAwtFrame' -and [Probe.T]::IsWindowVisible($h)) {
    $kids = New-Object System.Collections.Generic.List[IntPtr]
    [void][Probe.T]::EnumChildWindows($h, { param($k, $l) $kids.Add($k); $true }, [IntPtr]::Zero)
    foreach ($k in $kids) { '    child parent=0x{0:X} {1}' -f ([Probe.T]::GetParent($k)).ToInt64(), (D $k) }
  }
}
