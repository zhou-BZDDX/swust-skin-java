@echo off
setlocal
cd /d "%~dp0"
if not exist "..\..\target\swust-skin.jar" (
  echo 未找到 target\swust-skin.jar，请先构建宿主：mvn -DskipTests package
  exit /b 1
)
set "OUT=..\..\plugins\material"
if not exist "%OUT%" mkdir "%OUT%"
if exist "%OUT%\cn" rmdir /s /q "%OUT%\cn"
if exist "%OUT%\assets" rmdir /s /q "%OUT%\assets"
dir /s /b src\*.java > "%TEMP%\material-sources.txt"
javac --release 21 -encoding UTF-8 -cp "..\..\target\swust-skin.jar" -d "%OUT%" @"%TEMP%\material-sources.txt"
if errorlevel 1 exit /b 1
copy /y plugin.json "%OUT%\plugin.json" >nul
copy /y client.mjs "%OUT%\client.mjs" >nul
xcopy /e /i /y assets "%OUT%\assets" >nul
if exist "material.jar" del /q "material.jar"
jar --create --file "material.jar" -C "%OUT%" plugin.json -C "%OUT%" client.mjs -C "%OUT%" assets -C "%OUT%" cn
echo 已构建插件：plugins\material 与 plugin-src\material\material.jar
