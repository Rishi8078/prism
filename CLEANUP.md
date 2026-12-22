# Agent instructions: clean the projector

Your task: remove the telemetry, ads, vendor store, updaters, casting stack and bloat from an
XGODY Gimbal 5 Pro (Allwinner H713, Android 11) over ADB, without root, and prove that it worked.
`clean.sh` in this folder does the changes and holds the package list. Use it; don't retype its commands.

## Rules

- Never disable these, the projector needs them: `com.htc.luminaos` (keystone, picture), `com.htc.closedialog`
  (heat warnings), `com.hysd.vafocus` (autofocus), `com.android.webview`, `com.android.systemui`,
  `com.android.settings`, Google Play services and Play Store.
- Never turn off ADB or close port 5555. It is the only way to repair a blank screen.
- Never read `/sys/class/prj/bl_duty` or `/sys/class/prj/ledtemp`: it reboots the projector.
- Never open `com.softwinner.miracastReceiver`: it drops Wi-Fi, and ADB with it.
- Don't root, flash, remount or write to partitions. Don't change picture, colour or keystone settings.
- Don't uninstall apps the user installed, and don't disable anything outside `clean.sh` without asking first.
- If something unexpected happens, stop and report it. Don't work around a refusal from the script.

## Steps

1. **Connect.** The address defaults to `192.168.0.43:5555`; if that fails, ask the user for it.
   `adb devices -l` must show `device`. If it shows `unauthorized`, ask the user to accept the prompt on the
   projected screen.
2. **Look first.** Run `./clean.sh check ADDRESS`. It only reads. Exit code 0 and "Clean: nothing left to do" means
   you are finished: go to step 6. If it says the device is not this projector, stop.
3. **Save the starting state** to a dated file outside git, so it can be compared later:
   `adb -s ADDRESS shell pm list packages -e > enabled-before-$(date +%F-%H%M).txt`
4. **Clean.** Tell the user what the check listed, then run `./clean.sh clean ADDRESS`. If it says the projector is
   off or in soft-off, ask the user to turn it on with the remote; don't wake it yourself.
   The script ends with its own check, which must pass. If an item remains, run it once more, then report it.
5. **Reboot test, only if the user agrees.** Wait at least 60 seconds after the last change (Android saves package
   changes late, and an early reboot has reverted them before). Then `adb -s ADDRESS reboot`, wait for
   `adb -s ADDRESS shell getprop sys.boot_completed` to print `1` (reconnect with `adb connect ADDRESS`), and run
   the check again. Ask the user to confirm that the picture, remote, Wi-Fi and sound work.
6. **Look for leftovers.** Run `adb -s ADDRESS shell pm list packages -e` and compare it with the list in
   `clean.sh`. For vendor packages you don't recognise (`com.htc.*`, `com.softwinner.*`, `com.mphotool.*`,
   `com.toofifi.*`), report what they are and why they look unneeded. Don't disable them yet: ask.
   If the user agrees, add the package and a short reason to `DISABLE` in `clean.sh`, then run it again.

## Undo

`./clean.sh undo ADDRESS` re-enables everything in the script, including the telemetry and the ad SDK. For one app:
`adb -s ADDRESS shell pm enable --user 0 PACKAGE`.

## Optional: Prism launcher and keyboard

Only if the user asks. Both need the Android SDK (platform 34, build-tools 36.0.0), a JDK, and the platform signing
key in `keys/` (`platform.pk8`, `platform.x509.pem`), which is not in this repo: ask the user for it.
Run `ADB_SERIAL=ADDRESS ./build.sh install` in `prism/`, then in `keyboard/`. Prism becomes the home screen and
Prism Keys the keyboard. Keep `com.htc.luminaos` enabled: Prism uses it.

## Report

Say what changed, what the final check printed, whether the reboot test was done, and anything left for the user to
decide. If a step was skipped or failed, say so.
