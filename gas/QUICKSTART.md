# GAS 零基礎圖文教學

GAS 是 Google Apps Script。你會用自己的 Google 帳號建立接收服務。手機把 JSONL 批次送到 GAS，再由 GAS 寄信（給 AI 或自己）、存入 Google Drive，或兩者一起。

不需要租伺服器、不需要 Android Studio、手機 Gmail API OAuth Client ID、APK 重簽章或 Google 帳號密碼。Apps Script / Gmail 有 Google 使用配額。

以下建議用電腦瀏覽器操作。教學圖片為操作示意，實際 Google 介面依語言與版本可能不同。

## 1. 選一種模式

| 你想做的事 | 模式 | 資訊清單範本 |
|---|---|---|
| AI 有信箱，直接收附件 | 只寄 Email（最少設定） | [Email-only](appsscript.email-only.json) |
| AI 要讀 Drive 資料夾 | 只存 Drive | [Drive-only](appsscript.drive-only.json) |
| 兩種都要 | Drive + Email | [兩者並行](appsscript.json) |

只寄 Email 可完全跳過 Drive 資料夾與定期整理/清理。若想選 Drive，先完成第 2 步；Email-only 直接到第 3 步。

## 2. 只有 Drive 模式需要：建立資料夾

在 [Google Drive](https://drive.google.com/) 的「我的雲端硬碟」中建立兩個獨立資料夾（彼此不包含）：
- LINECollector-Raw：原始批次、封存與 LOG，自己使用，不分享。
- LINECollector-Reader：每日及最新聊天室檔案，可日後分享給特定的 AI 或使用者。

逐一開啟資料夾，從瀏覽器網址 `https://drive.google.com/drive/folders/資料夾ID` 複製最後的 ID（不含 ? 後的查詢參數）。記下 Raw 的 ID 為 FOLDER_ID，Reader 的 ID 為 AI_FOLDER_ID。**不要填整個網址。**

![Drive 資料夾及 ID 示意](images/gas-drive.png)

## 3. 新建指令碼並貼上程式

![建立專案與資訊清單示意](images/gas-project.png)

1. 登入自己的 Google 帳號，開啟 [script.new](https://script.new/)。
2. 將「未命名的專案」改名為 LINECollector Server。
3. 開啟本專案的 [Code.gs](Code.gs)。在 GitHub 的檔案頁按 Raw 或 Copy raw file，取得完整程式內容（不要只複製範例或 GitHub 頁面文字）。
4. 回到 Apps Script 左側「編輯器」，選現有的 Code.gs（中文可能叫程式碼.gs）。選取原有的全部內容、刪除並貼上剛剛複製的完整 Code.gs。按儲存（Ctrl+S）。
5. 左側齒輪「專案設定」→ 勾選「在編輯器中顯示 appsscript.json 資訊清單檔案」。
6. 回左側「編輯器」，選 `appsscript.json`。從第 1 步選的範本取得 Raw 完整內容，把原本的全部內容替換掉，再儲存。檔名仍是 appsscript.json，不需新增另一個 JSON 檔案。
7. 若使用 Email：左側「服務」應列出 Gmail。若未顯示，按服務旁的「＋」，選 Gmail API、版本 v1、識別名稱 Gmail，加入。使用 Apps Script 自動建立的預設 Cloud 專案即可，不必自己建立 Cloud 專案。若使用自訂 Cloud 專案，需在該專案啟用 Gmail API。

## 4. 設定指令碼屬性（Script properties）

![指令碼屬性操作示意](images/gas-properties.png)

1. 左側齒輪「專案設定」→ 往下捲到「指令碼屬性」區域。
2. 點「新增指令碼屬性」。每一列左邊是名稱，右邊是值；新增多列後按「儲存指令碼屬性」。
3. 用密碼管理員產生至少 32 個字元的高強度隨機密碼當作 UPLOAD_TOKEN（建議英數混合，長度 32–64）；這是你自訂的專用密鑰，不是 Gmail 密碼。在安全地方留存，手機稍後填相同值。

依模式新增以下項目，**沒有寫出的項目留空、不用建立**。表格右側的說明需換成自己實際的資料，不要照抄示例文字。

| 名稱 | Email-only | Drive-only | 兩者並行 |
|---|---|---|---|
| UPLOAD_TOKEN | 自己的隨機密鑰 | 自己的隨機密鑰 | 自己的隨機密鑰 |
| SAVE_TO_DRIVE | false | 不用新增 | 不用新增 |
| SEND_EMAIL | true | 不用新增 | true |
| EMAIL_TO | 實際收件地址 | 不用新增 | 實際收件地址 |
| FOLDER_ID | 不用新增 | Raw ID | Raw ID |
| AI_FOLDER_ID | 不用新增 | Reader ID | Reader ID |

EMAIL_TO 是收件信箱，可以填自己的或經授權的 AI 信箱，只填一個。true/false 要小寫，不要加引號。請檢查沒有前後空格，屬性名稱完全一致。其他設定可採用預設值，[完整參數表](README.md) 可供進階調整。

## 5. 跑一次授權及測試

![執行函式與測試示意](images/gas-test.png)

1. 回 Apps Script 編輯器，在上方「執行」旁的函式下拉選單選測試函式。
2. 使用 Email：選 `testEmail` →「執行」。第一次會要求授權，選建立專案的 Google 帳號、確認授權內容。若出現未驗證提示，只有在確認自己建立的專案及可信任程式碼時，才依 Google 的進階選項完成授權（若帳號政策禁止，請勿繞過）。核准必要權限後重跑 testEmail。
3. 確認執行紀錄完成、收件信箱收到測試信，附件內是虛構 JSONL 資料；Gmail 寄件備份也可查到。若顯示 Gmail is not defined，回第 3 步檢查 Gmail 服務。
4. 使用 Drive：選 `mergeNow` →「執行」，完成 Drive 授權，檢查兩個資料夾內出現程式管理的目錄及索引；再選 `installMergeTrigger` →「執行」，安裝每 30 分鐘的整理排程。左側「觸發條件」可確認已建立。若雙模式，兩套測試都做。

Email 是收到手機的批次即寄信，不需要另外設定寄送排程。Drive 整理與清理是 GAS 自己的排程。

## 6. 部署成手機可以連線的 Web App

![部署與確認網址示意](images/gas-deploy.png)

1. 右上角點「部署」→「新增部署作業」→ 類型齒輪選「網頁應用程式」。
2. 說明可填 LINECollector；執行身分選「我」（部署者自己的帳號）；存取權選「任何人」（包含未登入 Google 的使用者，而不是僅 Google 帳號使用者）。手機 HTTP 請求沒有 Google 登入，所以必須允許匿名存取；真正的上傳需通過自訂 TOKEN 驗證。
3. 點「部署」並依提示授權。若公司帳號不提供該存取選項，請不要規避組織政策。
4. 複製「網頁應用程式網址」，格式是 `https://script.google.com/macros/s/部署ID/exec`，勿使用編輯器網址或 /dev。
5. 把網址貼到無痕瀏覽器開啟。應顯示 JSON，`status` 是 READY；`mode` 是 EMAIL、DRIVE 或 DRIVE_AND_EMAIL，與你選的模式一致。這只驗證基本設定，權限與投遞結果仍以第 5 步以及手機實際傳送為準。

**安全提醒**：只提供部署網址和 TOKEN 給自己的手機；不要公開 TOKEN 或寄件／收件資訊。若 TOKEN 外洩，立即修改 GAS 與手機的 TOKEN。接收端不接受外部請求指定收件者。

## 7. 手機填入相同設定並驗證

回 [手機安裝教學](../docs/QUICKSTART.md)，完成通知存取與聊天室白名單。打開收集器 → 傳送設定 → Google Apps Script，填入 /exec 網址及第 4 步的 UPLOAD_TOKEN，設定分鐘間隔並儲存。Documents 不需要授權。

等待白名單的新 LINE 通知及上傳時刻。主畫面最後成功上傳有更新之後，檢查：
- Email：收到主旨帶 [LINECollector]、附件 .jsonl 的信件。
- Drive：Raw/inbox 收到批次，整理後移至 Raw/archive；Reader/daily 及 latest 出現對應聊天室檔案。可執行 mergeNow 立即整理一次。

### 交給 AI 整理

完成上傳驗證後，複製適用的 **[Email 版 AI 提示詞](../docs/AI_PROMPT_EMAIL.md)** 或 **[Google Drive 版 AI 提示詞](../docs/AI_PROMPT_DRIVE.md)**，讓 AI Agent 建立普通腳本先解析 JSONL、去重及產生精簡逐字稿，再整理重要訊息。此方式不必每次將全部 JSONL 欄位交給 AI；不用變更 GAS 程式碼。

## 8. 選用：Drive 自動清理

只有 Drive 模式才需要。預設不自動清理，建議先操作並看清範圍：
1. 執行 `previewCleanup`，查看執行紀錄中預計清理的內容。
2. 設定指令碼屬性 CLEANUP_ENABLED=true；預設 Archive / Daily / LOG 分別保留 7 / 30 / 7 天，可新增 ARCHIVE_KEEP_DAYS、DAILY_KEEP_DAYS、LOG_KEEP_DAYS 覆寫，0 表示該類不清理。
3. 確認後執行 `cleanupNow`（將過期受管理項目移到垃圾桶），再執行 `installCleanupTrigger` 安裝每日清理。不要把自己的其他檔案放進程式管理的目錄。
4. 如需修改排程頻率，調整屬性後重新執行相應的 install 函式。停止清理則設 CLEANUP_ENABLED=false 並執行 removeCleanupTrigger。

## 9. 日後更新或排錯

- 只修改指令碼屬性（例如 EMAIL_TO 或保留天數），儲存後下次執行採用新值，通常不用重新部署。已建立的觸發器頻率須重新安裝才會改變。
- 修改程式或資訊清單：儲存並重新授權必要權限，部署 → 管理部署作業 → 編輯既有部署 → 選「新版本」→ 部署。使用原 /exec 網址，不用重新填手機設定。
- `CONFIG_REQUIRED`：按第 4 步模式核對參數；`DISABLED`：核對 UPLOAD_ENABLED；Unauthorized：核對相同 TOKEN 及部署存取權。
- 不懂 JSONL：它不是一般 JSON 陣列，每一行都是獨立 JSON 物件；交給 AI 時可請它逐行讀取、依 `chatId + messageId` 去重，再依 `timestamp` 排序，區分聊天室及發訊者。

[完整 GAS 設定與進階參數](README.md) · [手機教學](../docs/QUICKSTART.md) · [回首頁](../README.md)

官方參考：[Web App 部署](https://developers.google.com/apps-script/guides/web)、[指令碼屬性](https://developers.google.com/apps-script/guides/properties)、[進階服務](https://developers.google.com/apps-script/guides/services/advanced)。
