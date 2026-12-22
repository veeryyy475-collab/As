package com.autospinner;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity {

    private TextView status;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad * 2, pad, pad);

        TextView title = new TextView(this);
        title.setText("Авто спинер");
        title.setTextSize(28);
        title.setTextColor(0xFF222222);
        root.addView(title);

        status = new TextView(this);
        status.setTextSize(16);
        status.setPadding(0, pad / 2, 0, pad / 2);
        root.addView(status);

        TextView help = new TextView(this);
        help.setTextSize(15);
        help.setTextColor(0xFF333333);
        help.setText(
            "Как включить:\n\n"
          + "1. Нажми кнопку «Шаг 1». Откроется страница приложения. "
          + "Справа сверху нажми три точки и выбери «Разрешить ограниченные настройки». "
          + "(Если такого пункта нет, пропусти шаг.)\n\n"
          + "2. Нажми «Шаг 2». Найди в списке «Авто спинер», открой и включи переключатель.\n\n"
          + "3. Открой игру. В левом верхнем углу появится круглая кнопка Start.\n\n"
          + "Как пользоваться:\n\n"
          + "• Зажми кнопку Start на 1 секунду: откроются настройки и зелёный круг.\n"
          + "• Перетащи зелёный круг на джойстик движения (центр джойстика).\n"
          + "• Кнопкой «Режим» выбери: Круг (крутится) или Стрелка (быстро вправо-влево).\n"
          + "• Кнопкой «Кнопка» можно показывать Start только в твоей игре: открой игру, зажми Start и нажми её.\n"
          + "• Ползунками поменяй скорость, размер круга или длину стрелки и размер кнопки. "
          + "В настройках кнопку Start тоже можно двигать пальцем.\n"
          + "• Нажми «Готово».\n"
          + "• Коротко нажми Start: персонаж крутится. Нажми ещё раз: остановка.");
        root.addView(help);

        Button b1 = new Button(this);
        b1.setText("Шаг 1: настройки приложения");
        b1.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName()));
                startActivity(i);
            }
        });
        root.addView(b1);

        Button b2 = new Button(this);
        b2.setText("Шаг 2: включить службу");
        b2.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            }
        });
        root.addView(b2);

        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (SpinService.instance != null) {
            status.setText("Служба включена. Кнопка Start должна быть на экране.");
            status.setTextColor(0xFF1B8E3E);
        } else {
            status.setText("Служба выключена. Пройди шаги ниже.");
            status.setTextColor(0xFFC62828);
        }
    }
}
