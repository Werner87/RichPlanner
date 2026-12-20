; Extra NSIS logic for the RichPlanner installer (picked up automatically from build/installer.nsh).
;
; Three safety rules, because the uninstaller used to run "RMDir /r $INSTDIR" and so deleted everything in the install
; folder, including files that were never part of the app:
;
;  1. A new installation always goes into a folder of its own (see RichPlannerOwnFolder below).
;  2. The uninstaller deletes only the files this app ships (the list below) and removes the folder only when it is
;     empty afterwards. It never deletes a folder recursively except the two that only this app creates.
;  3. Before an update, the installer refuses to run the OLD uninstaller (which still deletes recursively) when the
;     old install folder holds anything this app did not put there, or when it is the root of a drive.
;
; The list of shipped top-level entries must match the Electron package. scripts/check-uninstall-list.ps1 compares it
; with the packaged app and fails the release when they differ.

!macro richPlannerKnownEntries MACRO
  !insertmacro ${MACRO} "locales"
  !insertmacro ${MACRO} "resources"
  !insertmacro ${MACRO} "chrome_100_percent.pak"
  !insertmacro ${MACRO} "chrome_200_percent.pak"
  !insertmacro ${MACRO} "d3dcompiler_47.dll"
  !insertmacro ${MACRO} "ffmpeg.dll"
  !insertmacro ${MACRO} "icudtl.dat"
  !insertmacro ${MACRO} "libEGL.dll"
  !insertmacro ${MACRO} "libGLESv2.dll"
  !insertmacro ${MACRO} "LICENSE.electron.txt"
  !insertmacro ${MACRO} "LICENSES.chromium.html"
  !insertmacro ${MACRO} "resources.pak"
  !insertmacro ${MACRO} "${APP_EXECUTABLE_FILENAME}"
  !insertmacro ${MACRO} "snapshot_blob.bin"
  !insertmacro ${MACRO} "v8_context_snapshot.bin"
  !insertmacro ${MACRO} "vk_swiftshader.dll"
  !insertmacro ${MACRO} "vk_swiftshader_icd.json"
  !insertmacro ${MACRO} "vulkan-1.dll"
  !insertmacro ${MACRO} "${UNINSTALL_FILENAME}"
!macroend

; ---- 2. Uninstaller: delete only what the app ships --------------------------------------------------------------

!macro richPlannerDeleteKnownFile NAME
  Delete "$INSTDIR\${NAME}"
!macroend

!macro customRemoveFiles
  ${ifNot} ${FileExists} "$INSTDIR\${APP_EXECUTABLE_FILENAME}"
    DetailPrint "No RichPlanner program file in $INSTDIR, so no files were removed."
  ${else}
    ; Top-level files. "locales" and "resources" are folders, so Delete skips them here.
    !insertmacro richPlannerKnownEntries richPlannerDeleteKnownFile

    Delete "$INSTDIR\locales\*.pak"
    RMDir "$INSTDIR\locales"

    Delete "$INSTDIR\resources\app.asar"
    Delete "$INSTDIR\resources\app-update.yml"
    Delete "$INSTDIR\resources\elevate.exe"
    Delete "$INSTDIR\resources\backend\richplanner-backend.jar"
    RMDir "$INSTDIR\resources\backend"
    ; The bundled Java runtime is a whole tree that only this app creates.
    RMDir /r "$INSTDIR\resources\jre"
    RMDir "$INSTDIR\resources"

    ; The uninstaller runs with the install folder as its working directory, and a working directory cannot be removed.
    SetOutPath $TEMP
    ; Without /r: the folder is removed only when nothing else is left in it.
    RMDir "$INSTDIR"
  ${endIf}
!macroend

; ---- 3. Installer: do not hand a risky folder to the old uninstaller -----------------------------------------------

!macro richPlannerIsKnownEntry NAME
  StrCmp $R2 "${NAME}" rp_next
!macroend

!macro customInit
  Push $R0
  Push $R1
  Push $R2

  ReadRegStr $R0 HKCU "${INSTALL_REGISTRY_KEY}" InstallLocation
  StrCmp $R0 "" rp_done
  ; Without the old uninstaller there is nothing that could delete the folder.
  IfFileExists "$R0\${UNINSTALL_FILENAME}" 0 rp_done

  StrCpy $R1 $R0 "" -2
  StrCmp $R1 ":\" rp_unsafe

  FindFirst $R1 $R2 "$R0\*.*"
  rp_scan:
    StrCmp $R2 "" rp_scanned
    StrCmp $R2 "." rp_next
    StrCmp $R2 ".." rp_next
    !insertmacro richPlannerKnownEntries richPlannerIsKnownEntry
    ; Not an entry of this app.
    FindClose $R1
    Goto rp_unsafe
  rp_next:
    FindNext $R1 $R2
    Goto rp_scan
  rp_scanned:
    FindClose $R1
    Goto rp_done

  rp_unsafe:
    MessageBox MB_OK|MB_ICONSTOP "RichPlanner is installed in a folder that also holds other files, or in the root of a drive:$\r$\n$\r$\n$R0$\r$\n$\r$\nThe uninstaller of the installed version would delete everything in that folder, so nothing has been changed.$\r$\n$\r$\nMove your own files out of that folder (for a drive root, delete the RichPlanner program files by hand), then run this installer again." /SD IDOK
    SetErrorLevel 2
    Abort

  rp_done:
  Pop $R2
  Pop $R1
  Pop $R0
!macroend

; ---- 1. New installations go into a folder of their own ------------------------------------------------------------
;
; The directory page lets the user choose any folder. After it, the chosen path gets a "RichPlanner" subfolder,
; unless the chosen folder is already called that AND is safe to use: it does not exist yet, is empty, or holds a
; previous installation of this app.

!macro richPlannerOwnFolderFunction
  Function RichPlannerOwnFolder
    Push $R0
    Push $R1
    Push $R2
    Push $R3
    Push $R4

    StrCpy $R0 $INSTDIR
    trim:
      StrCpy $R1 $R0 1 -1
      StrCmp $R1 "\" 0 trimmed
      StrCpy $R0 $R0 -1
      Goto trim
    trimmed:

    StrLen $R2 "\${APP_FILENAME}"
    IntOp $R4 0 - $R2
    StrCpy $R3 $R0 "" $R4
    StrCmp $R3 "\${APP_FILENAME}" hasName append

    hasName:
      IfFileExists "$R0\*.*" 0 keep
      IfFileExists "$R0\${APP_EXECUTABLE_FILENAME}" keep 0
      FindFirst $R1 $R2 "$R0\*.*"
      scan:
        StrCmp $R2 "" emptyDir
        StrCmp $R2 "." next
        StrCmp $R2 ".." next
        FindClose $R1
        Goto append
      next:
        FindNext $R1 $R2
        Goto scan
      emptyDir:
        FindClose $R1
        Goto keep

    append:
      StrCpy $INSTDIR "$R0\${APP_FILENAME}"
      Goto done

    keep:
      StrCpy $INSTDIR $R0

    done:
    Pop $R4
    Pop $R3
    Pop $R2
    Pop $R1
    Pop $R0
  FunctionEnd
!macroend

; Runs after the directory page, before files are copied. It is skipped for silent installs and for updates, where the
; existing install folder must stay exactly as it is.
!macro customPageAfterChangeDir
  !insertmacro richPlannerOwnFolderFunction

  Function RichPlannerOwnFolderPage
    ${if} ${isUpdated}
      Abort
    ${endIf}
    IfSilent skipFolderFix 0
    Call RichPlannerOwnFolder
    skipFolderFix:
    Abort
  FunctionEnd

  Page custom RichPlannerOwnFolderPage
!macroend
