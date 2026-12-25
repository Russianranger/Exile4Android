@echo off
rem Written by Exile4Android. Puts its settings in place once, then starts the game.
set "OWN=%USERPROFILE%\Documents\My Games\Path of Exile"
if not exist "%OWN%\" md "%OWN%"
if exist "%OWN%\production_Config.ini" copy /y "%OWN%\production_Config.ini" "%OWN%\production_Config.before.ini" >nul
copy /y settings.ini "%OWN%\production_Config.ini" >nul && copy /y settings.id settings.applied >nul
cd ..
rem With "start" this window closes, and nothing but the game is left to have the focus.
start "" Game.patched.exe --patching-server 127.0.0.1:12995
