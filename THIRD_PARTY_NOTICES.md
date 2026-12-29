# 第三方元件與授權說明 / Third-party notices

本專案由作者有權授權的原創程式碼及文件採用 [MIT License](LICENSE)。下列外部元件及其著作權不因本專案的授權而變更。

## Android 執行元件

| 元件 | 授權 | 原始專案 |
|---|---|---|
| AndroidX WorkManager（work-runtime 2.10.0）、DocumentFile（documentfile 1.0.1）及其 AndroidX 執行相依元件 | Apache License 2.0 | [AndroidX](https://android.googlesource.com/platform/frameworks/support/) |
| Kotlin standard library（由 AndroidX 相依元件引入） | Apache License 2.0；依上游元件附帶的聲明為準 | [Kotlin](https://github.com/JetBrains/kotlin/tree/master/license) |
| kotlinx.coroutines（由 AndroidX 相依元件引入） | Apache License 2.0 | [Kotlin Coroutines LICENSE](https://github.com/Kotlin/kotlinx.coroutines/blob/master/LICENSE.txt) |

AndroidX / Android Open Source Project contributors and Kotlin / JetBrains s.r.o. and Kotlin Programming Language contributors retain their respective copyrights.

Apache License 2.0 全文：[licenses/Apache-2.0.txt](licenses/Apache-2.0.txt)（[官方版本](https://www.apache.org/licenses/LICENSE-2.0)）。

## 開發及單元測試元件

| 元件 | 授權／原始專案 |
|---|---|
| JUnit 4.13.2 | [Eclipse Public License 1.0](https://github.com/junit-team/junit4/blob/r4.13.2/LICENSE-junit.txt) |
| JSON-java 20240303（JVM 單元測試） | [上游 Public Domain 聲明](https://github.com/stleary/JSON-java/blob/20240303/LICENSE) |

以上兩項為 Gradle `testImplementation` 相依元件，不包含於 Android 正式執行 APK。Android 裝置提供的系統 JSON API 與該測試相依元件不同。

Android Gradle Plugin、Gradle、Android SDK、JDK、Google Apps Script、Gmail API、Google Drive API 等工具與服務亦各有其授權或使用條款；本專案不重新授權上述服務，也不包含其官方帳號憑證或私有金鑰。

## 再散布

分發 APK 或衍生版本時，請保留本專案 LICENSE、適用的第三方授權全文，以及上游元件隨附且適用的著作權與 NOTICE 聲明。此表列出主要相依元件與已辨識的元件類別，並非所有遞迴相依項目的完整軟體物料清單（SBOM）；若修改相依元件或自行打包，請依實際建置所解析的版本核對所有適用授權。

LINE、Google、Android、Gmail、Google Drive 等名稱及相關商標屬其各自權利人；MIT 授權不授予第三方商標或服務使用權。本專案不是 LINE 或 Google 官方產品，也未獲其贊助或背書。
