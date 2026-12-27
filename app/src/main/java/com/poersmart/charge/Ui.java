package com.poersmart.charge;

import android.app.Activity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.ScrollView;

/** 页面通用的系统栏适配：Android 15+ 强制 edge-to-edge，内容需要按系统栏与输入法内边距留白。 */
final class Ui {
    private Ui() {}

    static void applyLightSystemBars(Activity activity) {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                Api30.lightBars(activity.getWindow());
            } else if (android.os.Build.VERSION.SDK_INT >= 23) {
                View decor = activity.getWindow().getDecorView();
                decor.setSystemUiVisibility(decor.getSystemUiVisibility() | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
            }
        } catch (RuntimeException ignored) {}
    }

    static void applyEdgeToEdgeInsets(final ScrollView scroll) {
        scroll.setClipToPadding(false);
        scroll.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    Api30.applyPadding(v, insets);
                } else {
                    v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                            insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
                }
                return insets;
            }
        });
        scroll.requestApplyInsets();
    }

    /** Android 11+ 才存在的 WindowInsets / Insets API 放在内部类里，避免低版本设备加载校验问题。 */
    private static final class Api30 {
        static void applyPadding(View view, WindowInsets insets) {
            android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
        }

        static void lightBars(Window window) {
            WindowInsetsController controller = window.getInsetsController();
            if (controller == null) return;
            controller.setSystemBarsAppearance(
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        }
    }
}
