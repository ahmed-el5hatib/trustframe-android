# TrustFrame for Android

The TrustFrame engine, running inside an Android app: Chaquopy with Python 3, numpy and
Pillow bundled, and the same `tfcore` modules the desktop app uses. Offline, no account,
nothing uploaded.

The engine is fetched from the TrustFrame repository at build time rather than copied here,
so a rule change lands in the app on the next build instead of drifting.
