package com.example.weekly.ui.viewmodels;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MediatorLiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Transformations;
import androidx.lifecycle.ViewModel;

import com.example.weekly.domain.CollisionDetector;
import com.example.weekly.domain.GetRemainsUseCase;
import com.example.weekly.domain.HeatmapService;
import com.example.weekly.domain.Task;
import com.example.weekly.domain.TaskRepository;
import com.example.weekly.domain.TimeSlot;
import com.example.weekly.domain.utils.TimeGridUtils;
import com.example.weekly.ui.models.DayPlan;
import com.example.weekly.utils.SyncWorker;
import com.example.weekly.utils.TaskAlarmScheduler;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import javax.inject.Inject;

import dagger.hilt.android.lifecycle.HiltViewModel;
import dagger.hilt.android.qualifiers.ApplicationContext;

@HiltViewModel
public class MainViewModel extends ViewModel {
    private final Context appContext;
    private final TaskRepository taskRepository;
    private final GetRemainsUseCase getRemainsUseCase;
    private final HeatmapService heatmapService;
    private final TaskAlarmScheduler taskAlarmScheduler;
    private final ExecutorService executorService;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final CollisionDetector collisionDetector = new CollisionDetector();

    private final MediatorLiveData<List<DayPlan>> _weekPlan = new MediatorLiveData<>();
    public LiveData<List<DayPlan>> weekPlan = _weekPlan;

    private final MutableLiveData<String> _errorMessage = new MutableLiveData<>();
    public LiveData<String> errorMessage = _errorMessage;

    private final MutableLiveData<Boolean> _isLoading = new MutableLiveData<>(false);
    public LiveData<Boolean> isLoading = _isLoading;

    private final MutableLiveData<LocalDate> _expandedDate = new MutableLiveData<>(null);
    private final MutableLiveData<Boolean> _isRemainsExpanded = new MutableLiveData<>(false);

    // Control de navegación de semanas
    private final MutableLiveData<Integer> _weekOffset = new MutableLiveData<>(0);
    public LiveData<Integer> weekOffset = _weekOffset;

    // Ventana cacheada de 13 meses (±6 meses) para que deslizar entre meses no dispare queries a SQLite
    private static final int CALENDAR_WINDOW_HALF_SPAN_MONTHS = 6;
    private static final int CALENDAR_RECENTER_THRESHOLD_MONTHS = 4;
    private final MutableLiveData<YearMonth> _calendarWindowCenter = new MutableLiveData<>(YearMonth.now());
    private final MediatorLiveData<CalendarWindowData> _calendarData = new MediatorLiveData<>();
    public final LiveData<CalendarWindowData> calendarData = _calendarData;

    public final LiveData<List<Task>> remains;

    public static final class CalendarWindowData {
        public final Map<LocalDate, List<Task>> tasksByDate;
        public final Map<YearMonth, List<Task>> importantEventsByMonth;

        public CalendarWindowData(
                Map<LocalDate, List<Task>> tasksByDate,
                Map<YearMonth, List<Task>> importantEventsByMonth
        ) {
            this.tasksByDate = tasksByDate;
            this.importantEventsByMonth = importantEventsByMonth;
        }
    }

    @Inject
    public MainViewModel(@ApplicationContext Context appContext,
                         TaskRepository taskRepository,
                         GetRemainsUseCase getRemainsUseCase,
                         HeatmapService heatmapService,
                         TaskAlarmScheduler taskAlarmScheduler,
                         ExecutorService executorService) {
        this.appContext = appContext;
        this.taskRepository = taskRepository;
        this.getRemainsUseCase = getRemainsUseCase;
        this.heatmapService = heatmapService;
        this.taskAlarmScheduler = taskAlarmScheduler;
        this.executorService = executorService;

        this.remains = getRemainsUseCase.executeLive();

        LiveData<List<Task>> calendarRawLive = Transformations.switchMap(_calendarWindowCenter, center -> {
            YearMonth target = center != null ? center : YearMonth.now();
            LocalDate rangeStart = target.minusMonths(CALENDAR_WINDOW_HALF_SPAN_MONTHS).atDay(1);
            LocalDate rangeEnd = target.plusMonths(CALENDAR_WINDOW_HALF_SPAN_MONTHS).atEndOfMonth();
            return taskRepository.findTasksBetweenDatesLive(rangeStart, rangeEnd);
        });
        _calendarData.addSource(calendarRawLive, this::processCalendarWindow);

        setupReactiveWeekPlan();
    }

    private void processCalendarWindow(List<Task> rawTasks) {
        if (rawTasks == null) return;
        executorService.execute(() -> {
            Map<LocalDate, List<Task>> tasksByDate = new HashMap<>();
            Map<YearMonth, List<Task>> importantByMonth = new HashMap<>();

            for (Task t : rawTasks) {
                if (t.getDeadline() == null) continue;
                LocalDate date = t.getDeadline().toLocalDate();
                tasksByDate.computeIfAbsent(date, k -> new ArrayList<>()).add(t);
                if (t.isImportant()) {
                    YearMonth ym = YearMonth.from(date);
                    importantByMonth.computeIfAbsent(ym, k -> new ArrayList<>()).add(t);
                }
            }

            for (List<Task> events : importantByMonth.values()) {
                events.sort(java.util.Comparator.comparing(Task::getDeadline));
            }

            _calendarData.postValue(new CalendarWindowData(tasksByDate, importantByMonth));
        });
    }

    private void setupReactiveWeekPlan() {
        LiveData<List<Task>> weekTasksLive = Transformations.switchMap(_weekOffset, offset -> {
            int safeOffset = offset != null ? offset : 0;
            LocalDate monday = LocalDate.now()
                    .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                    .plusWeeks(safeOffset);
            return taskRepository.findTasksBetweenDatesLive(monday, monday.plusDays(6));
        });

        _weekPlan.addSource(weekTasksLive, tasks -> updateWeekPlan(tasks, _expandedDate.getValue(), _weekOffset.getValue()));
        _weekPlan.addSource(_expandedDate, date -> updateWeekPlan(weekTasksLive.getValue(), date, _weekOffset.getValue()));
    }

    private void updateWeekPlan(List<Task> weekTasks, LocalDate expandedDate, Integer offsetObj) {
        if (weekTasks == null) return;
        int offset = offsetObj != null ? offsetObj : 0;

        executorService.execute(() -> {
            LocalDate monday = LocalDate.now()
                    .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                    .plusWeeks(offset);

            Map<LocalDate, List<Task>> tasksByDate = new HashMap<>(7);
            for (Task t : weekTasks) {
                if (t.getDeadline() != null) {
                    LocalDate d = t.getDeadline().toLocalDate();
                    tasksByDate.computeIfAbsent(d, k -> new ArrayList<>()).add(t);
                }
            }

            List<DayPlan> finalPlan = new ArrayList<>(7);
            for (int i = 0; i < 7; i++) {
                LocalDate current = monday.plusDays(i);
                List<Task> dayTasks = tasksByDate.getOrDefault(current, new ArrayList<>());

                DayPlan dayPlan = new DayPlan(current, dayTasks);
                HeatmapService.DensityResult result = heatmapService.calculateDensity(dayTasks);
                dayPlan.setDensityLevel(result.level);

                if (current.equals(expandedDate)) {
                    dayPlan.setExpanded(true);
                }

                finalPlan.add(dayPlan);
            }
            _weekPlan.postValue(finalPlan);
        });
    }

    public void setVisibleMonth(YearMonth month) {
        if (month == null) return;
        YearMonth currentCenter = _calendarWindowCenter.getValue();
        if (currentCenter == null
                || Math.abs(ChronoUnit.MONTHS.between(currentCenter, month)) >= CALENDAR_RECENTER_THRESHOLD_MONTHS) {
            _calendarWindowCenter.setValue(month);
        }
    }

    public LiveData<List<Task>> getTasksBetweenDates(LocalDate start, LocalDate end) {
        return taskRepository.findTasksBetweenDatesLive(start, end);
    }

    public void nextWeek() {
        Integer current = _weekOffset.getValue();
        _weekOffset.setValue(current != null ? current + 1 : 1);
    }

    public void prevWeek() {
        Integer current = _weekOffset.getValue();
        _weekOffset.setValue(current != null ? current - 1 : -1);
    }

    public void currentWeek() {
        _weekOffset.setValue(0);
    }

    public void navigateToDate(LocalDate date) {
        // Calcular el offset de semanas desde la semana actual
        LocalDate todayMonday = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate targetMonday = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));

        long weeksBetween = ChronoUnit.WEEKS.between(todayMonday, targetMonday);

        _weekOffset.setValue((int) weeksBetween);
        _expandedDate.setValue(date);
    }

    public void moveTaskToDate(Task task, LocalDate date) {
        executorService.execute(() -> {
            if (task.getDeadline() != null) {
                task.setDeadline(LocalDateTime.of(date, task.getDeadline().toLocalTime()));
            } else {
                task.setDeadline(LocalDateTime.of(date, java.time.LocalTime.MIDNIGHT));
            }
            Task updatedTask = taskRepository.save(task);
            if (updatedTask != null) {
                taskAlarmScheduler.scheduleTaskAlarm(updatedTask);
            }
            SyncWorker.triggerImmediateSync(appContext);
        });
    }

    public void saveTask(Task task) {
        executorService.execute(() -> {
            Task savedTask = taskRepository.save(task);
            if (savedTask != null) {
                taskAlarmScheduler.scheduleTaskAlarm(savedTask);
            }
            SyncWorker.triggerImmediateSync(appContext);
        });
    }

    public void addTask(Task task) {
        saveTask(task);
    }

    public void updateTask(Task task) {
        saveTask(task);
    }

    /**
     * Carga una tarea por ID de forma asíncrona sin bloquear el hilo principal.
     */
    public void loadTaskById(Long id, Consumer<Task> callback) {
        if (id == null) {
            mainHandler.post(() -> callback.accept(null));
            return;
        }
        executorService.execute(() -> {
            Task task = taskRepository.findById(id).orElse(null);
            mainHandler.post(() -> callback.accept(task));
        });
    }

    /**
     * Valida colisiones (si tiene bloque horario) y persiste la tarea de forma atómica en background.
     * Entrega {@code true} si se guardó o {@code false} si hubo colisión.
     */
    public void validateAndSaveTask(Task task, LocalDate date, Long excludeId, Consumer<Boolean> onResult) {
        executorService.execute(() -> {
            if (task.isHasTimeBlock() && task.getStartTime() != null && task.getEndTime() != null) {
                List<Task> dayTasks = taskRepository.findByDate(date);
                List<TimeSlot> slots = dayTasks.stream()
                        .filter(t -> !Objects.equals(t.id, excludeId) && t.isHasTimeBlock())
                        .map(t -> (TimeSlot) t)
                        .collect(Collectors.toList());
                if (collisionDetector.hasCollision(task.getStartTime(), task.getEndTime(), slots)) {
                    mainHandler.post(() -> onResult.accept(false));
                    return;
                }
            }

            Task savedTask = taskRepository.save(task);
            if (savedTask != null) {
                taskAlarmScheduler.scheduleTaskAlarm(savedTask);
            }
            SyncWorker.triggerImmediateSync(appContext);
            mainHandler.post(() -> onResult.accept(true));
        });
    }

    public void deleteTask(Task task) {
        executorService.execute(() -> {
            if (task.id != null) {
                taskAlarmScheduler.cancelAlarm(task);
                taskRepository.deleteById(task.id);
                SyncWorker.triggerImmediateSync(appContext);
            }
        });
    }

    public void deleteTask(Long taskId) {
        executorService.execute(() -> {
            taskRepository.findById(taskId).ifPresent(task -> {
                taskAlarmScheduler.cancelAlarm(task);
                taskRepository.deleteById(taskId);
                SyncWorker.triggerImmediateSync(appContext);
            });
        });
    }

    public void toggleDayExpansion(LocalDate date) {
        if (date == null) {
            Boolean current = _isRemainsExpanded.getValue();
            _isRemainsExpanded.setValue(current == null || !current);
            return;
        }

        LocalDate currentExpanded = _expandedDate.getValue();
        if (date.equals(currentExpanded)) {
            _expandedDate.setValue(null);
        } else {
            _expandedDate.setValue(date);
        }
    }

    public void onTaskDropped(Long taskId, java.time.LocalTime newStartTime, java.time.LocalDate newDate) {
        executorService.execute(() -> {
            taskRepository.findById(taskId).ifPresent(task -> {
                long durationMinutes = 60;
                if (task.getStartTime() != null && task.getEndTime() != null) {
                    durationMinutes = task.getEndTime().equals(LocalTime.MIDNIGHT)
                            ? (1440 - (task.getStartTime().getHour() * 60L + task.getStartTime().getMinute()))
                            : java.time.Duration.between(task.getStartTime(), task.getEndTime()).toMinutes();
                    if (durationMinutes <= 0) durationMinutes = 60;
                } else if (task.getDuracionMinutos() != null) {
                    durationMinutes = task.getDuracionMinutos();
                }

                java.time.LocalTime adjustedStartTime = newStartTime;
                java.time.LocalTime adjustedEndTime = TimeGridUtils.clampEndTime(adjustedStartTime, (int) durationMinutes);

                // Obtener tareas del día y validar colisiones con el detector de dominio
                List<Task> dayTasks = taskRepository.findByDate(newDate);
                List<TimeSlot> existingSlots = dayTasks.stream()
                        .filter(existing -> !Objects.equals(existing.id, taskId) && existing.isHasTimeBlock())
                        .map(existing -> (TimeSlot) existing)
                        .collect(Collectors.toList());

                if (collisionDetector.hasCollision(adjustedStartTime, adjustedEndTime, existingSlots)) {
                    _errorMessage.postValue("No se puede mover: coincide con otra actividad");
                    _weekOffset.postValue(_weekOffset.getValue());
                    return;
                }

                // Actualizar los campos de la tarea
                task.setStartTime(adjustedStartTime);
                task.setEndTime(adjustedEndTime);
                task.setDeadline(java.time.LocalDateTime.of(newDate, adjustedStartTime));
                task.setHasTimeBlock(true);
                task.setDuracionMinutos((int) durationMinutes);

                Task savedTask = taskRepository.save(task);
                if (savedTask != null) {
                    taskAlarmScheduler.scheduleTaskAlarm(savedTask);
                }
                SyncWorker.triggerImmediateSync(appContext);
            });
        });
    }
}
