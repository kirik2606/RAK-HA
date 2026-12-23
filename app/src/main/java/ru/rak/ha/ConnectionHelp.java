package ru.rak.ha;

import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Local, context-specific help; never reads credentials or sends vehicle commands. */
final class ConnectionHelp {
    private ConnectionHelp() {}
    static String title(String source) {
        return "sms".equals(source) ? "SMS-управление" : OnlineSettings.label(source);
    }
    static void attach(MainActivity a, String source) {
        LinearLayout parent = (LinearLayout) a.screenTitle.getParent();
        int at = parent.indexOfChild(a.screenTitle);
        parent.removeView(a.screenTitle);
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(a.screenTitle, new LinearLayout.LayoutParams(0, -2, 1));
        Button info = a.button("ⓘ", false);
        info.setTextSize(24);
        info.setPadding(0, 0, 0, 0);
        info.setContentDescription("Инструкция: " + title(source));
        row.addView(info, new LinearLayout.LayoutParams(a.dp(DesignTokens.TOUCH), a.dp(DesignTokens.TOUCH)));
        info.setOnClickListener(v -> show(a, source));
        parent.addView(row, at, new LinearLayout.LayoutParams(-1, -2));
    }
    private static void step(MainActivity a, LinearLayout body, int n, String text) {
        TextView t = a.text(n + ". " + text, 15, MainActivity.TEXT);
        t.setPadding(0, a.dp(5), 0, a.dp(5));
        body.addView(t);
    }
    private static void link(MainActivity a, LinearLayout body, String label, String url) {
        Button b = a.button(label, false);
        body.addView(b);
        b.setOnClickListener(v -> OnlineSettings.openPolicy(a, url));
    }
    static void show(MainActivity a, String source) {
        if (a.gate == null || a.gate.locked || !(VariantFeatures.SMS||VariantFeatures.COMPOSER) && "sms".equals(source)) return;
        LinearLayout body = a.vertical();
        String[] steps;
        switch (source) {
            case "starline":
                steps = new String[]{
                    "Убедитесь, что автомобиль уже добавлен в ваш аккаунт StarLine.",
                    "Откройте кабинет разработчика и войдите в тот же аккаунт.",
                    "Подайте заявку в разделе «Разработчикам»: заполните контактные данные и честно укажите цель личного некоммерческого использования API для своего автомобиля.",
                    "Дождитесь одобрения StarLine. После него создайте приложение в кабинете разработчика или используйте уже выданные личные ключи.",
                    "Получите App ID и App Secret. Не публикуйте секрет и не отправляйте его в поддержку.",
                    "Вернитесь в RAK HA и заполните логин, пароль, App ID и App Secret.",
                    "Нажмите «Проверить и выбрать автомобиль». Если сервис запросит CAPTCHA или SMS-код, подтвердите вход.",
                    "Выберите автомобиль из списка. Проверьте получение его данных."
                };
                break;
            case "ha":
                steps = new String[]{
                    "В Home Assistant установите совместимую RAK HA Integration и настройте автомобильный источник.",
                    "В интеграции администратор назначает автомобиль и разрешения телефона, затем создаёт приглашение QR v2.",
                    "Откройте сканер RAK HA или введите приглашение вручную.",
                    "Подтвердите шестизначный код телефона в Home Assistant. Вернитесь и проверьте подтверждение.",
                    "При необходимости разрешите доступ к локальной сети. Если связи нет, откройте диагностику подключения."
                };
                break;
            case "tecel":
                steps = new String[]{
                    "Используйте собственный аккаунт Призрак, в котором доступен автомобиль.",
                    "Введите логин и пароль, сохраните настройки и дождитесь подключения.",
                    "Выберите нужный автомобиль, если сервис возвращает несколько машин.",
                    "Проверьте получение данных. Параллельные сессии другого клиента могут конфликтовать."
                };
                break;
            case "pandora":
            case "zont":
                steps = new String[]{
                    "Убедитесь, что автомобиль доступен в вашем аккаунте " + title(source) + ".",
                    "Введите логин и пароль этого аккаунта.",
                    "Нажмите «Проверить и выбрать автомобиль» и дождитесь результата.",
                    "Выберите нужный автомобиль из списка. Проверьте получение данных."
                };
                break;
            case "sms":
                steps = new String[]{
                    "По инструкции сигнализации определите точного производителя и модель.",
                    "Укажите номер SIM-карты сигнализации, а не номер своего телефона.",
                    "Введите GSM-код или пароль доступа, если он необходим для вашей модели и номера отправителя.",
                    VariantFeatures.COMPOSER?"Сохраните настройки, выберите команду и откройте системное SMS-приложение. Проверьте получателя и текст, затем самостоятельно нажмите «Отправить».":"Сохраните настройки и разрешите отправку SMS в Android. Для просмотра ответов отдельно разрешите чтение SMS.",
                    VariantFeatures.COMPOSER?"Если в телефоне две SIM, выберите нужную в системном SMS-приложении. Ответы видны только в этом приложении; RAK их не читает. SMS оплачиваются по тарифу оператора.":"Если в телефоне две SIM, выберите SIM для отправки в Android. SMS оплачиваются по тарифу оператора."
                };
                break;
            default:
                return;
        }
        for (int i = 0; i < steps.length; i++) step(a, body, i + 1, steps[i]);
        if ("starline".equals(source)) {
            link(a, body, "Как получить доступ к Open API", "https://starline.ru/open-api/");
            link(a, body, "Кабинет разработчика StarLine", "https://my.starline.ru/developer");
            link(a, body, "Документация StarLine Open API", "https://developer.starline.ru/");
            body.addView(a.text("При задержке одобрения обратитесь в поддержку API: server@starline.ru. Не отправляйте пароль и секрет. Названия пунктов кабинета могут отличаться.", 13, MainActivity.MUTED));
        } else if ("ha".equals(source)) {
            link(a, body, "RAK HA Integration · инструкция", "https://github.com/kirik2606/RAK-HA-Integration");
        } else if ("tecel".equals(source)) {
            link(a, body, "Условия Tecel", OnlineSettings.TECEL_TERMS);
            link(a, body, "Конфиденциальность Tecel", OnlineSettings.TECEL_PRIVACY);
        }
        if ("tecel".equals(source) || OnlineSettings.external(source))
            body.addView(a.text("Прямое подключение экспериментальное. Проверяйте фактическое состояние автомобиля.", 13, MainActivity.WARN));
        new UiDialog(a).setTitle("Как подключить " + title(source)).setView(body).setPositiveButton("Понятно", null).show();
    }
    static void index(MainActivity a) {
        LinearLayout body = a.vertical();
        for (String source : VehicleProfiles.SETUP_SOURCES) {
            Button b = a.button(title(source), false);
            body.addView(b);
            b.setOnClickListener(v -> show(a, source));
        }
        new UiDialog(a).setTitle("Инструкции подключения").setView(body).setPositiveButton("Закрыть", null).show();
    }
}
