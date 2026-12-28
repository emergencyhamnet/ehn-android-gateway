# Offline map experiment

This is a separate, disposable Android proof of concept, not the EHN gateway app.
It has its own application ID and Gradle project, no radio, SMS, or GPS access,
and removes the internet permission from its merged manifest. It uses simulated
positions near Trenton, New Jersey.

Import a Protomaps vector PMTiles v3 archive with Android's document picker.
The experimental bundled style shows water, land use, and roads but does not yet
provide map text labels, a complete package format, or full archive verification.
Tapping a simulated marker displays its title. The distance/bearing is calculated
locally without a map.

Build from the Android gateway project directory using its existing wrapper:

```powershell
.\gradlew.bat -p .\experiments\offline-map-poc :app:assembleDebug
```

Set `JAVA_HOME` and `ANDROID_HOME` for the installed Android tools if necessary.
The experiment is not a distributable product; map data, styles and dependencies
need licence review and offline completeness testing before any integration.
The `baseline` module is a minimal comparison APK, not a feature or a replacement
for measuring the real gateway application's eventual APK impact.
