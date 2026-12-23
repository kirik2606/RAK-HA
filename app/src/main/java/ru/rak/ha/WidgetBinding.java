package ru.rak.ha;

import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.widget.Button;
import android.widget.LinearLayout;
import java.util.ArrayList;

/** A widget may follow the current projection or be pinned to a single local profile.
 * A pinned inactive profile cannot read or dispatch through the active projection. */
final class WidgetBinding {
    static final String PREFIX = "widget_binding:";
    static final String DELETED = "!deleted";
    private WidgetBinding() {}
    static String target(SharedPreferences p, int id) { return p.getString(PREFIX + id, ""); }
    static boolean permitted(SharedPreferences p, int id) {
        String target = target(p, id);
        return !VehicleProfiles.drafting(p) && !VehicleProfiles.ids(p).isEmpty() && (target.isEmpty() || target.equals(VehicleProfiles.active(p)));
    }
    static String smsTarget(SharedPreferences p,int id) {
        if(!(VariantFeatures.SMS||VariantFeatures.COMPOSER))return "";String target=target(p,id);if(target.isEmpty())target=VehicleProfiles.active(p);
        return !VehicleProfiles.drafting(p)&&VehicleProfiles.ids(p).contains(target)?target:"";
    }
    static boolean owns(Context c, int id) {
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return false;
        android.appwidget.AppWidgetProviderInfo info = AppWidgetManager.getInstance(c).getAppWidgetInfo(id);
        if (info == null) return false;
        if ((VariantFeatures.SMS||VariantFeatures.COMPOSER) && new ComponentName(c, SmsWidget.class).equals(info.provider)) return true;
        for (Class<?> type : VehicleWidgets.PROVIDERS)
            if (new ComponentName(c, type).equals(info.provider)) return true;
        return false;
    }
    static String label(SharedPreferences p, int id) {
        String target = target(p, id);
        if (target.isEmpty()) return VehicleProfiles.ids(p).isEmpty()?"Нет автомобилей":VehicleProfiles.label(p, VehicleProfiles.active(p));
        if (VehicleProfiles.ids(p).contains(target)) return VehicleProfiles.label(p, target);
        return "Автомобиль удалён";
    }
    static String status(SharedPreferences p, int id) {
        String target = target(p, id);
        if (target.isEmpty()) return "Следует активному автомобилю";
        if (!VehicleProfiles.ids(p).contains(target)) return "Автомобиль удалён · выберите другой";
        return label(p, id) + (permitted(p,id) ? " · закреплён" : ProfileWidgetCommand.supported(ProfileWidgetRead.Route.capture(p,target))?" · независимое управление":ProfileWidgetRead.Route.capture(p,target)!=null?" · независимое чтение":" · настройте подключение");
    }
    static void invalidate(SharedPreferences p, SharedPreferences.Editor ed, String profile) {
        for (String key : p.getAll().keySet())
            if (key.startsWith(PREFIX) && profile.equals(p.getString(key, ""))) ed.putString(key, DELETED);
    }
    static void forget(Context c, int[] ids) {
        SharedPreferences.Editor ed = SecureStorage.prefs(c).edit();
        for (int id : ids) ed.remove(PREFIX + id);
        ed.apply();
    }
    static void entries(MainActivity a) {
        AppWidgetManager manager = AppWidgetManager.getInstance(a);
        String[] names = (VariantFeatures.SMS||VariantFeatures.COMPOSER)?new String[]{"Автомобиль и управление", "Автомобиль", "Замок", "Двигатель", "SMS-команда"}:new String[]{"Автомобиль и управление", "Автомобиль", "Замок", "Двигатель"};
        boolean found = false;
        for (int type = 0; type < names.length; type++) {
            Class<?> cls = type == 4 ? SmsWidget.class : VehicleWidgets.PROVIDERS[type];
            int[] ids = manager.getAppWidgetIds(new ComponentName(a, cls));
            for (int i = 0; i < ids.length; i++) {
                found = true; final int id = ids[i];
                a.settingsEntry(names[type] + (ids.length > 1 ? " · " + (i+1) : ""), type==4?(SmsWidget.configured(a,id)?label(a.prefs,id)+" · SMS":label(a.prefs,id)+" · настройте SMS-команду"):status(a.prefs,id), android.R.drawable.ic_menu_preferences, () -> choose(a,id));
            }
        }
        if (!found) a.root.addView(a.text("Пока нет установленных виджетов.",14,MainActivity.MUTED));
    }
    static void choose(MainActivity a, int id) {
        if (!VehicleProfiles.allowed(a) || VehicleProfiles.drafting(a.prefs) || !owns(a,id)) return;
        if((VariantFeatures.SMS||VariantFeatures.COMPOSER)&&SmsWidget.owns(a,id)){SmsWidget.chooseInApp(a,id);return;}
        String before = VehicleProfiles.token(a.prefs);
        ArrayList<String> profiles = VehicleProfiles.ids(a.prefs);
        ArrayList<String> labels = new ArrayList<>();
        String current = target(a.prefs,id);
        labels.add((current.isEmpty() ? "✓  " : "") + "Следовать активному автомобилю");
        for (String profile : profiles) labels.add((profile.equals(current) ? "✓  " : "") + VehicleProfiles.label(a.prefs,profile));
        new UiDialog(a).setTitle("Автомобиль виджета").setItems(labels.toArray(new String[0]),(d,i)->{
            if (!VehicleProfiles.allowed(a) || VehicleProfiles.drafting(a.prefs) || !VehicleProfiles.current(a.prefs,before) || !owns(a,id)) return;
            String value = i == 0 ? "" : profiles.get(i-1);
            if (!value.isEmpty() && !VehicleProfiles.ids(a.prefs).contains(value)) return;
            synchronized (WidgetCommand.lock) {
                if (!OnlineSettings.canSwitch(a)) return;
                if (!a.prefs.edit().putString(PREFIX+id,value).commit()) { a.notice("Не удалось сохранить привязку"); return; }
            }
            VehicleWidgets.refresh(a);VehicleWidgets.refreshPinned(a,id); a.widgetsHelp();
        }).setNegativeButton("Отмена",null).show();
    }
}
