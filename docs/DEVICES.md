# Tested devices

Which devices clearTV has actually been seen running on. A device is listed as **works** only after somebody
tried it and said so; everything else is open, not broken.

| Device | Model | System | Home screen | Full setup | Reported by |
|---|---|---|---|---|---|
| Xiaomi TV F Pro 75 (Fire TV built in) | AFTBR92D74 | Fire OS 8.1.8.5 (Android 11) | Works | Works | Maintainer, 4.1.0 |
| Fire TV Stick (4K, 4K Max and others) | | Fire OS 7 / 8 | No report yet | No report yet | |
| Fire TV Cube | | Fire OS 7 / 8 | No report yet | No report yet | |
| Other TVs with Fire TV built in | | Fire OS 7 / 8 | No report yet | No report yet | |
| Android TV, Google TV | | Android 9 and later | No report yet, experimental | Not offered | |

- **Home screen:** the launcher, with HOME opening clearTV.
- **Full setup:** also debloat, lockdown and the on-device DNS filter. Fire OS only.
- Fire OS 5 and 6, and devices with Vega OS, are not supported.

## Add your device

A short report helps, also when something does not work. Open an
[issue](https://github.com/IsentoxP/clearTV/issues/new?title=Device%20report:%20) with:

1. **Device and model:** the name in the shop, and the output of `adb shell getprop ro.product.model`
2. **System:** **Settings › My Fire TV › About**, or `adb shell getprop ro.build.version.name`
3. **clearTV version**, and whether you installed the launcher only or the full setup
4. **HOME:** does it open clearTV from an app, and still after a reboot?
5. **Anything odd:** stutter, wrong sizes, missing inputs. For the full setup, the lines of `./scripts/verify.sh` that say `FAIL`

Please leave out IP addresses, serial numbers and your weather location.
