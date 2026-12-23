package ru.rak.ha;

import android.content.Context;
import android.content.SharedPreferences;
import android.widget.Button;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** Offline documents and versioned, local-only acceptance. */
final class LegalScreen {
 static final int REVISION=8;
 static boolean accepted(Context c){return accepted(c.getSharedPreferences("settings",0));}
 static boolean accepted(SharedPreferences p){return p.getInt("legal_revision",0)==REVISION;}
 static String read(MainActivity a,String file){
  try(InputStream in=a.getAssets().open(file);ByteArrayOutputStream out=new ByteArrayOutputStream()){
   byte[] buffer=new byte[4096];int n;while((n=in.read(buffer))!=-1)out.write(buffer,0,n);
   return new String(out.toByteArray(),StandardCharsets.UTF_8).replaceAll("(?m)^#{1,6} +","");
  }catch(Exception e){return "";}
 }
 static void document(MainActivity a,String title,String file){
  String body=read(a,file);
  new UiDialog(a).setTitle(title).setView(documentText(a,body.isEmpty()?"Документ недоступен.":body)).setPositiveButton("Закрыть",null).show();
 }
 static TextView documentText(MainActivity a,String body){
  TextView text=a.text(body,14,MainActivity.TEXT);text.setTextIsSelectable(true);text.setTag("legal_text");return text;
 }
 static void show(MainActivity a,boolean required){
  if(a.gate!=null&&a.gate.locked)return;
  String terms=read(a,"DISCLAIMER.md"),privacy=read(a,"PRIVACY.md");
  a.base(required?"legal_accept":"legal","Условия использования",required?"Перед началом работы":"Правовая информация · редакция "+REVISION);
  if(!required)a.settingsBack(()->a.settings());
  int from=a.root.getChildCount();
  a.root.addView(a.text("Независимый проект",20,MainActivity.TEXT));
  a.root.addView(a.text("RAK HA — Remote Access Key · High Availability. Независимое приложение. Home Assistant, прямые подключения Tecel (Призрак), Pandora, StarLine, ZONT"+(VariantFeatures.COMPOSER?" и шаблоны SMS":VariantFeatures.SMS?" и SMS":"")+" — независимые способы связи. Прямые подключения экспериментальны, для личного разрешённого использования. Используйте только разрешённый доступ к своему автомобилю. Не полагайтесь на приложение как на единственное средство безопасности."+(VariantFeatures.COMPOSER?" SMS-команды открываются в системном приложении. Вы самостоятельно проверяете и отправляете их; RAK не читает SMS и не отправляет их напрямую.":""),15,MainActivity.TEXT));
  a.root.addView(a.text("Не запускайте двигатель в закрытых помещениях. Проверяйте фактическое состояние автомобиля после команд. Протоколы и API сторонних сервисов могут измениться; доступ не гарантирован. Соблюдайте условия каждого выбранного сервиса.",14,MainActivity.WARN));
  a.wrapCard(from,"Важно",R.drawable.ic_guard_status);
  a.settingsEntry("Политика конфиденциальности","Данные, разрешения и сторонние сервисы",R.drawable.ic_lock,()->document(a,"Политика конфиденциальности","PRIVACY.md"));
  a.settingsEntry("Политика безопасности","Как сообщить об уязвимости",R.drawable.ic_guard_status,()->document(a,"Политика безопасности","SECURITY.md"));
  a.settingsEntry("Лицензии проекта и интеграции","MIT · авторские уведомления",R.drawable.ic_nav_settings,()->document(a,"Лицензии","THIRD_PARTY_NOTICES.md"));
  a.settingsEntry("Лицензии библиотек","Перечень зависимостей этой сборки",R.drawable.ic_nav_settings,()->document(a,"Лицензии библиотек","DEPENDENCY_NOTICES.md"));
  from=a.root.getChildCount();
  a.root.addView(documentText(a,terms.isEmpty()?"Не удалось открыть условия использования.":terms));
  a.wrapCard(from,"Условия и ограничения ответственности",R.drawable.ic_nav_settings);
  if(required){
   a.root.addView(a.text("Ознакомьтесь с условиями и политикой конфиденциальности. Подтверждение сохраняется только на устройстве.",14,MainActivity.MUTED));
   Button accept=a.button("Принимаю условия",true);a.root.addView(accept);accept.setEnabled(!terms.isEmpty()&&!privacy.isEmpty());
   accept.setOnClickListener(v->{if(!a.resumed||a.gate.locked||!a.prefs.edit().putInt("legal_revision",REVISION).putLong("legal_accepted_at",System.currentTimeMillis()).putBoolean(DemoSession.FLAG,a.demo()||a.autoDemoFirstLaunch()).commit()){a.notice("Не удалось сохранить принятие условий");return;}a.restorePage=a.defaultPage();a.afterUnlock();VehicleWidgets.refresh(a);});
   Button decline=a.button("Не принимаю — выйти",false);a.root.addView(decline);decline.setOnClickListener(v->a.finish());
  }else if(accepted(a)){a.root.addView(a.text("Условия приняты · редакция "+REVISION,13,MainActivity.MUTED));}
 }
}
