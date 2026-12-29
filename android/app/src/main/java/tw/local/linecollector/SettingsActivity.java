package tw.local.linecollector;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.provider.DocumentsContract;
import android.text.InputType;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import androidx.documentfile.provider.DocumentFile;
import org.json.*;
import java.util.*;

/** A foreground-only dashboard; all authoritative settings and work remain in Store. */
public final class SettingsActivity extends Activity {
    private static final int PICK=120;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private boolean visible,refreshPending,busy,syncInProgress;
    private JSONObject current;
    private int bg,surface,ink,muted,primary,heroBg,heroInk,heroMuted,outline,danger,dangerBg,warningBg,warningInk;
    private TextView headline,subheading,waiting,nextDue,lastNotice,lastSend,sendDetail,roomsDetail,transportDetail,filterDetail,storageDetail;
    private TextView action,storageFolder;
    private LinearLayout hero;
    private Glyph heroIcon;
    private String healthDetail="";
    private int roomCount;
    private final Runnable poll=new Runnable(){
        @Override public void run(){if(visible){refreshStatus();ui.postDelayed(this,3000L);}}
    };

    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        bg=color(R.color.page);surface=color(R.color.surface);ink=color(R.color.ink);muted=color(R.color.muted);
        primary=color(R.color.primary);heroBg=color(R.color.hero_bg);heroInk=color(R.color.hero_ink);heroMuted=color(R.color.hero_muted);
        outline=color(R.color.outline);danger=color(R.color.danger);dangerBg=color(R.color.danger_bg);
        warningBg=color(R.color.warning_bg);warningInk=color(R.color.warning_ink);
        try{synchronized(Store.LOCK){current=new Store(this).config();}}
        catch(Exception e){new AlertDialog.Builder(this).setTitle("設定無法讀取").setMessage("為避免覆蓋既有設定，本次不啟動。").setPositiveButton("關閉",(d,w)->finish()).show();return;}

        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(bg);
        LinearLayout page=column();int horizontal=dp(20);
        page.setPadding(horizontal,dp(14),horizontal,dp(24));scroll.addView(page,new ScrollView.LayoutParams(-1,-2));
        setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((v,i)->{
            page.setPadding(horizontal+i.getSystemWindowInsetLeft(),dp(14)+i.getSystemWindowInsetTop(),
                horizontal+i.getSystemWindowInsetRight(),dp(24)+i.getSystemWindowInsetBottom());return i;
        });

        LinearLayout header=row();header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=txt("LINE 訊息收集器",24,ink,true);header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        TextView close=txt("關閉",14,primary,true);close.setGravity(Gravity.CENTER);close.setMinWidth(dp(60));close.setMinHeight(dp(48));
        clickable(close,0,bg,16);close.setOnClickListener(v->finish());header.addView(close);
        add(page,header,0);

        hero=column();hero.setPadding(dp(20),dp(18),dp(20),dp(19));hero.setBackground(shape(heroBg,24,0));
        LinearLayout status=row();status.setGravity(Gravity.CENTER_VERTICAL);
        heroIcon=new Glyph("check",heroInk);status.addView(heroIcon,new LinearLayout.LayoutParams(dp(30),dp(30)));
        headline=txt("讀取狀態中",22,heroInk,true);LinearLayout.LayoutParams h=new LinearLayout.LayoutParams(0,-2,1);h.leftMargin=dp(10);status.addView(headline,h);
        Glyph settings=new Glyph("settings",heroMuted);settings.setContentDescription("通知與監聽設定");status.addView(settings,new LinearLayout.LayoutParams(dp(24),dp(24)));
        add(hero,status,0);
        subheading=txt("正在確認通知監聽",13,heroMuted,false);add(hero,subheading,6);
        line(hero,16,outline);
        LinearLayout metrics=row();metrics.setBaselineAligned(false);
        LinearLayout left=column(),right=column();left.setPadding(0,0,dp(10),0);right.setPadding(dp(12),0,0,0);
        metrics.addView(left,new LinearLayout.LayoutParams(0,-2,1));
        View bar=new View(this);bar.setBackgroundColor(outline);metrics.addView(bar,new LinearLayout.LayoutParams(dp(1),-1));
        metrics.addView(right,new LinearLayout.LayoutParams(0,-2,1));
        add(left,txt("待傳送訊息",13,heroMuted,false),0);waiting=txt("—",30,heroInk,true);add(left,waiting,4);
        add(right,txt("下次預定上傳",13,heroMuted,false),0);nextDue=txt("—",22,heroInk,true);add(right,nextDue,5);
        add(hero,metrics,15);hero.setOnClickListener(v->showHealth());add(page,hero,12);

        LinearLayout activity=column();activity.setBackground(shape(surface,20,outline));activity.setPadding(dp(16),dp(7),dp(16),dp(10));
        lastNotice=valueRow(activity,"最後通知（本次）");line(activity,0,outline);lastSend=valueRow(activity,"最後成功上傳");
        sendDetail=txt("",12,muted,false);add(activity,sendDetail,0);add(page,activity,14);

        LinearLayout settingsList=column();settingsList.setBackground(shape(surface,20,outline));
        roomsDetail=settingRow(settingsList,"rooms","聊天室白名單",this::choose);
        lineInset(settingsList);transportDetail=settingRow(settingsList,"cloud","傳送設定",this::showTransport);
        lineInset(settingsList);filterDetail=settingRow(settingsList,"filter","訊息篩選",this::showFilters);
        lineInset(settingsList);storageDetail=settingRow(settingsList,"folder","儲存與維護",this::showStorage);
        add(page,settingsList,18);

        action=txt("",16,danger,true);action.setGravity(Gravity.CENTER);action.setMinHeight(dp(54));action.setPadding(dp(14),dp(10),dp(14),dp(10));
        action.setOnClickListener(v->{if(busy)return;if(current.optBoolean("enabled"))stopNow();else startNow();});
        add(page,action,20);
        TextView version=txt("LINE Message Collector  ·  v"+Protocol.VERSION,12,muted,false);version.setGravity(Gravity.CENTER);add(page,version,17);
        renderConfig();renderHealth(current.optBoolean("enabled"),ListenerHealth.granted(this),Store.connected);
    }
    @Override protected void onResume(){
        super.onResume();if(current==null)return;visible=true;
        Store.IO.execute(()->{synchronized(Store.LOCK){
            Store s=new Store(this);
            try{
                JSONObject cfg=s.config();
                if(cfg.optBoolean("enabled")){
                    HealthWorker.schedule(s.c,true);
                    ClockScheduler.ensure(s,cfg,false,false);
                    ListenerHealth.check(s,cfg,"dashboard_resume",false);
                }else RuntimeControl.apply(s,cfg,false);
            }catch(Exception e){s.log("[Dashboard ERROR] "+e.getClass().getSimpleName());}
        }});
        ui.removeCallbacks(poll);poll.run();
    }
    @Override protected void onPause(){visible=false;ui.removeCallbacks(poll);super.onPause();}
    @Override protected void onDestroy(){ui.removeCallbacks(poll);super.onDestroy();}

    private int color(int id){return getColor(id);}
    private int dp(float x){return (int)(x*getResources().getDisplayMetrics().density+.5f);}
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);return l;}
    private TextView txt(String text,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(text);t.setTextSize(size);t.setTextColor(color);
        if(bold)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));return t;
    }
    private GradientDrawable shape(int fill,int radius,int stroke){
        GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setCornerRadius(dp(radius));if(stroke!=0)d.setStroke(dp(1),stroke);return d;
    }
    private void clickable(View view,int border,int fill,int radius){
        int ripple=(primary&0x00ffffff)|0x22000000;
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple),shape(fill,radius,border),shape(0xffffffff,radius,0)));
    }
    private void add(LinearLayout parent,View v,int top){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(top);parent.addView(v,lp);}
    private void line(LinearLayout p,int margin,int color){View v=new View(this);v.setBackgroundColor(color);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(1));lp.topMargin=dp(margin);p.addView(v,lp);}
    private void lineInset(LinearLayout p){View v=new View(this);v.setBackgroundColor(outline);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(1));lp.leftMargin=dp(60);lp.rightMargin=dp(16);p.addView(v,lp);}
    private TextView valueRow(LinearLayout p,String key){
        LinearLayout r=row();r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(0,dp(9),0,dp(9));
        r.addView(txt(key,13,muted,false),new LinearLayout.LayoutParams(0,-2,1));TextView value=txt("—",13,ink,true);value.setGravity(Gravity.END);r.addView(value,new LinearLayout.LayoutParams(0,-2,1.35f));add(p,r,0);return value;
    }
    private TextView settingRow(LinearLayout parent,String kind,String title,Runnable run){
        LinearLayout r=row();r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(16),dp(15),dp(14),dp(15));r.setMinimumHeight(dp(75));
        clickable(r,0,surface,20);
        Glyph icon=new Glyph(kind,primary);icon.setBackground(shape(heroBg,12,0));icon.setPadding(dp(8),dp(8),dp(8),dp(8));r.addView(icon,new LinearLayout.LayoutParams(dp(38),dp(38)));
        LinearLayout words=column();LinearLayout.LayoutParams w=new LinearLayout.LayoutParams(0,-2,1);w.leftMargin=dp(12);w.rightMargin=dp(6);r.addView(words,w);
        add(words,txt(title,16,ink,true),0);TextView detail=txt("",13,muted,false);add(words,detail,4);
        Glyph arrow=new Glyph("arrow",muted);r.addView(arrow,new LinearLayout.LayoutParams(dp(18),dp(22)));
        r.setOnClickListener(v->{if(!busy)run.run();});add(parent,r,0);return detail;
    }
    private void renderConfig(){
        JSONObject cfg=current;boolean enabled=cfg.optBoolean("enabled"),gas="gas".equals(Protocol.mode(cfg));
        roomsDetail.setText("已選擇 "+Protocol.ids(cfg.optJSONArray("chatIds")).size()+" 個聊天室 · 共 "+roomCount+" 個");
        transportDetail.setText(gas?"Google Apps Script · 每 "+intervalLabel(cfg.optInt("uploadMinutes",60)):"本機暫存 · 不傳送");
        ArrayList<String> filters=new ArrayList<>();
        if(cfg.optBoolean("ignoreSticker",true))filters.add("貼圖");if(cfg.optBoolean("ignoreEmoji",true))filters.add("LINE 表情符號");if(cfg.optBoolean("ignorePhoto",true))filters.add("照片通知");
        filterDetail.setText(filters.isEmpty()?"全部保留":"略過 "+TextUtils.join("、",filters));
        storageDetail.setText("Archive "+daysLabel(cfg.optInt("archiveRetentionDays",7))+" · LOG "+daysLabel(cfg.optInt("logRetentionDays",7)));
        action.setText(enabled?"停止收集與傳送":"啟用收集與傳送");action.setTextColor(enabled?danger:color(R.color.on_primary));
        clickable(action,enabled?danger:0,enabled?dangerBg:primary,16);
    }
    private static String intervalLabel(int mins){return mins%60==0?(mins/60)+" 小時":mins+" 分鐘";}
    private static String daysLabel(int days){return days==0?"不清理":days+" 天";}
    private static String at(long time){return time>0?Protocol.time(time):"尚無";}
    private static String nextLabel(long due,long now){
        if(due<=0)return "尚未排程";
        java.time.ZoneId zone=java.time.ZoneId.systemDefault();
        java.time.ZonedDateTime value=java.time.Instant.ofEpochMilli(due).atZone(zone);
        java.time.LocalDate today=java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        String prefix=value.toLocalDate().equals(today)?"":value.toLocalDate().equals(today.plusDays(1))?"明日 ":value.format(java.time.format.DateTimeFormatter.ofPattern("MM/dd "));
        return prefix+value.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))+(due<=now?"\n等待系統":"");
    }
    private void renderHealth(boolean enabled,boolean granted,boolean connected){
        boolean running=enabled&&granted&&connected;
        int fill=running?heroBg:enabled?warningBg:surface;
        int fg=running?heroInk:enabled?warningInk:ink;
        hero.setBackground(shape(fill,24,enabled?0:outline));heroIcon.kind=running?"check":enabled?"alert":"pause";heroIcon.tint=fg;heroIcon.invalidate();
        headline.setText(running?"收集器運作中":!enabled?"收集器已停止":!granted?"通知存取未授權":"等待監聽連線");headline.setTextColor(fg);
        subheading.setText((!enabled?"監聽及排程已停止":!granted?"點按設定通知存取":connected?"通知監聽已連線":"等待系統回呼／自動重連")+
            (enabled?"  ·  "+("gas".equals(Protocol.mode(current))?"GAS 傳送已啟用":"本機暫存"):""));
        subheading.setTextColor(fg);waiting.setTextColor(fg);nextDue.setTextColor(fg);
    }
    private static final class Snapshot{
        JSONObject cfg;boolean granted,connected;int rooms;String waiting,notice,sent,detail,health,next;
    }
    private void refreshStatus(){
        if(refreshPending||busy)return;refreshPending=true;
        Store.IO.execute(()->{
            Snapshot snap=new Snapshot();
            try{synchronized(Store.LOCK){
                Store s=new Store(this);JSONObject cfg=s.config();snap.cfg=cfg;snap.granted=ListenerHealth.granted(s.c);snap.connected=Store.connected;
                snap.rooms=s.chats().length();snap.waiting=s.queue.waitingRows()+" 則";
                JSONObject st=s.read(new java.io.File(s.root,"status.json"),new JSONObject()),sent=s.sendStatus();
                snap.notice=at(Math.max(Store.lastLine,st.optLong("lastLine")));snap.sent=at(sent.optLong("lastSuccess"));
                boolean enabled=cfg.optBoolean("enabled"),gas=Protocol.sendingEnabled(cfg);long now=System.currentTimeMillis();
                snap.next=gas?nextLabel(ClockScheduler.due(s),now):"—";
                String state=sent.optString("result");
                snap.detail=!enabled?"已停止":!gas?"僅本機暫存":!"gas".equals(sent.optString("mode"))?"等待首次傳送":
                    "ok".equals(state)?"最近傳送成功 · "+sent.optInt("lastCount")+" 則":"error".equals(state)?"失敗，等待重試："+sent.optString("detail"):"等待傳送";
                snap.health="通知存取權限："+(snap.granted?"已授權":"未授權")+"\n監聽："+ListenerHealth.display(enabled,snap.granted,now)+
                    "\nPID："+android.os.Process.myPid()+"\n最後健康檢查："+at(ListenerHealth.lastCheck)+"\n最後重連請求："+at(ListenerHealth.lastRequest)+
                    "\n本次程序：接收 "+Store.counters.getOrDefault("received",0L)+"｜儲存 "+Store.counters.getOrDefault("saved",0L)+"｜重複 "+Store.counters.getOrDefault("duplicate",0L);
            }}catch(Exception e){snap.cfg=null;}
            runOnUiThread(()->{
                refreshPending=false;if(!visible||busy||isFinishing()||isDestroyed())return;
                if(snap.cfg==null){sendDetail.setText("狀態暫時無法讀取");return;}
                current=snap.cfg;roomCount=snap.rooms;healthDetail=snap.health;renderConfig();
                renderHealth(current.optBoolean("enabled"),snap.granted,snap.connected);
                waiting.setText(snap.waiting);nextDue.setText(snap.next);lastNotice.setText(snap.notice);lastSend.setText(snap.sent);sendDetail.setText(snap.detail);
            });
        });
    }
    private void toast(String s){if(!isDestroyed())Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    private interface Edit{void apply(JSONObject cfg)throws Exception;}
    private void commit(Edit edit,boolean closing){
        if(busy)return;busy=true;action.setEnabled(false);
        Store.IO.execute(()->{
            String error=null;JSONObject saved=null;
            try{synchronized(Store.LOCK){
                Store s=new Store(this);JSONObject old=s.config();JSONObject cfg=new JSONObject(old.toString());edit.apply(cfg);
                boolean was=old.optBoolean("enabled"),enabled=cfg.optBoolean("enabled");
                boolean changedDestination=!Protocol.mode(old).equals(Protocol.mode(cfg))||
                    !old.optString("url").equals(cfg.optString("url"))||!old.optString("token").equals(cfg.optString("token"));
                s.config(cfg);saved=cfg;
                s.log("[Settings] 收集="+enabled+" 傳送="+Protocol.mode(cfg)+" 診斷="+cfg.optBoolean("diagnosticEnabled"));
                RuntimeControl.apply(s,cfg,!was&&enabled);
                if(was&&enabled&&changedDestination&&Protocol.sendingEnabled(cfg))ClockScheduler.ensure(s,cfg,true,false);
            }}catch(Exception e){error="設定或排程儲存失敗，請確認後重試";}
            final JSONObject result=saved;final String failure=error;
            runOnUiThread(()->{
                busy=false;action.setEnabled(true);if(isDestroyed())return;
                if(result!=null){current=result;renderConfig();updateStorageLabel();}if(failure!=null)toast(failure);
                else if(closing){toast("已停止收集與傳送");finishAndRemoveTask();return;}
                refreshStatus();
            });
        });
    }
    private void showHealth(){
        LinearLayout p=form();add(p,txt(healthDetail.isEmpty()?"正在讀取監聽狀態":healthDetail,14,ink,false),0);
        add(p,txt("手機需收到 LINE 通知；請確認聊天室通知及電腦版的提醒設定。",13,muted,false),12);
        Button grant=formButton("開啟系統通知存取設定",()->startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        add(p,grant,8);add(p,formButton("立即檢查／重新連線",()->{ListenerHealth.checkAsync(this,"manual",true);toast("已提交監聽檢查");}),4);
        showForm("監聽與通知",p,false,null);
    }
    private void startNow(){
        if(!ListenerHealth.granted(this)){
            new AlertDialog.Builder(this).setTitle("啟用前請授權").setMessage("需要通知存取權限才能收集 LINE 通知。")
                .setNegativeButton("取消",null).setPositiveButton("通知授權",(d,w)->startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))).show();return;
        }
        if("gas".equals(Protocol.mode(current))&&(!Protocol.validUrl(current.optString("url"))||current.optString("token").length()<32)){showTransport();return;}
        new AlertDialog.Builder(this).setTitle("啟用收集與傳送？").setMessage("目前："+("gas".equals(Protocol.mode(current))?"GAS":"本機暫存")+"\n白名單 "+Protocol.ids(current.optJSONArray("chatIds")).size()+" 個聊天室。")
            .setNegativeButton("取消",null).setPositiveButton("啟用",(d,w)->commit(cfg->cfg.put("enabled",true),false)).show();
    }
    private void stopNow(){
        new AlertDialog.Builder(this).setTitle("停止收集與傳送？")
            .setMessage("立即停止監聽、重連及傳送排程。設定及待傳檔案保留；已開始的傳送可能完成。")
            .setNegativeButton("取消",null).setPositiveButton("停止",(d,w)->commit(cfg->cfg.put("enabled",false),true)).show();
    }

    private LinearLayout form(){LinearLayout p=column();p.setPadding(dp(22),dp(8),dp(22),dp(6));return p;}
    private Button formButton(String title,Runnable run){Button b=new Button(this);b.setAllCaps(false);b.setText(title);b.setTextColor(primary);b.setOnClickListener(v->run.run());return b;}
    private EditText input(LinearLayout p,String title,String value,int type){
        add(p,txt(title,13,muted,true),12);EditText e=new EditText(this);e.setInputType(type);e.setSingleLine(true);e.setText(value);e.setTextColor(ink);e.setTextSize(15);add(p,e,2);return e;
    }
    private Switch toggle(LinearLayout p,String label,boolean checked){
        Switch s=new Switch(this);s.setText(label);s.setTextColor(ink);s.setTextSize(15);s.setChecked(checked);s.setMinHeight(dp(52));add(p,s,2);return s;
    }
    private interface SaveForm{boolean save();}
    private void showForm(String title,LinearLayout p,boolean editable,SaveForm save){
        ScrollView scroll=new ScrollView(this);scroll.addView(p);
        AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle(title).setView(scroll).setNegativeButton(editable?"取消":"關閉",null);
        if(editable)b.setPositiveButton("儲存",null);
        AlertDialog dialog=b.create();dialog.show();
        if(editable)dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v->{if(save.save())dialog.dismiss();});
    }
    private void showTransport(){
        LinearLayout p=form();JSONObject cfg=current;
        RadioGroup modes=new RadioGroup(this);modes.setOrientation(RadioGroup.VERTICAL);
        RadioButton local=new RadioButton(this),gas=new RadioButton(this);
        local.setId(View.generateViewId());local.setText("本機暫存（不傳送）");gas.setId(View.generateViewId());gas.setText("Google Apps Script");modes.addView(local);modes.addView(gas);modes.check("gas".equals(Protocol.mode(cfg))?gas.getId():local.getId());add(p,modes,0);
        LinearLayout fields=column();
        EditText url=input(fields,"GAS /exec 網址",cfg.optString("url"),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        EditText token=input(fields,"UPLOAD_TOKEN",cfg.optString("token"),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText mins=input(fields,"固定上傳間隔（分鐘，15–1440）",String.valueOf(cfg.optInt("uploadMinutes",60)),InputType.TYPE_CLASS_NUMBER);
        add(fields,txt("以當地午夜為起點：60 分鐘為整點；120 分鐘為 00:00、02:00、04:00…。休眠可能延遲，不會改變時刻。由 GAS 設定 Drive 或 Email。",13,muted,false),8);
        add(p,fields,0);fields.setVisibility(gas.isChecked()?View.VISIBLE:View.GONE);
        modes.setOnCheckedChangeListener((r,id)->fields.setVisibility(id==gas.getId()?View.VISIBLE:View.GONE));
        showForm("傳送設定",p,true,()->{
            String mode=gas.isChecked()?"gas":"none",u=url.getText().toString().trim(),t=token.getText().toString().trim();
            int m;try{m=Integer.parseInt(mins.getText().toString());}catch(Exception e){mins.setError("請輸入分鐘");return false;}
            if(m<15||m>1440){mins.setError("範圍 15–1440");return false;}
            if("gas".equals(mode)&&!Protocol.validUrl(u)){url.setError("需為 Apps Script /exec 網址");return false;}
            if("gas".equals(mode)&&t.length()<32){token.setError("TOKEN 至少 32 字元");return false;}
            Runnable apply=()->commit(c->c.put("mode",mode).put("url",u).put("token",t).put("uploadMinutes",m),false);
            if(current.optBoolean("enabled")&&"gas".equals(mode)&&(!"gas".equals(Protocol.mode(current))||!u.equals(current.optString("url"))||!t.equals(current.optString("token")))){
                new AlertDialog.Builder(this).setTitle("確認 GAS 傳送").setMessage("既有待傳批次及白名單訊息將傳送至此次設定的 GAS。")
                    .setNegativeButton("取消",null).setPositiveButton("確認",(d,w)->apply.run()).show();
            }else apply.run();return true;
        });
    }
    private void showFilters(){
        LinearLayout p=form();Switch sticker=toggle(p,"略過貼圖",current.optBoolean("ignoreSticker",true)),emoji=toggle(p,"略過 LINE 表情符號",current.optBoolean("ignoreEmoji",true)),photo=toggle(p,"略過照片通知",current.optBoolean("ignorePhoto",true));
        add(p,txt("純 Unicode Emoji 與含文字的表情訊息仍會保留。照片與貼圖只含通知文字，不含圖檔。",13,muted,false),8);
        showForm("訊息篩選",p,true,()->{commit(c->c.put("ignoreSticker",sticker.isChecked()).put("ignoreEmoji",emoji.isChecked()).put("ignorePhoto",photo.isChecked()),false);return true;});
    }
    private void showStorage(){
        LinearLayout p=form();add(p,txt("診斷副本（選用）",13,muted,true),0);
        storageFolder=txt("",15,ink,false);updateStorageLabel();add(p,storageFolder,6);
        add(p,txt("訊息保存在 App 私有空間，不需文件夾授權。需要查閱聊天室清單或 LOG 時，按同步才選擇 Documents/LINECollector。授權後會定期更新副本。",13,muted,false),6);
        EditText archive=input(p,"Archive 保留天數（0 不清理）",String.valueOf(current.optInt("archiveRetentionDays",7)),InputType.TYPE_CLASS_NUMBER);
        EditText logs=input(p,"LOG 保留天數（0 不清理）",String.valueOf(current.optInt("logRetentionDays",7)),InputType.TYPE_CLASS_NUMBER);
        Switch diagnostic=toggle(p,"詳細通知診斷（僅本機）",current.optBoolean("diagnosticEnabled"));
        add(p,formButton("同步聊天室及 LOG 副本",this::sync),5);
        showForm("儲存與維護",p,true,()->{
            try{int a=Integer.parseInt(archive.getText().toString()),l=Integer.parseInt(logs.getText().toString());
                if(a<0||a>365||l<0||l>365){toast("天數範圍為 0–365");return false;}
                commit(c->c.put("archiveRetentionDays",a).put("logRetentionDays",l).put("diagnosticEnabled",diagnostic.isChecked()),false);return true;
            }catch(NumberFormatException e){toast("請輸入保留天數");return false;}
        });
    }
    private void updateStorageLabel(){
        if(storageFolder!=null)storageFolder.setText(current.optString("folderUri").isEmpty()?"尚未設定（不影響收集及傳送）":"Documents/LINECollector/");
    }
    private void pickFolder(){
        if(isFinishing()||isDestroyed())return;
        new AlertDialog.Builder(this).setTitle("同步診斷副本")
            .setMessage("請在內部儲存空間的 Documents 中建立並選擇 LINECollector 專用資料夾。新授權的資料夾需為空白。取消不影響收集及傳送。")
            .setNegativeButton("取消",null).setPositiveButton("選擇資料夾",(d,w)->{
                Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                i.putExtra(DocumentsContract.EXTRA_INITIAL_URI,Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADocuments"));
                try{startActivityForResult(i,PICK);}catch(ActivityNotFoundException e){toast("裝置不支援資料夾選擇");}
            }).show();
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=PICK||result!=RESULT_OK||data==null||data.getData()==null||syncInProgress)return;
        Uri u=data.getData();
        syncInProgress=true;
        Store.IO.execute(()->{
            String failure=null;JSONObject saved=null;
            try{synchronized(Store.LOCK){
                Store s=new Store(this);JSONObject cfg=s.config();
                if(!"com.android.externalstorage.documents".equals(u.getAuthority())||!"primary:Documents/LINECollector".equals(DocumentsContract.getTreeDocumentId(u)))
                    throw new java.io.IOException("請選擇內部儲存空間 Documents/LINECollector");
                DocumentFile d=DocumentFile.fromTreeUri(this,u);
                if(d==null||!d.isDirectory()||!d.canWrite())throw new java.io.IOException("資料夾無法寫入");
                if(!u.toString().equals(cfg.optString("folderUri"))&&d.listFiles().length!=0)
                    throw new java.io.IOException("請使用全新的空資料夾，避免覆蓋舊檔");
                getContentResolver().takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                cfg.put("folderUri",u.toString());s.config(cfg);saved=cfg;
                s.cleanup(cfg);s.export(cfg,true);
            }}catch(java.io.IOException e){failure=e.getMessage();}catch(Exception e){failure="無法保存授權或同步副本，請重試";}
            final String error=failure;final JSONObject resultCfg=saved;
            runOnUiThread(()->{syncInProgress=false;if(isFinishing()||isDestroyed())return;
                if(resultCfg!=null){current=resultCfg;renderConfig();updateStorageLabel();}
                toast(error==null?"已同步聊天室及 LOG":error);refreshStatus();
            });
        });
    }
    private void sync(){
        if(syncInProgress)return;syncInProgress=true;
        Store.IO.execute(()->{
            boolean choose=false,ok=false;
            try{synchronized(Store.LOCK){
                Store s=new Store(this);JSONObject cfg=s.config();
                choose=s.exportFolder(cfg.optString("folderUri"))==null;
                if(!choose){s.cleanup(cfg);s.export(cfg,true);ok=true;}
            }}catch(Exception ignored){}
            final boolean pick=choose,done=ok;runOnUiThread(()->{
                syncInProgress=false;if(isFinishing()||isDestroyed())return;
                if(pick)pickFolder();else toast(done?"已同步聊天室及 LOG":"同步失敗，請重試");
            });
        });
    }
    private void choose(){
        Store.IO.execute(()->{
            try{
                JSONObject chats;Set<String> selected;
                synchronized(Store.LOCK){Store s=new Store(this);chats=s.chats();selected=Protocol.ids(s.config().optJSONArray("chatIds"));}
                Set<String> all=new TreeSet<>(selected);Iterator<String> keys=chats.keys();while(keys.hasNext()){String k=keys.next();if(Protocol.validId(k))all.add(k);}
                List<String> ids=new ArrayList<>(all);java.text.Collator collator=java.text.Collator.getInstance(Locale.TAIWAN);
                ids.sort(Comparator.<String>comparingInt(k->selected.contains(k)?0:1).thenComparingInt(k->{JSONObject r=chats.optJSONObject(k);return Protocol.typeOrder(r==null?Protocol.chatType(k,false):r.optString("chatType"));})
                    .thenComparing(k->Protocol.roomLabel(k,chats.optJSONObject(k)),collator).thenComparing(k->k));
                String[] labels=new String[ids.size()];boolean[] checks=new boolean[ids.size()];
                for(int i=0;i<ids.size();i++){String k=ids.get(i);labels[i]=Protocol.roomLabel(k,chats.optJSONObject(k));checks[i]=selected.contains(k);}
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed()||busy)return;if(ids.isEmpty()){toast("尚無已登錄聊天室。先啟用監聽並等待 LINE 通知。");return;}
                    AlertDialog dialog=new AlertDialog.Builder(this).setTitle("聊天室白名單").setMultiChoiceItems(labels,checks,(d,i,b)->checks[i]=b)
                        .setNegativeButton("取消",null).setNeutralButton("清空",null)
                        .setPositiveButton("儲存",(d,w)->{JSONArray arr=new JSONArray();for(int i=0;i<checks.length;i++)if(checks[i])arr.put(ids.get(i));commit(c->c.put("chatIds",arr),false);}).show();
                    dialog.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener(v->{Arrays.fill(checks,false);for(int i=0;i<checks.length;i++)dialog.getListView().setItemChecked(i,false);});
                    dialog.getListView().setOnItemLongClickListener((parent,v,pos,id)->{new AlertDialog.Builder(this).setTitle(labels[pos]).setMessage(ids.get(pos)).setPositiveButton("關閉",null).show();return true;});
                });
            }catch(Exception e){runOnUiThread(()->toast("聊天室清單無法讀取"));}
        });
    }
    /** Small, resolution-independent monochrome dashboard glyphs, no bitmap assets. */
    private final class Glyph extends View{
        String kind;int tint;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        Glyph(String kind,int tint){super(SettingsActivity.this);this.kind=kind;this.tint=tint;setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);}
        void line(Canvas c,float x,float y,float a,float b){c.drawLine(x,y,a,b,p);}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);float w=getWidth()-getPaddingLeft()-getPaddingRight(),h=getHeight()-getPaddingTop()-getPaddingBottom(),side=Math.min(w,h);
            c.save();c.translate(getPaddingLeft()+(w-side)/2,getPaddingTop()+(h-side)/2);c.scale(side/24,side/24);
            p.setColor(tint);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.9f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
            switch(kind){
                case "check":c.drawCircle(12,12,10,p);line(c,7,12,10.5f,15.5f);line(c,10.5f,15.5f,17,9);break;
                case "alert":c.drawCircle(12,12,10,p);line(c,12,6.5f,12,13);c.drawPoint(12,17,p);break;
                case "pause":c.drawCircle(12,12,10,p);line(c,9,8,9,16);line(c,15,8,15,16);break;
                case "settings":c.drawCircle(12,12,4,p);c.drawCircle(12,12,9,p);for(int i=0;i<8;i++){c.save();c.rotate(i*45,12,12);line(c,12,1.5f,12,4);c.restore();}break;
                case "rooms":c.drawRoundRect(2,3,18,15,3,3,p);line(c,5,15,5,19);line(c,5,19,9,15);line(c,7,8,13,8);line(c,7,11,14,11);line(c,21,9,21,18);line(c,21,18,13,18);break;
                case "cloud":c.drawArc(3,8,21,22,25,270,false,p);c.drawArc(8,2,19,15,166,191,false,p);line(c,12,19,12,9);line(c,12,9,8,13);line(c,12,9,16,13);break;
                case "filter":line(c,3,6,21,6);line(c,6,12,18,12);line(c,10,18,14,18);break;
                case "folder":c.drawRoundRect(2,6,22,20,2,2,p);line(c,4,6,4,3);line(c,4,3,10,3);line(c,10,3,13,6);break;
                case "arrow":line(c,9,5,15,12);line(c,15,12,9,19);break;
            }c.restore();
        }
    }
}
