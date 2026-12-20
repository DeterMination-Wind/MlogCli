@echo off
java -Dfile.encoding=UTF-8 -jar "%~dp0..\lib\MlogCli.jar" %*
exit /b %errorlevel%
