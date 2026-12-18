package com.example.botchat;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import com.bumptech.glide.Glide;
import android.graphics.pdf.PdfRenderer;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.animation.DecelerateInterpolator;
import android.net.Uri;
import android.os.*;
import android.security.keystore.*;
import android.text.*;
import android.text.method.LinkMovementMethod;
import android.text.util.Linkify;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.*;
import android.view.Window;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import okhttp3.*;
import org.json.*;
import java.io.*;
import android.database.Cursor;
import android.provider.OpenableColumns;
import java.security.KeyStore;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

public class MainActivity extends Activity {
    // BotChat 3: independent bot-account workspace, not a Discord user client.
    static final int BG=0xFF202127, PANEL=0xFF292C35, PANEL2=0xFF30343F, CARD=0xFF353A46;
    static final int TEXT=0xFFF2F3F5, MUTED=0xFFA7ADBA, ACCENT=0xFF6875F5, GREEN=0xFF3BA675, RED=0xFFE05D67;
    static final String API="https://discord.com/api/v10";
    final OkHttpClient http=new OkHttpClient.Builder().build();
    final Handler ui=new Handler(Looper.getMainLooper());
    SharedPreferences prefs;
    String token="", botId="", botName="", botAvatar="", profileId="", guild="", channel="", channelName="", channelTopic="", replyTo="", editId="", status="online", language="th", mentionQuery="";
    int screen=0, generation=0, reconnects=0, refreshSeconds=12;
    boolean animationsEnabled=true, confirmDelete=true;
    int mentionStart=-1, mentionEnd=-1;
    Runnable mentionLookupTask;
    Dialog mentionDialog;
    boolean animateMessageBatch=true;
    boolean visible=false, heartbeatAck=true, gatewayReady=false;
    long heartbeatMs=0, typedAt=0;
    Object sequence=JSONObject.NULL;
    WebSocket socket;
    Runnable heartbeat, reconnectTask, poll, typingClearTask;
    LinearLayout root, body, messages;
    ScrollView messageScroll;
    EditText composer;
    TextView typingView;
    final LinkedHashMap<String,JSONObject> guilds=new LinkedHashMap<>();
    final ArrayList<JSONObject> channels=new ArrayList<>();
    final LinkedHashMap<String,String> roleNames=new LinkedHashMap<>();
    MediaPlayer activeAudioPlayer;
    VideoView activeVideoView;
    Dialog activeVideoDialog;
    boolean mediaPlaying=false;
    final LinkedHashMap<String,Bitmap> avatarCache=new LinkedHashMap<String,Bitmap>(64,0.75f,true){protected boolean removeEldestEntry(Map.Entry<String,Bitmap> e){return size()>64;}};
    final Set<String> avatarPending=ConcurrentHashMap.newKeySet();

    interface Done { void run(String body) throws Exception; }

    List<JSONObject> olderMsgs=new ArrayList<>();boolean noMoreOlder;String latestOldest="",messageFilter="";Set<String> seenIds=new HashSet<>();int fontSize=14;androidx.media3.exoplayer.ExoPlayer activeExo;
    String lastMessagesRaw="",blockedToken="";long lastNetToast;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(BG); getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(0);
        prefs=getSharedPreferences("botchat_v3",MODE_PRIVATE);
        profileId=prefs.getString("active_profile","");
        status=prefs.getString("status","online");
        language=prefs.getString("language","th");
        animationsEnabled=prefs.getBoolean("animations",true);
        confirmDelete=prefs.getBoolean("confirm_delete",true);
        refreshSeconds=prefs.getInt("refresh_seconds",12);fontSize=prefs.getInt("font_size",14);
        if(!profileId.isEmpty()) loadProfile(profileId);
        if(token.isEmpty()) accountPicker(); else { loadGuildCache(); accountHome(); refreshBotProfile(); }
    }
    @Override protected void onStart(){super.onStart();visible=true;blockedToken="";if(!token.isEmpty())connectGateway();if(screen==4)startPolling();}
    @Override protected void onStop(){super.onStop();visible=false;stopPolling();disconnectGateway();releaseActiveMedia();}
    int dp(float n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
    String tr(String th,String en){return "en".equals(language)?en:th;}
    String cleanName(String value,String fallback){if(value==null)return fallback;String v=value.trim();if(v.isEmpty()||v.equalsIgnoreCase("null")||v.equalsIgnoreCase("undefined"))return fallback;return v;}
    AlertDialog.Builder dialog(){return new AlertDialog.Builder(this,R.style.BotChatDialog);}
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    GradientDrawable shape(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    LinearLayout col(){LinearLayout x=new LinearLayout(this);x.setOrientation(1);return x;}
    LinearLayout row(){LinearLayout x=new LinearLayout(this);x.setOrientation(0);x.setGravity(Gravity.CENTER_VERTICAL);return x;}
    TextView text(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setGravity(Gravity.CENTER_VERTICAL);return t;}
    TextView heading(String s){TextView t=text(s,21,TEXT);t.setTypeface(null,Typeface.BOLD);t.setPadding(0,dp(8),0,dp(10));return t;}
    TextView action(String s,Runnable r){TextView t=text(s,14,Color.WHITE);t.setGravity(Gravity.CENTER);t.setPadding(dp(14),dp(12),dp(14),dp(12));t.setBackground(shape(ACCENT,12));t.setOnClickListener(v->r.run());return t;}
    TextView subtleAction(String s,Runnable r){TextView t=text(s,14,TEXT);t.setGravity(Gravity.CENTER);t.setPadding(dp(12),dp(10),dp(12),dp(10));t.setBackground(shape(PANEL2,10));t.setOnClickListener(v->r.run());return t;}
    EditText field(String hint,boolean secret){EditText e=new EditText(this);e.setSingleLine(!hint.toLowerCase().contains("ข้อความ"));e.setTextColor(TEXT);e.setHintTextColor(MUTED);e.setHint(hint);e.setTextSize(15);e.setPadding(dp(14),dp(10),dp(14),dp(10));e.setBackground(shape(PANEL2,10));if(secret)e.setInputType(129);return e;}
    void page(String title,int number){
        generation++;screen=number;stopPolling();
        root=col();root.setBackgroundColor(BG);
        LinearLayout top=row();top.setPadding(dp(18),dp(12),dp(18),dp(12));top.setBackgroundColor(PANEL);
        TextView brand=text("BOTCHAT STUDIO",12,ACCENT);brand.setTypeface(null,Typeface.BOLD);top.addView(brand);
        TextView titleView=text("  /  "+title,17,TEXT);titleView.setTypeface(null,Typeface.BOLD);top.addView(titleView,new LinearLayout.LayoutParams(0,-2,1));
        TextView more=text("⋯",27,TEXT);more.setGravity(Gravity.CENTER);more.setOnClickListener(v->globalMenu());top.addView(more,new LinearLayout.LayoutParams(dp(40),dp(40)));
        root.addView(top);body=col();body.setPadding(dp(16),dp(14),dp(16),dp(16));root.addView(body,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);animateIn(body,0);
    }
    void animateIn(View view,int index){if(!animationsEnabled)return;view.setAlpha(0f);view.setTranslationY(dp(9));view.animate().alpha(1f).translationY(0f).setStartDelay(index*18L).setDuration(220L).setInterpolator(new DecelerateInterpolator()).start();}
    LinearLayout scrollBody(){
        ScrollView s=new ScrollView(this);s.setFillViewport(false);LinearLayout c=col();s.addView(c);body.addView(s,new LinearLayout.LayoutParams(-1,0,1));return c;
    }
    void card(LinearLayout parent,View child){LinearLayout wrap=col();wrap.setPadding(dp(14),dp(12),dp(14),dp(12));wrap.setBackground(shape(CARD,14));wrap.addView(child);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(10);parent.addView(wrap,p);}
    void gap(LinearLayout p,int h){View v=new View(this);p.addView(v,new LinearLayout.LayoutParams(1,dp(h)));}
    String accountKey(String id){return "account_"+id;}
    JSONObject accounts(){try{return new JSONObject(prefs.getString("accounts","{}"));}catch(Exception e){return new JSONObject();}}
    void saveAccounts(JSONObject a){prefs.edit().putString("accounts",a.toString()).apply();}
    void loadProfile(String id){
        profileId=id;token="";botId="";botName="";botAvatar="";try{JSONObject a=accounts().optJSONObject(id);if(a==null)return;token=unseal(a.optString("token",""));botId=cleanName(a.optString("botId",""),"");botName=cleanName(a.optString("name",""),"");botAvatar=cleanName(a.optString("avatar",""),"");}catch(Exception e){token="";toast("อ่านข้อมูลบัญชีไม่ได้ กรุณาเพิ่ม Token ใหม่");}
    }
    void accountPicker(){
        page("บัญชีบอท",0);LinearLayout c=scrollBody();
        c.addView(heading("Bot accounts"));
        TextView intro=text("จัดการบัญชีบอทแยกจากบัญชีผู้ใช้ Discord",14,MUTED);c.addView(intro);gap(c,16);
        JSONObject a=accounts();JSONArray names=a.names();
        if(names!=null)for(int i=0;i<names.length();i++){String id=names.optString(i);JSONObject item=a.optJSONObject(id);if(item==null)continue;
            LinearLayout r=row();LinearLayout info=col();TextView n=text(item.optString("name","Discord Bot"),16,TEXT);n.setTypeface(null,Typeface.BOLD);info.addView(n);info.addView(text("Bot ID: "+item.optString("botId","—"),12,MUTED));r.addView(info,new LinearLayout.LayoutParams(0,-2,1));r.addView(action("เลือก",()->{disconnectGateway();loadProfile(id);prefs.edit().putString("active_profile",id).apply();loadGuildCache();accountHome();connectGateway();}));card(c,r);
        }
        gap(c,8);c.addView(action("+ เพิ่มบัญชีบอท",()->addAccount()));
        c.addView(text("ใช้ Bot Token จาก Discord Developer Portal เท่านั้น อย่าใส่ User Token และอย่าแชร์ Token ให้ผู้อื่น",12,MUTED));
    }
    void addAccount(){
        page("เพิ่มบัญชีบอท",1);LinearLayout c=scrollBody();c.addView(heading("เชื่อมต่อ Bot Token"));
        c.addView(text("วาง Token ของบอทที่คุณเป็นเจ้าของหรือได้รับอนุญาตให้จัดการ",14,MUTED));gap(c,14);
        EditText t=field("Bot Token",true);c.addView(t);gap(c,12);
        c.addView(action("ตรวจสอบ Token",()->{String value=t.getText().toString().trim();if(value.isEmpty()){toast("กรุณากรอก Token");return;}token=value;
            api("GET","/users/@me",null,r->{JSONObject me=new JSONObject(r);botId=cleanName(me.optString("id",""),"");botName=cleanName(me.optString("global_name",""),cleanName(me.optString("username",""),"Discord Bot"));botAvatar=cleanName(me.optString("avatar",""),"");profileId=UUID.randomUUID().toString();
                JSONObject item=new JSONObject().put("name",botName).put("botId",botId).put("avatar",botAvatar).put("token",seal(token));JSONObject all=accounts();all.put(profileId,item);saveAccounts(all);prefs.edit().putString("active_profile",profileId).apply();guilds.clear();saveGuildCache();toast("เชื่อมต่อ "+botName+" สำเร็จ");accountHome();connectGateway();
            });
        }));
        gap(c,10);c.addView(subtleAction("กลับไปหน้าบัญชี",()->accountPicker()));
    }

    SecretKey key() throws Exception {
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(ks.containsAlias("botchat_v3_aes"))return (SecretKey)ks.getKey("botchat_v3_aes",null);
        KeyGenerator g=KeyGenerator.getInstance("AES","AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder("botchat_v3_aes",KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes("GCM").setEncryptionPaddings("NoPadding").build());return g.generateKey();
    }
    String seal(String value)throws Exception{Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key());return android.util.Base64.encodeToString(c.getIV(),2)+":"+android.util.Base64.encodeToString(c.doFinal(value.getBytes("UTF-8")),2);}
    String unseal(String value)throws Exception{if(value.isEmpty())return "";String[] p=value.split(":");Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,android.util.Base64.decode(p[0],2)));return new String(c.doFinal(android.util.Base64.decode(p[1],2)),"UTF-8");}

    String guildPref(){return "guild_cache_"+profileId;}
    void loadGuildCache(){guilds.clear();try{JSONArray a=new JSONArray(prefs.getString(guildPref(),"[]"));for(int i=0;i<a.length();i++){JSONObject g=a.getJSONObject(i);guilds.put(g.optString("id"),g);}}catch(Exception ignored){}}
    void saveGuildCache(){JSONArray a=new JSONArray();for(JSONObject g:guilds.values())a.put(g);prefs.edit().putString(guildPref(),a.toString()).apply();}
    void refreshBotProfile(){if(token.isEmpty())return;api("GET","/users/@me",null,r->{JSONObject me=new JSONObject(r);String freshId=cleanName(me.optString("id",""),botId);String freshName=cleanName(me.optString("global_name",""),cleanName(me.optString("username",""),botName));if(!freshId.isEmpty())botId=freshId;if(!freshName.isEmpty())botName=freshName;botAvatar=cleanName(me.optString("avatar",""),botAvatar);try{JSONObject all=accounts(),item=all.optJSONObject(profileId);if(item!=null){item.put("botId",botId).put("name",botName).put("avatar",botAvatar);saveAccounts(all);}}catch(Exception ignored){}if(screen==2)accountHome();});}
    void accountHome(){
        page(tr("ภาพรวมบัญชี","Account overview"),2);LinearLayout c=scrollBody();
        LinearLayout profile=row();ImageView avatar=new ImageView(this);avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);GradientDrawable circle=new GradientDrawable();circle.setShape(GradientDrawable.OVAL);circle.setColor(ACCENT);avatar.setBackground(circle);avatar.setClipToOutline(true);loadAvatar(botId,botAvatar,avatar);profile.addView(avatar,new LinearLayout.LayoutParams(dp(58),dp(58)));
        LinearLayout identity=col();TextView name=text(cleanName(botName,tr("พื้นที่ทำงานบอท","Bot workspace")),20,TEXT);name.setTypeface(null,Typeface.BOLD);identity.addView(name);identity.addView(text("BOT ACCOUNT  •  "+cleanName(botId,"—"),12,MUTED));LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(0,-2,1);ip.leftMargin=dp(14);profile.addView(identity,ip);card(c,profile);gap(c,10);
        card(c,text("เลือกเซิร์ฟเวอร์ด้วย Server ID ที่คุณกรอกเอง เพื่อไม่ให้รายการเซิร์ฟเวอร์แสดงขึ้นมาโดยอัตโนมัติ",13,MUTED));
        c.addView(action("กรอก Server ID",()->serverPicker()));gap(c,10);
        c.addView(subtleAction("จัดการบัญชีบอท",()->accountPicker()));gap(c,10);
        c.addView(subtleAction("การตั้งค่าบอทและสถานะ",()->settings()));
        gap(c,18);c.addView(text("หมายเหตุ: รายการเซิร์ฟเวอร์มาจาก Gateway ของบอท ไม่ใช่รายการเซิร์ฟเวอร์ของบัญชีผู้ใช้",12,MUTED));
    }
    void serverPicker(){
        page("เชื่อมต่อเซิร์ฟเวอร์",3);
        LinearLayout c=scrollBody();
        c.addView(heading("Enter Server ID"));
        c.addView(text("กรอก Server ID ด้วยตัวเองทุกครั้ง ระบบจะไม่แสดงรายชื่อเซิร์ฟเวอร์ขึ้นมาอัตโนมัติ",14,MUTED));
        gap(c,16);
        EditText id=field("กรอก Server ID เช่น 123456789012345678",false);
        id.setSingleLine(true); id.setInputType(2); c.addView(id);
        gap(c,12);
        c.addView(action("ตรวจสอบและเข้าเซิร์ฟเวอร์",()->verifyGuild(id.getText().toString().trim())));
        gap(c,10); c.addView(subtleAction("กลับภาพรวมบัญชี",()->accountHome()));
        gap(c,18); c.addView(text("หมายเหตุ: บอทต้องอยู่ในเซิร์ฟเวอร์นั้น และต้องมีสิทธิ์อ่านข้อมูลที่ต้องการใช้งาน",12,MUTED));
    }
    void confirmGuild(JSONObject item){
        EditText id=field("ยืนยัน Server ID",false);id.setText(item.optString("id"));
        dialog().setTitle(item.optString("name")).setMessage("กรอกหรือยืนยัน ID ของเซิร์ฟเวอร์ก่อนเข้า").setView(id).setNegativeButton("ยกเลิก",null).setPositiveButton("เข้าเซิร์ฟเวอร์",(d,w)->verifyGuild(id.getText().toString().trim())).show();
    }
    void manualGuild(){EditText e=field("Server ID",false);dialog().setTitle("เพิ่มเซิร์ฟเวอร์ด้วย ID").setView(e).setNegativeButton("ยกเลิก",null).setPositiveButton("ตรวจสอบ",(d,w)->verifyGuild(e.getText().toString().trim())).show();}
    void verifyGuild(String id){if(!id.matches("[0-9]{17,20}")){toast("รูปแบบ Server ID ไม่ถูกต้อง");return;}guild=id;api("GET","/guilds/"+id,null,r->{JSONObject g=new JSONObject(r);guild=g.optString("id");toast("เข้าเซิร์ฟเวอร์ "+cleanName(g.optString("name",""),"Discord Server")+" สำเร็จ");serverHome(g);});}
    void serverHome(JSONObject g){
        guild=g.optString("id");page("เซิร์ฟเวอร์",5);LinearLayout c=scrollBody();c.addView(heading(cleanName(g.optString("name",""),"Discord Server")));
        c.addView(text("SERVER ID  •  "+guild,12,MUTED));gap(c,12);
        c.addView(action("ดูช่องข้อความทั้งหมด",()->loadChannels()));gap(c,10);
        c.addView(subtleAction("กลับรายการเซิร์ฟเวอร์",()->serverPicker()));
        gap(c,8);c.addView(subtleAction("ข้อมูลเซิร์ฟเวอร์ / โหลดใหม่",()->verifyGuild(guild)));
    }
    void loadChannels(){
        page("ช่องในเซิร์ฟเวอร์",6);LinearLayout c=scrollBody();c.addView(heading("Channels"));
        EditText filter=field("ค้นหาช่องข้อความ...",false);filter.setSingleLine(true);c.addView(filter);
        gap(c,8);c.addView(subtleAction("‹ กลับเซิร์ฟเวอร์",()->verifyGuild(guild)));gap(c,10);
        LinearLayout list=col();c.addView(list);
        api("GET","/guilds/"+guild+"/channels",null,r->{channels.clear();JSONArray a=new JSONArray(r);for(int i=0;i<a.length();i++)channels.add(a.getJSONObject(i));channels.sort((x,y)->Integer.compare(x.optInt("position"),y.optInt("position")));renderChannelGroups(list,filter.getText().toString());});
        filter.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int count,int after){}public void onTextChanged(CharSequence s,int st,int before,int count){renderChannelGroups(list,s.toString());}public void afterTextChanged(Editable e){}});
    }
    void renderChannelGroups(LinearLayout list,String query){
        list.removeAllViews();String q=query==null?"":query.trim().toLowerCase(Locale.ROOT);
        LinkedHashMap<String,JSONObject> categories=new LinkedHashMap<>();LinkedHashMap<String,ArrayList<JSONObject>> grouped=new LinkedHashMap<>();ArrayList<JSONObject> uncategorized=new ArrayList<>();
        for(JSONObject ch:channels)if(ch.optInt("type")==4)categories.put(ch.optString("id"),ch);
        for(JSONObject ch:channels){int type=ch.optInt("type");if(type==4)continue;if(type!=0&&type!=5&&type!=15&&type!=16&&type!=2&&type!=13)continue;
            String parent=ch.optString("parent_id","");if(parent.isEmpty()||!categories.containsKey(parent))uncategorized.add(ch);else grouped.computeIfAbsent(parent,k->new ArrayList<>()).add(ch);
        }
        for(Map.Entry<String,JSONObject> entry:categories.entrySet()){String id=entry.getKey();JSONObject cat=entry.getValue();ArrayList<JSONObject> items=grouped.get(id);if(items==null)items=new ArrayList<>();ArrayList<JSONObject> matches=filterChannels(items,q);if(!q.isEmpty()&&matches.isEmpty())continue;
            addCategoryHeader(list,cat,id);if(!q.isEmpty()||!prefs.getBoolean("collapsed_"+guild+"_"+id,false))for(JSONObject ch:matches)addChannelRow(list,ch);
        }
        ArrayList<JSONObject> loose=filterChannels(uncategorized,q);if(!loose.isEmpty()){addChannelLabel(list,q.isEmpty()?"ไม่มีหมวดหมู่":"ผลการค้นหา");for(JSONObject ch:loose)addChannelRow(list,ch);}
        if(list.getChildCount()==0)list.addView(text("ไม่พบช่องที่ค้นหา",13,MUTED));
    }
    ArrayList<JSONObject> filterChannels(ArrayList<JSONObject> items,String q){ArrayList<JSONObject> out=new ArrayList<>();for(JSONObject ch:items)if(q.isEmpty()||ch.optString("name").toLowerCase(Locale.ROOT).contains(q))out.add(ch);return out;}
    void addCategoryHeader(LinearLayout list,JSONObject category,String id){boolean collapsed=prefs.getBoolean("collapsed_"+guild+"_"+id,false);TextView header=text((collapsed?"›  ":"⌄  ")+category.optString("name").toUpperCase(Locale.ROOT),11,MUTED);header.setTypeface(null,Typeface.BOLD);header.setPadding(dp(5),dp(15),dp(5),dp(7));header.setOnClickListener(v->{prefs.edit().putBoolean("collapsed_"+guild+"_"+id,!collapsed).apply();renderChannelGroups(list,"");});list.addView(header);}
    void addChannelLabel(LinearLayout list,String label){TextView header=text(label.toUpperCase(Locale.ROOT),11,MUTED);header.setTypeface(null,Typeface.BOLD);header.setPadding(dp(5),dp(12),0,dp(6));list.addView(header);}
    void addChannelRow(LinearLayout list,JSONObject ch){
        int type=ch.optInt("type");String name=ch.optString("name"),id=ch.optString("id");String icon=type==5?"◈  ":type==15?"▤  ":type==16?"▧  ":type==2||type==13?"◖  ":"#  ";String suffix=(type==2||type==13)?"  ·  Voice":type==15||type==16?"  ·  Forum":"";
        TextView item=text(icon+name+suffix+"     ›",14,TEXT);item.setPadding(dp(12),dp(12),dp(8),dp(12));item.setBackground(shape(PANEL,10));
        item.setOnClickListener(v->{if(type==0||type==5)openChat(id,name);else if(type==2||type==13)toast("Voice channel ยังไม่รองรับการโทรในเวอร์ชันนี้");else toast("ช่อง Forum ใช้โพสต์และ Thread ซึ่งยังไม่รองรับในเวอร์ชันนี้");});
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(5);list.addView(item,p);animateIn(item,list.getChildCount());
    }

    void openChat(String id,String name){
        releaseActiveMedia();lastMessagesRaw="";olderMsgs.clear();noMoreOlder=false;latestOldest="";messageFilter="";seenIds.clear();channel=id;channelName=name;channelTopic="";animateMessageBatch=true;for(JSONObject item:channels)if(id.equals(item.optString("id"))){channelTopic=item.optString("topic","");break;}replyTo=null;editId=null;mentionQuery="";page("# "+name,4);
        LinearLayout tools=row();tools.addView(subtleAction("‹ ช่อง",()->loadChannels()),new LinearLayout.LayoutParams(-2,-2));tools.addView(text("   "+name,15,TEXT),new LinearLayout.LayoutParams(0,-2,1));tools.addView(subtleAction("🔍",()->searchMessages()));tools.addView(subtleAction("📌",()->showPinnedMessages()));tools.addView(subtleAction("↻",()->loadMessages()));body.addView(tools);if(!channelTopic.isEmpty()){TextView topic=text(channelTopic,11,MUTED);topic.setPadding(dp(5),dp(6),dp(5),dp(8));body.addView(topic);}
        messageScroll=new ScrollView(this);messageScroll.setFillViewport(false);messages=col();messages.setPadding(dp(4),dp(10),dp(4),dp(10));messageScroll.addView(messages);body.addView(messageScroll,new LinearLayout.LayoutParams(-1,0,1));
        typingView=text("",12,MUTED);body.addView(typingView);
        LinearLayout bar=row();bar.setPadding(dp(4),dp(6),dp(4),dp(4));bar.setBackground(shape(PANEL,14));
        TextView attach=subtleAction("＋",()->pickFile());bar.addView(attach);
        TextView emojiButton=subtleAction("☺",()->showEmojiPicker());bar.addView(emojiButton);
        composer=field("ส่งข้อความใน #"+name,false);composer.setSingleLine(false);composer.setMinLines(1);composer.setMaxLines(4);composer.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(2000)});bar.addView(composer,new LinearLayout.LayoutParams(0,-2,1));
        TextView mention=subtleAction("@",()->promptMentionSearch());bar.addView(mention);TextView send=action("➤",()->sendMessage());bar.addView(send);body.addView(bar);
        composer.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int a){}public void onTextChanged(CharSequence s,int st,int before,int count){scheduleMentionLookup(s.toString());}public void afterTextChanged(Editable e){styleComposerMentions(e);if(e.length()>0&&System.currentTimeMillis()-typedAt>5000){typedAt=System.currentTimeMillis();api("POST","/channels/"+channel+"/typing",new byte[0],null,r->{});}}});
        refreshRoleNames();loadMessages();startPolling();
    }
    void refreshRoleNames(){String selectedGuild=guild;api("GET","/guilds/"+selectedGuild+"/roles",null,r->{if(!selectedGuild.equals(guild))return;try{JSONArray a=new JSONArray(r);roleNames.clear();for(int i=0;i<a.length();i++){JSONObject role=a.optJSONObject(i);if(role!=null)roleNames.put(role.optString("id"),role.optString("name"));}}catch(Exception ignored){}});}
    void showEmojiPicker(){
        final Dialog dialog=new Dialog(this);
        LinearLayout panel=col();panel.setPadding(dp(16),dp(14),dp(16),dp(18));panel.setBackground(shape(PANEL,22));
        TextView title=heading("Emoji");panel.addView(title);
        panel.addView(text("แตะ Emoji เพื่อแทรกลงในข้อความ",12,MUTED));gap(panel,10);
        ScrollView scroll=new ScrollView(this);GridLayout grid=new GridLayout(this);grid.setColumnCount(6);
        String[] emojis={"😀","😃","😄","😁","😆","😅","😂","🤣","😊","🙂","🙃","😉","😍","🥰","😘","😎","🤔","🤨","😴","😭","😢","😡","🤯","🥳","👍","👎","👏","🙏","❤️","🧡","💛","💚","💙","💜","✨","🔥","🎉","💯","👀","💀","🤝","💖","⭐","☀️","🌙","🍀","🐱","🐶","🍓","🍰","☕","🎮","🎧","📌","🚀","💻"};
        for(String value:emojis){
            TextView cell=text(value,25,TEXT);cell.setGravity(Gravity.CENTER);cell.setBackground(shape(PANEL2,10));
            GridLayout.LayoutParams lp=new GridLayout.LayoutParams();lp.width=dp(48);lp.height=dp(48);lp.setMargins(dp(3),dp(3),dp(3),dp(3));grid.addView(cell,lp);
            cell.setOnClickListener(v->{if(composer!=null){int pos=Math.max(0,composer.getSelectionStart());composer.getText().insert(pos,value);composer.requestFocus();}dialog.dismiss();});
        }
        scroll.addView(grid);panel.addView(scroll,new LinearLayout.LayoutParams(-1,dp(300)));
        dialog.setContentView(panel);dialog.show();Window w=dialog.getWindow();
        if(w!=null){w.setBackgroundDrawableResource(android.R.color.transparent);w.setLayout(-1,-2);w.setGravity(Gravity.BOTTOM);WindowManager.LayoutParams lp=w.getAttributes();lp.dimAmount=0.5f;w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);w.setAttributes(lp);}
    }
    void sendMessage(){
        String value=composer.getText().toString().trim();if(value.isEmpty())return;if(value.length()>2000){toast("ข้อความยาวเกินขีดจำกัด 2,000 ตัวอักษร");return;}
        boolean globalPing=java.util.regex.Pattern.compile("(?i)(^|[^a-z0-9_])@(everyone|here)\\b").matcher(value).find();
        boolean rolePing=java.util.regex.Pattern.compile("<@&[0-9]{17,20}>").matcher(value).find();
        if(globalPing||rolePing){
            String warning=globalPing?"ข้อความนี้มี @everyone หรือ @here ซึ่งอาจแจ้งเตือนสมาชิกจำนวนมาก":"ข้อความนี้มี Role mention ซึ่งอาจแจ้งเตือนสมาชิกในบทบาทนั้น";
            dialog().setTitle("ยืนยันการ Mention").setMessage(warning+"\\n\\nDiscord จะส่งการแจ้งเตือนได้เฉพาะเมื่อบอทมีสิทธิ์ที่เหมาะสม และบทบาทอนุญาตให้ Mention").setNegativeButton("กลับไปแก้ไข",null).setPositiveButton("ส่งข้อความ",(d,w)->sendMessageNow(value)).show();
            return;
        }
        sendMessageNow(value);
    }
    void sendMessageNow(String value){
        try{JSONObject j=new JSONObject().put("content",value).put("allowed_mentions",allowedMentions(value));if(replyTo!=null&&editId==null)j.put("message_reference",new JSONObject().put("message_id",replyTo));
            String path="/channels/"+channel+"/messages"+(editId==null?"":"/"+editId);
            api(editId==null?"POST":"PATCH",path,j.toString().getBytes("UTF-8"),"application/json",r->{composer.setText("");replyTo=null;editId=null;mentionQuery="";composer.setHint("ส่งข้อความใน #"+channelName);hideKeyboard();loadMessages();});
        }catch(Exception e){toast("สร้างข้อความไม่สำเร็จ");}
    }
    JSONObject allowedMentions(String content)throws Exception{
        JSONArray users=new JSONArray(),roles=new JSONArray(),parse=new JSONArray();HashSet<String> seenUsers=new HashSet<>(),seenRoles=new HashSet<>();
        java.util.regex.Matcher userMatcher=java.util.regex.Pattern.compile("<@!?([0-9]{17,20})>").matcher(content);
        while(userMatcher.find()){String id=userMatcher.group(1);if(seenUsers.add(id))users.put(id);}
        java.util.regex.Matcher roleMatcher=java.util.regex.Pattern.compile("<@&([0-9]{17,20})>").matcher(content);
        while(roleMatcher.find()){String id=roleMatcher.group(1);if(seenRoles.add(id))roles.put(id);}
        if(java.util.regex.Pattern.compile("(?i)(^|[^a-z0-9_])@(everyone|here)\\b").matcher(content).find())parse.put("everyone");
        JSONObject allowed=new JSONObject().put("parse",parse);if(users.length()>0)allowed.put("users",users);if(roles.length()>0)allowed.put("roles",roles);return allowed;
    }
    void scheduleMentionLookup(String content){
        if(composer==null)return;int cursor=Math.max(0,Math.min(composer.getSelectionStart(),content.length()));String before=content.substring(0,cursor);int at=before.lastIndexOf("@");
        if(at<0||(at>0&&(before.substring(at-1,at).equals("<")||Character.isLetterOrDigit(before.charAt(at-1))))){mentionQuery="";if(mentionLookupTask!=null)ui.removeCallbacks(mentionLookupTask);return;}
        String query=before.substring(at+1);if(query.contains(" ")||query.contains("\n")){mentionQuery="";return;}
        if(query.isEmpty()){if(!"@picker".equals(mentionQuery)){mentionQuery="@picker";mentionStart=at;mentionEnd=cursor;if(mentionLookupTask!=null)ui.removeCallbacks(mentionLookupTask);mentionLookupTask=()->promptMentionSearch();ui.postDelayed(mentionLookupTask,180);}return;}
        if(query.equalsIgnoreCase("everyone")||query.equalsIgnoreCase("here")){mentionStart=at;mentionEnd=cursor;mentionQuery="@picker";if(mentionLookupTask!=null)ui.removeCallbacks(mentionLookupTask);mentionLookupTask=()->promptMentionSearch();ui.postDelayed(mentionLookupTask,120);return;}
        if(query.equals(mentionQuery))return;mentionQuery=query;mentionStart=at;mentionEnd=cursor;if(mentionLookupTask!=null)ui.removeCallbacks(mentionLookupTask);
        final String q=query;final int st=mentionStart,en=mentionEnd;mentionLookupTask=()->lookupMentionMembers(q,st,en);ui.postDelayed(mentionLookupTask,450);
    }
    void promptMentionSearch(){
        if(!"@picker".equals(mentionQuery)){int cursor=Math.max(0,composer==null?0:composer.getSelectionStart());mentionStart=cursor;mentionEnd=cursor;}
        mentionQuery="@picker";final int start=mentionStart,end=mentionEnd;String[] options={"@everyone  ·  แจ้งเตือนทั้งเซิร์ฟเวอร์","@here  ·  แจ้งเตือนสมาชิกที่ออนไลน์","ผู้ใช้  ·  ค้นหาสมาชิก","บทบาท  ·  ค้นหา Role"};
        dialog().setTitle("Mention").setItems(options,(d,which)->{
            if(which==0)insertMentionText("@everyone ",start,end);
            else if(which==1)insertMentionText("@here ",start,end);
            else if(which==2)promptUserSearch(start,end);
            else promptRoleSearch(start,end);
        }).setNegativeButton("ยกเลิก",(d,w)->{mentionQuery="";}).show();
    }
    void promptUserSearch(int start,int end){EditText search=field("ค้นหาชื่อหรือชื่อเล่นสมาชิก",false);dialog().setTitle("ค้นหาผู้ใช้").setView(search).setNegativeButton("ยกเลิก",null).setPositiveButton("ค้นหา",(d,w)->lookupMentionMembers(search.getText().toString().trim(),start,end)).show();}
    void promptRoleSearch(int start,int end){EditText search=field("ค้นหาชื่อ Role",false);dialog().setTitle("ค้นหาบทบาท (Role)").setView(search).setNegativeButton("ยกเลิก",null).setPositiveButton("ค้นหา",(d,w)->lookupMentionRoles(search.getText().toString().trim(),start,end)).show();}
    void insertMentionText(String value,int start,int end){
        if(composer==null)return;Editable e=composer.getText();int a=start<0?Math.max(0,composer.getSelectionStart()):Math.max(0,Math.min(start,e.length()));int b=end<0?a:Math.max(a,Math.min(end,e.length()));e.replace(a,b,value);composer.setSelection(Math.min(e.length(),a+value.length()));composer.requestFocus();mentionQuery="";
    }
    void lookupMentionRoles(String query,int start,int end){
        if(query==null||query.trim().isEmpty())return;String q=query.trim();
        api("GET","/guilds/"+guild+"/roles",null,r->{JSONArray all=new JSONArray(r);JSONArray matches=new JSONArray();roleNames.clear();
            for(int i=0;i<all.length();i++){JSONObject role=all.optJSONObject(i);if(role==null)continue;String id=role.optString("id"),name=role.optString("name");if(id.equals(guild))continue;roleNames.put(id,name);if(name.toLowerCase(Locale.ROOT).contains(q.toLowerCase(Locale.ROOT))&&!role.optBoolean("managed"))matches.put(role);}
            showMentionRoles(matches,q,start,end);
        });
    }
    void showMentionRoles(JSONArray found,String query,int start,int end){
        final Dialog dlg=new Dialog(this);LinearLayout panel=col();panel.setPadding(dp(18),dp(16),dp(18),dp(18));panel.setBackground(shape(PANEL,20));panel.addView(heading("เลือก Role"));panel.addView(text("ผลการค้นหา: "+query,12,MUTED));panel.addView(text("Role ต้องเปิด Mentionable หรือบอทต้องมีสิทธิ์ Mention Everyone",11,MUTED));gap(panel,8);
        ScrollView scroll=new ScrollView(this);LinearLayout list=col();scroll.addView(list);
        for(int i=0;i<found.length();i++){JSONObject role=found.optJSONObject(i);if(role==null)continue;String id=role.optString("id"),name=role.optString("name");boolean canMention=role.optBoolean("mentionable");LinearLayout item=col();item.setPadding(dp(12),dp(10),dp(12),dp(10));item.setBackground(shape(PANEL2,12));TextView title=text("@"+name,14,TEXT);title.setTypeface(null,Typeface.BOLD);item.addView(title);item.addView(text(canMention?"Mentionable":"ต้องใช้สิทธิ์ MENTION_EVERYONE",11,MUTED));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(6);list.addView(item,p);item.setOnClickListener(v->{dlg.dismiss();roleNames.put(id,name);insertMentionText("<@&"+id+"> ",start,end);});}
        if(list.getChildCount()==0)list.addView(text("ไม่พบบทบาทที่ตรงกับคำค้น",13,MUTED));
        panel.addView(scroll,new LinearLayout.LayoutParams(-1,dp(280)));dlg.setContentView(panel);dlg.show();Window w=dlg.getWindow();if(w!=null){w.setBackgroundDrawableResource(android.R.color.transparent);w.setLayout(-1,-2);w.setGravity(Gravity.BOTTOM);}
    }
    void lookupMentionMembers(String query,int start,int end){if(query==null||query.trim().isEmpty())return;String q=query.trim();String selectedChannel=channel;int requestGeneration=generation;api("GET","/guilds/"+guild+"/members/search?query="+Uri.encode(q)+"&limit=8",null,r->{if(requestGeneration!=generation||!selectedChannel.equals(channel)||(start>=0&&!q.equals(mentionQuery)&&!"@picker".equals(mentionQuery)))return;showMentionMembers(new JSONArray(r),q,start,end);});}
    void showMentionMembers(JSONArray found,String query,int start,int end){if(mentionDialog!=null&&mentionDialog.isShowing())mentionDialog.dismiss();mentionDialog=new Dialog(this);LinearLayout panel=col();panel.setPadding(dp(18),dp(16),dp(18),dp(18));panel.setBackground(shape(PANEL,20));TextView title=heading("เลือกสมาชิก");title.setTextSize(18);panel.addView(title);panel.addView(text("ผลการค้นหา: "+query,12,MUTED));gap(panel,8);ScrollView scroll=new ScrollView(this);LinearLayout list=col();scroll.addView(list);
        for(int i=0;i<found.length();i++){JSONObject member=found.optJSONObject(i);if(member==null)continue;JSONObject user=member.optJSONObject("user");if(user==null)user=new JSONObject();String id=user.optString("id","");String nick=cleanName(member.optString("nick",""),cleanName(user.optString("global_name",""),cleanName(user.optString("username",""),"สมาชิก")));String username=cleanName(user.optString("username",""),nick);LinearLayout option=col();option.setPadding(dp(12),dp(10),dp(12),dp(10));option.setBackground(shape(PANEL2,12));TextView n=text(nick,14,TEXT);n.setTypeface(null,Typeface.BOLD);option.addView(n);option.addView(text("@"+username+"  ·  "+id,11,MUTED));LinearLayout.LayoutParams op=new LinearLayout.LayoutParams(-1,-2);op.bottomMargin=dp(6);list.addView(option,op);option.setOnClickListener(v->{mentionDialog.dismiss();insertMention(id,start,end);});}
        if(list.getChildCount()==0)list.addView(text("ไม่พบสมาชิก หรือบอทไม่มีสิทธิ์ค้นหาสมาชิก",13,MUTED));panel.addView(scroll,new LinearLayout.LayoutParams(-1,dp(280)));mentionDialog.setContentView(panel);mentionDialog.show();Window w=mentionDialog.getWindow();if(w!=null){w.setBackgroundDrawableResource(android.R.color.transparent);w.setLayout(-1,-2);w.setGravity(Gravity.BOTTOM);}}
    void insertMention(String userId,int start,int end){if(composer==null||userId.isEmpty())return;insertMentionText("<@"+userId+"> ",start,end);}
    void hideKeyboard(){try{((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(composer.getWindowToken(),0);}catch(Exception ignored){}}
    void pickFile(){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("*/*");i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivityForResult(i,71);}
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=71||result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();
        try {
            String mime=getContentResolver().getType(uri); if(mime==null)mime="application/octet-stream";
            String filename="upload";
            Cursor cursor=getContentResolver().query(uri,null,null,null,null);
            if(cursor!=null){try{int col=cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);if(cursor.moveToFirst()&&col>=0)filename=cursor.getString(col);}finally{cursor.close();}}
            filename=filename.replace("/", "_").replace("\\", "_").replace("\r", "_").replace("\n", "_");
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            try(InputStream in=getContentResolver().openInputStream(uri)){
                if(in==null)throw new IOException("Unable to open selected file");
                byte[] buffer=new byte[8192];int total=0;
                for(int n;(n=in.read(buffer))!=-1;){total+=n;if(total>25*1024*1024)throw new IOException("File exceeds 25 MB limit");out.write(buffer,0,n);}
            }
            RequestBody file=RequestBody.create(out.toByteArray(),MediaType.parse(mime));
            MultipartBody body=new MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("files[0]",filename,file).build();
            apiBody("POST","/channels/"+channel+"/messages",body,r->{toast("ส่งไฟล์แล้ว");loadMessages();});
        }catch(Exception e){toast(e.getMessage()!=null&&e.getMessage().contains("25 MB")?"ไฟล์ใหญ่เกิน 25 MB":"แนบไฟล์ไม่สำเร็จ ตรวจสอบชนิดไฟล์และสิทธิ์ของบอท");}
    }
    void startPolling(){stopPolling();poll=new Runnable(){public void run(){if(screen==4&&visible){loadMessages();ui.postDelayed(this,refreshSeconds*1000L);}}};ui.postDelayed(poll,refreshSeconds*1000L);}
    void stopPolling(){if(poll!=null)ui.removeCallbacks(poll);}
    void loadMessages(){
        String selected=channel;if(mediaPlaying)return;api("GET","/channels/"+selected+"/messages?limit=50",null,r->{if(screen!=4||!selected.equals(channel)||mediaPlaying)return;if(r.equals(lastMessagesRaw))return;lastMessagesRaw=r;boolean bottom=!messageScroll.canScrollVertically(1);messages.removeAllViews();JSONArray a=new JSONArray(r);boolean animate=animateMessageBatch;animateMessageBatch=false;latestOldest=a.length()>0?a.getJSONObject(a.length()-1).optString("id"):"";if(!messageFilter.isEmpty())messages.addView(text("กำลังกรอง: \""+messageFilter+"\"",12,MUTED));if(!noMoreOlder&&a.length()>=50)messages.addView(subtleAction("↑ โหลดข้อความเก่ากว่า",()->loadOlder()));for(JSONObject o:olderMsgs)if(passesFilter(o))renderMessage(o,false);
            for(int i=a.length()-1;i>=0;i--){JSONObject mo=a.getJSONObject(i);String mid=mo.optString("id");boolean fresh=animate||(!seenIds.isEmpty()&&!seenIds.contains(mid));seenIds.add(mid);if(passesFilter(mo))renderMessage(mo,fresh);}if(bottom)messageScroll.post(()->messageScroll.fullScroll(View.FOCUS_DOWN));
        });
    }
    void renderMessage(JSONObject m,boolean animate)throws Exception{
        JSONObject author=m.optJSONObject("author");if(author==null)author=new JSONObject();String id=m.optString("id"),uid=author.optString("id",""),name=cleanName(author.optString("global_name",""),cleanName(author.optString("username",""),tr("ผู้ใช้ไม่ทราบชื่อ","Unknown user"))),raw=m.optString("content","");
        LinearLayout card=col();card.setPadding(dp(10),dp(9),dp(10),dp(9));card.setBackground(shape(PANEL,12));
        LinearLayout head=row();
        FrameLayout avatarFrame=new FrameLayout(this);
        ImageView avatar=new ImageView(this);avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);GradientDrawable avatarCircle=new GradientDrawable();avatarCircle.setShape(GradientDrawable.OVAL);avatarCircle.setColor(ACCENT);avatarCircle.setStroke(dp(1),0xFF5965D9);avatar.setBackground(avatarCircle);avatar.setClipToOutline(true);
        avatarFrame.addView(avatar,new FrameLayout.LayoutParams(-1,-1));
        loadAvatar(uid,author.optString("avatar",""),avatar);
        JSONObject decoration=author.optJSONObject("avatar_decoration_data");
        if(decoration!=null&&!decoration.optString("asset","").isEmpty()){
            ImageView deco=new ImageView(this);deco.setScaleType(ImageView.ScaleType.FIT_CENTER);
            avatarFrame.addView(deco,new FrameLayout.LayoutParams(-1,-1));
            loadImage("https://cdn.discordapp.com/avatar-decoration-presets/"+decoration.optString("asset")+".png?size=96",deco);
        }
        head.addView(avatarFrame,new LinearLayout.LayoutParams(dp(42),dp(42)));final String profileName=name,profileUid=uid;final JSONObject profileAuthor=author;avatar.setOnClickListener(v->showUserProfile(profileName,profileUid,profileAuthor));
        LinearLayout meta=col();TextView authorView=text(name+(uid.equals(botId)?"  •  BOT":""),14,TEXT);authorView.setTypeface(null,Typeface.BOLD);meta.addView(authorView);
        String time=m.optString("timestamp");TextView stamp=text(formatTime(time)+(m.isNull("edited_timestamp")?"":"  •  แก้ไขแล้ว"),10,MUTED);meta.addView(stamp);LinearLayout.LayoutParams mp=new LinearLayout.LayoutParams(0,-2,1);mp.leftMargin=dp(8);head.addView(meta,mp);
        JSONObject ref=m.optJSONObject("referenced_message");
        if(ref!=null){JSONObject ra=ref.optJSONObject("author");String rn=ra==null?"?":cleanName(ra.optString("global_name",""),cleanName(ra.optString("username",""),"?"));String rc=ref.optString("content","");if(rc.length()>80)rc=rc.substring(0,80)+"…";TextView rv=text("↪ "+rn+": "+(rc.isEmpty()?"[ไฟล์แนบ]":rc),11,MUTED);rv.setPadding(dp(4),0,0,dp(4));card.addView(rv);}
        card.addView(head);
        if(!raw.isEmpty()){TextView content=text("",fontSize,TEXT);content.setText(styledMentions(raw,m.optJSONArray("mentions")));content.setGravity(Gravity.TOP);content.setPadding(dp(38),dp(7),0,dp(4));content.setAutoLinkMask(Linkify.WEB_URLS|Linkify.EMAIL_ADDRESSES);content.setMovementMethod(LinkMovementMethod.getInstance());card.addView(content);}
        JSONArray attachments=m.optJSONArray("attachments");for(int i=0;attachments!=null&&i<attachments.length();i++)addAttachmentPreview(card,attachments.optJSONObject(i));
        JSONArray embeds=m.optJSONArray("embeds");for(int i=0;embeds!=null&&i<embeds.length();i++){JSONObject e=embeds.optJSONObject(i);if(e!=null)addEmbed(card,e);}
        JSONArray reactions=m.optJSONArray("reactions");if(reactions!=null&&reactions.length()>0){LinearLayout rr=row();for(int i=0;i<reactions.length();i++){JSONObject x=reactions.getJSONObject(i);JSONObject eo=x.optJSONObject("emoji");String ename=eo==null?"?":eo.optString("name","?");String eid=eo==null?"":eo.optString("id","");final String key=eid.isEmpty()||eid.equals("null")?ename:ename+":"+eid;final boolean mine=x.optBoolean("me");TextView chip=text((key.equals(ename)?ename:":"+ename+":")+" "+x.optInt("count"),12,TEXT);chip.setPadding(dp(8),dp(5),dp(8),dp(5));chip.setBackground(shape(mine?0xFF3B4270:PANEL2,8));chip.setOnClickListener(v->toggleReaction(id,key,mine));LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-2,-2);rp.rightMargin=dp(5);rr.addView(chip,rp);}card.addView(rr);}
        card.setOnLongClickListener(v->{messageMenu(id,name,raw,uid.equals(botId));return true;});
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(8);messages.addView(card,p);if(animate)animateIn(card,Math.min(messages.getChildCount(),6));
    }
    void addAttachmentPreview(LinearLayout parent,JSONObject file){
        if(file==null)return;String filename=file.optString("filename","ไฟล์แนบ"),url=file.optString("url",""),mime=file.optString("content_type","");if(url.isEmpty())return;
        String lower=filename.toLowerCase(Locale.ROOT);boolean videoByExtension=lower.matches(".*\\.(mp4|webm|m4v|mov|3gp|3g2|mkv|avi|mpeg|mpg|ogv|flv|wmv|mts|m2ts|ts|vob|asf)$");if(videoByExtension){mime="video/*";}else if(mime.isEmpty()||mime.equals("application/octet-stream")){if(lower.matches(".*\\.(png|jpg|jpeg|webp|gif|bmp)$"))mime="image/*";else if(lower.matches(".*\\.(mp3|m4a|aac|ogg|wav|flac)$"))mime="audio/*";else if(lower.endsWith(".pdf"))mime="application/pdf";}
        final String attachmentUrl=url, attachmentFilename=filename, attachmentMime=mime;
        if(mime.startsWith("image/")){
            TextView label=text("▧  "+filename,12,MUTED);label.setPadding(dp(38),dp(8),0,dp(4));parent.addView(label);
            ImageView preview=new ImageView(this);preview.setAdjustViewBounds(true);preview.setScaleType(ImageView.ScaleType.FIT_CENTER);preview.setMaxHeight(dp(250));preview.setBackground(shape(PANEL2,12));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.leftMargin=dp(38);p.topMargin=dp(3);p.bottomMargin=dp(7);parent.addView(preview,p);Glide.with(this).load(attachmentUrl).into(preview);preview.setOnClickListener(v->showImagePreview(attachmentUrl,attachmentFilename));
            return;
        }
        if(mime.startsWith("video/")){
            TextView label=text("▶  "+filename,12,MUTED);label.setPadding(dp(38),dp(8),0,dp(4));parent.addView(label);
            FrameLayout preview=new FrameLayout(this);preview.setBackground(shape(0xFF111318,12));
            LinearLayout previewContent=col();previewContent.setGravity(Gravity.CENTER);
            TextView play=text("▶",30,Color.WHITE);play.setGravity(Gravity.CENTER);play.setBackground(shape(0xCC424B78,36));
            previewContent.addView(play,new LinearLayout.LayoutParams(dp(58),dp(58)));
            TextView hint=text("แตะเพื่อเล่นวิดีโอ",12,0xFFD5D9E2);hint.setGravity(Gravity.CENTER);hint.setPadding(0,dp(8),0,0);previewContent.addView(hint);
            preview.addView(previewContent,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
            preview.setOnClickListener(v->playVideo(attachmentUrl,attachmentFilename));
            LinearLayout.LayoutParams previewParams=new LinearLayout.LayoutParams(-1,dp(158));previewParams.leftMargin=dp(38);previewParams.bottomMargin=dp(5);parent.addView(preview,previewParams);
            TextView download=subtleAction("↓  ดาวน์โหลดวิดีโอ",()->downloadAttachment(attachmentUrl,attachmentFilename,attachmentMime));
            LinearLayout.LayoutParams downloadParams=new LinearLayout.LayoutParams(-2,-2);downloadParams.leftMargin=dp(38);downloadParams.bottomMargin=dp(8);parent.addView(download,downloadParams);
            return;
        }
        LinearLayout row=row();TextView icon=text(mime.startsWith("audio/")?"♫":lower.endsWith(".pdf")?"▤":"▧",22,ACCENT);row.addView(icon,new LinearLayout.LayoutParams(dp(38),dp(42)));
        LinearLayout details=col();TextView name=text(filename,13,TEXT);name.setTypeface(null,Typeface.BOLD);details.addView(name);long size=file.optLong("size",0);details.addView(text(mime+"  ·  "+formatFileSize(size),10,MUTED));row.addView(details,new LinearLayout.LayoutParams(0,-2,1));
        // Keep a dedicated audio control for streaming playback and a generic file action for the rest.
        if(mime.startsWith("audio/")){TextView audio=subtleAction("▶ เล่นเสียง",null);audio.setOnClickListener(v->playAudio(attachmentUrl,audio));row.addView(audio);}else{TextView action=subtleAction(lower.endsWith(".pdf")?"ดู PDF":"เปิด / ดาวน์โหลด",()->openAttachment(attachmentUrl,attachmentFilename,attachmentMime));row.addView(action);}
        row.setPadding(dp(8),dp(6),dp(8),dp(6));row.setBackground(shape(PANEL2,10));LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,-2);rp.leftMargin=dp(38);rp.bottomMargin=dp(7);parent.addView(row,rp);
    }
    void playVideo(String url,String filename){
        releaseActiveMedia();
        Dialog playerDialog=new Dialog(this);
        activeVideoDialog=playerDialog;
        LinearLayout panel=col();panel.setPadding(dp(12),dp(12),dp(12),dp(12));panel.setBackground(shape(BG,18));
        TextView title=text(filename,13,TEXT);title.setTypeface(null,Typeface.BOLD);title.setPadding(dp(3),dp(3),dp(3),dp(10));panel.addView(title);
        FrameLayout frame=new FrameLayout(this);frame.setBackgroundColor(Color.BLACK);
        androidx.media3.ui.PlayerView view=new androidx.media3.ui.PlayerView(this);
        frame.addView(view,new FrameLayout.LayoutParams(-1,-1));
        TextView status=text("กำลังโหลดวิดีโอ...",12,0xFFD5D9E2);status.setGravity(Gravity.CENTER);
        frame.addView(status,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER));
        panel.addView(frame,new LinearLayout.LayoutParams(-1,dp(220)));
        TextView info=text("",11,MUTED);panel.addView(info);
        LinearLayout r1=row();r1.setPadding(0,dp(8),0,0);
        r1.addView(subtleAction("▷ เปิดด้วยแอปอื่น",()->openExternalVideo(url)),new LinearLayout.LayoutParams(0,-2,1));
        r1.addView(subtleAction("⧉ คัดลอกลิงก์",()->{((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("video_url",url));toast("คัดลอกลิงก์วิดีโอแล้ว");}),new LinearLayout.LayoutParams(0,-2,1));
        panel.addView(r1);
        LinearLayout r2=row();
        r2.addView(subtleAction("↓ ดาวน์โหลด",()->downloadAttachment(url,filename,"video/*")),new LinearLayout.LayoutParams(0,-2,1));
        r2.addView(subtleAction("ปิด",playerDialog::dismiss),new LinearLayout.LayoutParams(0,-2,1));
        panel.addView(r2);
        androidx.media3.exoplayer.DefaultRenderersFactory factory=new androidx.media3.exoplayer.DefaultRenderersFactory(this).setEnableDecoderFallback(true);
        androidx.media3.exoplayer.ExoPlayer player=new androidx.media3.exoplayer.ExoPlayer.Builder(this,factory).build();
        activeExo=player;view.setPlayer(player);
        player.addListener(new androidx.media3.common.Player.Listener(){
            @Override public void onPlaybackStateChanged(int state){if(state==androidx.media3.common.Player.STATE_READY)status.setVisibility(View.GONE);}
            @Override public void onVideoSizeChanged(androidx.media3.common.VideoSize size){
                if(size.width<=0||size.height<=0)return;
                float pixelRatio=size.pixelWidthHeightRatio>0f?size.pixelWidthHeightRatio:1f;
                float aspect=(size.width*pixelRatio)/(float)size.height;
                if(size.unappliedRotationDegrees==90||size.unappliedRotationDegrees==270)aspect=1f/aspect;
                if(!Float.isFinite(aspect)||aspect<=0f)return;
                int maxW=getResources().getDisplayMetrics().widthPixels-dp(48);
                int maxH=(int)(getResources().getDisplayMetrics().heightPixels*0.55f);
                int fittedHeight=Math.min(maxH,Math.max(dp(120),Math.round(maxW/aspect)));
                ViewGroup.LayoutParams lp=frame.getLayoutParams();lp.height=fittedHeight;frame.setLayoutParams(lp);
            }
            @Override public void onPlayerError(androidx.media3.common.PlaybackException error){
                status.setVisibility(View.VISIBLE);status.setText("เครื่องนี้เล่นวิดีโอนี้ไม่ได้ (ตัวถอดรหัสไม่รองรับหรือไฟล์เสีย)\nลองกด \"เปิดด้วยแอปอื่น\" เช่น VLC หรือ MX Player");
                info.setText("รหัสข้อผิดพลาด: "+error.getErrorCodeName());
            }
        });
        playerDialog.setContentView(panel);
        playerDialog.setOnDismissListener(d->{if(activeExo==player){activeExo=null;try{player.release();}catch(Exception ignored){}}if(activeVideoDialog==playerDialog)activeVideoDialog=null;mediaPlaying=false;});
        playerDialog.show();
        Window window=playerDialog.getWindow();
        if(window!=null){window.setBackgroundDrawableResource(android.R.color.transparent);window.setLayout(-1,-2);window.setGravity(Gravity.CENTER);}
        mediaPlaying=true;
        player.setMediaItem(androidx.media3.common.MediaItem.fromUri(Uri.parse(url)));player.prepare();player.play();
    }
    void openExternalVideo(String url){Intent i=new Intent(Intent.ACTION_VIEW);i.setDataAndType(Uri.parse(url),"video/*");try{startActivity(Intent.createChooser(i,"เปิดวิดีโอด้วย"));}catch(Exception e){toast("ไม่พบแอปเล่นวิดีโอ ลองติดตั้ง VLC หรือ MX Player");}}
    void loadOlder(){
        String before=olderMsgs.isEmpty()?latestOldest:olderMsgs.get(0).optString("id");if(before==null||before.isEmpty())return;
        String ch=channel;
        api("GET","/channels/"+ch+"/messages?limit=50&before="+before,null,r->{if(!ch.equals(channel))return;JSONArray a=new JSONArray(r);if(a.length()<50)noMoreOlder=true;for(int i=0;i<a.length();i++)olderMsgs.add(0,a.getJSONObject(i));lastMessagesRaw="";loadMessages();});
    }
    void searchMessages(){
        EditText q=field("ค้นหาในข้อความที่โหลดอยู่",false);q.setText(messageFilter);
        dialog().setTitle("ค้นหาข้อความ").setView(q).setPositiveButton("ค้นหา",(d,w)->{messageFilter=q.getText().toString().trim();lastMessagesRaw="";loadMessages();}).setNeutralButton("ล้าง",(d,w)->{messageFilter="";lastMessagesRaw="";loadMessages();}).setNegativeButton("ปิด",null).show();
    }
    boolean passesFilter(JSONObject m){
        if(messageFilter.isEmpty())return true;JSONObject au=m.optJSONObject("author");
        String hay=(m.optString("content","")+" "+(au==null?"":au.optString("username","")+" "+au.optString("global_name",""))+" "+m.optString("embeds","")).toLowerCase(Locale.ROOT);
        return hay.contains(messageFilter.toLowerCase(Locale.ROOT));
    }
    void chooseFontSize(){String[] labels={"เล็ก (12)","ปกติ (14)","ใหญ่ (16)","ใหญ่มาก (18)"};int[] values={12,14,16,18};int checked=1;for(int i=0;i<values.length;i++)if(values[i]==fontSize)checked=i;dialog().setTitle("ขนาดตัวอักษรข้อความ").setSingleChoiceItems(labels,checked,(d,i)->{fontSize=values[i];prefs.edit().putInt("font_size",fontSize).apply();d.dismiss();settings();}).setNegativeButton("ยกเลิก",null).show();}
    String formatFileSize(long size){if(size<=0)return "ขนาดไฟล์ไม่ระบุ";if(size<1024)return size+" B";if(size<1024*1024)return String.format(Locale.US,"%.1f KB",size/1024.0);return String.format(Locale.US,"%.1f MB",size/(1024.0*1024.0));}
    void showImagePreview(String url,String filename){
        Dialog d=new Dialog(this);LinearLayout box=col();box.setPadding(dp(10),dp(10),dp(10),dp(10));box.setBackground(shape(BG,18));TextView title=text(filename,13,TEXT);title.setPadding(dp(5),dp(4),dp(5),dp(8));box.addView(title);
        ImageView image=new ImageView(this);image.setScaleType(ImageView.ScaleType.FIT_CENTER);box.addView(image,new LinearLayout.LayoutParams(-1,0,1));Glide.with(this).load(url).into(image);box.addView(subtleAction("ปิด",d::dismiss));d.setContentView(box);d.show();Window w=d.getWindow();if(w!=null){w.setBackgroundDrawableResource(android.R.color.transparent);w.setLayout(-1,(int)(getResources().getDisplayMetrics().heightPixels*0.88));}
    }
    void playAudio(String url,TextView button){
        if(activeAudioPlayer!=null){try{activeAudioPlayer.release();}catch(Exception ignored){}activeAudioPlayer=null;mediaPlaying=false;}
        try{MediaPlayer player=new MediaPlayer();activeAudioPlayer=player;player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());player.setDataSource(url);
            player.setOnPreparedListener(mp->{if(activeAudioPlayer!=mp)return;mp.start();mediaPlaying=true;button.setText("Ⅱ กำลังเล่น");});
            player.setOnCompletionListener(mp->{mediaPlaying=false;button.setText("▶ เล่นเสียง");mp.release();if(activeAudioPlayer==mp)activeAudioPlayer=null;});
            player.setOnErrorListener((mp,what,extra)->{mediaPlaying=false;button.setText("▶ เล่นเสียง");mp.release();if(activeAudioPlayer==mp)activeAudioPlayer=null;toast("เล่นเสียงนี้ไม่ได้ ลองดาวน์โหลดไฟล์แทน");return true;});player.prepareAsync();button.setText("กำลังโหลดเสียง…");
        }catch(Exception e){mediaPlaying=false;toast("เปิดเสียงไม่สำเร็จ");}
    }
    void releaseActiveMedia(){if(activeExo!=null){try{activeExo.release();}catch(Exception ignored){}activeExo=null;}if(activeAudioPlayer!=null){try{activeAudioPlayer.release();}catch(Exception ignored){}activeAudioPlayer=null;}Dialog videoDialog=activeVideoDialog;activeVideoDialog=null;if(videoDialog!=null&&videoDialog.isShowing())videoDialog.dismiss();if(activeVideoView!=null){try{activeVideoView.stopPlayback();}catch(Exception ignored){}activeVideoView=null;}mediaPlaying=false;if(typingClearTask!=null){ui.removeCallbacks(typingClearTask);typingClearTask=null;}if(typingView!=null)typingView.setText("");}
    boolean isTextPreview(String filename,String mime){String f=filename.toLowerCase(Locale.ROOT);return mime.startsWith("text/")||mime.equals("application/json")||mime.equals("application/xml")||f.endsWith(".txt")||f.endsWith(".md")||f.endsWith(".json")||f.endsWith(".xml")||f.endsWith(".csv")||f.endsWith(".log");}
    void openAttachment(String url,String filename,String mime){if(filename.toLowerCase(Locale.ROOT).endsWith(".pdf")||mime.equals("application/pdf")){previewPdf(url,filename);return;}if(isTextPreview(filename,mime)){previewText(url,filename);return;}downloadAttachment(url,filename,mime);}
    void downloadAttachment(String url,String filename,String mime){try{DownloadManager manager=(DownloadManager)getSystemService(DOWNLOAD_SERVICE);DownloadManager.Request req=new DownloadManager.Request(Uri.parse(url)).setTitle(filename).setDescription("BotChat Studio · ดาวน์โหลดไฟล์แนบ").setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);if(mime!=null&&!mime.isEmpty())req.setMimeType(mime);manager.enqueue(req);toast("เริ่มดาวน์โหลด "+filename);}catch(Exception e){openUrl(url);}}
    void previewText(String url,String filename){Request req=new Request.Builder().url(url).build();http.newCall(req).enqueue(new Callback(){public void onFailure(Call c,IOException e){ui.post(()->toast("โหลดไฟล์ข้อความไม่สำเร็จ"));}public void onResponse(Call c,Response r)throws IOException{try(ResponseBody b=r.body()){if(!r.isSuccessful()||b==null){ui.post(()->toast("เปิดไฟล์ไม่ได้"));return;}if(b.contentLength()>512*1024){ui.post(()->downloadAttachment(url,filename,"application/octet-stream"));return;}String value=b.string();if(value.length()>200000)value=value.substring(0,200000)+"\\n… ตัดข้อความที่เหลือเพื่อป้องกันแอปหน่วง";String content=value;ui.post(()->{ScrollView scroll=new ScrollView(MainActivity.this);TextView t=text(content,12,TEXT);t.setTextIsSelectable(true);t.setGravity(Gravity.TOP);t.setPadding(dp(12),dp(10),dp(12),dp(10));scroll.addView(t);dialog().setTitle(filename).setView(scroll).setPositiveButton("ปิด",null).setNeutralButton("ดาวน์โหลด",(d,w)->downloadAttachment(url,filename,"text/plain")).show();});}}});}
    void previewPdf(String url,String filename){toast("กำลังโหลดตัวอย่าง PDF…");Request req=new Request.Builder().url(url).build();http.newCall(req).enqueue(new Callback(){public void onFailure(Call c,IOException e){ui.post(()->toast("โหลด PDF ไม่สำเร็จ"));}public void onResponse(Call c,Response r)throws IOException{try(ResponseBody b=r.body()){if(!r.isSuccessful()||b==null){ui.post(()->toast("เปิด PDF ไม่สำเร็จ"));return;}if(b.contentLength()>30L*1024*1024){ui.post(()->toast("PDF ใหญ่เกิน 30 MB สำหรับดูตัวอย่าง กรุณาดาวน์โหลด"));return;}File file=File.createTempFile("botchat-preview-",".pdf",getCacheDir());try(InputStream in=b.byteStream();FileOutputStream out=new FileOutputStream(file)){byte[] buf=new byte[8192];int total=0,n;while((n=in.read(buf))!=-1){total+=n;if(total>30*1024*1024)throw new IOException("too large");out.write(buf,0,n);}}ui.post(()->showPdfPreview(file,filename));}catch(Exception e){ui.post(()->toast("ไฟล์ PDF เสียหายหรือไม่รองรับ"));}}});}
    void showPdfPreview(File file,String filename){
        try{final ParcelFileDescriptor fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);final PdfRenderer renderer=new PdfRenderer(fd);final int[] current={0};Dialog d=new Dialog(this);LinearLayout panel=col();panel.setPadding(dp(12),dp(10),dp(12),dp(12));panel.setBackground(shape(BG,18));panel.addView(text(filename,13,TEXT));ImageView image=new ImageView(this);image.setScaleType(ImageView.ScaleType.FIT_CENTER);ScrollView scroll=new ScrollView(this);scroll.addView(image);panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));LinearLayout controls=row();TextView prev=subtleAction("‹ ก่อนหน้า",null),label=text("",12,MUTED),next=subtleAction("ถัดไป ›",null);controls.addView(prev);controls.addView(label,new LinearLayout.LayoutParams(0,-2,1));controls.addView(next);panel.addView(controls);Runnable draw=()->{try(PdfRenderer.Page page=renderer.openPage(current[0])){int width=dp(330),height=Math.max(1,width*page.getHeight()/page.getWidth());Bitmap bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);page.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);image.setImageBitmap(bitmap);label.setText((current[0]+1)+" / "+renderer.getPageCount());}catch(Exception e){toast("แสดงหน้า PDF ไม่สำเร็จ");}};prev.setOnClickListener(v->{if(current[0]>0){current[0]--;draw.run();}});next.setOnClickListener(v->{if(current[0]<renderer.getPageCount()-1){current[0]++;draw.run();}});d.setOnDismissListener(x->{try{renderer.close();fd.close();}catch(Exception ignored){}file.delete();});d.setContentView(panel);d.show();Window w=d.getWindow();if(w!=null){w.setBackgroundDrawableResource(android.R.color.transparent);w.setLayout(-1,(int)(getResources().getDisplayMetrics().heightPixels*0.88));}draw.run();}catch(Exception e){file.delete();toast("เปิด PDF ไม่สำเร็จ ลองดาวน์โหลดไฟล์");}
    }
    java.util.regex.Pattern mentionPattern(){
        return java.util.regex.Pattern.compile("<@!?([0-9]{17,20})>|<@&([0-9]{17,20})>|(?i)(?<![A-Za-z0-9_])@(everyone|here)\\b");
    }
    void styleComposerMentions(Editable editable){
        for(ForegroundColorSpan span:editable.getSpans(0,editable.length(),ForegroundColorSpan.class))editable.removeSpan(span);
        for(BackgroundColorSpan span:editable.getSpans(0,editable.length(),BackgroundColorSpan.class))editable.removeSpan(span);
        for(StyleSpan span:editable.getSpans(0,editable.length(),StyleSpan.class))editable.removeSpan(span);
        java.util.regex.Matcher matcher=mentionPattern().matcher(editable);
        while(matcher.find()){
            editable.setSpan(new ForegroundColorSpan(0xFF69A8FF),matcher.start(),matcher.end(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            editable.setSpan(new BackgroundColorSpan(0x333D75D8),matcher.start(),matcher.end(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            editable.setSpan(new StyleSpan(Typeface.BOLD),matcher.start(),matcher.end(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }
    CharSequence styledMentions(String raw,JSONArray users){
        raw=raw.replaceAll("<a?:(\\w+):\\d+>",":$1:");
        SpannableStringBuilder out=new SpannableStringBuilder();
        java.util.regex.Pattern pattern=mentionPattern();
        java.util.regex.Matcher matcher=pattern.matcher(raw);
        int cursor=0;
        while(matcher.find()){
            out.append(raw.substring(cursor,matcher.start()));
            String visible;
            if(matcher.group(1)!=null){
                String id=matcher.group(1),name="สมาชิก";
                for(int i=0;users!=null&&i<users.length();i++){
                    JSONObject user=users.optJSONObject(i);if(user==null||!id.equals(user.optString("id")))continue;
                    JSONObject member=user.optJSONObject("member");
                    name=cleanName(member==null?"":member.optString("nick",""),cleanName(user.optString("global_name",""),cleanName(user.optString("username",""),"สมาชิก")));
                    break;
                }
                visible="@"+name;
            }else if(matcher.group(2)!=null){
                String id=matcher.group(2);
                visible="@"+(roleNames.containsKey(id)?roleNames.get(id):"role");
            }else{
                visible=matcher.group(3).toLowerCase(Locale.ROOT).equals("everyone")?"@everyone":"@here";
            }
            int spanStart=out.length();out.append(visible);int spanEnd=out.length();
            out.setSpan(new ForegroundColorSpan(0xFF69A8FF),spanStart,spanEnd,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            out.setSpan(new BackgroundColorSpan(0x333D75D8),spanStart,spanEnd,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            out.setSpan(new StyleSpan(Typeface.BOLD),spanStart,spanEnd,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            cursor=matcher.end();
        }
        out.append(raw.substring(cursor));
        return markdown(out);
    }
    void toggleReaction(String id,String key,boolean mine){api(mine?"DELETE":"PUT","/channels/"+channel+"/messages/"+id+"/reactions/"+Uri.encode(key)+"/@me",new byte[0],null,r->loadMessages());}
    CharSequence markdown(SpannableStringBuilder b){
        applyStyle(b,"```(?:[a-zA-Z0-9]+\\n)?([\\s\\S]+?)```",0);
        applyStyle(b,"`([^`\\n]+)`",0);
        applyStyle(b,"\\*\\*(.+?)\\*\\*",1);
        applyStyle(b,"__(.+?)__",2);
        applyStyle(b,"~~(.+?)~~",3);
        applyStyle(b,"\\*([^*\\n]+)\\*",4);
        return b;
    }
    void applyStyle(SpannableStringBuilder b,String regex,int kind){
        java.util.regex.Pattern pattern=java.util.regex.Pattern.compile(regex);
        int from=0;
        while(from<=b.length()){
            java.util.regex.Matcher m=pattern.matcher(b);
            if(!m.find(from))break;
            String inner=m.group(1);int at=m.start();int end=at+inner.length();
            b.replace(at,m.end(),inner);
            int flag=android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
            if(kind==0){b.setSpan(new android.text.style.TypefaceSpan("monospace"),at,end,flag);b.setSpan(new BackgroundColorSpan(0x44000000),at,end,flag);}
            else if(kind==1)b.setSpan(new StyleSpan(Typeface.BOLD),at,end,flag);
            else if(kind==2)b.setSpan(new android.text.style.UnderlineSpan(),at,end,flag);
            else if(kind==3)b.setSpan(new android.text.style.StrikethroughSpan(),at,end,flag);
            else b.setSpan(new StyleSpan(Typeface.ITALIC),at,end,flag);
            from=end;
        }
    }
    void addEmbed(LinearLayout card,JSONObject e){
        LinearLayout wrap=row();
        View bar=new View(this);bar.setBackgroundColor(e.has("color")?(0xFF000000|e.optInt("color")):0xFF5865F2);
        wrap.addView(bar,new LinearLayout.LayoutParams(dp(4),-1));
        LinearLayout inner=col();inner.setPadding(dp(10),dp(8),dp(10),dp(8));inner.setBackground(shape(PANEL2,8));
        JSONObject au=e.optJSONObject("author");
        if(au!=null&&!au.optString("name","").isEmpty())inner.addView(text(au.optString("name"),11,MUTED));
        String title=e.optString("title","");
        if(!title.isEmpty()){TextView t=text("",14,TEXT);t.setText(markdown(new SpannableStringBuilder(title)));t.setTypeface(null,Typeface.BOLD);String url=e.optString("url","");if(!url.isEmpty()){t.setTextColor(0xFF69A8FF);t.setOnClickListener(v->openUrl(url));}inner.addView(t);}
        String desc=e.optString("description","");
        if(!desc.isEmpty()){TextView t=text("",13,TEXT);t.setText(markdown(new SpannableStringBuilder(desc.replaceAll("<a?:(\\w+):\\d+>",":$1:"))));t.setMovementMethod(LinkMovementMethod.getInstance());inner.addView(t);}
        JSONArray fields=e.optJSONArray("fields");
        for(int i=0;fields!=null&&i<fields.length();i++){JSONObject f=fields.optJSONObject(i);if(f==null)continue;TextView n=text(f.optString("name"),12,TEXT);n.setTypeface(null,Typeface.BOLD);inner.addView(n);TextView v=text("",12,MUTED);v.setText(markdown(new SpannableStringBuilder(f.optString("value"))));inner.addView(v);}
        JSONObject img=e.optJSONObject("image");if(img==null)img=e.optJSONObject("thumbnail");
        if(img!=null&&img.optString("url","").startsWith("http")){ImageView iv=new ImageView(this);iv.setAdjustViewBounds(true);iv.setMaxHeight(dp(260));iv.setScaleType(ImageView.ScaleType.FIT_START);inner.addView(iv,new LinearLayout.LayoutParams(-1,-2));loadImage(img.optString("url"),iv);}
        JSONObject foot=e.optJSONObject("footer");
        if(foot!=null&&!foot.optString("text","").isEmpty())inner.addView(text(foot.optString("text"),10,MUTED));
        wrap.addView(inner,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams wp=new LinearLayout.LayoutParams(-1,-2);wp.leftMargin=dp(38);wp.topMargin=dp(4);card.addView(wrap,wp);
    }
    void showUserProfile(String name,String id,JSONObject author){if(id.isEmpty())return;String type=author.optBoolean("bot")?"BOT":"MEMBER";dialog().setTitle(name).setMessage(type+"\nUser ID: "+id).setPositiveButton("คัดลอก ID",(d,w)->{((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("user_id",id));toast("คัดลอก User ID แล้ว");}).setNegativeButton("ปิด",null).show();}
    String formatTime(String iso){try{java.text.SimpleDateFormat in=new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss",Locale.US);Date d=in.parse(iso.substring(0,19));return new SimpleDateFormat("dd MMM  HH:mm",Locale.getDefault()).format(d);}catch(Exception e){return iso;}}
    void openUrl(String u){try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(u)));}catch(Exception e){toast("เปิดลิงก์ไม่ได้");}}
    void messageMenu(String id,String author,String raw,boolean mine){
        final Dialog dialog=new Dialog(this);
        LinearLayout sheet=col();sheet.setPadding(dp(18),dp(14),dp(18),dp(20));sheet.setBackground(shape(PANEL,22));
        View handle=new View(this);handle.setBackground(shape(MUTED,4));LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(dp(38),dp(4));hp.gravity=Gravity.CENTER;sheet.addView(handle,hp);
        TextView title=heading("ข้อความจาก "+author);title.setTextSize(17);sheet.addView(title);
        sheet.addView(text("เลือกการกระทำ หรือแตะ Reaction ด้านล่าง",12,MUTED));gap(sheet,10);
        HorizontalScrollView reactions=new HorizontalScrollView(this);reactions.setHorizontalScrollBarEnabled(false);LinearLayout reactionRow=row();
        String[] quick={"👍","❤️","😂","😮","😢","🎉","🔥","👀"};
        for(String emoji:quick){TextView chip=text(emoji,22,TEXT);chip.setGravity(Gravity.CENTER);chip.setBackground(shape(PANEL2,14));LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(dp(48),dp(44));cp.rightMargin=dp(7);reactionRow.addView(chip,cp);chip.setOnClickListener(v->{dialog.dismiss();react(id,emoji);});}
        reactions.addView(reactionRow);sheet.addView(reactions);gap(sheet,12);
        String path="/channels/"+channel+"/messages/"+id;
        addMenuAction(sheet,"↩   ตอบกลับ","เขียนข้อความโดยอ้างอิงข้อความนี้",()->{replyTo=id;editId=null;composer.setHint("ตอบกลับ "+author);composer.requestFocus();dialog.dismiss();},false);
        addMenuAction(sheet,"＋   เพิ่ม Reaction","เลือก Emoji เพิ่มเติม",()->{dialog.dismiss();EditText e=field("Emoji หรือ Custom Emoji",false);dialog().setTitle("เพิ่ม Reaction").setView(e).setNegativeButton("ยกเลิก",null).setPositiveButton("เพิ่ม",(x,y)->{if(!e.getText().toString().trim().isEmpty())react(id,e.getText().toString().trim());}).show();},false);
        addMenuAction(sheet,"▣   คัดลอกข้อความ","คัดลอกเนื้อหาไปยังคลิปบอร์ด",()->{((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("message",raw));toast("คัดลอกแล้ว");dialog.dismiss();},false);
        addMenuAction(sheet,"↗   คัดลอกลิงก์ข้อความ","เปิดข้อความนี้จาก Discord",()->{String link="https://discord.com/channels/"+guild+"/"+channel+"/"+id;((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("message_link",link));toast("คัดลอกลิงก์ข้อความแล้ว");dialog.dismiss();},false);
        if(mine){
            addMenuAction(sheet,"✎   แก้ไขข้อความ","แก้ไขข้อความที่บอทส่ง",()->{editId=id;replyTo=null;composer.setText(raw);composer.setHint("แก้ไขข้อความ");composer.requestFocus();dialog.dismiss();},false);
            addMenuAction(sheet,"📌   ปักหมุดข้อความ","เพิ่มข้อความนี้ไว้ในรายการปักหมุด",()->{dialog.dismiss();api("PUT",path+"/pins",new byte[0],null,r->{toast("ปักหมุดข้อความแล้ว");loadMessages();});},false);
            addMenuAction(sheet,"⌫   ลบข้อความ","ลบข้อความนี้ออกจากช่อง",()->{dialog.dismiss();Runnable remove=()->api("DELETE",path,null,r->loadMessages());if(confirmDelete)dialog().setMessage("ยืนยันลบข้อความนี้?").setNegativeButton("ยกเลิก",null).setPositiveButton("ลบ",(x,y)->remove.run()).show();else remove.run();},true);
        }
        addMenuAction(sheet,"⚑   ข้อมูลข้อความ","คัดลอก Message ID",()->{((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("message_id",id));toast("คัดลอก Message ID แล้ว");dialog.dismiss();},false);
        dialog.setContentView(sheet);
        dialog.show();
        Window w=dialog.getWindow();
        if(w!=null){w.setBackgroundDrawableResource(android.R.color.transparent);w.setLayout(-1,-2);w.setGravity(Gravity.BOTTOM);w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);WindowManager.LayoutParams lp=w.getAttributes();lp.dimAmount=0.55f;w.setAttributes(lp);}
    }
    void showPinnedMessages(){api("GET","/channels/"+channel+"/pins",null,r->{JSONArray a=new JSONArray(r);final Dialog d=new Dialog(this);LinearLayout panel=col();panel.setPadding(dp(18),dp(14),dp(18),dp(18));panel.setBackground(shape(PANEL,20));panel.addView(heading("Pinned messages"));ScrollView scroll=new ScrollView(this);LinearLayout list=col();scroll.addView(list);for(int i=0;i<a.length();i++){JSONObject m=a.optJSONObject(i);if(m==null)continue;JSONObject author=m.optJSONObject("author");if(author==null)author=new JSONObject();String name=cleanName(author.optString("global_name",""),cleanName(author.optString("username",""),"Unknown user"));String content=m.optString("content","(ไม่มีข้อความ)");TextView item=text(name+"\n"+content,13,TEXT);item.setPadding(dp(12),dp(10),dp(12),dp(10));item.setBackground(shape(PANEL2,10));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(6);list.addView(item,p);item.setOnClickListener(v->{((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("message",content));toast("คัดลอกข้อความที่ปักหมุดแล้ว");d.dismiss();});}if(a.length()==0)list.addView(text("ยังไม่มีข้อความที่ปักหมุด",13,MUTED));panel.addView(scroll,new LinearLayout.LayoutParams(-1,dp(300)));panel.addView(subtleAction("ปิด",d::dismiss));d.setContentView(panel);d.show();Window w=d.getWindow();if(w!=null){w.setBackgroundDrawableResource(android.R.color.transparent);w.setLayout(-1,-2);w.setGravity(Gravity.BOTTOM);}});}
    void addMenuAction(LinearLayout parent,String title,String subtitle,Runnable run,boolean danger){
        LinearLayout item=col();item.setPadding(dp(12),dp(10),dp(12),dp(10));item.setBackground(shape(danger?0xFF482D35:PANEL2,12));
        TextView t=text(title,14,danger?0xFFFF858D:TEXT);t.setTypeface(null,Typeface.BOLD);item.addView(t);
        item.addView(text(subtitle,11,MUTED));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(7);parent.addView(item,p);item.setOnClickListener(v->run.run());
    }
    void loadAvatar(String userId,String hash,ImageView view){
        if(userId==null||userId.isEmpty())return;
        if(hash==null||hash.isEmpty()){int index=0;try{index=(int)(Long.parseUnsignedLong(userId)%6);}catch(Exception ignored){}loadImage("https://cdn.discordapp.com/embed/avatars/"+index+".png",view);return;}
        String ext=hash.startsWith("a_")?"gif":"png";
        loadImage("https://cdn.discordapp.com/avatars/"+userId+"/"+hash+"."+ext+"?size=96",view);
    }
    void loadImage(String url,ImageView view){
        Bitmap cached=avatarCache.get(url);if(cached!=null){view.setImageBitmap(cached);return;}
        if(!avatarPending.add(url))return;
        Request request=new Request.Builder().url(url).build();
        http.newCall(request).enqueue(new Callback(){
            public void onFailure(Call call,IOException e){avatarPending.remove(url);}
            public void onResponse(Call call,Response response)throws IOException{
                try(ResponseBody body=response.body()){
                    if(!response.isSuccessful()||body==null)return;
                    byte[] bytes=body.bytes();Bitmap bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.length);
                    if(bitmap!=null)ui.post(()->{avatarCache.put(url,bitmap);view.setImageBitmap(bitmap);});
                }finally{avatarPending.remove(url);}
            }
        });
    }
    void react(String id,String emoji){api("PUT","/channels/"+channel+"/messages/"+id+"/reactions/"+Uri.encode(emoji)+"/@me",new byte[0],null,r->loadMessages());}

    void settings(){
        page(tr("การตั้งค่า","Settings"),7);LinearLayout c=scrollBody();c.addView(heading(tr("การตั้งค่าทั่วไป","General settings")));
        c.addView(text(tr("ภาษาแอป: "+("en".equals(language)?"English":"ไทย"),"App language: "+("en".equals(language)?"English":"Thai")),14,MUTED));gap(c,8);c.addView(action(tr("เปลี่ยนภาษา","Change language"),()->chooseLanguage()));gap(c,10);
        c.addView(text(tr("สถานะบอทปัจจุบัน: ","Current bot status: ")+status,14,MUTED));gap(c,10);c.addView(action(tr("เปลี่ยนสถานะบอท","Change bot status"),()->chooseStatus()));gap(c,10);
        c.addView(subtleAction("แอนิเมชัน: "+(animationsEnabled?"เปิด":"ปิด"),()->{animationsEnabled=!animationsEnabled;prefs.edit().putBoolean("animations",animationsEnabled).apply();settings();}));gap(c,8);
        c.addView(subtleAction("ยืนยันก่อนลบข้อความ: "+(confirmDelete?"เปิด":"ปิด"),()->{confirmDelete=!confirmDelete;prefs.edit().putBoolean("confirm_delete",confirmDelete).apply();settings();}));gap(c,8);
        c.addView(subtleAction("ขนาดตัวอักษรข้อความ: "+fontSize,()->chooseFontSize()));gap(c,8);
        c.addView(subtleAction("รีเฟรชแชตทุก "+refreshSeconds+" วินาที",()->chooseRefreshRate()));gap(c,8);
        c.addView(subtleAction("ตรวจสอบอัปเดต BotChat Studio",()->checkForUpdates()));gap(c,8);
        c.addView(subtleAction("สลับบัญชีบอท",()->{disconnectGateway();accountPicker();}));
        gap(c,10);c.addView(subtleAction("ออกจากบัญชีนี้",()->dialog().setMessage("นำบัญชีนี้ออกจากเครื่อง?").setNegativeButton("ยกเลิก",null).setPositiveButton("นำออก",(d,w)->{JSONObject a=accounts();a.remove(profileId);saveAccounts(a);disconnectGateway();token="";botId="";botName="";profileId="";prefs.edit().remove("active_profile").apply();accountPicker();}).show()));
        gap(c,18);c.addView(text("Token ถูกเข้ารหัสด้วย Android Keystore ในเครื่องนี้ แต่การเข้ารหัสไม่ได้ทำให้ Token ปลอดภัยหากอุปกรณ์ถูกเข้าถึงโดยผู้อื่น",12,MUTED));
    }
    int compareVersions(String left,String right){String[] a=left.replaceFirst("(?i)^v","").split("\\D+");String[] b=right.replaceFirst("(?i)^v","").split("\\D+");int size=Math.max(a.length,b.length);for(int i=0;i<size;i++){int x=i<a.length&&!a[i].isEmpty()?Integer.parseInt(a[i]):0;int y=i<b.length&&!b[i].isEmpty()?Integer.parseInt(b[i]):0;if(x!=y)return Integer.compare(x,y);}return 0;}
    void chooseRefreshRate(){String[] labels={"8 วินาที","12 วินาที","20 วินาที","30 วินาที"};int[] values={8,12,20,30};int checked=1;for(int i=0;i<values.length;i++)if(values[i]==refreshSeconds)checked=i;dialog().setTitle("ความถี่รีเฟรชแชต").setSingleChoiceItems(labels,checked,(d,i)->{refreshSeconds=values[i];prefs.edit().putInt("refresh_seconds",refreshSeconds).apply();d.dismiss();settings();if(screen==4)startPolling();}).setNegativeButton("ยกเลิก",null).show();}
    void checkForUpdates(){toast("กำลังตรวจสอบเวอร์ชันล่าสุด...");Request req=new Request.Builder().url("https://api.github.com/repos/KonthaiKoi/mod/releases/latest").header("Accept","application/vnd.github+json").build();http.newCall(req).enqueue(new Callback(){public void onFailure(Call c,IOException e){ui.post(()->toast("ตรวจสอบอัปเดตไม่สำเร็จ ตรวจอินเทอร์เน็ตแล้วลองอีกครั้ง"));}public void onResponse(Call c,Response response)throws IOException{try(ResponseBody rb=response.body()){String raw=rb==null?"":rb.string();int code=response.code();ui.post(()->{try{if(code==404){toast("ยังไม่มี Release อย่างเป็นทางการ");return;}if(code>=400){toast("ตรวจสอบอัปเดตไม่สำเร็จ ("+code+")");return;}JSONObject release=new JSONObject(raw);String tag=release.optString("tag_name","");JSONArray assets=release.optJSONArray("assets");String download="";for(int i=0;assets!=null&&i<assets.length();i++){JSONObject asset=assets.optJSONObject(i);if(asset!=null&&asset.optString("name","").toLowerCase(Locale.ROOT).endsWith(".apk")){download=asset.optString("browser_download_url","");break;}}String current=getPackageManager().getPackageInfo(getPackageName(),0).versionName;if(compareVersions(tag,current)<=0){toast("คุณใช้เวอร์ชันล่าสุดแล้ว");return;}if(download.isEmpty()){dialog().setTitle("พบ "+tag).setMessage("มีเวอร์ชันใหม่ แต่ยังไม่มี APK แนบใน Release").setPositiveButton("เปิดหน้า Release",(d,w)->openUrl(release.optString("html_url"))).setNegativeButton("ปิด",null).show();return;}final String url=download;dialog().setTitle("พบ BotChat "+tag).setMessage("เวอร์ชันปัจจุบัน: "+current+"\nระบบจะเปิดหน้าดาวน์โหลด APK เมื่อติดตั้ง Android จะตรวจสอบลายเซ็นและขออนุญาตตามปกติ").setPositiveButton("ดาวน์โหลด",(d,w)->openUrl(url)).setNegativeButton("ภายหลัง",null).show();}catch(Exception e){toast("อ่านข้อมูลอัปเดตไม่ได้");}});}}});}
    void chooseLanguage(){String[] values={"ไทย (Thai)","English"};dialog().setTitle(tr("เลือกภาษา","Choose language")).setSingleChoiceItems(values,"en".equals(language)?1:0,(d,i)->{language=i==1?"en":"th";prefs.edit().putString("language",language).apply();d.dismiss();settings();}).setNegativeButton(tr("ยกเลิก","Cancel"),null).show();}
    void chooseStatus(){String[] values={"online","idle","dnd","invisible"};dialog().setTitle(tr("สถานะบอท","Bot status")).setItems(values,(d,i)->{status=values[i];prefs.edit().putString("status",status).apply();sendPresence();settings();}).show();}
    void sendPresence(){try{if(socket!=null)socket.send(new JSONObject().put("op",3).put("d",new JSONObject().put("since",JSONObject.NULL).put("activities",new JSONArray()).put("status",status).put("afk",false)).toString());}catch(Exception ignored){}}
    void globalMenu(){String[] a={tr("ภาพรวมบัญชี","Account overview"),tr("เซิร์ฟเวอร์","Servers"),tr("ช่องข้อความ","Channels"),tr("ตั้งค่า","Settings"),tr("บัญชีบอท","Bot accounts")};dialog().setItems(a,(d,i)->{if(i==0)accountHome();else if(i==1)serverPicker();else if(i==2)loadChannels();else if(i==3)settings();else accountPicker();}).show();}

    void connectGateway(){
        if(socket!=null||!visible||token.isEmpty()||token.equals(blockedToken))return;gatewayReady=false;
        Request request=new Request.Builder().url("wss://gateway.discord.gg/?v=10&encoding=json").build();
        socket=http.newWebSocket(request,new WebSocketListener(){
            @Override public void onMessage(WebSocket ws,String s){ui.post(()->gateway(ws,s));}
            @Override public void onFailure(WebSocket ws,Throwable t,Response r){ui.post(()->scheduleReconnect(ws));}
            @Override public void onClosed(WebSocket ws,int code,String reason){ui.post(()->{if(socket==ws)socket=null;if(code==4004||code==4010||code==4011||code==4012||code==4013||code==4014){blockedToken=token;toast(code==4014||code==4013?"บอทยังไม่ได้เปิด Privileged Intents (Message Content) ใน Discord Developer Portal":code==4004?"Token ไม่ถูกต้อง":"Gateway ปฏิเสธการเชื่อมต่อ ("+code+")");return;}if(visible&&!token.isEmpty())scheduleReconnect(null);});}
            @Override public void onClosing(WebSocket ws,int code,String reason){ws.close(1000,null);}
        });
    }
    void gateway(WebSocket ws,String raw){
        if(ws!=socket)return;
        try{JSONObject m=new JSONObject(raw);if(!m.isNull("s"))sequence=m.get("s");int op=m.optInt("op");
            if(op==10){heartbeatMs=m.getJSONObject("d").getLong("heartbeat_interval");heartbeatAck=true;
                heartbeat=new Runnable(){public void run(){if(socket!=ws)return;if(!heartbeatAck){scheduleReconnect(ws);return;}heartbeatAck=false;try{ws.send(new JSONObject().put("op",1).put("d",sequence).toString());}catch(Exception e){scheduleReconnect(ws);return;}ui.postDelayed(this,heartbeatMs);}};ui.postDelayed(heartbeat,heartbeatMs/2);
                JSONObject props=new JSONObject().put("os","android").put("browser","BotChat").put("device","BotChat");
                int intents=1|512|1024|2048|32768;
                ws.send(new JSONObject().put("op",2).put("d",new JSONObject().put("token",token).put("intents",intents).put("properties",props).put("presence",new JSONObject().put("since",JSONObject.NULL).put("activities",new JSONArray()).put("status",status).put("afk",false))).toString());
            }else if(op==1){ws.send(new JSONObject().put("op",1).put("d",sequence).toString());}
            else if(op==11){heartbeatAck=true;}
            else if(op==7||op==9){scheduleReconnect(ws);}
            else if(op==0){String type=m.optString("t");JSONObject d=m.optJSONObject("d");if(d==null)return;
                if(type.equals("READY")){gatewayReady=true;reconnects=0;}
                if(screen==4&&channel.equals(d.optString("channel_id"))){if(type.equals("TYPING_START")){String typingUser=d.optString("user_id","");if(!typingUser.isEmpty()&&!typingUser.equals(botId)&&typingView!=null){JSONObject tm=d.optJSONObject("member");JSONObject tu=tm==null?null:tm.optJSONObject("user");String who=tm==null?"มีคนกำลัง":cleanName(tm.optString("nick",""),cleanName(tu==null?"":tu.optString("global_name",""),cleanName(tu==null?"":tu.optString("username",""),"มีคน")));typingView.setText(who+" กำลังพิมพ์...");if(typingClearTask!=null)ui.removeCallbacks(typingClearTask);final TextView target=typingView;typingClearTask=()->{if(typingView==target)target.setText("");};ui.postDelayed(typingClearTask,6000);}}if(type.startsWith("MESSAGE_"))loadMessages();}
            }
        }catch(Exception ignored){}
    }
    void cacheGuild(JSONObject partial){
        if(partial==null)return;String id=partial.optString("id");if(id.isEmpty())return;
        api("GET","/guilds/"+id,null,r->{JSONObject full=new JSONObject(r);guilds.put(id,full);saveGuildCache();});
    }
    void scheduleReconnect(WebSocket ws){
        if(ws!=null&&socket!=ws)return;disconnectGateway();if(!visible||token.isEmpty()||token.equals(blockedToken))return;
        if(reconnectTask!=null)ui.removeCallbacks(reconnectTask);long delay=Math.min(30000,3000L*(++reconnects));
        reconnectTask=()->connectGateway();ui.postDelayed(reconnectTask,delay);
    }
    void disconnectGateway(){if(heartbeat!=null)ui.removeCallbacks(heartbeat);if(reconnectTask!=null)ui.removeCallbacks(reconnectTask);if(socket!=null){WebSocket old=socket;socket=null;old.close(1000,"switch account");}sequence=JSONObject.NULL;gatewayReady=false;}

    void api(String method,String path,byte[] data,Done done){api(method,path,data,null,done);}
    void api(String method,String path,byte[] data,String type,Done done){
        RequestBody b=data==null?null:RequestBody.create(data,type==null?null:MediaType.parse(type));apiBody(method,path,b,done);
    }
    void apiBody(String method,String path,RequestBody body,Done done){apiBody(method,path,body,done,0);}
    void apiBody(String method,String path,RequestBody body,Done done,int attempt){
        int requestGeneration=generation;
        Request.Builder b=new Request.Builder().url(API+path).header("Authorization","Bot "+token).header("User-Agent","DiscordBot (https://github.com/KonthaiKoi/mod, 3.0)");
        if(body!=null)b.method(method,body);else if(method.equals("GET")||method.equals("DELETE"))b.method(method,null);else b.method(method,RequestBody.create(new byte[0],null));
        http.newCall(b.build()).enqueue(new Callback(){
            public void onFailure(Call call,IOException e){ui.post(()->{long now=System.currentTimeMillis();if(requestGeneration==generation&&now-lastNetToast>8000){lastNetToast=now;toast("เชื่อมต่อ Discord ไม่สำเร็จ ตรวจอินเทอร์เน็ตแล้วลองอีกครั้ง");}});}
            public void onResponse(Call call,Response response)throws IOException{try(ResponseBody rb=response.body()){String content=rb==null?"":rb.string();int code=response.code();ui.post(()->{if(requestGeneration!=generation)return;try{
                if(code==429&&attempt<2){double wait=1;try{wait=new JSONObject(content).optDouble("retry_after",1);}catch(Exception ignored){}ui.postDelayed(()->apiBody(method,path,body,done,attempt+1),(long)(Math.max(0.3,wait)*1000)+200);return;}
                if(code==401)toast("Token ไม่ถูกต้องหรือหมดอายุ");
                else if(code==403)toast("บอทไม่มีสิทธิ์เข้าถึงข้อมูลนี้");
                else if(code==404)toast("ไม่พบเซิร์ฟเวอร์ ช่อง หรือข้อความ");
                else if(code==429)toast("Discord จำกัดคำขอชั่วคราว กรุณารอสักครู่");
                else if(code>=400)toast("Discord API Error "+code);
                else if(done!=null)done.run(content);
            }catch(Exception e){toast("อ่านข้อมูลจาก Discord ไม่สำเร็จ");}});}}
        });
    }
    @Override public void onBackPressed(){if(screen==4)loadChannels();else if(screen==6)verifyGuild(guild);else if(screen==5)serverPicker();else if(screen==3||screen==7)accountHome();else if(screen==2)accountPicker();else super.onBackPressed();}
}