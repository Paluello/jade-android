#!/usr/bin/env bash
# Installs the APK on a running emulator and takes one screenshot per screen of the demo library.
# Usage: scripts/screenshots.sh path/to/app.apk out_dir
set -u
APK="$1"; OUT="$2"
mkdir -p "$OUT"
adb install -r $APK
adb shell pm grant me.paluello.jade android.permission.POST_NOTIFICATIONS || true
shot() {
  local name="$1"; shift
  adb shell am force-stop me.paluello.jade
  adb shell am start -W -n me.paluello.jade/.MainActivity --ez demo true "$@" >/dev/null
  sleep 6
  adb exec-out screencap -p > "$OUT/$name.png"
}
shot home
for step in welcome choice server pair account away; do
  shot "onboarding-$step" --es demoOnboarding "$step"
done
shot libreria --es demoTab library
shot ricerca --es demoTab search
shot account --es demoTab account
shot album --ez demoAlbum true
shot artista --ez demoArtist true
shot player --ez demoPlayer true
shot coda --ez demoPlayer true --es demoPlayerMode queue
shot testi --ez demoPlayer true --es demoPlayerMode lyrics
shot cerca-online --es demoRoute online
shot richieste --es demoRoute requests
shot richiesta --es demoRoute request
shot controllo --es demoRoute checkup
shot mix --es demoRoute mix
shot jam-ospita --es demoJam host
shot jam-ospita-player --es demoJam host --ez demoPlayer true
shot jam-ospite --es demoJam guest
shot jam-ospite-player --es demoJam guest --ez demoPlayer true
shot jam-ospite-coda --es demoJam guest --ez demoPlayer true --es demoPlayerMode queue
adb logcat -d -t 400 '*:E' > "$OUT/errors.txt" || true
ls -la "$OUT"
