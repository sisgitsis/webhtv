# 秘桃影视 (MiTao)

A TVBox-style video app built on the webhtv (默影视） codebase: ALL of
webhtv's features, with the UI rebuilt page by page from the approved
MiTao design. The pure_live fusion line was cancelled on 2026-11-28 and
its code has been removed; this app is webhtv alone, redesigned.

Working principles (set by the project owner):
- Every visible page is built fresh from the approved design mockup and
  wired to the existing backend functions; upstream screens are not
  restyled in place, and replaced code is deleted, not layered over.
- Subscriptions auto-classify their interfaces into 影视 / 短剧 / 直播
  (see app/src/main/java/com/fongmi/android/tv/mitao/SiteClassifier.java).

Pipelines:
- "MiTao Build" (workflow_dispatch): release APK + full build log.
- "MiTao Verify" (on push to main): builds the APK, boots an ARM64
  emulator, walks the main screens (ci-shots.sh) and publishes
  screenshots to the `ci-shots` branch for design review.
