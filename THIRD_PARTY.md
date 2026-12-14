# Third-party components

The MIT license in this repository covers original QingDrop code. Redistributed components keep their own licenses and notices.

| Component | Purpose | Attribution |
| --- | --- | --- |
| [Copyparty 1.20.29](https://github.com/9001/copyparty/releases/tag/v1.20.29) | Local HTTP server, mDNS and QR generation | [MIT license](licenses/Copyparty.txt) and the notices embedded in the upstream distribution |
| [WebView2 SDK 1.0.4370.26](https://www.nuget.org/packages/Microsoft.Web.WebView2/1.0.4370.26) | Windows WebView2 controls and loader | The installer copies LICENSE.txt and NOTICE.txt from the SDK package as WebView2-LICENSE.txt and WebView2-NOTICE.txt. |

The desktop executable bundles the upstream Copyparty Windows executable, its Python zip application, and the WebView2 SDK redistributables. The WebView2 Runtime is installed separately on Windows. The Android app uses the system WebView. Build tools, Android platform images, and signing keys are not included in the source archive.

Pinned download URLs and SHA-256 hashes are in build.py. When updating a dependency, verify its origin and license, review notices, then update its version, hash, and this file together.
