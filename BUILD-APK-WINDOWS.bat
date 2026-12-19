@echo off
setlocal EnableExtensions
cd /d "%~dp0"

echo ========================================
echo  SVARA - Windows APK Builder
echo ========================================
echo.

REM Android Studio bundles a compatible JDK. Prefer that JDK when available.
if not defined JAVA_HOME if exist "%ProgramFiles%\Android\Android Studio\jbr\bin\java.exe" set "JAVA_HOME=%ProgramFiles%\Android\Android Studio\jbr"
if defined JAVA_HOME set "PATH=%JAVA_HOME%\bin;%PATH%"

where java >nul 2>nul
if errorlevel 1 (
  echo ERROR: Java was not found.
  echo Install Android Studio and use its bundled JDK 17+,
  echo or set JAVA_HOME to a JDK 17+ folder.
  echo.
  pause
  exit /b 1
)

REM Accept either SDK environment variable, then check Android Studio's default path.
if not defined ANDROID_HOME if defined ANDROID_SDK_ROOT set "ANDROID_HOME=%ANDROID_SDK_ROOT%"
if not defined ANDROID_HOME if exist "%LOCALAPPDATA%\Android\Sdk\platforms\android-36\android.jar" set "ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk"
if not defined ANDROID_SDK_ROOT if defined ANDROID_HOME set "ANDROID_SDK_ROOT=%ANDROID_HOME%"

if not defined ANDROID_HOME (
  echo ERROR: Android SDK was not found.
  echo Install Android Studio, open SDK Manager, and install:
  echo   - Android SDK Platform 36
  echo   - Android SDK Build-Tools 36.x
  echo   - Android SDK Platform-Tools
  echo Then run this script again.
  echo.
  pause
  exit /b 1
)

if not exist "%ANDROID_HOME%\platforms\android-36\android.jar" (
  echo ERROR: Android SDK Platform 36 is missing from:
  echo %ANDROID_HOME%
  echo Install it from Android Studio ^> Tools ^> SDK Manager.
  echo.
  pause
  exit /b 1
)

REM This project uses Gradle 8.13. Bootstrap it locally instead of relying on
REM a separately installed Gradle command or an incomplete wrapper setup.
set "SVARA_BUILD_HOME=%LOCALAPPDATA%\SvaraBuild"
set "GRADLE_HOME=%SVARA_BUILD_HOME%\gradle-8.13"
if not exist "%GRADLE_HOME%\bin\gradle.bat" (
  echo Downloading Gradle 8.13 from the official Gradle distribution service...
  if not exist "%SVARA_BUILD_HOME%" mkdir "%SVARA_BUILD_HOME%"
  powershell.exe -NoProfile -ExecutionPolicy Bypass -Command "$ErrorActionPreference='Stop'; $ProgressPreference='SilentlyContinue'; Invoke-WebRequest -Uri 'https://services.gradle.org/distributions/gradle-8.13-bin.zip' -OutFile '%TEMP%\svara-gradle-8.13-bin.zip'; Expand-Archive -LiteralPath '%TEMP%\svara-gradle-8.13-bin.zip' -DestinationPath '%SVARA_BUILD_HOME%' -Force; Remove-Item -LiteralPath '%TEMP%\svara-gradle-8.13-bin.zip' -Force"
  if errorlevel 1 (
    echo ERROR: Gradle could not be downloaded or extracted.
    echo Check your internet connection and run the script again.
    pause
    exit /b 1
  )
)

echo.
echo Building the SVARA debug APK. The first build downloads Android Gradle
echo Plugin and Media3 dependencies, so an internet connection is required.
echo.
call "%GRADLE_HOME%\bin\gradle.bat" --no-daemon assembleDebug
if errorlevel 1 (
  echo.
  echo BUILD FAILED. Copy the error text from this window to share for troubleshooting.
  pause
  exit /b 1
)

if not exist "%~dp0app\build\outputs\apk\debug\app-debug.apk" (
  echo ERROR: Gradle finished but the expected APK was not found.
  pause
  exit /b 1
)

copy /y "%~dp0app\build\outputs\apk\debug\app-debug.apk" "%~dp0SVARA.apk" >nul
if errorlevel 1 (
  echo ERROR: Could not copy the APK to the project folder.
  pause
  exit /b 1
)

echo.
echo SUCCESS! Your installable APK is:
echo %~dp0SVARA.apk
echo.
echo Copy SVARA.apk to your Android phone and tap it to install.
echo You may need to allow your file manager to install unknown apps.
echo This debug-signed APK is for personal installation, not Play Store release.
pause
