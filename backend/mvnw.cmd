@echo off
setlocal
set "BASE_DIR=%~dp0"
where mvn >nul 2>nul
if %ERRORLEVEL% EQU 0 (
  mvn -f "%BASE_DIR%pom.xml" %*
  exit /b %ERRORLEVEL%
)
if exist "%BASE_DIR%.mvn\wrapper\maven-wrapper.jar" (
  where java >nul 2>nul
  if %ERRORLEVEL% EQU 0 (
    java "-Dmaven.multiModuleProjectDirectory=%BASE_DIR%" -cp "%BASE_DIR%.mvn\wrapper\maven-wrapper.jar" org.apache.maven.wrapper.MavenWrapperMain %*
    exit /b %ERRORLEVEL%
  )
)
echo ERROR: Maven ('mvn') and maven-wrapper.jar are not available. 1>&2
echo Install JDK 21 and Maven 3.9+ (see SETUP.md) or build via Docker Compose. 1>&2
exit /b 1
