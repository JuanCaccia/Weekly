package com.example.weekly.ui.adapters;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.example.weekly.R;
import com.example.weekly.domain.Priority;
import com.example.weekly.domain.Task;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Objects;

import androidx.core.graphics.ColorUtils;

public class TaskAdapter extends ListAdapter<Task, TaskAdapter.TaskViewHolder> {
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("dd/MM");
    private OnTaskInteractionListener listener;
    private boolean isRemainsMode = false;

    public interface OnTaskInteractionListener {
        void onTaskStatusChanged(Task task);
        void onTaskDelete(Task task);
        void onTaskArchive(Task task);
        void onTaskEdit(Task task);
    }

    public TaskAdapter() {
        super(new TaskDiffCallback());
    }

    public void setOnTaskInteractionListener(OnTaskInteractionListener listener) {
        this.listener = listener;
    }

    public void setRemainsMode(boolean remainsMode) {
        this.isRemainsMode = remainsMode;
    }

    @NonNull
    @Override
    public TaskViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_task, parent, false);
        return new TaskViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull TaskViewHolder holder, int position) {
        Task task = getItem(position);
        holder.bind(task, listener, isRemainsMode);
    }

    static class TaskViewHolder extends RecyclerView.ViewHolder {
        TextView textTitle, textTime, textOverdue, textDayOfWeek;
        CheckBox checkBox;
        View priorityIndicator, timeContainer;
        ImageView imgCollisionAlert, imgBookmark;
        com.google.android.material.card.MaterialCardView cardTask;
        View rescheduleBadge;

        public TaskViewHolder(@NonNull View itemView) {
            super(itemView);
            cardTask = itemView.findViewById(R.id.cardTask);
            textTitle = itemView.findViewById(R.id.textTaskTitle);
            textTime = itemView.findViewById(R.id.textTaskTime);
            textOverdue = itemView.findViewById(R.id.textOverdue);
            textDayOfWeek = itemView.findViewById(R.id.textDayOfWeek);
            checkBox = itemView.findViewById(R.id.checkCompleted);
            priorityIndicator = itemView.findViewById(R.id.priorityIndicator);
            timeContainer = itemView.findViewById(R.id.timeContainer);
            imgCollisionAlert = itemView.findViewById(R.id.imgCollisionAlert);
            imgBookmark = itemView.findViewById(R.id.imgBookmark);
            rescheduleBadge = itemView.findViewById(R.id.rescheduleBadge);
        }

        public void bind(Task task, OnTaskInteractionListener listener, boolean remainsMode) {
            textTitle.setText(task.getTitle());
            
            // 2. Contraste de Texto: Garantizar color según el tema
            TypedValue typedValue = new TypedValue();
            itemView.getContext().getTheme().resolveAttribute(com.google.android.material.R.attr.colorOnSurface, typedValue, true);
            textTitle.setTextColor(typedValue.data);
            
            // 3. Estado Completado: Alpha y Tachado
            if (task.getPriority() != null && task.isCompletada()) {
                textTitle.setPaintFlags(textTitle.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
                itemView.setAlpha(0.6f);
            } else {
                textTitle.setPaintFlags(textTitle.getPaintFlags() & (~Paint.STRIKE_THRU_TEXT_FLAG));
                itemView.setAlpha(1.0f);
            }

            if (task.hasCollision) {
                imgCollisionAlert.setVisibility(View.VISIBLE);
            } else {
                imgCollisionAlert.setVisibility(View.GONE);
            }

            imgBookmark.setVisibility(View.GONE);
            
            itemView.getContext().getTheme().resolveAttribute(com.google.android.material.R.attr.colorSurface, typedValue, true);
            int colorSurface = typedValue.data;
            cardTask.setCardBackgroundColor(colorSurface);

            // 2. Borde de Separación para tareas de cabecera/remains
            if (remainsMode) {
                cardTask.setStrokeColor(ColorStateList.valueOf(ContextCompat.getColor(itemView.getContext(), R.color.outline)));
                int strokePx = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 1, itemView.getResources().getDisplayMetrics());
                cardTask.setStrokeWidth(strokePx);
            } else {
                cardTask.setStrokeWidth(0);
            }

            if (remainsMode) {
                timeContainer.setVisibility(View.VISIBLE);
                
                if (task.getDeadline() != null) {
                    LocalDate deadlineDate = task.getDeadline().toLocalDate();
                    
                    String dayName = deadlineDate.getDayOfWeek().getDisplayName(TextStyle.FULL, new Locale("es", "ES"));
                    dayName = dayName.substring(0, 1).toUpperCase() + dayName.substring(1);
                    String dateStr = deadlineDate.format(DATE_FORMATTER);
                    
                    textDayOfWeek.setText(dayName + " " + dateStr);
                    textDayOfWeek.setVisibility(View.VISIBLE);

                    long daysPast = ChronoUnit.DAYS.between(deadlineDate, LocalDate.now());
                    if (daysPast > 0) {
                        textOverdue.setVisibility(View.VISIBLE);
                        textOverdue.setText(daysPast == 1 ? "Venció ayer" : "Hace " + daysPast + " días");
                    } else {
                        textOverdue.setVisibility(View.GONE);
                    }
                } else {
                    textDayOfWeek.setVisibility(View.GONE);
                    textOverdue.setVisibility(View.VISIBLE);
                    textOverdue.setText("Sin fecha");
                }
                
                if (rescheduleBadge != null) {
                    rescheduleBadge.setVisibility(View.GONE);
                }
                
                if (!task.isHasTimeBlock()) {
                    textTime.setVisibility(View.GONE);
                } else {
                    textTime.setVisibility(View.VISIBLE);
                    if (task.getStartTime() != null && task.getEndTime() != null) {
                        String timeText = task.getStartTime().format(TIME_FORMATTER) + " - " + task.getEndTime().format(TIME_FORMATTER);
                        textTime.setText(timeText);
                    }
                }
            } else {
                textDayOfWeek.setVisibility(View.GONE);
                textOverdue.setVisibility(View.GONE);
                
                if (task.isHasTimeBlock() && task.getStartTime() != null && task.getEndTime() != null) {
                    String timeText = task.getStartTime().format(TIME_FORMATTER) + " - " + task.getEndTime().format(TIME_FORMATTER);
                    textTime.setText(timeText);
                    textTime.setVisibility(View.VISIBLE);
                    timeContainer.setVisibility(View.VISIBLE);
                } else {
                    timeContainer.setVisibility(View.GONE);
                }
            }

            itemView.setOnClickListener(v -> {
                if (listener != null) listener.onTaskEdit(task);
            });

            if (task.getPriority() == null) { 
                checkBox.setVisibility(View.GONE);
                if (task.isImportant()) {
                    int importantColor = getImportantColor(task.getImportantColor());
                    priorityIndicator.setBackgroundColor(importantColor);
                    cardTask.setStrokeColor(ColorStateList.valueOf(importantColor));
                    int strokePx = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 4, itemView.getResources().getDisplayMetrics());
                    cardTask.setStrokeWidth(strokePx);
                } else {
                    priorityIndicator.setBackgroundColor(0xFFE0E0E0);
                    cardTask.setStrokeWidth(0);
                }
            } else {
                checkBox.setVisibility(View.VISIBLE);
                checkBox.setOnCheckedChangeListener(null);
                checkBox.setChecked(task.isCompletada());
                checkBox.setOnCheckedChangeListener((buttonView, isChecked) -> {
                    if (task.isCompletada() != isChecked) {
                        task.setCompletada(isChecked);
                        if (listener != null) {
                            listener.onTaskStatusChanged(task);
                        }
                    }
                });

                int color = getPriorityColor(task.getPriority());
                priorityIndicator.setBackgroundColor(color);
            }
            priorityIndicator.setVisibility(View.VISIBLE);
        }

        private int getPriorityColor(Priority priority) {
            int colorRes;
            switch (priority) {
                case HIGH: colorRes = R.color.occupancy_very_high; break;
                case MEDIUM: colorRes = R.color.occupancy_high; break;
                default: colorRes = R.color.occupancy_low; break;
            }
            return ContextCompat.getColor(itemView.getContext(), colorRes);
        }

        private int getImportantColor(String colorName) {
            if (colorName == null) return ContextCompat.getColor(itemView.getContext(), R.color.priority_high);
            switch (colorName) {
                case "lavender": return ContextCompat.getColor(itemView.getContext(), R.color.cat_lavender);
                case "blue": return ContextCompat.getColor(itemView.getContext(), R.color.cat_blue);
                case "cyan": return ContextCompat.getColor(itemView.getContext(), R.color.cat_cyan);
                case "mint": return ContextCompat.getColor(itemView.getContext(), R.color.cat_mint);
                case "green": return ContextCompat.getColor(itemView.getContext(), R.color.cat_green);
                case "yellow": return ContextCompat.getColor(itemView.getContext(), R.color.cat_yellow);
                case "orange": return ContextCompat.getColor(itemView.getContext(), R.color.cat_orange);
                case "pink": return ContextCompat.getColor(itemView.getContext(), R.color.cat_pink);
                case "rose": return ContextCompat.getColor(itemView.getContext(), R.color.cat_rose);
                default: return ContextCompat.getColor(itemView.getContext(), R.color.priority_high);
            }
        }
    }

    private static class TaskDiffCallback extends DiffUtil.ItemCallback<Task> {
        @Override
        public boolean areItemsTheSame(@NonNull Task oldItem, @NonNull Task newItem) {
            return Objects.equals(oldItem.id, newItem.id);
        }

        @Override
        public boolean areContentsTheSame(@NonNull Task oldItem, @NonNull Task newItem) {
            return oldItem.equals(newItem);
        }
    }
}
