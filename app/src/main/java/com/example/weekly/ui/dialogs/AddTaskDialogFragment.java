package com.example.weekly.ui.dialogs;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import android.util.TypedValue;
import androidx.lifecycle.ViewModelProvider;

import com.example.weekly.R;
import com.example.weekly.domain.Priority;
import com.example.weekly.domain.Task;
import com.example.weekly.domain.TaskReminder;
import com.example.weekly.ui.viewmodels.MainViewModel;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.google.android.material.timepicker.MaterialTimePicker;
import com.google.android.material.timepicker.TimeFormat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class AddTaskDialogFragment extends BottomSheetDialogFragment {

    private static final String ARG_DATE = "arg_date";
    private static final String ARG_TASK_ID = "arg_task_id";
    private static final String ARG_SOURCE = "arg_source";

    private LocalDate selectedDate;
    private Long editingTaskId = null;
    private Task editingTask = null;
    private String source = "SEMANA";
    private LocalTime startTime = LocalTime.of(9, 0);
    private LocalTime endTime = LocalTime.of(10, 0);
    private final DateTimeFormatter timeFormatter = DateTimeFormatter.ofPattern("HH:mm");
    private List<TaskReminder> tempReminders = new ArrayList<>();
    private TextInputEditText editTitle;

    public static AddTaskDialogFragment newInstance(LocalDate date, String source) {
        AddTaskDialogFragment fragment = new AddTaskDialogFragment();
        Bundle args = new Bundle();
        args.putSerializable(ARG_DATE, date);
        args.putString(ARG_SOURCE, source);
        fragment.setArguments(args);
        return fragment;
    }

    public static AddTaskDialogFragment newInstance(LocalDate date, long taskId, String source) {
        AddTaskDialogFragment fragment = new AddTaskDialogFragment();
        Bundle args = new Bundle();
        args.putSerializable(ARG_DATE, date);
        args.putLong(ARG_TASK_ID, taskId);
        args.putString(ARG_SOURCE, source);
        fragment.setArguments(args);
        return fragment;
    }

    public static AddTaskDialogFragment newInstanceForEdit(LocalDate date, long taskId, String source) {
        return newInstance(date, taskId, source);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getArguments() != null) {
            selectedDate = (LocalDate) getArguments().getSerializable(ARG_DATE);
            if (getArguments().containsKey(ARG_TASK_ID)) {
                editingTaskId = getArguments().getLong(ARG_TASK_ID);
            }
            if (getArguments().containsKey(ARG_SOURCE)) {
                source = getArguments().getString(ARG_SOURCE);
            }
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.layout_add_task, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        
        MainViewModel viewModel = new ViewModelProvider(requireActivity()).get(MainViewModel.class);
        
        TextView textTitleDialog = view.findViewById(R.id.textDialogTitle);
        MaterialButtonToggleGroup toggleGroup = view.findViewById(R.id.toggleGroupType);
        TextInputLayout layoutTitle = view.findViewById(R.id.layoutTaskTitle);
        editTitle = view.findViewById(R.id.editTaskTitle);
        SwitchMaterial switchTimeBlock = view.findViewById(R.id.switchTimeBlock);
        SwitchMaterial switchImportant = view.findViewById(R.id.switchImportant);
        View scrollImportantColors = view.findViewById(R.id.scrollImportantColors);
        ChipGroup chipGroupImportantColors = view.findViewById(R.id.chipGroupImportantColors);
        
        TextInputLayout layoutStartTime = view.findViewById(R.id.layoutStartTime);
        TextInputLayout layoutEndTime = view.findViewById(R.id.layoutEndTime);
        Button btnStartTime = view.findViewById(R.id.btnStartTime);
        Button btnEndTime = view.findViewById(R.id.btnEndTime);
        

        TextView textPriorityHeader = view.findViewById(R.id.textPriorityHeader);
        View scrollPriority = view.findViewById(R.id.scrollPriority);
        ChipGroup chipGroupPriority = view.findViewById(R.id.chipGroupPriority);
        
        Button btnReminders = view.findViewById(R.id.btnReminders);
        Button btnSave = view.findViewById(R.id.btnSaveTask);
        Button btnDelete = view.findViewById(R.id.btnDeleteTask);

        LocalDate dateToUse = selectedDate != null ? selectedDate : LocalDate.now();

        String dayOfWeek = dateToUse.getDayOfWeek().getDisplayName(TextStyle.FULL, new Locale("es", "ES"));
        String dateFormatted = dayOfWeek.substring(0, 1).toUpperCase() + dayOfWeek.substring(1) + " " + dateToUse.getDayOfMonth();
        textTitleDialog.setText("Nueva Actividad - " + dateFormatted);

        setupPriorityChips(chipGroupPriority);
        setupImportantColorChips(chipGroupImportantColors);

        // Solo mostrar la opción de "Evento Importante" si estamos en la vista de semana Y el tipo seleccionado es EVENTO.
        // Por defecto en la creación es TAREA, por lo que debe empezar oculto.
        boolean isInitialEvent = toggleGroup.getCheckedButtonId() == R.id.btnTypeEvent;
        if ("SEMANA".equals(source) && isInitialEvent) {
            switchImportant.setVisibility(View.VISIBLE);
            scrollImportantColors.setVisibility(switchImportant.isChecked() ? View.VISIBLE : View.GONE);
        } else {
            switchImportant.setVisibility(View.GONE);
            scrollImportantColors.setVisibility(View.GONE);
        }

        switchImportant.setOnCheckedChangeListener((buttonView, isChecked) -> {
            scrollImportantColors.setVisibility(isChecked ? View.VISIBLE : View.GONE);
        });

        toggleGroup.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (isChecked) {
                if (checkedId == R.id.btnTypeEvent) {
                    textPriorityHeader.setVisibility(View.GONE);
                    scrollPriority.setVisibility(View.GONE);
                    if ("SEMANA".equals(source)) {
                        switchImportant.setVisibility(View.VISIBLE);
                        scrollImportantColors.setVisibility(switchImportant.isChecked() ? View.VISIBLE : View.GONE);
                    }
                } else {
                    textPriorityHeader.setVisibility(View.VISIBLE);
                    scrollPriority.setVisibility(View.VISIBLE);
                    switchImportant.setVisibility(View.GONE);
                    scrollImportantColors.setVisibility(View.GONE);
                }
            }
        });


        switchTimeBlock.setOnCheckedChangeListener((buttonView, isChecked) -> {
            int visibility = isChecked ? View.VISIBLE : View.GONE;
            layoutStartTime.setVisibility(visibility);
            layoutEndTime.setVisibility(visibility);
        });

        btnStartTime.setText(startTime.format(timeFormatter));
        btnEndTime.setText(endTime.format(timeFormatter));

        btnStartTime.setOnClickListener(v -> {
            prepareForTimePicker();
            showTimePicker(true, btnStartTime);
        });
        btnEndTime.setOnClickListener(v -> {
            prepareForTimePicker();
            showTimePicker(false, btnEndTime);
        });

        btnReminders.setOnClickListener(v -> {
            RemindersDialogFragment remindersDialog = RemindersDialogFragment.newInstance(
                    tempReminders, 
                    switchTimeBlock.isChecked(), 
                    dateToUse
            );
            remindersDialog.setOnRemindersSelectedListener(reminders -> {
                tempReminders = reminders;
                updateRemindersButtonText(btnReminders);
            });
            remindersDialog.show(getChildFragmentManager(), "reminders_dialog");
        });

        // LOGICA DE CARGA ASÍNCRONA PARA EDICIÓN (sin bloquear el hilo principal)
        if (editingTaskId != null) {
            textTitleDialog.setText("Editar Actividad");
            btnDelete.setVisibility(View.VISIBLE);
            btnSave.setText("ACTUALIZAR");
            btnSave.setEnabled(false);

            viewModel.loadTaskById(editingTaskId, task -> {
                if (!isAdded() || getView() == null) return;
                btnSave.setEnabled(true);
                editingTask = task;
                if (task != null) {
                    editTitle.setText(task.getTitle());
                    switchTimeBlock.setChecked(task.isHasTimeBlock());
                    if (task.isHasTimeBlock() && task.getStartTime() != null && task.getEndTime() != null) {
                        startTime = task.getStartTime();
                        endTime = task.getEndTime();
                        btnStartTime.setText(startTime.format(timeFormatter));
                        btnEndTime.setText(endTime.format(timeFormatter));
                    }

                    tempReminders = new ArrayList<>(task.getReminders());
                    updateRemindersButtonText(btnReminders);

                    if (task.isEvent()) {
                        toggleGroup.check(R.id.btnTypeEvent);
                        switchImportant.setChecked(task.importante);
                        if (task.importante) {
                            selectImportantColorChip(chipGroupImportantColors, task.getImportantColor());
                        }
                        if ("SEMANA".equals(source)) {
                            switchImportant.setVisibility(View.VISIBLE);
                            scrollImportantColors.setVisibility(task.importante ? View.VISIBLE : View.GONE);
                        }
                    } else {
                        toggleGroup.check(R.id.btnTypeTask);
                        selectPriorityChip(chipGroupPriority, task.getPriority());
                        switchImportant.setVisibility(View.GONE);
                    }
                }
            });
        }

        btnSave.setOnClickListener(v -> {
            String title = editTitle.getText().toString().trim();
            if (title.isEmpty()) {
                layoutTitle.setError("El título es obligatorio");
                return;
            }

            boolean hasTime = switchTimeBlock.isChecked();
            if (hasTime) {
                boolean validRange = endTime.equals(LocalTime.MIDNIGHT) || startTime.isBefore(endTime);
                if (!validRange) {
                    Toast.makeText(getContext(), "La hora de inicio debe ser anterior a la de fin", Toast.LENGTH_SHORT).show();
                    return;
                }
            }

            boolean isEvent = toggleGroup.getCheckedButtonId() == R.id.btnTypeEvent;
            Priority priority = isEvent ? null : getSelectedPriority(chipGroupPriority);

            Task task;
            if (editingTask != null) {
                task = editingTask.copy();
            } else {
                task = new Task();
                task.setDeadline(LocalDateTime.of(dateToUse, LocalTime.MIDNIGHT));
            }

            task.setTitle(title);
            task.setEvent(isEvent);
            task.setPriority(priority);
            task.importante = isEvent && switchImportant.isChecked();
            task.setImportantColor(task.importante ? getSelectedImportantColor(chipGroupImportantColors) : null);
            task.setHasTimeBlock(hasTime);
            if (hasTime) {
                task.setStartTime(startTime);
                task.setEndTime(endTime);
            } else {
                task.setStartTime(null);
                task.setEndTime(null);
            }
            task.setReminders(tempReminders);

            btnSave.setEnabled(false);
            viewModel.validateAndSaveTask(task, dateToUse, editingTaskId, saved -> {
                if (!isAdded()) return;
                if (saved) {
                    dismiss();
                } else {
                    btnSave.setEnabled(true);
                    Toast.makeText(getContext(), "¡Atención! Este horario ya está ocupado", Toast.LENGTH_SHORT).show();
                }
            });
        });

        btnDelete.setOnClickListener(v -> {
            if (editingTaskId != null) {
                viewModel.deleteTask(editingTaskId);
                dismiss();
            }
        });
    }

    private void updateRemindersButtonText(Button btn) {
        if (tempReminders.isEmpty()) {
            btn.setText("RECORDATORIOS");
        } else {
            btn.setText("RECORDATORIOS (" + tempReminders.size() + ")");
        }
    }

    private void setupPriorityChips(ChipGroup chipGroup) {
        chipGroup.removeAllViews();
        addPriorityChip(chipGroup, Priority.LOW, "Baja", R.color.priority_low);
        addPriorityChip(chipGroup, Priority.MEDIUM, "Media", R.color.priority_medium);
        addPriorityChip(chipGroup, Priority.HIGH, "Alta", R.color.priority_high);
        selectPriorityChip(chipGroup, Priority.LOW);
    }

    private void setupImportantColorChips(ChipGroup chipGroup) {
        chipGroup.removeAllViews();
        String[] colorNames = {"lavender", "blue", "cyan", "mint", "green", "yellow", "orange", "pink", "rose"};
        int[] colorRes = {
                R.color.cat_lavender, R.color.cat_blue, R.color.cat_cyan,
                R.color.cat_mint, R.color.cat_green, R.color.cat_yellow,
                R.color.cat_orange, R.color.cat_pink, R.color.cat_rose
        };

        for (int i = 0; i < colorNames.length; i++) {
            addImportantColorChip(chipGroup, colorNames[i], colorRes[i]);
        }
        selectImportantColorChip(chipGroup, "lavender");
    }

    private void addImportantColorChip(ChipGroup chipGroup, String colorName, int colorRes) {
        Chip chip = new Chip(requireContext());
        chip.setTag(colorName);
        chip.setCheckable(true);
        chip.setChipBackgroundColor(ColorStateList.valueOf(ContextCompat.getColor(requireContext(), colorRes)));
        
        // Chip circular pequeño para selección de color
        int size = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 40, getResources().getDisplayMetrics());
        chip.setLayoutParams(new ViewGroup.LayoutParams(size, size));
        chip.setChipCornerRadius(size / 2f);
        chip.setPadding(0, 0, 0, 0);
        chip.setText(""); 
        
        // Borde para indicar selección
        chip.setChipStrokeWidth(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 2, getResources().getDisplayMetrics()));
        chip.setChipStrokeColor(ColorStateList.valueOf(Color.TRANSPARENT));

        chip.setOnCheckedChangeListener((buttonView, isChecked) -> {
            chip.setChipStrokeColor(ColorStateList.valueOf(isChecked ? Color.GRAY : Color.TRANSPARENT));
        });

        chipGroup.addView(chip);
    }

    private void selectImportantColorChip(ChipGroup chipGroup, String colorName) {
        if (colorName == null) colorName = "lavender";
        for (int i = 0; i < chipGroup.getChildCount(); i++) {
            Chip chip = (Chip) chipGroup.getChildAt(i);
            if (colorName.equals(chip.getTag())) {
                chip.setChecked(true);
                break;
            }
        }
    }

    private String getSelectedImportantColor(ChipGroup chipGroup) {
        for (int i = 0; i < chipGroup.getChildCount(); i++) {
            Chip chip = (Chip) chipGroup.getChildAt(i);
            if (chip.isChecked()) {
                return (String) chip.getTag();
            }
        }
        return "lavender";
    }

    private void addPriorityChip(ChipGroup group, Priority priority, String label, int colorRes) {
        Chip chip = (Chip) getLayoutInflater().inflate(R.layout.layout_priority_chip, group, false);
        chip.setText(label);
        chip.setId(View.generateViewId());
        chip.setTag(priority);
        
        int color = ContextCompat.getColor(requireContext(), colorRes);
        
        int[][] states = new int[][]{
                new int[]{android.R.attr.state_checked},
                new int[]{-android.R.attr.state_checked}
        };
        int[] colors = new int[]{
                color,
                ContextCompat.getColor(requireContext(), R.color.white)
        };
        chip.setChipBackgroundColor(new ColorStateList(states, colors));
        chip.setChipStrokeColor(ColorStateList.valueOf(color));
        
        group.addView(chip);
        if (priority == Priority.LOW) chip.setChecked(true);
    }


    private void selectPriorityChip(ChipGroup group, Priority priority) {
        for (int i = 0; i < group.getChildCount(); i++) {
            Chip chip = (Chip) group.getChildAt(i);
            if (chip.getTag() == priority) {
                chip.setChecked(true);
                break;
            }
        }
    }


    private Priority getSelectedPriority(ChipGroup group) {
        int checkedId = group.getCheckedChipId();
        Chip chip = group.findViewById(checkedId);
        if (chip != null) {
            return (Priority) chip.getTag();
        }
        return Priority.LOW;
    }

    private void prepareForTimePicker() {
        if (editTitle != null) {
            editTitle.clearFocus();
            hideKeyboard(editTitle);
        }
    }

    private void hideKeyboard(View view) {
        InputMethodManager imm = (InputMethodManager) requireContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
        }
    }

    private void showTimePicker(boolean isStart, Button btn) {
        LocalTime current = isStart ? startTime : endTime;
        MaterialTimePicker picker = new MaterialTimePicker.Builder()
                .setTimeFormat(TimeFormat.CLOCK_24H)
                .setInputMode(MaterialTimePicker.INPUT_MODE_CLOCK)
                .setHour(current.getHour())
                .setMinute(current.getMinute())
                .setTitleText(isStart ? "Hora de inicio" : "Hora de fin")
                .build();

        picker.addOnPositiveButtonClickListener(v -> {
            LocalTime newTime = LocalTime.of(picker.getHour(), picker.getMinute());
            if (isStart) {
                startTime = newTime;
                if (endTime.isBefore(startTime)) {
                    endTime = startTime.plusHours(1);
                }
            } else {
                endTime = newTime;
            }
            btn.setText(newTime.format(timeFormatter));
        });

        picker.show(getChildFragmentManager(), "time_picker");
    }
}
