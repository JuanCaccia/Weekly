package com.example.weekly.domain;

import java.time.LocalTime;
import java.util.List;

public class CollisionDetector {

    /**
     * Convierte una hora de inicio a minutos desde medianoche [0, 1439].
     */
    private static int toStartMinutes(LocalTime time) {
        return time.getHour() * 60 + time.getMinute();
    }

    /**
     * Convierte una hora de fin a minutos desde medianoche.
     * Siguiendo la regla de medianoche (00:00 = fin del día), LocalTime.MIDNIGHT se trata como 1440.
     */
    private static int toEndMinutes(LocalTime time) {
        return time.equals(LocalTime.MIDNIGHT) ? 1440 : (time.getHour() * 60 + time.getMinute());
    }

    /**
     * Verifica si una nueva tarea con bloque de tiempo colisiona con 
     * eventos o tareas existentes en el mismo día.
     */
    public boolean hasCollision(LocalTime newStart, LocalTime newEnd, List<TimeSlot> existingSlots) {
        if (newStart == null || newEnd == null || existingSlots == null || existingSlots.isEmpty()) {
            return false;
        }

        int newStartMin = toStartMinutes(newStart);
        int newEndMin = toEndMinutes(newEnd);

        for (TimeSlot slot : existingSlots) {
            LocalTime slotStart = slot.getStartTime();
            LocalTime slotEnd = slot.getEndTime();

            // Solo verificamos colisión si ambos tienen bloque de tiempo
            if (slotStart != null && slotEnd != null) {
                int slotStartMin = toStartMinutes(slotStart);
                int slotEndMin = toEndMinutes(slotEnd);

                // Regla de traslape: (StartA < EndB) AND (EndA > StartB)
                if (newStartMin < slotEndMin && newEndMin > slotStartMin) {
                    return true; // Hay colisión
                }
            }
        }
        return false;
    }

    /**
     * Valida la integridad de una tarea según las reglas de Weekly.
     */
    public void validateTask(Task task) throws IllegalArgumentException {
        if (task.isHasTimeBlock()) {
            if (task.getStartTime() == null || task.getEndTime() == null) {
                throw new IllegalArgumentException("Las tareas con bloque de tiempo deben tener hora de inicio y fin.");
            }
            if (toStartMinutes(task.getStartTime()) >= toEndMinutes(task.getEndTime())) {
                throw new IllegalArgumentException("La hora de inicio debe ser anterior a la de fin.");
            }
        }
    }
}
