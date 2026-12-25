# Tagstar Recommender Android

Android app and home-screen widget for the Tagstar Stardust Lab.

## Source integration
- Opens the original Stardust Lab in an embedded WebView so its full source features remain available.
- Reads the original page's boss catalogue and calls its own \`buildSeq()\` recommendation engine.
- Syncs the selected boss, type information and 3-turn recommendation to the Android home-screen widget.
- The widget opens the app when tapped; select a boss in the app to refresh its recommendation.

## Build
GitHub Actions builds the debug APK on pushes to the default branch.

## Notes
The original recommendation engine is hosted at https://shootdoy.github.io/stardust-lab/ and requires an internet connection. The Android widget displays the most recently synchronized result; the original app page must be opened to calculate a new result.
