package ru.rak.ha;
import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.*;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.os.*;
import android.provider.Telephony;
import android.security.keystore.*;
import android.telephony.SmsManager;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.security.KeyStore;
import java.text.SimpleDateFormat;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import android.util.Base64;

public class MainActivity extends Activity {
 static final HaVehicleRefresh.Foreground haRefreshForeground=new HaVehicleRefresh.Foreground();
 final SafeTouch.Guard touchGuard=new SafeTouch.Guard();
 @Override public boolean dispatchTouchEvent(MotionEvent e){return touchGuard.dispatch(e,super::dispatchTouchEvent);}
 static int BG=0xff101923,PANEL=0xff1d2b38,TEXT=0xffedf4f9,MUTED=0xffa8bac9,ACCENT=0xff67d9b6,BORDER=0xff304453,GOOD=0xff67d9b6,WARN=0xffffc477;
 static boolean LIGHT=false;
 static final int[] DARK_ACCENTS={0xff67d9b6,0xff609fff,0xffa4acb5,0xffff9e43,0xffee6666,0xff96c765,0xff37c3d7,0xffe6c45c};
 static final int[] LIGHT_ACCENTS={0xff08785f,0xff1859b4,0xff52616d,0xffa64d10,0xffb42626,0xff467317,0xff087987,0xff846600};
 static final String[] PALETTE_NAMES={"Мятный","Синий","Графит","Оранжевый","Красный","Оливковый","Бирюзовый","Золотой"};
 void applyPalette(){
  AppPalette colors=AppPalette.read(this);LIGHT=colors.light;setTheme(LIGHT?android.R.style.Theme_Material_Light_NoActionBar:android.R.style.Theme_Material_NoActionBar);
  BG=colors.bg;PANEL=colors.panel;TEXT=colors.text;MUTED=colors.muted;BORDER=colors.border;ACCENT=colors.accent;GOOD=ACCENT;WARN=colors.warn;
 }
 static int adjustAccent(int color,boolean light){return AppPalette.accessibleAccent(color,light,BG,PANEL);}
 static double luminance(int color){double sum=0;int[] v={android.graphics.Color.red(color),android.graphics.Color.green(color),android.graphics.Color.blue(color)};double[] weights={.2126,.7152,.0722};for(int i=0;i<3;i++){double x=v[i]/255.0;sum+=weights[i]*(x<=.04045?x/12.92:Math.pow((x+.055)/1.055,2.4));}return sum;}
 static double contrast(int a,int b){double x=luminance(a),y=luminance(b);return (Math.max(x,y)+.05)/(Math.min(x,y)+.05);}
 static int onAccent(int color){int dark=contrast(color,0xff101923)>=4.5?0xff101923:0xff000000;return contrast(color,dark)>contrast(color,0xffffffff)?dark:0xffffffff;}
 int ripple(){return (ACCENT&0x00ffffff)|0x33000000;}
 GradientDrawable panel(int color,int radius){GradientDrawable bg=new GradientDrawable();bg.setColor(color);bg.setCornerRadius(dp(radius));return bg;}
 void wrapCard(int from,String title,int icon){
  LinearLayout card=vertical();card.setPadding(dp(14),dp(14),dp(14),dp(14));GradientDrawable bg=panel(PANEL,DesignTokens.CARD);bg.setStroke(dp(1),BORDER);card.setBackground(bg);
  LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);ImageView im=new ImageView(this);im.setImageResource(icon);im.setColorFilter(ACCENT);header.addView(im,new LinearLayout.LayoutParams(dp(25),dp(25)));TextView label=text(title,17,TEXT);label.setTypeface(null,Typeface.BOLD);label.setPadding(dp(10),0,0,0);header.addView(label,new LinearLayout.LayoutParams(0,-2,1));card.addView(header,new LinearLayout.LayoutParams(-1,-2));
  View previous=null;while(root.getChildCount()>from){View v=root.getChildAt(from);root.removeViewAt(from);LinearLayout.LayoutParams item=new LinearLayout.LayoutParams(-1,-2);item.topMargin=dp(previous==null?12:(v instanceof EditText||v instanceof SecretField)&&previous instanceof TextView&&!(previous instanceof Button)?4:8);if(v instanceof TextView&&!(v instanceof Button)&&!(v instanceof EditText)&&!(v instanceof Switch))v.setPadding(v.getPaddingLeft(),0,v.getPaddingRight(),0);card.addView(v,item);previous=v;}
  LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(6),0,dp(6));root.addView(card,lp);
 }
 // System Back is consistent whether or not a connection exists.
 void settingsBack(Runnable action){}
 void styleField(EditText e){e.setTextColor(TEXT);e.setHintTextColor(MUTED);e.setTextSize(16);AppPalette.tintInput(e,ACCENT);e.setBackground(DesignTokens.fieldSurface(this,BG,BORDER,ACCENT));e.setPadding(dp(12),dp(10),dp(12),dp(10));e.setMinHeight(dp(DesignTokens.FIELD));}
 Button destructive(String label){Button b=button(label,false);b.setTextColor(WARN);return b;}
 void reopenSettings(){VehicleWidgets.refresh(this);recreate();}
 @Override public Object onRetainNonConfigurationInstance(){return connectionForm.retainHaAddresses();}
 @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);connectionForm.save(out);out.putInt("pending_open_widget",pendingOpenWidget);out.putString("pending_open_target",pendingOpenTarget);out.putString("page",gate!=null&&gate.locked?restorePage:page);out.putString("last_main_page",lastMainPage);out.putStringArrayList("settings_trail",new ArrayList<>(settingsTrail));out.putString("settings_provider",settingsProvider);out.putString("edited_profile",editedProfile);out.putString("connection_profile",connectionProfile);out.putString("sms_settings_profile",smsSettingsProfile);if(cloud!=null)out.putBoolean("hero_page",cloud.metricsPage);out.putBoolean("sms_contact_pick",smsContactPicking);out.putString("sms_pick_profile",smsPickProfile);out.putString("sms_pick_epoch",smsPickEpoch);out.putString("sms_pick_error",smsPickError);if(!pickedSmsNumber.isEmpty()){out.putString("sms_contact_result_number",pickedSmsNumber);out.putString("sms_contact_result_name",pickedSmsName);}else if("sms_settings".equals(page)&&smsDraftFromPick&&smsPhoneField!=null&&SmsSenderName.same(smsPhoneField.getText().toString(),smsDraftNumber)){out.putString("sms_contact_result_number",smsDraftNumber);out.putString("sms_contact_result_name",smsDraftName);}}
 void appearance(){
  int from=root.getChildCount();String[] modes={"system","light","dark","amoled"},labels={"Системная","Светлая","Тёмная","AMOLED"};
  LinearLayout row=new LinearLayout(this);root.addView(row);String mode=prefs.getString("theme_mode","system");
  for(int i=0;i<modes.length;i++){if(i==2){row=new LinearLayout(this);root.addView(row);}final String chosen=modes[i];Button b=button(labels[i],mode.equals(chosen));b.setTextSize(12);LinearLayout.LayoutParams choice=new LinearLayout.LayoutParams(0,-2,1);choice.leftMargin=i%2==0?0:dp(DesignTokens.GAP);row.addView(b,choice);b.setPadding(dp(4),dp(8),dp(4),dp(8));b.setOnClickListener(v->{prefs.edit().putString("theme_mode",chosen).apply();reopenSettings();});}
  root.addView(text("Акцентный цвет",14,MUTED));int sel=prefs.getInt("accent_index",0);boolean custom=prefs.getBoolean("custom_accent",false);LinearLayout colors=null;
  for(int i=0;i<PALETTE_NAMES.length;i++){if(i%4==0){colors=new LinearLayout(this);root.addView(colors);}final int k=i;Button b=new Button(this);int swatch=(LIGHT?LIGHT_ACCENTS:DARK_ACCENTS)[i];b.setText(!custom&&sel==i?"✓":"");b.setTextColor(onAccent(swatch));b.setContentDescription(PALETTE_NAMES[i]);b.setBackground(panel(swatch,24));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(DesignTokens.TOUCH),1);lp.setMargins(i%4==0?0:dp(6),0,0,0);colors.addView(b,lp);b.setOnClickListener(v->{prefs.edit().putInt("accent_index",k).putBoolean("custom_accent",false).apply();reopenSettings();});}
  Button rainbow=button(custom?"✓  Свой цвет · изменить":"Свой цвет",false);GradientDrawable spectrum=new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{0xffa62c2c,0xffa45d20,0xff77791c,0xff167949,0xff167889,0xff3559a0,0xff803f96});spectrum.setCornerRadius(dp(14));rainbow.setBackground(spectrum);rainbow.setTextColor(0xffffffff);root.addView(rainbow);rainbow.setOnClickListener(v->chooseCustomColor());
  root.addView(text(custom?"Свой цвет · "+String.format(Locale.ROOT,"#%06X",ACCENT&0xffffff):PALETTE_NAMES[Math.max(0,Math.min(PALETTE_NAMES.length-1,sel))],12,MUTED));wrapCard(from,"Оформление",R.drawable.ic_nav_settings);
 }

 void chooseCustomColor(){
  LinearLayout layout=vertical();layout.setPadding(0,0,0,0);float[] hsv=new float[3];android.graphics.Color.colorToHSV(prefs.getInt("custom_color",ACCENT),hsv);
  TextView preview=text("",18,TEXT);preview.setGravity(Gravity.CENTER);layout.addView(preview,new LinearLayout.LayoutParams(-1,dp(54)));
  SeekBar hue=new StyledSlider(this),sat=new StyledSlider(this),value=new StyledSlider(this);hue.setMax(359);sat.setMax(100);value.setMax(100);hue.setProgress((int)hsv[0]);sat.setProgress((int)(hsv[1]*100));value.setProgress((int)(hsv[2]*100));
  View rainbow=new View(this);rainbow.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{0xffff0000,0xffffff00,0xff00ff00,0xff00ffff,0xff0000ff,0xffff00ff,0xffff0000}));layout.addView(rainbow,new LinearLayout.LayoutParams(-1,dp(12)));
  layout.addView(text("Оттенок",14,MUTED));layout.addView(hue);layout.addView(text("Насыщенность",14,MUTED));layout.addView(sat);layout.addView(text("Яркость",14,MUTED));layout.addView(value);
  Runnable update=()->{int raw=android.graphics.Color.HSVToColor(new float[]{hue.getProgress(),sat.getProgress()/100f,value.getProgress()/100f});int col=adjustAccent(raw,LIGHT);preview.setBackground(panel(col,12));preview.setTextColor(onAccent(col));preview.setText(String.format(Locale.ROOT,"#%06X",col&0xffffff));};
  SeekBar.OnSeekBarChangeListener listener=new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar b,int n,boolean user){update.run();}public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}};
  hue.setOnSeekBarChangeListener(listener);sat.setOnSeekBarChangeListener(listener);value.setOnSeekBarChangeListener(listener);update.run();
  Button random=button("Случайный цвет",false);layout.addView(random);random.setOnClickListener(v->{hue.setProgress(new Random().nextInt(360));sat.setProgress(65);value.setProgress(90);});
  new UiDialog(this).setTitle("Выбор цвета").setView(layout).setNegativeButton("Отмена",null).setPositiveButton("Применить",(dialog,k)->{int col=android.graphics.Color.HSVToColor(new float[]{hue.getProgress(),sat.getProgress()/100f,value.getProgress()/100f});prefs.edit().putInt("custom_color",col).putBoolean("custom_accent",true).apply();reopenSettings();}).show();
 }
 static final String SENT="ru.rak.ha.SENT";
 SharedPreferences prefs; LinearLayout root,inbox; Button inboxReadAction,inboxPermissionSettings; TextView status; String page="",lastMainPage="",pendingCode,pendingLabel; NavIsland navigation; boolean observing;final SmsArrival smsArrival=new SmsArrival(this);final ArrayDeque<String> smsNotices=new ArrayDeque<>();
 BroadcastReceiver receiver;
 CloudScreen cloud; AppGate gate;String restorePage="cloud",widgetAction="",widgetDevice="";boolean resumed=false;Dialog vehicleMapDialog;final Set<Dialog> dialogs=new HashSet<>();final Handler widgetTimer=new Handler(Looper.getMainLooper());final Runnable widgetTimeout=()->{if(!widgetAction.isEmpty()){widgetAction="";notice("Нет свежего состояния автомобиля. Повторите вручную.");}};
 final ContentObserver observer=VariantFeatures.SMS?new ContentObserver(new Handler(Looper.getMainLooper())) {
  @Override public void onChange(boolean self){if(VariantFeatures.SMS&&"inbox".equals(page))loadInbox();smsArrival.scan(false);}
 }:null;
 static final String[][] COMMANDS=VariantFeatures.SMS?new String[][]{
 {"Поставить на охрану","822#","0"},{"Снять с охраны","823#","1"},{"Запустить или продлить работу двигателя","835#","1"},{"Остановить автозапуск","836#","0"},{"Запуск с прогревом","834#","1"},{"Включить или продлить работу отопителя","832#","1"},{"Выключить отопитель","833#","0"},{"Открыть багажник","828#On","1"},{"Поиск автомобиля","827#On","0"},{"Остановить поиск","827#Off","0"},{"Включить тревогу","824#On","1"},{"Выключить тревогу","824#Off","0"},{"Включить блокировку","825#On","1"},{"Выключить блокировку","825#Off","1"},{"Включить сервисный режим","829#On","1"},{"Выключить сервисный режим","829#Off","1"},{"Баланс SIM-карты","842#","0"}}:new String[][]{{"Поставить на охрану"},{"Снять с охраны"},{"Запустить или продлить работу двигателя"},{"Остановить автозапуск"},{"Запуск с прогревом"},{"Включить или продлить работу отопителя"},{"Выключить отопитель"},{"Открыть багажник"},{"Поиск автомобиля"},{"Остановить поиск"},{"Включить тревогу"},{"Выключить тревогу"},{"Включить блокировку"},{"Выключить блокировку"},{"Включить сервисный режим"},{"Выключить сервисный режим"},{"Баланс SIM-карты"}};
 @Override public void onCreate(Bundle b){
  prefs=getSharedPreferences("settings",MODE_PRIVATE);getSharedPreferences("command_feedback",MODE_PRIVATE).edit().clear().apply();applyPalette();super.onCreate(b);SafeTouch.protect(getWindow());connectionForm.restore(b);connectionForm.restoreHaAddresses(getLastNonConfigurationInstance());if(b!=null){pendingOpenWidget=b.getInt("pending_open_widget",0);pendingOpenTarget=b.getString("pending_open_target","");smsContactPicking=b.getBoolean("sms_contact_pick",false);smsPickProfile=b.getString("sms_pick_profile","");smsPickEpoch=b.getString("sms_pick_epoch","");smsPickError=b.getString("sms_pick_error","");pickedSmsNumber=SmsSenderName.phone(b.getString("sms_contact_result_number",""));pickedSmsName=SmsSenderName.clean(b.getString("sms_contact_result_name",""));}
  // Remove only the obsolete private copy, never the original image in the gallery.
  deleteFile("car_photo.jpg");
  getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);UiInsets.barAppearance(getWindow(),LIGHT);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
  if(VariantFeatures.SMS){receiver=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){if(!VehicleProfiles.current(prefs,i.getStringExtra("vehicle_profile")))return;boolean ok=getResultCode()==RESULT_OK;if(ok){if(demo())return;if("controls".equals(page)&&status!=null)status.setText("SMS отправлена · ответ во входящих");if(cloud!=null)cloud.startBurst();}else banner("SMS не отправлена","Проверьте мобильную связь и SIM-карту.",false);}};
  androidx.core.content.ContextCompat.registerReceiver(this,receiver,new IntentFilter(SENT),androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);}
  cloud=new CloudScreen(this);gate=new AppGate(this);if(!gate.enabled()){try{SecureStorage.prepare(this);}catch(Exception ignored){}}if(b!=null){cloud.metricsPage=b.getBoolean("hero_page",false);lastMainPage=b.getString("last_main_page","");ArrayList<String> trail=b.getStringArrayList("settings_trail");if(trail!=null)settingsTrail.addAll(trail);settingsProvider=b.getString("settings_provider","");editedProfile=b.getString("edited_profile","");connectionProfile=b.getString("connection_profile","");smsSettingsProfile=b.getString("sms_settings_profile","");}restorePage=b==null?defaultPage():b.getString("page",defaultPage());if(VariantFeatures.SELF_UPDATE&&"ru.rak.ha.OPEN_UPDATES".equals(getIntent().getAction()))restorePage="updates";if(VariantFeatures.OPEN_VEHICLE.equals(getIntent().getAction())){rememberWidgetOpen(getIntent());restorePage=defaultPage();}if(gate.locked)gate.show();else restoreScreen();
 }
 boolean demo(){return DemoSession.enabled(this);}
 boolean autoDemoFirstLaunch(){
  if(prefs.contains("legal_revision")||prefs.contains("legal_accepted_at")||prefs.getBoolean("onboarding_seen",false)||prefs.contains(VehicleProfiles.IDS)||haConfigured()||smsConfigured())return false;
  try{android.content.pm.PackageInfo info=getPackageManager().getPackageInfo(getPackageName(),0);return info.firstInstallTime==info.lastUpdateTime;}catch(Exception ignored){return false;}
 }
 boolean demoSetupPending(){return prefs.getBoolean("demo_setup_pending",false)&&!demo()&&!haConfigured()&&!smsConfigured();}
 void openDemoSetup(){
  if(!demo()||gate.locked)return;
  if(!prefs.edit().putBoolean("demo_setup_pending",true).commit()){notice("Не удалось начать подключение");return;}
  switchDemo(false);if(!demo()&&!haConfigured()&&!smsConfigured())onboarding();
 }
 void cancelDemoSetup(){if(demoSetupPending()){if(!OnlineSettings.canSwitch(this)||cloud.pairing.permissionInFlight){notice("Дождитесь завершения операции");return;}try{if(RakApiProfiles.awaitingApproval(prefs))RakApiProfiles.cancelPending(this);}catch(Exception e){notice("Не удалось отменить незавершённое сопряжение");return;}prefs.edit().remove("demo_setup_pending").apply();switchDemo(true);}}
 void demoCard(LinearLayout host){
  LinearLayout card=vertical();card.setPadding(dp(12),dp(10),dp(12),dp(10));card.setBackground(panel(PANEL,DesignTokens.CARD));
  TextView info=text("Демонстрационный режим",16,ACCENT);info.setTypeface(null,Typeface.BOLD);card.addView(info);
  TextView detail=text("Данные виртуальные. Команды автомобилю не отправляются.",13,MUTED);card.addView(detail);detail.setVisibility(prefs.getBoolean("demo_intro_collapsed",false)?View.GONE:View.VISIBLE);info.setMinHeight(dp(DesignTokens.TOUCH));info.setGravity(Gravity.CENTER_VERTICAL);info.setText("Демонстрационный режим "+(detail.getVisibility()==View.VISIBLE?"⌃":"⌄"));info.setContentDescription("Пояснение деморежима");info.setFocusable(true);info.setOnClickListener(v->{boolean collapsed=detail.getVisibility()==View.VISIBLE;detail.setVisibility(collapsed?View.GONE:View.VISIBLE);info.setText("Демонстрационный режим "+(collapsed?"⌄":"⌃"));prefs.edit().putBoolean("demo_intro_collapsed",collapsed).apply();});
  Button connect=button("Подключить мой автомобиль",true);card.addView(connect);connect.setOnClickListener(v->openDemoSetup());
  host.addView(card,new LinearLayout.LayoutParams(-1,-2));
 }
 void switchDemo(boolean enable){if(VehicleProfiles.drafting(prefs)||gate.locked||!LegalScreen.accepted(prefs)||demo()==enable||enable&&(haConfigured()||smsConfigured()))return;pendingCode=null;pendingLabel=null;widgetAction="";if(observing){getContentResolver().unregisterContentObserver(observer);observing=false;}clearSmsNotices();cloud.detach();cloud.close();if(!prefs.edit().putBoolean(DemoSession.FLAG,enable).commit()){cloud=new CloudScreen(this);restoreScreen();startUnlocked();return;}DemoSession.reset();cloud=new CloudScreen(this);VehicleWidgets.refresh(this);restorePage=enable?"cloud":defaultPage();restoreScreen();startUnlocked();}
 boolean haConfigured(){return demo()||!"none".equals(OnlineSettings.source(prefs))&&(OnlineSettings.direct(prefs)?OnlineSettings.saved(prefs):OnlineSettings.haSaved(prefs));}
 boolean smsConfigured(){return (VariantFeatures.SMS||VariantFeatures.COMPOSER)&&(demo()||SmsProfile.configured(prefs));}
 String defaultPage(){if(VehicleProfiles.drafting(prefs)){String source=prefs.getString("vehicle_setup_source","ha");if((VariantFeatures.SMS||VariantFeatures.COMPOSER)&&"sms".equals(source))return "sms_settings";if("tecel".equals(source))return VehicleProfiles.legacyDraft(prefs)&&haConfigured()?"cloud":"tecel_settings";return OnlineSettings.external(source)?"external_settings":"cloud_settings";}return haConfigured()?"cloud":smsConfigured()?"controls":demoSetupPending()?"onboarding":prefs.getBoolean("onboarding_seen",false)?(VehicleProfiles.ids(prefs).isEmpty()?"no_vehicles":"settings"):"onboarding";}
 boolean firstSetup(){return !prefs.getBoolean("onboarding_seen",false)&&!haConfigured()&&!smsConfigured();}
 void onboarding(){
  base("onboarding","Добро пожаловать","Выберите способ подключения");
  ImageView logo=new ImageView(this);logo.setImageDrawable(StartupCover.brandDrawable(this));logo.setScaleType(ImageView.ScaleType.FIT_CENTER);root.addView(logo,new LinearLayout.LayoutParams(-1,dp(88)));
  TextView brandName=text(getString(R.string.app_name),28,TEXT);brandName.setGravity(Gravity.CENTER);brandName.setTypeface(null,Typeface.BOLD);root.addView(brandName);
  TextView brandLong=text(getString(R.string.brand_expansion),17,ACCENT);brandLong.setGravity(Gravity.CENTER);root.addView(brandLong);
  TextView brandHa=text(getString(R.string.brand_ha),13,MUTED);brandHa.setGravity(Gravity.CENTER);root.addView(brandHa);
  root.addView(text("Управляйте автомобилем удобным способом",23,TEXT));
  root.addView(text(VariantFeatures.SMS?"Для начала выберите один из вариантов. Способ подключения можно изменить в настройках. SMS доступны независимо от онлайн-режима.":"Для начала выберите один из вариантов. Способ подключения можно изменить в настройках.",14,MUTED));
  for(int i=0;i<VehicleProfiles.SETUP_SOURCES.length;i++){final String source=VehicleProfiles.SETUP_SOURCES[i];if(!(VariantFeatures.SMS||VariantFeatures.COMPOSER)&&"sms".equals(source))continue;String label=VehicleProfiles.SETUP_LABELS[i];int icon=(VariantFeatures.SMS||VariantFeatures.COMPOSER)&&"sms".equals(source)?R.drawable.ic_nav_sms:"ha".equals(source)?R.drawable.ic_signal:R.drawable.ic_nav_car;
   String detail="ha".equals(source)?"QR-код RAK HA Integration":(VariantFeatures.SMS||VariantFeatures.COMPOSER)&&"sms".equals(source)?(VariantFeatures.COMPOSER?"Ручная отправка в штатном приложении сообщений":"Без онлайн-подключения · номер SIM и GSM-код"):"Вход в учётную запись производителя";
   settingsEntry(label,detail,icon,()->VehicleProfiles.beginSetup(this,source));
  }
  if(!haConfigured()&&!smsConfigured())settingsEntry("Демонстрационный режим","Попробовать без подключения к автомобилю",R.drawable.ic_nav_car,()->switchDemo(true));
  Button skip=button(demoSetupPending()?"Вернуться в деморежим":"Настроить позже",false);root.addView(skip);skip.setOnClickListener(v->{if(demoSetupPending())cancelDemoSetup();else settings();});
 }
 void readWidgetIntent(Intent intent){if(VehicleProfiles.drafting(prefs)||intent==null||!VehicleProfiles.current(prefs,intent.getStringExtra("vehicle_profile")))return;String action=intent.getStringExtra("widget_action");if(!"open".equals(action)&&!"close".equals(action)&&!"start".equals(action)&&!"stop".equals(action))return;restorePage="cloud";widgetAction=action;widgetDevice=intent.getStringExtra("widget_device");setIntent(new Intent(this,MainActivity.class));if(gate.enabled()){gate.cancelBiometric();gate.locked=true;gate.lockView=null;}}
 void restoreScreen(){if(!LegalScreen.accepted(prefs)){widgetAction="";LegalScreen.show(this,true);return;}if("legal_accept".equals(restorePage))restorePage=defaultPage();if(VehicleProfiles.drafting(prefs)){widgetAction="";restorePage=defaultPage();settingsProvider=prefs.getString("vehicle_setup_source","");}if(demo()&&!Arrays.asList("cloud","controls","inbox","settings","appearance","support","about","legal","widgets_help").contains(restorePage))restorePage="cloud";if(!widgetAction.isEmpty())restorePage="cloud";if(("cloud".equals(restorePage)&&!haConfigured())||(("controls".equals(restorePage)&&!smsConfigured())||"inbox".equals(restorePage)&&(!VariantFeatures.SMS||!smsConfigured()))){widgetAction="";restorePage=defaultPage();}switch(restorePage){case "no_vehicles":noVehicles();break;case "onboarding":onboarding();break;case "settings":settings();break;case "appearance":appearancePage();break;case "command_settings":commandSettings();break;case "about":aboutPage();break;case "vehicle_settings":vehicleSettings();break;case "archived_vehicle_settings":ArchivedVehicleSettings.show(this,editedProfile);break;case "archived_online_settings":ProfileConnectionEdit.show(this,editedProfile);break;case "archived_command_settings":ArchivedVehicleSettings.commands(this,editedProfile);break;case "archived_sensor_settings":ArchivedSensorSettings.show(this,editedProfile);break;case "support":supportPage();break;case "widgets_help":widgetsHelp();break;case "sensor_settings":cloud.sensorSettings();break;case "security":gate.settings();break;case "legal":LegalScreen.show(this,false);break;case "updates":if(VariantFeatures.SELF_UPDATE)AppUpdates.show(this);else settings();break;case "cloud_settings":cloud.pairing.showFor(VehicleProfiles.drafting(prefs)?VehicleProfiles.draftId(prefs):connectionProfile.isEmpty()?VehicleProfiles.active(prefs):connectionProfile);break;case "online_settings":OnlineSettings.show(this);break;case "external_settings":if(OnlineSettings.external(settingsProvider)){if(resumed)ExternalSettings.show(this,settingsProvider,VehicleProfiles.drafting(prefs)?VehicleProfiles.draftId(prefs):connectionProfile.isEmpty()?VehicleProfiles.active(prefs):connectionProfile);else{base("external_settings",OnlineSettings.label(settingsProvider),"Открываем подключение…");restoreExternalOnResume=true;}}else OnlineSettings.show(this);break;case "vehicle_profiles":VehicleProfiles.manage(this);break;case "tecel_settings":OnlineSettings.tecel(this,VehicleProfiles.drafting(prefs)?VehicleProfiles.draftId(prefs):connectionProfile.isEmpty()?VehicleProfiles.active(prefs):connectionProfile);break;case "sms_settings":if(VariantFeatures.SMS||VariantFeatures.COMPOSER)smsSettingsFor(VehicleProfiles.drafting(prefs)?VehicleProfiles.draftId(prefs):smsSettingsProfile.isEmpty()?VehicleProfiles.active(prefs):smsSettingsProfile);else settings();break;case "controls":controls();break;case "inbox":showInbox();break;default:cloud.show();}}
 void startUnlocked(){if(!resumed||gate.locked||!LegalScreen.accepted(prefs))return;if(VehicleProfiles.drafting(prefs)){if(VehicleProfiles.legacyDraft(prefs)&&"tecel".equals(prefs.getString("vehicle_setup_source",""))&&haConfigured())cloud.resume();return;}if(demo()){cloud.resume();if(VariantFeatures.SMS&&"inbox".equals(page))loadInbox();return;}if(VariantFeatures.SELF_UPDATE)AppUpdates.schedule(this);if(haConfigured())cloud.resume();if(VariantFeatures.SMS&&smsConfigured())observe();if(VariantFeatures.SMS&&"inbox".equals(page))loadInbox();if(!widgetAction.isEmpty()){widgetTimer.removeCallbacks(widgetTimeout);widgetTimer.postDelayed(widgetTimeout,15000);cloud.queue();}}
 void afterUnlock(){restoreScreen();if(VehicleProfiles.drafting(prefs)&&VehicleProfiles.draftVerified(this))VehicleProfiles.finishDraft(this);processWidgetOpen();startUnlocked();}
 void consumeWidgetAction(){if(demo()){widgetAction="";return;}if(gate==null||gate.locked||!resumed||widgetAction.isEmpty()||!cloud.ready||!"cloud".equals(page))return;String action=widgetAction,device=widgetDevice;widgetAction="";widgetTimer.removeCallbacks(widgetTimeout);if(device==null||device.isEmpty()||!device.equals(cloud.selected)){notice("Сначала выберите автомобиль в приложении.");return;}cloud.widgetCommand(action);}
 @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);if(demo()){widgetAction="";return;}if(!LegalScreen.accepted(prefs)){widgetAction="";if(gate!=null&&!gate.locked)restoreScreen();return;}if(intent!=null&&VariantFeatures.OPEN_VEHICLE.equals(intent.getAction())){rememberWidgetOpen(intent);if(gate!=null&&!gate.locked)processWidgetOpen();return;}if(VariantFeatures.SELF_UPDATE&&intent!=null&&"ru.rak.ha.OPEN_UPDATES".equals(intent.getAction())){restorePage="updates";if(gate!=null&&!gate.locked)AppUpdates.show(this);return;}if(intent==null||intent.getStringExtra("widget_action")==null)return;setIntent(new Intent(this,MainActivity.class));if(gate.enabled()){gate.locked=true;clearSystemBack();gate.show();if(resumed)gate.offerBiometric();}return;}

 // Android 13+ routes both edge gestures and system back buttons through this callback.
 Object systemBackCallback;
 TecelSetup tecelSetup;Dialog draftFinishDialog;
 final ConnectionFormState connectionForm=new ConnectionFormState();boolean discardingForm;
 void leaveConnectionForm(Runnable next){if(!discardingForm&&!VehicleProfiles.drafting(prefs)&&("sms_settings".equals(page)||"external_settings".equals(page)||"tecel_settings".equals(page)||"cloud_settings".equals(page))&&connectionForm.dirty()){new UiDialog(this).setTitle("Не сохранять изменения?").setMessage("Введённые данные формы будут сброшены.").setNegativeButton("Продолжить настройку",null).setPositiveButton("Выйти",(d,k)->{connectionForm.clear();next.run();}).show();}else next.run();}
 int pendingOpenWidget;String pendingOpenTarget="";
 void beginConnectionForm(String screen,String id,String source){connectionForm.begin(screen+":"+id+":"+source+":"+VehicleProfiles.token(prefs));}
 void rememberWidgetOpen(Intent i){pendingOpenWidget=i.getIntExtra("open_widget_id",0);pendingOpenTarget=i.getStringExtra("open_widget_target");if(pendingOpenTarget==null)pendingOpenTarget="";}
 void processWidgetOpen(){if(pendingOpenWidget==0||!resumed||gate.locked||!LegalScreen.accepted(prefs)||demo())return;int id=pendingOpenWidget;String binding=pendingOpenTarget;pendingOpenWidget=0;pendingOpenTarget="";if(!WidgetBinding.owns(this,id)||!binding.equals(WidgetBinding.target(prefs,id)))return;if(VehicleProfiles.drafting(prefs)){notice("Сначала завершите настройку автомобиля");return;}String target=binding.isEmpty()?VehicleProfiles.active(prefs):binding;if(!VehicleProfiles.ids(prefs).contains(target)){widgetsHelp();return;}if(!target.equals(VehicleProfiles.active(prefs)))VehicleProfiles.switchTo(this,target,null,null);if(target.equals(VehicleProfiles.active(prefs))){if(VariantFeatures.SMS&&SmsWidget.owns(this,id)&&smsConfigured())controls();else if(haConfigured())cloud.show();else if(smsConfigured())controls();else vehicleSettings();}}
 final ArrayDeque<String> settingsTrail=new ArrayDeque<>();boolean returningSettings,restoreExternalOnResume;String settingsProvider="",editedProfile="",smsSettingsProfile="",connectionProfile="";
 // Completing an edit must unwind, not append a second copy of its parent.
 void returnToSettings(String target){
  while(!settingsTrail.isEmpty()&&!target.equals(settingsTrail.peekLast()))settingsTrail.removeLast();
  if(!settingsTrail.isEmpty())settingsTrail.removeLast();
  returningSettings=true;try{restorePage=target;restoreScreen();}finally{returningSettings=false;}
 }
 boolean isSettingsChild(String id){return "archived_sensor_settings".equals(id)||"archived_online_settings".equals(id)||"archived_vehicle_settings".equals(id)||"archived_command_settings".equals(id)||"external_settings".equals(id)||"vehicle_profiles".equals(id)||"cloud_settings".equals(id)||"sms_settings".equals(id)||"security".equals(id)||"updates".equals(id)||"online_settings".equals(id)||"tecel_settings".equals(id)||"legal".equals(id)||"appearance".equals(id)||"command_settings".equals(id)||"about".equals(id)||"vehicle_settings".equals(id)||"support".equals(id)||"widgets_help".equals(id)||"sensor_settings".equals(id);}
 boolean mainTabAvailable(String id){return "cloud".equals(id)?haConfigured():("controls".equals(id)||VariantFeatures.SMS&&"inbox".equals(id))&&smsConfigured();}
 String settingsReturnPage(){if(mainTabAvailable(lastMainPage))return lastMainPage;return haConfigured()?"cloud":smsConfigured()?"controls":"";}
 boolean hasInternalBack(){return gate!=null&&!gate.locked&&(tecelSetup!=null||VehicleProfiles.drafting(prefs)||isSettingsChild(page)||demoSetupPending()&&("onboarding".equals(page)||"settings".equals(page))||("settings".equals(page)&&!settingsReturnPage().isEmpty()));}
 boolean handleInternalBack(){
  if(!hasInternalBack())return false;
  if(tecelSetup!=null){tecelSetup.cancel(true);return true;}
  if(!discardingForm&&!VehicleProfiles.drafting(prefs)&&("sms_settings".equals(page)||"external_settings".equals(page)||"tecel_settings".equals(page)||"cloud_settings".equals(page))&&connectionForm.dirty()){new UiDialog(this).setTitle("Не сохранять изменения?").setMessage("Введённые данные формы будут сброшены.").setNegativeButton("Продолжить настройку",null).setPositiveButton("Выйти",(d,k)->{connectionForm.clear();discardingForm=true;try{handleInternalBack();}finally{discardingForm=false;}}).show();return true;}
  cancelHolds(getWindow().getDecorView());View focus=getCurrentFocus();if(focus!=null){android.view.inputmethod.InputMethodManager keyboard=(android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);if(keyboard!=null)keyboard.hideSoftInputFromWindow(focus.getWindowToken(),0);focus.clearFocus();}
  if(VehicleProfiles.drafting(prefs)){new UiDialog(this).setTitle("Отменить добавление автомобиля?").setMessage("Незавершённый профиль будет удалён, прежний автомобиль восстановлен.").setNegativeButton("Продолжить настройку",null).setPositiveButton("Отменить добавление",(d,k)->VehicleProfiles.cancelDraft(this)).show();return true;}if(demoSetupPending()){if("onboarding".equals(page)){cancelDemoSetup();return true;}if(!OnlineSettings.canSwitch(this)||cloud.pairing.permissionInFlight){notice("Дождитесь завершения операции");return true;}onboarding();return true;}if(isSettingsChild(page)&&!settingsTrail.isEmpty()){String target=settingsTrail.removeLast();returningSettings=true;try{restorePage=target;restoreScreen();}finally{returningSettings=false;}return true;}if(firstSetup()&&isSettingsChild(page)){onboarding();return true;}if("external_settings".equals(page)||"cloud_settings".equals(page)||"tecel_settings".equals(page)){OnlineSettings.show(this);return true;}if("legal".equals(page)){aboutPage();return true;}if(isSettingsChild(page)){settings();return true;}
  String target=settingsReturnPage();if("cloud".equals(target))cloud.show();else if("inbox".equals(target))showInbox();else if("controls".equals(target))controls();else return false;return true;
 }
 void syncSystemBack(){if(Build.VERSION.SDK_INT>=33){boolean needed=resumed&&(hasInternalBack()||gate!=null&&gate.locked);if(needed&&systemBackCallback==null){android.window.OnBackInvokedCallback callback=this::handleBackAction;getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,callback);systemBackCallback=callback;}else if(!needed)clearSystemBack();}}
 void clearSystemBack(){if(Build.VERSION.SDK_INT>=33&&systemBackCallback!=null){getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((android.window.OnBackInvokedCallback)systemBackCallback);systemBackCallback=null;}}
 boolean handleBackAction(){if(gate!=null&&gate.locked){widgetAction="";gate.cancelBiometric();finish();return true;}return handleInternalBack();}
 @Override public boolean onKeyUp(int keyCode,KeyEvent event){
  if(Build.VERSION.SDK_INT<33&&keyCode==KeyEvent.KEYCODE_BACK&&event.isTracking()&&!event.isCanceled()&&handleBackAction())return true;
  return super.onKeyUp(keyCode,event);
 }
 @Override protected void onResume(){super.onResume();resumed=true;syncSystemBack();if(gate!=null&&gate.locked){gate.show();if(gate.resumeSystemAuth())return;gate.offerBiometric();return;}if(restoreExternalOnResume){restoreExternalOnResume=false;restorePage="external_settings";restoreScreen();}if(VehicleProfiles.drafting(prefs)&&VehicleProfiles.draftVerified(this))VehicleProfiles.finishDraft(this);processWidgetOpen();startUnlocked();if(VariantFeatures.SMS)updateSmsPermissionStatus();if(cloud!=null)cloud.pairing.onResume();}
 @Override protected void onPause(){resumed=false;if(tecelSetup!=null)tecelSetup.cancel(false);clearSmsNotices();if(vehicleMapDialog!=null)vehicleMapDialog.dismiss();clearSystemBack();if(navigation!=null)navigation.settle();MotionUi.reset(contentHost);widgetTimer.removeCallbacks(widgetTimeout);dismissBanner();cancelHolds(getWindow().getDecorView());super.onPause();if(cloud!=null)cloud.pause();if(observing){getContentResolver().unregisterContentObserver(observer);observing=false;}}
 @Override protected void onDestroy(){clearSmsNotices();clearSystemBack();if(gate!=null)gate.cancelBiometric();widgetTimer.removeCallbacks(widgetTimeout);super.onDestroy();if(cloud!=null)cloud.close();if(receiver!=null)unregisterReceiver(receiver);}
 void cancelHolds(View v){if(v instanceof HoldButton)((HoldButton)v).cancelHold();if(v instanceof android.view.ViewGroup){android.view.ViewGroup group=(android.view.ViewGroup)v;for(int i=0;i<group.getChildCount();i++)cancelHolds(group.getChildAt(i));}}
 void observe(){if(VariantFeatures.SMS){if(!demo()&&!observing&&granted(Manifest.permission.READ_SMS))try{getContentResolver().registerContentObserver(Telephony.Sms.CONTENT_URI,true,observer);observing=true;smsArrival.scan(true);}catch(SecurityException ignored){}}}
 boolean granted(String p){return checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED;}
 int dp(float x){return (int)(getResources().getDisplayMetrics().density*x+.5f);}
 LinearLayout vertical(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
 TextView text(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setPadding(0,dp(5),0,dp(5));return t;}
 Button button(String s,boolean a){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setTextSize(14);b.setTextColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},new int[]{MUTED,a?onAccent(ACCENT):TEXT}));b.setStateListAnimator(null);b.setPadding(dp(12),dp(8),dp(12),dp(8));b.setMinimumHeight(dp(DesignTokens.TOUCH));b.setMinHeight(dp(DesignTokens.TOUCH));GradientDrawable bg=panel(a?ACCENT:PANEL,DesignTokens.BUTTON);if(!a)bg.setStroke(dp(1),BORDER);GradientDrawable disabled=panel(DesignTokens.tint(PANEL,BG,35),DesignTokens.BUTTON);disabled.setStroke(dp(1),BORDER);android.graphics.drawable.StateListDrawable surfaces=new android.graphics.drawable.StateListDrawable();surfaces.addState(new int[]{-android.R.attr.state_enabled},disabled);surfaces.addState(new int[]{},bg);b.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple()),surfaces,null));return b;}
 android.graphics.Rect hinge=null;boolean hingeHorizontal=false;FrameLayout contentHost;ScrollView contentScroll;FoldPanes dashboardPanes;
 androidx.window.java.layout.WindowInfoTrackerCallbackAdapter windowTracker;
 final androidx.core.util.Consumer<androidx.window.layout.WindowLayoutInfo> foldListener=info->{
  android.graphics.Rect next=null;boolean horizontal=false;
  for(androidx.window.layout.DisplayFeature feature:info.getDisplayFeatures())if(feature instanceof androidx.window.layout.FoldingFeature){androidx.window.layout.FoldingFeature fold=(androidx.window.layout.FoldingFeature)feature;if(fold.isSeparating()||fold.getOcclusionType().equals(androidx.window.layout.FoldingFeature.OcclusionType.FULL)){next=new android.graphics.Rect(fold.getBounds());horizontal=fold.getOrientation().equals(androidx.window.layout.FoldingFeature.Orientation.HORIZONTAL);break;}}
  if(!java.util.Objects.equals(hinge,next)||hingeHorizontal!=horizontal){hinge=next;hingeHorizontal=horizontal;cancelHolds(getWindow().getDecorView());if(dashboardPanes!=null)dashboardPanes.arrange();else safeContent();}
 };
 @Override protected void onStart(){super.onStart();haRefreshForeground.open();try{windowTracker=new androidx.window.java.layout.WindowInfoTrackerCallbackAdapter(androidx.window.layout.WindowInfoTracker.getOrCreate(this));windowTracker.addWindowLayoutInfoListener(this,command->runOnUiThread(command),foldListener);}catch(Exception ignored){windowTracker=null;}}
 @Override protected void onStop(){if(!isChangingConfigurations())haRefreshForeground.close();widgetAction="";pendingCode=null;pendingLabel=null;if(gate!=null&&gate.enabled()){if(!gate.locked){restorePage=page;if("sms_settings".equals(page)&&smsDraftFromPick&&pickedSmsNumber.isEmpty()&&smsPhoneField!=null&&SmsSenderName.same(smsPhoneField.getText().toString(),smsDraftNumber)){pickedSmsNumber=smsDraftNumber;pickedSmsName=smsDraftName;}gate.locked=true;}TecelClient.SHARED_AUTH.clear();gate.cancelBiometric();for(Dialog dialog:new ArrayList<>(dialogs))dialog.dismiss();dialogs.clear();gate.show();}if(windowTracker!=null){windowTracker.removeWindowLayoutInfoListener(foldListener);windowTracker=null;}super.onStop();}
 void safeContent(){if(contentHost==null||contentScroll==null||dashboardPanes!=null)return;contentHost.post(()->{if(contentHost==null||contentScroll==null||dashboardPanes!=null)return;int width=contentHost.getWidth(),height=contentHost.getHeight();if(width<=0||height<=0)return;FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,-1);if(hinge!=null){int[] origin=new int[2];contentHost.getLocationInWindow(origin);int start=hingeHorizontal?hinge.top-origin[1]:hinge.left-origin[0],end=hingeHorizontal?hinge.bottom-origin[1]:hinge.right-origin[0],total=hingeHorizontal?height:width;if(start>0&&end<total){boolean first=start>=total-end;int gap=dp(6);if(hingeHorizontal){lp.height=Math.max(1,(first?start:total-end)-gap);lp.topMargin=first?0:end+gap;}else{lp.width=Math.max(1,(first?start:total-end)-gap);lp.leftMargin=first?0:end+gap;}}}contentScroll.setLayoutParams(lp);});}
 FoldPanes createDashboardPanes(){contentHost.removeAllViews();dashboardPanes=new FoldPanes(this);contentHost.addView(dashboardPanes,new FrameLayout.LayoutParams(-1,-1));return dashboardPanes;}
 TextView screenTitle,screenSubtitle; ImageButton serviceButton,scenarioButton,extraActionsButton; boolean wide(){int width=UiInsets.availableWidth(this),height=UiInsets.availableHeight(this);return width>=dp(600)&&width>=height*1.12f;}
 static boolean privateScreen(String id){return "locked".equals(id)||"security".equals(id)||"cloud_settings".equals(id)||"tecel_settings".equals(id)||"external_settings".equals(id)||"sms_settings".equals(id);}
 void base(String id,String title,String sub){if(tecelSetup!=null)tecelSetup.cancel(true);
  // Protect credentials before rendering; clear only after the new public view is installed.
  boolean secure=privateScreen(id);if(secure)getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
  String previous=page;
   if(!previous.equals(id)&&!"locked".equals(id)&&!"locked".equals(previous)&&!previous.isEmpty())connectionForm.clear();else if("locked".equals(id))connectionForm.releaseViews();
   if(!returningSettings&&!previous.equals(id)){
    if("settings".equals(id)||"onboarding".equals(id)||mainTabAvailable(id))settingsTrail.clear();
    else if(isSettingsChild(id)&&("settings".equals(previous)||"onboarding".equals(previous)||isSettingsChild(previous)))settingsTrail.addLast(previous);
   }
   if(!"sms_settings".equals(id)&&!"locked".equals(id)&&("sms_settings".equals(previous)||"locked".equals(previous))){pickedSmsNumber="";pickedSmsName="";smsDraftFromPick=false;smsPhoneField=null;smsSenderPreview=null;}boolean transition=resumed&&!previous.isEmpty()&&!previous.equals(id)&&!"locked".equals(previous);NavIsland.Snapshot navSnapshot=transition&&navigation!=null?navigation.snapshot():null;if(contentHost!=null)MotionUi.reset(contentHost);dismissBanner();cancelHolds(getWindow().getDecorView());if(cloud!=null)cloud.detach();dashboardPanes=null;page=id;if(mainTabAvailable(id)){lastMainPage=id;if(!demo()&&(haConfigured()||smsConfigured()))prefs.edit().remove("demo_setup_pending").apply();}status=null;inbox=null;inboxReadAction=null;inboxPermissionSettings=null;LinearLayout shell=vertical();shell.setBackgroundColor(BG);shell.setPadding(dp(DesignTokens.SCREEN),dp(12),dp(DesignTokens.SCREEN),dp(DesignTokens.GAP));
  LinearLayout header=vertical();header.setPadding(0,0,0,dp("cloud".equals(id)?8:4));TextView brand=text(getString(R.string.app_name)+(demo()?" · ДЕМОРЕЖИМ":""),11,ACCENT);brand.setPadding(0,0,0,0);brand.setTypeface(null,Typeface.BOLD);header.addView(brand);screenTitle=text(title,26,TEXT);screenTitle.setPadding(0,dp(1),0,0);screenTitle.setTypeface(null,Typeface.BOLD);serviceButton=null;scenarioButton=null;extraActionsButton=null;if("cloud".equals(id)){LinearLayout titleActions=new LinearLayout(this);titleActions.setGravity(Gravity.CENTER_VERTICAL|Gravity.END);screenTitle.setMaxLines(2);screenTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);serviceButton=new ImageButton(this);serviceButton.setImageResource(R.drawable.ic_service);serviceButton.setColorFilter(ACCENT);serviceButton.setContentDescription("Обслуживание");serviceButton.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ripple()),null,new android.graphics.drawable.ColorDrawable(android.graphics.Color.WHITE)));serviceButton.setPadding(dp(12),dp(12),dp(12),dp(12));LinearLayout.LayoutParams serviceLp=new LinearLayout.LayoutParams(dp(DesignTokens.TOUCH),dp(DesignTokens.TOUCH));serviceLp.leftMargin=dp(8);scenarioButton=new ImageButton(this);scenarioButton.setImageResource(R.drawable.ic_automation);scenarioButton.setColorFilter(ACCENT);scenarioButton.setContentDescription("Автоматизации Home Assistant");scenarioButton.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ripple()),null,new android.graphics.drawable.ColorDrawable(android.graphics.Color.WHITE)));scenarioButton.setPadding(dp(12),dp(12),dp(12),dp(12));LinearLayout.LayoutParams scenarioLp=new LinearLayout.LayoutParams(dp(DesignTokens.TOUCH),dp(DesignTokens.TOUCH));scenarioLp.leftMargin=dp(DesignTokens.GAP);titleActions.addView(scenarioButton,scenarioLp);scenarioButton.setVisibility(View.GONE);scenarioButton.setOnClickListener(v->cloud.scenarios.open());titleActions.addView(serviceButton,serviceLp);serviceButton.setVisibility(View.GONE);serviceButton.setOnClickListener(v->ServiceScreen.open(cloud));if(!VehicleProfiles.drafting(prefs)){extraActionsButton=new ImageButton(this);extraActionsButton.setImageResource(R.drawable.ic_action_grid);extraActionsButton.setColorFilter(ACCENT);extraActionsButton.setContentDescription("Настройка кнопок управления");extraActionsButton.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ripple()),null,new android.graphics.drawable.ColorDrawable(android.graphics.Color.WHITE)));extraActionsButton.setPadding(dp(12),dp(12),dp(12),dp(12));extraActionsButton.setVisibility(View.GONE);titleActions.addView(extraActionsButton,new LinearLayout.LayoutParams(dp(DesignTokens.TOUCH),dp(DesignTokens.TOUCH)));extraActionsButton.setOnClickListener(v->ExtraVehicleActions.edit(cloud));}layoutVehicleHeader(header,titleActions);}else header.addView(screenTitle);screenSubtitle=text(sub,12,MUTED);screenSubtitle.setPadding(0,0,0,dp(2));screenSubtitle.setMaxLines("cloud".equals(id)?2:1);screenSubtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);header.addView(screenSubtitle);shell.addView(header);
  ScrollView scroll=new ScrollView(this);contentScroll=scroll;scroll.setFillViewport(true);root=vertical();root.setPadding(0,dp(3),0,dp(4));scroll.addView(root);contentHost=new FrameLayout(this);contentHost.addView(scroll,new FrameLayout.LayoutParams(-1,-1));shell.addView(contentHost,new LinearLayout.LayoutParams(-1,0,1));contentHost.addOnLayoutChangeListener((v,l,t,rr,bb,ol,ot,orr,obb)->{if(dashboardPanes==null&&(rr-l!=orr-ol||bb-t!=obb-ot))safeContent();});
  // A single Settings tab is not navigation. Skipping onboarding does not configure a source.
  boolean showNav=!VehicleProfiles.drafting(prefs)&&LegalScreen.accepted(prefs)&&(haConfigured()||smsConfigured())&&!"legal_accept".equals(id)&&!"onboarding".equals(id);
  navigation=null;
  if(showNav){boolean rail=wide();NavIsland nav=new NavIsland(this,rail,navPosition(id),transition?navPosition(previous):-1,navSnapshot,k->{if(!LegalScreen.accepted(prefs))return;leaveConnectionForm(()->{if(k==0)cloud.show();else if(k==1)controls();else if(k==2)showInbox();else settings();});});navigation=nav;
  shell.removeView(contentHost);shell.addView(new NavigationPane(this,contentHost,nav),new LinearLayout.LayoutParams(-1,0,1));
  }
  bannerHost=new FrameLayout(this);bannerHost.setBackgroundColor(BG);bannerHost.addView(shell,new FrameLayout.LayoutParams(-1,-1));UiInsets.apply(getWindow(),bannerHost,true);setContentView(bannerHost);if(!secure)getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);safeContent();syncSystemBack();if(transition){int from=navPosition(previous),to=navPosition(id);float shift=from==to?0:dp(14)*(to>from?1:-1);MotionUi.enter(contentHost,shift,dp(5),1,220);MotionUi.enter(header,0,dp(4),1,180);}
 }
 void layoutVehicleHeader(LinearLayout header,LinearLayout titleActions){
  boolean separate=UiInsets.availableWidth(this)<dp(getResources().getConfiguration().fontScale>=1.30f?420:360);
  if(separate){header.addView(screenTitle,new LinearLayout.LayoutParams(-1,-2));header.addView(titleActions,new LinearLayout.LayoutParams(-1,-2));return;}
  LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);row.setBaselineAligned(false);
  row.addView(screenTitle,new LinearLayout.LayoutParams(0,-2,1));row.addView(titleActions,new LinearLayout.LayoutParams(-2,-2));header.addView(row);
 }
 int navPosition(String id){if("cloud".equals(id))return 0;if("controls".equals(id))return 1;if("inbox".equals(id))return 2;return 3;}
 void section(String s){TextView t=text(s,17,ACCENT);t.setTypeface(null,Typeface.BOLD);root.addView(t);}
 static final int[] ICONS={R.drawable.ic_lock,R.drawable.ic_unlock,R.drawable.ic_engine,R.drawable.ic_stop,R.drawable.ic_heat,R.drawable.ic_heat,R.drawable.ic_snow,R.drawable.ic_trunk,R.drawable.ic_search,R.drawable.ic_search_off,R.drawable.ic_alarm,R.drawable.ic_alarm_off,R.drawable.ic_shield_lock,R.drawable.ic_shield_unlock,R.drawable.ic_tool,R.drawable.ic_tool_off,R.drawable.ic_wallet};
 static final String[] TILE_LABELS={"На охрану","Снять с охраны","Автозапуск / продлить","Остановить автозапуск","Запуск с прогревом","Отопитель: вкл. / продлить","Выключить отопитель","Открыть багажник","Поиск автомобиля","Остановить поиск","Включить тревогу","Выключить тревогу","Включить блокировку","Выключить блокировку","Сервисный режим: вкл.","Сервисный режим: выкл.","Баланс SIM"};
 Button tile(int index){
  Button b=new HoldButton(this);b.setAllCaps(false);b.setText(TILE_LABELS[index]);b.setContentDescription(COMMANDS[index][0]);b.setTextSize(14);b.setTextColor(TEXT);b.setGravity(Gravity.CENTER);b.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);b.setIncludeFontPadding(false);b.setMinLines(1);b.setPadding(dp(8),dp(10),dp(8),dp(10));b.setMinHeight(dp(92));b.setMinimumHeight(dp(92));b.setStateListAnimator(null);
  GradientDrawable bg=new GradientDrawable();bg.setColor(PANEL);bg.setCornerRadius(dp(DesignTokens.BUTTON));bg.setStroke(dp(1),BORDER);
  b.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple()),bg,null));
  Drawable icon=getDrawable(ICONS[index]).mutate();icon.setBounds(0,0,dp(DesignTokens.ICON),dp(DesignTokens.ICON));icon.setTint(ACCENT);
  b.setCompoundDrawables(null,icon,null,null);b.setCompoundDrawablePadding(dp(5));return b;
 }
 void controls(){if(VariantFeatures.SMS||VariantFeatures.COMPOSER){
  if(!smsConfigured()){settings();return;}String n=demo()?"":prefs.getString("number","");base("controls",demo()?"Управление":VehicleProfiles.label(prefs,VehicleProfiles.active(prefs)),demo()?(VariantFeatures.COMPOSER?"Деморежим · шаблоны SMS":"Деморежим · имитация SMS"):"SMS → "+(n.isEmpty()?"номер не задан":n));if(!demo()){screenTitle.setFocusable(true);screenTitle.setCompoundDrawablesWithIntrinsicBounds(0,0,R.drawable.ic_chevron_down,0);screenTitle.setOnClickListener(v->VehicleProfiles.choose(this));}final boolean hold=VariantFeatures.SMS&&prefs.getBoolean("hold_to_send",true);status=text(VariantFeatures.COMPOSER?"Выберите команду, затем откройте SMS-приложение. Отправка только вручную.":hold?"Касание — подтверждение. Удержание 1 с — отправка SMS (кроме включения блокировки).":"Касание — подтверждение отправки SMS.",14,MUTED);root.addView(status);
  LinearLayout tiles=null;int col=0;
  SmsProtocol.Command[] smsCommands=SmsProtocol.commands(demo()?SmsProtocol.TEC:SmsProfile.model(prefs));
  final String smsContext=VehicleProfiles.token(prefs),smsModel=SmsProfile.model(prefs),smsNumber=prefs.getString("number",""),smsCipher=prefs.getString("cipher",""),smsIv=prefs.getString("iv","");
  final boolean smsPassword=SmsProfile.password(prefs),smsLegacy=prefs.getBoolean("legacy",false);
  for(int j=0;j<smsCommands.length;j++){
   SmsProtocol.Command entry=smsCommands[j];String heading=j==0?"Охрана":entry.icon==2?"Двигатель и отопитель":entry.icon==7||entry.icon==8&& !SmsProtocol.TEC.equals(smsModel)?"Дополнительные команды":entry.icon==16&&(j==0||smsCommands[j-1].icon!=16)?"Информация":null;
   if(heading!=null){if(tiles!=null&&col==1){View filler=new View(this);LinearLayout.LayoutParams fillerParams=new LinearLayout.LayoutParams(0,1,1);fillerParams.setMargins(dp(DesignTokens.CARD_MARGIN),dp(DesignTokens.CARD_MARGIN),dp(DesignTokens.CARD_MARGIN),dp(DesignTokens.CARD_MARGIN));tiles.addView(filler,fillerParams);}section(heading);col=0;}
   if(col==0){tiles=new LinearLayout(this);tiles.setOrientation(LinearLayout.HORIZONTAL);tiles.setBaselineAligned(false);root.addView(tiles,new LinearLayout.LayoutParams(-1,-2));}
   final SmsProtocol.Command c=entry;Button b=tile(c.icon);b.setText(c.shortLabel);b.setContentDescription(c.label);int tone=c.icon<=3?ACCENT:TEXT;if(tone!=TEXT){GradientDrawable surface=panel(DesignTokens.tint(PANEL,tone,12),DesignTokens.BUTTON);surface.setStroke(dp(1),DesignTokens.tint(BORDER,tone,35));b.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple()),surface,null));Drawable glyph=b.getCompoundDrawables()[1];if(glyph!=null)glyph.setTint(tone);}LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);lp.setMargins(dp(DesignTokens.CARD_MARGIN),dp(DesignTokens.CARD_MARGIN),dp(DesignTokens.CARD_MARGIN),dp(DesignTokens.CARD_MARGIN));tiles.addView(b,lp);col=(col+1)%2;
   Runnable sendNow=()->{if(!demo()&&(!VehicleProfiles.current(prefs,smsContext)||!smsModel.equals(SmsProfile.model(prefs))||!smsNumber.equals(prefs.getString("number",""))||!smsCipher.equals(prefs.getString("cipher",""))||!smsIv.equals(prefs.getString("iv",""))||smsPassword!=SmsProfile.password(prefs)||smsLegacy!=prefs.getBoolean("legacy",false)))return;if(VariantFeatures.COMPOSER)openSmsComposer(c.code);else requestSend(c.code,c.label);};
   Runnable confirm=()->{if(!demo()&&prefs.getString("number","").isEmpty()){smsSettings();return;}
    new UiDialog(this).setTitle(c.label+"?").setMessage(VehicleProfiles.label(prefs,VehicleProfiles.active(prefs))+" · "+SmsProtocol.name(smsModel)+(VariantFeatures.COMPOSER?" · Подготовить SMS для ручной отправки? Приложение сообщений получит номер и текст, который может содержать код сигнализации. Отправка только вручную.":" · Отправить SMS?")+c.warning()).setNegativeButton("Отмена",null).setPositiveButton(VariantFeatures.COMPOSER?"Открыть SMS-приложение":"Отправить",(d,w)->sendNow.run()).show();};
   // Enabling engine immobilization is never sent by a hold.
   ((HoldButton)b).configure(hold&&!c.confirmOnly,confirm,sendNow);

  }if(tiles!=null&&col==1){View filler=new View(this);LinearLayout.LayoutParams fillerParams=new LinearLayout.LayoutParams(0,1,1);fillerParams.setMargins(dp(DesignTokens.CARD_MARGIN),dp(DesignTokens.CARD_MARGIN),dp(DesignTokens.CARD_MARGIN),dp(DesignTokens.CARD_MARGIN));tiles.addView(filler,fillerParams);}
  root.addView(text("Доступность команд зависит от модели сигнализации. Не запускайте двигатель в закрытом помещении. Блокировка — только на безопасно остановленном автомобиле.",13,MUTED));
 }else settings();}
 void noVehicles(){
  base("no_vehicles","Нет автомобилей","Подключите свой автомобиль");
  settingsEntry("Добавить автомобиль",VariantFeatures.SMS?"Онлайн-подключение или только SMS":VariantFeatures.COMPOSER?"Онлайн-подключение или SMS вручную":"Онлайн-подключение",R.drawable.ic_nav_car,()->VehicleProfiles.add(this));
  settingsEntry("Демонстрационный режим","Без реальных запросов и команд",R.drawable.ic_gauge,()->switchDemo(true));
  settingsEntry("Настройки приложения","Оформление, безопасность, виджеты и помощь",R.drawable.ic_nav_settings,()->settings());
 }
 void settings(){
  if(VehicleProfiles.drafting(prefs)){restorePage=defaultPage();restoreScreen();return;}if(!demo()&&!demoSetupPending())prefs.edit().putBoolean("onboarding_seen",true).apply();
  base("settings","Настройки","Автомобиль и приложение");
  if(demo()){
   settingsEntry("Подключить мой автомобиль","Демонстрационные данные · реальных команд нет",R.drawable.ic_nav_car,()->openDemoSetup());
   settingsEntry("Выйти из деморежима","Вернуться к настоящим подключениям",R.drawable.ic_nav_car,()->switchDemo(false));
  }else{
   if(!haConfigured()&&!smsConfigured()){
    settingsEntry("Подключить автомобиль",VariantFeatures.SMS||VariantFeatures.COMPOSER?"Настроить онлайн-подключение или SMS":"Настроить онлайн-подключение",R.drawable.ic_nav_car,()->onboarding());
    settingsEntry("Демонстрационный режим","Попробовать без отправки команд",R.drawable.ic_gauge,()->switchDemo(true));
   }
   if(!VehicleProfiles.ids(prefs).isEmpty()){
    section("Автомобиль");
    settingsEntry(VehicleProfiles.label(prefs,VehicleProfiles.active(prefs)),vehicleConnectionSummary()+" · Настроить автомобиль",R.drawable.ic_nav_car,()->vehicleSettings());
    settingsEntry("Мои автомобили",VehicleProfiles.ids(prefs).size()+" профилей",R.drawable.ic_nav_car,()->VehicleProfiles.manage(this));
   }
  }
  section("Приложение");int from=root.getChildCount();
  settingsEntry("Оформление","Тема и акцентный цвет",R.drawable.ic_nav_settings,()->appearancePage());
  if(!demo())settingsEntry("Безопасность",gate.enabled()?(gate.biometricEnabled()?"PIN · биометрия":"PIN включён"):"Не включена",R.drawable.ic_guard_status,()->gate.settings());
  settingsEntry("Виджеты","Управление с рабочего стола",R.drawable.ic_nav_car,()->widgetsHelp());
  if(VariantFeatures.SELF_UPDATE&&!demo())settingsEntry("Обновления","Версия "+AppUpdates.version(this),R.drawable.ic_nav_settings,()->AppUpdates.show(this));
  groupSettings(from);
  section("Поддержка");from=root.getChildCount();
  settingsEntry("Помощь и обратная связь","Инструкции подключения и отзывы",R.drawable.ic_nav_sms,()->supportPage());
  settingsEntry("О приложении","Версия, условия и лицензии",R.drawable.ic_nav_settings,()->aboutPage());groupSettings(from);
 }
 String vehicleConnectionSummary(){
  if(!haConfigured())return smsConfigured()?(VariantFeatures.COMPOSER?"SMS-шаблоны · настроено":"SMS · настроено"):"Подключение не настроено";
  String source=OnlineSettings.label(OnlineSettings.source(prefs));
  if(!cloud.ready)return source+" · связь не проверена";
  if(!OnlineSettings.direct(prefs)&&!RakApiVehicle.available(cloud.rakCaps,"vehicle_data_available"))return source+" · нет доступа к данным автомобиля";
  if(cloud.independentTecel())return source+(cloud.sourceReady()?" · сервер подключён":" · связь не подтверждена");
  String state=cloud.stateOf("binary_sensor","connection");
  if("on".equals(state)&&!cloud.metricStale())return source+" · автомобиль на связи";
  if("off".equals(state))return source+" · автомобиль недоступен";
  return source+" · нет текущих данных";
 }
 void vehicleSettings(){
  if(demo()){settings();return;}if(VehicleProfiles.ids(prefs).isEmpty()){noVehicles();return;}
  base("vehicle_settings",VehicleProfiles.label(prefs,VehicleProfiles.active(prefs)),vehicleConnectionSummary());
  int from=root.getChildCount();
  settingsEntry("Название автомобиля",VehicleProfiles.label(prefs,VehicleProfiles.active(prefs)),R.drawable.ic_nav_car,()->VehicleProfiles.rename(this,VehicleProfiles.active(prefs),()->vehicleSettings()));
  settingsEntry("Онлайн-подключение",haConfigured()?OnlineSettings.name(prefs)+" · сохранено":"Без онлайн-подключения",R.drawable.ic_signal,()->OnlineSettings.show(this));
  if(VariantFeatures.SMS||VariantFeatures.COMPOSER)settingsEntry("SMS-управление",smsConfigured()?SmsProtocol.name(SmsProfile.model(prefs))+" · настроено":"Дополнительный канал или SMS без интернета · не настроено",R.drawable.ic_nav_sms,()->smsSettings());
  settingsEntry("Управление командами","Подтверждение и удержание",R.drawable.ic_lock,()->commandSettings());groupSettings(from);
  if(haConfigured()){
   section("Отображение");from=root.getChildCount();
   settingsEntry("Датчики и главный экран","Показатели и видимость",R.drawable.ic_gauge,()->cloud.sensorSettings());
   settingsEntry("Обслуживание","Напоминания по дате и пробегу",R.drawable.ic_service,()->{if(ServiceScreen.allowed(cloud))ServiceScreen.open(cloud);else notice("Дождитесь подключения к автомобилю");});
   if(!OnlineSettings.direct(prefs))settingsEntry("Автоматизации","Сценарии Home Assistant",R.drawable.ic_automation,()->{if(cloud.scenarios.available())cloud.scenarios.open();else notice("Автоматизации недоступны для текущего подключения");});
   groupSettings(from);
  }
  section("Управление профилем");settingsEntry("Удалить автомобиль","Удаление только с этого телефона",R.drawable.ic_delete_vehicle,()->VehicleProfiles.confirmRemove(this,VehicleProfiles.active(prefs),false));
 }
 void supportPage(){
  base("support","Помощь и обратная связь","Инструкции и поддержка");
  int from=root.getChildCount();
  settingsEntry("Инструкции подключения",VariantFeatures.SMS||VariantFeatures.COMPOSER?"Home Assistant, Призрак, Pandora, StarLine, ZONT и SMS":"Home Assistant, Призрак, Pandora, StarLine, ZONT",R.drawable.ic_nav_settings,()->ConnectionHelp.index(this));
  settingsEntry("Обратная связь","Отзывы, пожелания и ошибки · без аккаунта GitHub",R.drawable.ic_nav_sms,()->OnlineSettings.openPolicy(this,"https://rak-feedback.kirik19942606.workers.dev/?project=RAK-HA"));groupSettings(from);
  root.addView(text("Обращения публичны. Не указывайте пароли, токены и данные автомобиля.",13,MUTED));
 }
 void widgetsHelp(){
  base("widgets_help","Виджеты","Рабочий стол Android");
  root.addView(text("Удерживайте свободное место на рабочем столе Android, откройте «Виджеты» и выберите RAK HA.",16,TEXT));
  int from=root.getChildCount();
  root.addView(text("Автомобиль с управлением — показания и доступные команды.\n\nАвтомобиль — только показания.\n\nЗамок — динамическая команда охраны.\n\nДвигатель — динамическая команда автозапуска."+(VariantFeatures.SMS?"\n\nSMS — отдельная подтверждённая команда выбранной модели.":""),15,TEXT));wrapCard(from,"Типы виджетов",R.drawable.ic_nav_car);
  root.addView(text("Существующие виджеты по умолчанию следуют активному автомобилю. "+(VariantFeatures.SMS?"SMS-виджет можно закрепить за машиной независимо от активного профиля. ":"")+"Закреплённые онлайн-виджеты получают данные и управляют своим автомобилем независимо от активного профиля. При занятом прямом подключении повторите действие позже.",14,WARN));
  if(!demo()){section("Установленные виджеты");WidgetBinding.entries(this);}
 }
 void groupSettings(int from){
  if(root.getChildCount()<=from)return;
  LinearLayout group=vertical();group.setBackground(panel(PANEL,DesignTokens.CARD));group.setPadding(dp(6),dp(2),dp(6),dp(2));boolean first=true;
  while(root.getChildCount()>from){View row=root.getChildAt(from);root.removeViewAt(from);
   if(!first){View line=new View(this);line.setBackgroundColor(BORDER);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(1));lp.setMargins(dp(12),0,dp(12),0);group.addView(line,lp);}
   row.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple()),panel(PANEL,DesignTokens.CARD),null));group.addView(row,new LinearLayout.LayoutParams(-1,-2));first=false;
  }
  LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(4),0,dp(6));root.addView(group,lp);
 }
 void appearancePage(){base("appearance","Оформление","Тема и акцентный цвет");settingsBack(()->settings());appearance();}
 void commandSettings(){base("command_settings","Управление командами",VehicleProfiles.label(prefs,VehicleProfiles.active(prefs)));settingsBack(()->settings());int from=root.getChildCount();
  Switch hold=new StyledToggle(this);hold.setText("Быстрая отправка удержанием");hold.setTextColor(TEXT);hold.setChecked(prefs.getBoolean("hold_to_send",true));hold.setMinHeight(dp(52));root.addView(hold);
  root.addView(text("Короткое касание — подтверждение. Удержание 1 секунду — отправка без дополнительного подтверждения, кроме включения блокировки двигателя. При выключенной настройке остаётся только касание с подтверждением.",13,MUTED));hold.setOnCheckedChangeListener((v,checked)->prefs.edit().putBoolean("hold_to_send",checked).apply());wrapCard(from,"Команды",R.drawable.ic_lock);
 }
 void aboutPage(){base("about","О приложении","Версия "+AppUpdates.version(this));settingsBack(()->settings());int from=root.getChildCount();
  TextView brandName=text(getString(R.string.app_name),24,TEXT);brandName.setTypeface(null,Typeface.BOLD);root.addView(brandName);root.addView(text("RAK — "+getString(R.string.brand_expansion)+"\nКлюч удалённого доступа",16,ACCENT));root.addView(text("HA — "+getString(R.string.brand_ha)+"\nВысокая доступность",16,ACCENT));root.addView(text("High Availability — часть названия проекта, не гарантия бесперебойной связи.",13,MUTED));root.addView(text("Версия "+AppUpdates.version(this)+" · MIT",13,MUTED));root.addView(text("Независимое приложение для удалённого управления автомобилем.",14,MUTED));wrapCard(from,getString(R.string.app_name),R.drawable.ic_nav_car);
  settingsEntry("Условия использования","Конфиденциальность, безопасность, лицензии",R.drawable.ic_guard_status,()->LegalScreen.show(this,false));
 }
 void settingsEntry(String title,String subtitle,int icon,Runnable open){
  LinearLayout card=new LinearLayout(this);card.setGravity(Gravity.CENTER_VERTICAL);card.setPadding(dp(14),dp(14),dp(14),dp(14));GradientDrawable bg=panel(PANEL,DesignTokens.CARD);bg.setStroke(dp(1),BORDER);card.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple()),bg,null));ImageView image=new ImageView(this);image.setImageResource(icon);image.setColorFilter(ACCENT);card.addView(image,new LinearLayout.LayoutParams(dp(28),dp(28)));LinearLayout labels=vertical();labels.setPadding(dp(12),0,dp(8),0);TextView titleView=text(title,17,TEXT);titleView.setPadding(0,0,0,0);titleView.setTypeface(null,Typeface.BOLD);labels.addView(titleView);TextView description=text(subtitle,13,MUTED);description.setPadding(0,dp(4),0,0);labels.addView(description);card.addView(labels,new LinearLayout.LayoutParams(0,-2,1));TextView arrow=text("›",24,MUTED);arrow.setPadding(0,0,0,0);card.addView(arrow);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(6),0,dp(6));root.addView(card,lp);card.setFocusable(true);card.setOnClickListener(v->open.run());
 }
 static final int PICK_SMS_CONTACT=92;
 static final int EXPORT_RAK_LOGS=195;
 boolean rakExportPending;
 void exportRakLogs(){
  if(rakExportPending||gate==null||gate.locked||!resumed||!"cloud_settings".equals(page))return;
  Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE,"RAK-HA-connection.json");
  try{rakExportPending=true;startActivityForResult(i,EXPORT_RAK_LOGS);}catch(Exception e){rakExportPending=false;notice("Не удалось открыть сохранение журнала");}
 }
 void saveRakLogs(int resultCode,Intent data){
  if(!rakExportPending)return;rakExportPending=false;if(resultCode!=RESULT_OK||data==null||data.getData()==null||!"content".equals(data.getData().getScheme()))return;
  android.net.Uri uri=data.getData();new Thread(()->{boolean ok=false;try(java.io.OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out!=null){RakConnectionLog.write(this,out);ok=true;}}catch(Exception ignored){}final boolean saved=ok;runOnUiThread(()->{if(resumed&&gate!=null&&!gate.locked)banner(saved?"Журнал сохранён":"Не удалось сохранить журнал","",saved);});},"rak-log-export").start();
 }
 boolean smsContactPicking,smsDraftFromPick;
 String pickedSmsNumber="",pickedSmsName="",smsDraftNumber="",smsDraftName="",smsPickProfile="",smsPickEpoch="",smsPickError="";
 EditText smsPhoneField;TextView smsSenderPreview;
 String smsSender(){return VariantFeatures.SMS?(demo()?SmsSenderName.DEFAULT:SmsSenderName.label(prefs.getString("number",""),prefs.getString("sms_contact_number",""),prefs.getString("sms_contact_name",""))):"";}
 void previewSmsSender(){if(VariantFeatures.SMS){if(smsPhoneField!=null&&smsSenderPreview!=null)smsSenderPreview.setText("Имя во входящих: "+SmsSenderName.label(smsPhoneField.getText().toString(),smsDraftNumber,smsDraftName));}}
 void pickSmsContact(){if(VariantFeatures.SMS){
  if(smsContactPicking||demo()||gate==null||gate.locked||!resumed||!"sms_settings".equals(page)||!LegalScreen.accepted(prefs))return;
  Intent pick=SmsContactPicker.intent();smsPickProfile=smsSettingsProfile;smsPickEpoch=VehicleProfiles.token(prefs);smsPickError="";
  try{smsContactPicking=true;startActivityForResult(pick,PICK_SMS_CONTACT);}catch(Exception e){try{startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType(android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),PICK_SMS_CONTACT);}catch(Exception ignored){smsContactPicking=false;notice("На устройстве недоступен выбор контакта. Введите номер вручную.");}}
 }}
 void applyPickedSmsContact(){if(VariantFeatures.SMS){
  if(gate==null||gate.locked||!"sms_settings".equals(page)||smsPhoneField==null)return;
  if(!smsPickProfile.equals(smsSettingsProfile)||!VehicleProfiles.current(prefs,smsPickEpoch)){pickedSmsNumber="";pickedSmsName="";smsPickError="";return;}
  if(!smsPickError.isEmpty()){notice(smsPickError);smsPickError="";}if(pickedSmsNumber.isEmpty())return;
  String number=pickedSmsNumber,name=pickedSmsName;pickedSmsNumber="";pickedSmsName="";
  smsPhoneField.setText(SmsPhoneInput.format(number));smsPhoneField.setSelection(smsPhoneField.length());smsDraftNumber=number;smsDraftName=name;smsDraftFromPick=true;previewSmsSender();
 }}
 @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){
  super.onActivityResult(requestCode,resultCode,data);
  if(requestCode==EXPORT_RAK_LOGS){saveRakLogs(resultCode,data);return;}
  if(requestCode==SecureStorage.REQUEST_DEVICE_AUTH){if(gate!=null)gate.systemResult(resultCode==RESULT_OK);return;}
  if(VariantFeatures.SMS){if(requestCode!=PICK_SMS_CONTACT||!smsContactPicking)return;smsContactPicking=false;
  if(resultCode!=RESULT_OK||data==null||demo()||!LegalScreen.accepted(prefs))return;
  if(!"sms_settings".equals(page)&&!(gate!=null&&gate.locked&&"sms_settings".equals(restorePage)))return;
  if(!smsPickProfile.equals(smsSettingsProfile)||!VehicleProfiles.current(prefs,smsPickEpoch))return;
  try{SmsContactPicker.Result picked=SmsContactPicker.read(this,data);pickedSmsNumber=picked.number;pickedSmsName=picked.name;}
  catch(Exception e){smsPickError="Не удалось получить один номер. Выберите именно телефон контакта или введите номер вручную.";}
  applyPickedSmsContact();}
 }
 void smsSettings(){smsSettingsFor(VehicleProfiles.active(prefs));}
 void smsSettingsFor(String target){if(VariantFeatures.SMS||VariantFeatures.COMPOSER){
  if(!VehicleProfiles.editable(prefs,target)&&!target.equals(VehicleProfiles.active(prefs))){VehicleProfiles.manage(this);return;}
  boolean archived=!target.equals(VehicleProfiles.active(prefs));smsSettingsProfile=target;
  java.util.function.Function<String,String> key=k->VehicleProfiles.key(prefs,target,k);
  SmsProfile.Config original=SmsProfile.capture(prefs,target);
  if(archived&&original==null){VehicleProfiles.manage(this);return;}
  base("sms_settings","SMS-управление",VehicleProfiles.label(prefs,target)+(VehicleProfiles.onlineConfigured(prefs,target)?" · дополнительный канал":" · самостоятельное управление"));
  settingsBack(()->settings());ConnectionHelp.attach(this,"sms");beginConnectionForm("sms",target,"sms");int from=root.getChildCount();
  final String settingsProfile=VehicleProfiles.token(prefs);final String[] model={connectionForm.value("model",prefs.contains(key.apply("cipher"))?prefs.getString(key.apply(SmsProfile.MODEL),SmsProtocol.TEC):prefs.getString(key.apply(SmsProfile.MODEL),""))};
  Button modelButton=button(model[0].isEmpty()?"Выбрать производителя и модель":SmsProtocol.name(model[0]),false);root.addView(modelButton);
  root.addView(text("Выберите именно свою модель по инструкции. Новые шаблоны SMS экспериментальные.",13,MUTED));
  root.addView(text("Номер SIM-карты сигнализации",15,TEXT));EditText phone=new EditText(this);phone.setSingleLine(true);phone.setInputType(InputType.TYPE_CLASS_PHONE);phone.setHint("+7 (___) ___-__-__");String savedNumber=prefs.getString(key.apply("number"),"");phone.setText(savedNumber.isEmpty()?"+7":SmsPhoneInput.saved(savedNumber));connectionForm.attach("phone",phone);SmsPhoneInput.attach(phone);phone.setSelection(phone.length());styleField(phone);root.addView(phone);
  smsPhoneField=phone;smsDraftFromPick=false;smsDraftNumber=prefs.getString(key.apply("sms_contact_number"),"");smsDraftName=prefs.getString(key.apply("sms_contact_name"),"");
  if(!SmsSenderName.same(phone.getText().toString(),smsDraftNumber)){smsDraftNumber="";smsDraftName="";}
  if(VariantFeatures.SMS){Button contact=button("Выбрать из контактов",false);root.addView(contact);contact.setOnClickListener(v->pickSmsContact());
  smsSenderPreview=text("",13,MUTED);root.addView(smsSenderPreview);
  phone.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){if(!SmsSenderName.same(s.toString(),smsDraftNumber)){smsDraftNumber="";smsDraftName="";smsDraftFromPick=false;}previewSmsSender();}public void afterTextChanged(android.text.Editable e){}});
  applyPickedSmsContact();previewSmsSender();}
  TextView gsmLabel=text("GSM-код / пароль доступа",15,TEXT);root.addView(gsmLabel);SecretField gsm=SecretField.themed(this,prefs.contains(key.apply("cipher"))?"Не менять":"Введите код",false);EditText pin=gsm.input;connectionForm.secret(pin);root.addView(gsm);
  Switch passwordMode=new StyledToggle(this);passwordMode.setText("Использовать пароль (не основной / не доверенный номер)");passwordMode.setTextColor(TEXT);passwordMode.setChecked(Boolean.parseBoolean(connectionForm.value("password_mode",String.valueOf(prefs.getBoolean(key.apply(SmsProfile.PASSWORD),true)))));root.addView(passwordMode);
  root.addView(text("Код хранится зашифрованным на устройстве. В отправленных SMS он будет виден по требованиям протокола."+(VariantFeatures.COMPOSER?" Штатное приложение сообщений получит номер и текст. В RAK нет отправки, чтения или контроля результата SMS.":""),13,MUTED));
  Switch legacy=new StyledToggle(this);legacy.setText("Старый формат с # вместо * (если указан в инструкции)");legacy.setTextColor(TEXT);legacy.setChecked(Boolean.parseBoolean(connectionForm.value("legacy",String.valueOf(prefs.getBoolean(key.apply("legacy"),false)))));legacy.setOnCheckedChangeListener((v,checked)->connectionForm.set("legacy",String.valueOf(checked)));root.addView(legacy);
  Runnable updateSmsForm=()->{boolean optional=SmsProtocol.optionalPassword(model[0]);passwordMode.setVisibility(optional?View.VISIBLE:View.GONE);if(!optional)passwordMode.setChecked(true);legacy.setVisibility(SmsProtocol.TEC.equals(model[0])?View.VISIBLE:View.GONE);gsm.setVisibility(passwordMode.isChecked()&&SmsProtocol.commands(model[0]).length>0?View.VISIBLE:View.GONE);gsmLabel.setVisibility(gsm.getVisibility());};
  passwordMode.setOnCheckedChangeListener((v,checked)->{connectionForm.set("password_mode",String.valueOf(checked));pin.setText("");updateSmsForm.run();});
  modelButton.setOnClickListener(v->new UiDialog(this).setTitle("Производитель и модель").setItems(SmsProtocol.LABELS,(d,k)->{if(!VehicleProfiles.current(prefs,settingsProfile))return;model[0]=SmsProtocol.IDS[k];connectionForm.set("model",model[0]);modelButton.setText(SmsProtocol.name(model[0]));pin.setText("");passwordMode.setChecked(true);updateSmsForm.run();if(SmsProtocol.commands(model[0]).length==0)notice("SMS-управление для этой модели не подтверждено.");}).setNegativeButton("Отмена",null).show());updateSmsForm.run();
  wrapCard(from,"SIM и GSM-код",R.drawable.ic_nav_sms);from=root.getChildCount();
  root.addView(text("При двух SIM выберите SIM для SMS по умолчанию в настройках Android. SMS оплачиваются по тарифу оператора.",13,MUTED));wrapCard(from,"Отправка SMS",R.drawable.ic_nav_sms);
   if(VariantFeatures.SMS){from=root.getChildCount();smsPermissionStatus=text("",14,MUTED);root.addView(smsPermissionStatus);root.addView(text("1. Нажмите «Разрешить отправку SMS» и подтвердите запрос Android.\n2. Если запрос не появляется: Настройки Android → Приложения → RAK HA → Разрешения → SMS → Разрешить.\n3. Если разрешение недоступно, проверьте ограничения установки и настройки безопасности вашего устройства. Названия пунктов могут различаться.",13,MUTED));Button allowSms=button("Разрешить отправку SMS",true);root.addView(allowSms);allowSms.setOnClickListener(v->{if(granted(Manifest.permission.SEND_SMS)){updateSmsPermissionStatus();return;}requestPermissions(new String[]{Manifest.permission.SEND_SMS},13);});Button systemSms=button("Открыть настройки приложения",false);root.addView(systemSms);systemSms.setOnClickListener(v->openSmsAppSettings());updateSmsPermissionStatus();wrapCard(from,"Разрешение SMS",R.drawable.ic_nav_sms);}
  Button save=button("Сохранить настройки",true);save.setOnClickListener(v->{
   String n=SmsPhoneInput.canonical(phone.getText().toString()),p=pin.getText().toString();
   if(n.isEmpty()&&!savedNumber.isEmpty()&&phone.getText().toString().equals(SmsPhoneInput.saved(savedNumber)))n=SmsSenderName.phone(savedNumber);
   if(n.isEmpty()){phone.setError("Введите полный номер: +7 (___) ___-__-__ или международный +код");return;}
   if(!VehicleProfiles.current(prefs,settingsProfile)||!VehicleProfiles.allowed(this)||!OnlineSettings.canSwitch(this))return;
   if(SmsProtocol.commands(model[0]).length==0){notice("Выберите модель с подтверждёнными SMS-командами");return;}
   boolean usePassword=passwordMode.isChecked();boolean same=prefs.getString(key.apply(SmsProfile.MODEL),SmsProtocol.TEC).equals(model[0])&&prefs.getBoolean(key.apply(SmsProfile.PASSWORD),true)==usePassword&&prefs.contains(key.apply("cipher"))&&prefs.contains(key.apply("iv"));
   if(!usePassword)p="";if(usePassword&&!(p.isEmpty()&&same)&&!SmsProtocol.validPassword(model[0],true,p)){pin.setError("Проверьте код доступа по инструкции");return;}
   try{boolean initial=firstSetup()||demoSetupPending()||settingsTrail.contains("onboarding");
    synchronized(WidgetCommand.lock){synchronized(SecureStorage.class){
     if(!VehicleProfiles.current(prefs,settingsProfile)||archived&&(original==null||!original.same(SmsProfile.capture(prefs,target)))||WidgetCommand.sending.get()||WidgetCommand.appCommand.get()||WidgetCommand.busy(this)){notice("Настройки изменились или выполняется команда");return;}
     SharedPreferences.Editor e=prefs.edit().putString(key.apply("number"),n).putBoolean(key.apply("legacy"),SmsProtocol.TEC.equals(model[0])&&legacy.isChecked()).putString(key.apply(SmsProfile.MODEL),model[0]).putBoolean(key.apply(SmsProfile.PASSWORD),usePassword).putBoolean("onboarding_seen",true);
     if(!p.isEmpty()||!same){if(archived)SecureStorage.writeProfile(this,e,SecureStorage.Kind.SMS,target,p.getBytes(java.nio.charset.StandardCharsets.UTF_8));else savePin(e,p);}
     if(SmsSenderName.same(n,smsDraftNumber)&&!SmsSenderName.clean(smsDraftName).isEmpty())e.putString(key.apply("sms_contact_number"),n).putString(key.apply("sms_contact_name"),SmsSenderName.clean(smsDraftName));else e.remove(key.apply("sms_contact_number")).remove(key.apply("sms_contact_name"));
     if(!e.commit())throw new IllegalStateException();SecureStorage.cleanup(this);
    }}
    connectionForm.clear();VehicleWidgets.refresh(this);pin.setText("");pickedSmsNumber="";pickedSmsName="";
    if(VehicleProfiles.editingDraft(prefs,target)){VehicleProfiles.finishDraft(this);}
    else if(archived){editedProfile=target;returnToSettings("archived_vehicle_settings");}
    else{if(resumed&&!VehicleProfiles.drafting(prefs))observe();if(VehicleProfiles.drafting(prefs)){VehicleProfiles.finishDraft(this);}else if(initial)controls();else returnToSettings("vehicle_settings");}
    banner("Настройки SMS сохранены","",true);
   }catch(Exception ex){notice(SecureStorage.needsAuth(ex)?SecureStorage.error(ex):"Не удалось сохранить код");}
  });
  root.addView(save);if(prefs.contains(key.apply("cipher"))||prefs.contains(key.apply("number"))){from=root.getChildCount();Button clear=destructive("Удалить настройки SMS");root.addView(clear);clear.setOnClickListener(v->new UiDialog(this).setTitle("Удалить номер и код?").setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,w)->{if(!VehicleProfiles.current(prefs,settingsProfile)||!VehicleProfiles.allowed(this)||!OnlineSettings.canSwitch(this))return;
    synchronized(WidgetCommand.lock){synchronized(SecureStorage.class){
     if(!VehicleProfiles.current(prefs,settingsProfile)||archived&&(original==null||!original.same(SmsProfile.capture(prefs,target)))||WidgetCommand.sending.get()||WidgetCommand.appCommand.get()||WidgetCommand.busy(this))return;
     SharedPreferences.Editor e=prefs.edit();for(String k:new String[]{"number","cipher","iv","legacy",SmsProfile.MODEL,SmsProfile.PASSWORD,"sms_contact_number","sms_contact_name"})e.remove(key.apply(k));
     if(!e.commit()){notice("Не удалось удалить настройки");return;}SecureStorage.delete(this,SecureStorage.Kind.SMS);
    }}
    connectionForm.clear();VehicleWidgets.refresh(this);pickedSmsNumber="";pickedSmsName="";smsSettingsFor(target);}).show());
  wrapCard(from,"Управление подключением",R.drawable.ic_nav_settings);}
 }else settings();}
 void savePin(SharedPreferences.Editor e,String p)throws Exception{if(VariantFeatures.SMS||VariantFeatures.COMPOSER){SecureStorage.write(this,e,SecureStorage.Kind.SMS,p.getBytes(java.nio.charset.StandardCharsets.UTF_8));}}
 String pin()throws Exception{if(VariantFeatures.SMS||VariantFeatures.COMPOSER){return SecureStorage.readText(this,SecureStorage.Kind.SMS);}throw new IllegalStateException("SMS unavailable");}
 FrameLayout bannerHost;ActionBanner actionBanner;final Handler bannerTimer=new Handler(Looper.getMainLooper());
 final Runnable hideBanner=()->{if(actionBanner==null)return;ActionBanner old=actionBanner;old.animate().alpha(0f).translationY(-dp(12)).setDuration(180).withEndAction(()->{if(actionBanner==old)dismissBanner();}).start();};
 void dismissBanner(){bannerTimer.removeCallbacks(hideBanner);if(actionBanner!=null){ActionBanner old=actionBanner;actionBanner=null;old.animate().cancel();if(old.getParent() instanceof ViewGroup)((ViewGroup)old.getParent()).removeView(old);}if(!smsNotices.isEmpty()&&resumed){bannerTimer.removeCallbacks(nextSms);bannerTimer.postDelayed(nextSms,200);}}
 void banner(String title,String detail,boolean success){showBanner(title,detail,success,false);}
 void smsNotice(String raw){if(VariantFeatures.SMS){if(!resumed||gate==null||gate.locked||raw==null||!LegalScreen.accepted(prefs))return;if(smsNotices.size()<20)smsNotices.add(demo()?SmsDisplay.format(raw):SmsProfile.format(prefs,raw));bannerTimer.removeCallbacks(nextSms);bannerTimer.post(nextSms);}}
 final Runnable nextSms=new Runnable(){public void run(){if(VariantFeatures.SMS){if(!resumed||gate==null||gate.locked||smsNotices.isEmpty())return;if(actionBanner!=null||cloud!=null&&cloud.startup!=null&&!cloud.startup.disposed){bannerTimer.postDelayed(this,250);return;}showBanner(demo()?"Демо · SMS от автомобиля":"SMS от автомобиля",smsNotices.remove(),true,true);}}};
 void clearSmsNotices(){smsNotices.clear();bannerTimer.removeCallbacks(nextSms);}
 void showBanner(String title,String detail,boolean success,boolean sms){if(bannerHost==null||isFinishing()||isDestroyed())return;dismissBanner();ActionBanner b=new ActionBanner(this,title,detail,success,sms);actionBanner=b;FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(Math.min(dp(420),Math.max(dp(160),bannerHost.getWidth()-dp(24))),-2);lp.gravity=Gravity.TOP|Gravity.CENTER_HORIZONTAL;lp.topMargin=dp(12);if(hinge!=null&&!hingeHorizontal&&bannerHost.getWidth()>0){int[] origin=new int[2];bannerHost.getLocationInWindow(origin);int before=hinge.left-origin[0],after=hinge.right-origin[0];if(before>dp(120)&&after<bannerHost.getWidth()){boolean left=before>=bannerHost.getWidth()-after;int room=left?before:bannerHost.getWidth()-after;lp.width=Math.min(dp(420),Math.max(dp(100),room-dp(20)));lp.gravity=Gravity.TOP|Gravity.LEFT;lp.leftMargin=(left?0:after)+(room-lp.width)/2;}}
  bannerHost.addView(b,lp);b.setAlpha(0f);b.setTranslationY(-dp(12));b.animate().alpha(1f).translationY(0).setDuration(200).start();b.setOnClickListener(v->{
   dismissBanner();
   if(VariantFeatures.SMS&&sms&&resumed&&gate!=null&&!gate.locked&&!VehicleProfiles.drafting(prefs)){
    String profile=VehicleProfiles.token(prefs);
    leaveConnectionForm(()->{if(resumed&&gate!=null&&!gate.locked&&LegalScreen.accepted(prefs)&&VehicleProfiles.current(prefs,profile))showInbox();});
   }
  });b.announceForAccessibility(title+(detail.isEmpty()?"":". "+detail));bannerTimer.postDelayed(hideBanner,sms||success?3000:5000);}
 void notice(String s){banner(s,"",false);}
 TextView smsPermissionStatus;
 void updateSmsPermissionStatus(){if(VariantFeatures.SMS){if("sms_settings".equals(page)&&smsPermissionStatus!=null){boolean ok=granted(Manifest.permission.SEND_SMS);smsPermissionStatus.setText(ok?"Отправка SMS разрешена":"Отправка SMS не разрешена");smsPermissionStatus.setTextColor(ok?ACCENT:WARN);}}}
 void openSmsAppSettings(){if(VariantFeatures.SMS){try{startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+getPackageName())));}catch(Exception e){notice("Откройте настройки Android → Приложения → RAK HA → Разрешения");}}}
 private void openSmsComposer(String cmd){if(VariantFeatures.COMPOSER){
  if(!resumed||gate==null||gate.locked||!LegalScreen.accepted(prefs)||VehicleProfiles.drafting(prefs)||!"controls".equals(page))return;
  if(demo()){notice("Демонстрационный режим · SMS не открывается и не отправляется");return;}
  if(!SmsProfile.configured(prefs))return;
  try{
   String number=SmsSenderName.phone(prefs.getString("number",""));
   String body=SmsProtocol.body(SmsProfile.model(prefs),SmsProfile.password(prefs),prefs.getBoolean("legacy",false),pin(),cmd);
   if(number.isEmpty()||body==null||body.isEmpty())return;
   StoreSmsComposer.open(this,number,body);
  }catch(Exception e){notice(SecureStorage.needsAuth(e)||e instanceof SecureStorage.MigrationRequired?SecureStorage.error(e):"Не удалось подготовить SMS. Проверьте номер и код доступа.");}
 }}
 void requestSend(String cmd,String label){if(VariantFeatures.SMS){if(gate!=null&&gate.locked||!resumed)return;if(demo()){send(cmd,label);return;}if(!granted(Manifest.permission.SEND_SMS)){pendingCode=cmd;pendingLabel=label;requestPermissions(new String[]{Manifest.permission.SEND_SMS},11);}else send(cmd,label);}}
 void send(String cmd,String label){if(VariantFeatures.SMS){if(VehicleProfiles.drafting(prefs)||!LegalScreen.accepted(prefs)||gate!=null&&gate.locked)return;if(demo()){String raw=DemoSession.sms(cmd);DemoSession.load(cloud);if(VariantFeatures.SMS&&"inbox".equals(page))loadInbox();smsNotice(raw);return;}try{String n=prefs.getString("number",""),p=pin();if(!SmsProfile.configured(prefs))throw new IllegalStateException();String body=SmsProtocol.body(SmsProfile.model(prefs),SmsProfile.password(prefs),prefs.getBoolean("legacy",false),p,cmd);
 Intent i=new Intent(SENT).setPackage(getPackageName()).putExtra("vehicle_profile",VehicleProfiles.token(prefs));PendingIntent pi=PendingIntent.getBroadcast(this,(int)(System.nanoTime()&0x7fffffff),i,PendingIntent.FLAG_ONE_SHOT|PendingIntent.FLAG_IMMUTABLE);
 SmsManager.getDefault().sendTextMessage(n,null,body,pi,null);
 }catch(Exception e){notice(SecureStorage.needsAuth(e)||e instanceof SecureStorage.MigrationRequired?SecureStorage.error(e):"Ошибка. Проверьте GSM-код, разрешение SMS и SIM.");}}}
 void showInbox(){if(VariantFeatures.SMS){
  if(!smsConfigured()){settings();return;}base("inbox","Входящие",demo()?"Деморежим · имитация SMS":VehicleProfiles.label(prefs,VehicleProfiles.active(prefs))+" · SMS сигнализации");
  if(!demo()){screenTitle.setFocusable(true);screenTitle.setCompoundDrawablesWithIntrinsicBounds(0,0,R.drawable.ic_chevron_down,0);screenTitle.setContentDescription("Входящие · выбрать автомобиль");screenTitle.setOnClickListener(v->VehicleProfiles.choose(this));}
  if(demo()){Button example=button("Имитировать входящее SMS",false);root.addView(example);example.setOnClickListener(v->{String raw="Команда 835 выполнена.";DemoSession.inbox.add(0,raw);if(DemoSession.inbox.size()>100)DemoSession.inbox.remove(100);loadInbox();smsNotice(raw);});inbox=vertical();root.addView(inbox);loadInbox();return;}
  inboxReadAction=button("",false);root.addView(inboxReadAction);
  inboxReadAction.setOnClickListener(v->{if(!granted(Manifest.permission.READ_SMS))requestPermissions(new String[]{Manifest.permission.READ_SMS},12);else{loadInbox();MotionUi.state(v);}});
  inboxPermissionSettings=button("Открыть настройки приложения",false);root.addView(inboxPermissionSettings);
  inboxPermissionSettings.setOnClickListener(v->openSmsAppSettings());
  inbox=vertical();root.addView(inbox);loadInbox();
 }else settings();}
 void updateInboxReadControls(boolean allowed){if(VariantFeatures.SMS){
  if(inboxReadAction==null||inboxPermissionSettings==null)return;
  String label=allowed?"Обновить сообщения":"Разрешить чтение SMS";
  if(!label.contentEquals(inboxReadAction.getText()))inboxReadAction.setText(label);
  inboxPermissionSettings.setVisibility(allowed?View.GONE:View.VISIBLE);
 }}
 static String normalize(String s){return SmsAddress.normalize(s);}
 int smsIcon(String type){switch(type){case "guard":return R.drawable.ic_lock;case "engine":return R.drawable.ic_engine;case "heat":return R.drawable.ic_heat;case "trunk":return R.drawable.ic_trunk;case "search":return R.drawable.ic_search;case "alarm":return R.drawable.ic_alarm;case "block":return R.drawable.ic_shield_lock;case "service":return R.drawable.ic_tool;case "balance":return R.drawable.ic_wallet;default:return R.drawable.ic_nav_sms;}}
 void loadInbox(){if(VariantFeatures.SMS){
  if(inbox==null)return;inbox.removeAllViews();if(demo()){if(DemoSession.inbox.isEmpty())inbox.addView(text("Сообщений пока нет.",15,MUTED));for(String raw:DemoSession.inbox){TextView message=text("Демо · "+SmsSenderName.DEFAULT+"\n"+SmsDisplay.format(raw),15,TEXT);message.setPadding(dp(12),dp(10),dp(12),dp(10));message.setBackground(panel(PANEL,DesignTokens.CARD));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(8);inbox.addView(message,lp);}return;}String configured=prefs.getString("number",""),n=normalize(configured);String[] aliases=SmsAddress.aliases(configured);
  boolean allowed=granted(Manifest.permission.READ_SMS);updateInboxReadControls(allowed);
  if(aliases.length==0){inbox.addView(text("Укажите номер сигнализации в настройках автомобиля.",15,MUTED));return;}
  if(!allowed){inbox.addView(text("Нет разрешения на чтение SMS.",15,MUTED));return;}
  int count=0;String lastDay="";SimpleDateFormat key=new SimpleDateFormat("yyyy-MM-dd",Locale.ROOT),date=new SimpleDateFormat("d MMMM yyyy",new Locale("ru")),clock=new SimpleDateFormat("HH:mm",Locale.getDefault());
  Calendar cal=Calendar.getInstance();String today=key.format(cal.getTime());cal.add(Calendar.DAY_OF_YEAR,-1);String yesterday=key.format(cal.getTime());
  try(Cursor c=getContentResolver().query(Telephony.Sms.Inbox.CONTENT_URI,new String[]{"address","body","date"},SmsAddress.selection(aliases.length),aliases,"date DESC")){
   if(c!=null)while(c.moveToNext()&&count<100){
    if(!n.equals(normalize(c.getString(0))))continue;
    Date stamp=new Date(c.getLong(2));String day=key.format(stamp);
    if(!day.equals(lastDay)){TextView heading=text(day.equals(today)?"Сегодня":day.equals(yesterday)?"Вчера":date.format(stamp),14,MUTED);heading.setTypeface(null,Typeface.BOLD);heading.setPadding(dp(4),dp(12),0,dp(4));inbox.addView(heading);lastDay=day;}
    final String raw=c.getString(1)==null?"":c.getString(1);String shown=SmsProfile.format(prefs,raw);String type=SmsProfile.category(prefs,raw);
    LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.TOP);LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,-2);rp.bottomMargin=dp(DesignTokens.GAP);inbox.addView(row,rp);
    ImageView symbol=new ImageView(this);symbol.setImageResource(smsIcon(type));symbol.setColorFilter(ACCENT);symbol.setPadding(dp(10),dp(10),dp(10),dp(10));symbol.setBackground(panel(DesignTokens.tint(PANEL,ACCENT,10),DesignTokens.CARD));symbol.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);row.addView(symbol,new LinearLayout.LayoutParams(dp(42),dp(42)));
    LinearLayout card=vertical();card.setBackground(panel(PANEL,DesignTokens.CARD));card.setPadding(dp(12),dp(10),dp(12),dp(10));LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,-2,1);cp.leftMargin=dp(DesignTokens.GAP);row.addView(card,cp);
    LinearLayout head=new LinearLayout(this);head.setGravity(Gravity.CENTER_VERTICAL);TextView sender=text(smsSender(),13,ACCENT);sender.setTypeface(null,Typeface.BOLD);sender.setPadding(0,0,0,0);head.addView(sender,new LinearLayout.LayoutParams(0,-2,1));TextView time=text(clock.format(stamp),12,MUTED);time.setPadding(0,0,0,0);head.addView(time);card.addView(head);
    TextView msg=text(shown,15,TEXT);msg.setTextIsSelectable(true);card.addView(msg);
    if(!raw.equals(shown)){Button original=button("Оригинал SMS",false);original.setTextSize(12);card.addView(original,new LinearLayout.LayoutParams(-1,-2));original.setOnClickListener(v->new UiDialog(this).setTitle("Оригинал SMS").setMessage(raw).setPositiveButton("Закрыть",null).show());}
    count++;
   }
  }catch(Exception e){inbox.addView(text("Android не предоставил доступ к SMS.",15,MUTED));return;}
  if(count==0)inbox.addView(text("Сообщений пока нет.",15,MUTED));
 }}
 @Override public void onRequestPermissionsResult(int req,String[] p,int[] r){super.onRequestPermissionsResult(req,p,r);if(req==RakLanPermission.REQUEST){if(cloud!=null)cloud.pairing.localPermissionResult();return;}if(!LegalScreen.accepted(prefs)||gate!=null&&gate.locked){pendingCode=null;pendingLabel=null;return;}if(req==RakQrScanner.REQUEST_CAMERA){if(cloud!=null)cloud.pairing.permissionResult(r.length>0&&r[0]==PackageManager.PERMISSION_GRANTED);return;}if(VariantFeatures.SMS){boolean ok=r.length>0&&r[0]==PackageManager.PERMISSION_GRANTED;if(req==11){String c=pendingCode,l=pendingLabel;pendingCode=null;pendingLabel=null;if(ok&&c!=null)send(c,l);else if(!ok)new UiDialog(this).setTitle("Разрешение SMS").setMessage("Разрешите SMS в настройках Android → Приложения → RAK HA → Разрешения. После этого подтвердите команду заново.").setNegativeButton("Отмена",null).setPositiveButton("Настройки",(dialog,k)->openSmsAppSettings()).show();}else if(req==12){observe();loadInbox();}else if(req==13){updateSmsPermissionStatus();if(!ok)notice("Разрешите SMS в настройках приложения");}}}
}
