package com.example.weekly.ui.adapters;

import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.TypedValue;
import android.view.DragEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.widget.NestedScrollView;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.example.weekly.R;
import com.example.weekly.ui.models.DayPlan;
import com.example.weekly.domain.Priority;
import com.example.weekly.domain.Task;
import com.example.weekly.domain.HeatmapService;
import com.example.weekly.ui.views.TimelineBackgroundView;
import com.example.weekly.ui.utils.TimelineMapper;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

public class DayAdapter extends ListAdapter<DayPlan, DayAdapter.DayViewHolder> {

    private final OnDayPlanInteractionListener listener;
    private final ClickGuard clickGuard;
    private final Runnable transitionApplier;

    public interface OnDayPlanInteractionListener {
        void onTaskStatusChanged(Task task, boolean isCompleted);
        void onTaskEdit(Task task);
        void onToggleExpansion(LocalDate date);
        void onTaskDropped(Long taskId, LocalTime startTime, LocalDate date);
        void onRescheduleAllRemains();
        void onArchiveAllRemains();
        boolean handleDragLocation(float x, float y); // Para scroll global
    }

    public DayAdapter(OnDayPlanInteractionListener listener, ClickGuard clickGuard, Runnable transitionApplier) {
        super(new DayPlanDiffCallback());
        this.listener = listener;
        this.clickGuard = clickGuard;
        this.transitionApplier = transitionApplier;
    }

    @NonNull
    @Override
    public DayViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_day, parent, false);
        return new DayViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull DayViewHolder holder, int position) {
        holder.bind(getItem(position), listener, clickGuard, transitionApplier);
    }

    public static class DayViewHolder extends RecyclerView.ViewHolder {
        private final TextView textDayName, textDate, textNoActivities;
        private final View expandableLayout, dayHeader, timelineWrapper;
        private final NestedScrollView layoutTimeline;
        private final LinearLayout importantIndicatorsContainer;
        private final ImageView chevron;
        private final ChipGroup chipGroupAllDay;
        private final ConstraintLayout timelineContainer;
        private final TimelineBackgroundView timelineBackground;
        private final DateTimeFormatter timeFormatter = DateTimeFormatter.ofPattern("HH:mm");
        private float lastTouchX, lastTouchY;
        
        private DayPlan currentPlan;
        private OnDayPlanInteractionListener currentListener;
        private ClickGuard currentGuard;
        private boolean isDraggingOver = false;

        private final Handler hoverHandler = new Handler(Looper.getMainLooper());
        private Runnable hoverRunnable;
        private static final long DWELL_TIME = 450;

        private final Handler scrollHandler = new Handler(Looper.getMainLooper());
        private Runnable internalScrollRunnable;
        private int internalScrollSpeed = 0;
        private float lastDragScreenX, lastDragScreenY;

        private float currentDynamicStart = 0;
        private float currentDynamicEnd = 24;
        private final Handler expansionHandler = new Handler(Looper.getMainLooper());
        private Runnable expansionRunnable;
        private ValueAnimator expansionAnimator;
        private long edgeStartTime = 0;
        private static final long SCROLL_DWELL_TIME = 400;

        public DayViewHolder(@NonNull View itemView) {
            super(itemView);
            textDayName = itemView.findViewById(R.id.textDayName);
            textDate = itemView.findViewById(R.id.textDayDate);
            textNoActivities = itemView.findViewById(R.id.textNoActivities);
            expandableLayout = itemView.findViewById(R.id.expandableLayout);
            dayHeader = itemView.findViewById(R.id.dayHeader);
            layoutTimeline = itemView.findViewById(R.id.layoutTimeline);
            timelineWrapper = itemView.findViewById(R.id.timelineWrapper);
            chevron = itemView.findViewById(R.id.imageChevron);
            chipGroupAllDay = itemView.findViewById(R.id.chipGroupAllDayTasks);
            timelineContainer = itemView.findViewById(R.id.timelineContainer);
            timelineBackground = itemView.findViewById(R.id.timelineBackground);
            importantIndicatorsContainer = itemView.findViewById(R.id.importantIndicatorsContainer);
        }

        public void bind(DayPlan plan, OnDayPlanInteractionListener listener, ClickGuard guard, Runnable transitionApplier) {
            this.currentPlan = plan;
            this.currentListener = listener;
            this.currentGuard = guard;

            textDayName.setText(plan.getDayDisplayName());
            textDate.setText(plan.getDate().format(DateTimeFormatter.ofPattern("d/M")));
            
            List<TimelineBackgroundView.TaskSlot> taskSlots = plan.getTasks().stream()
                    .filter(t -> t.isHasTimeBlock() && t.getStartTime() != null && t.getEndTime() != null)
                    .map(t -> new TimelineBackgroundView.TaskSlot(t.id, t.getStartTime(), t.getEndTime()))
                    .collect(Collectors.toList());
            timelineBackground.setExistingTasks(taskSlots);

            dayHeader.setBackgroundColor(getDensityColor(plan.getDensityLevel()));

            View.OnDragListener dayDragListener = (v, event) -> {
                int[] loc = new int[2];
                v.getLocationOnScreen(loc);
                
                switch (event.getAction()) {
                    case DragEvent.ACTION_DRAG_STARTED:
                        return true;
                    case DragEvent.ACTION_DRAG_ENTERED:
                        isDraggingOver = true;
                        // Elevación suave y tint sutil uniforme
                        itemView.animate().translationZ(8f).setDuration(150).start();
                        itemView.setAlpha(0.85f);
                        
                        lastDragScreenX = loc[0] + event.getX();
                        lastDragScreenY = loc[1] + event.getY();

                        if (!plan.isExpanded()) {
                            hoverRunnable = () -> {
                                transitionApplier.run();
                                listener.onToggleExpansion(plan.getDate());
                            };
                            hoverHandler.postDelayed(hoverRunnable, DWELL_TIME);
                        }
                        return true;
                    case DragEvent.ACTION_DRAG_LOCATION:
                        float screenX = loc[0] + event.getX();
                        float screenY = loc[1] + event.getY();
                        lastDragScreenX = screenX;
                        lastDragScreenY = screenY;
                        
                        boolean globalScrollActive = listener.handleDragLocation(screenX, screenY);

                        if (plan.isExpanded() && timelineWrapper.getVisibility() == View.VISIBLE) {
                            int[] twLoc = new int[2];
                            timelineWrapper.getLocationOnScreen(twLoc);
                            float yInWrapper = screenY - twLoc[1];
                            // Si el scroll global está activo, pausamos la expansión para evitar saltos bruscos
                            if (!globalScrollActive) {
                                checkExpansion(yInWrapper);
                            } else {
                                if (expansionRunnable != null) {
                                    expansionHandler.removeCallbacks(expansionRunnable);
                                    expansionRunnable = null;
                                }
                                edgeStartTime = 0;
                            }
                        }
                        if (plan.isExpanded() && timelineBackground.isShown()) {
                            int[] tLoc = new int[2];
                            timelineBackground.getLocationOnScreen(tLoc);
                            float relY = screenY - tLoc[1];
                            timelineBackground.handleExternalDrag(relY, event);
                        }
                        return true;

                    case DragEvent.ACTION_DROP:
                        stopInternalScroll();
                        hoverHandler.removeCallbacks(hoverRunnable);
                        LocalTime droppedTime = null;
                        if (timelineBackground.isShown()) {
                            int[] tLoc = new int[2];
                            timelineBackground.getLocationOnScreen(tLoc);
                            float relY = event.getY() - (tLoc[1] - loc[1]);
                            // Sincronización: Forzar cálculo con offset de toque para coincidir exactamente con el Ghost
                            timelineBackground.handleExternalDrag(relY, event);
                            
                            if (!timelineBackground.isGhostValid()) {
                                // Drop inválido: Ignorar o ajustar no es posible aquí sin refactorizar handleManualDrop
                                // Pero el requisito dice: "si la posición es inválida, cancela el drop"
                                timelineBackground.hideGhost();
                                return true; 
                            }
                            droppedTime = timelineBackground.getLastGhostTime();
                        }
                        handleManualDrop(event, droppedTime, plan.getDate(), listener);
                        return true;

                    case DragEvent.ACTION_DRAG_EXITED:
                    case DragEvent.ACTION_DRAG_ENDED:
                        isDraggingOver = false;
                        stopInternalScroll();
                        hoverHandler.removeCallbacks(hoverRunnable);
                        itemView.animate().translationZ(0f).setDuration(200).start();
                        itemView.setAlpha(1.0f);
                        timelineBackground.hideGhost();
                        return true;
                }
                return false;
            };

            itemView.setOnDragListener(dayDragListener);
            dayHeader.setOnDragListener(dayDragListener);
            expandableLayout.setOnDragListener(dayDragListener);
            timelineBackground.setOnDragListener(dayDragListener);
            timelineWrapper.setOnDragListener(dayDragListener);
            timelineContainer.setOnDragListener(dayDragListener);
            textNoActivities.setOnDragListener(dayDragListener);

            boolean isExpanded = plan.isExpanded();
            chevron.animate().rotation(isExpanded ? 180 : 0).setDuration(250).start();

            importantIndicatorsContainer.setVisibility(View.GONE);

            if (isExpanded) {
                renderTimeline();
            }
            expandableLayout.setVisibility(isExpanded ? View.VISIBLE : View.GONE);

            dayHeader.setOnClickListener(v -> {
                if (guard.canClick()) {
                    transitionApplier.run();
                    listener.onToggleExpansion(plan.getDate());
                }
            });
        }

        void stopInternalScroll() {
            hoverHandler.removeCallbacksAndMessages(null);
            scrollHandler.removeCallbacksAndMessages(null);
            expansionHandler.removeCallbacksAndMessages(null);
            if (expansionAnimator != null) {
                expansionAnimator.cancel();
            }
            internalScrollRunnable = null;
            expansionRunnable = null;
            internalScrollSpeed = 0;
            edgeStartTime = 0;
        }

        private void checkExpansion(float yInWrapper) {
            float density = itemView.getResources().getDisplayMetrics().density;
            int threshold = (int) (50 * density); // Umbral ligeramente mayor para mejor detección
            float step = 2.0f; // Expandir 2 horas por ciclo
            
            boolean needsExpansionDown = yInWrapper > timelineWrapper.getHeight() - threshold;
            boolean needsExpansionUp = yInWrapper < threshold;

            if (needsExpansionDown || needsExpansionUp) {
                if (edgeStartTime == 0) {
                    edgeStartTime = System.currentTimeMillis();
                }
                
                if (System.currentTimeMillis() - edgeStartTime >= SCROLL_DWELL_TIME) {
                    if (expansionAnimator == null || !expansionAnimator.isRunning()) {
                        final boolean isUp = needsExpansionUp;
                        
                        // Verificar límites físicos (0-24h)
                        if (isUp && currentDynamicStart <= 0) return;
                        if (!isUp && currentDynamicEnd >= 24) return;

                        expansionAnimator = ValueAnimator.ofFloat(0, step);
                        expansionAnimator.setDuration(400); // Animación más fluida
                        expansionAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                            private float lastValue = 0;

                            @Override
                            public void onAnimationUpdate(ValueAnimator animation) {
                                float currentValue = (float) animation.getAnimatedValue();
                                float incrementalStep = currentValue - lastValue;
                                lastValue = currentValue;

                                float startDelta = 0;
                                if (isUp) {
                                    float oldStart = currentDynamicStart;
                                    currentDynamicStart = Math.max(0f, currentDynamicStart - incrementalStep);
                                    startDelta = oldStart - currentDynamicStart;
                                } else {
                                    currentDynamicEnd = Math.min(24f, currentDynamicEnd + incrementalStep);
                                }

                                // Mantener ventana mínima de 3 horas
                                if (currentDynamicEnd - currentDynamicStart < 3.0f) {
                                    if (isUp) currentDynamicEnd = Math.min(24f, currentDynamicStart + 3.0f);
                                    else currentDynamicStart = Math.max(0f, currentDynamicEnd - 3.0f);
                                }

                                updateTimelineRange(startDelta);
                            }
                        });
                        expansionAnimator.start();
                        // Reiniciamos el tiempo para permitir expansión continua si se mantiene el dedo en el borde
                        edgeStartTime = System.currentTimeMillis();
                    }
                }
            } else {
                edgeStartTime = 0;
                if (expansionAnimator != null && (!expansionAnimator.isRunning() || expansionAnimator.getAnimatedFraction() <= 0.8)) {
                    expansionAnimator.cancel();
                }
            }
        }

        private void updateTimelineRange(float startDelta) {
            if (currentPlan == null) return;
            timelineBackground.setTimeRange(currentDynamicStart, currentDynamicEnd);
            
            int hourHeightPx = TimelineMapper.dpToPx(TimelineMapper.HOUR_HEIGHT_DP, itemView.getContext());
            int contentHeight = (int)((currentDynamicEnd - currentDynamicStart) * hourHeightPx);

            // 3. Actualización de Altura Inmediata
            ViewGroup.LayoutParams wrapperParams = timelineWrapper.getLayoutParams();
            wrapperParams.height = contentHeight;
            timelineWrapper.setLayoutParams(wrapperParams);

            ViewGroup.LayoutParams scrollParams = layoutTimeline.getLayoutParams();
            scrollParams.height = contentHeight;
            layoutTimeline.setLayoutParams(scrollParams);
            
            // Recalcular posiciones de las tareas existentes para el nuevo startHour
            for (int i = 0; i < timelineContainer.getChildCount(); i++) {
                View child = timelineContainer.getChildAt(i);
                if (child.getTag() instanceof Task) {
                    Task task = (Task) child.getTag();
                    int topMargin = TimelineMapper.getTopMarginPx(task.getStartTime(), currentDynamicStart, itemView.getContext());
                    ConstraintLayout.LayoutParams lp = (ConstraintLayout.LayoutParams) child.getLayoutParams();
                    lp.topMargin = topMargin;
                    child.setLayoutParams(lp);
                }
            }

            // 4. Anclaje Visual: Si expandimos hacia arriba, compensamos con el scroll del RecyclerView
            if (startDelta > 0) {
                RecyclerView rv = findParentRecyclerView(itemView);
                if (rv != null) {
                    rv.scrollBy(0, (int) (startDelta * hourHeightPx));
                }
            }
            
            // Forzar actualización del Ghost para que siga al dedo tras el cambio de escala
            if (timelineBackground.isShown()) {
                int[] tLoc = new int[2];
                timelineBackground.getLocationOnScreen(tLoc);
                float relY = lastDragScreenY - tLoc[1];
                timelineBackground.handleExternalDrag(relY, (LocalTime) null);
            }
        }

        private RecyclerView findParentRecyclerView(View view) {
            android.view.ViewParent p = view.getParent();
            while (p != null) {
                if (p instanceof RecyclerView) return (RecyclerView) p;
                p = p.getParent();
            }
            return null;
        }


        private void handleManualDrop(DragEvent event, LocalTime targetTime, LocalDate date, OnDayPlanInteractionListener listener) {
            android.content.ClipData clipData = event.getClipData();
            if (clipData != null && clipData.getItemCount() > 0) {
                try {
                    String rawInfo = clipData.getItemAt(0).getText().toString();
                    String[] parts = rawInfo.split("\\|");
                    Long taskId = Long.parseLong(parts[0]);
                    
                    LocalTime finalTime = targetTime;
                    // Punto 1: Drop en Día Vacío (mantener hora original)
                    if (finalTime == null && parts.length > 2) {
                        try {
                            finalTime = LocalTime.parse(parts[2]);
                        } catch (Exception ignored) {}
                    }
                    if (finalTime == null) finalTime = LocalTime.of(9, 0);

                    // Punto 2: Disparar refresco (asegurar expansión para que renderTimeline actúe)
                    if (currentPlan != null && !currentPlan.isExpanded()) {
                        listener.onToggleExpansion(date);
                    }

                    listener.onTaskDropped(taskId, finalTime, date);

                    dayHeader.animate().alpha(0.5f).setDuration(100).withEndAction(() -> 
                        dayHeader.animate().alpha(1.0f).setDuration(100).start()
                    ).start();
                } catch (Exception ignored) {}
            }
        }

        private void renderTimeline() {
            DayPlan plan = currentPlan;
            OnDayPlanInteractionListener listener = currentListener;
            ClickGuard guard = currentGuard;
            if (plan == null) return;

            try {
                timelineContainer.removeAllViews();
                chipGroupAllDay.removeAllViews();

                List<Task> timedTasks = new ArrayList<>();
                for (Task task : plan.getTasks()) {
                    if (task.isHasTimeBlock() && task.getStartTime() != null && task.getEndTime() != null) {
                        timedTasks.add(task);
                    } else {
                        addAllDayChip(task, listener, guard);
                    }
                }

                boolean hasTimedTasks = !timedTasks.isEmpty();
                layoutTimeline.setVisibility(hasTimedTasks ? View.VISIBLE : View.GONE);

                boolean isDayEmpty = plan.getTasks().isEmpty();
                textNoActivities.setVisibility(isDayEmpty ? View.VISIBLE : View.GONE);
                if (isDayEmpty) {
                    textNoActivities.setText("Ninguna Actividad Para el Dia " + plan.getDayDisplayName());
                }

                if (hasTimedTasks) {
                    LocalTime earliestTime = null;
                    LocalTime latestTime = null;
                    for (Task task : timedTasks) {
                        LocalTime start = task.getStartTime();
                        LocalTime end = task.getEndTime();
                        if (earliestTime == null || start.isBefore(earliestTime)) earliestTime = start;
                        if (latestTime == null) {
                            latestTime = end;
                        } else {
                            if (end.equals(LocalTime.MIDNIGHT)) latestTime = LocalTime.MIDNIGHT;
                            else if (!latestTime.equals(LocalTime.MIDNIGHT) && end.isAfter(latestTime)) latestTime = end;
                        }
                    }

                    // 1. Cálculo del Rango Dinámico (±1:30h = ±90 min)
                    LocalTime startLimit = earliestTime.minusMinutes(90);
                    LocalTime endLimit = latestTime.plusMinutes(90);

                    // Clamp estricto entre 00 y 24
                    float dynamicStart;
                    if (earliestTime.getHour() < 2 || startLimit.isAfter(earliestTime)) {
                        dynamicStart = 0f;
                    } else {
                        dynamicStart = (float)startLimit.getHour();
                    }

                    float dynamicEnd;
                    if (latestTime.equals(LocalTime.MIDNIGHT) || endLimit.isBefore(latestTime) || endLimit.equals(LocalTime.MIDNIGHT) || latestTime.getHour() >= 22) {
                        dynamicEnd = 24f;
                    } else {
                        dynamicEnd = (float)Math.min(24, endLimit.getHour() + (endLimit.getMinute() > 0 ? 1 : 0));
                    }

                    // Límite Mínimo: 3 horas de visualización
                    if (dynamicEnd - dynamicStart < 3) {
                        if (dynamicStart > 0) dynamicStart = Math.max(0f, dynamicEnd - 3);
                        else dynamicEnd = Math.min(24f, dynamicStart + 3);
                    }

                    // 2. Configuración de la Vista con el rango dinámico ANTES de añadir bloques
                    this.currentDynamicStart = dynamicStart;
                    this.currentDynamicEnd = dynamicEnd;
                    
                    timelineBackground.setTimeRange(currentDynamicStart, currentDynamicEnd);
                    timelineBackground.setDate(plan.getDate());
                    
                    for (Task task : timedTasks) {
                        addTimelineBlock(task, currentDynamicStart, listener, guard);
                    }

                    // 1. El contenedor interno (wrapper) SIEMPRE debe tener la altura total de las horas
                    int hourHeightPx = TimelineMapper.dpToPx(TimelineMapper.HOUR_HEIGHT_DP, itemView.getContext());
                    int contentHeight = (int) ((currentDynamicEnd - currentDynamicStart) * hourHeightPx);

                    ViewGroup.LayoutParams wrapperParams = timelineWrapper.getLayoutParams();
                    wrapperParams.height = contentHeight;
                    timelineWrapper.setLayoutParams(wrapperParams);

                    // 2. El ScrollView (layoutTimeline) también tiene su altura real para que el día crezca físicamente
                    layoutTimeline.setFillViewport(true);
                    layoutTimeline.setNestedScrollingEnabled(false);
                    ViewGroup.LayoutParams scrollParams = layoutTimeline.getLayoutParams();
                    scrollParams.height = contentHeight;
                    layoutTimeline.setLayoutParams(scrollParams);
                }
            } catch (Exception e) {
                Log.e("DayViewHolder", "Error rendering timeline", e);
            }
        }

        private void addTimelineBlock(Task task, float startHour, OnDayPlanInteractionListener listener, ClickGuard guard) {
            MaterialCardView card = (MaterialCardView) LayoutInflater.from(itemView.getContext()).inflate(R.layout.item_timeline_block, timelineContainer, false);
            TextView title = card.findViewById(R.id.textTaskTitle);
            TextView time = card.findViewById(R.id.textTaskTime);
            CheckBox check = card.findViewById(R.id.checkCompleted);
            View indicator = card.findViewById(R.id.priorityIndicator);

            title.setText(task.getTitle());
            time.setText(String.format("%s - %s", 
                    task.getStartTime().format(timeFormatter), 
                    task.getEndTime().equals(LocalTime.MIDNIGHT) ? "00:00" : task.getEndTime().format(timeFormatter)));

            card.setOnTouchListener((v, event) -> {
                if (event.getAction() == MotionEvent.ACTION_DOWN) {
                    lastTouchX = event.getX();
                    lastTouchY = event.getY();
                }
                return false;
            });

            card.setOnLongClickListener(v -> {
                v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                long durationMinutes = java.time.Duration.between(task.getStartTime(), task.getEndTime()).toMinutes();
                String dragInfoStr = task.id + "|" + durationMinutes + "|" + task.getStartTime().toString() + "|" + lastTouchY;
                android.content.ClipData data = android.content.ClipData.newPlainText("task_drag_data", dragInfoStr);

                View.DragShadowBuilder shadowBuilder = new View.DragShadowBuilder(card) {
                    @Override
                    public void onProvideShadowMetrics(android.graphics.Point size, android.graphics.Point touchPoint) {
                        int shadowPadding = (int) (24 * itemView.getResources().getDisplayMetrics().density);
                        size.set(card.getWidth() + shadowPadding * 2, card.getHeight() + shadowPadding * 2);
                        touchPoint.set((int) lastTouchX + shadowPadding, (int) lastTouchY + shadowPadding);
                    }

                    @Override
                    public void onDrawShadow(Canvas canvas) {
                        int shadowPadding = (int) (24 * itemView.getResources().getDisplayMetrics().density);
                        float density = itemView.getResources().getDisplayMetrics().density;
                        
                        // Sombra uniforme y sutil que envuelve toda la tarjeta
                        Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                        shadowPaint.setColor(0x33000000); // Sutil (20% opacidad)
                        float spread = 4 * density; 
                        android.graphics.RectF rect = new android.graphics.RectF(
                                shadowPadding - spread, 
                                shadowPadding - spread,
                                canvas.getWidth() - shadowPadding + spread, 
                                canvas.getHeight() - shadowPadding + spread);
                        canvas.drawRoundRect(rect, card.getRadius() + spread, card.getRadius() + spread, shadowPaint);
                        
                        canvas.translate(shadowPadding, shadowPadding);
                        super.onDrawShadow(canvas);
                    }
                };
                card.startDragAndDrop(data, shadowBuilder, new long[]{task.id, durationMinutes, (long) lastTouchY}, 0);
                return true;
            });

            // Configuración Visual Limpia
            TypedValue typedValue = new TypedValue();
            itemView.getContext().getTheme().resolveAttribute(com.google.android.material.R.attr.colorSurface, typedValue, true);
            card.setCardBackgroundColor(ColorStateList.valueOf(typedValue.data));
            card.setStrokeWidth(0); 

            // 3. Diseño de Tarjeta: PriorityIndicator de 6dp y ocultar elementos solapados
            ViewGroup.LayoutParams indicatorParams = indicator.getLayoutParams();
            indicatorParams.width = TimelineMapper.dpToPx(6, itemView.getContext());
            indicator.setLayoutParams(indicatorParams);

            applyPriorityStyle(indicator, null, task);

            // 1. Checkbox: Visible solo para tareas con prioridad (Eventos = GONE)
            if (task.getPriority() != null) {
                check.setVisibility(View.VISIBLE);
                check.setChecked(task.isCompletada());
                applyTaskVisualState(title, card, task.isCompletada());
                check.setOnClickListener(v -> {
                    boolean isChecked = ((CheckBox)v).isChecked();
                    applyTaskVisualState(title, card, isChecked);
                    listener.onTaskStatusChanged(task, isChecked);
                });
            } else {
                check.setVisibility(View.GONE);
                // Para eventos, ocultamos el checkbox pero mantenemos el estilo visual si están completados
                applyTaskVisualState(title, card, false);
                
                if (task.isImportant()) {
                    int importantColor = getImportantColor(task.getImportantColor(), itemView);
                    card.setStrokeColor(ColorStateList.valueOf(importantColor));
                    card.setStrokeWidth(TimelineMapper.dpToPx(6, itemView.getContext()));
                }
            }

            int topMargin = TimelineMapper.getTopMarginPx(task.getStartTime(), startHour, itemView.getContext());
            int height = TimelineMapper.getHeightPx(task.getStartTime(), task.getEndTime(), itemView.getContext());

            ConstraintLayout.LayoutParams lp = new ConstraintLayout.LayoutParams(
                    ConstraintLayout.LayoutParams.MATCH_CONSTRAINT,
                    height
            );
            lp.startToStart = ConstraintLayout.LayoutParams.PARENT_ID;
            lp.endToEnd = ConstraintLayout.LayoutParams.PARENT_ID;
            lp.topToTop = ConstraintLayout.LayoutParams.PARENT_ID;
            lp.setMargins(0, topMargin, 0, 0);

            card.setLayoutParams(lp);
            card.setTag(task);
            timelineContainer.addView(card);
            card.setOnClickListener(v -> { if (guard.canClick()) listener.onTaskEdit(task); });
        }

        private void addAllDayChip(Task task, OnDayPlanInteractionListener listener, ClickGuard guard) {
            Chip chip = new Chip(itemView.getContext());
            chip.setText(task.getTitle());
            boolean isDarkMode = (itemView.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            
            if (task.getPriority() != null) {
                int color = getPriorityColor(task.getPriority(), itemView);
                
                // Solid background with priority color
                chip.setChipBackgroundColor(ColorStateList.valueOf(color));
                
                // White or Black text based on theme for contrast
                chip.setTextColor(ColorStateList.valueOf(isDarkMode ? Color.WHITE : Color.BLACK));
                
                // No border
                chip.setChipStrokeWidth(0f);

                if (task.isCompletada()) {
                    chip.setPaintFlags(chip.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
                    chip.setAlpha(0.6f);
                }
            } else {
                chip.setChipBackgroundColor(ColorStateList.valueOf(isDarkMode ? 0xFF1C1A24 : Color.WHITE));
                chip.setTextColor(isDarkMode ? Color.WHITE : Color.BLACK);
                if (task.isImportant()) {
                    int importantColor = getImportantColor(task.getImportantColor(), itemView);
                    chip.setChipStrokeColor(ColorStateList.valueOf(importantColor));
                    chip.setChipStrokeWidth(itemView.getResources().getDisplayMetrics().density * 4f);
                } else {
                    chip.setChipStrokeWidth(0f);
                }
            }
            chip.setOnClickListener(v -> { if (guard.canClick()) listener.onTaskEdit(task); });
            chipGroupAllDay.addView(chip);
        }

        private void applyPriorityStyle(View indicator, TextView label, Task task) {
            if (label != null) label.setVisibility(View.GONE);
            
            if (task.getPriority() == null) {
                if (task.isImportant()) {
                    indicator.setBackgroundColor(getImportantColor(task.getImportantColor(), itemView));
                } else {
                    indicator.setBackgroundColor(0xFFE0E0E0);
                }
            } else {
                int color = getPriorityColor(task.getPriority(), itemView);
                indicator.setBackgroundColor(color);
            }
        }

        private void applyTaskVisualState(TextView title, View block, boolean isChecked) {
            if (isChecked) {
                title.setPaintFlags(title.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
                block.setAlpha(0.6f);
            } else {
                title.setPaintFlags(title.getPaintFlags() & (~Paint.STRIKE_THRU_TEXT_FLAG));
                block.setAlpha(1.0f);
            }
        }

        private int getPriorityColor(Priority priority, View view) {
            int colorRes;
            switch (priority) {
                case HIGH: colorRes = R.color.occupancy_very_high; break;
                case MEDIUM: colorRes = R.color.occupancy_high; break;
                default: colorRes = R.color.occupancy_low; break;
            }
            return ContextCompat.getColor(view.getContext(), colorRes);
        }


        private int getDensityColor(HeatmapService.DensityLevel level) {
            int colorRes;
            switch (level) {
                case BAJA: colorRes = R.color.priority_low; break;
                case MEDIA: colorRes = R.color.priority_medium; break;
                case ALTA: 
                case MUY_ALTA: colorRes = R.color.priority_high; break;
                case NULA:
                default: 
                    boolean isDarkMode = (itemView.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
                    return isDarkMode ? 0xFF1C1A24 : Color.WHITE;
            }
            return ContextCompat.getColor(itemView.getContext(), colorRes);
        }

        private int getImportantColor(String colorName, View view) {
            if (colorName == null) return ContextCompat.getColor(view.getContext(), R.color.priority_high);
            switch (colorName) {
                case "lavender": return ContextCompat.getColor(view.getContext(), R.color.cat_lavender);
                case "blue": return ContextCompat.getColor(view.getContext(), R.color.cat_blue);
                case "cyan": return ContextCompat.getColor(view.getContext(), R.color.cat_cyan);
                case "mint": return ContextCompat.getColor(view.getContext(), R.color.cat_mint);
                case "green": return ContextCompat.getColor(view.getContext(), R.color.cat_green);
                case "yellow": return ContextCompat.getColor(view.getContext(), R.color.cat_yellow);
                case "orange": return ContextCompat.getColor(view.getContext(), R.color.cat_orange);
                case "pink": return ContextCompat.getColor(view.getContext(), R.color.cat_pink);
                case "rose": return ContextCompat.getColor(view.getContext(), R.color.cat_rose);
                default: return ContextCompat.getColor(view.getContext(), R.color.priority_high);
            }
        }
    }

    private static class DayPlanDiffCallback extends DiffUtil.ItemCallback<DayPlan> {
        @Override
        public boolean areItemsTheSame(@NonNull DayPlan oldItem, @NonNull DayPlan newItem) {
            return Objects.equals(oldItem.getDate(), newItem.getDate());
        }
        @Override
        public boolean areContentsTheSame(@NonNull DayPlan oldItem, @NonNull DayPlan newItem) {
            return oldItem.equals(newItem);
        }
    }

    public interface ClickGuard {
        boolean canClick();
    }
}
