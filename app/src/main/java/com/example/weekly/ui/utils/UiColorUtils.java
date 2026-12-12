package com.example.weekly.ui.utils;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.util.TypedValue;

import androidx.annotation.AttrRes;
import androidx.annotation.ColorInt;
import androidx.annotation.ColorRes;
import androidx.core.content.ContextCompat;

import com.example.weekly.R;
import com.example.weekly.domain.HeatmapService;
import com.example.weekly.domain.Priority;

/**
 * Utilidades centralizadas de resolución de colores y tokens de tema para toda la capa UI.
 */
public final class UiColorUtils {

    private UiColorUtils() {}

    public static boolean isDarkMode(Context context) {
        return (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    @ColorInt
    public static int getThemeColor(Context context, @AttrRes int attr) {
        TypedValue typedValue = new TypedValue();
        if (context.getTheme().resolveAttribute(attr, typedValue, true)) {
            return typedValue.data;
        }
        return isDarkMode(context) ? Color.WHITE : Color.BLACK;
    }

    @ColorInt
    public static int getPriorityColor(Context context, Priority priority) {
        if (priority == null) {
            return getNeutralEventColor(context);
        }
        int colorRes;
        switch (priority) {
            case HIGH:
                colorRes = R.color.priority_high;
                break;
            case MEDIUM:
                colorRes = R.color.priority_medium;
                break;
            default:
                colorRes = R.color.priority_low;
                break;
        }
        return ContextCompat.getColor(context, colorRes);
    }

    @ColorInt
    public static int getOccupancyPriorityColor(Context context, Priority priority) {
        if (priority == null) {
            return getNeutralEventColor(context);
        }
        int colorRes;
        switch (priority) {
            case HIGH:
                colorRes = R.color.occupancy_very_high;
                break;
            case MEDIUM:
                colorRes = R.color.occupancy_high;
                break;
            default:
                colorRes = R.color.occupancy_low;
                break;
        }
        return ContextCompat.getColor(context, colorRes);
    }

    @ColorInt
    public static int getDensityColor(Context context, HeatmapService.DensityLevel level) {
        if (level == null) {
            return getThemeColor(context, com.google.android.material.R.attr.colorSurface);
        }
        int colorRes;
        switch (level) {
            case BAJA:
                colorRes = R.color.priority_low;
                break;
            case MEDIA:
                colorRes = R.color.priority_medium;
                break;
            case ALTA:
            case MUY_ALTA:
                colorRes = R.color.priority_high;
                break;
            case NULA:
            default:
                return isDarkMode(context)
                        ? ContextCompat.getColor(context, R.color.background_dark)
                        : ContextCompat.getColor(context, R.color.md_theme_light_surface);
        }
        return ContextCompat.getColor(context, colorRes);
    }

    @ColorInt
    public static int getImportantColor(Context context, String colorName) {
        return getImportantColor(context, colorName, R.color.primary);
    }

    @ColorInt
    public static int getImportantColor(Context context, String colorName, @ColorRes int fallbackRes) {
        if (colorName == null) {
            return ContextCompat.getColor(context, fallbackRes);
        }
        int colorRes;
        switch (colorName) {
            case "lavender":
                colorRes = R.color.cat_lavender;
                break;
            case "blue":
                colorRes = R.color.cat_blue;
                break;
            case "cyan":
                colorRes = R.color.cat_cyan;
                break;
            case "mint":
                colorRes = R.color.cat_mint;
                break;
            case "green":
                colorRes = R.color.cat_green;
                break;
            case "yellow":
                colorRes = R.color.cat_yellow;
                break;
            case "orange":
                colorRes = R.color.cat_orange;
                break;
            case "pink":
                colorRes = R.color.cat_pink;
                break;
            case "rose":
                colorRes = R.color.cat_rose;
                break;
            default:
                colorRes = fallbackRes;
                break;
        }
        return ContextCompat.getColor(context, colorRes);
    }

    @ColorInt
    public static int getNeutralEventColor(Context context) {
        return ContextCompat.getColor(context, R.color.outline);
    }
}
