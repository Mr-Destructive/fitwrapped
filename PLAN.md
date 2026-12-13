# FitWrapped — Android app plan (v1)

**Status (2026-12-13):** v0.2.0-beta shipped: full Wrapped (14 cards), image export (6 styles), web link viewer (GitHub Pages), custom date ranges. Next: real-device testing with friends, then caching and polish.

A "Spotify Wrapped" for your fitness data. Install the app, grant Health Connect
access, and get a year-in-review story. No exports, no accounts, no backend.

## Decisions (locked)

| Area | Decision |
|---|---|
| Platform | Android only |
| Data source | Health Connect (the only source in v1) |
| Processing | 100% on-device. No raw or aggregate data leaves the phone |
| Stack | Kotlin + Jetpack Compose, `androidx.health.connect:connect-client` |
| Insights | Designed fresh (not ported from the earlier personal analysis) |
| Sharing | Render story cards to an image and share through the Android share sheet |

## Biggest risk: validate this first (Week 0 spike)

**Will Health Connect actually hold a full year of history for a typical Google Fit user?**

- Health Connect only has what apps *wrote into it*. Google Fit writes to HC only
  after the user turned on Fit → Health Connect sync, so older Fit history may be missing.
- By default an app can read only **30 days before the first permission grant**.
  Older data needs `READ_HEALTH_DATA_HISTORY`, which the user must also grant.
- Spike: a throwaway app that requests permissions incl. history, then prints the
  earliest record date and daily step coverage per month for your phone and 2–3 friends' phones.

Outcome decides scope:
- **Good coverage** → proceed as planned.
- **Patchy coverage** → the Wrapped shows a "your data starts on <date>" period and
  insights adapt to the window. Consider an optional *on-device* Google Takeout zip
  import (pick the file with the Storage Access Framework and parse it locally) as a v1.1 fallback.

## Architecture

```
┌─────────── app (single module to start) ───────────┐
│ ui/        Compose screens: Onboarding, Loading,   │
│            Story (pager of cards), Share           │
│ insights/  pure Kotlin: DailySeries -> List<Insight>│  <- unit-tested, no Android deps
│ data/      HealthConnectRepository                  │
│            - availability + permission checks       │
│            - aggregateGroupByPeriod (daily buckets) │
│            - readRecords for ExerciseSession        │
│ cache/     Room: DailyStat rows (date, steps,       │
│            distance, kcal, activeMin, ...)          │
└─────────────────────────────────────────────────────┘
```

Key points:
- **Use the aggregate APIs, not raw reads**, for steps, distance, calories and
  active minutes. Health Connect deduplicates across sources (phone and watch)
  and the API quota stays small: one call per metric per year, in daily buckets.
- Read raw records only for `ExerciseSessionRecord` (workout types, longest
  session) and optionally `HeartRateRecord` and `SleepSessionRecord`.
- Normalise everything into `DailyStat` plus a `Session` list. The insight engine
  works only on these, so it can be tested with fixture data on the JVM.
- Cache in Room so reopening the app is instant. Re-sync the current year on launch.
- Reads happen in the foreground only (no background permission needed in v1).

## Permissions (request the minimum)

v1 required: `READ_STEPS`, `READ_DISTANCE`, `READ_EXERCISE`, `READ_HEALTH_DATA_HISTORY`
v1 optional (cards hidden if denied): `READ_TOTAL_CALORIES_BURNED` / `READ_ACTIVE_CALORIES_BURNED`,
`READ_HEART_RATE`, `READ_SLEEP`

Also required: a permissions-rationale activity (the privacy-policy screen that Health Connect links to),
and handling for HC not installed or needing an update (Android 13 and below) via `getSdkStatus`.

## Insight set (v1 cards)

1. **Your year** — total steps, distance, active days, daily average
2. **Distance in context** — e.g. "you walked Mumbai → Pune 4.2×" (locale-aware landmarks list)
3. **Calendar heatmap** — every day of the year
4. **Your rhythm** — most and least active weekday; weekday vs weekend
5. **Peak month and slump month**, plus the month-on-month biggest jump
6. **Records** — best day, best 7-day stretch, longest streak above goal
7. **Workouts** — top exercise types, total sessions, longest session
8. **The trend** — H1 vs H2 average ("you got 18% more active")
9. *(optional)* Sleep and heart-rate cards if granted and the data exists
10. **Summary card** — one shareable image with the top stats

Rules: account for days with no data (don't count them as 0-step days when
coverage is missing), and say "observations, not medical advice".

## Milestones

| # | Milestone | Done when |
|---|---|---|
| 0 | Coverage spike | We know how much history real users have |
| 1 | Project skeleton | Compose app, HC availability check, permission flow incl. history |
| 2 | Data layer | Daily aggregates for the year → Room; sessions read |
| 3 | Insight engine | Pure-Kotlin insights + unit tests on fixture years |
| 4 | Story UI | Pager of animated cards, year picker (2025/2026) |
| 5 | Share | Card → bitmap → share sheet; summary card |
| 5b | APK release | Signed release APK on GitHub Releases / direct link; in-app "new version" check |
| 6 | Play readiness (optional, later) | Privacy policy, Health Connect declaration form in Play Console, data-safety form ("no data collected"), internal testing track |
| 7 | Closed test → production | Friends/beta, then release |

## Play Store notes

- Health Connect apps must fill in the **health apps declaration** and justify
  each permission. On-device-only with no data collection keeps this simplest.
- New personal developer accounts must run a **closed test (12+ testers, 14 days)**
  before production. Start recruiting testers by Milestone 4.

## Open questions (later)

- App name / branding (avoid "Google Fit" in the name: trademark)
- Year boundary: calendar year only, or also "last 12 months"?
- Daily step goal: fixed 10k, or let the user set it?
