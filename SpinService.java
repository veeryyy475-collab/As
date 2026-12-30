package com.autospinner;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.function.IntConsumer;

public class SpinService extends AccessibilityService {

    public static SpinService instance;

    private WindowManager wm;
    private SharedPreferences sp;
    private final Handler h = new Handler(Looper.getMainLooper());
    private float dens;

    // экран и настройки
    private int screenW, screenH;
    private String orient = "L";
    private int speed;      // оборотов в секунду
    private int radiusPx;   // радиус круга вращения
    private int menuPx;     // размер кнопки Start
    private float cx, cy;   // центр круга на экране
    private int mode;       // 0 = круг, 1 = стрелка (вправо-влево)
    private String bindPkg = "";   // игра, в которой показывается кнопка ("" = везде)
    private String lastPkg = "";   // последнее открытое приложение
    private boolean menuHidden = false;

    // окна
    private MenuView menu;
    private WindowManager.LayoutParams menuLp;
    private TargetView target;
    private WindowManager.LayoutParams targetLp;
    private int offX, offY;
    private LinearLayout panel;

    // состояние
    private boolean settingsOpen = false;
    private boolean spinning = false;
    private boolean busy = false;

    // ---------------------------------------------------------------- жизненный цикл

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        sp = getSharedPreferences("spin", MODE_PRIVATE);
        dens = getResources().getDisplayMetrics().density;
        loadPrefs();
        addMenu();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence cs = event.getPackageName();
        if (cs == null) return;
        String pkg = cs.toString();
        if (pkg.equals(getPackageName()) || pkg.equals("com.android.systemui")
                || pkg.contains("inputmethod") || pkg.equals("com.samsung.android.game.gametools")) return;
        lastPkg = pkg;
        updateMenuVisibility();
    }

    // кнопка видна везде или только в выбранной игре
    private void updateMenuVisibility() {
        if (menu == null) return;
        boolean show = bindPkg.isEmpty() || bindPkg.equals(lastPkg) || settingsOpen;
        if (show == !menuHidden) return;
        menuHidden = !show;
        if (menuHidden) {
            if (spinning) stopSpin();
            menu.setVisibility(View.INVISIBLE);
            menuLp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        } else {
            menu.setVisibility(View.VISIBLE);
            menuLp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        }
        wm.updateViewLayout(menu, menuLp);
    }

    // делаем кнопки панели ниже, чтобы панель помещалась на экран в горизонтальном режиме
    private void compact(Button b) {
        b.setAllCaps(false);
        b.setTextSize(12);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(dp(8), dp(6), dp(8), dp(6));
    }

    private String resumeName() {
        return autoResume
                ? "Продолжать после других касаний: ВКЛ"
                : "Продолжать после других касаний: ВЫКЛ";
    }

    private String bindName() {
        return bindPkg.isEmpty()
                ? "Кнопка: показывать везде (нажми: только в этой игре)"
                : "Кнопка: только в игре (нажми: показывать везде)";
    }

    @Override public void onInterrupt() { }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        removeAll();
        instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        h.postDelayed(new Runnable() {
            @Override public void run() {
                if (menu == null) return;
                if (settingsOpen) closeSettings();
                spinning = false;
                loadPrefs();
                menuLp.width = menuPx;
                menuLp.height = menuPx;
                menuLp.x = sp.getInt(orient + "mx", dp(16));
                menuLp.y = sp.getInt(orient + "my", dp(16));
                wm.updateViewLayout(menu, menuLp);
                menu.invalidate();
            }
        }, 400);
    }

    private void removeAll() {
        spinning = false;
        try { if (target != null) wm.removeView(target); } catch (Exception ignored) { }
        try { if (panel != null) wm.removeView(panel); } catch (Exception ignored) { }
        try { if (menu != null) wm.removeView(menu); } catch (Exception ignored) { }
        target = null;
        panel = null;
        menu = null;
    }

    // ---------------------------------------------------------------- настройки

    private int dp(float v) {
        return Math.round(v * dens);
    }

    @SuppressWarnings("deprecation")
    private void loadPrefs() {
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        screenW = dm.widthPixels;
        screenH = dm.heightPixels;
        orient = screenW > screenH ? "L" : "P";
        mode = sp.getInt("mode", 0);
        bindPkg = sp.getString("pkg", "");
        autoResume = sp.getBoolean("resume", true);
        resumeDelayMs = sp.getInt("delay", 400);
        speed = sp.getInt("speed", 6);
        radiusPx = sp.getInt("radius", dp(40));
        menuPx = sp.getInt("menu", dp(64));
        cx = sp.getFloat(orient + "cx", screenW * 0.18f);
        cy = sp.getFloat(orient + "cy", screenH * 0.72f);
    }

    // ---------------------------------------------------------------- окна

    private WindowManager.LayoutParams baseLp(int w, int hgt) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                w, hgt,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        if (Build.VERSION.SDK_INT >= 28) {
            p.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        return p;
    }

    private void addMenu() {
        menu = new MenuView();
        menuLp = baseLp(menuPx, menuPx);
        menuLp.x = sp.getInt(orient + "mx", dp(16));
        menuLp.y = sp.getInt(orient + "my", dp(16));
        wm.addView(menu, menuLp);

        menu.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY;
            int startX, startY;
            boolean moved, longDone, stoppedOnDown;
            final Runnable longPress = new Runnable() {
                @Override public void run() {
                    if (!moved && !settingsOpen && !spinning) {
                        longDone = true;
                        openSettings();
                    }
                }
            };

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        startX = menuLp.x;
                        startY = menuLp.y;
                        moved = false;
                        longDone = false;
                        stoppedOnDown = false;
                        if (spinning) {
                            // остановка сразу при касании
                            stoppedOnDown = true;
                            stopSpin();
                        } else {
                            h.postDelayed(longPress, 1000);
                        }
                        return true;

                    case MotionEvent.ACTION_MOVE:
                        float mx = e.getRawX() - downX;
                        float my = e.getRawY() - downY;
                        if (Math.hypot(mx, my) > dp(8)) {
                            moved = true;
                            h.removeCallbacks(longPress);
                        }
                        if (settingsOpen && moved) {
                            menuLp.x = startX + (int) mx;
                            menuLp.y = startY + (int) my;
                            wm.updateViewLayout(menu, menuLp);
                        }
                        return true;

                    case MotionEvent.ACTION_UP:
                        h.removeCallbacks(longPress);
                        if (settingsOpen) {
                            if (moved) saveMenuPos();
                        } else if (!moved && !longDone && !stoppedOnDown) {
                            startSpin();
                        }
                        return true;

                    case MotionEvent.ACTION_CANCEL:
                        h.removeCallbacks(longPress);
                        return true;
                }
                return false;
            }
        });
    }

    private void saveMenuPos() {
        sp.edit().putInt(orient + "mx", menuLp.x).putInt(orient + "my", menuLp.y).apply();
    }

    private void openSettings() {
        if (settingsOpen) return;
        settingsOpen = true;
        menu.invalidate();
        addTarget();
        addPanel();
    }

    private void closeSettings() {
        if (!settingsOpen) return;
        settingsOpen = false;
        sp.edit()
                .putFloat(orient + "cx", cx)
                .putFloat(orient + "cy", cy)
                .putInt("mode", mode)
                .putInt("speed", speed)
                .putInt("radius", radiusPx)
                .putInt("menu", menuPx)
                .putInt("delay", resumeDelayMs)
                .apply();
        saveMenuPos();
        try { if (target != null) wm.removeView(target); } catch (Exception ignored) { }
        try { if (panel != null) wm.removeView(panel); } catch (Exception ignored) { }
        target = null;
        panel = null;
        if (menu != null) menu.invalidate();
        updateMenuVisibility();
    }

    // ---------------------------------------------------------------- зелёный круг

    private int targetSize() {
        return radiusPx * 2 + dp(16);
    }

    private void addTarget() {
        target = new TargetView();
        int size = targetSize();
        targetLp = baseLp(size, size);
        offX = 0;
        offY = 0;
        targetLp.x = (int) (cx - size / 2f);
        targetLp.y = (int) (cy - size / 2f);
        wm.addView(target, targetLp);

        // узнаём реальный сдвиг окна относительно экрана и поправляем
        h.postDelayed(new Runnable() {
            @Override public void run() {
                if (target == null) return;
                int[] l = new int[2];
                target.getLocationOnScreen(l);
                offX = l[0] - targetLp.x;
                offY = l[1] - targetLp.y;
                placeTarget();
            }
        }, 150);

        target.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY;
            int startX, startY;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        startX = targetLp.x;
                        startY = targetLp.y;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        targetLp.x = startX + (int) (e.getRawX() - downX);
                        targetLp.y = startY + (int) (e.getRawY() - downY);
                        cx = targetLp.x + offX + targetLp.width / 2f;
                        cy = targetLp.y + offY + targetLp.height / 2f;
                        wm.updateViewLayout(target, targetLp);
                        return true;
                }
                return true;
            }
        });
    }

    private void placeTarget() {
        if (target == null) return;
        int size = targetSize();
        targetLp.width = size;
        targetLp.height = size;
        targetLp.x = (int) (cx - size / 2f) - offX;
        targetLp.y = (int) (cy - size / 2f) - offY;
        wm.updateViewLayout(target, targetLp);
        target.invalidate();
    }

    // ---------------------------------------------------------------- панель настроек

    private void addPanel() {
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(16), dp(12), dp(16), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF2202028);
        bg.setCornerRadius(dp(16));
        panel.setBackground(bg);

        TextView title = new TextView(this);
        title.setText("Настройки");
        title.setTextColor(Color.WHITE);
        title.setTextSize(18);
        panel.addView(title);

        final Button modeBtn = new Button(this);
        modeBtn.setText(modeName());
        modeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                mode = 1 - mode;
                modeBtn.setText(modeName());
                if (target != null) target.invalidate();
            }
        });
        compact(modeBtn);
        panel.addView(modeBtn);

        final Button bindBtn = new Button(this);
        bindBtn.setText(bindName());
        bindBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (bindPkg.isEmpty()) {
                    if (lastPkg.isEmpty()) {
                        Toast.makeText(SpinService.this,
                                "Сначала открой игру, подожди секунду и зажми Start снова",
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    bindPkg = lastPkg;
                    Toast.makeText(SpinService.this, "Кнопка только в: " + bindPkg,
                            Toast.LENGTH_LONG).show();
                } else {
                    bindPkg = "";
                }
                sp.edit().putString("pkg", bindPkg).apply();
                bindBtn.setText(bindName());
            }
        });
        compact(bindBtn);
        panel.addView(bindBtn);

        final Button resBtn = new Button(this);
        resBtn.setText(resumeName());
        resBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                autoResume = !autoResume;
                sp.edit().putBoolean("resume", autoResume).apply();
                resBtn.setText(resumeName());
            }
        });
        compact(resBtn);
        panel.addView(resBtn);

        addSlider("Пауза после твоего касания, мс", 100, 1500, resumeDelayMs, new IntConsumer() {
            @Override public void accept(int v) { resumeDelayMs = v; }
        });
        addLogSlider("Скорость (в секунду)", speed, new IntConsumer() {
            @Override public void accept(int v) { speed = v; }
        });
        addSlider("Размер круга / длина стрелки, dp", 1, 120, Math.round(radiusPx / dens), new IntConsumer() {
            @Override public void accept(int v) {
                radiusPx = dp(v);
                placeTarget();
            }
        });
        addSlider("Размер кнопки Start, dp", 40, 120, Math.round(menuPx / dens), new IntConsumer() {
            @Override public void accept(int v) {
                menuPx = dp(v);
                menuLp.width = menuPx;
                menuLp.height = menuPx;
                wm.updateViewLayout(menu, menuLp);
                menu.invalidate();
            }
        });

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(8), 0, 0);

        Button done = new Button(this);
        done.setText("Готово");
        done.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { closeSettings(); }
        });
        row.addView(done, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button off = new Button(this);
        off.setText("Выключить");
        off.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                closeSettings();
                Toast.makeText(SpinService.this,
                        "Служба выключена. Включить: Настройки > Специальные возможности",
                        Toast.LENGTH_LONG).show();
                disableSelf();
            }
        });
        row.addView(off, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        panel.addView(row);

        int w = Math.min(dp(320), screenW - dp(24));
        WindowManager.LayoutParams lp = baseLp(w, WindowManager.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.x = 0;
        lp.y = dp(12);
        wm.addView(panel, lp);
    }

    private String modeName() {
        return mode == 0 ? "Режим: Круг (нажми, чтобы сменить)" : "Режим: Стрелка вправо-влево (нажми, чтобы сменить)";
    }

    // ползунок 1..1000 с логарифмической шкалой: малые значения настраиваются точно
    private void addLogSlider(final String label, int value, final IntConsumer onChange) {
        final TextView t = new TextView(this);
        t.setTextColor(0xFFDDDDDD);
        t.setTextSize(14);
        t.setPadding(0, dp(8), 0, 0);
        t.setText(label + ": " + value);
        panel.addView(t);

        SeekBar s = new SeekBar(this);
        s.setMax(100);
        s.setProgress((int) Math.round(100.0 * Math.log(Math.max(1, value)) / Math.log(1000.0)));
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                int v = (int) Math.round(Math.pow(1000.0, p / 100.0));
                v = Math.max(1, Math.min(1000, v));
                t.setText(label + ": " + v);
                if (fromUser) onChange.accept(v);
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) { }
        });
        panel.addView(s);
    }

    private void addSlider(String label, final int min, int max, int value, final IntConsumer onChange) {
        final TextView t = new TextView(this);
        t.setTextColor(0xFFDDDDDD);
        t.setTextSize(14);
        t.setPadding(0, dp(8), 0, 0);
        t.setText(label + ": " + value);
        panel.addView(t);

        SeekBar s = new SeekBar(this);
        s.setMax(max - min);
        s.setProgress(value - min);
        final String lbl = label;
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                int v = p + min;
                t.setText(lbl + ": " + v);
                if (fromUser) onChange.accept(v);
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) { }
        });
        panel.addView(s);
    }

    // ---------------------------------------------------------------- вращение

    private float gx, gy;   // центр круга на время вращения (в пределах экрана)
    private float gr;       // радиус на время вращения
    private int gRevs;      // оборотов в одном куске
    private long gMs;       // длительность одного куска

    private void startSpin() {
        if (spinning || busy || settingsOpen) return;
        spinning = true;
        busy = true;
        restarts = 0;
        menu.invalidate();
        launchSpin();
    }

    // автовозобновление: Android отменяет наше касание, когда ты трогаешь экран сам
    private boolean autoResume = true;
    private int resumeDelayMs = 400;  // пауза после отмены жеста
    private boolean waiting = false;  // ждём перед повторным запуском
    private int restarts = 0;         // неудачные отправки подряд
    private final Runnable resumeRun = new Runnable() {
        @Override public void run() {
            waiting = false;
            if (!spinning) {
                busy = false;
                if (menu != null) menu.invalidate();
                return;
            }
            launchSpin();
        }
    };

    // отмена из-за твоего касания не ограничена по количеству:
    // в бою экран трогают постоянно, и лимит навсегда останавливал вращение
    private void scheduleResume() {
        if (spinning && autoResume && restarts < 300) {
            h.removeCallbacks(resumeRun);
            waiting = true;
            h.postDelayed(resumeRun, resumeDelayMs);
        } else {
            spinning = false;
            busy = false;
            if (menu != null) menu.invalidate();
        }
    }

    private void launchSpin() {
        gr = radiusPx;
        gx = Math.max(gr + 2, Math.min(screenW - gr - 2, cx));
        gy = Math.max(gr + 2, Math.min(screenH - gr - 2, cy));
        gRevs = Math.max(1, Math.round(speed / 2f));
        gMs = Math.max(50L, Math.round(gRevs * 1000.0 / speed));

        // палец касается центра джойстика, уходит на край круга и начинает кружить
        Path p = new Path();
        p.moveTo(gx, gy);
        p.lineTo(gx + gr, gy);
        appendCircles(p);
        dispatchStroke(new GestureDescription.StrokeDescription(p, 0, gMs + 60, true), false);
    }

    private void stopSpin() {
        // сама остановка произойдёт, когда закончится текущий кусок (меньше секунды)
        spinning = false;
        if (waiting) {
            // идёт пауза, жеста сейчас нет: освобождаемся сразу
            h.removeCallbacks(resumeRun);
            waiting = false;
            busy = false;
        }
        if (menu != null) menu.invalidate();
    }

    private void appendCircles(Path p) {
        if (mode == 1) {
            // стрелка: влево, потом вправо; кусок заканчивается в той же точке, что и круг
            for (int r = 0; r < gRevs; r++) {
                p.lineTo(gx - gr, gy);
                p.lineTo(gx + gr, gy);
            }
            return;
        }
        // при очень высокой скорости берём меньше точек на оборот, чтобы путь не был огромным
        final int steps = Math.max(4, Math.min(24, 3000 / Math.max(1, gRevs)));
        for (int r = 0; r < gRevs; r++) {
            for (int i = 1; i <= steps; i++) {
                double a = 2 * Math.PI * (i % steps) / steps;
                p.lineTo(gx + (float) (gr * Math.cos(a)), gy + (float) (gr * Math.sin(a)));
            }
        }
    }

    private void dispatchStroke(final GestureDescription.StrokeDescription s, final boolean last) {
        GestureDescription g = new GestureDescription.Builder().addStroke(s).build();
        boolean ok = dispatchGesture(g, new GestureResultCallback() {
            @Override public void onCompleted(GestureDescription d) {
                restarts = 0;
                if (last) {
                    busy = false;
                } else if (spinning) {
                    Path p = new Path();
                    p.moveTo(gx + gr, gy);
                    appendCircles(p);
                    dispatchStroke(s.continueStroke(p, 0, gMs, true), false);
                } else {
                    // отпускаем палец
                    Path p = new Path();
                    p.moveTo(gx + gr, gy);
                    dispatchStroke(s.continueStroke(p, 0, 20, false), true);
                }
            }

            @Override public void onCancelled(GestureDescription d) {
                if (last) {
                    busy = false;
                } else {
                    scheduleResume();
                }
            }
        }, h);
        if (!ok) {
            if (restarts == 0) {
                Toast.makeText(this, "Не удалось отправить касание", Toast.LENGTH_SHORT).show();
            }
            restarts++;
            scheduleResume();
        }
    }

    // ---------------------------------------------------------------- виды

    private class MenuView extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);

        MenuView() {
            super(SpinService.this);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(dp(2));
            text.setColor(Color.WHITE);
            text.setTextAlign(Paint.Align.CENTER);
            text.setFakeBoldText(true);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth();
            float hh = getHeight();
            float r = Math.min(w, hh) / 2f;
            fill.setColor(spinning ? 0xDD2E9E4F : 0xCC3A2330);
            c.drawCircle(w / 2f, hh / 2f, r - dp(2), fill);
            ring.setColor(settingsOpen ? 0xFFFFD84D : 0x66FFFFFF);
            c.drawCircle(w / 2f, hh / 2f, r - dp(2), ring);
            text.setTextSize(r * 0.5f);
            float y = hh / 2f - (text.descent() + text.ascent()) / 2f;
            c.drawText(spinning ? "Stop" : "Start", w / 2f, y, text);
        }
    }

    private class TargetView extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);

        TargetView() {
            super(SpinService.this);
            fill.setColor(0x3300FF55);
            line.setColor(0xFF39E05B);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(dp(3));
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth();
            float hh = getHeight();
            float mx = w / 2f;
            float my = hh / 2f;
            float r = Math.min(w, hh) / 2f - dp(8);
            if (mode == 1) {
                // двойная стрелка влево-вправо
                float head = Math.min(r * 0.4f, dp(16));
                c.drawLine(mx - r, my, mx + r, my, line);
                c.drawLine(mx - r, my, mx - r + head, my - head, line);
                c.drawLine(mx - r, my, mx - r + head, my + head, line);
                c.drawLine(mx + r, my, mx + r - head, my - head, line);
                c.drawLine(mx + r, my, mx + r - head, my + head, line);
                c.drawLine(mx, my - dp(8), mx, my + dp(8), line);
                return;
            }
            c.drawCircle(mx, my, r, fill);
            c.drawCircle(mx, my, r, line);
            float k = Math.min(r * 0.5f, dp(14));
            c.drawLine(mx - k, my, mx + k, my, line);
            c.drawLine(mx, my - k, mx, my + k, line);
        }
    }
}
