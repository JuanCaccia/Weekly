package com.example.weekly.domain;

import static org.junit.Assert.*;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class HeatmapServiceTest {

    private HeatmapService service;

    @Before
    public void setUp() {
        service = new HeatmapService();
    }

    private Task task(boolean timed, Priority priority, boolean completed) {
        Task t = new Task();
        t.setHasTimeBlock(timed);
        t.setPriority(priority);
        t.setCompletada(completed);
        return t;
    }

    @Test
    public void testEmptyAndNullTasksReturnNula() {
        assertEquals(HeatmapService.DensityLevel.NULA, service.calculateDensity(Collections.emptyList()).level);
        assertEquals(HeatmapService.DensityLevel.NULA, service.calculateDensity(null).level);
    }

    @Test
    public void testDensityLevelsScaleWithTimeBlocksAndHighPriority() {
        // 1 timed HIGH task = 2.0 * 1.5 = 3.0 -> BAJA (<= 5.0)
        List<Task> lowLoad = Collections.singletonList(task(true, Priority.HIGH, false));
        HeatmapService.DensityResult lowRes = service.calculateDensity(lowLoad);
        assertEquals(3.0, lowRes.score, 0.001);
        assertEquals(HeatmapService.DensityLevel.BAJA, lowRes.level);

        // 3 timed HIGH tasks = 9.0 -> MEDIA (<= 10.0)
        List<Task> medLoad = new ArrayList<>();
        medLoad.add(task(true, Priority.HIGH, false));
        medLoad.add(task(true, Priority.HIGH, false));
        medLoad.add(task(true, Priority.HIGH, false));
        assertEquals(HeatmapService.DensityLevel.MEDIA, service.calculateDensity(medLoad).level);

        // 4 timed HIGH tasks = 12.0 -> ALTA (> 10.0)
        medLoad.add(task(true, Priority.HIGH, false));
        assertEquals(HeatmapService.DensityLevel.ALTA, service.calculateDensity(medLoad).level);
    }

    @Test
    public void testCompletedDensityClassifiesPercentages() {
        List<Task> tasks = new ArrayList<>();
        tasks.add(task(false, Priority.LOW, true));
        tasks.add(task(false, Priority.LOW, true));
        tasks.add(task(false, Priority.LOW, true));
        tasks.add(task(false, Priority.LOW, false));

        HeatmapService.DensityResult res = service.calculateCompletedDensity(tasks);
        assertEquals(0.75, res.score, 0.001);
        assertEquals(HeatmapService.DensityLevel.ALTA, res.level);
    }
}
