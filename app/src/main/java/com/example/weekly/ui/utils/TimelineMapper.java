package com.example.weekly.ui.utils;

import android.content.Context;
import android.util.TypedValue;

import java.time.LocalTime;
import java.time.temporal.ChronoUnit;

public class TimelineMapper {
    public static final int HOUR_HEIGHT_DP = 100;

    public static int getTopMarginPx(LocalTime time, float startHour, Context context) {
        if (time == null) return 0;
        
        // Calcular minutos desde la medianoche para ambos
        int timeMinutes = time.getHour() * 60 + time.getMinute();
        float startMinutes = startHour * 60;
        
        float diffMinutes = timeMinutes - startMinutes;
        
        // Si el tiempo es anterior al inicio de la grilla (ej. tarea que empieza a las 00:30 en grilla que empieza a las 08:00)
        // lo clampeamos a 0 para que no desaparezca hacia arriba con margen negativo.
        if (diffMinutes < 0) diffMinutes = 0;
        
        float dpValue = (diffMinutes / 60f) * HOUR_HEIGHT_DP;
        return dpToPx(dpValue, context);
    }

    public static int getHeightPx(LocalTime start, LocalTime end, Context context) {
        if (start == null || end == null) return dpToPx(60, context);
        
        long durationMinutes;
        if (end.isBefore(start) || end.equals(LocalTime.MIDNIGHT)) {
            // Tarea que termina en medianoche o cruza al día siguiente
            // Para la vista de HOY, solo mostramos hasta el final del día (23:59:59 / 24:00)
            durationMinutes = ChronoUnit.MINUTES.between(start, LocalTime.of(23, 59)) + 1;
        } else {
            durationMinutes = ChronoUnit.MINUTES.between(start, end);
        }
        
        return getHeightPx(durationMinutes, context);
    }

    public static int getHeightPx(long durationMinutes, Context context) {
        // Garantizar que la altura sea válida y razonable (mínimo 15 min, máximo 24h)
        durationMinutes = Math.max(15, Math.min(1440, durationMinutes));

        float dpValue = (durationMinutes / 60f) * HOUR_HEIGHT_DP;
        return dpToPx(dpValue, context);
    }

    public static int dpToPx(float dp, Context context) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                dp,
                context.getResources().getDisplayMetrics()
        );
    }
}
