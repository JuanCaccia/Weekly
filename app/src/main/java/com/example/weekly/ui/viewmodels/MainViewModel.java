package com.example.weekly.ui.viewmodels;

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
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

import javax.inject.Inject;

import dagger.hilt.android.lifecycle.HiltViewModel;

@HiltViewModel
public class MainViewModel extends ViewModel {
    private final TaskRepository taskRepository;
    private final GetRemainsUseCase getRemainsUseCase;
    private final HeatmapService heatmapService;
    private final TaskAlarmScheduler taskAlarmScheduler;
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

    // Ventana deslizante de 3 meses para el calendario (mes anterior, actual y siguiente)
    private final MutableLiveData<YearMonth> _visibleMonth = new MutableLiveData<>(YearMonth.now());
    public final LiveData<List<Task>> calendarMonthTasks;

    public final LiveData<List<Task>> remains;

    private final ExecutorService executorService = Executors.newSingleThreadExecutor();

    @Inject
    public MainViewModel(TaskRepository taskRepository,
                         GetRemainsUseCase getRemainsUseCase,
                         HeatmapService heatmapService,
                         TaskAlarmScheduler taskAlarmScheduler) {
        this.taskRepository = taskRepository;
        this.getRemainsUseCase = getRemainsUseCase;
        this.heatmapService = heatmapService;
        this.taskAlarmScheduler = taskAlarmScheduler;

        this.remains = getRemainsUseCase.executeLive();
        this.calendarMonthTasks = Transformations.switchMap(_visibleMonth, month -> {
            YearMonth target = month != null ? month : YearMonth.now();
            LocalDate rangeStart = target.minusMonths(1).atDay(1);
            LocalDate rangeEnd = target.plusMonths(1).atEndOfMonth();
            return taskRepository.findTasksBetweenDatesLive(rangeStart, rangeEnd);
        });

        setupReactiveWeekPlan();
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
        if (month != null && !month.equals(_visibleMonth.getValue())) {
            _visibleMonth.setValue(month);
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
        });
    }

    public void saveTask(Task task) {
        executorService.execute(() -> {
            Task savedTask = taskRepository.save(task);
            if (savedTask != null) {
                taskAlarmScheduler.scheduleTaskAlarm(savedTask);
            }
        });
    }

    public void addTask(Task task) {
        saveTask(task);
    }

    public void updateTask(Task task) {
        saveTask(task);
    }

    public Task getTaskById(Long id) {
        try {
            Future<Task> future = executorService.submit(() -> taskRepository.findById(id).orElse(null));
            return future.get();
        } catch (Exception e) {
            return null;
        }
    }

    public boolean checkCollision(LocalTime start, LocalTime end, LocalDate date, Long excludeId) {
        try {
            Future<Boolean> future = executorService.submit(() -> {
                List<Task> dayTasks = taskRepository.findByDate(date);
                List<TimeSlot> slots = dayTasks.stream()
                        .filter(t -> !Objects.equals(t.id, excludeId) && t.isHasTimeBlock())
                        .map(t -> (TimeSlot) t)
                        .collect(Collectors.toList());
                return collisionDetector.hasCollision(start, end, slots);
            });
            return future.get();
        } catch (Exception e) {
            return false;
        }
    }

    public void deleteTask(Task task) {
        executorService.execute(() -> {
            if (task.id != null) {
                taskAlarmScheduler.cancelAlarm(task);
                taskRepository.deleteById(task.id);
            }
        });
    }

    public void deleteTask(Long taskId) {
        executorService.execute(() -> {
            taskRepository.findById(taskId).ifPresent(task -> {
                taskAlarmScheduler.cancelAlarm(task);
                taskRepository.deleteById(taskId);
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
                // Si la tarea tenía duracionMinutos guardada, la respetamos o actualizamos
                task.setDuracionMinutos((int) durationMinutes);

                Task savedTask = taskRepository.save(task);
                if (savedTask != null) {
                    taskAlarmScheduler.scheduleTaskAlarm(savedTask);
                }
            });
        });
    }

    @Override
    protected void onCleared() {
        super.onCleared();
        executorService.shutdown();
    }
}
