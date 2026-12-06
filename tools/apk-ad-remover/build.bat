@echo off
setlocal
cd /d "%~dp0"

if not exist "build\classes" mkdir "build\classes"
if not exist "build\app-input" mkdir "build\app-input"
if not exist "build\dist" mkdir "build\dist"
if exist "build\dist\ApkAdRemover" rmdir /s /q "build\dist\ApkAdRemover"

if exist "build\sources.txt" del "build\sources.txt"
dir /s /b "src\main\java\*.java" > "build\sources.txt"
javac --release 17 -encoding UTF-8 -d "build\classes" @"build\sources.txt"
if errorlevel 1 exit /b 1

for %%F in ("assets\ApkAdRemover.ico" "assets\ApkAdRemover.png") do (
    if not exist %%F (
        echo Missing icon: %%F
        exit /b 1
    )
)
copy /y "assets\ApkAdRemover.png" "build\classes\ApkAdRemover.png" >nul
if errorlevel 1 exit /b 1

if exist "build\classes\rules" rmdir /s /q "build\classes\rules"
xcopy /e /i /y "assets\rules" "build\classes\rules" >nul
if errorlevel 1 exit /b 1

jar cfe "build\app-input\ApkAdRemover.jar" com.peihua.apkads.DesktopApp -C "build\classes" .
if errorlevel 1 exit /b 1

for %%F in ("dependencies\apktool.jar" "dependencies\apksigner.jar" "dependencies\zipalign.exe") do (
    if not exist %%F (
        echo Missing dependency: %%F
        exit /b 1
    )
)
if exist "build\app-input\dependencies" rmdir /s /q "build\app-input\dependencies"
xcopy /e /i /y "dependencies" "build\app-input\dependencies" >nul
if errorlevel 1 exit /b 1

jpackage --type app-image --name ApkAdRemover --icon "assets\ApkAdRemover.ico" --input "build\app-input" --main-jar ApkAdRemover.jar --main-class com.peihua.apkads.DesktopApp --dest "build\dist"
if errorlevel 1 exit /b 1

if not exist "%JAVA_HOME%\bin\java.exe" (
    echo JAVA_HOME is invalid: %JAVA_HOME%
    exit /b 1
)
copy /y "%JAVA_HOME%\bin\java.exe" "build\dist\ApkAdRemover\runtime\bin\java.exe" >nul
if errorlevel 1 exit /b 1
if not exist "build\dist\ApkAdRemover\runtime\bin\java.exe" exit /b 1

echo.
echo Build complete:
echo   build\dist\ApkAdRemover\ApkAdRemover.exe
echo   build\app-input\ApkAdRemover.jar
endlocal
