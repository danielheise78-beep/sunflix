@echo off
rem Baut Sunflix mit fortlaufender Nummer und schreibt das Ergebnis nach build-log.txt
cd /d "%~dp0"
if not defined JAVA_HOME if exist "C:\Program Files\Android\Android Studio\jbr\bin\java.exe" set "JAVA_HOME=C:\Program Files\Android\Android Studio\jbr"
for /f "tokens=2 delims==" %%a in ('findstr /b nextBuild version.properties') do set N=%%a
set "NAME=Sunflix 1.%N%"
echo Baue %NAME% ... bitte warten
call gradlew.bat assembleDebug --console=plain > build-log.txt 2>&1
if errorlevel 1 goto failed
if not exist APKs mkdir APKs
copy /y "app\build\outputs\apk\debug\app-debug.apk" "APKs\%NAME%.apk" >nul
set /a NEXT=%N%+1
> version.properties echo nextBuild=%NEXT%
echo BUILD OK: %NAME%>> build-log.txt
echo Fertig: APKs\%NAME%.apk
pause
exit /b 0
:failed
echo BUILD FEHLGESCHLAGEN (%NAME%)>> build-log.txt
echo Fehler - Claude kann build-log.txt jetzt lesen.
pause
exit /b 1
