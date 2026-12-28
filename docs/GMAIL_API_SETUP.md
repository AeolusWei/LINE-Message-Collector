# Android Gmail API 直寄設定教學（進階選用）

> 一般使用者請優先使用 [GAS Email 傳送](../gas/README.md)：正式 APK 可直接走 GAS，由自己部署的 Apps Script Gmail 服務寄信，不需要另外申請 Android OAuth 或重新簽章。以下教學僅適用於需要從 Android 手機直接呼叫 Gmail API 的使用者。

LINE Message Collector 使用 Google Play Services OAuth 2.0 存取 Gmail API，將 JSONL 批次作為附件寄送到指定的信箱。寄件者必須是手機上已登入的 Google 帳號。程式只要求寄信權限，不需要 Gmail 密碼或讀信權限。

## 先確認：公開 APK 與自行簽章的差異

Google 要求 Android OAuth 用戶端的「套件名稱 + SHA-1 簽章憑證指紋」在不同 Google Cloud 專案中唯一。公開正式 APK 的套件與簽章已登錄在維護者的個人 OAuth 專案中，個人模式只允許其建立者授權。因此 **其他下載者不能把公開 APK 的同一組 SHA-1 再登錄到自己的 Cloud 專案**。

- 若下載正式 APK：所有使用者都可使用 [GAS 傳送](../gas/README.md)（Drive、Email 或兩者），或本機暫存。
- 若要自行使用 Gmail API：先使用自己的 keystore 簽署 APK，建立個人 Google Cloud 專案並登錄自己的 SHA-1，然後按以下流程設定。
- 若希望共用公開 APK 的 Gmail 功能：須由維護者另行配置可供其他使用者授權、符合 Google OAuth 驗證及資料政策的專案。目前沒有提供此共用授權服務。

請勿刪除或更改別人的 OAuth 用戶端以解除衝突。

## 1. 自行簽署 APK

1. 從 [專案首頁](../README.md) 的 Code 下載 ZIP（或 clone repo），解壓縮。
2. 安裝 [Android Studio](https://developer.android.com/studio)，開啟解壓縮後的 android 目錄。安裝 JDK 17 與 Android SDK 35，讓 Gradle 同步完成。
3. 選 Build → Generate Signed App Bundle / APK → APK。
4. 選擇 create new keystore，建立自己的簽章檔（例如 linecollector.jks），設定 alias 及密碼。保存於安全本機位置，不上傳 repo、不傳給任何人。
5. 選 release 組態，完成建置，取得簽章 APK。使用同一個 keystore 供日後自己的 APK 更新。
6. 取得該 APK 的 SHA-1 憑證指紋。可在終端以 Android SDK build-tools 中的 apksigner 執行：

```sh
apksigner verify --print-certs /path/to/app-release.apk
```

或用 JDK keytool 讀取自己的憑證：

```sh
keytool -list -v -keystore /path/to/your-keystore.jks -alias YOUR_ALIAS
```

記下 SHA-1（不是 SHA-256）。不要貼出密碼或私鑰。套件名稱為 `tw.local.linecollector`，除非你自行更改 applicationId。不同簽章的同套件不能彼此覆蓋；建議首次安裝即使用自己的簽章 APK。若已安裝另一個簽章版本，不要在未備份情況下解除安裝，因為私有資料可能遺失。

## 2. 建立 Google Cloud 個人 OAuth 專案

建議從電腦操作。前往 [Google Auth Platform Personal mode](https://console.cloud.google.com/auth/overview/personal)，登入手機上用來寄件的 Google 帳號。

個人模式只限建立者本人的帳號，不需 OAuth App 驗證，且沒有 External Testing 七天到期限制；日後不能改為 External/Internal。

1. 選擇建立新的 Personal mode 專案，名稱可填 LINECollector。
2. Application type 選 **Android**。
3. 如果有 Name 欄位，填 LINECollector Android。
4. Package name 填 `tw.local.linecollector`，SHA-1 certificate fingerprint 貼上步驟 1 自己的 APK 憑證值。
5. 同意服務條款並建立。不需要勾選 AI-powered agent。
6. 即使畫面顯示 Client ID，也不需要填入 App。App 透過 Google Play Services 和 Android 套件簽章識別 OAuth 用戶端。

如果已經有使用自己簽章與個人帳號建立的正確專案，可沿用。若頁面沒有提供個人模式，可另建 Cloud 專案並在 [Google Auth Platform](https://console.cloud.google.com/auth/overview) 完成 Branding、Audience、Clients。若選 External Testing，把寄件帳號加入 Test users；授權通常七天後到期，不適合長期無人維護。請遵守 Google 的驗證政策，不要用未驗證公開模式規避限制。

### 維護者的正式 APK 憑證（核對用）

| 欄位 | 內容 |
|---|---|
| Package name | `tw.local.linecollector` |
| SHA-1 | `68:97:06:A9:23:0C:37:7D:51:18:67:7A:4D:23:59:B2:B5:CB:31:97` |

這僅供辨識官方發行檔；自行簽章的使用者必須用自己的 SHA-1，不是複製這一組。

## 3. 啟用 Gmail API

1. 開啟 [Gmail API 設定](https://console.cloud.google.com/apis/library/gmail.googleapis.com)。
2. 確認所選專案是你的 LINECollector OAuth 專案。
3. 點「Enable（啟用）」。顯示 Manage（管理）代表已啟用。

## 4. 設定寄信權限

1. 開啟 [Data Access（資料存取權）](https://console.cloud.google.com/auth/scopes)。
2. 點 Add or remove scopes（新增或移除範圍）。
3. 搜尋 gmail.send，或手動貼上：

```text
https://www.googleapis.com/auth/gmail.send
```

4. 更新並儲存。不需要 gmail.readonly、mail.google.com、Drive 權限、API Key、Client secret 或 service account。

## 5. 手機授權及測試

1. 安裝自己簽署的 APK（或維護者已配置授權的對應 APK），開啟 LINE 訊息收集器。
2. 按 [初次使用說明](../README.md#第一次使用) 完成通知存取、Documents 資料夾設定與聊天室白名單。
3. Email 區塊的「手機上的 Google 寄件帳號」填剛剛建立 OAuth 專案的 Gmail 帳號，收件信箱填指定 AI 或自己的收件地址。
4. 點「授權／檢查 Gmail」，依 Google 授權流程同意代表你寄信。
5. 點「寄送一封測試信（不含 LINE 訊息）」。測試信只包含虛構 JSONL 資料，確認收件端能收到並開啟附件。
6. 選擇傳送方式 Email（Gmail JSONL 附件），設定間隔與白名單，勾選啟用收集與傳送並儲存。

## 6. 後續維護與錯誤

- 若顯示需要重新授權，按「授權／檢查 Gmail」重新授權。確定選擇自己正確的 Google 帳號及簽章憑證。
- 如出現 OAuth 用戶端重複錯誤：核對自己的套件＋SHA-1，請使用自己的簽章，不要刪除其他人的用戶端。
- HTTP 403：檢查 Gmail API 是否啟用、gmail.send 權限、帳號政策及配額。
- HTTP 429：等待配額或限流解除。網路逾時時保留待傳檔案並重試，可能出現同批重寄。
- Android 排程可能受休眠延後；沒有訊息時不寄信。
- 使用自己的固定簽章更新 App 時，不必為每次更新建立新 Cloud 專案。
- 收件端請依附件的 chatId + messageId 去重，完整欄位見 [JSONL 格式](../android/README.md#jsonl-格式)。

## 官方參考

- [個人模式與 OAuth 用戶端](https://support.google.com/cloud/answer/15544987)
- [Android OAuth 套件名稱／SHA-1 唯一性](https://support.google.com/firebase/answer/6401008)
- [Android 簽章](https://developer.android.com/studio/publish/app-signing)
- [資料存取權設定](https://support.google.com/cloud/answer/15549135)
- [Gmail API 權限範圍](https://developers.google.com/workspace/gmail/api/auth/scopes)

[返回專案首頁](../README.md)
