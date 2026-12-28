package tw.local.linecollector;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.provider.DocumentsContract;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import androidx.documentfile.provider.DocumentFile;
import org.json.*;
import java.util.*;

public final class SettingsActivity extends Activity {
    private static final int PICK=120, GMAIL_AUTH=121;
    private EditText url,token,minutes,retention,archiveRetention,emailSender,emailRecipient;
    private Spinner mode;
    private TextView emailStatus;
    private String authorizationEmail="";
    private Switch active,diagnostic,sticker,emoji,photo;
    private TextView folder,permission,stats;
    private Button collectButton;
    private JSONObject previous;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private boolean visible=false,refreshPending=false;
    private final Runnable poll=new Runnable(){
        @Override public void run(){
            if(!visible)return;
            refreshStatus();
            ui.postDelayed(this,2000L);
        }
    };
    private String folderUri="";
    private Set<String> collect=new LinkedHashSet<>();
    private int dp(float x){return (int)(x*getResources().getDisplayMetrics().density+.5f);}
    private LinearLayout panel;
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        try{
            synchronized(Store.LOCK){previous=new Store(this).config();}
        }catch(Exception e){
            new AlertDialog.Builder(this).setTitle("設定無法讀取").setMessage("為避免覆蓋既有設定，本次不啟動。").setPositiveButton("關閉",(d,w)->finish()).show();return;
        }
        folderUri=previous.optString("folderUri");collect=Protocol.ids(previous.optJSONArray("chatIds"));
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);
        panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(dp(20),dp(20),dp(20),dp(24));panel.setBackgroundColor(Color.rgb(246,249,247));
        scroll.addView(panel);setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((v,i)->{
            panel.setPadding(dp(20)+i.getSystemWindowInsetLeft(),dp(20)+i.getSystemWindowInsetTop(),dp(20)+i.getSystemWindowInsetRight(),dp(24)+i.getSystemWindowInsetBottom());return i;
        });
        TextView title=label("LINE 訊息收集器",25);title.setTextColor(0xff164638);
        label("版本 "+Protocol.VERSION,14);
        stats=label("",14);
        section("監聽與通知");
        permission=label("",14);
        button("立即檢查／重新連線",()->{
            ListenerHealth.checkAsync(this,"manual",true);
            toast("已提交監聽檢查；請觀察連線狀態");
        });
        button("開啟系統通知存取設定",()->startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        active=toggle("啟用收集與傳送（儲存後生效）",previous.optBoolean("enabled"));
        button("立即停止並關閉",this::stopNow);
        label("停止後不再自動重連或傳送；下次開啟本畫面並勾選啟用、儲存即可恢復。",13);
        diagnostic=toggle("通知診斷（本機，含聊天室識別資訊）",previous.optBoolean("diagnosticEnabled"));
        label("一般群組請確認 Chrome／電腦版未關閉手機提醒。",13);
        section("聊天室白名單");
        collectButton=button("",this::choose);refreshCounts();
        sticker=toggle("略過貼圖",previous.optBoolean("ignoreSticker",true));
        emoji=toggle("略過 emoji",previous.optBoolean("ignoreEmoji",true));
        photo=toggle("略過照片通知",previous.optBoolean("ignorePhoto",true));
        section("檔案與 LOG");
        folder=label("",14);refreshFolder();
        button("選擇 Documents/LINECollector 資料夾",()->{
            Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            i.putExtra(DocumentsContract.EXTRA_INITIAL_URI,Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADocuments"));
            startActivityForResult(i,PICK);
        });
        retention=input("LOG 保留天數（0 不清理）",String.valueOf(previous.optInt("logRetentionDays",7)),InputType.TYPE_CLASS_NUMBER);
        archiveRetention=input("已處理批次 Archive 保留天數（0 不清理）",String.valueOf(previous.optInt("archiveRetentionDays",7)),InputType.TYPE_CLASS_NUMBER);
        button("同步聊天室及 LOG 副本",()->{
            Store.IO.execute(()->{boolean ok=false;
                try{synchronized(Store.LOCK){Store s=new Store(this);JSONObject cfg=s.config();if(cfg.optString("folderUri").isEmpty())throw new Exception();s.cleanup(cfg);s.export(cfg,true);ok=true;}}
                catch(Exception ignored){}
                final boolean result=ok;runOnUiThread(()->toast(result?"已同步目前已儲存的資料":"同步失敗，請先儲存資料夾設定"));
            });
        });
        section("傳送方式");
        mode=new Spinner(this);
        mode.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"停用傳送（本機暫存）","Email（Gmail JSONL 附件）","GAS"}));
        mode.setSelection("email".equals(Protocol.mode(previous))?1:"gas".equals(Protocol.mode(previous))?2:0);
        panel.addView(mode,new LinearLayout.LayoutParams(-1,-2));
        minutes=input("傳送間隔（分鐘，15–1440）",String.valueOf(previous.optInt("uploadMinutes",60)),InputType.TYPE_CLASS_NUMBER);
        section("Email");
        emailSender=input("手機上的 Google 寄件帳號",previous.optString("emailSender"),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        emailRecipient=input("AI／其他收件信箱",previous.optString("emailRecipient"),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        emailStatus=label("請先授權 Gmail（只需寄信權限）",13);
        button("授權／檢查 Gmail",this::authorizeGmail);
        button("寄送一封測試信（不含 LINE 訊息）",this::testEmail);
        section("GAS（備用）");
        url=input("GAS /exec 網址",previous.optString("url"),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        token=input("TOKEN",previous.optString("token"),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        label("只傳送勾選的聊天室；JSONL 附件、診斷與 LOG 不混傳。排程可能受系統休眠延後。",13);
        Button save=button("儲存並關閉設定",this::save);save.setTextColor(Color.WHITE);save.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff176B54));
        button("取消並離開（不儲存）",this::finish);
    }
    @Override protected void onResume(){
        super.onResume();
        if(permission==null)return;
        visible=true;
        Store.IO.execute(()->{synchronized(Store.LOCK){
            Store s=new Store(this);
            try{
                JSONObject cfg=s.config();
                if(cfg.optBoolean("enabled")){
                    HealthWorker.schedule(s.c,true);
                    ListenerHealth.check(s,cfg,"settings_resume",false);
                }else RuntimeControl.apply(s,cfg,false);
            }catch(Exception e){s.log("[Health Schedule ERROR] "+e.getClass().getSimpleName());}
        }});
        ui.removeCallbacks(poll);
        poll.run();
    }
    @Override protected void onPause(){
        visible=false;
        ui.removeCallbacks(poll);
        super.onPause();
    }
    @Override protected void onDestroy(){
        ui.removeCallbacks(poll);
        super.onDestroy();
    }
    private TextView label(String s,int size){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(0xff263630);
        t.setPadding(0,dp(5),0,dp(5));panel.addView(t);return t;}
    private void section(String s){TextView t=label(s,18);t.setPadding(0,dp(22),0,dp(6));t.setTypeface(null,android.graphics.Typeface.BOLD);}
    private Button button(String s,Runnable action){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setOnClickListener(v->action.run());panel.addView(b,new LinearLayout.LayoutParams(-1,-2));return b;}
    private Switch toggle(String s,boolean b){Switch v=new Switch(this);v.setText(s);v.setTextColor(0xff263630);v.setChecked(b);v.setPadding(0,dp(8),0,dp(8));panel.addView(v,new LinearLayout.LayoutParams(-1,-2));return v;}
    private EditText input(String label,String s,int type){label(label,14);EditText e=new EditText(this);e.setText(s);e.setInputType(type);e.setSingleLine(true);panel.addView(e,new LinearLayout.LayoutParams(-1,-2));return e;}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    private boolean granted(){return ListenerHealth.granted(this);}
    private static String at(long time){return time>0?Protocol.time(time):"尚無";}
    private void refreshStatus(){
        if(refreshPending)return;
        refreshPending=true;
        Store.IO.execute(()->{
            String summary,perm;
            synchronized(Store.LOCK){
                Store s=new Store(this);
                try{
                    JSONObject cfg=s.config();boolean granted=ListenerHealth.granted(this),enabled=cfg.optBoolean("enabled");
                    perm="通知存取權限："+(granted?"已授權":"未授權");
                    JSONObject st=s.read(new java.io.File(s.root,"status.json"),new JSONObject());
                    JSONObject send;try{send=s.sendStatus();}catch(Exception e){send=new JSONObject();}
                    String selectedMode=Protocol.mode(cfg),modeText=modeLabel(selectedMode);
                    String state=send.optString("result"),sendMode=send.optString("mode");
                    String sendText=!enabled?"已停止":"none".equals(selectedMode)?"僅本機暫存":
                        !selectedMode.equals(sendMode)?"等待首次傳送":
                        "ok".equals(state)?"最近傳送成功":"auth".equals(state)?"需重新授權 Gmail":
                        "error".equals(state)?"失敗，等待重試："+send.optString("detail"):"等待傳送";
                    String waiting;try{waiting=s.queue.waitingRows()+" 則";}catch(Exception e){waiting="無法取得";}
                    String lastSend=at(send.optLong("lastSuccess"));
                    if(send.optLong("lastSuccess")>0)lastSend+="（"+modeLabel(send.optString("lastMode"))+"，"+send.optInt("lastCount")+" 則）";
                    summary="已登錄聊天室："+s.chats().length()+"  ｜ PID "+android.os.Process.myPid()+
                        "\n目前程序內監聽："+ListenerHealth.display(enabled,granted,System.currentTimeMillis())+
                        "\n最後快照："+at(st.optLong("at"))+
                        "\n最後健康檢查："+at(ListenerHealth.lastCheck)+
                        "\n最後重連請求："+at(ListenerHealth.lastRequest)+
                        "\n最後通知（本次程序）："+at(Store.lastLine)+
                        "\n傳送方式："+modeText+
                        "\n傳送狀態："+sendText+
                        "\n最後成功傳送："+lastSend+
                        "\n待處理訊息："+waiting+
                        "\n本次程序 接收 "+Store.counters.getOrDefault("received",0L)+
                        "｜儲存 "+Store.counters.getOrDefault("saved",0L)+
                        "｜新聊天室 "+Store.counters.getOrDefault("newChat",0L);
                }catch(Exception e){summary="狀態暫時無法讀取";perm="通知存取權限：狀態未知";}
            }
            final String result=summary,grantText=perm;
            runOnUiThread(()->{
                refreshPending=false;
                if(visible&&!isFinishing()&&!isDestroyed()){stats.setText(result);permission.setText(grantText);}
            });
        });
    }
    private static String modeLabel(String mode){return "email".equals(mode)?"Gmail":"gas".equals(mode)?"GAS":"本機暫存";}
    private void refreshCounts(){collectButton.setText("聊天室白名單："+collect.size()+" 個");}
    private void refreshFolder(){folder.setText(folderUri.isEmpty()?"尚未選擇文件夾":Uri.decode(folderUri.substring(folderUri.lastIndexOf('/')+1)));}
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==GMAIL_AUTH){
            if(result==RESULT_OK&&data!=null){
                try{
                    com.google.android.gms.auth.api.identity.AuthorizationResult r=com.google.android.gms.auth.api.identity.Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(data);
                    gmailAuthorized(r);
                }catch(Exception e){emailStatus.setText("Gmail 授權失敗，請確認 Google Cloud 設定");}
            }else emailStatus.setText("Gmail 授權已取消");
            return;
        }
        if(request!=PICK||result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri u=data.getData();
        if(!"com.android.externalstorage.documents".equals(u.getAuthority())){toast("請選擇手機內部儲存空間的 Documents 子資料夾");return;}
        String id=DocumentsContract.getTreeDocumentId(u);
        if(!"primary:Documents/LINECollector".equals(id)){
            toast("請先建立並選擇內部儲存空間 Documents/LINECollector");return;
        }
        // Never take over a populated folder from a different installation.
        DocumentFile d=DocumentFile.fromTreeUri(this,u);
        if(d==null){toast("無法讀取資料夾");return;}
        if(!u.toString().equals(previous.optString("folderUri"))&&d.listFiles().length!=0){toast("請使用全新的空資料夾，避免覆蓋舊檔");return;}
        try{getContentResolver().takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            folderUri=u.toString();refreshFolder();
        }catch(Exception e){toast("無法保存資料夾權限");}
    }
    private void choose(){
        try{
            JSONObject chats;
            synchronized(Store.LOCK){chats=new Store(this).chats();}
            Set<String> selected=collect;
            Set<String> all=new TreeSet<>(selected);Iterator<String> keys=chats.keys();while(keys.hasNext()){String k=keys.next();if(Protocol.validId(k))all.add(k);}
            List<String> ids=new ArrayList<>(all);
            if(ids.isEmpty()){toast("尚無已登錄聊天室。先啟用監聽，收到 LINE 通知後再開啟設定。");return;}
            java.text.Collator collator=java.text.Collator.getInstance(java.util.Locale.TAIWAN);
            ids.sort(Comparator.<String>comparingInt(k->selected.contains(k)?0:1)
                .thenComparingInt(k->{JSONObject r=chats.optJSONObject(k);return Protocol.typeOrder(r==null?Protocol.chatType(k,false):r.optString("chatType"));})
                .thenComparing(k->Protocol.roomLabel(k,chats.optJSONObject(k)),collator).thenComparing(k->k));
            String[] labels=new String[ids.size()];boolean[] checks=new boolean[ids.size()];
            for(int i=0;i<ids.size();i++){String k=ids.get(i);labels[i]=Protocol.roomLabel(k,chats.optJSONObject(k));checks[i]=selected.contains(k);}
            AlertDialog dialog=new AlertDialog.Builder(this).setTitle("聊天室白名單（長按查看 ID）").setMultiChoiceItems(labels,checks,(d,i,b)->checks[i]=b)
              .setNegativeButton("取消",null).setNeutralButton("清空",(d,w)->{selected.clear();refreshCounts();})
              .setPositiveButton("確定",(d,w)->{selected.clear();for(int i=0;i<checks.length;i++)if(checks[i])selected.add(ids.get(i));refreshCounts();}).show();
            dialog.getListView().setOnItemLongClickListener((parent,v,pos,id)->{
                new AlertDialog.Builder(this).setTitle(labels[pos]).setMessage(ids.get(pos)).setPositiveButton("關閉",null).show();return true;
            });
        }catch(Exception e){toast("聊天室清單無法讀取");}
    }
    private void authorizeGmail(){
        String sender=emailSender.getText().toString().trim();
        if(!Protocol.validEmail(sender)){toast("請輸入手機已登入的 Google 帳號");return;}
        authorizationEmail=sender;
        emailStatus.setText("正在檢查 Gmail 授權…");
        com.google.android.gms.auth.api.identity.Identity.getAuthorizationClient(this).authorize(GmailTransport.request(sender))
            .addOnSuccessListener(this,r->{
                if(!sender.equals(emailSender.getText().toString().trim()))return;
                try{
                    if(r.hasResolution())startIntentSenderForResult(r.getPendingIntent().getIntentSender(),GMAIL_AUTH,null,0,0,0);
                    else gmailAuthorized(r);
                }catch(Exception e){emailStatus.setText("無法開啟 Google 授權");}
            }).addOnFailureListener(this,e->emailStatus.setText("授權失敗："+SendFailure.describe(e)+"；請確認 Android OAuth 用戶端及 Gmail API"));
    }
    private void gmailAuthorized(com.google.android.gms.auth.api.identity.AuthorizationResult r){
        if(GmailTransport.authorized(r)&&authorizationEmail.equals(emailSender.getText().toString().trim())){
            emailStatus.setText("寄信權限已授予；請先寄測試信，再儲存設定");
        }else emailStatus.setText("尚未取得寄信權限，請重新授權");
    }
    private void testEmail(){
        String from=emailSender.getText().toString().trim(),to=emailRecipient.getText().toString().trim();
        if(!Protocol.validEmail(from)||!Protocol.validEmail(to)){toast("請輸入有效寄件及收件信箱");return;}
        new AlertDialog.Builder(this).setTitle("寄送測試信").setMessage("將一份只含虛構測試資料的 JSONL 附件寄至 "+to+"，不會使用實際 LINE 訊息。")
            .setNegativeButton("取消",null).setPositiveButton("寄送",(d,w)->{
                emailStatus.setText("測試信寄送中…");
                new Thread(()->{
                    String outcome;
                    try{
                        long now=System.currentTimeMillis();
                        JSONObject cfg=Protocol.defaults().put("emailSender",from).put("emailRecipient",to);
                        JSONObject row=Protocol.row("c_test","LINECollector TEST","1",false,"Test","text","Synthetic test; no LINE data.",now,now);
                        JSONObject b=new JSONObject().put("fileName","LINE_BATCH_"+Protocol.day(now)+"_"+UUID.randomUUID()+".jsonl")
                          .put("count",1).put("content",row.toString()+"\n");
                        GmailTransport.send(getApplicationContext(),cfg,b);
                        outcome="Gmail 已接受測試信；請確認 AI 信箱能讀取附件";
                    }catch(GmailTransport.AuthorizationNeeded e){outcome="需要先授權 Gmail";}
                    catch(Exception e){outcome="測試信失敗："+SendFailure.describe(e);}
                    final String msg=outcome;runOnUiThread(()->{if(!isDestroyed())emailStatus.setText(msg);});
                },"GmailTest").start();
            }).show();
    }
    private void stopNow(){
        new AlertDialog.Builder(this).setTitle("停止 LINE 訊息收集器？")
            .setMessage("立刻停止監聽、重連與自動傳送，保留尚未傳送的檔案及既有設定。此次尚未儲存的設定將捨棄；已開始的傳送仍可能完成。")
            .setNegativeButton("取消",null).setPositiveButton("停止",(d,w)->{
                Store.IO.execute(()->{
                    boolean stored=false,applied=false;
                    try{synchronized(Store.LOCK){
                        Store s=new Store(this);JSONObject cfg=s.config().put("enabled",false);
                        s.config(cfg);stored=true;s.log("[User stop] 已停止收集與傳送");
                        RuntimeControl.apply(s,cfg,false);applied=true;
                    }}catch(Exception ignored){}
                    final boolean persisted=stored,complete=applied;
                    runOnUiThread(()->{
                        if(persisted){
                            toast(complete?"已停止，重新啟用前不會自動收集或傳送":"已儲存停用狀態；背景排程取消可能尚未完成");
                            finishAndRemoveTask();
                        }else toast("停止設定無法儲存，請重試");
                    });
                });
            }).show();
    }
    private void save(){
        try{
            int m=Integer.parseInt(minutes.getText().toString()),days=Integer.parseInt(retention.getText().toString()),archiveDays=Integer.parseInt(archiveRetention.getText().toString());
            String endpoint=url.getText().toString().trim(),secret=token.getText().toString().trim(),sender=emailSender.getText().toString().trim(),recipient=emailRecipient.getText().toString().trim();
            String chosen=mode.getSelectedItemPosition()==1?"email":mode.getSelectedItemPosition()==2?"gas":"none";
            if(m<15||m>1440||days<0||days>365||archiveDays<0||archiveDays>365){toast("請檢查間隔與保留天數");return;}
            if(active.isChecked()&&(!granted()||!new Store(this).hasFolder(folderUri))){toast("啟用前請授權通知存取並選擇資料夾");return;}
            if("gas".equals(chosen)&&(!Protocol.validUrl(endpoint)||secret.length()<32)){toast("請輸入正確的 GAS /exec 網址與 TOKEN");return;}
            if("email".equals(chosen)&&(!Protocol.validEmail(sender)||!Protocol.validEmail(recipient))){toast("請輸入有效寄件及收件信箱");return;}
            JSONObject cfg=Protocol.defaults().put("enabled",active.isChecked()).put("mode",chosen)
                .put("diagnosticEnabled",diagnostic.isChecked()).put("chatIds",new JSONArray(collect))
                .put("url",endpoint).put("token",secret).put("emailSender",sender).put("emailRecipient",recipient)
                .put("folderUri",folderUri).put("uploadMinutes",m).put("logRetentionDays",days).put("archiveRetentionDays",archiveDays)
                .put("ignoreSticker",sticker.isChecked()).put("ignoreEmoji",emoji.isChecked()).put("ignorePhoto",photo.isChecked());
            Runnable commit=()->{
                try{
                    Store.IO.execute(()->{
                        try{synchronized(Store.LOCK){
                            Store s=new Store(this);boolean wasEnabled=s.config().optBoolean("enabled");
                            s.config(cfg);s.log("[Settings] 收集="+cfg.optBoolean("enabled")+" 傳送="+chosen+" 診斷="+cfg.optBoolean("diagnosticEnabled"));
                            RuntimeControl.apply(s,cfg,!wasEnabled&&cfg.optBoolean("enabled"));
                        }
                        runOnUiThread(()->{if(cfg.optBoolean("enabled"))finish();else finishAndRemoveTask();});}
                        catch(Exception e){runOnUiThread(()->toast("設定或排程儲存失敗"));}
                    });
                }catch(Exception e){toast("設定或排程儲存失敗");}
            };
            if(cfg.optBoolean("enabled")&&!"none".equals(chosen)){
                String destination="email".equals(chosen)?"Email → "+recipient:"GAS";
                new AlertDialog.Builder(this).setTitle("確認傳送範圍").setMessage("傳送方式："+destination+"\n共 "+collect.size()+" 個聊天室。既有未傳批次和新訊息將使用此次設定；已開始的傳送無法撤回。")
                    .setNegativeButton("取消",null).setPositiveButton("儲存",(d,w)->commit.run()).show();
            }else commit.run();
        }catch(Exception e){toast("請檢查設定欄位");}
    }
}
