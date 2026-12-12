package com.example.weekly.ui.fragments;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import com.example.weekly.R;
import com.example.weekly.domain.Priority;
import com.example.weekly.domain.Task;
import com.example.weekly.ui.utils.UiColorUtils;
import com.example.weekly.ui.viewmodels.MainViewModel;
import com.example.weekly.ui.views.CalendarDotsView;
import com.example.weekly.ui.views.MultiColorCircleView;
import com.google.android.material.bottomnavigation.BottomNavigationView;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import dagger.hilt.android.AndroidEntryPoint;

@AndroidEntryPoint
public class ProgressFragment extends Fragment {
    private static final int CENTER_PAGE = 500;
    private static final Locale SPANISH_LOCALE = new Locale("es", "ES");

    private MainViewModel viewModel;
    private ViewPager2 viewPagerCalendar;
    private CalendarMonthPagerAdapter pagerAdapter;
    private ImportantEventsAdapter eventsAdapter;
    private TextView textMonthName;
    private View emptyEventsLayout;
    private final YearMonth baseMonth = YearMonth.now();

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_progress, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(requireActivity()).get(MainViewModel.class);

        textMonthName = view.findViewById(R.id.textMonthName);
        viewPagerCalendar = view.findViewById(R.id.viewPagerCalendar);
        emptyEventsLayout = view.findViewById(R.id.layoutNoImportantEvents);

        pagerAdapter = new CalendarMonthPagerAdapter(baseMonth, date -> {
            viewModel.navigateToDate(date);
            BottomNavigationView navView = requireActivity().findViewById(R.id.bottom_navigation);
            if (navView != null) {
                navView.setSelectedItemId(R.id.nav_week);
            }
        });

        viewPagerCalendar.setAdapter(pagerAdapter);
        viewPagerCalendar.setCurrentItem(CENTER_PAGE, false);

        updateMonthName(CENTER_PAGE);
        viewModel.setVisibleMonth(baseMonth);

        viewPagerCalendar.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                YearMonth selectedMonth = baseMonth.plusMonths(position - CENTER_PAGE);
                viewModel.setVisibleMonth(selectedMonth);
                updateMonthName(position);
                updateEventsList(position);
            }
        });

        RecyclerView rvEvents = view.findViewById(R.id.rvImportantEvents);
        rvEvents.setLayoutManager(new LinearLayoutManager(getContext()));
        eventsAdapter = new ImportantEventsAdapter();
        rvEvents.setAdapter(eventsAdapter);

        view.findViewById(R.id.btnPrevMonth).setOnClickListener(v ->
                viewPagerCalendar.setCurrentItem(viewPagerCalendar.getCurrentItem() - 1));
        view.findViewById(R.id.btnNextMonth).setOnClickListener(v ->
                viewPagerCalendar.setCurrentItem(viewPagerCalendar.getCurrentItem() + 1));

        viewModel.calendarMonthTasks.observe(getViewLifecycleOwner(), tasks -> {
            int currentPos = viewPagerCalendar.getCurrentItem();
            pagerAdapter.setTasks(tasks, currentPos);
            updateEventsList(currentPos);
        });
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        viewPagerCalendar = null;
        textMonthName = null;
        emptyEventsLayout = null;
    }

    private void updateMonthName(int position) {
        if (textMonthName == null) return;
        YearMonth month = baseMonth.plusMonths(position - CENTER_PAGE);
        String monthName = month.getMonth().getDisplayName(TextStyle.FULL, SPANISH_LOCALE);
        monthName = monthName.substring(0, 1).toUpperCase() + monthName.substring(1);
        textMonthName.setText(monthName + " " + month.getYear());
    }

    private void updateEventsList(int position) {
        YearMonth month = baseMonth.plusMonths(position - CENTER_PAGE);
        List<Task> tasks = pagerAdapter.getTasks();
        if (tasks == null) return;

        List<Task> monthEvents = new ArrayList<>();
        for (Task t : tasks) {
            if (t.isImportant() && t.getDeadline() != null
                    && YearMonth.from(t.getDeadline().toLocalDate()).equals(month)) {
                monthEvents.add(t);
            }
        }
        monthEvents.sort(Comparator.comparing(Task::getDeadline));

        eventsAdapter.submitList(monthEvents);

        if (emptyEventsLayout != null) {
            emptyEventsLayout.setVisibility(monthEvents.isEmpty() ? View.VISIBLE : View.GONE);
        }
    }

    private static class CalendarMonthPagerAdapter extends RecyclerView.Adapter<CalendarMonthPagerAdapter.MonthViewHolder> {
        private List<Task> tasks = Collections.emptyList();
        private Map<LocalDate, List<Task>> tasksByDate = Collections.emptyMap();
        private final OnDateClickListener listener;
        private final YearMonth baseMonth;
        private final RecyclerView.RecycledViewPool sharedDayPool = new RecyclerView.RecycledViewPool();

        public CalendarMonthPagerAdapter(YearMonth baseMonth, OnDateClickListener listener) {
            this.baseMonth = baseMonth;
            this.listener = listener;
            sharedDayPool.setMaxRecycledViews(0, 42);
        }

        public void setTasks(@Nullable List<Task> newTasks, int centerPosition) {
            this.tasks = newTasks != null ? newTasks : Collections.emptyList();
            Map<LocalDate, List<Task>> grouped = new HashMap<>();
            for (Task t : this.tasks) {
                if (t.getDeadline() != null) {
                    LocalDate date = t.getDeadline().toLocalDate();
                    grouped.computeIfAbsent(date, k -> new ArrayList<>()).add(t);
                }
            }
            this.tasksByDate = grouped;

            // Solo re-bindear la ventana visible (mes anterior, actual y siguiente) en vez de las 1000 páginas
            int start = Math.max(0, centerPosition - 1);
            int count = Math.min(getItemCount() - start, 3);
            notifyItemRangeChanged(start, count);
        }

        public List<Task> getTasks() {
            return tasks;
        }

        @NonNull
        @Override
        public MonthViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            RecyclerView rv = new RecyclerView(parent.getContext());
            rv.setLayoutParams(new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            rv.setLayoutManager(new GridLayoutManager(parent.getContext(), 7));
            rv.setNestedScrollingEnabled(false);
            rv.setRecycledViewPool(sharedDayPool);
            rv.setItemAnimator(null);

            CalendarMonthAdapter monthAdapter = new CalendarMonthAdapter(parent.getContext(), date -> {
                if (listener != null) listener.onDateClick(date);
            });
            rv.setAdapter(monthAdapter);
            return new MonthViewHolder(rv, monthAdapter);
        }

        @Override
        public void onBindViewHolder(@NonNull MonthViewHolder holder, int position) {
            YearMonth month = baseMonth.plusMonths(position - CENTER_PAGE);
            holder.monthAdapter.setData(month, tasksByDate);
        }

        @Override
        public int getItemCount() {
            return 1000;
        }

        static class MonthViewHolder extends RecyclerView.ViewHolder {
            final CalendarMonthAdapter monthAdapter;

            MonthViewHolder(@NonNull RecyclerView recyclerView, @NonNull CalendarMonthAdapter monthAdapter) {
                super(recyclerView);
                this.monthAdapter = monthAdapter;
            }
        }
    }

    public interface OnDateClickListener {
        void onDateClick(LocalDate date);
    }

    private static class ImportantEventsAdapter extends ListAdapter<Task, ImportantEventsAdapter.ViewHolder> {
        private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm");
        private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("d/M");

        ImportantEventsAdapter() {
            super(new DiffUtil.ItemCallback<Task>() {
                @Override
                public boolean areItemsTheSame(@NonNull Task oldItem, @NonNull Task newItem) {
                    return Objects.equals(oldItem.id, newItem.id);
                }

                @Override
                public boolean areContentsTheSame(@NonNull Task oldItem, @NonNull Task newItem) {
                    return oldItem.equals(newItem);
                }
            });
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_important_event_summary, parent, false);
            return new ViewHolder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            Task event = getItem(position);
            holder.textTitle.setText(event.getTitle());
            int color = UiColorUtils.getImportantColor(holder.itemView.getContext(), event.getImportantColor(), R.color.primary);
            holder.viewColor.setBackgroundTintList(ColorStateList.valueOf(color));

            StringBuilder timeString = new StringBuilder();
            if (event.getDeadline() != null) {
                timeString.append(event.getDeadline().toLocalDate().format(DATE_FORMATTER));
            }
            if (event.isHasTimeBlock() && event.getStartTime() != null) {
                if (timeString.length() > 0) timeString.append(" | ");
                timeString.append(event.getStartTime().format(TIME_FORMATTER));
            } else if (timeString.length() == 0) {
                timeString.append("Sin Hora de Inicio");
            }

            holder.textTime.setText(timeString.toString());
            holder.textTitle.setTextColor(holder.colorOnSurface);
        }

        static class ViewHolder extends RecyclerView.ViewHolder {
            final View viewColor;
            final TextView textTitle;
            final TextView textTime;
            final int colorOnSurface;

            ViewHolder(View itemView) {
                super(itemView);
                viewColor = itemView.findViewById(R.id.viewColorIndicator);
                textTitle = itemView.findViewById(R.id.textEventTitle);
                textTime = itemView.findViewById(R.id.textEventTime);
                colorOnSurface = UiColorUtils.getThemeColor(itemView.getContext(), com.google.android.material.R.attr.colorOnSurface);
            }
        }
    }

    private static class CalendarMonthAdapter extends ListAdapter<CalendarDay, CalendarMonthAdapter.ViewHolder> {
        private final OnCalendarDateClickListener listener;
        private final LocalDate today;
        private final LocalDate currentWeekStart;
        private final LocalDate currentWeekEnd;
        private final int currentWeekHeightPx;
        private final int normalHeightPx;
        private final int colorSurfaceVariant;
        private final int colorPrimary;
        private final int colorOnSurface;
        private final int neutralDotColor;
        private final boolean isDarkMode;

        interface OnCalendarDateClickListener {
            void onDateClick(LocalDate date);
        }

        CalendarMonthAdapter(Context context, OnCalendarDateClickListener listener) {
            super(new DiffUtil.ItemCallback<CalendarDay>() {
                @Override
                public boolean areItemsTheSame(@NonNull CalendarDay oldItem, @NonNull CalendarDay newItem) {
                    return oldItem.slotIndex == newItem.slotIndex && Objects.equals(oldItem.date, newItem.date);
                }

                @Override
                public boolean areContentsTheSame(@NonNull CalendarDay oldItem, @NonNull CalendarDay newItem) {
                    return oldItem.equals(newItem);
                }
            });
            this.listener = listener;
            this.today = LocalDate.now();
            this.currentWeekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            this.currentWeekEnd = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
            this.currentWeekHeightPx = (int) TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP, 90, context.getResources().getDisplayMetrics());
            this.normalHeightPx = (int) TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP, 64, context.getResources().getDisplayMetrics());
            this.colorSurfaceVariant = UiColorUtils.getThemeColor(context, com.google.android.material.R.attr.colorSurfaceVariant);
            this.colorPrimary = UiColorUtils.getThemeColor(context, androidx.appcompat.R.attr.colorPrimary);
            this.colorOnSurface = UiColorUtils.getThemeColor(context, com.google.android.material.R.attr.colorOnSurface);
            this.neutralDotColor = UiColorUtils.getNeutralEventColor(context);
            this.isDarkMode = UiColorUtils.isDarkMode(context);
        }

        public void setData(YearMonth month, Map<LocalDate, List<Task>> tasksByDate) {
            List<CalendarDay> newDays = new ArrayList<>(42);
            LocalDate firstDay = month.atDay(1);
            int dayOfWeek = firstDay.getDayOfWeek().getValue();
            int slotIndex = 0;
            for (int i = 1; i < dayOfWeek; i++) {
                newDays.add(new CalendarDay(slotIndex++, null, Collections.emptyList()));
            }
            int length = month.lengthOfMonth();
            for (int i = 1; i <= length; i++) {
                LocalDate date = month.atDay(i);
                List<Task> dayTasks = tasksByDate.getOrDefault(date, Collections.emptyList());
                newDays.add(new CalendarDay(slotIndex++, date, dayTasks));
            }
            submitList(newDays);
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_calendar_day, parent, false);
            return new ViewHolder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            CalendarDay day = getItem(position);
            holder.importantHighlight.setVisibility(View.GONE);

            ViewGroup.LayoutParams lp = holder.itemView.getLayoutParams();
            int targetHeight;
            if (day.date != null && !day.date.isBefore(currentWeekStart) && !day.date.isAfter(currentWeekEnd)) {
                targetHeight = currentWeekHeightPx;
                holder.itemView.setBackgroundColor(colorSurfaceVariant);
            } else {
                targetHeight = normalHeightPx;
                holder.itemView.setBackgroundColor(Color.TRANSPARENT);
            }
            if (lp.height != targetHeight) {
                lp.height = targetHeight;
                holder.itemView.setLayoutParams(lp);
            }

            if (day.date == null) {
                holder.textDay.setText("");
                holder.containerDots.setDotColors(Collections.emptyList());
                holder.itemView.setOnClickListener(null);
                return;
            }

            holder.textDay.setText(String.valueOf(day.date.getDayOfMonth()));

            Context ctx = holder.itemView.getContext();
            List<Integer> importantColors = new ArrayList<>(4);
            List<Task> priorityTasks = new ArrayList<>();
            int nonImportantEvents = 0;

            for (Task t : day.tasks) {
                if (t.isImportant() && importantColors.size() < 4) {
                    importantColors.add(UiColorUtils.getImportantColor(ctx, t.getImportantColor(), R.color.primary));
                }
                if (t.getPriority() != null) {
                    priorityTasks.add(t);
                } else if (!t.isImportant()) {
                    nonImportantEvents++;
                }
            }

            if (!importantColors.isEmpty()) {
                holder.importantHighlight.setVisibility(View.VISIBLE);
                holder.importantHighlight.setColors(importantColors);
                if (isDarkMode) {
                    holder.importantHighlight.setBackgroundTintList(ColorStateList.valueOf(colorSurfaceVariant));
                }
                holder.textDay.setTextColor(Color.BLACK);
                holder.textDay.setTypeface(null, android.graphics.Typeface.BOLD);
            } else if (day.date.equals(today)) {
                holder.textDay.setTextColor(colorPrimary);
                holder.textDay.setTypeface(null, android.graphics.Typeface.BOLD);
            } else {
                holder.textDay.setTextColor(colorOnSurface);
                holder.textDay.setTypeface(null, android.graphics.Typeface.NORMAL);
            }

            priorityTasks.sort(Comparator.comparing(Task::getPriority));
            List<Integer> dotColors = new ArrayList<>(priorityTasks.size() + nonImportantEvents);
            for (Task t : priorityTasks) {
                dotColors.add(UiColorUtils.getPriorityColor(ctx, t.getPriority()));
            }
            for (int i = 0; i < nonImportantEvents; i++) {
                dotColors.add(neutralDotColor);
            }
            holder.containerDots.setDotColors(dotColors);

            holder.itemView.setOnClickListener(v -> listener.onDateClick(day.date));
        }

        static class ViewHolder extends RecyclerView.ViewHolder {
            final TextView textDay;
            final CalendarDotsView containerDots;
            final MultiColorCircleView importantHighlight;

            ViewHolder(View itemView) {
                super(itemView);
                textDay = itemView.findViewById(R.id.textDayNumber);
                containerDots = itemView.findViewById(R.id.containerDots);
                importantHighlight = itemView.findViewById(R.id.importantHighlight);
            }
        }
    }

    private static class CalendarDay {
        final int slotIndex;
        final LocalDate date;
        final List<Task> tasks;

        CalendarDay(int slotIndex, LocalDate date, List<Task> tasks) {
            this.slotIndex = slotIndex;
            this.date = date;
            this.tasks = tasks;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            CalendarDay that = (CalendarDay) o;
            return slotIndex == that.slotIndex
                    && Objects.equals(date, that.date)
                    && Objects.equals(tasks, that.tasks);
        }

        @Override
        public int hashCode() {
            return Objects.hash(slotIndex, date, tasks);
        }
    }
}
