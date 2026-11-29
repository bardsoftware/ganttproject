Unicode True
!define VERSION "$%VERSION%"
!define VERSION_BUILD "$%BUILD_NUMBER%"
!define APPFOLDERNAME "$%WINDOWS_APP_FOLDER_NAME%"
!include "MUI2.nsh"
!include "LogicLib.nsh"
!include "StrFunc.nsh"
; Declare StrStr for the installer and the uninstaller.
${StrStr}
${UnStrStr}

; Constants for SHChangeNotify call which tells Explorer that the file associations have changed.
!ifndef SHCNE_ASSOCCHANGED
  !define SHCNE_ASSOCCHANGED 0x08000000
!endif
!ifndef SHCNF_IDLIST
  !define SHCNF_IDLIST 0x0000
!endif

; Registry key where we record the extensions' default values which we replace, so that the uninstaller could restore them.
!define PREVIOUS_PROGIDS_KEY "SOFTWARE\GanttProject\PreviousProgIds"

; Removes the association written by the older versions of this installer. They wrote the default value LEGACY_VALUE
; ("GanttProject File" or "Microsoft Project File") and shell\open\command and DefaultIcon subkeys directly into the
; extension key. We remove them only if the default value is still LEGACY_VALUE and the command runs GanttProject,
; so that we don't touch anything written by other applications.
!macro RemoveLegacyAssociation EXT LEGACY_VALUE
  ReadRegStr $0 HKCR "${EXT}" ""
  ${If} $0 == "${LEGACY_VALUE}"
    ReadRegStr $1 HKCR "${EXT}\shell\open\command" ""
    ; StrStr is case-insensitive. Old versions used both ganttproject.exe and GanttProject.exe.
    !ifdef __UNINSTALL__
      ${UnStrStr} $2 $1 "ganttproject.exe"
    !else
      ${StrStr} $2 $1 "ganttproject.exe"
    !endif
    ${If} $2 != ""
      DeleteRegKey HKCR "${EXT}\shell"
      DeleteRegKey HKCR "${EXT}\DefaultIcon"
      DeleteRegValue HKCR "${EXT}" ""
    ${EndIf}
  ${EndIf}
!macroend

; Associates the extension EXT with the ProgID PROGID: makes PROGID the default value of the extension key
; and adds it to the extension's OpenWithProgids. The replaced default value is recorded, unless it was written
; by GanttProject. The association written by the older versions of this installer is removed first.
!macro AssociateExtension EXT PROGID LEGACY_VALUE
  !insertmacro RemoveLegacyAssociation "${EXT}" "${LEGACY_VALUE}"
  ReadRegStr $0 HKCR "${EXT}" ""
  ${If} $0 != "${PROGID}"
  ${AndIf} $0 != "${LEGACY_VALUE}"
  ${AndIf} $0 != ""
    WriteRegStr HKLM "${PREVIOUS_PROGIDS_KEY}" "${EXT}" $0
  ${EndIf}
  WriteRegStr HKCR "${EXT}" "" "${PROGID}"
  WriteRegStr HKCR "${EXT}\OpenWithProgids" "${PROGID}" ""
!macroend

; Reverts AssociateExtension. It removes only what GanttProject has written: PROGID from the extension's
; OpenWithProgids, and the default value if it still refers to PROGID. The default value is restored to what
; it was before the installation. The association written by the older versions of this installer is removed too.
; The extension key is deleted only if nothing else remains in it.
!macro UnassociateExtension EXT PROGID LEGACY_VALUE
  !insertmacro RemoveLegacyAssociation "${EXT}" "${LEGACY_VALUE}"
  DeleteRegValue HKCR "${EXT}\OpenWithProgids" "${PROGID}"
  DeleteRegKey /ifnosubkeys /ifnovalues HKCR "${EXT}\OpenWithProgids"
  ReadRegStr $0 HKCR "${EXT}" ""
  ${If} $0 == "${PROGID}"
    ReadRegStr $1 HKLM "${PREVIOUS_PROGIDS_KEY}" "${EXT}"
    ${If} $1 == ""
      DeleteRegValue HKCR "${EXT}" ""
    ${Else}
      WriteRegStr HKCR "${EXT}" "" $1
    ${EndIf}
  ${EndIf}
  DeleteRegKey /ifnosubkeys /ifnovalues HKCR "${EXT}"
!macroend

Name "GanttProject"
XPStyle on
Icon "ganttproject.ico"

!define MUI_ICON "ganttproject.ico"

OutFile ganttproject-${VERSION}.exe

; The default installation directory
InstallDir $PROGRAMFILES\${APPFOLDERNAME}


!define MUI_ABORTWARNING
!define MUI_FINISHPAGE_RUN_TEXT "Launch GanttProject"
!define MUI_FINISHPAGE_RUN "$INSTDIR\GanttProject.exe"

!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_LICENSE "LICENSE"
!insertmacro MUI_PAGE_COMPONENTS
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH

!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES

!insertmacro MUI_LANGUAGE "English"
!insertmacro MUI_LANGUAGE "French"
!insertmacro MUI_LANGUAGE "Russian"
!insertmacro MUI_LANGUAGE "German"
!insertmacro MUI_LANGUAGE "Italian"
!insertmacro MUI_LANGUAGE "Danish"
!insertmacro MUI_LANGUAGE "Slovak"
!insertmacro MUI_LANGUAGE "Romanian"
!insertmacro MUI_LANGUAGE "Norwegian"
!insertmacro MUI_LANGUAGE "Polish"
!insertmacro MUI_LANGUAGE "SimpChinese"
!insertmacro MUI_LANGUAGE "TradChinese"
!insertmacro MUI_LANGUAGE "Spanish"
!insertmacro MUI_LANGUAGE "Dutch"
!insertmacro MUI_LANGUAGE "Japanese"
!insertmacro MUI_LANGUAGE "Finnish"
!insertmacro MUI_LANGUAGE "PortugueseBR"
!insertmacro MUI_LANGUAGE "Slovenian"
!insertmacro MUI_LANGUAGE "Croatian"
!insertmacro MUI_LANGUAGE "Portuguese"
!insertmacro MUI_LANGUAGE "Catalan"
!insertmacro MUI_LANGUAGE "Swedish"
!insertmacro MUI_LANGUAGE "Galician"
!insertmacro MUI_LANGUAGE "Serbian"
!insertmacro MUI_LANGUAGE "Latvian"
!insertmacro MUI_LANGUAGE "Estonian"
!insertmacro MUI_LANGUAGE "Lithuanian"
!insertmacro MUI_LANGUAGE "Hebrew"
!insertmacro MUI_LANGUAGE "Turkish"
!insertmacro MUI_LANGUAGE "Ukrainian"
!insertmacro MUI_LANGUAGE "Indonesian"

!insertmacro MUI_RESERVEFILE_LANGDLL

Section "GanttProject"

  SectionIn RO ; read-only
  SetShellVarContext all

  ; Set output path to the installation directory.
  SetOutPath $INSTDIR


  ; Remove files left by the older launch4j-based installers if we install over them.
  ; The application files now live in $INSTDIR\app, and ganttproject.exe is replaced with
  ; the jpackage launcher GanttProject.exe
  Delete "$INSTDIR\ganttproject.l4j.ini"
  Delete "$INSTDIR\ganttproject.bat"
  Delete "$INSTDIR\eclipsito.jar"
  Delete "$INSTDIR\HouseBuildingSample.gan"
  Delete "$INSTDIR\logging.properties"
  Delete "$INSTDIR\logback.xml"
  RMDir /r "$INSTDIR\plugins"
  RMDir /r "$INSTDIR\lib"
  RMDir /r "$INSTDIR\runtime"
  RMDir /r "$INSTDIR\app"

  ; Put file there
  File ganttproject_16.ico
  File ganttproject.ico
  File LICENSE
  ; jpackage app image: GanttProject.exe, app and runtime
  File /r "app-image\*.*"

  ; Write the installation path into the registry
  WriteRegStr HKLM SOFTWARE\GanttProject "Install_Dir" "$INSTDIR"
  WriteRegStr HKLM SOFTWARE\GanttProject "Version" "${VERSION}"

  ; Write the uninstall keys for Windows
  WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\GanttProject" "DisplayName" "GanttProject"
  WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\GanttProject" "UninstallString" '"$INSTDIR\uninstall.exe"'
  WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\GanttProject" "Publisher" "BarD Software s.r.o."
  WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\GanttProject" "DisplayVersion" "${VERSION}"
  WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\GanttProject" "DisplayIcon" "$INSTDIR\ganttproject.ico"
  WriteRegDWORD HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\GanttProject" "EstimatedSize" 190000
  WriteRegDWORD HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\GanttProject" "NoModify" 1
  WriteRegDWORD HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\GanttProject" "NoRepair" 1
  WriteUninstaller "uninstall.exe"


  ; Associate .gan files with GP.
  ; The extension key refers to a ProgID key, and Explorer takes the icon and the commands from the ProgID key.
  ; DefaultIcon under the extension key itself is ignored when the extension refers to a ProgID.
  WriteRegStr HKCR "GanttProject.Project" "" "GanttProject File"
  WriteRegStr HKCR "GanttProject.Project\DefaultIcon" "" "$INSTDIR\ganttproject.ico,0"
  WriteRegStr HKCR "GanttProject.Project\shell" "" "open"
  WriteRegStr HKCR "GanttProject.Project\shell\open\command" "" '"$INSTDIR\GanttProject.exe" "%1"'
  !insertmacro AssociateExtension ".gan" "GanttProject.Project" "GanttProject File"
  System::Call 'Shell32::SHChangeNotify(i ${SHCNE_ASSOCCHANGED}, i ${SHCNF_IDLIST}, p 0, p 0)'
SectionEnd

; Optional section (can be disabled by the user)
Section "Start Menu Shortcuts"

  SetShellVarContext all
  CreateDirectory "$SMPROGRAMS\${APPFOLDERNAME}"
  CreateShortCut "$SMPROGRAMS\${APPFOLDERNAME}\Uninstall.lnk" "$INSTDIR\uninstall.exe" "" "$INSTDIR\uninstall.exe" 0
  CreateShortCut "$SMPROGRAMS\${APPFOLDERNAME}\GanttProject ${VERSION}.lnk" "$INSTDIR\GanttProject.exe" "" "$INSTDIR\ganttproject.ico"
  CreateShortCut "$SMPROGRAMS\${APPFOLDERNAME}\HouseBuildingSample.lnk" "$INSTDIR\app\HouseBuildingSample.gan" "" "$INSTDIR\ganttproject.ico"
  CreateShortCut "$INSTDIR\Run GanttProject.lnk" "$INSTDIR\GanttProject.exe" "" "$INSTDIR\ganttproject.ico"
  CreateShortCut "$DESKTOP\GanttProject ${VERSION}.lnk" "$INSTDIR\GanttProject.exe" "" "$INSTDIR\ganttproject.ico"

SectionEnd

Section /o "Open Microsoft Project files with GanttProject"
  WriteRegStr HKCR "GanttProject.MSProject" "" "Microsoft Project File"
  WriteRegStr HKCR "GanttProject.MSProject\DefaultIcon" "" "$INSTDIR\ganttproject.ico,0"
  WriteRegStr HKCR "GanttProject.MSProject\shell" "" "open"
  WriteRegStr HKCR "GanttProject.MSProject\shell\open\command" "" '"$INSTDIR\GanttProject.exe" "%1"'

  !insertmacro AssociateExtension ".mpp" "GanttProject.MSProject" "Microsoft Project File"
  !insertmacro AssociateExtension ".mpx" "GanttProject.MSProject" "Microsoft Project File"
  System::Call 'Shell32::SHChangeNotify(i ${SHCNE_ASSOCCHANGED}, i ${SHCNF_IDLIST}, p 0, p 0)'
SectionEnd

;--------------------------------

; Uninstaller

Section "Uninstall"

  SetShellVarContext all
  ; Remove file associations. This needs the values recorded in HKLM\SOFTWARE\GanttProject, so it goes first.
  ; If GanttProject is not associated with .mpp and .mpx, neither now nor by an older version, UnassociateExtension
  ; changes nothing in these keys.
  !insertmacro UnassociateExtension ".mpp" "GanttProject.MSProject" "Microsoft Project File"
  !insertmacro UnassociateExtension ".mpx" "GanttProject.MSProject" "Microsoft Project File"
  !insertmacro UnassociateExtension ".gan" "GanttProject.Project" "GanttProject File"
  DeleteRegKey HKCR "GanttProject.MSProject"
  DeleteRegKey HKCR "GanttProject.Project"
  ; Older versions of this installer recorded the MS Project section choice here.
  DeleteRegKey HKCR "SOFTWARE\GanttProject"

  ; Remove the other registry keys
  DeleteRegKey HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\GanttProject"
  DeleteRegKey HKLM SOFTWARE\GanttProject
  System::Call 'Shell32::SHChangeNotify(i ${SHCNE_ASSOCCHANGED}, i ${SHCNF_IDLIST}, p 0, p 0)'

  ; Remove files and uninstaller
  RMDir /r "$INSTDIR"


  ; Remove shortcuts, if any
  Delete "$SMPROGRAMS\${APPFOLDERNAME}\*.*"
  Delete "$DESKTOP\GanttProject ${VERSION}.lnk"
  Delete "$INSTDIR\Run GanttProject.lnk"

  ; Remove directories used
  RMDir "$SMPROGRAMS\GanttProject"
  RMDir "$INSTDIR"

SectionEnd
