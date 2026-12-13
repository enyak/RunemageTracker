@echo off
rem Build RunemageTracker.jar. Put bat_interfaces.jar in this folder first:
rem https://www.bat.org/batclient/lib/bat_interfaces.jar
if not exist bat_interfaces.jar (echo Missing bat_interfaces.jar & exit /b 1)
if exist build rmdir /s /q build
mkdir build
javac --release 8 -cp bat_interfaces.jar -d build RunemageTracker.java || exit /b 1
jar cf RunemageTracker.jar -C build .
echo Built RunemageTracker.jar - copy it to the batclient\plugins folder and restart the client.
