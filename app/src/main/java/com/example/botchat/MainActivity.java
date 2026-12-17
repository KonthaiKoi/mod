package com.example.botchat;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.security.keystore.*;
import android.text.InputType;
import android.text.util.Linkify;
import android.view.*;
import android.widget.*;
import okhttp3.*;
import org.json.*;
import java.io.*;
import java.security.KeyStore;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

public class MainActivity extends Activity {
    static final int BG=0xFF313338, SIDE=0xFF2B2D31, DARK=0xFF1E1F22, FG=0xFFDBDEE1, MUTED=0xFF949BA4, BLUE=0xFF5865F2;
    final OkHttpClient http=new OkHttpClient();
    final Handler ui=new Handler(Looper.getMainLooper());
    SharedPreferences prefs;
    String token="", guild="", channel="", replyTo="", editId="", lastSeen="", status="online", botId="";
    int screen=0, generation=0;
    boolean visible=false, heartbeatAck=true;
    long heartbeatMs=0, typedAt=0;
    Object sequence=JSONObject.NULL;
    WebSocket socket;
    Runnable heartbeat, poll;
    LinearLayout root, messages;
    ScrollView scroll;
    EditText input;
    TextView typing;
    interface Done { void run(String body) throws Exception; }

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        prefs=getSharedPreferences("botchat_v2",MODE_PRIVATE);
        status=prefs.getString("status","online");botId=prefs.getString("botId","");
        try { token=unseal(prefs.getString("token","")); } catch(Exception e) { prefs.edit().remove("token").apply(); }
        guild=prefs.getString("guild","");
        if(token.isEmpty() || guild.isEmpty()) login(); else loadServer();
    }
    @Override protected void onStart(){super.onStart();visible=true;connect();if(screen==3)startPolling();}
    @Override protected void onStop(){super.onStop();visible=false;stopPolling();disconnect();}
    int dp(int n){return (int)(n*getResources().getDisplayMetrics().density);}
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    LinearLayout column(int color){LinearLayout x=new LinearLayout(this);x.setOrientation(1);x.setBackgroundColor(color);return x;}
    TextView label(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setPadding(dp(12),dp(8),dp(12),dp(8));return t;}
    TextView button(String s,Runnable r){TextView t=label(s,14,Color.WHITE);GradientDrawable d=new GradientDrawable();d.setColor(BLUE);d.setCornerRadius(dp(8));t.setBackground(d);t.setGravity(Gravity.CENTER);t.setOnClickListener(v->r.run());return t;}
    EditText field(String hint){EditText e=new EditText(this);e.setHint(hint);e.setTextColor(FG);e.setHintTextColor(MUTED);return e;}
    void page(String title){generation++;stopPolling();root=column(BG);TextView h=label(title,19,Color.WHITE);h.setBackgroundColor(DARK);root.addView(h);setContentView(root);}
    LinearLayout addScroll(LinearLayout parent){ScrollView s=new ScrollView(this);LinearLayout c=column(SIDE);s.addView(c);parent.addView(s,new LinearLayout.LayoutParams(-1,0,1));scroll=s;return c;}

    SecretKey key() throws Exception {
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(ks.containsAlias("botchat_v2_aes"))return (SecretKey)ks.getKey("botchat_v2_aes",null);
        KeyGenerator g=KeyGenerator.getInstance("AES","AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder("botchat_v2_aes",KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes("GCM").setEncryptionPaddings("NoPadding").build());
        return g.generateKey();
    }
    String seal(String plain) throws Exception {
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key());
        return android.util.Base64.encodeToString(c.getIV(),2)+":"+android.util.Base64.encodeToString(c.doFinal(plain.getBytes("UTF-8")),2);
    }
    String unseal(String stored) throws Exception {
        if(stored.isEmpty())return "";
        String[] p=stored.split(":");Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,android.util.Base64.decode(p[0],2)));
        return new String(c.doFinal(android.util.Base64.decode(p[1],2)),"UTF-8");
    }

    void login(){
        screen=0;page("BotChat • ตั้งค่าบอท");
        LinearLayout c=addScroll(root);c.setPadding(dp(16),dp(16),dp(16),dp(16));
        c.addView(label("เชื่อมต่อ Discord Bot",22,Color.WHITE));
        EditText t=field("Bot Token");t.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText g=field("Server ID");g.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_CLASS_NUMBER);
        t.setText(token);g.setText(guild);c.addView(t);c.addView(g);
        c.addView(button("ตรวจสอบและบันทึก",()->{
            String nt=t.getText().toString().trim(),ng=g.getText().toString().trim();
            if(nt.isEmpty()||ng.isEmpty()){toast("กรอก Bot Token และ Server ID ให้ครบ");return;}
            token=nt;guild=ng;
            api("GET","/users/@me",null,r->{
                try{JSONObject me=new JSONObject(r);botId=me.optString("id");prefs.edit().putString("token",seal(token)).putString("guild",guild).putString("botId",botId).apply();toast("เชื่อมต่อบอท "+me.optString("username")+" สำเร็จ");loadServer();}
                catch(Exception e){toast("บันทึก Token ไม่สำเร็จ");}
            });
        }));
        c.addView(label("Token จะถูกเข้ารหัสด้วย Android Keystore ในเครื่องนี้ ไม่ควรแชร์ Token ให้ใคร และควรใช้บอททดสอบก่อน",12,MUTED));
    }
    void loadServer(){
        screen=1;page("เซิร์ฟเวอร์");
        LinearLayout c=addScroll(root);
        c.addView(button("ตั้งค่าบัญชี / เปลี่ยนเซิร์ฟเวอร์",()->login()));
        api("GET","/guilds/"+guild,null,r->{
            JSONObject g=new JSONObject(r);c.addView(label(g.optString("name"),22,Color.WHITE));
            c.addView(label("Server ID: "+guild,12,MUTED));
            c.addView(button("โหลดช่องแชต",()->loadChannels()));
            c.addView(button("สถานะบอท: "+status+"  • เปลี่ยนสถานะ",()->chooseStatus()));
            c.addView(button("ออกจากระบบและลบ Token",()->logout()));
        });
    }
    void logout(){new AlertDialog.Builder(this).setMessage("ลบ Token ที่บันทึกไว้?").setPositiveButton("ลบ",(d,w)->{prefs.edit().clear().apply();token="";guild="";login();}).setNegativeButton("ยกเลิก",null).show();}
    void chooseStatus(){
        String[] a={"online","idle","dnd","invisible"};
        new AlertDialog.Builder(this).setTitle("สถานะบอท").setItems(a,(d,i)->{status=a[i];prefs.edit().putString("status",status).apply();try{if(socket!=null)socket.send(new JSONObject().put("op",3).put("d",new JSONObject().put("since",JSONObject.NULL).put("activities",new JSONArray()).put("status",status).put("afk",false)).toString());}catch(Exception ignored){}loadServer();}).show();
    }
    void loadChannels(){
        screen=2;page("ช่องแชต");
        LinearLayout c=addScroll(root);
        c.addView(button("กลับเซิร์ฟเวอร์",()->loadServer()));
        api("GET","/guilds/"+guild+"/channels",null,r->{
            JSONArray a=new JSONArray(r);ArrayList<JSONObject> all=new ArrayList<>();
            for(int i=0;i<a.length();i++)all.add(a.getJSONObject(i));
            all.sort((x,y)->x.optInt("position")-y.optInt("position"));
            for(JSONObject o:all)if(o.optInt("type")==4)c.addView(label("▾ "+o.optString("name"),12,MUTED));
            for(JSONObject o:all){int type=o.optInt("type");if(type!=0&&type!=5)continue;String parent=o.optString("parent_id","");String prefix=parent.isEmpty()?"#  ":"   #  ";String id=o.getString("id"),name=o.optString("name");TextView row=label(prefix+name,15,FG);row.setOnClickListener(v->openChat(id,name));c.addView(row);}
        });
    }
    void openChat(String id,String name){
        channel=id;replyTo=null;editId=null;lastSeen="";screen=3;page("# "+name);
        messages=addScroll(root);
        typing=label("",12,MUTED);root.addView(typing);
        LinearLayout bar=new LinearLayout(this);bar.setGravity(Gravity.CENTER_VERTICAL);bar.setPadding(dp(6),dp(4),dp(6),dp(4));bar.setBackgroundColor(SIDE);
        bar.addView(button("+",()->pickImage()));
        input=field("ส่งข้อความใน #"+name);bar.addView(input,new LinearLayout.LayoutParams(0,-2,1));
        input.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int a,int before,int count){}public void afterTextChanged(android.text.Editable e){if(e.length()>0&&System.currentTimeMillis()-typedAt>7000){typedAt=System.currentTimeMillis();api("POST","/channels/"+channel+"/typing",new byte[0],null,r->{});}}});
        bar.addView(button("ส่ง",()->sendMessage()));root.addView(bar);startPolling();loadMessages();
    }
    void sendMessage(){
        String body=input.getText().toString().trim();if(body.isEmpty())return;
        try{JSONObject j=new JSONObject().put("content",body);if(replyTo!=null&&editId==null)j.put("message_reference",new JSONObject().put("message_id",replyTo));
            String path="/channels/"+channel+"/messages"+(editId==null?"":"/"+editId);
            api(editId==null?"POST":"PATCH",path,j.toString().getBytes("UTF-8"),"application/json",r->{input.setText("");input.setHint("ส่งข้อความ");replyTo=null;editId=null;loadMessages();});
        }catch(Exception e){toast("สร้างข้อความไม่สำเร็จ");}
    }
    void pickImage(){Intent i=new Intent(Intent.ACTION_GET_CONTENT);i.setType("image/*");startActivityForResult(i,7);}
    @Override protected void onActivityResult(int req,int res,Intent data){super.onActivityResult(req,res,data);if(req!=7||res!=RESULT_OK||data==null)return;
        try(InputStream in=getContentResolver().openInputStream(data.getData())){String mime=getContentResolver().getType(data.getData());if(mime==null)mime="image/jpeg";ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[8192];for(int n;(n=in.read(b))>0;)out.write(b,0,n);
            RequestBody file=RequestBody.create(out.toByteArray(),MediaType.parse(mime));MultipartBody body=new MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("files[0]","upload."+ (mime.contains("/")?mime.substring(mime.indexOf('/')+1):"jpg"),file).build();
            apiBody("POST","/channels/"+channel+"/messages",body,r->loadMessages());
        }catch(Exception e){toast("แนบไฟล์ไม่สำเร็จ");}
    }
    void startPolling(){stopPolling();poll=new Runnable(){public void run(){if(screen==3&&visible){loadMessages();ui.postDelayed(this,15000);}}};ui.post(poll);}
    void stopPolling(){if(poll!=null)ui.removeCallbacks(poll);}
    void loadMessages(){
        String ch=channel;api("GET","/channels/"+ch+"/messages?limit=50",null,r->{
            if(screen!=3||!ch.equals(channel)||r.equals(lastSeen))return;
            boolean bottom=lastSeen.isEmpty()||!scroll.canScrollVertically(1);lastSeen=r;messages.removeAllViews();JSONArray a=new JSONArray(r);
            for(int i=a.length()-1;i>=0;i--)renderMessage(a.getJSONObject(i));
            if(bottom)scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));
        });
    }
    void renderMessage(JSONObject m)throws Exception{
        JSONObject author=m.getJSONObject("author");String id=m.getString("id"),uid=author.getString("id"),name=author.optString("global_name",author.optString("username")),raw=m.optString("content");
        String stamp=m.optString("timestamp");StringBuilder sb=new StringBuilder(name+"  •  "+stamp+"\\n"+raw);
        JSONArray files=m.optJSONArray("attachments");for(int i=0;files!=null&&i<files.length();i++){JSONObject f=files.getJSONObject(i);sb.append("\\n").append(f.optString("url"));}
        JSONArray reactions=m.optJSONArray("reactions");for(int i=0;reactions!=null&&i<reactions.length();i++){JSONObject x=reactions.getJSONObject(i);sb.append("   ").append(x.getJSONObject("emoji").optString("name")).append(" ").append(x.optInt("count"));}
        if(!m.isNull("edited_timestamp"))sb.append("  (แก้ไขแล้ว)");
        TextView t=label(sb.toString(),14,FG);t.setAutoLinkMask(Linkify.WEB_URLS);t.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
        boolean mine=uid.equals(getBotId());t.setOnLongClickListener(v->{messageMenu(id,name,raw,mine);return true;});messages.addView(t);
    }
    String getBotId(){return botId;}
    void messageMenu(String id,String author,String raw,boolean mine){
        ArrayList<String> opts=new ArrayList<>(Arrays.asList("ตอบกลับ","คัดลอก","👍","❤️","😂","อีโมจิอื่น"));
        if(mine){opts.add("แก้ไข");opts.add("ลบ");}
        String path="/channels/"+channel+"/messages/"+id;
        new AlertDialog.Builder(this).setItems(opts.toArray(new String[0]),(d,i)->{String a=opts.get(i);
            if(a.equals("ตอบกลับ")){replyTo=id;editId=null;input.setHint("ตอบกลับ "+author);}
            else if(a.equals("คัดลอก")){((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("message",raw));}
            else if(a.equals("แก้ไข")){editId=id;replyTo=null;input.setText(raw);input.setHint("แก้ไขข้อความ");}
            else if(a.equals("ลบ"))new AlertDialog.Builder(this).setMessage("ลบข้อความนี้?").setPositiveButton("ลบ",(x,y)->api("DELETE",path,null,r->loadMessages())).setNegativeButton("ยกเลิก",null).show();
            else if(a.equals("อีโมจิอื่น")){EditText e=field("Emoji");new AlertDialog.Builder(this).setTitle("เพิ่ม Reaction").setView(e).setPositiveButton("ตกลง",(x,y)->react(path,e.getText().toString())).show();}
            else react(path,a);
        }).show();
    }
    void react(String path,String emoji){api("PUT",path+"/reactions/"+Uri.encode(emoji)+"/@me",new byte[0],null,r->loadMessages());}

    void connect(){
        if(socket!=null||!visible||token.isEmpty())return;
        socket=http.newWebSocket(new Request.Builder().url("wss://gateway.discord.gg/?v=10&encoding=json").build(),new WebSocketListener(){
            @Override public void onMessage(WebSocket ws,String s){ui.post(()->gateway(ws,s));}
            @Override public void onFailure(WebSocket ws,Throwable t,Response r){ui.post(()->retry(ws));}
            @Override public void onClosing(WebSocket ws,int code,String reason){if(code==4014)ui.post(()->toast("Gateway ปฏิเสธ Intent: ตรวจ Message Content Intent ใน Discord Developer Portal"));ws.close(1000,null);}
            @Override public void onClosed(WebSocket ws,int code,String reason){ui.post(()->{if(socket==ws)socket=null;});}
        });
    }
    void gateway(WebSocket ws,String raw){
        if(ws!=socket)return;
        try{JSONObject m=new JSONObject(raw);if(!m.isNull("s"))sequence=m.get("s");int op=m.getInt("op");
            if(op==10){heartbeatMs=m.getJSONObject("d").getLong("heartbeat_interval");heartbeatAck=true;heartbeat=new Runnable(){public void run(){if(!heartbeatAck){retry(ws);return;}heartbeatAck=false;try{ws.send(new JSONObject().put("op",1).put("d",sequence).toString());}catch(Exception e){retry(ws);return;}ui.postDelayed(this,heartbeatMs);}};ui.postDelayed(heartbeat,heartbeatMs/2);
                JSONObject props=new JSONObject().put("os","android").put("browser","BotChat").put("device","BotChat");
                ws.send(new JSONObject().put("op",2).put("d",new JSONObject().put("token",token).put("intents",512|1024|2048|32768).put("properties",props).put("presence",new JSONObject().put("since",JSONObject.NULL).put("activities",new JSONArray()).put("status",status).put("afk",false))).toString());
            }else if(op==1){ws.send(new JSONObject().put("op",1).put("d",sequence).toString());}
            else if(op==11){heartbeatAck=true;}
            else if(op==7||op==9){retry(ws);}
            else if(op==0){String type=m.optString("t");JSONObject d=m.getJSONObject("d");if(screen==3&&channel.equals(d.optString("channel_id"))){if(type.equals("TYPING_START"))typing.setText("มีคนกำลังพิมพ์...");if(type.startsWith("MESSAGE_"))loadMessages();}}
        }catch(Exception e){ }
    }
    void retry(WebSocket ws){if(socket!=ws)return;disconnect();if(visible)ui.postDelayed(this::connect,6000);}
    void disconnect(){if(heartbeat!=null)ui.removeCallbacks(heartbeat);if(socket!=null){WebSocket old=socket;socket=null;old.close(1000,null);}sequence=JSONObject.NULL;}

    void api(String method,String path,byte[] data,Done done){api(method,path,data,null,done);}
    void api(String method,String path,byte[] data,String type,Done done){
        RequestBody body=data==null?null:RequestBody.create(data,type==null?null:MediaType.parse(type));
        apiBody(method,path,body,done);
    }
    void apiBody(String method,String path,RequestBody body,Done done){
        int g=generation;
        Request.Builder b=new Request.Builder().url("https://discord.com/api/v10"+path).header("Authorization","Bot "+token).header("User-Agent","DiscordBot (https://github.com/KonthaiKoi/mod, 2.0)");
        if(body!=null)b.method(method,body);else if(method.equals("GET")||method.equals("DELETE"))b.method(method,null);else b.method(method,RequestBody.create(new byte[0],null));
        http.newCall(b.build()).enqueue(new Callback(){
            public void onFailure(Call c,java.io.IOException e){ui.post(()->toast("เชื่อมต่อ Discord ไม่สำเร็จ"));}
            public void onResponse(Call c,Response r)throws java.io.IOException{try(ResponseBody rb=r.body()){String text=rb==null?"":rb.string();int code=r.code();ui.post(()->{if(g!=generation)return;try{if(code==401)toast("Bot Token ไม่ถูกต้อง");else if(code==403)toast("บอทไม่มีสิทธิ์ในเซิร์ฟเวอร์หรือช่องนี้");else if(code==429)toast("Discord จำกัดคำขอชั่วคราว ลองใหม่อีกครั้ง");else if(code>=400)toast("Discord API Error "+code+": "+text);else done.run(text);}catch(Exception e){toast("อ่านข้อมูลไม่สำเร็จ");}});}}
        });
    }
    @Override public void onBackPressed(){if(screen==3)loadChannels();else if(screen==2)loadServer();else super.onBackPressed();}
}
