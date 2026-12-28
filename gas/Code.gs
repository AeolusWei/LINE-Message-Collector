// LINE Message Collector | Google Apps Script receiver
// HTTP JSON upload contract and Reader schema.
// See README.md before enabling cleanup. No private values in source.
const VERSION = '1.1.1';
const BATCH_RE = /^LINE_BATCH_\d{4}-\d{2}-\d{2}_[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\.jsonl$/;
const DAILY_RE = /^LINE_(\d{4}-\d{2}-\d{2})_[A-Za-z0-9_-]+\.jsonl$/;
const LOG_RE = /^GAS_(\d{4}-\d{2}-\d{2})\.log$/;
const EMAIL_RECEIPT_PREFIX = 'EMAIL_RECEIPT_';
const EMAIL_RECEIPT_LIMIT = 1000;
const DAY_RE = /^\d{4}-\d{2}-\d{2}$/;
function result(data) {
  return ContentService.createTextOutput(JSON.stringify(data)).setMimeType(ContentService.MimeType.JSON);
}
function settings_() { return PropertiesService.getScriptProperties().getProperties(); }
function int_(p,k,d,min,max) {
  const v = p[k] === undefined ? d : Number(p[k]);
  if (!Number.isInteger(v) || v < min || v > max) throw Error('Invalid property: '+k);
  return v;
}
function flag_(p,k,d) {
  const v = p[k] === undefined ? d : p[k];
  if (v !== 'true' && v !== 'false') throw Error('Invalid property: '+k);
  return v === 'true';
}
// Email and Drive are independent destinations. Only operator-controlled properties
// determine the recipient; untrusted HTTP requests cannot override this address.
function emailAddress_(s) {
  return typeof s==='string' && s.length<=254 &&
    /^[A-Za-z0-9.!#$%&'*+\/=?^_`{|}~-]+@[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?\.[A-Za-z0-9-]{2,63}$/.test(s) &&
    !s.includes('..');
}
function destinations_(p) {
  const saveToDrive=flag_(p,'SAVE_TO_DRIVE','true'),sendEmail=flag_(p,'SEND_EMAIL','false');
  const emailTo=(p.EMAIL_TO||'').trim();
  return {saveToDrive,sendEmail,emailTo};
}
function uploadConfig_() {
  const p=settings_();
  return Object.assign({folderId:(p.FOLDER_ID||'').trim(),aiId:(p.AI_FOLDER_ID||'').trim(),token:p.UPLOAD_TOKEN||'',
    enabled:flag_(p,'UPLOAD_ENABLED','true'),mergeEnabled:flag_(p,'MERGE_ENABLED','true'),cleanupEnabled:flag_(p,'CLEANUP_ENABLED','false'),debug:flag_(p,'DEBUG','false'),
    emailReceiptKeepDays:int_(p,'EMAIL_RECEIPT_KEEP_DAYS',7,1,30),
    zone:(p.TIME_ZONE||'Asia/Taipei').trim(),
    maxBytes:int_(p,'MAX_CONTENT_BYTES',1048576,1,5000000),
    maxChars:int_(p,'MAX_CONTENT_CHARS',200000,1,1000000),
    maxRows:int_(p,'MAX_BATCH_ROWS',500,1,10000),
    maxRequestBytes:int_(p,'MAX_REQUEST_BYTES',2000000,1,10000000),
    lockTimeout:int_(p,'LOCK_TIMEOUT_MS',10000,1,30000)},destinations_(p));
}
function mergeConfig_() {
  const p=settings_();
  const saveToDrive=flag_(p,'SAVE_TO_DRIVE','true');
  const c={rootId:(p.FOLDER_ID||'').trim(),aiId:(p.AI_FOLDER_ID||'').trim(),saveToDrive,
    enabled:saveToDrive&&flag_(p,'MERGE_ENABLED','true'),zone:(p.TIME_ZONE||'Asia/Taipei').trim(),
    latestHours:int_(p,'LATEST_HOURS',24,1,168),
    maxBatches:int_(p,'MAX_MERGE_BATCHES',20,1,200),
    maxOutputBytes:int_(p,'MAX_OUTPUT_BYTES',8388608,1024,9000000),
    maxRunMs:int_(p,'MERGE_WORK_BUDGET_MS',180000,10000,240000),
    interval:int_(p,'MERGE_INTERVAL_MINUTES',30,1,30),
    cleanupEnabled:saveToDrive&&flag_(p,'CLEANUP_ENABLED','false'),
    dailyKeepDays:int_(p,'DAILY_KEEP_DAYS',30,0,3650)};
  if (![1,5,10,15,30].includes(c.interval)) throw Error('Invalid property: MERGE_INTERVAL_MINUTES');
  Utilities.formatDate(new Date(),c.zone,'yyyy-MM-dd');
  return c;
}
function cleanupConfig_() {
  const p=settings_(), c=mergeConfig_();
  c.archiveKeepDays=int_(p,'ARCHIVE_KEEP_DAYS',7,0,3650);
  c.logKeepDays=int_(p,'LOG_KEEP_DAYS',7,0,3650);
  c.cleanupHour=int_(p,'CLEANUP_HOUR',3,0,23);
  return c;
}
function bytes_(s) { return Utilities.newBlob(s,'text/plain').getBytes().length; }
function hash_(s) {
  return Utilities.computeDigest(Utilities.DigestAlgorithm.SHA_256,s,Utilities.Charset.UTF_8)
    .map(b=>('0'+((b+256)%256).toString(16)).slice(-2)).join('');
}
function day_(ms,zone) { return Utilities.formatDate(new Date(ms),zone,'yyyy-MM-dd'); }
function validDay_(date) {
  if(!DAY_RE.test(date))return false;
  const d=new Date(date+'T00:00:00.000Z');
  return Number.isFinite(d.getTime())&&d.toISOString().slice(0,10)===date;
}
// Calendar dates (today counts as day 1); DST cannot shift the cutoff.
function cutoffDay_(now,zone,keep) {
  if(!keep)return null;
  const d=new Date(day_(now,zone)+'T00:00:00.000Z');
  d.setUTCDate(d.getUTCDate()-keep+1);
  return d.toISOString().slice(0,10);
}
function expiredDay_(date,cutoff){return !!cutoff&&validDay_(date)&&date<cutoff;}
function batchDay_(name){
  if(!BATCH_RE.test(name))return null;
  const date=name.slice(11,21);
  return validDay_(date)?date:null;
}
function text_(f) { return f.getBlob().getDataAsString('UTF-8'); }
function single_(it, label) {
  if(!it.hasNext()) return null;
  const f=it.next();
  if(it.hasNext()) throw Error('Duplicate managed name: '+label);
  return f;
}
function sub_(folder,name) {
  return single_(folder.getFoldersByName(name),name)||folder.createFolder(name);
}
// Only the date encoded in the batch filename determines its archive folder.
// Check both the archive root and the date directory for existing batches.
function archiveDateFolder_(archive,name,create) {
  const date=batchDay_(name);
  if(!date)throw Error('Invalid batch date');
  const f=single_(archive.getFoldersByName(date),'archive/'+date);
  return f||(create?archive.createFolder(date):null);
}
function archiveMatches_(archive,name) {
  const matches=[];
  const folders=[archive]; const dateFolder=archiveDateFolder_(archive,name,false);
  if(dateFolder)folders.push(dateFolder);
  for(const folder of folders) {
    const it=folder.getFilesByName(name);while(it.hasNext())matches.push(it.next());
  }
  return matches;
}
// Called under ScriptLock. Best-effort private daily operational log.
// No request body, token, URL, chat ID or message text is written.
function privateLog_(root,zone,event,data){
  try {
    const folder=sub_(root,'logs'),now=new Date(),name='GAS_'+day_(now.getTime(),zone)+'.log';
    const entry=Utilities.formatDate(now,zone,'yyyy-MM-dd HH:mm:ss')+' '+event+' '+JSON.stringify(data)+'\n';
    const f=single_(folder.getFilesByName(name),name);
    if(f)f.setContent(text_(f)+entry);else folder.createFile(name,entry,MimeType.PLAIN_TEXT);
  }catch(_){console.warn('Private daily log unavailable');}
}
function ancestor_(ancestor,folder) {
  const target=ancestor.getId(), queue=[folder], seen=new Set();
  while(queue.length) {
    const f=queue.pop(), id=f.getId();
    if(id===target) return true;
    if(seen.has(id)) continue;
    seen.add(id);
    const it=f.getParents(); while(it.hasNext()) queue.push(it.next());
  }
  return false;
}
function outputFolders_(c,create) {
  if(!c.rootId||!c.aiId) throw Error('FOLDER_ID and AI_FOLDER_ID are required');
  const root=DriveApp.getFolderById(c.rootId), ai=DriveApp.getFolderById(c.aiId);
  if(ancestor_(root,ai)||ancestor_(ai,root)) throw Error('Raw and AI folders must be separate, not nested');
  const get=(folder,name)=>create===false?single_(folder.getFoldersByName(name),name):sub_(folder,name);
  return {root,ai,inbox:get(root,'inbox'),archive:get(root,'archive'),daily:get(ai,'daily'),latest:get(ai,'latest')};
}
function parseRows_(content,maxRows,requireTimestamp) {
  if(typeof content!=='string'||!content.endsWith('\n')) throw Error('Invalid content');
  const lines=content.slice(0,-1).split('\n');
  if(!lines.length||lines.length>maxRows) throw Error('Invalid row count');
  return lines.map(line=>{
    let r; try {r=JSON.parse(line);} catch(_) {throw Error('Invalid row JSON');}
    if(!r||typeof r.chatId!=='string'||!r.chatId.trim()||r.chatId.length>256||
       typeof r.messageId!=='string'||!/^\d+$/.test(r.messageId)||typeof r.text!=='string') throw Error('Invalid row');
    if(requireTimestamp && (!Number.isSafeInteger(r.timestamp)||r.timestamp<=0||r.timestamp>8640000000000000)) throw Error('Invalid row');
    return r;
  });
}
function configProblem_(c) {
  if(c.token.length<32) return 'UPLOAD_TOKEN';
  if(!c.saveToDrive&&!c.sendEmail) return 'SAVE_TO_DRIVE or SEND_EMAIL';
  if(c.saveToDrive&&(!c.folderId||((c.mergeEnabled||c.cleanupEnabled)&&!c.aiId))) return 'Drive folder IDs';
  if(c.saveToDrive&&(c.mergeEnabled||c.cleanupEnabled)&&c.folderId===c.aiId) return 'Separate Drive folder IDs';
  if(c.sendEmail&&!emailAddress_(c.emailTo)) return 'EMAIL_TO';
  return null;
}
function doGet() {
  try {
    const c=uploadConfig_();
    const mode=c.saveToDrive?(c.sendEmail?'DRIVE_AND_EMAIL':'DRIVE'):(c.sendEmail?'EMAIL':'NONE');
    return result({success:true,service:'LINE Message Collector Upload Server',version:VERSION,
      mode,status:configProblem_(c)?'CONFIG_REQUIRED':c.enabled?'READY':'DISABLED'});
  } catch(_) {return result({success:false,version:VERSION,status:'CONFIG_ERROR'});}
}
// The Gmail send-only scope creates SENT mail, with the original UTF-8 JSONL
// as the attachment. Use the effective account of the owner's Web App.
function mimeB64_(s) {
  return (Utilities.base64Encode(s,Utilities.Charset.UTF_8).match(/.{1,76}/g)||[]).join('\r\n');
}
function sendBatchEmail_(name,content,rows,to) {
  if(!batchDay_(name)||!emailAddress_(to)) throw Error('Invalid email header');
  const from=Session.getEffectiveUser().getEmail();
  if(!emailAddress_(from)) throw Error('Effective Gmail account unavailable');
  const boundary='LC-'+Utilities.getUuid();
  const id=name.slice(0,-6);
  const body='LINECollector JSONL batch\nBatch: '+name+'\nMessages: '+rows.length+
    '\nChat rooms: '+new Set(rows.map(r=>r.chatId)).size+
    '\nProcess the attached JSONL; deduplicate by chatId and messageId.\n';
  const mime=[
    'From: '+from,'To: '+to,'Subject: [LINECollector] '+id,
    'Message-ID: <'+id+'@linecollector.local>','MIME-Version: 1.0',
    'Content-Type: multipart/mixed; boundary="'+boundary+'"','',
    '--'+boundary,'Content-Type: text/plain; charset=UTF-8','Content-Transfer-Encoding: base64','',
    mimeB64_(body),'--'+boundary,'Content-Type: application/octet-stream; name="'+name+'"',
    'Content-Disposition: attachment; filename="'+name+'"','Content-Transfer-Encoding: base64','',
    mimeB64_(content),'--'+boundary+'--',''
  ].join('\r\n');
  const sent=Gmail.Users.Messages.send({raw:Utilities.base64EncodeWebSafe(mime,Utilities.Charset.UTF_8).replace(/=+$/,'')},'me');
  if(!sent||typeof sent.id!=='string'||!sent.id) throw Error('Gmail did not confirm a message ID');
  return sent.id;
}
// Bounded private receipt ledger, not message storage. All access is under
// ScriptLock. No recipient, message body, or OAuth credentials are stored.
function emailReceipt_(name,content,c) {
  const store=PropertiesService.getScriptProperties(),now=Date.now();
  const key=EMAIL_RECEIPT_PREFIX+hash_(name),digest=hash_(content),cutoff=now-c.emailReceiptKeepDays*86400000;
  const all=store.getProperties(), keep=[];
  let prior=null;
  for(const k in all) {
    if(!/^EMAIL_RECEIPT_[a-f0-9]{64}$/.test(k))continue;
    const m=/^([a-f0-9]{64})\|([0-9]+)\|([A-Za-z0-9_-]+)$/.exec(all[k]);
    if(!m||Number(m[2])<cutoff){store.deleteProperty(k);continue;}
    const entry={key:k,digest:m[1],at:Number(m[2]),id:m[3]};
    if(k===key)prior=entry;
    keep.push(entry);
  }
  if(prior) {
    if(prior.digest!==digest)throw Error('Batch conflict');
    return {duplicate:true,id:prior.id,save:()=>{}};
  }
  // Bound storage and protect the Properties quota. Only expired or oldest
  // receipts are discarded, never user configuration or pending content.
  keep.sort((a,b)=>a.at-b.at);
  while(keep.length>=EMAIL_RECEIPT_LIMIT)store.deleteProperty(keep.shift().key);
  return {duplicate:false,save:id=>{
    if(!/^[A-Za-z0-9_-]+$/.test(id))throw Error('Invalid Gmail message ID');
    store.setProperty(key,digest+'|'+Date.now()+'|'+id);
  }};
}
// Manual editor-only test: uses synthetic data, does not touch Drive or receipts.
function testEmail(){
  const c=uploadConfig_();
  if(!c.sendEmail||!emailAddress_(c.emailTo))throw Error('Set SEND_EMAIL=true and EMAIL_TO first');
  const now=Date.now(),name='LINE_BATCH_'+day_(now,c.zone)+'_'+Utilities.getUuid().toLowerCase()+'.jsonl';
  const rows=[{chatId:'test_room',chatName:'Test room',chatType:'group',messageId:String(now),
    timestamp:now,text:'LINECollector GAS email test (synthetic data)'}];
  sendBatchEmail_(name,encode_(rows),rows,c.emailTo);
  console.log('Gmail test accepted; check recipient and Sent mail.');
}
// Preserve the Android request/response contract. For both destinations, send
// first and write its receipt before creating the Drive file, so a Drive
// failure can be retried without resending. Existing Drive batches are not
// retroactively emailed. Gmail acceptance vs receipt write is not atomic.
function doPost(e) {
  let c,stage='config';const started=Date.now();
  const fail=error=>result({success:false,error});
  function success(file,name,duplicate,root,content,emailId) {
    const size=file?file.getSize():bytes_(content);
    const info={duplicate,bytes:size,elapsed:Date.now()-started,stored:!!file,emailSent:!!emailId};
    if(c.debug||!root)console.log(JSON.stringify(Object.assign({event:'upload'},info)));
    if(root)privateLog_(root,c.zone,'upload',info);
    return result({success:true,duplicate,fileName:name,fileId:file?file.getId():emailId,size});
  }
  try {
    c=uploadConfig_();
    if(!c.enabled)return fail('Upload disabled');
    if(configProblem_(c))return fail('Server configuration incomplete');
    stage='request';
    if(!e||!e.postData||typeof e.postData.contents!=='string')return fail('Invalid request');
    const raw=e.postData.contents;
    if(raw.length>c.maxRequestBytes||bytes_(raw)>c.maxRequestBytes)return fail('Request too large');
    let data;try{data=JSON.parse(raw);}catch(_){return fail('Invalid JSON');}
    if(!data||typeof data!=='object'||data.token!==c.token)return fail('Unauthorized');
    stage='validation';const name=data.fileName,content=data.content;
    if(typeof name!=='string'||!batchDay_(name))return fail('Invalid filename');
    if(typeof content!=='string'||!content.endsWith('\n')||content.length>c.maxChars)return fail('Invalid content');
    if(bytes_(content)>c.maxBytes)return fail('Content too large');
    let rows;try{rows=parseRows_(content,c.maxRows,true);}catch(err){return fail(err.message);}
    stage='lock';const lock=LockService.getScriptLock();
    if(!lock.tryLock(c.lockTimeout))return fail('Server busy');
    let root,inbox,emailId=null;
    try {
      if(c.saveToDrive) {
        stage='drive';
        root=DriveApp.getFolderById(c.folderId);
        const archive=sub_(root,'archive');inbox=sub_(root,'inbox');
        const matches=[];
        for(const folder of [root,inbox]) {
          const it=folder.getFilesByName(name);while(it.hasNext())matches.push(it.next());
        }
        matches.push(...archiveMatches_(archive,name));
        if(matches.length) {
          if(matches.length!==1||text_(matches[0])!==content){privateLog_(root,c.zone,'upload_conflict',{});return fail('Batch conflict');}
          return success(matches[0],name,true,root,content,null);
        }
      }
      let duplicate=false;
      if(c.sendEmail) {
        stage='email_receipt';
        let receipt;
        try{receipt=emailReceipt_(name,content,c);}catch(err){if(err.message==='Batch conflict')return fail('Batch conflict');throw err;}
        if(receipt.duplicate){emailId=receipt.id;duplicate=true;}
        else {
          stage='email';
          emailId=sendBatchEmail_(name,content,rows,c.emailTo);
          stage='email_receipt';
          receipt.save(emailId);
        }
      }
      stage='drive';
      const file=inbox?inbox.createFile(name,content,MimeType.PLAIN_TEXT):null;
      return success(file,name,file?false:duplicate,root,content,emailId);
    }catch(err) {
      if(root)privateLog_(root,c.zone,'upload_error',{stage});
      throw err;
    }finally{lock.releaseLock();}
  }catch(_){console.error('Upload failed; stage='+stage);return fail('Upload failed ('+stage+')');}
}
// Safe filename key: known LINE IDs stay readable; all other IDs are hashed.
function chatKey_(id) { return /^[A-Za-z0-9_-]{1,128}$/.test(id)&&!id.startsWith('hash_')?id:'hash_'+hash_(id); }
function dailyName_(date,id) { return 'LINE_'+date+'_'+chatKey_(id)+'.jsonl'; }
function latestName_(id) { return 'LINE_LATEST_'+chatKey_(id)+'.jsonl'; }
function msgKey_(r) {return JSON.stringify([r.chatId,r.messageId]);}
function sortRows_(rows) {
  return rows.sort((a,b)=>a.timestamp-b.timestamp||a.messageId.length-b.messageId.length||
    (a.messageId<b.messageId?-1:a.messageId>b.messageId?1:0));
}
function dedup_(rows) {
  const map=new Map(); let duplicate=0,conflict=0;
  for(const r of rows) {
    const key=msgKey_(r);
    if(map.has(key)) {duplicate++; if(map.get(key).text!==r.text) conflict++;}
    else map.set(key,r);
  }
  return {rows:sortRows_(Array.from(map.values())),duplicate,conflict};
}
function encode_(rows) {return rows.length?rows.map(r=>JSON.stringify(r)).join('\n')+'\n':'';}
function ensureBudget_(started,c) {
  if(Date.now()-started>c.maxRunMs) throw Error('Work budget reached; raw batches retained for retry');
}
// Do not replace Drive file IDs; update existing derived files in place.
function put_(folder,name,content,c) {
  if(bytes_(content)>c.maxOutputBytes) throw Error('Output size limit: '+name);
  let f=single_(folder.getFilesByName(name),name), changed=true;
  if(!f) f=folder.createFile(name,content,MimeType.PLAIN_TEXT);
  else if(text_(f)!==content) f.setContent(content);
  else changed=false;
  return {file:f,changed};
}
function putJSON_(folder,name,obj,c) {return put_(folder,name,JSON.stringify(obj,null,2)+'\n',c);}
function readDaily_(file) {
  const content=text_(file);
  if(!content) throw Error('Unexpected empty daily file');
  return {content,rows:parseRows_(content,Number.MAX_SAFE_INTEGER,true)};
}
function checkDaily_(rows,name,c) {
  if(!rows.length) throw Error('Empty daily file');
  const first=rows[0],date=day_(first.timestamp,c.zone), id=first.chatId;
  if(dailyName_(date,id)!==name||rows.some(r=>r.chatId!==id||day_(r.timestamp,c.zone)!==date)) throw Error('Daily file date/chat mismatch; check TIME_ZONE');
  return {date,id};
}
function meta_(file,rows,content,c) {
  const info=checkDaily_(rows,file.getName(),c); sortRows_(rows);
  let name='',type='';
  for(let i=rows.length-1;i>=0;i--) {
    if(!name&&typeof rows[i].chatName==='string'&&rows[i].chatName) name=rows[i].chatName;
    if(!type&&typeof rows[i].chatType==='string'&&rows[i].chatType) type=rows[i].chatType;
    if(name&&type) break;
  }
  return {chatId:info.id,chatName:name,chatType:type||'unknown',date:info.date,
    fileName:file.getName(),fileId:file.getId(),path:'daily/'+file.getName(),
    messageCount:rows.length,firstTimestamp:rows[0].timestamp,lastTimestamp:rows[rows.length-1].timestamp,
    sha256:hash_(content)};
}
function loadIndex_(folders,c) {
  const f=single_(folders.ai.getFilesByName('index.json'),'index.json');
  if(!f) return null;
  const x=JSON.parse(text_(f));
  if(!x||x.schemaVersion!==1||!Array.isArray(x.chatrooms)||!Number.isSafeInteger(x.revision)) throw Error('Invalid index.json; use rebuildAiIndex after checking data');
  if(x.timeZone!==c.zone) throw Error('TIME_ZONE changed; do not mix dates from different time zones');
  return x;
}
// The index is a cache of derived metadata. Missing files/edits are checked
// via explicit rebuildAiIndex(); ordinary operation has a single writer.
function indexMap_(index) {
  const map=new Map();
  if(index) for(const chat of index.chatrooms) for(const d of chat.dailyFiles) map.set(d.fileName,d);
  return map;
}
function scanDaily_(folders,c,started) {
  const map=new Map(),it=folders.daily.getFiles();
  while(it.hasNext()) {
    ensureBudget_(started,c); const f=it.next(), n=f.getName(); if(!DAILY_RE.test(n)) continue;
    if(map.has(n)) throw Error('Duplicate daily filename');
    const d=readDaily_(f); map.set(n,meta_(f,d.rows,d.content,c));
  }
  return map;
}
function listPending_(folders,c) {
  const all=[]; const byName=new Set();
  for(const folder of [folders.root,folders.inbox]) {
    const it=folder.getFiles();
    while(it.hasNext()) {const f=it.next(),n=f.getName();if(!BATCH_RE.test(n))continue;
      if(byName.has(n)) throw Error('Duplicate pending batch name');byName.add(n);all.push(f);}
  }
  all.sort((a,b)=>a.getName().localeCompare(b.getName()));
  return all;
}
function status_(folders,c,data) {putJSON_(folders.ai,'status.json',Object.assign({version:VERSION,checkedAt:new Date().toISOString()},data),c);}
// Publish latest, then index last. If interrupted before publishing, unarchived
// batches will be replayed; each daily file is deduplicated again on retry.
function publish_(folders,c,map,prior,started) {
  const now=Date.now(), cutoff=now-c.latestHours*3600000;
  const firstDay=day_(cutoff,c.zone), lastDay=day_(now,c.zone), byChat=new Map();
  for(const d of map.values()) {if(!byChat.has(d.chatId))byChat.set(d.chatId,[]);byChat.get(d.chatId).push(d);}
  const chats=[]; const oldChats=new Map((prior?prior.chatrooms:[]).map(x=>[x.chatId,x]));
  const allIds=new Set([...byChat.keys(),...oldChats.keys()]);
  let changed=!prior;
  for(const id of Array.from(allIds).sort()) {
    ensureBudget_(started,c);
    const days=(byChat.get(id)||[]).sort((a,b)=>a.date.localeCompare(b.date));
    const old=oldChats.get(id);
    let recent=[];
    for(const d of days) {
      if(d.date<firstDay||d.date>lastDay||d.lastTimestamp<cutoff||d.firstTimestamp>now)continue;
      const f=single_(folders.daily.getFilesByName(d.fileName),d.fileName);
      if(!f||f.getId()!==d.fileId)throw Error('Daily index mismatch; run rebuildAiIndex');
      const dd=readDaily_(f);checkDaily_(dd.rows,d.fileName,c);
      for(const r of dd.rows) if(r.timestamp>=cutoff&&r.timestamp<=now) recent.push(r);
    }
    recent=dedup_(recent).rows;
    // Clear expired latest files, including rooms removed by a manual rebuild.
    const latestContent=encode_(recent), latest=put_(folders.latest,latestName_(id),latestContent,c);
    if(latest.changed)changed=true;
    if(!days.length){changed=true;continue;}
    const sortedMeta=days.slice().sort((a,b)=>b.lastTimestamp-a.lastTimestamp);
    const name=(sortedMeta.find(d=>d.chatName)||{}).chatName||'', type=(sortedMeta.find(d=>d.chatType!=='unknown')||{}).chatType||'unknown';
    const chat={chatId:id,chatName:name,chatType:type,messageCount:days.reduce((n,d)=>n+d.messageCount,0),
      lastMessageTime:new Date(sortedMeta[0].lastTimestamp).toISOString(),dailyFiles:days,
      latest:{fileId:latest.file.getId(),fileName:latestName_(id),path:'latest/'+latestName_(id),messageCount:recent.length,sha256:hash_(latestContent)}};
    if(!old||JSON.stringify(chat)!==JSON.stringify(old))changed=true;
    chats.push(chat);
  }
  const index={schemaVersion:1,version:VERSION,timeZone:c.zone,revision:(prior?prior.revision:0)+(changed?1:0),
    generatedAt:new Date(now).toISOString(),window:{hours:c.latestHours,from:new Date(cutoff).toISOString(),to:new Date(now).toISOString()},
    chatrooms:chats};
  if(prior&&prior.window&&prior.window.hours!==c.latestHours&&!changed)index.revision++;
  const registry=chats.map(x=>({chatId:x.chatId,chatName:x.chatName,chatType:x.chatType,lastMessageTime:x.lastMessageTime}));
  putJSON_(folders.ai,'chatrooms.json',registry,c);
  // Publish index after its data files and registry have all been written.
  putJSON_(folders.ai,'index.json',index,c);
  return index;
}
function mergeCore_(forceRebuild) {
  const c=mergeConfig_(); if(!c.enabled){console.log('Merge disabled');return;}
  const lock=LockService.getScriptLock();
  if(!lock.tryLock(1000)){console.log('Merge skipped: server busy');return;}
  let folders, started=Date.now(),stage='folders',archived=0, rejected=0, duplicates=0,conflicts=0,processedRows=0,expiredRows=0,lastSuccessfulAt=null;
  try {
    folders=outputFolders_(c);
    const prevStatus=single_(folders.ai.getFilesByName('status.json'),'status.json');
    if(prevStatus)try{lastSuccessfulAt=JSON.parse(text_(prevStatus)).lastSuccessfulAt||null;}catch(_){}
    status_(folders,c,{state:'RUNNING',lastSuccessfulAt});
    stage='index'; let prior;
    // Rebuild derives metadata from the actual daily files, even if index is corrupt.
    if(forceRebuild){try{prior=loadIndex_(folders,c);}catch(_){prior=null;}}
    else prior=loadIndex_(folders,c);
    const map=forceRebuild||!prior?scanDaily_(folders,c,started):indexMap_(prior);
    stage='pending'; const pending=listPending_(folders,c); const accepted=[];
    const groups=new Map();
    const dailyCutoff=c.cleanupEnabled?cutoffDay_(started,c.zone,c.dailyKeepDays):null;
    // Limit attempts per invocation; skip invalid legacy batches without deleting them.
    for(const f of pending) {
      if(accepted.length>=c.maxBatches||Date.now()-started>c.maxRunMs/2)break;
      let rows;
      try {if(!batchDay_(f.getName()))throw Error('Invalid batch date');rows=parseRows_(text_(f),Number.MAX_SAFE_INTEGER,true);}catch(_){rejected++;console.warn('Invalid legacy batch retained: '+f.getName());continue;}
      // Check archive conflicts before publishing any data from this batch.
      const old=archiveMatches_(folders.archive,f.getName());
      if(old.length){rejected++;console.warn('Archive name conflict retained: '+f.getName());continue;}
      for(const r of rows){
        const date=day_(r.timestamp,c.zone);
        // This collector is not a backup. Do not recreate an expired daily file.
        // The accepted raw batch is still archived, and dropped rows are counted.
        if(expiredDay_(date,dailyCutoff)){expiredRows++;continue;}
        const name=dailyName_(date,r.chatId);if(!groups.has(name))groups.set(name,[]);groups.get(name).push(r);
      }
      accepted.push(f);processedRows+=rows.length;
    }
    stage='daily';
    for(const [name,incoming] of groups) {
      ensureBudget_(started,c);
      const f=single_(folders.daily.getFilesByName(name),name);
      const existing=f?readDaily_(f).rows:[];
      if(f)checkDaily_(existing,name,c);
      // Existing data wins on ID conflicts. Raw conflicting rows remain archived.
      const merged=dedup_(existing.concat(incoming));
      duplicates+=merged.duplicate;conflicts+=merged.conflict;
      const content=encode_(merged.rows),written=put_(folders.daily,name,content,c);
      map.set(name,meta_(written.file,merged.rows,content,c));
    }
    stage='publish';const index=publish_(folders,c,map,prior,started);
    stage='archive';
    for(const f of accepted){ensureBudget_(started,c);f.moveTo(archiveDateFolder_(folders.archive,f.getName(),true));archived++;}
    stage='status';
    status_(folders,c,{state:rejected?'WARNING':'OK',lastSuccessfulAt:new Date().toISOString(),revision:index.revision,
      archivedBatches:archived,pendingBatches:pending.length-archived,rejectedBatches:rejected,processedRows,
      duplicateRows:duplicates,conflictingRows:conflicts,expiredRows,chatCount:index.chatrooms.length});
    const info={archived,rejected,processedRows,duplicates,conflicts,expiredRows,elapsed:Date.now()-started};
    console.log(JSON.stringify(Object.assign({event:'merge'},info)));
    privateLog_(folders.root,c.zone,'merge',info);
  } catch(err) {
    // No raw files are deleted. Batches already moved were published first.
    console.error('Merge failed; stage='+stage+'; '+String(err.message||err).slice(0,300));
    if(folders){
      try{status_(folders,c,{state:'ERROR',stage,lastSuccessfulAt,archivedBatches:archived,note:'Unarchived batches retained; retry after checking execution log'});}catch(_){}
      privateLog_(folders.root,c.zone,'merge_error',{stage,archivedBatches:archived});
    }
    throw err;
  } finally {lock.releaseLock();}
}
// Run manually from the Apps Script editor, or through the installed trigger.
function mergeNow(){mergeCore_(false);}
function rebuildAiIndex(){mergeCore_(true);}
function installMergeTrigger(){
  const c=mergeConfig_();
  if(!c.saveToDrive)throw Error('Drive is disabled (SAVE_TO_DRIVE=false); no merge trigger is needed');
  if(!c.enabled)throw Error('Set MERGE_ENABLED=true first');
  if(!c.rootId||!c.aiId)throw Error('Missing folder IDs');
  // Install first, then remove old triggers so a failed creation does not disable scheduling.
  const old=ScriptApp.getProjectTriggers().filter(t=>t.getHandlerFunction()==='mergeNow');
  ScriptApp.newTrigger('mergeNow').timeBased().everyMinutes(c.interval).create();
  old.forEach(t=>ScriptApp.deleteTrigger(t));
  console.log('Merge trigger installed: '+c.interval+' minutes');
}
function removeMergeTrigger(){
  ScriptApp.getProjectTriggers().filter(t=>t.getHandlerFunction()==='mergeNow').forEach(t=>ScriptApp.deleteTrigger(t));
  console.log('Merge triggers removed');
}
// Managed file lifecycle. All changes are scoped to the configured managed
// folders. Neither inbox nor the raw root's other files are ever trashed.
function migrateFlatArchive_(folders,c,started) {
  const pending=[], it=folders.archive.getFiles();
  while(it.hasNext()){ensureBudget_(started,c);const f=it.next();if(batchDay_(f.getName()))pending.push(f);}
  let moved=0, conflicts=0;
  for(const f of pending) {
    ensureBudget_(started,c);
    const dst=archiveDateFolder_(folders.archive,f.getName(),true);
    if(dst.getFilesByName(f.getName()).hasNext()){conflicts++;continue;}
    f.moveTo(dst);moved++;
  }
  return {moved,conflicts};
}
// Safe to rerun. Existing flat batches are moved, never deleted here.
function migrateArchiveNow(){
  const c=cleanupConfig_();if(!c.saveToDrive){console.log('Drive disabled');return;}
  const lock=LockService.getScriptLock();
  if(!lock.tryLock(1000)){console.log('Archive migration skipped: server busy');return;}
  const started=Date.now();let folders;
  try {
    folders=outputFolders_(c);
    const info=migrateFlatArchive_(folders,c,started);
    privateLog_(folders.root,c.zone,'archive_migration',info);
    console.log(JSON.stringify(info));return info;
  } catch(err){
    if(folders)privateLog_(folders.root,c.zone,'archive_migration_error',{});
    throw err;
  } finally{lock.releaseLock();}
}
function changePlan_(folders,c,started){
  const cutoffs={
    archive:cutoffDay_(started,c.zone,c.archiveKeepDays),
    daily:cutoffDay_(started,c.zone,c.dailyKeepDays),
    logs:cutoffDay_(started,c.zone,c.logKeepDays)
  };
  const archive=[],daily=[],logs=[];
  let flatArchive=0,flatExpired=0;
  if(folders.archive) {
    // Inspect folder names only; each valid date folder is our managed namespace.
    if(cutoffs.archive){
      const it=folders.archive.getFolders(),seen=new Set();
      while(it.hasNext()){
        ensureBudget_(started,c);const f=it.next(),date=f.getName();
        if(!validDay_(date))continue;
        if(seen.has(date))throw Error('Duplicate archive date folder; resolve before cleanup: '+date);
        seen.add(date);
        if(expiredDay_(date,cutoffs.archive))archive.push(f);
      }
    }
    const it=folders.archive.getFiles();
    while(it.hasNext()){
      ensureBudget_(started,c);const date=batchDay_(it.next().getName());
      if(date){flatArchive++;if(expiredDay_(date,cutoffs.archive))flatExpired++;}
    }
  }
  if(folders.daily&&cutoffs.daily){
    const it=folders.daily.getFiles();
    while(it.hasNext()){
      ensureBudget_(started,c);const f=it.next(),m=DAILY_RE.exec(f.getName());
      if(m&&expiredDay_(m[1],cutoffs.daily))daily.push(f);
    }
  }
  const logFolder=single_(folders.root.getFoldersByName('logs'),'logs');
  if(logFolder&&cutoffs.logs){
    const it=logFolder.getFiles();
    while(it.hasNext()){
      ensureBudget_(started,c);const f=it.next(),m=LOG_RE.exec(f.getName());
      if(m&&expiredDay_(m[1],cutoffs.logs))logs.push(f);
    }
  }
  return {cutoffs,archive,daily,logs,flatArchive,flatExpired};
}
function planSummary_(plan,c){
  return {
    cleanupEnabled:c.cleanupEnabled, timeZone:c.zone,
    keepDays:{archive:c.archiveKeepDays,daily:c.dailyKeepDays,logs:c.logKeepDays},
    keptFrom:plan.cutoffs,
    archiveFolders:plan.archive.map(f=>f.getName()).sort(),
    dailyFiles:plan.daily.length,logFiles:plan.logs.length,
    legacyFlatArchiveFiles:plan.flatArchive,
    legacyFlatExpiredFiles:plan.flatExpired,
    note:'Only managed names; inclusive today. Legacy flat files are migrated before cleanup.'
  };
}
// Preview performs no writes/moves/trashed operations and works with cleanup
// disabled. No message body or token is printed.
function previewCleanup(){
  const c=cleanupConfig_();if(!c.saveToDrive){console.log('Drive disabled');return;}
  const lock=LockService.getScriptLock();
  if(!lock.tryLock(1000)){console.log('Preview skipped: server busy');return;}
  const started=Date.now();
  try{
    const folders=outputFolders_(c,false);
    const plan=changePlan_(folders,c,started);
    const info=planSummary_(plan,c);
    console.log(JSON.stringify(info,null,2));return info;
  }finally{lock.releaseLock();}
}
// After publishing the retained Daily/Latest/Index view, move expired
// Daily files to trash. A publishing failure causes NO deletions.
function cleanupNow(){
  const c=cleanupConfig_();
  if(!c.cleanupEnabled){console.log('Cleanup disabled; set CLEANUP_ENABLED=true after preview');return;}
  const lock=LockService.getScriptLock();
  if(!lock.tryLock(1000)){console.log('Cleanup skipped: server busy');return;}
  const started=Date.now();
  let folders,stage='folders',migrated=0,migrationConflicts=0,archiveTrashed=0,dailyTrashed=0,logsTrashed=0;
  try {
    folders=outputFolders_(c);
    stage='migration';
    const migration=migrateFlatArchive_(folders,c,started);
    migrated=migration.moved;migrationConflicts=migration.conflicts;
    stage='plan';
    const plan=changePlan_(folders,c,started);
    // The existing Reader schema and file IDs are preserved. Do not trash a
    // referenced Daily until the replacement Reader index has been published.
    if(plan.cutoffs.daily){
      stage='index';
      const prior=loadIndex_(folders,c);
      const map=prior?indexMap_(prior):scanDaily_(folders,c,started);
      let removed=0;
      for(const [name,d] of map){
        const m=DAILY_RE.exec(name);
        if(m&&expiredDay_(m[1],plan.cutoffs.daily)){map.delete(name);removed++;}
      }
      if(removed||plan.daily.length){
        stage='publish';
        publish_(folders,c,map,prior,started);
      }
    }
    stage='daily';
    for(const f of plan.daily){ensureBudget_(started,c);f.setTrashed(true);dailyTrashed++;}
    stage='archive';
    for(const f of plan.archive){ensureBudget_(started,c);f.setTrashed(true);archiveTrashed++;}
    stage='logs';
    for(const f of plan.logs){ensureBudget_(started,c);f.setTrashed(true);logsTrashed++;}
    const info={migrated,migrationConflicts,archiveTrashed,dailyTrashed,logsTrashed,elapsed:Date.now()-started,keptFrom:plan.cutoffs};
    privateLog_(folders.root,c.zone,'cleanup',info);
    console.log(JSON.stringify(info));return info;
  }catch(err){
    const info={stage,migrated,migrationConflicts,archiveTrashed,dailyTrashed,logsTrashed};
    if(folders)privateLog_(folders.root,c.zone,'cleanup_error',info);
    console.error('Cleanup failed; stage='+stage+'; '+String(err.message||err).slice(0,300));
    throw err;
  }finally{lock.releaseLock();}
}
function installCleanupTrigger(){
  const c=cleanupConfig_();
  if(!c.saveToDrive||!c.cleanupEnabled)throw Error('Enable SAVE_TO_DRIVE and CLEANUP_ENABLED first, after previewCleanup');
  if(!c.rootId||!c.aiId)throw Error('Missing folder IDs');
  // Replace only this user's cleanup trigger; retain all unrelated triggers.
  const old=ScriptApp.getProjectTriggers().filter(t=>t.getHandlerFunction()==='cleanupNow');
  ScriptApp.newTrigger('cleanupNow').timeBased().atHour(c.cleanupHour).everyDays(1).inTimezone(c.zone).create();
  old.forEach(t=>ScriptApp.deleteTrigger(t));
  console.log('Cleanup trigger installed: daily, hour '+c.cleanupHour+', '+c.zone);
}
function removeCleanupTrigger(){
  ScriptApp.getProjectTriggers().filter(t=>t.getHandlerFunction()==='cleanupNow').forEach(t=>ScriptApp.deleteTrigger(t));
  console.log('Cleanup triggers removed');
}
function installTriggers(){
  const c=cleanupConfig_();
  if(!c.enabled||!c.cleanupEnabled)throw Error('Set MERGE_ENABLED=true and CLEANUP_ENABLED=true first');
  if(!c.rootId||!c.aiId)throw Error('Missing folder IDs');
  installMergeTrigger();installCleanupTrigger();
}
