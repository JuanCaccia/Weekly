package com.example.weekly.domain;

import static org.junit.Assert.*;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import org.junit.Before;
import org.junit.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

public class ProjectWeekUseCaseTest {

    private FakeTaskRepository repository;
    private ProjectWeekUseCase useCase;

    @Before
    public void setUp() {
        repository = new FakeTaskRepository();
        useCase = new ProjectWeekUseCase(repository, new SpleetEngine());
    }

    @Test
    public void testExecuteSpleetUsesSingleRangeQueryAndBatchSaveAndDetectsCollisions() {
        LocalDate monday = LocalDate.of(2026, 5, 4);

        // Tarea existente el lunes 09:00-10:00
        Task existing = new Task();
        existing.setTitle("Reunión previa");
        existing.setDeadline(LocalDateTime.of(monday, LocalTime.of(9, 0)));
        existing.setHasTimeBlock(true);
        existing.setStartTime(LocalTime.of(9, 0));
        existing.setEndTime(LocalTime.of(10, 0));
        repository.save(existing);

        List<SpleetTask> template = new ArrayList<>();
        // 1. Colisiona con existente (09:30-10:30 lunes)
        template.add(spleetTask("Colisión existente", 1, true, LocalTime.of(9, 30), LocalTime.of(10, 30)));
        // 2. Válida (11:00-12:00 lunes)
        template.add(spleetTask("Trabajo profundo", 1, true, LocalTime.of(11, 0), LocalTime.of(12, 0)));
        // 3. Colisiona dentro del mismo lote con la #2 (11:30-12:30 lunes)
        template.add(spleetTask("Colisión intra-lote", 1, true, LocalTime.of(11, 30), LocalTime.of(12, 30)));
        // 4. Sin bloque horario (martes) -> siempre se proyecta
        template.add(spleetTask("Leer libro", 2, false, null, null));

        ProjectWeekUseCase.ProjectionResult result = useCase.executeSpleet(template, monday);

        // Solo 1 consulta semanal y 1 llamada batch saveAll
        assertEquals(1, repository.rangeQueryCalls);
        assertEquals(1, repository.saveAllCalls);
        assertEquals(0, repository.findByDateCalls);

        assertEquals(2, result.savedTasks.size());
        assertEquals(2, result.skippedTitles.size());
        assertTrue(result.skippedTitles.get(0).contains("Colisión existente"));
        assertTrue(result.skippedTitles.get(1).contains("Colisión intra-lote"));

        // Undo debe usar borrado batch
        useCase.undoProjection(result.savedTasks);
        assertEquals(1, repository.deleteAllCalls);
        assertEquals(1, repository.store.size()); // Solo queda la tarea pre-existente
    }

    private SpleetTask spleetTask(String title, int dayOfWeek, boolean timed, LocalTime start, LocalTime end) {
        SpleetTask st = new SpleetTask();
        st.title = title;
        st.dayOfWeek = dayOfWeek;
        st.hasTimeBlock = timed;
        st.startTime = start;
        st.endTime = end;
        st.priority = Priority.MEDIUM;
        return st;
    }

    private static class FakeTaskRepository implements TaskRepository {
        final List<Task> store = new ArrayList<>();
        long nextId = 1;
        int rangeQueryCalls = 0;
        int findByDateCalls = 0;
        int saveAllCalls = 0;
        int deleteAllCalls = 0;

        @Override
        public Task save(Task task) {
            if (task.id == null) {
                task.id = nextId++;
                store.add(task);
            }
            return task;
        }

        @Override
        public List<Task> saveAll(List<Task> tasks) {
            saveAllCalls++;
            List<Task> saved = new ArrayList<>();
            for (Task t : tasks) {
                saved.add(save(t));
            }
            return saved;
        }

        @Override
        public void deleteById(Long id) {
            store.removeIf(t -> id.equals(t.id));
        }

        @Override
        public void deleteAllByIds(List<Long> ids) {
            deleteAllCalls++;
            store.removeIf(t -> ids.contains(t.id));
        }

        @Override
        public Optional<Task> findById(Long id) {
            return store.stream().filter(t -> id.equals(t.id)).findFirst();
        }

        @Override
        public List<Task> findAll() {
            return new ArrayList<>(store);
        }

        @Override
        public LiveData<List<Task>> findAllLive() {
            return new MutableLiveData<>(new ArrayList<>(store));
        }

        @Override
        public List<Task> findByDate(LocalDate date) {
            findByDateCalls++;
            return findTasksBetweenDates(date, date);
        }

        @Override
        public List<Task> findTasksBetweenDates(LocalDate start, LocalDate end) {
            rangeQueryCalls++;
            return store.stream()
                    .filter(t -> t.getDeadline() != null)
                    .filter(t -> {
                        LocalDate d = t.getDeadline().toLocalDate();
                        return !d.isBefore(start) && !d.isAfter(end);
                    })
                    .collect(Collectors.toList());
        }

        @Override
        public LiveData<List<Task>> findTasksBetweenDatesLive(LocalDate start, LocalDate end) {
            return new MutableLiveData<>(findTasksBetweenDates(start, end));
        }

        @Override public List<Task> findPending() { return Collections.emptyList(); }
        @Override public List<Task> getTemplates() { return Collections.emptyList(); }
        @Override public List<Task> findTemplatesByWeekType(Long weekTypeId) { return Collections.emptyList(); }
        @Override public LiveData<List<Task>> findRemainsLive() { return new MutableLiveData<>(Collections.emptyList()); }
        @Override public List<Task> findRemains() { return Collections.emptyList(); }
        @Override public LiveData<List<Task>> findArchivedLive() { return new MutableLiveData<>(Collections.emptyList()); }
        @Override public List<Task> findArchived() { return Collections.emptyList(); }
        @Override public void saveReminders(Long taskId, List<TaskReminder> reminders) {}
        @Override public List<TaskReminder> findRemindersByTaskId(Long taskId) { return Collections.emptyList(); }
        @Override public void purgeOldData() {}
    }
}
