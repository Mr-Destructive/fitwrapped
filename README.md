# FitWrapped

A Wrapped-style year in review for your walking, on Android. It reads Health Connect and does every calculation on your phone. No account and no backend.

**Download:** [latest release](../../releases) · **Web viewer:** https://dev.meetgor.com/fitwrapped/

## What you get

14 story cards, each one tap-to-advance:

- **Totals:** steps, days with data, recorded walks, time walking, time on your feet, distance, calories
- **Distance in context:** marathons, % of the way around the Earth
- **Typical day:** average and median steps, time on your feet, pace, cadence, calories
- **Highs and lows:** best day, best 7 days, quietest day, 10K streaks, comeback week
- **Every day:** a GitHub-style calendar with one square per day
- **Month by month, the trend:** 30-day rolling average, first half vs second half, pace change
- **24 hours and weekday × hour heatmap:** your rhythm ("Early bird", "Evening stroller"…)
- **How your days stack up:** distribution of daily steps, consistency score, streak momentum
- **Walks:** how long each walk lasts, longest, farthest, fastest, share of steps from walks
- **Walking hub:** a route heatmap of the 5 km area where you walk most (needs walk routes)
- **Persona summary**

## Sharing

- **Images:** 6 styles (this card, summary, calendar, numbers, year strip, rhythm) in story (9:16) or square format. Share them, or save to Pictures.
- **Web link:** the stats are compressed into the link's `#fragment`, and [`docs/index.html`](docs/index.html) renders them. Browsers never send the fragment to a server, so nothing is uploaded. Routes and locations are never included.

## Privacy

The app has no internet permission. Health data is read from Health Connect, processed in memory, and leaves the phone only when you share an image or a link.

## Install (beta)

1. Download the APK from [Releases](../../releases) and install it (allow "install unknown apps").
2. Tap **Connect Health Connect** and allow everything, including **past data** and **exercise routes**.
3. Pick a period (defaults to this year, or choose custom dates) and tap **Unwrap**.

No data yet? Tap **Preview with demo data**. If Google Fit is your tracker, turn on Health Connect sync in Google Fit's settings first.

### Your full Google Fit history

Google Fit only copies about a month into Health Connect, and no app can read the rest directly. **Get my full history** walks you through a one-time Google Takeout export: it opens Takeout with only Fit selected, then you open the downloaded zip with FitWrapped. The zip is parsed on the phone and kept there:
- daily totals
- 15-minute step detail
- every workout with its GPS route

Every past year becomes available to unwrap. Health Connect keeps adding new days, and each day uses whichever source recorded more, so nothing is double-counted.

## Build

```sh
cd android
./gradlew :app:testDebugUnitTest   # analysis engine tests
./gradlew assembleRelease          # needs keystore.properties for signing
```

See [PLAN.md](PLAN.md) for the roadmap.
