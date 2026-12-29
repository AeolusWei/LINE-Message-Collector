# Google Apps Script（GAS）接收端 1.1.1

適用於 Android **1.1.1 APK**，不必重新簽章或建立 Android OAuth 用戶端。手機仍選「GAS」，將 JSONL 批次 POST 至你自己的 Apps Script Web App。GAS 可存 Drive、用你的 Gmail 寄送 JSONL 附件，或兩者同時執行。

第一次使用建議先依照 **[GAS 零基礎圖文教學](QUICKSTART.md)** 逐步建置。

## 1. 選擇傳送模式

| 模式 | 必填指令碼屬性 | 授權設定範本 |
|---|---|---|
| 只存 Drive（預設） | `UPLOAD_TOKEN`、`FOLDER_ID`、`AI_FOLDER_ID` | [appsscript.drive-only.json](appsscript.drive-only.json) |
| 只寄 Email（無 Drive 文件） | `UPLOAD_TOKEN`、`SAVE_TO_DRIVE=false`、`SEND_EMAIL=true`、`EMAIL_TO` | [appsscript.email-only.json](appsscript.email-only.json) |
| Drive + Email | `UPLOAD_TOKEN`、`FOLDER_ID`、`AI_FOLDER_ID`、`SEND_EMAIL=true`、`EMAIL_TO` | [appsscript.json](appsscript.json) |

若有 Drive 模式，於 [Google Drive](https://drive.google.com/) 建立兩個**互不隸屬、彼此不巢狀**的資料夾，例如 LINECollector-Raw（私人原始資料，不分享）與 LINECollector-Reader（整理後的資料，可選擇分享給指定 AI／使用者）。

分別開啟資料夾，從網址 `https://drive.google.com/drive/folders/資料夾ID` 複製最後的資料夾 ID。GAS 自行建立下層目錄。Email-only 跳過此步。

## 2. 建立／更新 Apps Script 專案

1. 前往 [script.google.com](https://script.google.com/) → 新增專案（或 [script.new](https://script.new/)），命名 LINECollector Server。
2. 把 [Code.gs](Code.gs) 的全部內容貼入 Code.gs 並儲存。
3. 左側齒輪「專案設定」勾選「在編輯器中顯示 appsscript.json 資訊清單檔案」。返回編輯器，依第 1 節選擇對應範本，將其完整內容貼入名稱為 **appsscript.json** 的資訊清單檔並儲存。如需其他時區，同時調整 manifest 內 `timeZone` 及 Property 的 `TIME_ZONE`。
4. 需要寄信才使用含 Gmail 的範本；它已宣告 Advanced Gmail 服務。確認左側「服務」列出 Gmail；若沒有，按「＋」搜尋 Gmail API → 加入（v1、識別名稱 Gmail）。使用 GAS 自動建立的預設 Cloud 專案時，Apps Script 會啟用 API；若你自行連結標準 Cloud 專案，須在該專案啟用 Gmail API。
5. 回「專案設定」→「指令碼屬性（Script properties）」新增第 1 節的必填參數。只需新增必填項目與要覆寫的預設值；完整範本見 [properties.example.txt](properties.example.txt)。不要把真正的值寫進公開程式碼。
6. TOKEN 請使用密碼管理器產生長隨機字串，或在電腦執行 `python -c "import secrets; print(secrets.token_hex(32))"`。同一組 TOKEN 填入手機與 Script Properties，不能公開。

### 已有部署的更新方式

- 將原有指令碼屬性 `MUSE_FOLDER_ID` 改成 **`AI_FOLDER_ID`**，值維持同一個 Reader 資料夾 ID，再移除舊名稱。沒有資料搬移，也不需重建 Drive 資料夾。新程式不讀舊名稱。
- 既有 Properties 仍有效；原本明確設定為 false 的開關不會被預設值覆蓋。未設定的 UPLOAD_ENABLED、MERGE_ENABLED 現在預設 true；Email 預設關閉，清理預設關閉。
- 選擇相應 manifest，重新授權，並在「部署 → 管理部署作業」編輯既有部署、選擇新版本，保留 /exec 網址。若僅變更 Properties，通常不需重新部署，但改變權限／服務時須重新授權並部署。
- 已存 Drive 的批次不會被補寄。新批次才使用目前設定。
- 若切換到 Email-only，先由 Apps Script 的左側「觸發條件」刪除本程式的 mergeNow／cleanupNow 觸發器（保留其他觸發器），再改 manifest 與 Properties；已有 Drive 檔案不會自動刪除。

## 3. Script Properties：沒有建立就用預設值

| Property | 預設值 | 說明 |
|---|---|---|
| UPLOAD_TOKEN | 無 | 必填，至少 32 字元 |
| FOLDER_ID | 無 | 使用 Drive 時必填 |
| AI_FOLDER_ID | 無 | 使用 Drive 整理／清理時必填 |
| SAVE_TO_DRIVE | true | 保存 Raw 並支援整理到 AI folder |
| SEND_EMAIL | false | 寄送 JSONL 附件；需 Gmail 服務 |
| EMAIL_TO | 無 | SEND_EMAIL=true 時必填，一個收件信箱 |
| UPLOAD_ENABLED | true | false 暫停接收 |
| MERGE_ENABLED | true | false 不整理 Reader（Raw inbox 仍會累積） |
| TIME_ZONE | Asia/Taipei | 日期及保留天數的時區 |
| MERGE_INTERVAL_MINUTES | 30 | 允許 1、5、10、15、30 |
| LATEST_HOURS | 24 | 最近訊息視窗，1–168 |
| CLEANUP_ENABLED | false | 確認預覽後才明確啟用 |
| ARCHIVE_KEEP_DAYS | 7 | 原始批次日期目錄 |
| DAILY_KEEP_DAYS | 30 | Reader 每日聊天室 JSONL |
| LOG_KEEP_DAYS | 7 | GAS 每日執行日誌 |
| CLEANUP_HOUR | 3 | 每日清理時段，0–23 |
| EMAIL_RECEIPT_KEEP_DAYS | 7 | 寄送成功確認的保存期限，1–30 日 |
| DEBUG | false | 額外輸出計數與狀態，不含原文 |
| MAX_CONTENT_BYTES | 1048576 | 批次 UTF-8 bytes |
| MAX_CONTENT_CHARS | 200000 | 批次字元數 |
| MAX_BATCH_ROWS | 500 | 批次筆數 |
| MAX_REQUEST_BYTES | 2000000 | HTTP 請求大小 |
| LOCK_TIMEOUT_MS | 10000 | 接收鎖等待毫秒 |
| MAX_MERGE_BATCHES | 20 | 每次合併最大批次 |
| MAX_OUTPUT_BYTES | 8388608 | 單一衍生檔案最大 bytes |
| MERGE_WORK_BUDGET_MS | 180000 | 合併／清理工作時間預算 |

必填以第 1 節模式表為準。其他參數不要建立即可使用預設值；若手動設定布林值，必須是小寫 `true` 或 `false`。不要手動新增或刪除程式管理的 `EMAIL_RECEIPT_<hash>` 屬性。不允許兩個目的地都關閉；若要暫停，設定 UPLOAD_ENABLED=false。SAVE_TO_DRIVE=false 時不執行 Drive 整理、清理或寫入日誌。

## 4. 初次授權與測試

依選擇的模式，在 Apps Script 編輯器上方選函式並點執行：

- **Drive**：執行 `mergeNow`，授權自己建立的指令碼存取 Drive；Raw 建立 inbox、archive，AI folder 建立 daily、latest、chatrooms.json、index.json、status.json。執行 `installMergeTrigger` 安裝每 30 分鐘合併。
- **Email**：執行 `testEmail`，授權寄送及辨識自己的 Gmail 帳號。這只寄送一封含虛構 JSONL 資料的測試信至 EMAIL_TO，請確認受信任的收件信箱及 Gmail 寄件備份。不需要 OAuth client ID、Android 簽章或 Gmail 密碼。Email 在每次手機 POST 時直接轉送，不需寄信排程。
- **兩者皆用**：兩個測試都做。Drive 模式後續可依第 7 節啟用清理。

每位使用者自行建立 GAS，僅授權自己的指令碼；不是授權維護者的專案。若 Google Workspace 政策限制存取或授權，不要繞過管理員限制。

## 5. 正式部署 Web App

1. 右上角「部署」→「新增部署作業」，類型選「網頁應用程式（Web app）」。
2. 執行身分選「我（Me）」，因此用部署者本人的 Google 帳號寫入 Drive 或寄信。
3. 存取權選可讓未登入 Google 的手機 HTTP 請求存取的 **任何人（Anyone）**。不要選僅自己或僅登入帳號的使用者。若組織政策不提供此選項，請勿繞過限制。
4. 按部署並完成 Google 授權，複製網址 `https://script.google.com/macros/s/DEPLOYMENT_ID/exec`；不可使用 /dev 或編輯器網址。
5. 無痕視窗開啟 /exec，正常回傳 JSON 且 status 為 READY。GET 同時顯示目前設定的 `mode`：`DRIVE`（只存 Drive）、`EMAIL`（只寄 Email）、`DRIVE_AND_EMAIL`（兩者）、`NONE`（兩者皆停用，須修正設定）；即使 status 為 DISABLED 或 CONFIG_REQUIRED，仍能看到設定模式。GET 只檢查基本設定，不會驗證 Drive 權限或 Gmail 授權，也不顯示 TOKEN、收件地址、資料。

POST 必須包含正確 TOKEN，檔名、JSONL 和資料量經驗證後才會處理。收件者只由 Script Properties 決定，外部 POST 無法指定收件人。請勿將部署網址與 TOKEN 交給不可信任的人。

## 6. 手機設定與傳送

1. 安裝 [官方 APK](https://github.com/AeolusWei/LINE-Message-Collector/releases/latest)，授權 Android 通知存取。Documents/LINECollector 診斷副本授權為選用，不影響收集與傳送。詳見 [手機圖文教學](../docs/QUICKSTART.md)。
2. 點「啟用收集與傳送」並確認，等待 LINE 通知自動登錄聊天室；再開啟設定勾選聊天室白名單。
3. 「傳送設定」選 **Google Apps Script**，填 /exec 網址、相同 TOKEN、傳送間隔。儲存並關閉，等待白名單訊息及排程。
4. Drive 模式：Raw inbox 出現批次；執行 mergeNow 或等待排程，移入 archive/日期並產生 Reader 資料。只把 Reader 分享給經授權的指定帳號。
5. Email 模式：收件端收到原始 UTF-8 JSONL 附件，部署者的 Gmail 也有寄件紀錄；若寄給同一 Gmail 帳號，通常是同一信件的 Inbox／Sent 標籤。Email-only 不將原始訊息或日誌寫入 Drive，只在 Script Properties 暫存小型批次成功確認資訊。

### 傳送成功及重試

- 僅在所有選定目的地完成後回傳成功，原本 Android 失敗保留、下次重試機制不變。
- Drive + Email 模式先寄信並記錄確認，再建立 Raw 檔。若 Drive 階段失敗，重試以寄信確認資訊避免重寄；已有 Raw 檔的同內容批次不補寄。若寄信失敗，手機保留批次，兩條路均等待後續重試。
- Email 確認資訊只記錄批次名稱 SHA-256、內容 SHA-256、時間及 Gmail 訊息 ID（不保存訊息、帳號或收件人）。在後續寄送時自動淘汰過期／最舊記錄，最多保留 1,000 筆。
- Gmail 已收下信件但 GAS 在寫確認前中斷、確認已到期或手動刪除時，仍可能重寄；收件端應按 `chatId + messageId` 去重。Gmail 接受寄送不等於保證收件端已投遞。Google 配額、網路或權限錯誤可能延後傳送。
- 首次開啟 EMAIL 不會補寄 Drive 已確認批次；變更收件地址不會使成功批次重寄。若有待傳批次，先確認收件者或停止手機，避免誤將既有待傳訊息轉給新收件者。

## 7. Drive 自動清理（只在 Drive 模式使用）

1. 首次保留 CLEANUP_ENABLED=false。執行 `previewCleanup`，只讀取將清理的項目。
2. 確認範圍，設定 CLEANUP_ENABLED=true，再執行 `cleanupNow` 測試（過期受管理檔案移到垃圾桶，不永久刪除）。
3. 執行 `installCleanupTrigger` 安裝每日清理（預設凌晨約 3–4 點）；或在合併與清理均啟用時，執行 `installTriggers` 同時安裝兩者。
4. 停止清理：CLEANUP_ENABLED=false，執行 `removeCleanupTrigger`。停止合併：MERGE_ENABLED=false，執行 `removeMergeTrigger`。

Archive、Daily、LOG 分別預設 7、30、7 天，包含當日。保留天數範圍 0–3650，0 表示該類不清理。過期日期不重新加入 Daily；Raw inbox 及非管理檔案不清理，Latest 依剩餘 Daily 重新發布。請勿把其他自己的文件放進本程式管理的日期資料夾。Gmail 信件由使用者自行維護，不清除任何信件。

## 8. Drive 結構及 AI 讀取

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

每行獨立 JSON 物件，UTF-8；使用 chatId + messageId 去重，以 timestamp（Unix 毫秒）排序。Latest 取最近 LATEST_HOURS 的資料，Daily 依 TIME_ZONE 分日期。可先讀 index.json 找各聊天室檔案。原始批次只有在 Reader 發布成功後才封存；同名同內容重試不重複存檔。同名內容衝突會拒絕。若保留期過後重送舊批次，仍須以訊息鍵去重。如需修復 Reader 索引，在確認資料後執行 `rebuildAiIndex`。

### 給 AI 的通用提示詞

依實際傳送模式使用 [Email 版提示詞](../docs/AI_PROMPT_EMAIL.md) 或 [Google Drive 版提示詞](../docs/AI_PROMPT_DRIVE.md)，先由腳本進行增量解析、雜湊／訊息鍵去重及近 48 小時逐字稿，再交給 AI 整理。Drive 版優先用 Reader 的 Daily 與 index，Latest 依設定可能只有 24 小時；不需提供 Raw 資料夾或寫入權限。Email 版的信件清理為選用、預設關閉。

## 9. 問題排查

| 現象 | 檢查 |
|---|---|
| /exec 返回 CONFIG_REQUIRED | 依模式表核對必要屬性；原 MUSE_FOLDER_ID 已改 AI_FOLDER_ID |
| DISABLED | UPLOAD_ENABLED=true |
| 手機 Unauthorized／GAS 未確認批次 | TOKEN、/exec URL、部署權限、GAS 執行紀錄 |
| Upload failed (email) | SEND_EMAIL、EMAIL_TO、Gmail 服務、manifest 寄信及身分權限；執行 testEmail |
| Upload failed (email_receipt) | Script Properties 配額或異常；確認 Gmail 寄件備份後再重試 |
| inbox 有檔案、Reader 未更新 | MERGE_ENABLED、mergeNow 觸發器、資料夾權限 |
| 清理未生效 | previewCleanup、CLEANUP_ENABLED、cleanupNow 觸發器 |
| Google 配額、網路錯誤 | 未確認批次保留在手機，下次重試；查閱 Apps Script 執行紀錄 |

請僅蒐集自己有權處理的 LINE 通知，並把附件傳給經授權的可信任收件者。Email 模式使用 send-only Gmail 權限（及辨識部署者 Gmail 地址），不讀取或刪除信件；Drive 模式需要 Drive 權限，使用專用資料夾。指令碼屬性、Token、LOG 及收件地址不得提交公開 GitHub。

## 開發與測試

```sh
cd gas
node --check < Code.gs
node tests/server.test.js
```

離線測試使用模擬 Drive、Gmail、Properties、HTTP、觸發器及 ScriptLock，不讀取真實資料、不寄出真實信件、不部署 Web App、不刪除真實文件。安裝者應實際執行 testEmail 並測試手機上傳。

官方參考：[Web apps](https://developers.google.com/apps-script/guides/web)、[Script Properties](https://developers.google.com/apps-script/guides/properties)、[Apps Script Advanced Gmail](https://developers.google.com/apps-script/advanced/gmail)、[限定 OAuth scopes](https://developers.google.com/apps-script/concepts/scopes)、[Gmail Send](https://developers.google.com/workspace/gmail/api/reference/rest/v1/users.messages/send)。

[返回專案首頁](../README.md)
