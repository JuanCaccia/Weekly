package com.example.weekly.domain;

import static org.junit.Assert.*;

import org.junit.Before;
import org.junit.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

public class SpleetEngineTest {

    private SpleetEngine engine;

    @Before
    public void setUp() {
        engine = new SpleetEngine();
    }

    @Test
    public void testProjectNextWeekFromTemplate() {
        // GIVEN: Una plantilla con una tarea el lunes (día 1) y otra el miércoles (día 3)
        WeekTemplate template = new WeekTemplate(1L, "Semana de Prueba");
        
        Task taskLunes = new Task();
        taskLunes.setTitle("Gym Lunes");
        taskLunes.setDayOfWeek(1); // Lunes
        taskLunes.setTemplate(true);
        taskLunes.setDeadline(LocalDateTime.of(LocalDate.now(), LocalTime.of(8, 0)));
        
        Task taskMiercoles = new Task();
        taskMiercoles.setTitle("Leer Miércoles");
        taskMiercoles.setDayOfWeek(3); // Miércoles
        taskMiercoles.setTemplate(true);
        taskMiercoles.setDeadline(LocalDateTime.of(LocalDate.now(), LocalTime.of(18, 0)));
        
        template.addTaskToTemplate(taskLunes);
        template.addTaskToTemplate(taskMiercoles);

        // Referencia: Un Jueves 14 de Marzo
        LocalDate referenceDate = LocalDate.of(2024, 3, 14);
        // El próximo lunes debería ser el 18 de Marzo

        // WHEN: Proyectamos
        List<Task> result = engine.projectNextWeek(template, referenceDate);

        // THEN:
        assertEquals(2, result.size());
        
        // Validar Lunes (18 de Marzo)
        Task projectedLunes = findByTitle(result, "Gym Lunes");
        assertNotNull(projectedLunes);
        assertEquals(LocalDate.of(2024, 3, 18), projectedLunes.getDeadline().toLocalDate());
        assertFalse(projectedLunes.isTemplate());
        assertNull(projectedLunes.id);

        // Validar Miércoles (20 de Marzo)
        Task projectedMiercoles = findByTitle(result, "Leer Miércoles");
        assertNotNull(projectedMiercoles);
        assertEquals(LocalDate.of(2024, 3, 20), projectedMiercoles.getDeadline().toLocalDate());
    }

    @Test
    public void testProjectSpleetToWeek() {
        // GIVEN: Una plantilla Spleet con tarea el martes (día 2) con bloque horario
        LocalDate targetMonday = LocalDate.of(2024, 3, 18);

        SpleetTask spleetTask = new SpleetTask();
        spleetTask.id = 99L;
        spleetTask.title = "Tarea Real";
        spleetTask.dayOfWeek = 2; // Martes
        spleetTask.hasTimeBlock = true;
        spleetTask.startTime = LocalTime.of(10, 0);
        spleetTask.endTime = LocalTime.of(11, 0);
        spleetTask.priority = Priority.HIGH;

        List<SpleetTask> template = new ArrayList<>();
        template.add(spleetTask);

        // WHEN: Proyectamos el Spleet a la semana objetivo
        List<Task> result = engine.projectSpleetToWeek(template, targetMonday);

        // THEN:
        assertEquals(1, result.size());
        Task projected = result.get(0);

        // Debe ser el martes de la semana objetivo (19 de Marzo)
        assertEquals(LocalDate.of(2024, 3, 19), projected.getDeadline().toLocalDate());
        assertEquals(LocalTime.of(10, 0), projected.getDeadline().toLocalTime());
        assertEquals(Priority.HIGH, projected.getPriority());

        // Debe estar LIMPIA
        assertNull(projected.id);
        assertFalse(projected.isCompletada());
        assertFalse(projected.isTemplate());
    }

    private Task findByTitle(List<Task> tasks, String title) {
        for (Task t : tasks) {
            if (t.getTitle().equals(title)) return t;
        }
        return null;
    }
}
