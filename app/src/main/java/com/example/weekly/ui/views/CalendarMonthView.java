package com.example.weekly.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.weekly.R;
import com.example.weekly.domain.Priority;
import com.example.weekly.domain.Task;
import com.example.weekly.ui.utils.UiColorUtils;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Vista de mes completo dibujada en un único Canvas (1 View por mes en lugar de un RecyclerView
 * anidado con ~210 sub-vistas). Cero alocaciones en onDraw() y respuesta táctil compatible con ViewPager2.
 */
public class CalendarMonthView extends View {

    public interface OnDateClickListener {
        void onDateClick(@NonNull LocalDate date);
    }

    private static final int COLS = 7;
    private static final int MAX_CELLS = 42;
    private static final int MAX_IMPORTANT_COLORS = 4;
    private static final int MAX_DOTS = 12; // Hasta 3 filas de 4 puntos
    private static final int DOT_COLS = 4;

    private static final String[] DAY_LABELS = new String[32];
    static {
        for (int i = 1; i <= 31; i++) {
            DAY_LABELS[i] = String.valueOf(i);
        }
    }

    private static final class DayCell {
        int dayOfMonth;
        LocalDate date;
        boolean isToday;
        int importantCount;
        final int[] importantColors = new int[MAX_IMPORTANT_COLORS];
        int dotCount;
        final int[] dotColors = new int[MAX_DOTS];

        void reset() {
            dayOfMonth = 0;
            date = null;
            isToday = false;
            importantCount = 0;
            dotCount = 0;
        }
    }

    private final DayCell[] cells = new DayCell[MAX_CELLS];
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rowBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF circleRect = new RectF();
    private final RectF rowRect = new RectF();

    private final Typeface normalTypeface = Typeface.DEFAULT;
    private final Typeface boldTypeface = Typeface.DEFAULT_BOLD;

    private int colorSurfaceVariant;
    private int colorPrimary;
    private int colorOnSurface;
    private int neutralDotColor;
    private int highPriorityColor;
    private int mediumPriorityColor;
    private int lowPriorityColor;

    private float circleRadiusPx;
    private float dotDiameterPx;
    private float dotRadiusPx;
    private float dotSpacingPx;
    private float rowCornerRadiusPx;
    private float normalRowMaxPx;
    private float currentWeekRowMaxPx;
    private float numberTopGapPx;
    private float dotsTopGapPx;
    private float textBaselineOffsetPx;
    private float touchSlop;

    private LocalDate today;
    private LocalDate currentWeekStart;
    private LocalDate currentWeekEnd;

    private YearMonth displayedMonth;
    private int totalCells = 0;
    private int rowCount = 0;
    private int currentWeekRow = -1;

    // Geometría calculada por fila (máximo 6 filas) para onDraw y hit-testing exactos
    private final float[] rowTops = new float[6];
    private final float[] rowHeights = new float[6];

    private int pressedCell = -1;
    private float downX;
    private float downY;
    private OnDateClickListener dateClickListener;

    public CalendarMonthView(Context context) {
        super(context);
        init(context);
    }

    public CalendarMonthView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public CalendarMonthView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        for (int i = 0; i < MAX_CELLS; i++) {
            cells[i] = new DayCell();
        }

        float density = context.getResources().getDisplayMetrics().density;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();

        circleRadiusPx = 14f * density; // 28dp de diámetro
        dotDiameterPx = 5.5f * density;
        dotRadiusPx = dotDiameterPx / 2f;
        dotSpacingPx = 2.5f * density;
        rowCornerRadiusPx = 10f * density;
        normalRowMaxPx = 64f * density;
        currentWeekRowMaxPx = 86f * density;
        numberTopGapPx = 4f * density;
        dotsTopGapPx = 4f * density;

        colorSurfaceVariant = UiColorUtils.getThemeColor(context, com.google.android.material.R.attr.colorSurfaceVariant);
        colorPrimary = UiColorUtils.getThemeColor(context, androidx.appcompat.R.attr.colorPrimary);
        colorOnSurface = UiColorUtils.getThemeColor(context, com.google.android.material.R.attr.colorOnSurface);
        neutralDotColor = UiColorUtils.getNeutralEventColor(context);
        highPriorityColor = UiColorUtils.getPriorityColor(context, Priority.HIGH);
        mediumPriorityColor = UiColorUtils.getPriorityColor(context, Priority.MEDIUM);
        lowPriorityColor = UiColorUtils.getPriorityColor(context, Priority.LOW);

        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, 14, context.getResources().getDisplayMetrics()));
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        textBaselineOffsetPx = -(fm.ascent + fm.descent) / 2f;

        fillPaint.setStyle(Paint.Style.FILL);
        rowBgPaint.setStyle(Paint.Style.FILL);
        rowBgPaint.setColor(colorSurfaceVariant);

        pressPaint.setStyle(Paint.Style.FILL);
        pressPaint.setColor((colorPrimary & 0x00FFFFFF) | 0x26000000);

        refreshTodayBounds();
    }

    private void refreshTodayBounds() {
        today = LocalDate.now();
        currentWeekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        currentWeekEnd = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
    }

    public void setOnDateClickListener(@Nullable OnDateClickListener listener) {
        this.dateClickListener = listener;
    }

    public void setMonthData(@NonNull YearMonth month, @Nullable Map<LocalDate, List<Task>> tasksByDate) {
        this.displayedMonth = month;
        if (today == null || !today.equals(LocalDate.now())) {
            refreshTodayBounds();
        }

        LocalDate firstDay = month.atDay(1);
        int leadingBlanks = firstDay.getDayOfWeek().getValue() - 1; // Lunes = 0 .. Domingo = 6
        int daysInMonth = month.lengthOfMonth();
        totalCells = Math.min(MAX_CELLS, leadingBlanks + daysInMonth);
        rowCount = (totalCells + COLS - 1) / COLS;
        currentWeekRow = -1;
        pressedCell = -1;

        Context ctx = getContext();
        Map<LocalDate, List<Task>> safeMap = tasksByDate != null ? tasksByDate : Collections.emptyMap();

        for (int i = 0; i < MAX_CELLS; i++) {
            DayCell cell = cells[i];
            cell.reset();
            if (i < leadingBlanks || i >= totalCells) {
                continue;
            }

            int dayNum = i - leadingBlanks + 1;
            LocalDate date = month.atDay(dayNum);
            cell.dayOfMonth = dayNum;
            cell.date = date;
            cell.isToday = date.equals(today);

            if (currentWeekRow == -1 && !date.isBefore(currentWeekStart) && !date.isAfter(currentWeekEnd)) {
                currentWeekRow = i / COLS;
            }

            List<Task> dayTasks = safeMap.get(date);
            if (dayTasks != null && !dayTasks.isEmpty()) {
                int highCount = 0;
                int medCount = 0;
                int lowCount = 0;
                int neutralEvents = 0;

                for (int tIdx = 0, tSize = dayTasks.size(); tIdx < tSize; tIdx++) {
                    Task t = dayTasks.get(tIdx);
                    if (t.isImportant() && cell.importantCount < MAX_IMPORTANT_COLORS) {
                        cell.importantColors[cell.importantCount++] =
                                UiColorUtils.getImportantColor(ctx, t.getImportantColor(), R.color.primary);
                    }
                    Priority p = t.getPriority();
                    if (p != null) {
                        if (p == Priority.HIGH) highCount++;
                        else if (p == Priority.MEDIUM) medCount++;
                        else lowCount++;
                    } else if (!t.isImportant()) {
                        neutralEvents++;
                    }
                }

                // Ordenar puntos por prioridad (HIGH -> MEDIUM -> LOW -> eventos) sin alocar listas ni Comparator
                int dIdx = 0;
                while (highCount-- > 0 && dIdx < MAX_DOTS) cell.dotColors[dIdx++] = highPriorityColor;
                while (medCount-- > 0 && dIdx < MAX_DOTS) cell.dotColors[dIdx++] = mediumPriorityColor;
                while (lowCount-- > 0 && dIdx < MAX_DOTS) cell.dotColors[dIdx++] = lowPriorityColor;
                while (neutralEvents-- > 0 && dIdx < MAX_DOTS) cell.dotColors[dIdx++] = neutralDotColor;
                cell.dotCount = dIdx;
            }
        }

        computeRowGeometry(getHeight());
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        computeRowGeometry(h);
    }

    private void computeRowGeometry(int viewHeight) {
        if (rowCount <= 0 || viewHeight <= 0) return;

        float hNormal;
        float hCurrent;
        if (currentWeekRow >= 0) {
            float weightUnits = (rowCount - 1) + 1.35f;
            hNormal = Math.min(normalRowMaxPx, viewHeight / weightUnits);
            hCurrent = Math.min(currentWeekRowMaxPx, hNormal * 1.35f);
        } else {
            hNormal = Math.min(normalRowMaxPx, viewHeight / (float) rowCount);
            hCurrent = hNormal;
        }

        float y = 0f;
        for (int r = 0; r < rowCount; r++) {
            rowTops[r] = y;
            float rh = (r == currentWeekRow) ? hCurrent : hNormal;
            rowHeights[r] = rh;
            y += rh;
        }
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (displayedMonth == null || rowCount <= 0) return;

        int width = getWidth();
        if (width <= 0 || getHeight() <= 0) return;

        if (rowHeights[0] <= 0f) {
            computeRowGeometry(getHeight());
        }

        float cellWidth = width / (float) COLS;

        // 1. Resaltado de la semana actual (una única llamada drawRoundRect)
        if (currentWeekRow >= 0 && currentWeekRow < rowCount) {
            float top = rowTops[currentWeekRow];
            float bottom = top + rowHeights[currentWeekRow];
            rowRect.set(0f, top, width, bottom);
            canvas.drawRoundRect(rowRect, rowCornerRadiusPx, rowCornerRadiusPx, rowBgPaint);
        }

        float dotStep = dotDiameterPx + dotSpacingPx;

        // 2. Celdas del mes (cero alocaciones)
        for (int i = 0; i < totalCells; i++) {
            DayCell cell = cells[i];
            if (cell.dayOfMonth == 0) continue;

            int row = i / COLS;
            int col = i % COLS;

            float left = col * cellWidth;
            float cx = left + cellWidth * 0.5f;
            float rowTop = rowTops[row];
            float rowH = rowHeights[row];

            int dotRows = cell.dotCount == 0 ? 0 : ((cell.dotCount + DOT_COLS - 1) / DOT_COLS);
            float dotsBlockHeight = dotRows == 0 ? 0f : (dotRows * dotStep - dotSpacingPx);
            float contentHeight = (circleRadiusPx * 2f) + (dotRows > 0 ? (dotsTopGapPx + dotsBlockHeight) : 0f);
            float contentTop = rowTop + Math.max(numberTopGapPx, (rowH - contentHeight) * 0.5f);
            float numCy = contentTop + circleRadiusPx;

            // Feedback táctil sutil al presionar un día
            if (i == pressedCell) {
                canvas.drawCircle(cx, numCy, circleRadiusPx * 1.15f, pressPaint);
            }

            // Círculo multicolor de eventos importantes
            if (cell.importantCount > 0) {
                if (cell.importantCount == 1) {
                    fillPaint.setColor(cell.importantColors[0]);
                    canvas.drawCircle(cx, numCy, circleRadiusPx, fillPaint);
                } else {
                    circleRect.set(cx - circleRadiusPx, numCy - circleRadiusPx, cx + circleRadiusPx, numCy + circleRadiusPx);
                    float angleStep = 360f / cell.importantCount;
                    float currentAngle = -90f;
                    for (int c = 0; c < cell.importantCount; c++) {
                        fillPaint.setColor(cell.importantColors[c]);
                        canvas.drawArc(circleRect, currentAngle, angleStep, true, fillPaint);
                        currentAngle += angleStep;
                    }
                }
                textPaint.setColor(Color.BLACK);
                textPaint.setTypeface(boldTypeface);
            } else if (cell.isToday) {
                textPaint.setColor(colorPrimary);
                textPaint.setTypeface(boldTypeface);
            } else {
                textPaint.setColor(colorOnSurface);
                textPaint.setTypeface(normalTypeface);
            }

            // Número del día
            canvas.drawText(DAY_LABELS[cell.dayOfMonth], cx, numCy + textBaselineOffsetPx, textPaint);

            // Puntos de tareas/eventos centrados debajo del número
            if (cell.dotCount > 0) {
                float dotsStartY = contentTop + (circleRadiusPx * 2f) + dotsTopGapPx + dotRadiusPx;
                for (int d = 0; d < cell.dotCount; d++) {
                    int dRow = d / DOT_COLS;
                    int dCol = d % DOT_COLS;
                    int colsInThisRow = Math.min(DOT_COLS, cell.dotCount - dRow * DOT_COLS);
                    float rowDotsWidth = colsInThisRow * dotStep - dotSpacingPx;
                    float rowStartX = cx - rowDotsWidth * 0.5f + dotRadiusPx;

                    fillPaint.setColor(cell.dotColors[d]);
                    canvas.drawCircle(
                            rowStartX + dCol * dotStep,
                            dotsStartY + dRow * dotStep,
                            dotRadiusPx,
                            fillPaint
                    );
                }
            }
        }
    }

    private int findCellAt(float x, float y) {
        int width = getWidth();
        if (width <= 0 || rowCount <= 0) return -1;

        int col = (int) (x / (width / (float) COLS));
        if (col < 0 || col >= COLS) return -1;

        int row = -1;
        for (int r = 0; r < rowCount; r++) {
            if (y >= rowTops[r] && y < rowTops[r] + rowHeights[r]) {
                row = r;
                break;
            }
        }
        if (row < 0) return -1;

        int idx = row * COLS + col;
        if (idx < 0 || idx >= totalCells || cells[idx].date == null) return -1;
        return idx;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                pressedCell = findCellAt(downX, downY);
                if (pressedCell >= 0) {
                    invalidate();
                    return true;
                }
                return false;

            case MotionEvent.ACTION_MOVE:
                if (pressedCell >= 0) {
                    float dx = event.getX() - downX;
                    float dy = event.getY() - downY;
                    if (dx * dx + dy * dy > touchSlop * touchSlop) {
                        pressedCell = -1;
                        invalidate();
                    }
                }
                return pressedCell >= 0;

            case MotionEvent.ACTION_UP:
                if (pressedCell >= 0) {
                    int releaseCell = findCellAt(event.getX(), event.getY());
                    LocalDate clickedDate = (releaseCell == pressedCell) ? cells[pressedCell].date : null;
                    pressedCell = -1;
                    invalidate();
                    if (clickedDate != null) {
                        performClick();
                        if (dateClickListener != null) {
                            dateClickListener.onDateClick(clickedDate);
                        }
                    }
                    return true;
                }
                return false;

            case MotionEvent.ACTION_CANCEL:
                if (pressedCell >= 0) {
                    pressedCell = -1;
                    invalidate();
                }
                return false;
        }
        return super.onTouchEvent(event);
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
