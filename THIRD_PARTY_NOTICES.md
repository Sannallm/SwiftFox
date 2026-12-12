# Third-Party Notices

SwiftFox includes or depends on the following open source projects. Full license
texts are available in `app/src/main/assets/licenses/` and in the app under
**Settings → About → Open source licenses**.

| Component | Copyright | License |
| --- | --- | --- |
| GeckoView / Gecko (Firefox engine) | Mozilla Foundation and contributors | MPL-2.0 |
| AndroidX Core / AppCompat / Activity / RecyclerView / ConstraintLayout / DocumentFile | The Android Open Source Project | Apache-2.0 |
| Material Components for Android | The Android Open Source Project | Apache-2.0 |
| Kotlin Standard Library, kotlinx.coroutines | JetBrains s.r.o. | Apache-2.0 |
| Material Icons (font) | Google LLC | Apache-2.0 |
| Eruda | (c) 2016-present liriliri | MIT |
| Android Open Source Project | The Android Open Source Project | Apache-2.0 |

## GeckoView

GeckoView `162.0.20261204170453` is embedded in the APK as native binaries
(`libxul.so` and related libraries) and integrated through the official Maven
artifact. SwiftFox does not modify GeckoView source code.

GeckoView is licensed under the Mozilla Public License 2.0. Corresponding
source code is available at:

- https://hg.mozilla.org/releases/mozilla-release/
- https://wiki.mozilla.org/GeckoView

A copy of the MPL notice is shipped in `assets/licenses/MPL-2.0.txt`.

## Eruda

Eruda is bundled as `app/src/main/assets/eruda.min.js` (and inside the built-in
`sfbridge` WebExtension) at version 3.0.1. Its MIT license text is shipped in
`assets/licenses/MIT-ERUDA.txt`.
