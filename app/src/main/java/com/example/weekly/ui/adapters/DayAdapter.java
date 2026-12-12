package com.example.weekly.ui.adapters;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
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
import androidx.annotation.Nullable;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.core.widget.NestedScrollView;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.example.weekly.R;
import com.example.weekly.domain.HeatmapService;
import com.example.weekly.domain.Priority;
import com.example.weekly.domain.Task;
import com.example.weekly.ui.models.DayPlan;
import com.example.weekly.ui.utils.TimelineMapper;
import com.example.weekly.ui.utils.UiColorUtils;
import com.example.weekly.ui.views.TimelineBackgroundView;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public class DayAdapter extends ListAdapter<DayPlan, DayAdapter.DayViewHolder> {

    private static final String PAYLOAD_CONTENT_CHANGED = "payload_content";
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("d/M");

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
        return new DayViewHolder(view, listener, clickGuard, transitionApplier);
    }

    @Override
    public void onBindViewHolder(@NonNull DayViewHolder holder, int position) {
        holder.bind(getItem(position));
    }

    @Override
    public void onBindViewHolder(@NonNull DayViewHolder holder, int position, @NonNull List<Object> payloads) {
        if (!payloads.isEmpty()) {
            holder.bind(getItem(position));
            return;
        }
        super.onBindViewHolder(holder, position, payloads);
    }

    @Override
    public void onViewRecycled(@NonNull DayViewHolder holder) {
        super.onViewRecycled(holder);
        holder.stopInternalScroll();
    }

    @Override
    public void onViewDetachedFromWindow(@NonNull DayViewHolder holder) {
        super.onViewDetachedFromWindow(holder);
        holder.stopInternalScroll();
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

        private final OnDayPlanInteractionListener currentListener;
        private final ClickGuard currentGuard;
        private final Runnable transitionApplier;
        private final LayoutInflater inflater;

        // Valores pre-cacheados para evitar consultas de tema/densidad por cada tarjeta
        private final float density;
        private final int hourHeightPx;
        private final int indicatorWidthPx;
        private final int importantStrokePx;
        private final int colorSurface;
        private final boolean isDarkMode;
        private final int chipEventBgColor;

        // Pool y caché incremental de vistas para evitar removeAllViews() + inflate() en cada bind
        private final Map<Long, MaterialCardView> activeBlocks = new HashMap<>();
        private final Deque<MaterialCardView> recycledBlocks = new ArrayDeque<>();
        private final Map<Long, Chip> activeChips = new HashMap<>();
        private final Deque<Chip> recycledChips = new ArrayDeque<>();
        private final int[] tempLoc = new int[2];
        private final int[] tempTargetLoc = new int[2];

        private float lastTouchX, lastTouchY;
        private DayPlan currentPlan;
        private float lastDragScreenY;

        // Handler único por ViewHolder (antes había 3) limpiado en onViewRecycled/onViewDetachedFromWindow
        private final Handler uiHandler = new Handler(Looper.getMainLooper());
        private Runnable hoverRunnable;
        private static final long DWELL_TIME = 450;

        private float currentDynamicStart = 0;
        private float currentDynamicEnd = 24;
        private ValueAnimator expansionAnimator;
        private long edgeStartTime = 0;
        private static final long SCROLL_DWELL_TIME = 400;

        public DayViewHolder(
                @NonNull View itemView,
                OnDayPlanInteractionListener listener,
                ClickGuard guard,
                Runnable transitionApplier
        ) {
            super(itemView);
            this.currentListener = listener;
            this.currentGuard = guard;
            this.transitionApplier = transitionApplier;

            Context ctx = itemView.getContext();
            this.inflater = LayoutInflater.from(ctx);
            this.density = itemView.getResources().getDisplayMetrics().density;
            this.hourHeightPx = TimelineMapper.dpToPx(TimelineMapper.HOUR_HEIGHT_DP, ctx);
            this.indicatorWidthPx = TimelineMapper.dpToPx(6, ctx);
            this.importantStrokePx = TimelineMapper.dpToPx(6, ctx);
            this.colorSurface = UiColorUtils.getThemeColor(ctx, com.google.android.material.R.attr.colorSurface);
            this.isDarkMode = UiColorUtils.isDarkMode(ctx);
            this.chipEventBgColor = isDarkMode
                    ? androidx.core.content.ContextCompat.getColor(ctx, R.color.background_dark)
                    : androidx.core.content.ContextCompat.getColor(ctx, R.color.md_theme_light_surface);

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

            setupStaticListeners();
        }

        /**
         * Registra los listeners una única vez en la vida del ViewHolder, leyendo `currentPlan` dinámicamente.
         */
        private void setupStaticListeners() {
            dayHeader.setOnClickListener(v -> {
                if (currentPlan != null && currentGuard.canClick()) {
                    transitionApplier.run();
                    currentListener.onToggleExpansion(currentPlan.getDate());
                }
            });

            View.OnDragListener dayDragListener = (v, event) -> {
                DayPlan plan = currentPlan;
                if (plan == null) return false;

                v.getLocationOnScreen(tempLoc);

                switch (event.getAction()) {
                    case DragEvent.ACTION_DRAG_STARTED:
                        return true;
                    case DragEvent.ACTION_DRAG_ENTERED:
                        itemView.animate().translationZ(8f).setDuration(150).start();
                        itemView.setAlpha(0.85f);
                        lastDragScreenY = tempLoc[1] + event.getY();

                        if (!plan.isExpanded()) {
                            if (hoverRunnable != null) {
                                uiHandler.removeCallbacks(hoverRunnable);
                            }
                            final LocalDate hoverDate = plan.getDate();
                            hoverRunnable = () -> {
                                transitionApplier.run();
                                currentListener.onToggleExpansion(hoverDate);
                            };
                            uiHandler.postDelayed(hoverRunnable, DWELL_TIME);
                        }
                        return true;
                    case DragEvent.ACTION_DRAG_LOCATION:
                        float screenX = tempLoc[0] + event.getX();
                        float screenY = tempLoc[1] + event.getY();
                        lastDragScreenY = screenY;

                        boolean globalScrollActive = currentListener.handleDragLocation(screenX, screenY);

                        if (plan.isExpanded() && timelineWrapper.getVisibility() == View.VISIBLE) {
                            timelineWrapper.getLocationOnScreen(tempTargetLoc);
                            float yInWrapper = screenY - tempTargetLoc[1];
                            if (!globalScrollActive) {
                                checkExpansion(yInWrapper);
                            } else {
                                edgeStartTime = 0;
                            }
                        }
                        if (plan.isExpanded() && timelineBackground.isShown()) {
                            timelineBackground.getLocationOnScreen(tempTargetLoc);
                            float relY = screenY - tempTargetLoc[1];
                            timelineBackground.handleExternalDrag(relY, event);
                        }
                        return true;

                    case DragEvent.ACTION_DROP:
                        stopInternalScroll();
                        LocalTime droppedTime = null;
                        if (timelineBackground.isShown()) {
                            timelineBackground.getLocationOnScreen(tempTargetLoc);
                            float relY = event.getY() - (tempTargetLoc[1] - tempLoc[1]);
                            timelineBackground.handleExternalDrag(relY, event);

                            if (!timelineBackground.isGhostValid()) {
                                timelineBackground.hideGhost();
                                return true;
                            }
                            droppedTime = timelineBackground.getLastGhostTime();
                        }
                        handleManualDrop(event, droppedTime, plan.getDate(), currentListener);
                        return true;

                    case DragEvent.ACTION_DRAG_EXITED:
                    case DragEvent.ACTION_DRAG_ENDED:
                        stopInternalScroll();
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
        }

        public void bind(DayPlan plan) {
            this.currentPlan = plan;

            textDayName.setText(plan.getDayDisplayName());
            textDate.setText(plan.getDate().format(DATE_FORMATTER));

            List<Task> tasks = plan.getTasks();
            List<TimelineBackgroundView.TaskSlot> taskSlots = new ArrayList<>();
            for (int i = 0, size = tasks.size(); i < size; i++) {
                Task t = tasks.get(i);
                if (t.isHasTimeBlock() && t.getStartTime() != null && t.getEndTime() != null) {
                    taskSlots.add(new TimelineBackgroundView.TaskSlot(t.id != null ? t.id : -1L, t.getStartTime(), t.getEndTime()));
                }
            }
            timelineBackground.setExistingTasks(taskSlots);

            dayHeader.setBackgroundColor(UiColorUtils.getDensityColor(itemView.getContext(), plan.getDensityLevel()));

            boolean isExpanded = plan.isExpanded();
            chevron.animate().rotation(isExpanded ? 180 : 0).setDuration(250).start();
            importantIndicatorsContainer.setVisibility(View.GONE);

            if (isExpanded) {
                renderTimeline();
                expandableLayout.setVisibility(View.VISIBLE);
            } else {
                expandableLayout.setVisibility(View.GONE);
                timelineBackground.setDate(null); // Detiene el ticker si el día está colapsado
            }
        }

        void stopInternalScroll() {
            uiHandler.removeCallbacksAndMessages(null);
            if (expansionAnimator != null) {
                expansionAnimator.cancel();
            }
            hoverRunnable = null;
            edgeStartTime = 0;
        }

        private void checkExpansion(float yInWrapper) {
            int threshold = (int) (50 * density);
            float step = 2.0f;

            boolean needsExpansionDown = yInWrapper > timelineWrapper.getHeight() - threshold;
            boolean needsExpansionUp = yInWrapper < threshold;

            if (needsExpansionDown || needsExpansionUp) {
                if (edgeStartTime == 0) {
                    edgeStartTime = System.currentTimeMillis();
                }

                if (System.currentTimeMillis() - edgeStartTime >= SCROLL_DWELL_TIME) {
                    if (expansionAnimator == null || !expansionAnimator.isRunning()) {
                        final boolean isUp = needsExpansionUp;

                        if (isUp && currentDynamicStart <= 0) return;
                        if (!isUp && currentDynamicEnd >= 24) return;

                        expansionAnimator = ValueAnimator.ofFloat(0, step);
                        expansionAnimator.setDuration(400);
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

                                if (currentDynamicEnd - currentDynamicStart < 3.0f) {
                                    if (isUp) currentDynamicEnd = Math.min(24f, currentDynamicStart + 3.0f);
                                    else currentDynamicStart = Math.max(0f, currentDynamicEnd - 3.0f);
                                }

                                updateTimelineRange(startDelta);
                            }
                        });
                        expansionAnimator.start();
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

            int contentHeight = (int) ((currentDynamicEnd - currentDynamicStart) * hourHeightPx);

            ViewGroup.LayoutParams wrapperParams = timelineWrapper.getLayoutParams();
            if (wrapperParams.height != contentHeight) {
                wrapperParams.height = contentHeight;
                timelineWrapper.setLayoutParams(wrapperParams);
            }

            ViewGroup.LayoutParams scrollParams = layoutTimeline.getLayoutParams();
            if (scrollParams.height != contentHeight) {
                scrollParams.height = contentHeight;
                layoutTimeline.setLayoutParams(scrollParams);
            }

            // Recalcular posiciones de las tareas activas para el nuevo startHour
            for (MaterialCardView card : activeBlocks.values()) {
                BlockHolder holder = (BlockHolder) card.getTag();
                if (holder != null && holder.task != null) {
                    int topMargin = TimelineMapper.getTopMarginPx(holder.task.getStartTime(), currentDynamicStart, itemView.getContext());
                    ConstraintLayout.LayoutParams lp = (ConstraintLayout.LayoutParams) card.getLayoutParams();
                    if (lp.topMargin != topMargin) {
                        lp.topMargin = topMargin;
                        card.setLayoutParams(lp);
                    }
                }
            }

            if (startDelta > 0) {
                RecyclerView rv = findParentRecyclerView(itemView);
                if (rv != null) {
                    rv.scrollBy(0, (int) (startDelta * hourHeightPx));
                }
            }

            if (timelineBackground.isShown()) {
                timelineBackground.getLocationOnScreen(tempTargetLoc);
                float relY = lastDragScreenY - tempTargetLoc[1];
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
                    if (finalTime == null && parts.length > 2) {
                        try {
                            finalTime = LocalTime.parse(parts[2]);
                        } catch (Exception ignored) {}
                    }
                    if (finalTime == null) finalTime = LocalTime.of(9, 0);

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
            if (plan == null) return;

            try {
                List<Task> timedTasks = new ArrayList<>();
                List<Task> allDayTasks = new ArrayList<>();
                for (Task task : plan.getTasks()) {
                    if (task.isHasTimeBlock() && task.getStartTime() != null && task.getEndTime() != null) {
                        timedTasks.add(task);
                    } else {
                        allDayTasks.add(task);
                    }
                }

                reconcileAllDayChips(allDayTasks);

                boolean hasTimedTasks = !timedTasks.isEmpty();
                layoutTimeline.setVisibility(hasTimedTasks ? View.VISIBLE : View.GONE);

                boolean isDayEmpty = plan.getTasks().isEmpty();
                textNoActivities.setVisibility(isDayEmpty ? View.VISIBLE : View.GONE);
                if (isDayEmpty) {
                    textNoActivities.setText("Ninguna Actividad Para el Dia " + plan.getDayDisplayName());
                }

                if (!hasTimedTasks) {
                    recycleAllBlocks();
                    timelineBackground.setDate(null);
                    return;
                }

                LocalTime earliestTime = null;
                LocalTime latestTime = null;
                for (Task task : timedTasks) {
                    LocalTime start = task.getStartTime();
                    LocalTime end = task.getEndTime();
                    if (earliestTime == null || start.isBefore(earliestTime)) earliestTime = start;
                    if (latestTime == null) {
                        latestTime = end;
                    } else if (end.equals(LocalTime.MIDNIGHT)) {
                        latestTime = LocalTime.MIDNIGHT;
                    } else if (!latestTime.equals(LocalTime.MIDNIGHT) && end.isAfter(latestTime)) {
                        latestTime = end;
                    }
                }

                // 1. Cálculo del Rango Dinámico (±1:30h = ±90 min)
                LocalTime startLimit = earliestTime.minusMinutes(90);
                LocalTime endLimit = latestTime.plusMinutes(90);

                float dynamicStart;
                if (earliestTime.getHour() < 2 || startLimit.isAfter(earliestTime)) {
                    dynamicStart = 0f;
                } else {
                    dynamicStart = (float) startLimit.getHour();
                }

                float dynamicEnd;
                if (latestTime.equals(LocalTime.MIDNIGHT) || endLimit.isBefore(latestTime) || endLimit.equals(LocalTime.MIDNIGHT) || latestTime.getHour() >= 22) {
                    dynamicEnd = 24f;
                } else {
                    dynamicEnd = (float) Math.min(24, endLimit.getHour() + (endLimit.getMinute() > 0 ? 1 : 0));
                }

                if (dynamicEnd - dynamicStart < 3) {
                    if (dynamicStart > 0) dynamicStart = Math.max(0f, dynamicEnd - 3);
                    else dynamicEnd = Math.min(24f, dynamicStart + 3);
                }

                this.currentDynamicStart = dynamicStart;
                this.currentDynamicEnd = dynamicEnd;

                timelineBackground.setTimeRange(currentDynamicStart, currentDynamicEnd);
                timelineBackground.setDate(plan.getDate());

                reconcileTimelineBlocks(timedTasks, currentDynamicStart);

                int contentHeight = (int) ((currentDynamicEnd - currentDynamicStart) * hourHeightPx);

                ViewGroup.LayoutParams wrapperParams = timelineWrapper.getLayoutParams();
                if (wrapperParams.height != contentHeight) {
                    wrapperParams.height = contentHeight;
                    timelineWrapper.setLayoutParams(wrapperParams);
                }

                layoutTimeline.setFillViewport(true);
                layoutTimeline.setNestedScrollingEnabled(false);
                ViewGroup.LayoutParams scrollParams = layoutTimeline.getLayoutParams();
                if (scrollParams.height != contentHeight) {
                    scrollParams.height = contentHeight;
                    layoutTimeline.setLayoutParams(scrollParams);
                }
            } catch (Exception e) {
                Log.e("DayViewHolder", "Error rendering timeline", e);
            }
        }

        private void recycleAllBlocks() {
            if (activeBlocks.isEmpty()) return;
            for (MaterialCardView card : activeBlocks.values()) {
                timelineContainer.removeView(card);
                recycledBlocks.push(card);
            }
            activeBlocks.clear();
        }

        private void reconcileTimelineBlocks(List<Task> timedTasks, float startHour) {
            Set<Long> nextIds = new HashSet<>(timedTasks.size());
            for (Task task : timedTasks) {
                nextIds.add(getStableTaskKey(task));
            }

            // Devolver al pool solo los bloques que ya no están en este día
            Iterator<Map.Entry<Long, MaterialCardView>> it = activeBlocks.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<Long, MaterialCardView> entry = it.next();
                if (!nextIds.contains(entry.getKey())) {
                    timelineContainer.removeView(entry.getValue());
                    recycledBlocks.push(entry.getValue());
                    it.remove();
                }
            }

            for (Task task : timedTasks) {
                long key = getStableTaskKey(task);
                MaterialCardView card = activeBlocks.get(key);
                boolean isNewAttachment = false;
                if (card == null) {
                    card = obtainTimelineBlockCard();
                    activeBlocks.put(key, card);
                    isNewAttachment = true;
                }
                bindTimelineBlock(card, task, startHour);
                if (isNewAttachment) {
                    timelineContainer.addView(card);
                }
            }
        }

        private MaterialCardView obtainTimelineBlockCard() {
            MaterialCardView card = recycledBlocks.poll();
            if (card != null) {
                return card;
            }
            card = (MaterialCardView) inflater.inflate(R.layout.item_timeline_block, timelineContainer, false);
            BlockHolder holder = new BlockHolder(card);

            ViewGroup.LayoutParams indicatorParams = holder.indicator.getLayoutParams();
            indicatorParams.width = indicatorWidthPx;
            holder.indicator.setLayoutParams(indicatorParams);

            card.setCardBackgroundColor(ColorStateList.valueOf(colorSurface));

            card.setOnTouchListener((v, event) -> {
                if (event.getAction() == MotionEvent.ACTION_DOWN) {
                    lastTouchX = event.getX();
                    lastTouchY = event.getY();
                }
                return false;
            });

            final MaterialCardView finalCard = card;
            card.setOnLongClickListener(v -> {
                Task t = holder.task;
                if (t == null || t.id == null || t.getStartTime() == null || t.getEndTime() == null) return false;
                v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);

                long durationMinutes = t.getEndTime().equals(LocalTime.MIDNIGHT)
                        ? (1440L - (t.getStartTime().getHour() * 60L + t.getStartTime().getMinute()))
                        : java.time.Duration.between(t.getStartTime(), t.getEndTime()).toMinutes();
                if (durationMinutes <= 0) durationMinutes = 60;

                String dragInfoStr = t.id + "|" + durationMinutes + "|" + t.getStartTime().toString() + "|" + lastTouchY;
                android.content.ClipData data = android.content.ClipData.newPlainText("task_drag_data", dragInfoStr);

                View.DragShadowBuilder shadowBuilder = new View.DragShadowBuilder(finalCard) {
                    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                    private final android.graphics.RectF shadowRect = new android.graphics.RectF();

                    {
                        shadowPaint.setColor(0x33000000);
                    }

                    @Override
                    public void onProvideShadowMetrics(android.graphics.Point size, android.graphics.Point touchPoint) {
                        int shadowPadding = (int) (24 * density);
                        size.set(finalCard.getWidth() + shadowPadding * 2, finalCard.getHeight() + shadowPadding * 2);
                        touchPoint.set((int) lastTouchX + shadowPadding, (int) lastTouchY + shadowPadding);
                    }

                    @Override
                    public void onDrawShadow(Canvas canvas) {
                        int shadowPadding = (int) (24 * density);
                        float spread = 4 * density;
                        shadowRect.set(
                                shadowPadding - spread,
                                shadowPadding - spread,
                                canvas.getWidth() - shadowPadding + spread,
                                canvas.getHeight() - shadowPadding + spread
                        );
                        canvas.drawRoundRect(shadowRect, finalCard.getRadius() + spread, finalCard.getRadius() + spread, shadowPaint);
                        canvas.translate(shadowPadding, shadowPadding);
                        super.onDrawShadow(canvas);
                    }
                };
                finalCard.startDragAndDrop(data, shadowBuilder, new long[]{t.id, durationMinutes, (long) lastTouchY}, 0);
                return true;
            });

            card.setOnClickListener(v -> {
                if (holder.task != null && currentGuard.canClick()) {
                    currentListener.onTaskEdit(holder.task);
                }
            });

            holder.check.setOnClickListener(v -> {
                if (holder.task != null) {
                    boolean isChecked = ((CheckBox) v).isChecked();
                    applyTaskVisualState(holder.title, finalCard, isChecked);
                    currentListener.onTaskStatusChanged(holder.task, isChecked);
                }
            });

            ConstraintLayout.LayoutParams lp = new ConstraintLayout.LayoutParams(
                    ConstraintLayout.LayoutParams.MATCH_CONSTRAINT,
                    0
            );
            lp.startToStart = ConstraintLayout.LayoutParams.PARENT_ID;
            lp.endToEnd = ConstraintLayout.LayoutParams.PARENT_ID;
            lp.topToTop = ConstraintLayout.LayoutParams.PARENT_ID;
            card.setLayoutParams(lp);
            card.setTag(holder);
            return card;
        }

        private void bindTimelineBlock(MaterialCardView card, Task task, float startHour) {
            BlockHolder holder = (BlockHolder) card.getTag();
            holder.task = task;

            holder.title.setText(task.getTitle());
            holder.time.setText(String.format("%s - %s",
                    task.getStartTime().format(TIME_FORMATTER),
                    task.getEndTime().equals(LocalTime.MIDNIGHT) ? "00:00" : task.getEndTime().format(TIME_FORMATTER)));

            // Reset explícito de estilo para reciclaje seguro (Engram 003)
            card.setStrokeWidth(0);
            applyPriorityStyle(holder.indicator, null, task);

            if (task.getPriority() != null) {
                holder.check.setVisibility(View.VISIBLE);
                holder.check.setChecked(task.isCompletada());
                applyTaskVisualState(holder.title, card, task.isCompletada());
            } else {
                holder.check.setVisibility(View.GONE);
                applyTaskVisualState(holder.title, card, false);

                if (task.isImportant()) {
                    int importantColor = getImportantColor(task.getImportantColor(), itemView);
                    card.setStrokeColor(ColorStateList.valueOf(importantColor));
                    card.setStrokeWidth(importantStrokePx);
                }
            }

            int topMargin = TimelineMapper.getTopMarginPx(task.getStartTime(), startHour, itemView.getContext());
            int height = TimelineMapper.getHeightPx(task.getStartTime(), task.getEndTime(), itemView.getContext());

            ConstraintLayout.LayoutParams lp = (ConstraintLayout.LayoutParams) card.getLayoutParams();
            if (lp.height != height || lp.topMargin != topMargin) {
                lp.height = height;
                lp.topMargin = topMargin;
                card.setLayoutParams(lp);
            }
        }

        private void reconcileAllDayChips(List<Task> allDayTasks) {
            Set<Long> nextIds = new HashSet<>(allDayTasks.size());
            for (Task task : allDayTasks) {
                nextIds.add(getStableTaskKey(task));
            }

            Iterator<Map.Entry<Long, Chip>> it = activeChips.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<Long, Chip> entry = it.next();
                if (!nextIds.contains(entry.getKey())) {
                    chipGroupAllDay.removeView(entry.getValue());
                    recycledChips.push(entry.getValue());
                    it.remove();
                }
            }

            for (Task task : allDayTasks) {
                long key = getStableTaskKey(task);
                Chip chip = activeChips.get(key);
                boolean isNewAttachment = false;
                if (chip == null) {
                    chip = recycledChips.poll();
                    if (chip == null) {
                        chip = new Chip(itemView.getContext());
                    }
                    activeChips.put(key, chip);
                    isNewAttachment = true;
                }
                bindAllDayChip(chip, task);
                if (isNewAttachment) {
                    chipGroupAllDay.addView(chip);
                }
            }
        }

        private void bindAllDayChip(Chip chip, Task task) {
            chip.setText(task.getTitle());
            // Reset explícito de estado visual para evitar contaminación por reciclaje (Engram 003)
            chip.setPaintFlags(chip.getPaintFlags() & (~Paint.STRIKE_THRU_TEXT_FLAG));
            chip.setAlpha(1.0f);
            chip.setChipStrokeWidth(0f);

            if (task.getPriority() != null) {
                int color = getPriorityColor(task.getPriority(), itemView);
                chip.setChipBackgroundColor(ColorStateList.valueOf(color));
                chip.setTextColor(ColorStateList.valueOf(isDarkMode ? Color.WHITE : Color.BLACK));

                if (task.isCompletada()) {
                    chip.setPaintFlags(chip.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
                    chip.setAlpha(0.6f);
                }
            } else {
                chip.setChipBackgroundColor(ColorStateList.valueOf(chipEventBgColor));
                chip.setTextColor(isDarkMode ? Color.WHITE : Color.BLACK);
                if (task.isImportant()) {
                    int importantColor = getImportantColor(task.getImportantColor(), itemView);
                    chip.setChipStrokeColor(ColorStateList.valueOf(importantColor));
                    chip.setChipStrokeWidth(density * 4f);
                }
            }
            chip.setTag(task);
            chip.setOnClickListener(v -> {
                Task boundTask = (Task) v.getTag();
                if (boundTask != null && currentGuard.canClick()) {
                    currentListener.onTaskEdit(boundTask);
                }
            });
        }

        private long getStableTaskKey(Task task) {
            return task.id != null ? task.id : System.identityHashCode(task);
        }

        private void applyPriorityStyle(View indicator, TextView label, Task task) {
            if (label != null) label.setVisibility(View.GONE);

            if (task.getPriority() == null) {
                if (task.isImportant()) {
                    indicator.setBackgroundColor(getImportantColor(task.getImportantColor(), itemView));
                } else {
                    indicator.setBackgroundColor(UiColorUtils.getNeutralEventColor(itemView.getContext()));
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
            return UiColorUtils.getOccupancyPriorityColor(view.getContext(), priority);
        }

        private int getImportantColor(String colorName, View view) {
            return UiColorUtils.getImportantColor(view.getContext(), colorName, R.color.priority_high);
        }

        private static class BlockHolder {
            final TextView title;
            final TextView time;
            final CheckBox check;
            final View indicator;
            Task task;

            BlockHolder(MaterialCardView card) {
                this.title = card.findViewById(R.id.textTaskTitle);
                this.time = card.findViewById(R.id.textTaskTime);
                this.check = card.findViewById(R.id.checkCompleted);
                this.indicator = card.findViewById(R.id.priorityIndicator);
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

        @Nullable
        @Override
        public Object getChangePayload(@NonNull DayPlan oldItem, @NonNull DayPlan newItem) {
            return PAYLOAD_CONTENT_CHANGED;
        }
    }

    public interface ClickGuard {
        boolean canClick();
    }
}
