package com.example.weekly.domain;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.inject.Inject;

/**
 * Orquestador de la proyección de semana.
 * Coordina el repositorio (puerto) con el motor de proyección (dominio).
 */
public class ProjectWeekUseCase {
    private final TaskRepository repository;
    private final SpleetEngine engine;
    private final CollisionDetector collisionDetector = new CollisionDetector();
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm");
    private static final Locale SPANISH_LOCALE = new Locale("es", "ES");

    @Inject
    public ProjectWeekUseCase(TaskRepository repository, SpleetEngine engine) {
        this.repository = repository;
        this.engine = engine;
    }

    /**
     * Proyecta una semana basándose en una lista de SpleetTasks (Semana Ideal).
     * @param template Lista de plantillas base.
     * @param startMonday El lunes de la semana donde se quiere proyectar.
     * @return Objeto con las tareas guardadas y la información de las que saltaron por colisión.
     */
    public ProjectionResult executeSpleet(List<SpleetTask> template, LocalDate startMonday) {
        List<Task> potentialTasks = engine.projectSpleetToWeek(template, startMonday);
        if (potentialTasks.isEmpty()) {
            return new ProjectionResult(new ArrayList<>(), new ArrayList<>());
        }

        // Una sola consulta para toda la semana destino en lugar de N consultas por tarea
        List<Task> existingWeekTasks = repository.findTasksBetweenDates(startMonday, startMonday.plusDays(6));
        Map<LocalDate, List<TimeSlot>> slotsByDate = new HashMap<>();
        for (Task existing : existingWeekTasks) {
            if (existing.getDeadline() != null && existing.isHasTimeBlock()) {
                LocalDate date = existing.getDeadline().toLocalDate();
                slotsByDate.computeIfAbsent(date, k -> new ArrayList<>()).add(existing);
            }
        }

        List<Task> toSave = new ArrayList<>();
        List<String> skippedInfo = new ArrayList<>();

        for (Task projected : potentialTasks) {
            LocalDate date = projected.getDeadline().toLocalDate();
            List<TimeSlot> daySlots = slotsByDate.computeIfAbsent(date, k -> new ArrayList<>());

            if (projected.isHasTimeBlock()) {
                if (collisionDetector.hasCollision(projected.getStartTime(), projected.getEndTime(), daySlots)) {
                    String dayName = date.getDayOfWeek().getDisplayName(TextStyle.FULL, SPANISH_LOCALE);
                    dayName = dayName.substring(0, 1).toUpperCase() + dayName.substring(1);
                    String info = String.format("%s (%s %s - %s)",
                            projected.getTitle(),
                            dayName,
                            projected.getStartTime().format(TIME_FORMATTER),
                            projected.getEndTime().format(TIME_FORMATTER));
                    skippedInfo.add(info);
                    continue; // Saltar esta tarea si hay colisión
                }
                daySlots.add(projected);
            }
            toSave.add(projected);
        }

        List<Task> saved = toSave.isEmpty() ? new ArrayList<>() : repository.saveAll(toSave);
        return new ProjectionResult(saved, skippedInfo);
    }

    public static class ProjectionResult {
        public final List<Task> savedTasks;
        public final List<String> skippedTitles;

        public ProjectionResult(List<Task> savedTasks, List<String> skippedTitles) {
            this.savedTasks = savedTasks;
            this.skippedTitles = skippedTitles;
        }
    }

    /**
     * Elimina una lista de tareas en un único lote (usado para la acción Deshacer).
     */
    public void undoProjection(List<Task> tasks) {
        if (tasks == null || tasks.isEmpty()) return;
        List<Long> ids = new ArrayList<>(tasks.size());
        for (Task task : tasks) {
            if (task.id != null) {
                ids.add(task.id);
            }
        }
        if (!ids.isEmpty()) {
            repository.deleteAllByIds(ids);
        }
    }
}
