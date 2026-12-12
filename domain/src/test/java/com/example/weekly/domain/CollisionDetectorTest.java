package com.example.weekly.domain;

import static org.junit.Assert.*;

import org.junit.Before;
import org.junit.Test;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class CollisionDetectorTest {

    private CollisionDetector detector;

    @Before
    public void setUp() {
        detector = new CollisionDetector();
    }

    private Task timedTask(LocalTime start, LocalTime end) {
        Task t = new Task();
        t.setHasTimeBlock(true);
        t.setStartTime(start);
        t.setEndTime(end);
        return t;
    }

    @Test
    public void testNoCollisionWithAdjacentSlots() {
        List<TimeSlot> existing = Collections.singletonList(timedTask(LocalTime.of(9, 0), LocalTime.of(10, 0)));
        assertFalse(detector.hasCollision(LocalTime.of(10, 0), LocalTime.of(11, 0), existing));
        assertFalse(detector.hasCollision(LocalTime.of(8, 0), LocalTime.of(9, 0), existing));
    }

    @Test
    public void testPartialAndContainedOverlapDetectsCollision() {
        List<TimeSlot> existing = Collections.singletonList(timedTask(LocalTime.of(10, 0), LocalTime.of(12, 0)));
        assertTrue(detector.hasCollision(LocalTime.of(9, 30), LocalTime.of(10, 30), existing));
        assertTrue(detector.hasCollision(LocalTime.of(11, 30), LocalTime.of(12, 30), existing));
        assertTrue(detector.hasCollision(LocalTime.of(10, 30), LocalTime.of(11, 30), existing));
        assertTrue(detector.hasCollision(LocalTime.of(9, 0), LocalTime.of(13, 0), existing));
    }

    @Test
    public void testMidnightEndTimeTreatedAsEndOfDay() {
        List<TimeSlot> existing = Collections.singletonList(timedTask(LocalTime.of(22, 0), LocalTime.MIDNIGHT));
        assertTrue(detector.hasCollision(LocalTime.of(23, 0), LocalTime.of(23, 30), existing));
        assertTrue(detector.hasCollision(LocalTime.of(21, 30), LocalTime.MIDNIGHT, existing));
        assertFalse(detector.hasCollision(LocalTime.of(20, 0), LocalTime.of(22, 0), existing));
    }

    @Test
    public void testNewSlotEndingAtMidnightCollidesWithLateTask() {
        List<TimeSlot> existing = Collections.singletonList(timedTask(LocalTime.of(23, 0), LocalTime.of(23, 45)));
        assertTrue(detector.hasCollision(LocalTime.of(22, 30), LocalTime.MIDNIGHT, existing));
    }

    @Test
    public void testValidateTaskAllowsMidnightEndAndRejectsInvalidRange() {
        Task validMidnight = timedTask(LocalTime.of(23, 0), LocalTime.MIDNIGHT);
        detector.validateTask(validMidnight);

        Task invalid = timedTask(LocalTime.of(14, 0), LocalTime.of(13, 0));
        assertThrows(IllegalArgumentException.class, () -> detector.validateTask(invalid));
    }

    @Test
    public void testNullAndEmptyInputsReturnFalse() {
        assertFalse(detector.hasCollision(null, LocalTime.of(10, 0), new ArrayList<>()));
        assertFalse(detector.hasCollision(LocalTime.of(9, 0), LocalTime.of(10, 0), null));
        assertFalse(detector.hasCollision(LocalTime.of(9, 0), LocalTime.of(10, 0), Collections.emptyList()));
    }
}
