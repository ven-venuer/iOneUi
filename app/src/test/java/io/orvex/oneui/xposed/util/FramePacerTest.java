/*
 * iOneUi - Xposed module for One UI animations
 * Copyright (C) 2026 Orvex
 * Copyright (C) 2026 Orvex Studio
 *
 * Portions of this file are derived from CherryPick Icons
 * (CPI-Kostubet-Edition) by Kostubet and its contributors,
 * https://github.com/Kostubet/CPI-Kostubet-Edition
 * licensed under the GNU General Public License v3.0.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package io.orvex.oneui.xposed.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/**
 * Verifies exact parity with CherryPick Icons (CPI-Kostubet-Edition)'s {@code FramePacerTest}
 * and display-aware jank frame cap computation.
 */
public class FramePacerTest {

    @Test
    public void displayRatesAreNotHalvedByMillisecondRounding() {
        int[] displays = {24, 30, 48, 60, 90, 120, 165};
        int[] limits = {30, 60, 120};
        for (int display : displays) {
            for (int limit : limits) {
                FramePacer p = new FramePacer();
                int frames = 0;
                for (int i = 0; i < display * 3; i++) {
                    if (p.ready((i * 1_000_000_000L) / display, limit)) {
                        frames++;
                    }
                }
                int expected = Math.min(display, limit) * 3;
                assertTrue(
                        "display=" + display + " limit=" + limit + " frames=" + frames,
                        Math.abs(expected - frames) <= 1);
            }
        }
    }

    @Test
    public void pauseDoesNotQueueCatchupWork() {
        FramePacer p = new FramePacer();
        assertTrue(p.ready(1L, 60));
        assertFalse(p.ready(2L, 60));
        assertTrue(p.ready(5_000_000_000L, 60));
        assertFalse(p.ready(5_000_000_001L, 60));
        p.reset();
        assertTrue(p.ready(5_000_000_001L, 60));
    }

    @Test
    public void optionalHighRefreshUsesEvenDisplayIntervals() {
        int[][] cases = {
            {30, 6},
            {45, 4},
            {60, 3},
            {120, 2}
        };
        for (int[] pair : cases) {
            int limit = pair[0];
            int steps = pair[1];
            FramePacer pacer = new FramePacer();
            List<Integer> selected = new ArrayList<>();
            for (int frame = 0; frame < 330; frame++) {
                if (pacer.ready((frame * 1_000_000_000L) / 165L, limit, 165.0f)) {
                    selected.add(frame);
                }
            }
            List<Integer> expected = new ArrayList<>();
            for (int frame = 0; frame < 330; frame += steps) {
                expected.add(frame);
            }
            assertEquals("limit=" + limit, expected, selected);
        }
    }

    @Test
    public void switchingHighRefreshPolicyClearsTheOldDeadline() {
        FramePacer pacer = new FramePacer();
        assertTrue(pacer.ready(1_000_000L, 60));
        assertTrue(pacer.ready(2_000_000L, 60, 165.0f));
        assertTrue(pacer.ready(3_000_000L, 60, 120.0f));
    }

    @Test
    public void adaptiveJankCapScalesWithDisplayRefreshRate() {
        assertEquals(16L, FramePacingPolicy.computeJankFrameCapMs(0, 16L));
        assertEquals(16L, FramePacingPolicy.computeJankFrameCapMs(60, 16L));
        assertEquals(13L, FramePacingPolicy.computeJankFrameCapMs(90, 16L));
        assertEquals(10L, FramePacingPolicy.computeJankFrameCapMs(120, 16L));
        assertEquals(9L, FramePacingPolicy.computeJankFrameCapMs(144, 16L));
        assertEquals(8L, FramePacingPolicy.computeJankFrameCapMs(165, 16L));
    }
}
