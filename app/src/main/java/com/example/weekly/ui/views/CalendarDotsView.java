package com.example.weekly.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Vista liviana que dibuja los indicadores de puntos del calendario directamente en Canvas,
 * evitando crear/destruir decenas de sub-vistas dentro de un GridLayout en cada bind.
 */
public class CalendarDotsView extends View {
    private static final int COLUMNS = 4;

    private final List<Integer> dotColors = new ArrayList<>();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float dotDiameterPx;
    private float dotRadiusPx;
    private float dotSpacingPx;

    public CalendarDotsView(Context context) {
        super(context);
        init(context);
    }

    public CalendarDotsView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public CalendarDotsView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        float density = context.getResources().getDisplayMetrics().density;
        dotDiameterPx = 6f * density;
        dotRadiusPx = dotDiameterPx / 2f;
        dotSpacingPx = 4f; // Equivale a márgenes de 2px a cada lado
        paint.setStyle(Paint.Style.FILL);
    }

    public void setDotColors(@Nullable List<Integer> colors) {
        if (colors == null || colors.isEmpty()) {
            if (!dotColors.isEmpty()) {
                dotColors.clear();
                requestLayout();
                invalidate();
            }
            return;
        }
        int prevRows = getRowCount(dotColors.size());
        int prevCols = Math.min(dotColors.size(), COLUMNS);
        dotColors.clear();
        dotColors.addAll(colors);
        int newRows = getRowCount(dotColors.size());
        int newCols = Math.min(dotColors.size(), COLUMNS);
        if (prevRows != newRows || prevCols != newCols) {
            requestLayout();
        }
        invalidate();
    }

    private int getRowCount(int count) {
        if (count <= 0) return 0;
        return (count + COLUMNS - 1) / COLUMNS;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int count = dotColors.size();
        if (count == 0) {
            setMeasuredDimension(0, 0);
            return;
        }
        int cols = Math.min(count, COLUMNS);
        int rows = getRowCount(count);
        float cellStep = dotDiameterPx + dotSpacingPx;
        int desiredWidth = (int) Math.ceil(cols * cellStep);
        int desiredHeight = (int) Math.ceil(rows * cellStep);
        setMeasuredDimension(
                resolveSize(desiredWidth, widthMeasureSpec),
                resolveSize(desiredHeight, heightMeasureSpec)
        );
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        int count = dotColors.size();
        if (count == 0) return;

        float cellStep = dotDiameterPx + dotSpacingPx;
        float halfSpacing = dotSpacingPx / 2f;

        for (int i = 0; i < count; i++) {
            int col = i % COLUMNS;
            int row = i / COLUMNS;
            float cx = col * cellStep + halfSpacing + dotRadiusPx;
            float cy = row * cellStep + halfSpacing + dotRadiusPx;
            paint.setColor(dotColors.get(i));
            canvas.drawCircle(cx, cy, dotRadiusPx, paint);
        }
    }
}
