@echo off
rem Written by Exile4Android. Puts its settings in place, once in every Winlator container, then starts the game.
rem Each renderer has a settings file of its own. Nothing that the player has changed in one gets lost.
set "OWN=%USERPROFILE%\Documents\My Games\Path of Exile"
set "HERE="
set /p WANTED=<settings.id
if exist "%OWN%\exile4android.id" set /p HERE=<"%OWN%\exile4android.id"
rem The player wants the game's own settings.
if "%WANTED%"=="keep" goto play
if exist %WANTED%.again goto put
if "%HERE%"=="%WANTED%" goto play
:put
if not exist settings.ini goto play
if not exist "%OWN%\" md "%OWN%"
set "LAST=%HERE%"
if "%LAST%"=="" set "LAST=before"
if exist "%OWN%\production_Config.ini" copy /y "%OWN%\production_Config.ini" "%OWN%\production_Config.%LAST%.ini" >nul
set "FROM=settings.ini"
if not exist %WANTED%.again if exist "%OWN%\production_Config.%WANTED%.ini" set "FROM=%OWN%\production_Config.%WANTED%.ini"
set "HERE="
copy /y "%FROM%" "%OWN%\production_Config.ini" >nul && copy /y settings.id "%OWN%\exile4android.id" >nul && set "HERE=%WANTED%"
if "%HERE%"=="%WANTED%" if exist %WANTED%.again del %WANTED%.again
:play
rem The app reads this one to say that they are in place.
if "%HERE%"=="%WANTED%" copy /y settings.id settings.applied >nul
cd ..
rem The graphics layer writes its short log there. The app puts it into the diagnostics.
set DXVK_LOG_PATH=LocalExile
rem With "start" this window closes, and nothing but the game is left to have the focus.
start "" Game.patched.exe --patching-server 127.0.0.1:12995
rem It has no window. It tells the app how the game is doing, and ends with it. The game does not need it.
cd LocalExile
if exist watch.exe start "" watch.exe
