@echo off
@REM
@REM Licensed to the Apache Software Foundation (ASF) under one or more
@REM contributor license agreements.  See the NOTICE file distributed with
@REM this work for additional information regarding copyright ownership.
@REM The ASF licenses this file to You under the Apache License, Version 2.0
@REM (the "License"); you may not use this file except in compliance with
@REM the License.  You may obtain a copy of the License at
@REM
@REM      http://www.apache.org/licenses/LICENSE-2.0
@REM
@REM Unless required by applicable law or agreed to in writing, software
@REM distributed under the License is distributed on an "AS IS" BASIS,
@REM WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
@REM See the License for the specific language governing permissions and
@REM limitations under the License.
@REM

@REM ----------------------------------------------------------------------------
@REM Camel CLI Launcher Start Up Batch script
@REM ----------------------------------------------------------------------------

@REM Set local scope for the variables with windows NT shell
if "%OS%"=="Windows_NT" setlocal

@REM Tools of Windows by their full path: cmd looks for a bare name in the current directory before PATH, so a
@REM findstr.bat in the directory where camel runs would run instead.
set "_FINDSTR=%SystemRoot%\System32\findstr.exe"

@REM Internal: a run of this script starts it with this argument to create an AOT cache in the background (see the
@REM class data sharing below).
if "%~1"=="--camel-aot-create" goto aotCreate

@REM Find the project base dir
set DIRNAME=%~dp0
if "%DIRNAME%" == "" set DIRNAME=.
set BASEDIR=%DIRNAME%

@REM --- Shared Java 21+ discovery contract ---
@REM Candidates in order: JAVACMD, %JAVA_HOME%\bin\java.exe, java.exe on PATH, CAMEL_FALLBACK_JAVA.
set CAMEL_MIN_JAVA=21

set "CAMEL_JAVACMD="
call :tryJava "%JAVACMD%"
if defined CAMEL_JAVACMD goto haveJava
if defined JAVA_HOME call :tryJava "%JAVA_HOME%\bin\java.exe"
if defined CAMEL_JAVACMD goto haveJava
for %%p in (java.exe) do call :tryJava "%%~$PATH:p"
if defined CAMEL_JAVACMD goto haveJava
call :tryJava "%CAMEL_FALLBACK_JAVA%"
if defined CAMEL_JAVACMD goto haveJava
goto noJava

:haveJava
set "JAVACMD=%CAMEL_JAVACMD%"

@REM Set JVM options if specified
if "%JAVA_OPTS%" == "" set JAVA_OPTS=-Xmx512m

@REM Find the launcher JAR in lib\ beside bin\, excluding sources and javadoc. Its manifest has the class path (the
@REM other JARs in lib\).
set "LAUNCHER_JAR="
for %%i in ("%BASEDIR%\..\lib\camel-launcher-*.jar") do (
  echo %%~nxi| %_FINDSTR% /i /e /l /c:"-sources.jar" /c:"-javadoc.jar" > nul
  if errorlevel 1 if not defined LAUNCHER_JAR set "LAUNCHER_JAR=%%~fi"
)

@REM Class data sharing: the JVM keeps the classes that a command loads in an archive (one per command, Camel
@REM version and install directory, in %LOCALAPPDATA%\camel-cli\cds), which it creates when the command runs the first time, or again when
@REM the JDK changed, so the command starts faster from then on. CAMEL_CDS=false turns it off, and so do CDS or AOT
@REM options of JAVA_OPTS. A JVM without CDS (OpenJ9) ignores the options.
@REM
@REM On Java 25 or newer, the short commands use an AOT cache instead (JEP 483), which starts them faster still. The
@REM first run of a command records what it loads (the JVM prints nothing of its own in that run, so the output of the
@REM command stays clean), the second run creates the cache in the background, and the runs after use it. When the
@REM JVM cannot use the cache (the JDK, the JARs or JAVA_OPTS changed), it writes why in <command>.aotlog, and the
@REM next run records again. When a recording or the creation fails, the command uses the CDS archive.
set "CDS_FILE="
set "AOT_CACHE="
set "AOT_LOG="
set "AOT_RECORD="
set "AOT_CREATE="
set "AOT_ID="
if /i "%CAMEL_CDS%"=="false" goto cdsDone
if not defined LAUNCHER_JAR goto cdsDone
if not defined LOCALAPPDATA goto cdsDone
setlocal EnableDelayedExpansion
set "_CDS_FILE="
set "_AOT_CACHE="
set "_AOT_LOG="
set "_AOT_RECORD="
set "_AOT_CREATE="
set "_AOT_ID="
if not "!JAVA_OPTS:Xshare=!"=="!JAVA_OPTS!" goto cdsEnd
if not "!JAVA_OPTS:SharedArchiveFile=!"=="!JAVA_OPTS!" goto cdsEnd
if not "!JAVA_OPTS:AOTCache=!"=="!JAVA_OPTS!" goto cdsEnd
if not "!JAVA_OPTS:AOTMode=!"=="!JAVA_OPTS!" goto cdsEnd
if not "!JAVA_OPTS:AOTConfiguration=!"=="!JAVA_OPTS!" goto cdsEnd
@REM the archive of the command, when the first argument is the name of one (letters, digits and -)
set "_CDS_CMD=camel"
set "_CDS_ARG=%~1"
if not defined _CDS_ARG goto cdsCommandDone
if "!_CDS_ARG:~0,1!"=="-" goto cdsCommandDone
@REM the dot is not removed, so the variable stays defined
set "_CDS_REST=.!_CDS_ARG!"
for %%c in (a b c d e f g h i j k l m n o p q r s t u v w x y z 0 1 2 3 4 5 6 7 8 9 -) do set "_CDS_REST=!_CDS_REST:%%c=!"
if "!_CDS_REST!"=="." set "_CDS_CMD=!_CDS_ARG!"
:cdsCommandDone
for %%j in ("!LAUNCHER_JAR!") do set "_CDS_VERSION=%%~nj"
set "_CDS_VERSION=!_CDS_VERSION:camel-launcher-=!"
@REM Include a hash of the install directory so two installs of the same version get separate archives.
@REM Different install methods (SDKMAN, zip) place the launcher in different directories;
@REM a shared archive from another install points at the wrong JAR or returns wrong install metadata.
@REM Pass BASEDIR via environment to avoid trailing-backslash breaking PowerShell string quoting.
set "_CDS_INSTALL_HASH="
set "_CDS_PS_INPUT=!BASEDIR!"
set "_CDS_PS_EXE=%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe"
if exist "!_CDS_PS_EXE!" (
  for /f "delims=" %%h in ('!_CDS_PS_EXE! -NoProfile -NonInteractive -Command "$b=[System.Text.Encoding]::UTF8.GetBytes($env:_CDS_PS_INPUT);$h=[System.Security.Cryptography.SHA256]::Create().ComputeHash($b);($h[0..3]|ForEach-Object{$_.ToString(\"x2\")}) -join \"\"" 2^>nul') do set "_CDS_INSTALL_HASH=%%h"
)
if not defined _CDS_INSTALL_HASH set "_CDS_INSTALL_HASH=default"
@REM the short commands use an AOT cache on Java 25 or newer
set "_CDS_SHORT="
for %%c in (ps get doc log cmd version validate stop catalog) do if "!_CDS_ARG!"=="%%c" set "_CDS_SHORT=1"
if not defined _CDS_SHORT goto cdsArchive
if not defined CAMEL_JAVA_MAJOR goto cdsArchive
if !CAMEL_JAVA_MAJOR! LSS 25 goto cdsArchive
set "_AOT_DIR=!LOCALAPPDATA!\camel-cli\aot\!_CDS_VERSION!\!_CDS_INSTALL_HASH!\java-!CAMEL_JAVA_MAJOR!"
@REM the log file has quotes of its own on the command line of java, so cmd would not see & in its path as quoted
if not "!_AOT_DIR:&=!"=="!_AOT_DIR!" goto cdsArchive
if not exist "!_AOT_DIR!\" mkdir "!_AOT_DIR!" 2> nul
if not exist "!_AOT_DIR!\" goto cdsArchive
set "_AOT=!_AOT_DIR!\!_CDS_CMD!"
@REM a recording or a creation failed before
if exist "!_AOT!.noaot" goto cdsArchive
@REM the JVM could not use the cache in the last run
for %%f in ("!_AOT!.aotlog") do if exist "%%~f" if not "%%~zf"=="0" del /q "!_AOT!.aot" "!_AOT!.aotlog" 2> nul
for %%f in ("!_AOT!.aot") do if exist "%%~f" if not "%%~zf"=="0" goto aotUse
@REM Another run creates the cache now: run without it. Windows does not delete a configuration that the creation
@REM has open, so one that is deleted here is what is left of a creation that was stopped.
for %%f in ("!_AOT!.*.aotconf") do (
  del /q "%%~f" 2> nul
  if exist "%%~f" goto cdsEnd
)
for %%f in ("!_AOT!.aotconf") do if exist "%%~f" if not "%%~zf"=="0" goto aotTake
if exist "!_AOT!.recording" goto aotRecordFailed
type nul > "!_AOT!.recording"
set "_AOT_RECORD=!_AOT!.aotconf"
goto cdsEnd
:aotUse
set "_AOT_CACHE=!_AOT!.aot"
set "_AOT_LOG=!_AOT!.aotlog"
@REM what is left of a recording that ran at the same time as the creation
del /q "!_AOT!.aotconf" "!_AOT!.recording" 2> nul
goto cdsEnd
:aotTake
@REM Take the configuration (another run may want it too), and create the cache from it in the background. This run
@REM uses no cache.
del /q "!_AOT!.recording" 2> nul
set "_AOT_ID=!RANDOM!!RANDOM!"
move /y "!_AOT!.aotconf" "!_AOT!.!_AOT_ID!.aotconf" > nul 2> nul
if exist "!_AOT!.!_AOT_ID!.aotconf" set "_AOT_CREATE=!_AOT!"
goto cdsEnd
:aotRecordFailed
@REM the run that recorded ended without a configuration (it was killed, or the JVM cannot record)
del /q "!_AOT!.recording" 2> nul
type nul > "!_AOT!.noaot"
:cdsArchive
set "_CDS_DIR=!LOCALAPPDATA!\camel-cli\cds\!_CDS_VERSION!\!_CDS_INSTALL_HASH!"
@REM the JVM does not start when the directory of the archive is missing
if not exist "!_CDS_DIR!\" mkdir "!_CDS_DIR!" 2> nul
if not exist "!_CDS_DIR!\" goto cdsEnd
set "_CDS_FILE=!_CDS_DIR!\!_CDS_CMD!.jsa"
@REM the JVM does not replace an empty archive (one it stopped writing)
for %%f in ("!_CDS_FILE!") do if exist "%%~f" if "%%~zf"=="0" del "%%~f" 2> nul
:cdsEnd
endlocal & set "CDS_FILE=%_CDS_FILE%" & set "AOT_CACHE=%_AOT_CACHE%" & set "AOT_LOG=%_AOT_LOG%" & set "AOT_RECORD=%_AOT_RECORD%" & set "AOT_CREATE=%_AOT_CREATE%" & set "AOT_ID=%_AOT_ID%"
:cdsDone
set "CDS_OPTS="
if defined CDS_FILE set CDS_OPTS=-XX:+AutoCreateSharedArchive "-XX:SharedArchiveFile=%CDS_FILE%" "-Xlog:cds*=off"
@REM with the cache: quietly without it when the JVM cannot use it, and why in the log, which the next run reads
if defined AOT_CACHE set CDS_OPTS="-XX:AOTCache=%AOT_CACHE%" "-Xlog:aot*=off" "-Xlog:aot=error:file=\"%AOT_LOG%\"::filecount=0"
@REM recording: the JVM would print that it recorded on the output of the command
if defined AOT_RECORD set CDS_OPTS=-XX:AOTMode=record "-XX:AOTConfiguration=%AOT_RECORD%" "-Xlog:aot*=off" -XX:+UnlockDiagnosticVMOptions -XX:-DisplayVMOutput

@REM The short commands, which read or send a little and end, run with the C1 compiler only: they end before the C2
@REM compiler pays off, and start faster with half the CPU. The other commands (run, dev, the TUI, the shell, the MCP
@REM server, export...) keep C2, and an integration a command starts does not inherit the option. JIT options of
@REM JAVA_OPTS (such as -XX:TieredStopAtLevel=4) turn it off. A JVM without the option (OpenJ9) ignores it.
set "JIT_OPTS="
setlocal EnableDelayedExpansion
set "_JIT_OPTS="
set "_JIT_ARG=%~1"
if not defined _JIT_ARG goto jitEnd
if not "!JAVA_OPTS:TieredStopAtLevel=!"=="!JAVA_OPTS!" goto jitEnd
if not "!JAVA_OPTS:TieredCompilation=!"=="!JAVA_OPTS!" goto jitEnd
if not "!JAVA_OPTS:-Xint=!"=="!JAVA_OPTS!" goto jitEnd
if not "!JAVA_OPTS:-Xcomp=!"=="!JAVA_OPTS!" goto jitEnd
for %%c in (ps get doc log cmd version validate stop catalog) do if "!_JIT_ARG!"=="%%c" set "_JIT_OPTS=-XX:TieredStopAtLevel=1"
:jitEnd
endlocal & set "JIT_OPTS=%_JIT_OPTS%"

@REM Create the AOT cache in the background, by this script with its internal argument, which reads JAVACMD,
@REM JAVA_OPTS, LAUNCHER_JAR, AOT_CREATE and AOT_ID. It holds none of the streams of the command.
if defined AOT_CREATE start "" /b "%SystemRoot%\System32\cmd.exe" /d /c ""%~f0" --camel-aot-create" < nul > nul 2> nul

@REM Execute Camel CLI, preserving arguments and the child exit code
for %%e in ("%JAVACMD%") do set "_JAVACMD_EXT=%%~xe"
if /i "%_JAVACMD_EXT%"==".bat" goto executeJavaBatch
if /i "%_JAVACMD_EXT%"==".cmd" goto executeJavaBatch
goto executeJavaNative

:executeJavaBatch
call "%JAVACMD%" %JAVA_OPTS% %JIT_OPTS% %CDS_OPTS% -jar "%LAUNCHER_JAR%" %*
set ERROR_CODE=%ERRORLEVEL%
goto javaExecuted

:executeJavaNative
"%JAVACMD%" %JAVA_OPTS% %JIT_OPTS% %CDS_OPTS% -jar "%LAUNCHER_JAR%" %*
set ERROR_CODE=%ERRORLEVEL%

:javaExecuted
@REM End local scope for the variables with windows NT shell
if "%OS%"=="Windows_NT" endlocal & set ERROR_CODE=%ERROR_CODE%
exit /B %ERROR_CODE%

:noJava
echo. 1>&2
echo Error: no suitable Java runtime found. Camel CLI requires Java %CAMEL_MIN_JAVA% or newer. 1>&2
echo Checked: JAVACMD, %%JAVA_HOME%%\bin\java.exe, java.exe on PATH, CAMEL_FALLBACK_JAVA. 1>&2
echo Install a Java %CAMEL_MIN_JAVA%+ runtime and set JAVA_HOME or JAVACMD, or add java.exe to PATH. 1>&2
if "%OS%"=="Windows_NT" endlocal
exit /B 1

:tryJava
@REM %1 = candidate path (quoted). On success sets CAMEL_JAVACMD.
set "_CAND=%~1"
if "%_CAND%"=="" exit /b 1
if not exist "%_CAND%" exit /b 1
@REM The release file of the JDK (bin\..\release) has the version, which saves starting a JVM for -version.
set "_RAW="
for %%d in ("%_CAND%") do set "_RELEASE=%%~dpd..\release"
if exist "%_RELEASE%" for /f "tokens=2 delims==" %%v in ('%_FINDSTR% /b /l /c:"JAVA_VERSION=" "%_RELEASE%"') do if not defined _RAW set "_RAW=%%v"
set "_RELEASE="
if defined _RAW goto tryJavaParseVersion
for %%e in ("%_CAND%") do set "_CAND_EXT=%%~xe"
set "_PROBE_DIR="
if defined TEMP set "_PROBE_DIR=%TEMP%"
if not defined _PROBE_DIR if defined TMP set "_PROBE_DIR=%TMP%"
if not defined _PROBE_DIR set "_PROBE_DIR=%BASEDIR%"

:tryJavaProbePath
set "_PROBE=%_PROBE_DIR%\camel-java-probe-%RANDOM%-%RANDOM%.tmp"
if exist "%_PROBE%" goto tryJavaProbePath
if /i "%_CAND_EXT%"==".bat" goto tryJavaProbeBatch
if /i "%_CAND_EXT%"==".cmd" goto tryJavaProbeBatch
goto tryJavaProbeNative

:tryJavaProbeBatch
call "%_CAND%" -version <NUL >"%_PROBE%" 2>&1
set "_PROBE_RC=%ERRORLEVEL%"
goto tryJavaProbeComplete

:tryJavaProbeNative
"%_CAND%" -version <NUL >"%_PROBE%" 2>&1
set "_PROBE_RC=%ERRORLEVEL%"

:tryJavaProbeComplete
if "%_PROBE_RC%"=="0" goto tryJavaParseProbe
del /q "%_PROBE%" >NUL 2>&1
set "_PROBE="
exit /b 1

:tryJavaParseProbe
set "_RAW="
for /f "tokens=3" %%v in ('%_FINDSTR% /b /l /i /c:"java version " /c:"openjdk version " "%_PROBE%"') do if not defined _RAW set "_RAW=%%v"
del /q "%_PROBE%" >NUL 2>&1
set "_PROBE="
if not defined _RAW exit /b 1

:tryJavaParseVersion
set "_RAW=%_RAW:"=%"
set "_MAJOR="
@REM The major is before the first dot, dash or plus: 21.0.5, 26-ea and 21+35 are 21, 26 and 21 (as camel.sh reads them).
for /f "tokens=1,2 delims=.-+" %%a in ("%_RAW%") do (
  if "%%a"=="1" (set "_MAJOR=%%b") else (set "_MAJOR=%%a")
)
if not defined _MAJOR exit /b 1
@REM Reject a major that is still not a number, so the numeric compare below is safe.
for /f "delims=0123456789" %%z in ("%_MAJOR%") do exit /b 1
if %_MAJOR% LSS %CAMEL_MIN_JAVA% exit /b 1
set "CAMEL_JAVACMD=%_CAND%"
set "CAMEL_JAVA_MAJOR=%_MAJOR%"
exit /b 0

:aotCreate
@REM Create the AOT cache of a command from the configuration that the run which started this one took, with the
@REM options of that run (the JVM uses a cache only with the same heap and object layout options), to a file of its
@REM own, which is renamed when complete, so a run at the same time never reads half a cache.
for %%e in ("%JAVACMD%") do set "_AOT_JAVA_EXT=%%~xe"
set "_AOT_CALL="
if /i "%_AOT_JAVA_EXT%"==".bat" set "_AOT_CALL=call"
if /i "%_AOT_JAVA_EXT%"==".cmd" set "_AOT_CALL=call"
%_AOT_CALL% "%JAVACMD%" %JAVA_OPTS% -XX:AOTMode=create "-XX:AOTConfiguration=%AOT_CREATE%.%AOT_ID%.aotconf" "-XX:AOTCache=%AOT_CREATE%.%AOT_ID%.aot" -cp "%LAUNCHER_JAR%"
if errorlevel 1 goto aotCreateFailed
for %%f in ("%AOT_CREATE%.%AOT_ID%.aot") do if not exist "%%~f" goto aotCreateFailed
for %%f in ("%AOT_CREATE%.%AOT_ID%.aot") do if "%%~zf"=="0" goto aotCreateFailed
move /y "%AOT_CREATE%.%AOT_ID%.aot" "%AOT_CREATE%.aot" > nul 2> nul
if errorlevel 1 goto aotCreateFailed
goto aotCreateEnd
:aotCreateFailed
type nul > "%AOT_CREATE%.noaot"
:aotCreateEnd
del /q "%AOT_CREATE%.%AOT_ID%.aotconf" "%AOT_CREATE%.%AOT_ID%.aot" 2> nul
if "%OS%"=="Windows_NT" endlocal
exit /b 0
