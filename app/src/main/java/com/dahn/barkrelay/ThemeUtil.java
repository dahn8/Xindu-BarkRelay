package com.dahn.barkrelay;

import android.app.Activity;
import android.content.res.Configuration;

/**
 * 主题选择集中在这里，三个界面共用。
 * 明暗 × 八个色系 = 十六个样式，每个样式只覆盖主色三项，其余颜色仍来自父主题。
 */
final class ThemeUtil {

    private ThemeUtil() {
    }

    static boolean isDark(Activity activity) {
        String mode = Config.themeMode(activity);
        if (Config.THEME_DARK.equals(mode)) {
            return true;
        }
        if (Config.THEME_LIGHT.equals(mode)) {
            return false;
        }
        int uiMode = activity.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        return uiMode == Configuration.UI_MODE_NIGHT_YES;
    }

    static void apply(Activity activity) {
        boolean dark = isDark(activity);
        String color = Config.themeColor(activity);
        int style;
        if (Config.COLOR_SKY.equals(color)) {
            style = dark ? R.style.AppTheme_Dark_Sky : R.style.AppTheme_Sky;
        } else if (Config.COLOR_INDIGO.equals(color)) {
            style = dark ? R.style.AppTheme_Dark_Indigo : R.style.AppTheme_Indigo;
        } else if (Config.COLOR_VIOLET.equals(color)) {
            style = dark ? R.style.AppTheme_Dark_Violet : R.style.AppTheme_Violet;
        } else if (Config.COLOR_ROSE.equals(color)) {
            style = dark ? R.style.AppTheme_Dark_Rose : R.style.AppTheme_Rose;
        } else if (Config.COLOR_CORAL.equals(color)) {
            style = dark ? R.style.AppTheme_Dark_Coral : R.style.AppTheme_Coral;
        } else if (Config.COLOR_AMBER.equals(color)) {
            style = dark ? R.style.AppTheme_Dark_Amber : R.style.AppTheme_Amber;
        } else if (Config.COLOR_GRAPHITE.equals(color)) {
            style = dark ? R.style.AppTheme_Dark_Graphite : R.style.AppTheme_Graphite;
        } else {
            style = dark ? R.style.AppTheme_Dark : R.style.AppTheme;
        }
        activity.setTheme(style);
    }
}
