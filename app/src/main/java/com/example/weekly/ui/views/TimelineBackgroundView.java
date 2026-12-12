package com.example.weekly.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.util.Log;
import android.util.TypedValue;
import android.view.DragEvent;
import android.view.View;

import androidx.core.content.ContextCompat;

import com.google.android.material.color.MaterialColors;
import com.example.weekly.R;
import com.example.weekly.ui.utils.TimelineMapper;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

public class TimelineBackgroundView extends View {
    private Paint linePaint;
    private Paint dashPaint;
    private Paint textPaint;

    private Paint indicatorBgPaint;
    private Paint indicatorTextPaint;
    private RectF indicatorRect = new RectF();

    private Paint ghostPaint;
    private Paint ghostBorderPaint;
    private RectF ghostRect = new RectF();
    private boolean showGhost = false;
    private boolean isGhostValid = true;
    private LocalTime lastValidatedTime = LocalTime.of(9, 0);

    private float dragY;
    private float touchOffsetY = 0;

    private long currentDraggingId = -1;
    private int currentDraggingDuration = 60;

    private List<TaskSlot> existingTasks = new java.util.ArrayList<>();

    private int hourHeight;
    private float labelPadding;
    private float labelWidth;
    private float cornerRadius;

    private float startHour = 0;
    private float endHour = 24;
    private LocalDate date;
    private int outlineColor;
    private int primaryColor;
    private int errorColor;

    public static class TaskSlot {
        public long id;
        public LocalTime start;
        public LocalTime end;

        public TaskSlot(long id, LocalTime start, LocalTime end) {
            this.id = id;
            this.start = start;
            this.end = end;
        }
    }

    public void setExistingTasks(List<TaskSlot> slots) {
        this.existingTasks = slots != null ? slots : new ArrayList<>();
        if (showGhost) {
            // Revalidar inmediatamente al cambiar de día/tareas para evitar bloqueo en rojo
            LocalTime timeAtPos = calculateTimeFromY(dragY - touchOffsetY);
            ValidationResult result = validatePosition(timeAtPos, currentDraggingId, currentDraggingDuration);
            isGhostValid = result.isValid;

            // Actualizar el rect con el posible nuevo startHour o tareas
            float top = TimelineMapper.getTopMarginPx(result.suggestedStart, startHour, getContext());
            float height = TimelineMapper.getHeightPx(currentDraggingDuration, getContext());
            ghostRect.set(labelWidth, top, getWidth(), top + height);
        }
        invalidate();
    }

    private static final String[] HOUR_LABELS = new String[25];
    static {
        for (int i = 0; i < 24; i++) {
            HOUR_LABELS[i] = String.format(java.util.Locale.US, "%02d:00", i);
        }
        HOUR_LABELS[24] = "00:00";
    }

    private float stroke1Px;
    private float stroke2Px;
    private float ghostLabelPadXPx;
    private float ghostLabelHeightPx;
    private float nowLabelPadXPx;
    private float nowLabelHeightPx;
    private boolean isTickerRunning = false;

    private final DateTimeFormatter timeFormatter = DateTimeFormatter.ofPattern("HH:mm");

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable updateTimeRunnable = new Runnable() {
        @Override
        public void run() {
            if (!shouldTickTime()) {
                isTickerRunning = false;
                return;
            }
            invalidate();
            handler.postDelayed(this, 60000);
        }
    };

    public TimelineBackgroundView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        // Colores de la paleta de la app - Usamos MaterialColors para consistencia entre temas claro/oscuro
        primaryColor = MaterialColors.getColor(this, com.google.android.material.R.attr.colorPrimary);
        primaryColor = (primaryColor & 0x00FFFFFF) | 0x88000000; // Lila traslúcido (aprox. 53% alpha)

        errorColor = 0x88FF0000;   // Rojo traslúcido para Ghost Inválido

        // Intentar obtener colorOutlineVariant, con fallbacks para asegurar visibilidad de las líneas de tiempo
        outlineColor = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOutlineVariant,
                MaterialColors.getColor(this, com.google.android.material.R.attr.colorOutline, Color.LTGRAY));

        int textColor = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY);

        stroke1Px = TimelineMapper.dpToPx(1, getContext());
        stroke2Px = TimelineMapper.dpToPx(2, getContext());
        ghostLabelPadXPx = TimelineMapper.dpToPx(10, getContext());
        ghostLabelHeightPx = TimelineMapper.dpToPx(16, getContext());
        nowLabelPadXPx = TimelineMapper.dpToPx(12, getContext());
        nowLabelHeightPx = TimelineMapper.dpToPx(18, getContext());

        linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        linePaint.setColor(outlineColor);
        linePaint.setStrokeWidth(stroke1Px);

        dashPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        dashPaint.setColor(outlineColor);
        dashPaint.setStyle(Paint.Style.STROKE);
        dashPaint.setStrokeWidth(stroke1Px);
        dashPaint.setPathEffect(new DashPathEffect(new float[]{10, 10}, 0));

        textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        textPaint.setColor(textColor);
        textPaint.setTextSize(TimelineMapper.dpToPx(12, getContext()));
        textPaint.setTextAlign(Paint.Align.RIGHT);

        indicatorBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        indicatorBgPaint.setColor(primaryColor);
        indicatorBgPaint.setStyle(Paint.Style.FILL);

        indicatorTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        indicatorTextPaint.setColor(Color.WHITE);
        indicatorTextPaint.setTextSize(TimelineMapper.dpToPx(11, getContext()));
        indicatorTextPaint.setTextAlign(Paint.Align.CENTER);
        indicatorTextPaint.setFakeBoldText(true);

        hourHeight = TimelineMapper.dpToPx(TimelineMapper.HOUR_HEIGHT_DP, getContext());
        labelPadding = TimelineMapper.dpToPx(8, getContext());
        labelWidth = TimelineMapper.dpToPx(60, getContext());
        cornerRadius = TimelineMapper.dpToPx(8, getContext());

        ghostPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        ghostPaint.setStyle(Paint.Style.FILL);

        ghostBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        ghostBorderPaint.setStyle(Paint.Style.STROKE);
        ghostBorderPaint.setStrokeWidth(TimelineMapper.dpToPx(1.5f, getContext()));
    }

    private boolean shouldTickTime() {
        return isAttachedToWindow() && isShown() && date != null && date.equals(LocalDate.now());
    }

    private void updateTimeTicker() {
        if (shouldTickTime()) {
            if (!isTickerRunning) {
                isTickerRunning = true;
                handler.removeCallbacks(updateTimeRunnable);
                handler.postDelayed(updateTimeRunnable, 60000);
            }
        } else if (isTickerRunning) {
            isTickerRunning = false;
            handler.removeCallbacks(updateTimeRunnable);
        }
    }

    public void setTimeRange(float start, float end) {
        if (this.startHour == start && this.endHour == end) return;
        this.startHour = start;
        this.endHour = end;
        requestLayout();
        invalidate();
    }

    public void setDate(LocalDate date) {
        this.date = date;
        updateTimeTicker();
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        // Altura proporcional a las horas visibles
        int height = (int) ((endHour - startHour) * hourHeight);
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updateTimeTicker();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        isTickerRunning = false;
        handler.removeCallbacks(updateTimeRunnable);
    }

    @Override
    protected void onVisibilityChanged(@androidx.annotation.NonNull View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        updateTimeTicker();
    }

    public interface OnTimeSlotDroppedListener {
        void onTimeSlotDropped(LocalTime startTime, DragEvent event);
        void onDragLocation(View v, DragEvent event);
    }

    private OnTimeSlotDroppedListener onTimeSlotDroppedListener;

    public void setOnTimeSlotDroppedListener(OnTimeSlotDroppedListener listener) {
        this.onTimeSlotDroppedListener = listener;
        if (listener != null) {
            setupDragListener();
        } else {
            setOnDragListener(null);
        }
    }

    private void setupDragListener() {
        setOnDragListener((v, event) -> {
            switch (event.getAction()) {
                case DragEvent.ACTION_DRAG_STARTED:
                    extractDragData(event);
                    showGhost = true;
                    return true;
                case DragEvent.ACTION_DRAG_ENTERED:
                    return true;
                case DragEvent.ACTION_DRAG_LOCATION:
                    dragY = event.getY();

                    LocalTime timeAtPos = calculateTimeFromY(dragY - touchOffsetY);
                    ValidationResult result = validatePosition(timeAtPos, currentDraggingId, currentDraggingDuration);

                    isGhostValid = result.isValid;
                    lastValidatedTime = result.suggestedStart;
                    LocalTime finalTime = result.suggestedStart;

                    // Actualizar Rect del Ghost
                    float top = TimelineMapper.getTopMarginPx(finalTime, startHour, getContext());
                    float height = TimelineMapper.getHeightPx(currentDraggingDuration, getContext());
                    float bottom = top + height;
                    ghostRect.set(labelWidth, top, getWidth(), bottom);

                    // Actualizar color basado en validez
                    int borderColor = isGhostValid ? (primaryColor | 0xFF000000) : (errorColor | 0xFF000000);
                    ghostPaint.setColor(isGhostValid ? primaryColor : errorColor);
                    ghostBorderPaint.setColor(borderColor);
                    ghostBorderPaint.setAlpha(255);

                    invalidate();
                    if (onTimeSlotDroppedListener != null) {
                        onTimeSlotDroppedListener.onDragLocation(v, event);
                    }
                    return true;
                case DragEvent.ACTION_DROP:
                    if (isGhostValid && onTimeSlotDroppedListener != null) {
                        onTimeSlotDroppedListener.onTimeSlotDropped(getTimeAtPosition(ghostRect.top), event);
                    }
                    showGhost = false;
                    invalidate();
                    return true;
                case DragEvent.ACTION_DRAG_EXITED:
                case DragEvent.ACTION_DRAG_ENDED:
                    showGhost = false;
                    invalidate();
                    return true;
            }
            return false;
        });
    }

    public void extractDragData(DragEvent event) {
        if (event == null) return;
        try {
            if (event.getLocalState() instanceof long[]) {
                long[] state = (long[]) event.getLocalState();
                currentDraggingId = state[0];
                currentDraggingDuration = (int) state[1];
                touchOffsetY = (float) state[2];
            } else {
                android.content.ClipData data = event.getClipData();
                if (data != null && data.getItemCount() > 0) {
                    String raw = data.getItemAt(0).getText().toString();
                    String[] parts = raw.split("\\|");
                    if (parts.length >= 2) {
                        currentDraggingId = Long.parseLong(parts[0]);
                        currentDraggingDuration = Integer.parseInt(parts[1]);
                    }
                    if (parts.length >= 4) {
                        try {
                            touchOffsetY = Float.parseFloat(parts[3]);
                        } catch (NumberFormatException ignored) {}
                    }
                }
            }
        } catch (Exception e) {
            Log.e("TimelineBackgroundView", "Error extracting drag data", e);
        }
    }

    public LocalTime getTimeAtPosition(float y) {
        return calculateTimeFromY(y);
    }

    public void handleExternalDrag(float relY, LocalTime forcedTime) {
        showGhost = true;
        dragY = relY;

        LocalTime timeAtPos = (forcedTime != null) ? forcedTime : calculateTimeFromY(dragY - touchOffsetY);
        ValidationResult result = validatePosition(timeAtPos, currentDraggingId, currentDraggingDuration);

        isGhostValid = result.isValid;
        lastValidatedTime = result.suggestedStart;
        LocalTime finalTime = result.suggestedStart;

        float top = TimelineMapper.getTopMarginPx(finalTime, startHour, getContext());
        float height = TimelineMapper.getHeightPx(currentDraggingDuration, getContext());
        float bottom = top + height;
        ghostRect.set(labelWidth, top, getWidth(), bottom);

        invalidate();
    }

    public void handleExternalDrag(float relY, DragEvent event) {
        if (currentDraggingId == -1) extractDragData(event);
        handleExternalDrag(relY, (LocalTime) null);
    }

    public void hideGhost() {
        if (!showGhost && currentDraggingId == -1) return;
        showGhost = false;
        currentDraggingId = -1;
        invalidate();
    }

    private ValidationResult validatePosition(LocalTime start, long taskId, int durationMinutes) {
        if (start == null) return new ValidationResult(false, LocalTime.of(9, 0));

        int totalMinutes = start.getHour() * 60 + start.getMinute();
        LocalTime suggestedStart = findNearestValidSlot(totalMinutes, durationMinutes, taskId);

        if (suggestedStart == null) {
            // Caso extremo: No cabe en ningún sitio. Usar el snap original pero marcado como inválido.
            int snappedTotalMinutes = Math.round(totalMinutes / 5f) * 5;
            snappedTotalMinutes = Math.max(0, Math.min(1440 - durationMinutes, snappedTotalMinutes));
            return new ValidationResult(false, LocalTime.of(snappedTotalMinutes / 60, snappedTotalMinutes % 60));
        }

        return new ValidationResult(true, suggestedStart);
    }

    /**
     * Búsqueda radial desde el múltiplo de 5 min más cercano a targetMin.
     * Resuelve en O(1) cuando el hueco objetivo está libre en lugar de recorrer todo el día (288 slots).
     */
    private LocalTime findNearestValidSlot(int targetMin, int duration, long taskId) {
        int maxStart = 1440 - duration;
        if (maxStart < 0) return null;

        int snapped = Math.round(targetMin / 5f) * 5;
        snapped = Math.max(0, Math.min(maxStart, snapped));

        if (canFitMin(snapped, duration, taskId)) {
            return LocalTime.of(snapped / 60, snapped % 60);
        }

        // Búsqueda en espiral hacia ambos lados, priorizando el candidato más cercano a targetMin
        int maxDelta = Math.max(snapped, maxStart - snapped);
        boolean preferUp = targetMin >= snapped;

        for (int delta = 5; delta <= maxDelta; delta += 5) {
            int first = preferUp ? snapped + delta : snapped - delta;
            int second = preferUp ? snapped - delta : snapped + delta;

            if (first >= 0 && first <= maxStart && canFitMin(first, duration, taskId)) {
                return LocalTime.of(first / 60, first % 60);
            }
            if (second >= 0 && second <= maxStart && canFitMin(second, duration, taskId)) {
                return LocalTime.of(second / 60, second % 60);
            }
        }
        return null;
    }

    private boolean canFitMin(int startMin, int duration, long taskId) {
        int endMin = startMin + duration;

        for (int i = 0, size = existingTasks.size(); i < size; i++) {
            TaskSlot slot = existingTasks.get(i);
            if (slot.id == taskId) continue;

            int slotStartMin = slot.start.getHour() * 60 + slot.start.getMinute();
            int slotEndMin = (slot.end.equals(LocalTime.MIDNIGHT)) ? 1440 : (slot.end.getHour() * 60 + slot.end.getMinute());

            if (startMin < slotEndMin && endMin > slotStartMin) return false;
        }
        return true;
    }

    private static class ValidationResult {
        final boolean isValid;
        final LocalTime suggestedStart;

        ValidationResult(boolean isValid, LocalTime suggestedStart) {
            this.isValid = isValid;
            this.suggestedStart = suggestedStart;
        }
    }

    private LocalTime calculateTimeFromY(float y) {
        float totalMinutes = (y / (float) hourHeight) * 60f;
        float startMinutes = startHour * 60f;
        float finalMinutes = startMinutes + totalMinutes;

        int totalMinInt = Math.max(0, Math.min(1439, (int) finalMinutes));
        return LocalTime.of(totalMinInt / 60, totalMinInt % 60);
    }

    public boolean isGhostValid() { return isGhostValid; }

    public LocalTime getLastGhostTime() {
        return lastValidatedTime;
    }

    private void drawGhostTimeLabel(Canvas canvas, String timeText, float y, int color) {
        float textWidth = indicatorTextPaint.measureText(timeText);
        float rectW = textWidth + ghostLabelPadXPx;
        float rectH = ghostLabelHeightPx;

        indicatorRect.set(labelWidth - rectW - labelPadding / 2f, y - rectH / 2f, labelWidth - labelPadding / 2f, y + rectH / 2f);
        int oldColor = indicatorBgPaint.getColor();
        indicatorBgPaint.setColor(color);
        canvas.drawRoundRect(indicatorRect, rectH / 2f, rectH / 2f, indicatorBgPaint);
        canvas.drawText(timeText, indicatorRect.centerX(), y + (indicatorTextPaint.getTextSize() / 3f), indicatorTextPaint);
        indicatorBgPaint.setColor(oldColor);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        try {
            // Resetear linePaint usando dimensiones pre-cacheadas (cero alocaciones en onDraw)
            linePaint.setColor(outlineColor);
            linePaint.setStrokeWidth(stroke1Px);

            float width = getWidth();
            float textYOffset = textPaint.getTextSize() / 3f;

            // Líneas de Hora
            int firstHour = Math.max(0, (int) Math.floor(startHour));
            int lastHour = Math.min(24, (int) Math.ceil(endHour));
            for (int i = firstHour; i <= lastHour; i++) {
                float y = (i - startHour) * hourHeight;

                canvas.drawLine(labelWidth, y, width, y, linePaint);
                canvas.drawText(HOUR_LABELS[i], labelWidth - labelPadding, y + textYOffset, textPaint);

                // Línea de media hora
                if (i < 24 && (i + 0.5f) <= endHour) {
                    float midY = y + (hourHeight / 2f);
                    canvas.drawLine(labelWidth, midY, width, midY, dashPaint);
                }
            }

            // Indicador de Hora Actual (si aplica al rango y fecha)
            if (date != null && date.equals(LocalDate.now())) {
                LocalTime now = LocalTime.now();
                float nowHourFloat = now.getHour() + (now.getMinute() / 60f);
                if (nowHourFloat >= startHour && nowHourFloat <= endHour) {
                    float nowY = (nowHourFloat - startHour) * hourHeight;

                    linePaint.setColor(indicatorBgPaint.getColor());
                    linePaint.setStrokeWidth(stroke2Px);
                    canvas.drawLine(labelWidth, nowY, width, nowY, linePaint);

                    String nowText = now.format(timeFormatter);
                    float textWidth = indicatorTextPaint.measureText(nowText);
                    float rectW = textWidth + nowLabelPadXPx;
                    float rectH = nowLabelHeightPx;

                    indicatorRect.set(labelWidth - rectW - labelPadding / 2f, nowY - rectH / 2f, labelWidth - labelPadding / 2f, nowY + rectH / 2f);
                    canvas.drawRoundRect(indicatorRect, rectH / 2f, rectH / 2f, indicatorBgPaint);
                    canvas.drawText(nowText, indicatorRect.centerX(), nowY + (indicatorTextPaint.getTextSize() / 3f), indicatorTextPaint);

                    linePaint.setColor(outlineColor);
                    linePaint.setStrokeWidth(stroke1Px);
                }
            }

            // Dibujar GHOST (Vista previa de arrastre)
            if (showGhost) {
                int baseColor = isGhostValid ? primaryColor : errorColor;
                int borderColor = isGhostValid ? (primaryColor | 0xFF000000) : (errorColor | 0xFF000000);

                ghostPaint.setColor(baseColor);
                ghostBorderPaint.setColor(borderColor);

                canvas.drawRoundRect(ghostRect, cornerRadius, cornerRadius, ghostPaint);
                canvas.drawRoundRect(ghostRect, cornerRadius, cornerRadius, ghostBorderPaint);

                // Líneas de guía superior e inferior
                linePaint.setColor(borderColor);
                linePaint.setStrokeWidth(stroke1Px);
                canvas.drawLine(labelWidth, ghostRect.top, width, ghostRect.top, linePaint);
                canvas.drawLine(labelWidth, ghostRect.bottom, width, ghostRect.bottom, linePaint);

                // Etiquetas de hora (Inicio y Fin)
                LocalTime startTime = getTimeAtPosition(ghostRect.top);
                int duration = currentDraggingDuration;
                LocalTime endTime;
                if (startTime.getHour() * 60 + startTime.getMinute() + duration >= 1440) {
                    endTime = LocalTime.of(23, 59);
                } else {
                    endTime = startTime.plusMinutes(duration);
                }

                drawGhostTimeLabel(canvas, startTime.format(timeFormatter), ghostRect.top, borderColor);
                drawGhostTimeLabel(canvas, endTime.format(timeFormatter), ghostRect.bottom, borderColor);

                linePaint.setColor(outlineColor);
                linePaint.setStrokeWidth(stroke1Px);
            }
        } catch (Exception e) {
            Log.e("TimelineBackgroundView", "Error in onDraw rendering", e);
        }
    }
}
