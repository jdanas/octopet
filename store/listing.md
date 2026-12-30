# Google Play store listing

Ready-to-paste text and asset manifest for Octo-pet (`com.kadelabs.octopet`). This folder is not packed into the Android or iOS app.

Public app name matches both the Android launcher label (`android:label="Octo-pet"` / `strings.xml`) and the live privacy page (`Octo-pet`).

## App name

Limit: 30 characters (8 characters below).

```text
Octo-pet
```

## Short description

Limit: 80 characters (75 characters below).

```text
A companion that grows on your GitHub contributions, XP, goals, and badges.
```

## Full description

Limit: 4,000 characters. Written for teen and adult developers (target audience 13+).

```text
Octo-pet is a virtual companion that lives on your GitHub contributions. Every commit, pull request, issue, and review you ship helps hatch your mystery egg and grow your pet.

TRY IT RIGHT AWAY WITH DEMO MODE
Explore the full app with sample data before connecting your GitHub account. Tap "Try the demo" on the sign-in screen to interact with a hatched pet, inspect commit XP, browse goals and badges, and preview shareable pet cards with no login required.

HATCH A MYSTERY EGG
- Each GitHub account gets one of 8 color palettes at sign-up, kept as a surprise until the egg hatches.
- Grow through 5 stages (egg, sprout, hatchling, fledgling, elder) based on the contributions you make after signing up.
- Tap, pet, or wake your companion, and watch it celebrate when you hit goals, hatch, or level up.
- Share a pet card image showing your pet, stage, and stats.

COMMIT XP AND LEVELS
- Default-branch commits earn XP based on commit kind and size.
- Earned XP is saved per account on your device and never decreases.

GOALS AND 12 BADGES
- Track custom targets for weekly contributions, streaks, and monthly pull requests, issues, and code reviews.
- Unlock 12 achievement badges derived from your GitHub contribution history.
- View your recent weeks and 12-month contribution heatmap at a glance.

PRIVATE BY DESIGN
- Connects directly to GitHub using GitHub's device sign-in flow with the read:user scope, which counts public and private contributions without opening private repositories or changing anything.
- No Octo-pet server, no ads, and no analytics. Your GitHub data travels directly from GitHub to your phone.
- Your GitHub sign-in token is encrypted with Android Keystore and excluded from backups.
- Cached pet state lets the app open quickly even when you are offline.

Octo-pet is not affiliated with or endorsed by GitHub.
```

## Store metadata

| Field | Value |
|---|---|
| Package name | `com.kadelabs.octopet` |
| App or game | App |
| Category | Productivity (Tools is an optional alternative) |
| Pricing | Free (permanent once set in Play Console) |
| Target audience | 13+ |
| Support / contact URL | `https://github.com/jdanas/octopet/issues` (Note: the live privacy page uses GitHub Issues rather than an email address; Google Play Console may still require Kade to enter a contact email directly in Play Console.) |
| Privacy policy URL | `https://jdanas.github.io/octopet/privacy.html` |

## Release notes draft (v1.0)

Limit: 500 characters (230 characters below).

```text
First Google Play testing release of Octo-pet for Android. Includes GitHub device sign-in, Demo mode with sample data, 5 pet growth stages across 8 color palettes, commit XP, customizable goals, 12 badges, and shareable pet cards.
```

## Graphics and screenshots

Regenerate the store icon and feature graphic with `node tools/export-store-graphics.js`, and validate all store assets with `node tools/check-store-assets.js`.

| File | Spec | Status |
|---|---|---|
| `store/icon-512.png` | 512 x 512, 32-bit RGBA PNG, under 1024 KB | Generated from Android launcher icon |
| `store/feature-graphic.png` | 1024 x 500, 24-bit RGB PNG, no transparency | Generated |
| `store/screenshots/01-connect.png` | 1080 x 1920 portrait, 24-bit RGB PNG, no alpha: Connect GitHub and Try the demo entry | Captured in CI (demo mode) |
| `store/screenshots/02-home.png` | 1080 x 1920 portrait, 24-bit RGB PNG, no alpha: Home screen with hatched pet and XP | Captured in CI (demo mode) |
| `store/screenshots/03-goals.png` | 1080 x 1920 portrait, 24-bit RGB PNG, no alpha: Weekly target ring and custom goals | Captured in CI (demo mode) |
| `store/screenshots/04-badges.png` | 1080 x 1920 portrait, 24-bit RGB PNG, no alpha: Achievements and earned badges grid | Captured in CI (demo mode) |
| `store/screenshots/05-profile.png` | 1080 x 1920 portrait, 24-bit RGB PNG, no alpha: Profile pet, stage badge, Share pet card action, and stat tiles | Captured in CI (demo mode) |
