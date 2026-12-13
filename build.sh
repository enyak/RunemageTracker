#!/bin/sh
# Build RunemageTracker.jar. Put bat_interfaces.jar in this folder first:
# https://www.bat.org/batclient/lib/bat_interfaces.jar
[ -f bat_interfaces.jar ] || { echo "Missing bat_interfaces.jar"; exit 1; }
rm -rf build && mkdir build
javac --release 8 -cp bat_interfaces.jar -d build RunemageTracker.java || exit 1
jar cf RunemageTracker.jar -C build .
echo "Built RunemageTracker.jar - copy it to the batclient/plugins folder and restart the client."
