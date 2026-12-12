package com.example.weekly.domain.utils;

import static org.junit.Assert.*;

import org.junit.Test;

import java.time.LocalTime;

public class TimeGridUtilsTest {

    @Test
    public void testClampEndTimeWithinSameDay() {
        assertEquals(LocalTime.of(10, 30), TimeGridUtils.clampEndTime(LocalTime.of(9, 0), 90));
    }

    @Test
    public void testClampEndTimeAtOrPastMidnightClampsToMidnight() {
        assertEquals(LocalTime.MIDNIGHT, TimeGridUtils.clampEndTime(LocalTime.of(23, 0), 60));
        assertEquals(LocalTime.MIDNIGHT, TimeGridUtils.clampEndTime(LocalTime.of(23, 30), 120));
    }

    @Test
    public void testCalculateSafeTimeClampsOutOfBoundsCoordinates() {
        assertEquals(LocalTime.of(8, 0), TimeGridUtils.calculateSafeTime(-50f, 1000f, 8, 18));
        LocalTime nearEnd = TimeGridUtils.calculateSafeTime(2000f, 1000f, 8, 18);
        assertFalse(nearEnd.isBefore(LocalTime.of(17, 50)));
    }

    @Test
    public void testCalculateSafeTimeHandlesZeroHeightSafely() {
        assertEquals(LocalTime.of(8, 0), TimeGridUtils.calculateSafeTime(100f, 0f, 8, 18));
    }
}
