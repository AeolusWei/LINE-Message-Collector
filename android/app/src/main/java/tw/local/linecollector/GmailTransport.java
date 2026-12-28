package tw.local.linecollector;

import android.accounts.Account;
import android.content.Context;
import com.google.android.gms.auth.api.identity.*;
import com.google.android.gms.common.api.Scope;
import com.google.android.gms.tasks.Tasks;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Gmail's send-only scope; access tokens remain in Google Play Services / memory. */
final class GmailTransport {
    static final String SCOPE="https://www.googleapis.com/auth/gmail.send";
    static class AuthorizationNeeded extends IOException {}
    static AuthorizationRequest request(String sender){
        return AuthorizationRequest.builder().setAccount(new Account(sender,"com.google"))
            .setRequestedScopes(Collections.singletonList(new Scope(SCOPE))).setOptOutIncludingGrantedScopes(true).build();
    }
    static boolean authorized(AuthorizationResult r){
        return r!=null&&!r.hasResolution()&&r.getAccessToken()!=null&&r.getGrantedScopes()!=null&&r.getGrantedScopes().contains(SCOPE);
    }
    static JSONObject send(Context c,JSONObject cfg,JSONObject batch)throws Exception{
        String sender=cfg.getString("emailSender"),recipient=cfg.getString("emailRecipient");
        if(!Protocol.validEmail(sender)||!Protocol.validEmail(recipient))throw new IOException("invalid address");
        AuthorizationClient client=Identity.getAuthorizationClient(c);
        AuthorizationResult auth=Tasks.await(client.authorize(request(sender)),35,TimeUnit.SECONDS);
        if(!authorized(auth))throw new AuthorizationNeeded();
        String token=auth.getAccessToken();
        byte[] mime=MailMime.create(sender,recipient,batch);
        JSONObject req=new JSONObject().put("raw",Base64.getUrlEncoder().withoutPadding().encodeToString(mime));
        byte[] data=req.toString().getBytes(StandardCharsets.UTF_8);
        HttpURLConnection h=(HttpURLConnection)new URL("https://gmail.googleapis.com/gmail/v1/users/me/messages/send").openConnection();
        try{
            h.setInstanceFollowRedirects(false);h.setConnectTimeout(20000);h.setReadTimeout(30000);
            h.setRequestMethod("POST");h.setDoOutput(true);h.setFixedLengthStreamingMode(data.length);
            h.setRequestProperty("Authorization","Bearer "+token);
            h.setRequestProperty("Content-Type","application/json; charset=UTF-8");
            try(OutputStream o=h.getOutputStream()){o.write(data);}
            int code=h.getResponseCode();
            if(code==401){
                try{Tasks.await(client.clearToken(ClearTokenRequest.builder().setToken(token).build()),10,TimeUnit.SECONDS);}catch(Exception ignored){}
                throw new AuthorizationNeeded();
            }
            if(code!=200&&code!=201)throw SendFailure.http("Gmail",code);
            try(InputStream in=h.getInputStream()){
                ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[4096];int n;
                while((n=in.read(buf))!=-1){out.write(buf,0,n);if(out.size()>65536)throw new IOException("response too large");}
                JSONObject response=new JSONObject(out.toString("UTF-8"));
                if(response.optString("id").isEmpty())throw new IOException("Gmail no message id");
                return response;
            }
        }finally{h.disconnect();}
    }
}
