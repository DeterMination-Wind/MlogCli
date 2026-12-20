@echo off
chcp 65001 >nul 2>&1
java -Dfile.encoding=UTF-8 -Dsun.stdout.encoding=UTF-8 -Dsun.stderr.encoding=UTF-8 -jar "%~dp0..\lib\MlogCli.jar" %*
exit /b %errorlevel%
