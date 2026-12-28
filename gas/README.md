# Google Apps Script（GAS）接收端設定

GAS 是 LINE 訊息收集器可選的傳送方式。Android 定時將 JSONL 批次 POST 到你自己的 Apps Script Web App，GAS 將原始批次存入私人 Drive，定時合併為按聊天室與日期分類的 JSONL，供指定的 AI 或使用者唯讀存取。不需 Gmail API。

## 1. 建立 Google Drive 資料夾

在 [Google Drive](https://drive.google.com/) 建立兩個**互不隸屬、彼此不巢狀**的資料夾，例如：

- LINECollector-Raw：私人原始資料（不分享）。
- LINECollector-Reader：整理後的資料（可選擇分享給經授權的 AI／使用者，給予檢視者即可）。

分別開啟資料夾，從網址 `https://drive.google.com/drive/folders/資料夾ID` 複製最後的資料夾 ID。GAS 會自行建立下層目錄，不需手動建立或分享 Raw。

## 2. 建立 Apps Script 專案

1. 前往 [script.google.com](https://script.google.com/) → 新增專案（或 [script.new](https://script.new/)）。
2. 將專案命名為 LINECollector Server。
3. 打開專案中的 Code.gs，刪除預設範例函式，將本 repo 的 [Code.gs](Code.gs) **全部內容**貼進去並儲存。
4. 左側齒輪「專案設定」的時區設 Asia/Taipei 或你所需的時區。
5. 在同頁「指令碼屬性（Script properties）」選新增，逐筆輸入下表的屬性名稱與值。完整範本見 [properties.example.txt](properties.example.txt)，不要將實際值寫入程式碼或提交 GitHub。

| Property | 設定值 |
|---|---|
| FOLDER_ID | Raw 資料夾 ID |
| MUSE_FOLDER_ID | Reader 資料夾 ID（不限定 AI 品牌） |
| UPLOAD_TOKEN | 你自行產生的至少 32 字元隨機密鑰 |
| UPLOAD_ENABLED | true |
| MERGE_ENABLED | true |
| TIME_ZONE | Asia/Taipei |
| MERGE_INTERVAL_MINUTES | 30 |
| LATEST_HOURS | 24 |
| CLEANUP_ENABLED | false |
| ARCHIVE_KEEP_DAYS | 7 |
| DAILY_KEEP_DAYS | 30 |
| LOG_KEEP_DAYS | 7 |
| CLEANUP_HOUR | 3 |

TOKEN 請使用密碼管理器產生長隨機字串，或在自己電腦執行 `python -c "import secrets; print(secrets.token_hex(32))"`。將同一組 TOKEN 填入手機及 Script properties。不使用 Google 密碼、OAuth client secret 或任何公開範例密鑰。

## 3. 初次授權與建立資料結構

在 Apps Script 編輯器上方的函式選擇器選 `mergeNow`，按「執行」。依 Google 畫面授權自己建立的指令碼存取 Drive。若有 Workspace 管理員限制，請遵循管理員政策。

執行完成後，Raw 應建立 inbox、archive（有作業紀錄後建立 logs），Reader 應建立 daily、latest、chatrooms.json、index.json、status.json。在執行紀錄確認沒有錯誤。

接著執行 `installMergeTrigger`。此函式安裝每 30 分鐘一次的合併工作；可在左側「觸發條件」確認 mergeNow。允許間隔為 1、5、10、15、30 分鐘。Apps Script 時間觸發器並非精準分秒。

## 4. 部署 Web App

1. 點右上角「部署」→「新增部署作業」。
2. 類型選「網頁應用程式（Web app）」。
3. 執行身分選「我（Me）」。
4. 存取權選可讓未登入 Google 的手機 HTTP 請求存取的 **任何人（Anyone）**。不要選僅自己或僅登入帳號的使用者。若組織政策不提供此選項，請勿繞過限制。
5. 按部署，完成需要的 Google 授權。
6. 複製正式 Web App 網址，格式為 `https://script.google.com/macros/s/DEPLOYMENT_ID/exec`。不可使用 /dev 或編輯器網址。
7. 可用無痕視窗開啟 /exec 檢查。正常會回傳 JSON 且 status 為 READY。GET 只回傳服務狀態，不會顯示 TOKEN 或資料。

Web App 雖可被呼叫，但 POST 必須提供正確 UPLOAD_TOKEN 才能寫入，且會驗證檔名、JSONL 格式與資料量。不要把部署網址與 TOKEN 交給不受信任的人。

## 5. 手機設定與測試

1. 安裝 [LINECollector](https://github.com/AeolusWei/LINE-Message-Collector/releases/tag/v1.0.0)，開啟設定，完成 Android 通知存取權及 Documents/LINECollector 資料夾授權。
2. 勾選啟用收集並儲存，等待 LINE 通知自動登錄聊天室；重新開啟設定勾選需要的聊天室白名單。
3. 傳送方式選 GAS，填寫剛才的 /exec 網址與完全相同的 TOKEN。
4. 設定傳送間隔，儲存並關閉。等候一則白名單內的通知及下次傳送排程。
5. 確認 App 顯示最後成功傳送，Raw 的 inbox 出現 LINE_BATCH 檔案。手動執行 mergeNow，或等待自動排程：原始檔移入 archive/日期，Reader 產生 daily、latest 與 index 等。
6. 如需 AI 讀取資料，只分享 Reader 根資料夾給指定且可信任的帳號。不要設為公開連結，不要分享 Raw 或 TOKEN。

## 6. 自動清理

首次先保留 CLEANUP_ENABLED=false。確認接收及合併正常後：

1. 執行 `previewCleanup`，只讀取資料並顯示將清理的項目。
2. 確認預覽範圍符合需求，將 CLEANUP_ENABLED 改為 true。
3. 如要立即測試，執行 `cleanupNow`。過期的受管理檔案會移至垃圾桶，不會永久清除。
4. 執行 `installCleanupTrigger` 安裝每日清理（預設約凌晨 3–4 點），或執行 `installTriggers` 同時安排 merge 與 cleanup。
5. 如需停止清理，把 CLEANUP_ENABLED 改回 false 並執行 `removeCleanupTrigger`。如需停止合併，把 MERGE_ENABLED 改回 false 並執行 `removeMergeTrigger`。UPLOAD_ENABLED=false 可關閉接收。

| 設定 | 預設 | 說明 |
|---|---:|---|
| ARCHIVE_KEEP_DAYS | 7 | 原始批次日期目錄 |
| DAILY_KEEP_DAYS | 30 | 每日聊天室 JSONL |
| LOG_KEEP_DAYS | 7 | GAS 每日執行日誌 |
| CLEANUP_HOUR | 3 | 每日清理時段，0–23 |

保留天數包含當日，0 表示該類不清理，範圍 0–3650。只在明確啟用清理時執行；過期日期資料不會重新加入 Daily。Raw 的 inbox 及非管理檔案不作到期清理，Reader 的 Latest 會按照剩餘 Daily 重新發布。不要將自己的其他檔案放進本程式管理的日期資料夾。

## 7. 產出結構及讀取

```text
Raw/
  inbox/LINE_BATCH_YYYY-MM-DD_UUID.jsonl
  archive/YYYY-MM-DD/LINE_BATCH_YYYY-MM-DD_UUID.jsonl
  logs/GAS_YYYY-MM-DD.log
Reader/
  daily/LINE_YYYY-MM-DD_<chatKey>.jsonl
  latest/LINE_LATEST_<chatKey>.jsonl
  chatrooms.json
  index.json
  status.json
```

每行獨立 JSON 物件，UTF-8；使用 chatId + messageId 去重，以 timestamp（Unix 毫秒）排序。Latest 取最近 LATEST_HOURS 的資料，Daily 依 TIME_ZONE 分日期。可先讀 index.json 找各聊天室檔案。原始批次只有在 Reader 發布成功後才封存；同名同內容重試不重複存檔。同名內容衝突會留待檢查。若貯存期過後重送舊批次，仍須以訊息鍵去重。

## 8. 問題排查

| 現象 | 檢查 |
|---|---|
| /exec 返回 CONFIG_REQUIRED | FOLDER_ID、UPLOAD_TOKEN（至少 32 字元） |
| DISABLED | UPLOAD_ENABLED=true |
| 手機 Unauthorized 或 GAS 未確認批次 | TOKEN、/exec URL、部署權限、GAS 執行紀錄 |
| inbox 有檔案，Reader 沒更新 | MERGE_ENABLED、mergeNow 觸發器、兩個資料夾權限 |
| 設定完清理未生效 | previewCleanup、CLEANUP_ENABLED、cleanupNow 觸發器 |
| Google 配額或暫時錯誤 | 等待重試，檢查 Apps Script 執行紀錄；未確認批次會保留 |

修改 Code.gs 後，到「部署 → 管理部署作業」編輯現有部署並選新版本，以保留 /exec 網址。若只是更改 Script properties，通常不需重新部署。

## 開發與測試

```sh
cd gas
node --check < Code.gs
node tests/server.test.js
```

離線測試用假 Drive、HTTP、觸發器及 ScriptLock，不讀取真實資料、不部署 Web App、不移除真實文件。

官方參考：[Web apps](https://developers.google.com/apps-script/guides/web)、[Script Properties](https://developers.google.com/apps-script/guides/properties)、[Installable triggers](https://developers.google.com/apps-script/guides/triggers/installable)。

[返回專案首頁](../README.md)
