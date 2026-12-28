# LINE 訊息收集器（LINE Message Collector）

**Android 原生 Java 正式版 1.0.0 · Android 8.0 以上 · GAS 1.1.0**

輕量的 LINE 通知收集工具：在手機背景監聽已授權的 LINE 通知，依聊天室白名單保存 JSONL，並定時傳送到指定的電子郵件信箱或 Google Drive。適合將訊息交給 AI 助理整理重要公告、活動、待辦事項等。不是 LINE 完整聊天備份，也不需要 SQLite、訊息瀏覽介面或常駐畫面。

## 下載與設定

| 項目 | 連結 |
|---|---|
| 正式簽章 APK | **[LINECollector-1.0.0.apk](https://github.com/AeolusWei/LINE-Message-Collector/releases/download/v1.0.0/LINECollector-1.0.0.apk)** |
| 發行頁面 | [GitHub Releases](https://github.com/AeolusWei/LINE-Message-Collector/releases) |
| GAS 傳送（推薦：Drive、Email 或兩者） | **[Google Apps Script 完整設定教學](gas/README.md)** |
| Android Gmail API 直寄（進階選用） | **[Gmail API、OAuth 與自行簽章教學](docs/GMAIL_API_SETUP.md)** |
| Android 操作、存放位置與編譯 | [Android README](android/README.md) |

> **推薦使用 GAS**：可讓每位使用者從自己的 Gmail 寄送 JSONL 附件、保存至 Drive，或兩者皆用。公開 APK 不必重新簽章，亦無須建立 Android OAuth 用戶端。只有要從手機直接呼叫 Gmail API 的進階使用者，才需依教學自行設定 Android OAuth；公開 APK 的套件＋簽章目前已登錄於維護者的個人 OAuth 專案。

## 第一次使用

1. 下載並安裝 APK（若從 GitHub 安裝，Android 可能要求允許該下載來源安裝未知應用程式。僅安裝你確認來源可信的 APK）。
2. 用手機檔案管理員在內部儲存空間的 Documents 建立 LINECollector 資料夾。開啟 App，點選系統通知存取設定，授權 LINE 訊息收集器，再選擇 Documents/LINECollector 資料夾。
3. 確認 LINE 各聊天室的手機通知已開啟；如果電腦版設定會停用手機提醒，請先關閉該限制。視手機系統需求允許背景啟動與執行、避免過度省電限制。
4. 先選擇「停用傳送（本機暫存）」，勾選「啟用收集與傳送」，儲存並關閉。等待新 LINE 通知自動登錄聊天室。
5. 再開啟 App，勾選要收集的聊天室白名單（未勾選的訊息正文不儲存），可設定是否略過照片、貼圖、emoji。
6. 選擇 GAS（支援 Drive、Email 或兩者）或進階 Android Gmail API 直寄（需透過相應教學設定），設定傳送間隔（15–1440 分鐘）、Archive 與 LOG 保留天數，儲存設定。若只想本機暫存，保持停用傳送。
7. 收到測試訊息後，檢查 App 中的監聽、最後通知、待處理筆數及傳送狀態。排程可能受 Android 休眠延後。

## 功能

- 單一聊天室白名單，依群組、社群、私人聊天室分類；已選優先，長按查看 ID。
- 原生 NotificationListenerService、15 分鐘獨立健康檢查與自動重連。
- GAS HTTP 上傳可存 Drive 或寄 Gmail JSONL 附件（或兩者）；進階使用者可直接用 Android Gmail API 寄信，也能停用傳送。
- 訊息去重、不可變待傳批次、失敗保留並重試、按日期 Archive，自動清理過期 Archive／LOG。
- 執行及傳送狀態摘要、診斷日誌與錯誤提示。

## 停止與恢復

滑掉最近使用的 App 卡片不等於停止蒐集。若要停止，開啟 App 點「立即停止並關閉」，監聽、重連、排程停止，保留設定及待傳資料；已開始的傳送可能完成。重新開啟 App 並勾選啟用、儲存即可恢復。

## 專案結構

- [android/](android/)：Android 原生 App、Gradle、Java 單元測試。
- [gas/](gas/)：Apps Script 接收端（Drive／Email）、設定範本、離線測試。
- [docs/](docs/)：Gmail API 設定。
- [GitHub Actions](https://github.com/AeolusWei/LINE-Message-Collector/actions)：自動編譯與測試。

## 隱私、安全及限制

只蒐集手機已收到的 LINE 通知，非完整聊天紀錄。僅保存並轉送白名單中的訊息正文。通知可能未顯示、被其他裝置抑制或只含照片／貼圖通知文字；不保證完整性。只處理自己有權蒐集與分享的資料。

使用 Gmail 的 OAuth 權限僅限寄送，不需要讀信、刪信或 Gmail 密碼。GAS 的 TOKEN 僅填在自己的手機與 Apps Script 指令碼屬性，不可公開。請勿將設定、金鑰、簽章私鑰、LINE 訊息或含敏感資料的 LOG 上傳 GitHub。
