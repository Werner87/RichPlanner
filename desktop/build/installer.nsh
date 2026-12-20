; Extra NSIS logic for the RichPlanner installer (picked up automatically from build/installer.nsh).
;
; The directory page lets the user choose any folder. The uninstaller removes the whole install folder, so the app
; must always live in a folder of its own. After the directory page the chosen path gets a "RichPlanner" subfolder,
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
