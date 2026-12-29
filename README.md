# LINE 訊息收集器（LINE Message Collector）

![倉鼠 App 圖示](android/app/src/main/res/mipmap-xxhdpi/ic_launcher.png)

**Android 原生 Java 1.1.1 · Android 8.0 以上 · GAS 1.1.1**

輕量 LINE 通知收集工具：在手機背景監聽已授權的 LINE 通知，依聊天室白名單保存 UTF-8 JSONL，按固定時刻傳送至自己的 Google Apps Script（GAS）。GAS 可用部署者的 Gmail 寄送附件、儲存至 Google Drive，或兩者並行。適合將重要公告、活動及待辦事項交給 AI 助理整理。

> 主分支為目前的 1.1.1 程式與教學；正式 APK 以 Releases 已驗證的版本為準。

## 下載與設定

| 項目 | 連結 |
|---|---|
| 正式 APK | [GitHub Releases](https://github.com/AeolusWei/LINE-Message-Collector/releases) |
| 第一次使用（推薦） | **[手機安裝與權限圖文教學](docs/QUICKSTART.md)** |
| GAS（Drive、Email 或兩者） | **[GAS 零基礎圖文教學](gas/QUICKSTART.md)** · [完整參數與進階設定](gas/README.md) |
| Android 操作、儲存格式及編譯 | [Android README](android/README.md) |

所有寄信均由自己的 GAS 負責。不需提供手機 Google 帳號密碼、建立 Android OAuth 用戶端、綁定 APK 簽章或自行重包 APK。GAS 仍需依模式授權 Gmail／Drive。

## 第一次使用

1. 從 Releases 下載正式簽章 APK 並安裝。只安裝可信任的來源。
2. 開啟 App，點上方狀態卡片進入通知設定，授予通知存取權限。若 Android 13 以上顯示設定受限，請依[手機圖文教學](docs/QUICKSTART.md#android-13-以上無法開啟通知存取時)操作。無需授權 Documents，只有需要匯出診斷副本時才點「儲存與維護」內的同步。
3. 確認 LINE 聊天室手機通知已開啟；若電腦版設定會抑制手機提醒，請先關閉該限制。依手機系統需要允許背景啟動與執行、避免過度省電限制。
4. 在「傳送設定」選擇本機暫存，點「啟用收集與傳送」。關閉畫面後等待新 LINE 通知，聊天室將自動登錄。
5. 再開啟 App，從「聊天室白名單」勾選要蒐集的聊天室並儲存；設定訊息篩選及保留期限。
6. 依 [GAS 圖文教學](gas/QUICKSTART.md) 安裝及部署服務。在 App「傳送設定」選擇 GAS，填寫 /exec 網址和 UPLOAD_TOKEN，設定固定上傳間隔（15–1440 分鐘）並儲存。
7. 觀察主畫面的監聽、待傳訊息、下次預定上傳及最後成功上傳時間。等待白名單的新訊息，再確認 GAS 端收到資料。

## 固定時刻排程

以手機當地時間每天 00:00 為起點，例如每兩小時為 00:00、02:00、04:00……。若 14:00 的上傳延遲至 14:10，下次目標仍是 16:00。非整除一天的間隔在午夜重新起算。深度休眠可能使上傳延後；醒來時合併現有待傳資料，不逐次補跑錯過的時刻。無新訊息不寄信。不申請精準鬧鐘或強制喚醒手機。

## 功能

- 狀態總覽、分區設定及系統深色模式；關閉畫面後不需要常駐操作介面。
- 單一聊天室白名單，已選優先、依群組／社群／私人分類，可長按查看 ID。
- 可略過貼圖、LINE 表情符號及照片通知；純 Unicode Emoji 和含文字的 Emoji 仍保留。
- NotificationListenerService、獨立健康檢查與自動重連。
- 選用的 Documents 診斷副本：只同步聊天室清單與 LOG，首次按同步才選擇資料夾並授權。
- JSONL 去重、不可變待傳批次、失敗保留並重試、按日期 Archive、自動清理過期 Archive／LOG。

## 停止與恢復

滑掉最近使用的 App 卡片不等於停止蒐集。在主畫面點「停止收集與傳送」，立即停止監聽、重連及排程，保留設定及待傳資料；已開始的傳送可能完成。重新開啟 App 點「啟用收集與傳送」即可恢復。點右上角「關閉」僅離開畫面，不停止背景服務。

升級請直接覆蓋安裝相同簽章的正式 APK，不需解除安裝。原有 GAS 設定及待傳資料會保留；如果原本使用手機直接寄信，會自動改為本機暫存，請手動設定 GAS。

## 專案結構

- [android/](android/)：Android 原生 App、Gradle、Java 單元測試。
- [gas/](gas/)：Apps Script 接收端（Drive／Email）、設定範本、離線測試。
- [GitHub Actions](https://github.com/AeolusWei/LINE-Message-Collector/actions)：自動測試及 Android 建置。

## 隱私、安全及限制

本工具僅蒐集手機已收到的 LINE 通知，不是完整聊天備份。只保存白名單的訊息正文；圖片或貼圖可能只有通知文字。只處理自己有權蒐集及分享的資料。TOKEN 僅填在自己的手機及 GAS 指令碼屬性，請勿提交設定、私鑰、LINE 訊息或含敏感資訊的 LOG。
