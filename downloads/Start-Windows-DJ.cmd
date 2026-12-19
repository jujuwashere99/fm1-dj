@echo off
where java >nul 2>nul
if errorlevel 1 (
    echo Java 17 or newer is required. Install Java and try again.
    pause
    exit /b 1
)
java -jar "%~dp0Windows\klepto-dj-preparation.jar"
if errorlevel 1 (
    echo The Windows companion could not start. Check that Java 17 or newer is installed.
    pause
    exit /b 1
)
