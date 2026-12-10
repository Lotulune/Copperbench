ManifestDPIAware true
Unicode true

!addplugindir "${NSIS_DIR}\Plugins\x86-unicode"
!addincludedir "${NSIS_DIR}\Include"

SetCompressor "bzip2" ; to improve installer open performance and its size

!include "MUI2.nsh"

!define MCREATOR_VERSION "%mcreator%"
!define PRODUCT_VERSION "%productversion%"
!define BUILD "%build%"

!define BITS "64"

!searchreplace MCREATOR_VERSION_SHORT ${MCREATOR_VERSION} "." ""

Name "Copperbench ${PRODUCT_VERSION}"
BrandingText "Copperbench ${PRODUCT_VERSION} - GPL-3.0 derivative"

!define MUI_PRODUCT "Copperbench"
!define MUI_ICON "..\..\platform\windows\installer\installer.ico"
!define MUI_UNICON "..\..\platform\windows\installer\uninstaller.ico"

RequestExecutionLevel admin

VIAddVersionKey ProductName      "Copperbench ${PRODUCT_VERSION} Installer"
VIAddVersionKey Comments         "Installer for Copperbench ${PRODUCT_VERSION}"
VIAddVersionKey CompanyName      "Copperbench Contributors"
VIAddVersionKey FileVersion      "${PRODUCT_VERSION}.0"
VIAddVersionKey ProductVersion   "${PRODUCT_VERSION}"
VIAddVersionKey InternalName     "CopperbenchSetup"
VIAddVersionKey OriginalFilename "CopperbenchSetup.exe"
VIAddVersionKey LegalCopyright   "Copyright %year% Copperbench Contributors"
VIAddVersionKey FileDescription  "Installer for Copperbench ${PRODUCT_VERSION}"
; PE versions have four unsigned 16-bit fields; release timestamps do not fit.
VIProductVersion                 "${PRODUCT_VERSION}.0"

OutFile "Copperbench ${PRODUCT_VERSION} Windows ${BITS}bit.exe"

InstallDir "$PROGRAMFILES${BITS}\Copperbench"
!define INSTALLSIZE 306000

!define MUI_HEADERIMAGE
!define MUI_HEADERIMAGE_BITMAP "..\..\platform\windows\installer\installer.bmp"
!define MUI_WELCOMEFINISHPAGE_BITMAP "..\..\platform\windows\installer\installer_side.bmp"
!define MUI_UNWELCOMEFINISHPAGE_BITMAP "..\..\platform\windows\installer\installer_side.bmp"

!define MUI_LICENSEPAGE_TEXT_TOP "Read the license agreement below."

!define MUI_FINISHPAGE_RUN
!define MUI_FINISHPAGE_RUN_TEXT "Start Copperbench after finish"
!define MUI_FINISHPAGE_RUN_FUNCTION LaunchAsUser

!define MUI_ABORTWARNING

!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_LICENSE ".\win${BITS}\LICENSE.txt"
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH

!define MUI_PAGE_CUSTOMFUNCTION_SHOW un.ModifyUnConfirm
!define MUI_PAGE_CUSTOMFUNCTION_LEAVE un.ModifyUnConfirmLeave
!insertmacro MUI_UNPAGE_WELCOME
UninstPage Custom un.LockedListShow un.LockedListLeave
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_UNPAGE_FINISH

!insertmacro MUI_LANGUAGE "English"

Function .onInit
ReadRegStr $R0 HKLM "SOFTWARE\Microsoft\Windows NT\CurrentVersion" "CurrentBuild"
IntCmp $R0 22000 win11_ok too_old win11_ok
too_old:
  MessageBox MB_OK|MB_ICONSTOP "Copperbench requires 64-bit Windows 11 (build 22000 or later). Windows 10 is not supported."
  Abort
win11_ok:

ReadRegStr $0 HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\${MUI_PRODUCT}" "UninstallString"

${If} $0 != ""
${AndIf} ${Cmd} `MessageBox MB_YESNO|MB_ICONQUESTION "Installer has detected a previous version of Copperbench installed. \
                 If you intend to install the new version in the same folder as the \
                 old version, you NEED to uninstall the old version first. \
                 Do you want to uninstall previous version?" /SD IDYES IDYES`
    Call UninstallPrevious
${EndIf}
FunctionEnd

Section "Copperbench ${PRODUCT_VERSION}" Installation
  SectionIn RO

  ;Do not install over an existing installation so files of different versions do not get mixed
  ${If} ${FileExists} "$INSTDIR\copperbench.exe"
  ${OrIf} ${FileExists} "$INSTDIR\lib\*.jar"
    MessageBox MB_OK|MB_ICONSTOP "Copperbench is already installed in this folder. Make sure Copperbench is not running, \
               uninstall it or delete this folder, then run this installer again." /SD IDOK
    Abort
  ${EndIf}

  ;Add files
  SetOutPath "$INSTDIR"

  File /r "win${BITS}\*"

  ;create desktop shortcut
  CreateShortCut "$DESKTOP\Copperbench.lnk" "$INSTDIR\copperbench.exe"

  ;create start menu entry
  CreateDirectory "$SMPROGRAMS\Copperbench"
  CreateShortCut "$SMPROGRAMS\Copperbench\Copperbench.lnk" "$INSTDIR\copperbench.exe"

  ;write uninstall information to the registry
  WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\${MUI_PRODUCT}" "DisplayName" "Copperbench ${PRODUCT_VERSION}"
  WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\${MUI_PRODUCT}" "Publisher" "Copperbench Contributors"
  WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\${MUI_PRODUCT}" "DisplayVersion" "${PRODUCT_VERSION}"
  WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\${MUI_PRODUCT}" "UninstallString" "$INSTDIR\uninstall.exe"
  WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\${MUI_PRODUCT}" "DisplayIcon" "$INSTDIR\copperbench.exe"
  WriteRegDWORD HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\${MUI_PRODUCT}" "EstimatedSize" ${INSTALLSIZE}
  WriteRegDWORD HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\${MUI_PRODUCT}" "NoModify" 1
  WriteRegDWORD HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\${MUI_PRODUCT}" "NoRepair" 1

  ;add .mcreator file association
  WriteRegStr HKCR ".mcreator" "" "CopperbenchWorkspaceFile"
  WriteRegStr HKCR "CopperbenchWorkspaceFile" "" "Copperbench workspace file"
  WriteRegStr HKCR "CopperbenchWorkspaceFile\shell" "" "open"
  WriteRegStr HKCR "CopperbenchWorkspaceFile\DefaultIcon" "" "$INSTDIR\copperbench.exe,0"
  WriteRegStr HKCR "CopperbenchWorkspaceFile\shell\edit" "" "Edit this Copperbench workspace"
  WriteRegStr HKCR "CopperbenchWorkspaceFile\shell\edit\command" "" "$\"$INSTDIR\copperbench.exe$\" $\"%1$\""
  WriteRegStr HKCR "CopperbenchWorkspaceFile\shell\open\command" "" "$\"$INSTDIR\copperbench.exe$\" $\"%1$\""

  WriteUninstaller "$INSTDIR\uninstall.exe"

SectionEnd

Var keepUserData
Var keepUserDataState

Function un.onInit
  ; Silent upgrade/uninstall must keep user settings unless the user opted out in the UI.
  StrCpy $keepUserDataState 1
FunctionEnd

Function un.ModifyUnConfirm
    ${NSD_CreateCheckbox} 120u -25u 70% 20u "Keep settings, recent workspaces list, and caches"
    Pop $keepUserData
    SetCtlColors $keepUserData "" ${MUI_BGCOLOR}

    ${IfThen} $keepUserDataState == "" ${|} StrCpy $keepUserDataState 1 ${|}
    ${NSD_SetState} $keepUserData $keepUserDataState
FunctionEnd

Function un.ModifyUnConfirmLeave
    ${NSD_GetState} $keepUserData $keepUserDataState
FunctionEnd

Section "Uninstall"
  ;Delete Copperbench application folders
  RMDir /r "$INSTDIR\jdk\*.*"
  RMDir /r "$INSTDIR\jdk21\*.*"
  RMDir /r "$INSTDIR\lib\*.*"
  RMDir /r "$INSTDIR\license\*.*"
  RMDir /r "$INSTDIR\plugins\*.*"
  RMDir /r "$INSTDIR\user\*.*"

  ;Delete Copperbench application files
  Delete "$INSTDIR\copperbench.exe"
  Delete "$INSTDIR\LICENSE.txt"

  ;Remove uninstaller
  Delete "$INSTDIR\uninstall.exe"

  ;Remove the installation directory
  RMDir "$INSTDIR"

  ;Remove shortcut
  Delete "$DESKTOP\Copperbench.lnk"

  ;Remove start menu entry
  Delete "$SMPROGRAMS\Copperbench\Copperbench.lnk"
  RMDir "$SMPROGRAMS\Copperbench"

  ; Optional settings/cache only. User-chosen workspace directories are never deleted.
  ${If} $keepUserDataState <> 1
    RMDir /r "$PROFILE\.copperbench\*.*"
  ${EndIf}

  ;Delete Uninstaller And Unistall Registry Entries
  DeleteRegKey HKLM "Software\${MUI_PRODUCT}"
  DeleteRegKey HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\${MUI_PRODUCT}"

  DeleteRegKey HKCR "CopperbenchWorkspaceFile"
  DeleteRegKey HKCR ".mcreator"
SectionEnd

Function UninstallPrevious
    ; Check for uninstaller.
    ReadRegStr $0 HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\${MUI_PRODUCT}" "UninstallString"

    ${If} $0 != ""
        DetailPrint "Removing previous installation"

        Push $0
        Call GetParent
        Pop $1

        ; Run the uninstaller, dynamically passing /S if the current installer is running silently
        ${If} ${Silent}
            ExecWait '"$0" /S _?=$1' $2
        ${Else}
            ExecWait '"$0" _?=$1' $2
        ${EndIf}
        ${If} $2 != 0
            MessageBox MB_OK|MB_ICONSTOP "The previous version could not be removed. Installation has stopped."
            Abort
        ${EndIf}
    ${EndIf}
FunctionEnd

Function un.LockedListShow
  !insertmacro MUI_HEADER_TEXT 'Scanning for locked files' 'Clicking next will auto-close the programs listed below'
  LockedList::AddFile "$INSTDIR\jdk\bin\java.exe"
  LockedList::AddFile "$INSTDIR\jdk\bin\javaw.exe"
  LockedList::AddFile "$INSTDIR\jdk21\bin\java.exe"
  LockedList::AddFile "$INSTDIR\jdk21\bin\javaw.exe"
  LockedList::AddFolder "$INSTDIR\plugins"
  LockedList::AddFolder "$INSTDIR\lib"
  LockedList::Dialog /autonext /autoclosesilent
  Pop $R0
FunctionEnd

Function un.LockedListLeave
  StrCpy $R1 1
FunctionEnd

Function GetParent

  Exch $R0
  Push $R1
  Push $R2
  Push $R3

  StrCpy $R1 0
  StrLen $R2 $R0

  loop:
    IntOp $R1 $R1 + 1
    IntCmp $R1 $R2 get 0 get
    StrCpy $R3 $R0 1 -$R1
    StrCmp $R3 "\" get
  Goto loop

  get:
    StrCpy $R0 $R0 -$R1

    Pop $R3
    Pop $R2
    Pop $R1
    Exch $R0

FunctionEnd

Function LaunchAsUser
  Exec '"$WINDIR\explorer.exe" "$INSTDIR\copperbench.exe"'
FunctionEnd
