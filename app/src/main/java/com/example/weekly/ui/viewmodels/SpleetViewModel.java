package com.example.weekly.ui.viewmodels;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Transformations;

import com.example.weekly.domain.CollisionDetector;
import com.example.weekly.domain.ProjectWeekUseCase;
import com.example.weekly.domain.SpleetHeader;
import com.example.weekly.domain.SpleetRepository;
import com.example.weekly.domain.SpleetTask;
import com.example.weekly.domain.Task;
import com.example.weekly.domain.TimeSlot;
import com.example.weekly.utils.SyncWorker;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import javax.inject.Inject;

import dagger.hilt.android.lifecycle.HiltViewModel;

@HiltViewModel
public class SpleetViewModel extends AndroidViewModel {
    private final SpleetRepository repository;
    private final ProjectWeekUseCase projectWeekUseCase;
    private final ExecutorService executorService;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final CollisionDetector collisionDetector = new CollisionDetector();

    private final MutableLiveData<Long> _currentHeaderId = new MutableLiveData<>();
    public final LiveData<Long> currentHeaderId = _currentHeaderId;

    public final LiveData<List<SpleetTask>> spleetTasks;
    public final LiveData<List<SpleetHeader>> allHeaders;

    private final MutableLiveData<List<Task>> _lastProjectedTasks = new MutableLiveData<>();
    public LiveData<List<Task>> lastProjectedTasks = _lastProjectedTasks;

    private final MutableLiveData<List<String>> _collisionNotifications = new MutableLiveData<>();
    public LiveData<List<String>> collisionNotifications = _collisionNotifications;

    @Inject
    public SpleetViewModel(
            Application application,
            SpleetRepository repository,
            ProjectWeekUseCase projectWeekUseCase,
            ExecutorService executorService
    ) {
        super(application);
        this.repository = repository;
        this.projectWeekUseCase = projectWeekUseCase;
        this.executorService = executorService;

        this.allHeaders = repository.findAllHeadersLive();
        this.spleetTasks = Transformations.switchMap(_currentHeaderId, headerId -> {
            if (headerId == null) {
                return new MutableLiveData<>(new ArrayList<>());
            }
            return repository.findByHeaderLive(headerId);
        });

        // Cargar el primer header disponible si existe
        executorService.execute(() -> {
            List<SpleetHeader> headers = repository.findAllHeaders();
            if (!headers.isEmpty()) {
                _currentHeaderId.postValue(headers.get(0).id);
            } else {
                ensureDefaultHeader();
            }
        });
    }

    private void ensureDefaultHeader() {
        SpleetHeader defaultHeader = new SpleetHeader(null, "Semana Ideal");
        repository.saveHeader(defaultHeader);
        _currentHeaderId.postValue(defaultHeader.id);
    }

    public void selectSpleet(Long headerId) {
        _currentHeaderId.setValue(headerId);
    }

    public void createNewSpleet(String name) {
        executorService.execute(() -> {
            SpleetHeader newHeader = new SpleetHeader(null, name);
            repository.saveHeader(newHeader);
            _currentHeaderId.postValue(newHeader.id);
            SyncWorker.triggerImmediateSync(getApplication());
        });
    }

    public void deleteCurrentSpleet() {
        deleteSpleetById(_currentHeaderId.getValue());
    }

    public void deleteSpleetById(Long idToDelete) {
        if (idToDelete == null) return;

        executorService.execute(() -> {
            List<SpleetHeader> headers = repository.findAllHeaders();
            SpleetHeader toDelete = headers.stream().filter(h -> h.id.equals(idToDelete)).findFirst().orElse(null);
            if (toDelete != null) {
                repository.deleteHeader(toDelete);

                // Si borramos el actual, buscar otro para seleccionar
                if (Objects.equals(idToDelete, _currentHeaderId.getValue())) {
                    List<SpleetHeader> remaining = repository.findAllHeaders();
                    if (!remaining.isEmpty()) {
                        _currentHeaderId.postValue(remaining.get(0).id);
                    } else {
                        ensureDefaultHeader();
                    }
                }
                SyncWorker.triggerImmediateSync(getApplication());
            }
        });
    }

    public Long getCurrentHeaderId() {
        return _currentHeaderId.getValue();
    }

    public void setSpleetName(String name) {
        Long currentId = _currentHeaderId.getValue();
        if (currentId != null) {
            executorService.execute(() -> {
                SpleetHeader header = new SpleetHeader(currentId, name);
                repository.saveHeader(header);
                SyncWorker.triggerImmediateSync(getApplication());
            });
        }
    }

    public void saveSpleetTask(SpleetTask task) {
        task.spleetHeaderId = _currentHeaderId.getValue();
        executorService.execute(() -> {
            repository.save(task);
            SyncWorker.triggerImmediateSync(getApplication());
        });
    }

    /**
     * Valida colisiones y guarda una SpleetTask de forma atómica sin bloquear el hilo principal.
     */
    public void validateAndSaveSpleetTask(SpleetTask task, Long excludeId, Consumer<Boolean> onResult) {
        Long headerId = _currentHeaderId.getValue();
        task.spleetHeaderId = headerId;
        executorService.execute(() -> {
            if (task.hasTimeBlock && task.startTime != null && task.endTime != null && headerId != null) {
                List<SpleetTask> allTasksInHeader = repository.findByHeader(headerId);
                List<TimeSlot> slots = allTasksInHeader.stream()
                        .filter(t -> Objects.equals(t.dayOfWeek, task.dayOfWeek)
                                && !Objects.equals(t.id, excludeId)
                                && t.hasTimeBlock)
                        .map(t -> (TimeSlot) t)
                        .collect(Collectors.toList());
                if (collisionDetector.hasCollision(task.startTime, task.endTime, slots)) {
                    mainHandler.post(() -> onResult.accept(false));
                    return;
                }
            }
            repository.save(task);
            SyncWorker.triggerImmediateSync(getApplication());
            mainHandler.post(() -> onResult.accept(true));
        });
    }

    public void deleteSpleetTask(SpleetTask task) {
        executorService.execute(() -> {
            repository.delete(task);
            SyncWorker.triggerImmediateSync(getApplication());
        });
    }

    public void applyToNextWeek() {
        applyToDate(LocalDate.now());
    }

    public void applyToDate(LocalDate referenceDate) {
        // Aseguramos que siempre se proyecte desde el Lunes de la semana seleccionada
        LocalDate targetMonday = referenceDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));

        executorService.execute(() -> {
            List<SpleetTask> currentTemplate = repository.findByHeader(_currentHeaderId.getValue());
            if (!currentTemplate.isEmpty()) {
                ProjectWeekUseCase.ProjectionResult result = projectWeekUseCase.executeSpleet(currentTemplate, targetMonday);
                _lastProjectedTasks.postValue(result.savedTasks);
                if (!result.skippedTitles.isEmpty()) {
                    _collisionNotifications.postValue(result.skippedTitles);
                } else {
                    _collisionNotifications.postValue(new ArrayList<>()); // Éxito sin colisiones
                }
                if (!result.savedTasks.isEmpty()) {
                    SyncWorker.triggerImmediateSync(getApplication());
                }
            }
        });
    }

    public void undoLastProjection() {
        List<Task> tasksToUndo = _lastProjectedTasks.getValue();
        if (tasksToUndo != null && !tasksToUndo.isEmpty()) {
            executorService.execute(() -> {
                projectWeekUseCase.undoProjection(tasksToUndo);
                _lastProjectedTasks.postValue(null);
                SyncWorker.triggerImmediateSync(getApplication());
            });
        }
    }

    public void clearProjectionState() {
        _lastProjectedTasks.setValue(null);
        _collisionNotifications.setValue(null);
    }
}
