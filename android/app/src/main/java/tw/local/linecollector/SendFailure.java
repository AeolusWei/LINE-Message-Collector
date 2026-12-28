package tw.local.linecollector;

import java.io.IOException;
import java.net.*;
import java.util.concurrent.*;

/** Safe diagnostics: only fixed strings, numeric codes and exception class names.
 * Never include server body, URL, account, credentials or message content.
 */
final class SendFailure extends IOException {
    SendFailure(String safe){super(safe);}
    static SendFailure http(String channel,int code){
        String hint=code==403?"（確認 API 啟用／OAuth 權限與配額）":code==429?"（寄信或 API 頻率限制）":
            code>=500?"（伺服器暫時異常）":code==400?"（請求格式或設定有誤）":"";
        return new SendFailure(channel+" HTTP "+code+hint);
    }
    static String describe(Throwable e){
        while(e instanceof ExecutionException&&e.getCause()!=null)e=e.getCause();
        if(e instanceof SendFailure)return e.getMessage();
        if(e instanceof SocketTimeoutException||e instanceof TimeoutException)return "連線或授權逾時";
        if(e instanceof UnknownHostException||e instanceof ConnectException)return "無法連線，請確認網路";
        if(e instanceof com.google.android.gms.common.api.ApiException){
            int code=((com.google.android.gms.common.api.ApiException)e).getStatusCode();
            return "Google 授權服務錯誤 "+code+"（檢查帳號及 OAuth 設定）";
        }
        return e.getClass().getSimpleName();
    }
}
