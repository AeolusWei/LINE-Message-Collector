# LINE 訊息收集器 — Android 1.0.0

Android 原生 Java 應用程式（套件名稱 `tw.local.linecollector`，Android 8.0+）。使用 NotificationListenerService 取得已授權通知、WorkManager 每 15 分鐘健康檢查及週期傳送，不需常駐畫面或持續 WakeLock。

## 使用

安裝及初次設定見 [專案首頁](../README.md)。傳送方式建議選擇 [GAS](../gas/README.md)，由自己的 Apps Script 存 Drive、寄 Gmail 附件或兩者；亦可選擇進階的 [Android Gmail API 直寄](../docs/GMAIL_API_SETUP.md)。詳細診斷預設關閉，發生問題才開啟；診斷可能包含私人聊天室識別資訊，只留本機。

- 白名單：收到 LINE 通知後登錄聊天室，勾選需要的聊天室。顯示名稱與類型，長按查看完整 ID。
- 篩選：可略過照片、貼圖、emoji 通知。
- 狀態：已登錄聊天室、監聽狀態、最後通知、最後健康檢查、傳送方式、最後成功傳送、待處理訊息、寄送錯誤。
- 自動恢復：背景運行期間 Android 可能重新綁定服務；滑掉 App 卡片不等於停止。
- 停止：按「立即停止並關閉」，保存停用狀態、解除監聽綁定、取消重連及傳送排程。保留設定及待傳訊息；已開始的傳送可能完成。重新開啟並啟用、儲存才能恢復。
- 傳送間隔 15–1440 分鐘（預設 60），受系統休眠及網路影響。沒有訊息不寄信、不自動切換傳送路徑。

## 資料與清理

| 位置 | 用途 |
|---|---|
| App 私有 files/data/current.jsonl | 目前蒐集檔 |
| files/data/pending/ | 不可變待傳批次 |
| files/data/archive/YYYY-MM-DD/ | 已處理批次 |
| files/data/chatrooms.json | 聊天室清單 |
| files/data/logs/ | 執行及選用診斷日誌 |
| files/config.json、status.json、send_status.json | 設定與狀態 |
| Documents/LINECollector/ | 聊天室及 LOG 的可讀副本 |

每次排程傳送前或達批次大小上限（500 筆、200,000 UTF-8 bytes）會輪替目前蒐集檔為待傳批次。失敗時保留、稍後重試，成功才移入 Archive。傳送前重新檢查白名單；取消勾選的資料不會再傳送。Archive 與 LOG 預設各保留 7 天（0 不清理），不清理 pending。Documents 不保存訊息正文或 TOKEN，只同步聊天室及 LOG。

## JSONL 格式

UTF-8，每行一個 JSON 物件，非 JSON 陣列。信件主旨以 `[LINECollector]` 開頭；附件名為 LINE_BATCH_YYYY-MM-DD_UUID.jsonl。GAS 以相同批次檔案傳入。

| 欄位 | 說明 |
|---|---|
| chatId | 聊天室 ID |
| chatName | 聊天室名稱 |
| chatType | group／square／private／unknown |
| messageId | 訊息 ID（字串，勿轉數字） |
| isSquare | 是否社群 |
| sender | 發訊者 |
| type | text／photo／sticker／emoji |
| text | 通知本文 |
| time | 手機本地訊息時間 |
| timestamp | Unix 毫秒 |
| receivedAt | 手機收取通知的時間 |

收件端請依 chatId + messageId 去重、以 timestamp 排序。Gmail 接受請求不保證最終送達，回應遺失可造成重寄；不要以檔名或郵件數量代替訊息去重。照片／貼圖可能只有通知文字，不含實際圖檔。

## 編譯與簽章

- JDK 17、Android SDK 35、Gradle 8.9、Android Gradle Plugin 8.7.3。
- 使用 Android Studio 開啟本目錄、Sync Gradle。需自行安裝 Gradle 或使用 Android Studio 的 Gradle 建置工具。

```sh
cd android
gradle testDebugUnitTest assembleDebug
```

除錯 APK 只用於本地測試。只有需要在手機上直接呼叫 Gmail API、使用自己的 Android Gmail OAuth 專案時，請依 [Gmail API 教學](../docs/GMAIL_API_SETUP.md) 產生自用簽章 APK。

維護者的 Release 簽章只在自有安全環境使用。Gradle 支援透過環境變數 LINECOLLECTOR_KEYSTORE_PATH、LINECOLLECTOR_KEYSTORE_PASSWORD 設定 PKCS12 keystore（alias linecollector），LINECOLLECTOR_REQUIRE_SIGNED=true 要求固定簽章。不要公開私鑰或密碼；不同簽章的同套件 APK 不可互相覆蓋安裝。

CI 驗證 Java 單元測試及 Android 建置。公開 APK 為已確認固定簽章的正式發行檔。Source code 不包含維護者的實際 Cloud 或手機設定。
