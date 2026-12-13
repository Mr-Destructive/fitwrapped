# FitWrapped

A "Wrapped" year-in-review for your fitness data on Android: reads Health Connect, analyses everything on-device, no account or backend.

See [PLAN.md](PLAN.md) for the roadmap.

## Probe (beta)

`probe/` is a small test app that checks how much fitness history Health Connect holds on a phone. It's step 0 of the plan.

1. Download the APK from [Releases](../../releases) and install it (allow "install unknown apps").
2. Tap **Grant access** and allow all data types, including past data.
3. Tap **Run scan**, then **Share report** and send it back.

The app has no internet permission; nothing leaves the phone unless you share the report.

### Build

```sh
cd probe
./gradlew assembleRelease   # needs keystore.properties for signing
```
