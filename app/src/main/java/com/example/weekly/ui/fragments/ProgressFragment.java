package com.example.weekly.ui.fragments;

import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import com.example.weekly.R;
import com.example.weekly.domain.Task;
import com.example.weekly.ui.utils.UiColorUtils;
import com.example.weekly.ui.viewmodels.MainViewModel;
import com.example.weekly.ui.views.CalendarMonthView;
import com.google.android.material.bottomnavigation.BottomNavigationView;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.Collections;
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
    private MainViewModel.CalendarWindowData currentCalendarData;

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
        viewPagerCalendar.setOffscreenPageLimit(1);
        // Desactivar DefaultItemAnimator interno del ViewPager2 para evitar parpadeos al actualizar datos
        View pagerRecycler = viewPagerCalendar.getChildAt(0);
        if (pagerRecycler instanceof RecyclerView) {
            ((RecyclerView) pagerRecycler).setItemAnimator(null);
        }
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

        viewModel.calendarData.observe(getViewLifecycleOwner(), data -> {
            currentCalendarData = data;
            int currentPos = viewPagerCalendar.getCurrentItem();
            pagerAdapter.setTasksByDate(data != null ? data.tasksByDate : Collections.emptyMap(), currentPos);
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
        List<Task> monthEvents = Collections.emptyList();
        if (currentCalendarData != null && currentCalendarData.importantEventsByMonth != null) {
            List<Task> found = currentCalendarData.importantEventsByMonth.get(month);
            if (found != null) {
                monthEvents = found;
            }
        }

        eventsAdapter.submitList(monthEvents);

        if (emptyEventsLayout != null) {
            emptyEventsLayout.setVisibility(monthEvents.isEmpty() ? View.VISIBLE : View.GONE);
        }
    }

    private static class CalendarMonthPagerAdapter extends RecyclerView.Adapter<CalendarMonthPagerAdapter.MonthViewHolder> {
        private static final Object PAYLOAD_DATA = new Object();

        private Map<LocalDate, List<Task>> tasksByDate = Collections.emptyMap();
        private final CalendarMonthView.OnDateClickListener listener;
        private final YearMonth baseMonth;

        CalendarMonthPagerAdapter(YearMonth baseMonth, CalendarMonthView.OnDateClickListener listener) {
            this.baseMonth = baseMonth;
            this.listener = listener;
        }

        void setTasksByDate(@NonNull Map<LocalDate, List<Task>> grouped, int centerPosition) {
            this.tasksByDate = grouped;
            int start = Math.max(0, centerPosition - 1);
            int count = Math.min(getItemCount() - start, 3);
            notifyItemRangeChanged(start, count, PAYLOAD_DATA);
        }

        @NonNull
        @Override
        public MonthViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            CalendarMonthView monthView = new CalendarMonthView(parent.getContext());
            monthView.setLayoutParams(new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            monthView.setOnDateClickListener(listener);
            return new MonthViewHolder(monthView);
        }

        @Override
        public void onBindViewHolder(@NonNull MonthViewHolder holder, int position) {
            YearMonth month = baseMonth.plusMonths(position - CENTER_PAGE);
            holder.monthView.setMonthData(month, tasksByDate);
        }

        @Override
        public void onBindViewHolder(@NonNull MonthViewHolder holder, int position, @NonNull List<Object> payloads) {
            onBindViewHolder(holder, position);
        }

        @Override
        public int getItemCount() {
            return 1000;
        }

        static class MonthViewHolder extends RecyclerView.ViewHolder {
            final CalendarMonthView monthView;

            MonthViewHolder(@NonNull CalendarMonthView monthView) {
                super(monthView);
                this.monthView = monthView;
            }
        }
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
}
