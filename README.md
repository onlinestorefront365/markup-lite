# Markup Lite

Quick screenshot/photo markup for Android: translucent highlight boxes and text boxes, with S Pen support.

- **Highlight tool**: drag to draw a box. **Text tool**: tap to place text (tap existing text to edit). **Select tool**: move, resize (corner handles), recolor, delete.
- **S Pen**: auto-detected on first touch → pen draws, fingers pan/zoom (palm rejection). Hover shows a cursor. Barrel button (or eraser end) + drag deletes boxes. Samsung handwriting-to-text works in the text dialog.
- Share an image to *Markup Lite* from anywhere, then **Save** (Pictures/MarkupLite) or **Share** the result.

## Install
Push to GitHub → Actions → *Build Android APK* → download the `MarkupLite-apk` artifact (or the Release asset for `v*` tags) and open it on the phone/tablet.

To make updates install over older builds, add a signing key as repo secrets:
```
keytool -genkey -v -keystore release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias markup
base64 -w0 release.jks   # → KEYSTORE_BASE64; also set KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD
```

Local build: `./gradlew assembleRelease` (JDK 17, Android SDK 35).
