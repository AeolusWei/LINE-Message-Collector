// Offline tests of Google Apps Script functions. Drive, triggers and lock are mocked.
const fs=require('node:fs'),vm=require('node:vm'), assert=require('node:assert/strict'),crypto=require('node:crypto'),path=require('node:path');
const source=fs.readFileSync(path.join(__dirname,'../Code.gs'),'utf8');
function newServer(nowMs=Date.parse('2026-12-20T04:00:00Z')) {
  let now=nowMs, serial=0, failIndex=false, lockHeld=false, busy=false, failEmail=false, failDrive=false, driveAccesses=0;
  const sent=[];
  const all=new Map(),logs=[],trashed=[],triggers=[];
  const props={FOLDER_ID:'raw',AI_FOLDER_ID:'reader',UPLOAD_TOKEN:'fake_token_only_for_offline_test_001',UPLOAD_ENABLED:'true',MERGE_ENABLED:'true',TIME_ZONE:'Asia/Taipei',ARCHIVE_KEEP_DAYS:'7',DAILY_KEEP_DAYS:'30',LOG_KEEP_DAYS:'7'};
  class D extends Date{constructor(...a){super(...(a.length?a:[now]));}static now(){return now;}}
  function it(items){let i=0;return{hasNext:()=>i<items.length,next:()=>{if(i>=items.length)throw Error('iteration finished');return items[i++];}}}
  class Entry {
    constructor(name,id,parent){this.name=name;this.id=id||String(++serial);this.parent=parent;this.trash=false;all.set(this.id,this);}
    getName(){return this.name;}getId(){return this.id;}
    getParents(){return it(this.parent?[this.parent]:[]);}
    setTrashed(v){assert.equal(lockHeld,true,'mutations must be under lock');this.trash=!!v;if(v)trashed.push(this);return this;}
  }
  class File extends Entry {
    constructor(name,parent,content){super(name,null,parent);this.content=content;}
    getBlob(){return {getDataAsString:()=>this.content};}
    getSize(){return Buffer.byteLength(this.content);}
    setContent(s){if(failIndex&&this.name==='index.json')throw Error('injected index fault');this.content=s;return this;}
    moveTo(folder){assert.equal(lockHeld,true);this.parent=folder;return this;}
  }
  class Folder extends Entry {
    _children(kind,name){return [...all.values()].filter(x=>x.parent===this&&!x.trash&&x instanceof kind&&(name===undefined||x.name===name));}
    getFiles(){return it(this._children(File));}getFilesByName(n){return it(this._children(File,n));}
    getFolders(){return it(this._children(Folder));}getFoldersByName(n){return it(this._children(Folder,n));}
    createFile(n,s){if(failDrive&&n.startsWith('LINE_BATCH_'))throw Error('injected Drive fault');if(failIndex&&n==='index.json')throw Error('injected index fault');return new File(n,this,s);}
    createFolder(n){return new Folder(n,null,this);}
  }
  const root=new Folder('raw','raw'),reader=new Folder('reader','reader');
  const ui={root,reader,inbox:root.createFolder('inbox'),archive:root.createFolder('archive'),daily:reader.createFolder('daily'),latest:reader.createFolder('latest')};
  function fmt(d,zone,pattern){
    const parts=Object.fromEntries(new Intl.DateTimeFormat('en-CA',{timeZone:zone,year:'numeric',month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit',second:'2-digit',hourCycle:'h23'}).formatToParts(d).map(p=>[p.type,p.value]));
    const y=parts.year+'-'+parts.month+'-'+parts.day;return pattern==='yyyy-MM-dd'?y:y+' '+parts.hour+':'+parts.minute+':'+parts.second;
  }
  const ctx=vm.createContext({
    Date:D,console:{log:x=>logs.push(String(x)),warn:x=>logs.push(String(x)),error:x=>logs.push(String(x))},
    PropertiesService:{getScriptProperties:()=>({getProperties:()=>({...props}),setProperty:(k,v)=>{props[k]=v;},deleteProperty:k=>{delete props[k];}})},
    DriveApp:{getFolderById:id=>{driveAccesses++;const f=all.get(id);if(!(f instanceof Folder))throw Error('not a folder');return f;}},
    MimeType:{PLAIN_TEXT:'text/plain'},
    Session:{getEffectiveUser:()=>({getEmail:()=> 'owner@example.com'})},
    Gmail:{Users:{Messages:{send:(data,user)=>{assert.equal(user,'me');if(failEmail)throw Error('injected Gmail fault');sent.push(Buffer.from(data.raw,'base64url').toString('ascii'));return {id:'mock'+sent.length};}}}},
    Utilities:{formatDate:fmt,getUuid:()=> '00000000-0000-0000-0000-000000000099',base64Encode:s=>Buffer.from(s,'utf8').toString('base64'),base64EncodeWebSafe:s=>Buffer.from(s,'utf8').toString('base64url'),newBlob:s=>({getBytes:()=>Buffer.from(s,'utf8')}),computeDigest:(_alg,s)=>[...crypto.createHash('sha256').update(s).digest()],DigestAlgorithm:{SHA_256:'sha256'},Charset:{UTF_8:'utf8'}},
    LockService:{getScriptLock:()=>({tryLock:()=>{if(busy||lockHeld)return false;lockHeld=true;return true;},releaseLock:()=>{assert.ok(lockHeld);lockHeld=false;}})},
    ContentService:{MimeType:{JSON:'application/json'},createTextOutput:s=>({setMimeType:()=>({json:JSON.parse(s)})})},
    ScriptApp:{getProjectTriggers:()=>triggers.slice(),deleteTrigger:t=>triggers.splice(triggers.indexOf(t),1),
      newTrigger:handler=>{const t={handler,getHandlerFunction:()=>handler};const b={timeBased:()=>b,everyMinutes:n=>{t.minutes=n;return b;},atHour:n=>{t.hour=n;return b;},everyDays:n=>{t.days=n;return b;},inTimezone:z=>{t.zone=z;return b;},create:()=>{triggers.push(t);return t;}};return b;}}
  });
  vm.runInContext(source,ctx);
  const named=(f,n)=>f._children(File,n)[0],dir=(f,n)=>f._children(Folder,n)[0];
  function name(date,seq=1){return 'LINE_BATCH_'+date+'_00000000-0000-0000-0000-'+String(seq).padStart(12,'0')+'.jsonl';}
  function row(date,id='test_room',mid='100',text='mock message'){return {chatId:id,messageId:mid,text,timestamp:Date.parse(date+'T00:00:00Z'),chatName:'Mock room',chatType:'group'};}
  const encode=rows=>rows.map(r=>JSON.stringify(r)).join('\n')+'\n';
  function send(n,rows,token=props.UPLOAD_TOKEN){return ctx.doPost({postData:{contents:JSON.stringify({token,fileName:n,content:encode(rows)})}}).json;}
  return {ctx,root,reader,...ui,props,all,logs,trashed,triggers,named,dir,name,row,encode,send,setNow:v=>now=v,failIndex:v=>failIndex=v,busy:v=>busy=v,sent,failEmail:v=>failEmail=v,failDrive:v=>failDrive=v,driveAccesses:()=>driveAccesses};
}
let passed=0;function test(name,fn){fn();console.log('PASS '+name);passed++;}
const plain=x=>JSON.parse(JSON.stringify(x));
test('valid calendar date and inclusive retention boundaries, Taiwan timezone',()=>{
  const s=newServer();
  assert.equal(s.ctx.batchDay_(s.name('2026-12-20')),'2026-12-20');
  assert.equal(s.ctx.batchDay_(s.name('2026-02-31')),null);
  assert.equal(s.ctx.cutoffDay_(Date.parse('2026-12-19T16:01:00Z'),'Asia/Taipei',7),'2026-12-14');
  assert.equal(s.ctx.cutoffDay_(Date.parse('2026-12-20T04:00:00Z'),'Asia/Taipei',30),'2026-11-21');
  assert.equal(s.ctx.cutoffDay_(Date.now(),'Asia/Taipei',0),null);
});
test('legacy upload contract, duplicate and conflict in inbox / dated archive',()=>{
  const s=newServer(),n=s.name('2026-12-20'),r=s.row('2026-12-20');
  const first=s.send(n,[r]);assert.equal(first.success,true);assert.equal(first.duplicate,false);assert.equal(first.fileName,n);
  assert.equal(s.send(n,[r]).duplicate,true);
  assert.equal(s.send(n,[{...r,text:'changed'}]).error,'Batch conflict');
  assert.equal(s.send(n,[r],'bad').error,'Unauthorized');
  s.ctx.mergeNow();
  const dated=s.dir(s.archive,'2026-12-20');assert.ok(dated);
  assert.equal(s.named(dated,n).getId(),first.fileId);assert.ok(!s.named(s.inbox,n));
  const replay=s.send(n,[r]);assert.equal(replay.success,true);assert.equal(replay.duplicate,true);assert.equal(replay.fileId,first.fileId);
  assert.equal(s.send(n,[{...r,text:'changed'}]).error,'Batch conflict');
  const index=JSON.parse(s.named(s.reader,'index.json').content);
  assert.equal(index.schemaVersion,1);assert.equal(index.chatrooms[0].dailyFiles[0].messageCount,1);
  assert.equal(index.chatrooms[0].dailyFiles[0].path,'daily/LINE_2026-12-20_test_room.jsonl');
  assert.ok(s.dir(s.reader,'latest'));assert.equal(index.chatrooms[0].latest.messageCount,1);
});
test('flat archive migration is repeatable, keeps file IDs, does not touch unrelated files or conflicts',()=>{
  const s=newServer(),n=s.name('2026-12-18'),r=s.row('2026-12-18');
  const flat=s.archive.createFile(n,s.encode([r]));s.archive.createFile('personal.txt','important');
  assert.equal(s.send(n,[r]).duplicate,true);
  const migrated=s.ctx.migrateArchiveNow();
  assert.equal(migrated.moved,1);const day=s.dir(s.archive,'2026-12-18');
  assert.equal(s.named(day,n).getId(),flat.getId());assert.ok(s.named(s.archive,'personal.txt'));
  assert.equal(s.ctx.migrateArchiveNow().moved,0);
  const conflict=s.archive.createFile(n,'different');
  assert.equal(s.ctx.migrateArchiveNow().conflicts,1);assert.equal(conflict.parent,s.archive);
  assert.equal(s.send(n,[r]).error,'Batch conflict');assert.equal(s.trashed.length,0);
});
test('preview no writes; cleanup disabled by default; safe scope and archive folder deletion',()=>{
  const s=newServer();const old=s.archive.createFolder('2026-12-13'),boundary=s.archive.createFolder('2026-12-14'),custom=s.archive.createFolder('personal'),invalid=s.archive.createFolder('2026-02-31');
  const logfolder=s.root.createFolder('logs'),oldLog=logfolder.createFile('GAS_2026-12-13.log','old'),keepLog=logfolder.createFile('GAS_2026-12-14.log','keep'),privateFile=logfolder.createFile('other.log','do not touch');
  const inbox=s.inbox.createFile(s.name('2026-11-01'),'old pending');
  const flat=s.archive.createFile(s.name('2026-12-12',3),'old archive');
  const size=s.all.size,logText=oldLog.content;
  const preview=s.ctx.previewCleanup();
  assert.deepEqual(plain(preview.archiveFolders),['2026-12-13']);assert.equal(preview.logFiles,1);assert.equal(preview.legacyFlatExpiredFiles,1);
  assert.equal(s.all.size,size);assert.equal(s.trashed.length,0);assert.equal(oldLog.content,logText);assert.equal(flat.parent,s.archive);
  s.ctx.cleanupNow();assert.equal(s.trashed.length,0);
  s.props.CLEANUP_ENABLED='true';const done=s.ctx.cleanupNow();
  assert.equal(done.archiveTrashed,2);assert.equal(done.logsTrashed,1);assert.ok(old.trash);assert.ok(oldLog.trash);
  assert.ok(!boundary.trash&&!keepLog.trash&&!inbox.trash&&!custom.trash&&!invalid.trash&&!privateFile.trash);
  assert.ok(flat.parent.trash,'legacy flat migrated before date folder trash');
  assert.ok(s.named(logfolder,'GAS_2026-12-20.log').content.includes('cleanup'));
});
test('Daily retention prunes index, latest and registry before trash; keep daily IDs',()=>{
  const s=newServer();s.props.CLEANUP_ENABLED='true';
  // First create old daily data while cleanup disabled, simulating existing stored data.
  s.props.CLEANUP_ENABLED='false';
  s.send(s.name('2026-11-20',1),[s.row('2026-11-20','expired_room','1')]);
  s.send(s.name('2026-11-21',2),[s.row('2026-11-21','test_room','2')]);
  s.send(s.name('2026-12-20',3),[s.row('2026-12-20','test_room','3')]);s.ctx.mergeNow();
  const expired=s.named(s.daily,'LINE_2026-11-20_expired_room.jsonl'),kept=s.named(s.daily,'LINE_2026-11-21_test_room.jsonl');
  const idxFile=s.named(s.reader,'index.json'),idxId=idxFile.id,keepId=kept.id,prev=JSON.parse(idxFile.content);
  s.props.CLEANUP_ENABLED='true';const out=s.ctx.cleanupNow();
  assert.equal(out.dailyTrashed,1); assert.ok(expired.trash);assert.ok(!kept.trash);assert.equal(kept.id,keepId);
  const next=JSON.parse(idxFile.content);assert.equal(idxFile.id,idxId);assert.ok(next.revision>prev.revision);
  assert.deepEqual(next.chatrooms.map(c=>c.chatId),['test_room']);
  assert.deepEqual(next.chatrooms[0].dailyFiles.map(d=>d.date),['2026-11-21','2026-12-20']);
  assert.equal(next.chatrooms[0].latest.messageCount,1);
  const registry=JSON.parse(s.named(s.reader,'chatrooms.json').content);assert.equal(registry.length,1);
  assert.equal(s.named(s.latest,'LINE_LATEST_expired_room.jsonl').content,'');
});
test('publication failure prevents deletion; retry succeeds',()=>{
  const s=newServer();s.send(s.name('2026-11-20'),[s.row('2026-11-20')]);s.ctx.mergeNow();
  const f=s.named(s.daily,'LINE_2026-11-20_test_room.jsonl');
  s.props.CLEANUP_ENABLED='true';s.failIndex(true);
  assert.throws(()=>s.ctx.cleanupNow(),/index fault/);assert.equal(s.trashed.length,0);assert.ok(!f.trash);
  s.failIndex(false);s.ctx.cleanupNow();assert.ok(f.trash);
});
test('late expired rows do not revive Daily; archive raw and count, current rows still merge',()=>{
  const s=newServer();s.props.CLEANUP_ENABLED='true';
  const n=s.name('2026-12-20');
  s.send(n,[s.row('2026-10-01','test_room','1'),s.row('2026-12-20','test_room','2')]);s.ctx.mergeNow();
  assert.ok(!s.named(s.daily,'LINE_2026-10-01_test_room.jsonl'));
  assert.ok(s.named(s.daily,'LINE_2026-12-20_test_room.jsonl'));
  assert.ok(s.named(s.dir(s.archive,'2026-12-20'),n));
  assert.equal(JSON.parse(s.named(s.reader,'status.json').content).expiredRows,1);
});
test('zero disables expiry, no data deleted; prior duplicate and merge dedup work',()=>{
  const s=newServer();s.props.CLEANUP_ENABLED='true';s.props.DAILY_KEEP_DAYS=s.props.ARCHIVE_KEEP_DAYS=s.props.LOG_KEEP_DAYS='0';
  const r=s.row('2026-10-01');s.send(s.name('2026-10-01',1),[r]);s.send(s.name('2026-10-01',2),[r]);s.ctx.mergeNow();s.ctx.cleanupNow();
  assert.equal(s.trashed.length,0);
  assert.equal(JSON.parse(s.named(s.reader,'index.json').content).chatrooms[0].messageCount,1);
});
test('expired raw folder can be recreated by retry; retained Daily still deduplicates',()=>{
  const s=newServer();const n=s.name('2026-12-01'),r=s.row('2026-12-01');s.send(n,[r]);s.ctx.mergeNow();
  s.props.CLEANUP_ENABLED='true';s.ctx.cleanupNow();
  assert.ok(!s.dir(s.archive,'2026-12-01'));
  assert.equal(s.send(n,[r]).duplicate,false);
  s.ctx.mergeNow();
  assert.equal(JSON.parse(s.named(s.reader,'index.json').content).chatrooms[0].messageCount,1);
  assert.equal(JSON.parse(s.named(s.reader,'status.json').content).duplicateRows,1);
  assert.ok(s.dir(s.archive,'2026-12-01'));
});
test('install/reinstall schedule replaces only own handlers; lock prevents overlapping cleanup',()=>{
  const s=newServer();
  assert.throws(()=>s.ctx.installCleanupTrigger());
  s.props.CLEANUP_ENABLED='true';s.ctx.installTriggers();s.ctx.installTriggers();
  assert.deepEqual(s.triggers.map(t=>t.handler).sort(),['cleanupNow','mergeNow']);
  const t=s.triggers.find(t=>t.handler==='cleanupNow');assert.equal(t.days,1);assert.equal(t.hour,3);assert.equal(t.zone,'Asia/Taipei');
  s.triggers.push({handler:'unrelated',getHandlerFunction:()=> 'unrelated'});
  s.ctx.removeCleanupTrigger();assert.deepEqual(s.triggers.map(t=>t.handler).sort(),['mergeNow','unrelated']);
  s.busy(true);s.ctx.cleanupNow();assert.equal(s.trashed.length,0);
});
test('minimal Drive configuration uses safe defaults; no accidental email or cleanup',()=>{
  const s=newServer();
  for(const k of Object.keys(s.props))if(!['FOLDER_ID','AI_FOLDER_ID','UPLOAD_TOKEN'].includes(k))delete s.props[k];
  const c=s.ctx.uploadConfig_(), m=s.ctx.mergeConfig_(), cleanup=s.ctx.cleanupConfig_();
  assert.equal(c.enabled,true);assert.equal(c.saveToDrive,true);assert.equal(c.sendEmail,false);
  assert.equal(m.enabled,true);assert.equal(m.interval,30);assert.equal(m.latestHours,24);
  assert.equal(cleanup.cleanupEnabled,false);assert.equal(cleanup.archiveKeepDays,7);
  assert.equal(s.ctx.doGet().json.status,'READY');
  assert.equal(s.send(s.name('2026-12-20'),[s.row('2026-12-20')]).success,true);
  assert.equal(s.sent.length,0);delete s.props.AI_FOLDER_ID;
  assert.equal(s.ctx.doGet().json.status,'CONFIG_REQUIRED');
  s.props.MERGE_ENABLED='false';assert.equal(s.ctx.doGet().json.status,'READY');
});
function enableEmail(s,drive=false){
  s.props.SAVE_TO_DRIVE=String(drive);s.props.SEND_EMAIL='true';s.props.EMAIL_TO='ai@example.com';
}
test('email-only requires neither Drive folder; exact UTF-8 JSONL attachment and one send per replay',()=>{
  const s=newServer();enableEmail(s);delete s.props.FOLDER_ID;delete s.props.AI_FOLDER_ID;
  assert.equal(s.ctx.doGet().json.status,'READY');
  const n=s.name('2026-12-20'),rows=[s.row('2026-12-20','test_room','1','測試😀')];
  const first=s.send(n,rows);assert.equal(first.success,true);assert.equal(first.duplicate,false);
  assert.equal(first.fileName,n);assert.equal(first.fileId,'mock1');assert.equal(s.sent.length,1);
  const mail=s.sent[0];assert.ok(mail.includes('From: owner@example.com\r\nTo: ai@example.com\r\n'));
  assert.ok(mail.includes('Content-Disposition: attachment; filename="'+n+'"'));
  const attachment=mail.split('Content-Disposition: attachment; filename="'+n+'"\r\nContent-Transfer-Encoding: base64\r\n\r\n')[1].split('\r\n--LC-')[0];
  assert.equal(Buffer.from(attachment,'base64').toString('utf8'),s.encode(rows));
  assert.equal(s.send(n,rows).duplicate,true);assert.equal(s.sent.length,1);
  assert.equal(s.send(n,[{...rows[0],text:'different'}]).error,'Batch conflict');
  s.ctx.mergeNow();s.ctx.cleanupNow();s.ctx.previewCleanup();
  assert.equal(s.driveAccesses(),0);assert.equal(s.trashed.length,0);
  const receipt=Object.entries(s.props).find(([k])=>k.startsWith('EMAIL_RECEIPT_'));
  assert.ok(receipt);assert.ok(!receipt[1].includes('測試')&&!receipt[1].includes('@'));
});
test('email configuration rejects missing, invalid and injected recipients; request cannot override recipient',()=>{
  const s=newServer();enableEmail(s);
  const n=s.name('2026-12-20'),r=s.row('2026-12-20');
  for(const bad of ['', 'ai@example.com,attacker@example.com', 'ai@example.com\r\nBcc: attacker@example.com']){
    s.props.EMAIL_TO=bad;assert.equal(s.ctx.doGet().json.status,'CONFIG_REQUIRED');assert.equal(s.send(n,[r]).success,false);
  }
  s.props.EMAIL_TO='ai@example.com';assert.equal(s.send(n,[r],'bad').error,'Unauthorized');
  const res=s.ctx.doPost({postData:{contents:JSON.stringify({token:s.props.UPLOAD_TOKEN,fileName:n,content:s.encode([r]),emailTo:'attacker@example.com'})}}).json;
  assert.equal(res.success,true);assert.equal(s.sent.length,1);assert.ok(!s.sent[0].includes('attacker@example.com'));
  s.props.SEND_EMAIL='false';assert.equal(s.ctx.doGet().json.status,'CONFIG_REQUIRED');
});
test('Gmail failure is unacknowledged, leaves no receipt or raw file, retry is accepted',()=>{
  const s=newServer();enableEmail(s,true);
  const n=s.name('2026-12-20'),r=s.row('2026-12-20');
  s.failEmail(true);assert.equal(s.send(n,[r]).error,'Upload failed (email)');
  assert.ok(!s.named(s.inbox,n));assert.equal(s.sent.length,0);
  assert.ok(!Object.keys(s.props).some(k=>k.startsWith('EMAIL_RECEIPT_')));
  s.failEmail(false);assert.equal(s.send(n,[r]).success,true);
  assert.ok(s.named(s.inbox,n));assert.equal(s.sent.length,1);
  s.ctx.mergeNow();assert.equal(s.send(n,[r]).duplicate,true);assert.equal(s.sent.length,1);
});
test('Drive failure after Gmail receipt retries Drive without sending again',()=>{
  const s=newServer();enableEmail(s,true);
  const n=s.name('2026-12-20'),r=s.row('2026-12-20');
  s.failDrive(true);assert.equal(s.send(n,[r]).error,'Upload failed (drive)');
  assert.equal(s.sent.length,1);assert.ok(!s.named(s.inbox,n));
  assert.equal(s.send(n,[{...r,text:'changed'}]).error,'Batch conflict');
  s.failDrive(false);assert.equal(s.send(n,[r]).success,true);assert.ok(s.named(s.inbox,n));assert.equal(s.sent.length,1);
});
test('Drive-only existing batches are not retroactively emailed; old archives still deduplicate',()=>{
  const s=newServer(),r=s.row('2026-12-20'),n=s.name('2026-12-20');
  assert.equal(s.send(n,[r]).success,true);s.ctx.mergeNow();
  enableEmail(s,true);assert.equal(s.send(n,[r]).duplicate,true);assert.equal(s.sent.length,0);
  assert.equal(s.send(s.name('2026-12-20',2),[r]).success,true);assert.equal(s.sent.length,1);
});
test('receipts expire and are bounded; keep unrelated user properties',()=>{
  const s=newServer();enableEmail(s);
  const n=s.name('2026-12-20'),r=s.row('2026-12-20');
  s.props.EMAIL_RECEIPT_KEEP_DAYS='1';s.props.DO_NOT_DELETE='this is user data';
  assert.equal(s.send(n,[r]).success,true);
  s.setNow(Date.parse('2026-12-22T04:00:00Z'));
  assert.equal(s.send(n,[r]).duplicate,false);assert.equal(s.sent.length,2);assert.equal(s.props.DO_NOT_DELETE,'this is user data');
  for(let i=0;i<1002;i++)s.props['EMAIL_RECEIPT_'+i.toString(16).padStart(64,'0')]='a'.repeat(64)+'|'+Date.parse('2026-12-22T04:00:00Z')+'|mockid';
  assert.equal(s.send(s.name('2026-12-22',2),[r]).success,true);
  assert.equal(Object.keys(s.props).filter(k=>/^EMAIL_RECEIPT_[a-f0-9]{64}$/.test(k)).length,1000);
  assert.equal(s.props.DO_NOT_DELETE,'this is user data');assert.equal(s.props.EMAIL_RECEIPT_KEEP_DAYS,'1');
});
test('manual email test contains synthetic attachment and never persists anything to Drive',()=>{
  const s=newServer();enableEmail(s);s.ctx.testEmail();
  assert.equal(s.sent.length,1);assert.equal(s.driveAccesses(),0);
  assert.ok(!Object.keys(s.props).some(k=>k.startsWith('EMAIL_RECEIPT_')));
});
test('public GET reports configured delivery mode without revealing private settings',()=>{
  const s=newServer();
  for(const [drive,email,mode] of [[true,false,'DRIVE'],[false,true,'EMAIL'],[true,true,'DRIVE_AND_EMAIL'],[false,false,'NONE']]){
    s.props.SAVE_TO_DRIVE=String(drive);s.props.SEND_EMAIL=String(email);s.props.EMAIL_TO='ai@example.com';
    const r=s.ctx.doGet().json;
    assert.equal(r.mode,mode);assert.equal(r.status,mode==='NONE'?'CONFIG_REQUIRED':'READY');
    const raw=JSON.stringify(r);assert.ok(!raw.includes(s.props.UPLOAD_TOKEN));assert.ok(!raw.includes(s.props.EMAIL_TO));
  }
  s.props.SAVE_TO_DRIVE='false';s.props.SEND_EMAIL='true';s.props.UPLOAD_ENABLED='false';
  const r=s.ctx.doGet().json;assert.equal(r.status,'DISABLED');assert.equal(r.mode,'EMAIL');
  s.props.UPLOAD_ENABLED='true';delete s.props.EMAIL_TO;
  assert.equal(s.ctx.doGet().json.status,'CONFIG_REQUIRED');assert.equal(s.ctx.doGet().json.mode,'EMAIL');
});
test('merge trigger errors distinguish Drive-disabled and merge-disabled configurations',()=>{
  const s=newServer();s.props.SAVE_TO_DRIVE='false';s.props.MERGE_ENABLED='true';
  assert.throws(()=>s.ctx.installMergeTrigger(),/SAVE_TO_DRIVE=false/);
  s.props.SAVE_TO_DRIVE='true';s.props.MERGE_ENABLED='false';
  assert.throws(()=>s.ctx.installMergeTrigger(),/MERGE_ENABLED=true/);
  assert.equal(s.triggers.length,0);
});
console.log(passed+' offline GAS test groups passed');
