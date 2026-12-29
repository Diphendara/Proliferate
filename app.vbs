' Proliferate desktop app with no console window: runs app.bat --hidden <log> in a hidden console.
' app.bat calls it with a log file name; double-clicked, it logs to %TEMP%\proliferate-app.log and shows nothing.
Set fso = CreateObject("Scripting.FileSystemObject")
bat = fso.BuildPath(fso.GetParentFolderName(WScript.ScriptFullName), "app.bat")
logArg = ""
If WScript.Arguments.Count > 0 Then logArg = " """ & WScript.Arguments(0) & """"
CreateObject("WScript.Shell").Run """" & bat & """ --hidden" & logArg, 0, False
