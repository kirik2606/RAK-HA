package ru.rak.ha;
import android.app.Activity;
import android.content.*;
import android.widget.Toast;

/** Modem submission only; no claim that the vehicle executed the command. */
public final class SmsWidgetResult extends BroadcastReceiver {
 @Override public void onReceive(Context c,Intent i){if(!"ru.rak.ha.SMS_WIDGET_SENT".equals(i.getAction()))return;Toast.makeText(c,getResultCode()==Activity.RESULT_OK?"SMS отправлена · ожидайте ответ автомобиля":"Не удалось отправить SMS",Toast.LENGTH_SHORT).show();}
}
