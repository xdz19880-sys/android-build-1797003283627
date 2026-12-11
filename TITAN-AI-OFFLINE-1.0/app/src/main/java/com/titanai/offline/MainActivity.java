package com.titanai.offline;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.DialogInterface;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int PICK_MODEL=41, PICK_FILE=42;
    private final ArrayList<String> recentTurns=new ArrayList<>();
    private String attachedContext="";
    private final int bg=Color.rgb(9,11,18), panel=Color.rgb(21,24,35), accent=Color.rgb(139,92,246), muted=Color.rgb(157,163,180);
    private LinearLayout messages; private EditText input; private TextView status,modelName; private ScrollView scroll;
    private final ExecutorService aiExecutor=Executors.newSingleThreadExecutor();
    private android.content.SharedPreferences prefs; private File modelsDir; private String activeModel=""; private boolean engineLoaded=false;
    private int contextSize=1024, maxTokens=96, cpuThreads=4; private float temperature=0.7f; private String speedProfile="متوازن"; private boolean codingMode=false; private TextView lastAssistantMessage; private boolean cloudMode=false; private String cloudModel="gpt-6.2-astra"; private TextView modeLabel;

    @Override public void onCreate(Bundle b){super.onCreate(b);getWindow().setStatusBarColor(bg);getWindow().setNavigationBarColor(bg);prefs=getSharedPreferences("titan",MODE_PRIVATE);File base=getExternalFilesDir(null);if(base==null)base=getFilesDir();modelsDir=new File(base,"models");if(!modelsDir.exists())modelsDir.mkdirs();activeModel=prefs.getString("active_model","");contextSize=prefs.getInt("context_size",1024);maxTokens=prefs.getInt("max_tokens",96);cpuThreads=chooseThreads();temperature=prefs.getFloat("temperature",0.7f);speedProfile=prefs.getString("speed_profile","متوازن");codingMode=prefs.getBoolean("coding_mode",false);cloudModel=prefs.getString("cloud_model","gpt-6.2-astra");cloudMode=prefs.getBoolean("cloud_mode",false);buildUi();restoreChat();refreshStatus();}
    private TextView text(String s,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(null,Typeface.BOLD);t.setGravity(Gravity.RIGHT);return t;}
    private GradientDrawable shape(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(radius);return d;}
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout.LayoutParams lp(int w,int h){return new LinearLayout.LayoutParams(w,h);}
    private void buildUi(){
        LinearLayout root=column();root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);root.setBackgroundColor(bg);root.setPadding(16,10,16,12);setContentView(root);
        LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout brand=column();TextView logo=text("TITAN",25,Color.WHITE,true);logo.setGravity(Gravity.RIGHT);brand.addView(logo);
        TextView sub=text("مساعدك الذكي • الإصدار 3.3",12,muted,false);sub.setPadding(0,1,0,0);brand.addView(sub);
        header.addView(brand,new LinearLayout.LayoutParams(0,-2,1));
        Button settings=button("الإعدادات ⚙");settings.setTextSize(11);settings.setBackground(shape(0xFF24283A,24));settings.setOnClickListener(v->showApiSettings());header.addView(settings,lp(-2,42));root.addView(header);
        LinearLayout modeCard=column();modeCard.setPadding(14,12,14,12);modeCard.setBackground(shape(panel,22));
        LinearLayout modeRow=new LinearLayout(this);modeRow.setGravity(Gravity.CENTER_VERTICAL);
        modeLabel=text(cloudMode?"ChatGPT API • سحابي":"TITAN Local • محلي",14,Color.WHITE,true);modeRow.addView(modeLabel,new LinearLayout.LayoutParams(0,-2,1));
        TextView live=text("●",13,cloudMode?0xFF34D399:0xFFA78BFA,true);live.setGravity(Gravity.CENTER);modeRow.addView(live,lp(28,-2));modeCard.addView(modeRow);
        TextView modeHint=text("اختر المحرك المناسب: محلي دون إنترنت أو ChatGPT عبر الإنترنت",11,muted,false);modeHint.setPadding(0,5,0,0);modeCard.addView(modeHint);
        LinearLayout switchRow=new LinearLayout(this);switchRow.setPadding(0,10,0,0);
        Button local=button("محلي");local.setOnClickListener(v->{cloudMode=false;prefs.edit().putBoolean("cloud_mode",false).apply();refreshModeUi();refreshStatus();});
        Button cloud=button("ChatGPT API");cloud.setOnClickListener(v->{if(ApiKeyStore.get(this).isEmpty()){showApiSettings();return;}cloudMode=true;prefs.edit().putBoolean("cloud_mode",true).apply();refreshModeUi();refreshStatus();});
        switchRow.addView(local,new LinearLayout.LayoutParams(0,42,1));LinearLayout.LayoutParams clp=new LinearLayout.LayoutParams(0,42,1);clp.setMargins(8,0,0,0);switchRow.addView(cloud,clp);modeCard.addView(switchRow);root.addView(modeCard);
        LinearLayout card=column();card.setPadding(14,11,14,11);card.setBackground(shape(panel,20));status=text("جارٍ فحص المحرك…",13,Color.WHITE,true);card.addView(status);modelName=text("لا يوجد نموذج نشط",11,muted,false);modelName.setPadding(0,5,0,0);card.addView(modelName);root.addView(card,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout actions=new LinearLayout(this);actions.setPadding(0,9,0,9);
        Button manage=button("النماذج");manage.setOnClickListener(v->showModelManager());actions.addView(manage,new LinearLayout.LayoutParams(0,42,1));
        Button add=button("إضافة GGUF");add.setOnClickListener(v->pick(PICK_MODEL,"*/*"));LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(0,42,1);ap.setMargins(7,0,0,0);actions.addView(add,ap);
        Button file=button("إرفاق ملف");file.setOnClickListener(v->pick(PICK_FILE,"*/*"));LinearLayout.LayoutParams fp=new LinearLayout.LayoutParams(0,42,1);fp.setMargins(7,0,0,0);actions.addView(file,fp);
        Button tools=button("الأداء");tools.setOnClickListener(v->showPerformanceSettings());LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(0,42,1);tp.setMargins(7,0,0,0);actions.addView(tools,tp);root.addView(actions);
        scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setClipToPadding(false);messages=column();messages.setPadding(2,4,2,14);scroll.addView(messages);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout composer=new LinearLayout(this);composer.setGravity(Gravity.CENTER_VERTICAL);composer.setPadding(10,7,7,7);composer.setBackground(shape(0xFF171A27,26));
        input=new EditText(this);input.setTextColor(Color.WHITE);input.setHintTextColor(muted);input.setHint("اكتب رسالتك إلى TITAN…");input.setTextSize(15);input.setMaxLines(4);input.setPadding(10,8,10,8);input.setBackgroundColor(Color.TRANSPARENT);input.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);composer.addView(input,new LinearLayout.LayoutParams(0,-2,1));
        Button send=button("إرسال ↑");send.setTextSize(13);send.setOnClickListener(v->send());composer.addView(send,lp(94,54));root.addView(composer,lp(-1,-2));
        LinearLayout quick=new LinearLayout(this);quick.setGravity(Gravity.CENTER);quick.setPadding(0,7,0,0);
        Button clear=button("محادثة جديدة");clear.setOnClickListener(v->clearChat());
        Button prompt=button("اختصار");prompt.setOnClickListener(v->{input.setText("قدّم إجابة مختصرة ومنظمة عن: ");input.setSelection(input.length());});
        Button coding=button(codingMode?"✓ برمجة":"</> برمجة");coding.setOnClickListener(v->{codingMode=!codingMode;prefs.edit().putBoolean("coding_mode",codingMode).apply();coding.setText(codingMode?"✓ برمجة":"</> برمجة");toast(codingMode?"تم تفعيل وضع البرمجة":"تم إيقاف وضع البرمجة");});
        quick.addView(clear,new LinearLayout.LayoutParams(0,40,1));LinearLayout.LayoutParams qp=new LinearLayout.LayoutParams(0,40,1);qp.setMargins(7,0,7,0);quick.addView(prompt,qp);quick.addView(coding,new LinearLayout.LayoutParams(0,40,1));root.addView(quick);
        TextView footer=text("المحلي يعمل دون إنترنت • ChatGPT API يحتاج اتصالاً ومفتاح API",10,muted,false);footer.setGravity(Gravity.CENTER);footer.setPadding(0,8,0,0);root.addView(footer);
        refreshModeUi();
    }
    private void refreshModeUi(){
        if(modeLabel!=null)modeLabel.setText(cloudMode?"ChatGPT API • سحابي":"TITAN Local • محلي");
        if(status!=null)status.setText(cloudMode?"وضع ChatGPT API جاهز عند توفر مفتاح صالح":"وضع TITAN المحلي • "+speedProfile);
    }
    private void showApiSettings(){
        LinearLayout box=column();box.setPadding(4,8,4,2);
        TextView warning=text("أدخل مفتاح OpenAI API الخاص بك. استخدام API منفصل عن اشتراك ChatGPT وقد يترتب عليه استهلاك مدفوع. لا تضع المفتاح في مستودع GitHub.",12,0xFFFFD08A,false);warning.setGravity(Gravity.RIGHT);box.addView(warning);
        EditText key=new EditText(this);key.setSingleLine(true);key.setHint("sk-... مفتاح API");key.setInputType( android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);key.setTextColor(Color.WHITE);key.setHintTextColor(muted);key.setText(ApiKeyStore.get(this));box.addView(key);
        EditText model=new EditText(this);model.setSingleLine(true);model.setHint("اسم النموذج");model.setText(cloudModel);model.setTextColor(Color.WHITE);model.setHintTextColor(muted);box.addView(model);
        new AlertDialog.Builder(this).setTitle("إعداد ChatGPT API").setView(box).setPositiveButton("حفظ",(d,w)->{
            String k=key.getText().toString().trim();String m=model.getText().toString().trim();
            if(!k.isEmpty()&&!k.startsWith("sk-")){toast("تحقق من صيغة مفتاح API");return;}
            try{if(!k.isEmpty())ApiKeyStore.put(this,k);else ApiKeyStore.clear(this);}catch(Exception ex){toast("تعذر حفظ المفتاح المشفر: "+ex.getMessage());return;}
            if(!m.isEmpty())cloudModel=m;prefs.edit().putString("cloud_model",cloudModel).apply();
            toast(k.isEmpty()?"تم حذف مفتاح API":"تم حفظ إعدادات ChatGPT API");refreshModeUi();
        }).setNeutralButton("اختبار الاتصال",(d,w)->{
            String k=key.getText().toString().trim();String m=model.getText().toString().trim();if(k.isEmpty()){toast("أدخل مفتاح API أولاً");return;}
            try{ApiKeyStore.put(this,k);}catch(Exception ex){toast("تعذر حفظ المفتاح المشفر");return;}if(!m.isEmpty())cloudModel=m;
            aiExecutor.execute(()->{String result=OpenAiClient.ask(k,cloudModel,"أجب بكلمة واحدة: متصل", "أجب باختصار.");runOnUiThread(()->new AlertDialog.Builder(this).setTitle(result.startsWith("API_ERROR:")?"فشل الاتصال":"نجح الاتصال").setMessage(result.startsWith("API_ERROR:")?result.substring(10):result).setPositiveButton("حسناً",null).show());});
        }).setNegativeButton("إغلاق",null).show();
    }
    private int chooseThreads(){int cores=Runtime.getRuntime().availableProcessors();return Math.max(2,Math.min(4,cores));}
    private void showPerformanceSettings(){
        String[] profiles={"سريع جداً","متوازن","جودة أعلى"};
        int selected=speedProfile.equals("سريع جداً")?0:speedProfile.equals("جودة أعلى")?2:1;
        new AlertDialog.Builder(this).setTitle("إعدادات تسريع TITAN")
          .setSingleChoiceItems(profiles,selected,(d,w)->{
             speedProfile=profiles[w];
             if(w==0){contextSize=512;maxTokens=48;temperature=0.65f;}
             else if(w==1){contextSize=1024;maxTokens=96;temperature=0.7f;}
             else{contextSize=1536;maxTokens=128;temperature=0.7f;}
             prefs.edit().putString("speed_profile",speedProfile).putInt("context_size",contextSize).putInt("max_tokens",maxTokens).putFloat("temperature",temperature).apply();
             if(engineLoaded)unloadEngine();refreshStatus();d.dismiss();toast("تم تفعيل وضع "+speedProfile+". قد تختلف السرعة حسب النموذج والجهاز.");
          }).setNeutralButton("معلومات الجهاز",(d,w)->showDeviceInfo()).setNegativeButton("إغلاق",null).show();
    }
    private void showDeviceInfo(){android.app.ActivityManager.MemoryInfo mi=new android.app.ActivityManager.MemoryInfo();((android.app.ActivityManager)getSystemService(ACTIVITY_SERVICE)).getMemoryInfo(mi);String msg="المعالجات المنطقية: "+Runtime.getRuntime().availableProcessors()+"\nالذاكرة المتاحة حالياً: "+formatSize(mi.availMem)+"\nالسياق: "+contextSize+"\nحد الإجابة: "+maxTokens+" رمز\nالخيوط: "+cpuThreads+"\nالنمط: "+speedProfile;new AlertDialog.Builder(this).setTitle("تشخيص الأداء المحلي").setMessage(msg).setPositiveButton("حسناً",null).show();}
    private void clearChat(){new AlertDialog.Builder(this).setMessage("حذف رسائل المحادثة المحفوظة؟").setPositiveButton("حذف",(d,w)->{messages.removeAllViews();recentTurns.clear();attachedContext="";lastAssistantMessage=null;addMessage("بدأت محادثة جديدة. اسأل TITAN AI.",false);saveChat();}).setNegativeButton("إلغاء",null).show();}
    private Button button(String s){Button b=new Button(this);b.setText(s);b.setTextSize(11);b.setTextColor(Color.WHITE);b.setAllCaps(false);b.setTypeface(null,Typeface.BOLD);b.setPadding(8,4,8,4);b.setBackground(shape(accent,16));return b;}
    private void pick(int request,String type){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType(type);i.putExtra(Intent.EXTRA_TITLE,request==PICK_MODEL?"اختر ملف نموذج GGUF":"اختر ملفاً");if(request==PICK_MODEL)i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/octet-stream","application/x-gguf","*/*"});startActivityForResult(i,request);}
    @Override protected void onActivityResult(int req,int result,Intent data){super.onActivityResult(req,result,data);if(result!=RESULT_OK||data==null)return;Uri uri=data.getData();if(req==PICK_MODEL){String original=queryName(uri);if(!original.toLowerCase(Locale.ROOT).endsWith(".gguf")){toast("اختر ملفاً بامتداد GGUF.");return;}File copied=copyModel(uri,original);if(copied==null){toast("تعذر حفظ النموذج. تحقق من مساحة التخزين.");return;}activeModel=copied.getAbsolutePath();prefs.edit().putString("active_model",activeModel).apply();unloadEngine();refreshStatus();toast("تمت إضافة النموذج وحفظه محلياً");showModelManager();}else if(req==PICK_FILE){
        String name=queryName(uri);
        if(name.toLowerCase(Locale.ROOT).endsWith(".txt") || name.toLowerCase(Locale.ROOT).endsWith(".md")){
            try(InputStream in=getContentResolver().openInputStream(uri); ByteArrayOutputStream out=new ByteArrayOutputStream()){
                if(in==null)throw new IOException("تعذر فتح الملف"); byte[] buf=new byte[8192]; int n; int total=0;
                while((n=in.read(buf))!=-1 && total<65536){int take=Math.min(n,65536-total);out.write(buf,0,take);total+=take;}
                attachedContext=new String(out.toByteArray(),java.nio.charset.StandardCharsets.UTF_8);
                addMessage("📎 تم إرفاق "+name+" ("+total+" بايت). سيُستخدم محتواه في السؤال التالي.",false);
                toast("تمت قراءة الملف محلياً");
            }catch(Exception e){toast("تعذرت قراءة الملف النصي");}
        } else {toast("الإصدار 3.0 يدعم إرفاق TXT وMD محلياً حالياً.");}
    }}
    private String queryName(Uri u){try(android.database.Cursor c=getContentResolver().query(u,null,null,null,null)){if(c!=null&&c.moveToFirst()){int x=c.getColumnIndex(OpenableColumns.DISPLAY_NAME);if(x>=0)return c.getString(x);}}catch(Exception ignored){}return "model.gguf";}
    private File copyModel(Uri uri,String original){String safe=original.replaceAll("[^A-Za-z0-9._-]","_");if(!safe.toLowerCase(Locale.ROOT).endsWith(".gguf"))safe+=".gguf";File dest=new File(modelsDir,System.currentTimeMillis()+"_"+safe);try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new BufferedOutputStream(new FileOutputStream(dest))){if(in==null)return null;byte[] buf=new byte[1024*1024];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);return dest;}catch(Exception e){if(dest.exists())dest.delete();return null;}}
    private List<File> modelFiles(){File[] fs=modelsDir.listFiles((d,n)->n.toLowerCase(Locale.ROOT).endsWith(".gguf"));List<File> out=new ArrayList<>();if(fs!=null){Arrays.sort(fs,(a,b)->Long.compare(b.lastModified(),a.lastModified()));out.addAll(Arrays.asList(fs));}return out;}
    private void showModelManager(){List<File> files=modelFiles();if(files.isEmpty()){new AlertDialog.Builder(this).setTitle("مكتبة النماذج").setMessage("لم تضف أي نموذج بعد. اضغط إضافة نموذج لاختيار ملف GGUF من ذاكرة الهاتف.").setPositiveButton("إضافة نموذج",(d,w)->pick(PICK_MODEL,"*/*")).setNegativeButton("إغلاق",null).show();return;}String[] labels=new String[files.size()];for(int i=0;i<files.size();i++){File f=files.get(i);labels[i]=(f.getAbsolutePath().equals(activeModel)?"✓ نشط  ":"")+f.getName()+"  •  "+formatSize(f.length());}new AlertDialog.Builder(this).setTitle("مكتبة النماذج ("+files.size()+")").setItems(labels,(d,which)->showModelActions(files.get(which))).setNeutralButton("إضافة نموذج",(d,w)->pick(PICK_MODEL,"*/*")).setNegativeButton("إغلاق",null).show();}
    private void showModelActions(File f){String[] actions={"تفعيل هذا النموذج","حذف النموذج من الهاتف","إلغاء"};new AlertDialog.Builder(this).setTitle(f.getName()).setItems(actions,(d,w)->{if(w==0){if(!f.getAbsolutePath().equals(activeModel)){unloadEngine();activeModel=f.getAbsolutePath();prefs.edit().putString("active_model",activeModel).apply();refreshStatus();toast("تم اختيار النموذج. سيُحمّل عند أول رسالة.");}}else if(w==1){new AlertDialog.Builder(this).setMessage("هل تريد حذف هذا النموذج نهائياً من مساحة التطبيق؟").setPositiveButton("حذف",(x,y)->{if(f.getAbsolutePath().equals(activeModel)){unloadEngine();activeModel="";prefs.edit().remove("active_model").apply();}boolean ok=f.delete();refreshStatus();toast(ok?"تم حذف النموذج":"تعذر حذف النموذج");showModelManager();}).setNegativeButton("إلغاء",null).show();}}).show();}
    private String formatSize(long bytes){return String.format(Locale.US,"%.2f GB",bytes/(1024d*1024d*1024d));}
    private void refreshStatus(){status.setText(cloudMode?"ChatGPT API • "+cloudModel:"وضع TITAN المحلي • "+(LocalEngine.isAvailable()?"محرك الاستدلال متاح":"يلزم دمج مكتبة llama.cpp")+" • "+speedProfile);File f=activeModel.isEmpty()?null:new File(activeModel);modelName.setText(cloudMode?"المحرك السحابي عبر الإنترنت • استخدام API قد يكون مدفوعاً":(f==null||!f.exists()?"اختر نموذجاً من مكتبة الهاتف":"النموذج المحدد: "+f.getName()+"  ("+formatSize(f.length())+")"));}
    private void unloadEngine(){if(engineLoaded&&LocalEngine.isAvailable()){try{LocalEngine.unload();}catch(Throwable ignored){}}engineLoaded=false;}
    private void send(){
        String q=input.getText().toString().trim(); if(q.isEmpty())return; input.setText("");
        ((InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(input.getWindowToken(),0);
        addMessage(q,true); File selected=activeModel.isEmpty()?null:new File(activeModel);
        final String context=attachedContext; attachedContext="";
        final boolean useCodingMode=codingMode; final boolean useCloud=cloudMode;
        final String prompt=buildContextPrompt(q,context,useCodingMode);
        final String sys=(useCodingMode?codingSystemPrompt():generalSystemPrompt())+"\\nالوقت المحلي الحالي للهاتف: "+new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss z",Locale.US).format(new Date())+".";
        status.setText(useCloud?"جارٍ الاتصال بـ ChatGPT API…":(useCodingMode?"وضع البرمجة المحلي • جارٍ التوليد…":"جارٍ تجهيز النموذج المحلي…"));
        aiExecutor.execute(()->{
            String answer;long started=android.os.SystemClock.elapsedRealtime();
            try{
                if(useCloud){
                    String key=ApiKeyStore.get(this);
                    if(key.isEmpty())answer="لم يتم إعداد مفتاح OpenAI API. افتح الإعدادات وأضف المفتاح.";
                    else {answer=OpenAiClient.ask(key,cloudModel,prompt,sys);if(answer.startsWith("API_ERROR:"))answer="خطأ ChatGPT API: "+answer.substring(10);}
                }else if(selected==null||!selected.exists())answer="لم يتم تحديد نموذج محلي. افتح إدارة النماذج وأضف ملف GGUF.";
                else if(!LocalEngine.isAvailable())answer="مكتبة TITAN الأصلية غير موجودة في APK. أعد بناء المشروع بعد تنفيذ scripts/setup-llama.sh.";
                else{
                    if(!engineLoaded){engineLoaded=LocalEngine.loadModel(selected.getAbsolutePath(),contextSize,cpuThreads);if(!engineLoaded)throw new IllegalStateException("load failed");}
                    answer=LocalEngine.generate(prompt,useCodingMode?Math.max(maxTokens,384):maxTokens,useCodingMode?0.35f:temperature,sys);
                    if(answer==null)answer="لم ينتج النموذج إجابة.";
                }
            }catch(Throwable e){android.util.Log.e("TITAN_INFERENCE","Inference failed",e);if(!useCloud)unloadEngine();answer="تعذر تنفيذ الطلب: "+(e.getMessage()==null?"خطأ غير معروف":e.getMessage());}
            long elapsed=Math.max(1,android.os.SystemClock.elapsedRealtime()-started);final String result=answer;
            runOnUiThread(()->{addMessage(result,false);recentTurns.add("المستخدم: "+q+"\\nTITAN: "+result);while(recentTurns.size()>8)recentTurns.remove(0);saveChat();status.setText((useCloud?"ChatGPT API":"محلي")+" • "+String.format(Locale.US,"%.1f",elapsed/1000f)+" ثانية");});
        });
    }
    private String generalSystemPrompt(){return "أنت TITAN AI، مساعد محلي مفيد. نفّذ طلب المستخدم مباشرة عندما يكون ممكناً. لا تقل إنك لا تستطيع لمجرد أن الطلب يتطلب كتابة كود. أجب بلغة المستخدم، وكن واضحاً وصادقاً، ولا تخترع نتائج أو قدرات.";}
    private String codingSystemPrompt(){return "أنت TITAN AI Coding، مساعد برمجة خبير. عندما يطلب المستخدم إنشاء برنامج أو صفحة أو آلة حاسبة أو كود، اكتب الحل مباشرة ولا ترفض الطلب إذا كان ممكناً. افهم العربية والإنجليزية. لطلبات HTML/CSS/JavaScript أنشئ ملف HTML كاملاً مستقلاً يتضمن CSS وJavaScript داخله ما لم يطلب المستخدم ملفات منفصلة. اجعل الكود قابلاً للتشغيل، منظماً ومتجاوباً مع الهاتف، مع أزرار ووظائف حقيقية. لا تكتفِ بشرح الفكرة ولا تستخدم عبارات اعتذار عامة. أخرج الكود داخل كتلة ```html عند إنشاء صفحة ويب، ثم اشرح التشغيل باختصار. إذا كان الطلب غامضاً فاختر افتراضاً عملياً واذكره باختصار.";}
    private String buildContextPrompt(String question,String fileText,boolean coding){
        String prefix=coding
                ?"مهمة برمجية: نفّذ المطلوب واكتب الكود الفعلي. لا تكتفِ بالشرح.\n"
                :"أجب باللغة التي يستخدمها المستخدم. كن دقيقاً ومباشراً، ولا تخترع معلومات.\n";
        StringBuilder history=new StringBuilder();
        int historyStart=Math.max(0,recentTurns.size()-3);
        for(int i=historyStart;i<recentTurns.size();i++)history.append(recentTurns.get(i)).append("\n");
        if(fileText!=null&&!fileText.isEmpty())history.append("\nمحتوى الملف المرفق (مقتطف محلي):\n").append(fileText).append("\n");
        String task="\nالمستخدم: "+question+"\nTITAN:";
        int maxChars=coding?Math.min(900,Math.max(600,contextSize)):Math.max(1400,contextSize*2);
        int keep=Math.max(0,maxChars-prefix.length()-task.length());
        String middle=history.toString();
        if(middle.length()>keep)middle=middle.substring(middle.length()-keep);
        return prefix+middle+task;
    }
    private void addMessage(String s,boolean user){TextView t=text(s,14,Color.WHITE,false);t.setTextIsSelectable(true);t.setPadding(14,12,14,12);t.setBackground(shape(user?0xFF392B59:panel,18));if(!user){lastAssistantMessage=t;t.setOnLongClickListener(v->{android.content.ClipboardManager cm=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);cm.setPrimaryClip(android.content.ClipData.newPlainText("TITAN AI",t.getText()));toast("تم نسخ الإجابة");return true;});}LinearLayout.LayoutParams p=lp(-1,-2);p.setMargins(user?42:0,6,user?0:42,6);messages.addView(t,p);if(scroll!=null)scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));}
    private void saveChat(){StringBuilder b=new StringBuilder();for(int i=0;i<messages.getChildCount();i++){View v=messages.getChildAt(i);if(v instanceof TextView){if(b.length()>0)b.append("\n---\n");b.append(((TextView)v).getText());}}prefs.edit().putString("chat",b.toString()).apply();}
    private void restoreChat(){String s=prefs.getString("chat","");if(!s.isEmpty())for(String part:s.split("\\n---\\n"))addMessage(part,false);if(messages.getChildCount()==0)addMessage("مرحباً! أنا TITAN AI المحلي. أضف عدة نماذج GGUF وبدّل بينها من إدارة النماذج.",false);}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    @Override protected void onDestroy(){aiExecutor.shutdownNow();unloadEngine();super.onDestroy();}
}
