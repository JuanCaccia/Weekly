package com.example.weekly.domain.utils;

import java.time.LocalTime;

/**
 * Utilidades para la conversión entre coordenadas de la grilla y tiempo.
 */
public class TimeGridUtils {

    /**
     * Calcula un LocalTime seguro a partir de una posición Y y el alto total de la grilla.
     * Garantiza que el tiempo resultante esté en el rango [00:00, 23:59].
     *
     * @param y           Posición vertical en píxeles.
     * @param totalHeight Alto total de la grilla de tiempo.
     * @param startHour   Hora de inicio de la grilla (ej. 0).
     * @param endHour     Hora de fin de la grilla (ej. 24).
     * @return LocalTime validado y acotado.
     */
    public static LocalTime calculateSafeTime(float y, float totalHeight, int startHour, int endHour) {
        if (totalHeight <= 0) return LocalTime.of(Math.min(Math.max(startHour, 0), 23), 0);

        // Clamping estricto de la posición Y para no exceder los límites físicos de la grilla
        float clampedY = Math.max(0, Math.min(y, totalHeight - 1));
        
        int hourRange = endHour - startHour;
        if (hourRange <= 0) hourRange = 24;

        // Cálculo proporcional directo en minutos para evitar errores de redondeo por hora
        double ratio = (double) clampedY / (double) totalHeight;
        int totalMinutesInRange = hourRange * 60;
        int minutesFromStart = (int) (ratio * (double) totalMinutesInRange);
        
        int absoluteMinutes = (startHour * 60) + minutesFromStart;
        
        // Clamping final para el rango de LocalTime [00:00, 24:00]
        // Representamos 24:00 como LocalTime.MIDNIGHT (00:00) para compatibilidad,
        // pero lo detectamos como el final del día en los cálculos de duración.
        if (absoluteMinutes >= 1440) return LocalTime.MIDNIGHT;
        
        int safeMinutes = Math.max(0, absoluteMinutes);
        return LocalTime.of(safeMinutes / 60, safeMinutes % 60);
    }

    /**
     * Ajusta una hora de fin para que no exceda la medianoche si pertenece al mismo día,
     * o la acota al máximo permitido (00:00 del día siguiente).
     */
    public static LocalTime clampEndTime(LocalTime start, int durationMinutes) {
        try {
            int startTotalMinutes = start.getHour() * 60 + start.getMinute();
            int endTotalMinutes = startTotalMinutes + durationMinutes;

            // Si excede el día (1440 minutos), clampear a 00:00 (MIDNIGHT)
            if (endTotalMinutes >= 1440) {
                return LocalTime.MIDNIGHT;
            }

            return LocalTime.of(endTotalMinutes / 60, endTotalMinutes % 60);
        } catch (Exception e) {
            return LocalTime.MIDNIGHT;
        }
    }
}
