/*******************************************************************************
 * SPDX-License-Identifier: MPL-2.0
 *
 * Copyright (c) 2026 Karlsruhe Institute of Technology (KIT)
 * KASTEL - Dependability of Software-intensive Systems
 *
 * This Source Code Form is subject to the terms of the Mozilla
 * Public License, v. 2.0. If a copy of the MPL was not distributed
 * with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *******************************************************************************/
package edu.kit.dopler.solvers.shared;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

class NumberSegmentTest {

    private static BigDecimal bd(String s) {
        return new BigDecimal(s);
    }

    @Test
    void normalisesToSharedPrecision() {
        assertEquals(NumberSegment.point(1), NumberSegment.point(0.99999999));
        assertEquals(NumberSegment.point(1.0), NumberSegment.point(bd("1.0000")));
        assertEquals(NumberSegment.point(50.1234), NumberSegment.point(50.123399999999485));
        assertEquals(
                NumberSegment.point(1).hashCode(),
                NumberSegment.point(bd("1.00000001")).hashCode());
        assertNotEquals(NumberSegment.point(1), NumberSegment.point(1.0001));
    }

    @Test
    void invariants() {
        assertThrows(IllegalArgumentException.class, () -> NumberSegment.of(bd("2"), true, bd("1"), true));
        assertThrows(IllegalArgumentException.class, () -> NumberSegment.of(bd("1"), false, bd("1"), true));
        assertThrows(IllegalArgumentException.class, () -> NumberSegment.of(bd("1"), true, bd("1"), false));
        assertTrue(NumberSegment.point(3).isPoint());
        assertFalse(NumberSegment.of(bd("1"), true, bd("2"), true).isPoint());
    }

    @Test
    void ordering() {
        NumberSegment a = NumberSegment.of(bd("0"), true, bd("25"), false);
        NumberSegment b = NumberSegment.point(25);
        NumberSegment c = NumberSegment.of(bd("25"), false, bd("50"), true);
        NumberSegment d = NumberSegment.of(bd("50"), false, bd("100"), true);
        List<NumberSegment> list = new ArrayList<>(List.of(d, c, b, a));
        Collections.sort(list);
        assertEquals(List.of(a, b, c, d), list);
    }

    @Test
    void textualForm() {
        assertEquals("25", NumberSegment.point(25).toString());
        assertEquals("50.1234", NumberSegment.point(50.1234).toString());
        assertEquals(
                "(50, 100]", NumberSegment.of(bd("50"), false, bd("100"), true).toString());
        assertEquals("[0, 25)", NumberSegment.of(bd("0"), true, bd("25"), false).toString());
    }
}
