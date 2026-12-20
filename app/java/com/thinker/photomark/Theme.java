package com.thinker.photomark;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

/**
 * 主题：深色 / 浅色 / 跟随系统。
 * 界面配色统一从这里取，避免各页面写死颜色。
 */
public class Theme {

    public static final int MODE_SYSTEM = 0, MODE_DARK = 1, MODE_LIGHT = 2;

    public static boolean dark = true;

    /** 页面底色 */
    public static int BG;
    /** 更深的底（状态条、顶栏） */
    public static int BG_DEEP;
    /** 悬浮条（底部工具条、筛选栏） */
    public static int BAR;
    /** 卡片 */
    public static int CARD;
    /** 次级块（分段按钮未选中、输入框） */
    public static int CARD2;
    /** 主文字 */
    public static int TEXT;
    /** 次要文字 */
    public static int TEXT2;
    /** 提示文字 */
    public static int HINT;
    public static int HINT2;
    /** 更亮的次级文字（浅色主题里是更深的灰） */
    public static int TEXT3;
    /** 主题强调色（天青），浅色下加深保证对比 */
    public static int ACCENT;
    public static int ACCENT_SOFT;
    public static int ACCENT_FILL;
    public static int ACCENT_INK;
    /** 危险色 */
    public static int DANGER;
    public static int WARN;
    /** 描边 */
    public static int STROKE;
    public static int STROKE_SOFT;
    /** 开关关闭态 */
    public static int TOGGLE_OFF;
    /** 提示条底色 */
    public static int TOAST_BG;
    /** 纯白 / 纯黑 */
    public static int WHITE = 0xFFFFFFFF;

    private static boolean inited;

    private static void afNav(android.app.Activity a) {
        try {
            a.getWindow().setNavigationBarColor(BG);           // 底部导航条跟着页面底色
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                android.view.View dv = a.getWindow().getDecorView();
                int f = dv.getSystemUiVisibility();
                if (dark) f &= ~android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                else f |= android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                dv.setSystemUiVisibility(f);
            }
        } catch (Exception ignored) { }
    }

    public static int mode(Context c) {
        return c.getSharedPreferences("pm", Context.MODE_PRIVATE).getInt("theme", MODE_SYSTEM);
    }

    public static void setMode(Context c, int m) {
        SharedPreferences sp = c.getSharedPreferences("pm", Context.MODE_PRIVATE);
        sp.edit().putInt("theme", m).apply();
        apply(c);
    }

    public static String modeName(Context c) {
        switch (mode(c)) {
            case MODE_LIGHT: return "浅色主题";
            case MODE_DARK: return "深色主题";
            default: return "跟随系统";
        }
    }

    public static void apply(Context c) {
        int m = mode(c);
        boolean sysDark = (c.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        dark = m == MODE_SYSTEM ? sysDark : m == MODE_DARK;
        if (dark) {
            BG = 0xFF0C0F14;
            BG_DEEP = 0xFF070A0D;
            BAR = 0xE6070A0D;
            CARD = 0xFF12171E;
            CARD2 = 0xFF1B222B;
            TEXT = 0xFFF2F6F9;
            TEXT2 = 0xFF8A97A3;
            HINT = 0xFF7A8794;
            HINT2 = 0xFF54626F;
            TEXT3 = 0xFFC6D2DC;
            ACCENT = 0xFF38C6F4;
            ACCENT_SOFT = 0x2638C6F4;
            ACCENT_FILL = 0x0D38C6F4;
            ACCENT_INK = 0xFF04202B;
            DANGER = 0xFFFF5D5D;
            WARN = 0xFFFF9F43;
            STROKE = 0x1AFFFFFF;
            STROKE_SOFT = 0x14FFFFFF;
            TOGGLE_OFF = 0xFF2A323C;
            TOAST_BG = 0xF0161B22;
        } else {
            BG = 0xFFF3F5F8;
            BG_DEEP = 0xFFE9EDF2;
            BAR = 0xF2FFFFFF;
            CARD = 0xFFFFFFFF;
            CARD2 = 0xFFEDF1F5;
            TEXT = 0xFF14191F;
            TEXT2 = 0xFF5E6B77;
            HINT = 0xFF77838F;
            HINT2 = 0xFF98A2AC;
            TEXT3 = 0xFF3B464F;
            ACCENT = 0xFF0E93C6;
            ACCENT_SOFT = 0x1F0E93C6;
            ACCENT_FILL = 0x140E93C6;
            ACCENT_INK = 0xFFFFFFFF;
            DANGER = 0xFFE23B3B;
            WARN = 0xFFD97A16;
            STROKE = 0x14202832;
            STROKE_SOFT = 0x0F202832;
            TOGGLE_OFF = 0xFFCBD4DD;
            TOAST_BG = 0xF5FFFFFF;
        }
        inited = true;

        // 状态栏跟着主题走（浅色主题下用深色图标）
        if (c instanceof android.app.Activity) {
            android.app.Activity a = (android.app.Activity) c;
            try {
                a.getWindow().setStatusBarColor(BG);
                if (android.os.Build.VERSION.SDK_INT >= 21) afNav(a);
                android.view.View v = a.getWindow().getDecorView();
                int f = v.getSystemUiVisibility();
                if (!dark) f |= android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                else f &= ~android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                v.setSystemUiVisibility(f);
            } catch (Exception ignored) { }
        }
    }
}
