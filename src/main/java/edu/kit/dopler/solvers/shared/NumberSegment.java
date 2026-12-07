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

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * A single value or an interval of a number decision, as reported in an {@link AnomalyReport}.
 * <p>
 * All bounds are normalised to {@value #SCALE} decimal places ({@link RoundingMode#HALF_UP}), the precision that all
 * three encodings share. This makes values computed by different solvers comparable with {@link #equals(Object)}.
 *
 * @param lower       The lower bound.
 * @param lowerClosed Whether the lower bound belongs to the segment.
 * @param upper       The upper bound.
 * @param upperClosed Whether the upper bound belongs to the segment.
 */
public record NumberSegment(BigDecimal lower, boolean lowerClosed, BigDecimal upper, boolean upperClosed)
        implements Comparable<NumberSegment> {

    /** Number of decimal places all number values are normalised to. */
    public static final int SCALE = 4;

    /** The shared precision, {@code 10^-SCALE}. */
    public static final BigDecimal PRECISION = BigDecimal.ONE.movePointLeft(SCALE);

    public NumberSegment {
        Objects.requireNonNull(lower, "lower");
        Objects.requireNonNull(upper, "upper");
        lower = normalise(lower);
        upper = normalise(upper);
        int cmp = lower.compareTo(upper);
        if (cmp > 0) {
            throw new IllegalArgumentException("Lower bound " + lower + " is greater than upper bound " + upper);
        }
        if (cmp == 0 && !(lowerClosed && upperClosed)) {
            throw new IllegalArgumentException("A segment with equal bounds must be closed on both ends: " + lower);
        }
    }

    public static NumberSegment point(double value) {
        return point(BigDecimal.valueOf(value));
    }

    public static NumberSegment point(BigDecimal value) {
        return new NumberSegment(value, true, value, true);
    }

    public static NumberSegment of(BigDecimal lower, boolean lowerClosed, BigDecimal upper, boolean upperClosed) {
        return new NumberSegment(lower, lowerClosed, upper, upperClosed);
    }

    /**
     * Rounds a value to the shared precision.
     *
     * @param value The value.
     * @return The value with scale {@value #SCALE}.
     */
    public static BigDecimal normalise(BigDecimal value) {
        return value.setScale(SCALE, RoundingMode.HALF_UP);
    }

    public boolean isPoint() {
        return lower.compareTo(upper) == 0;
    }

    @Override
    public int compareTo(NumberSegment other) {
        int c = lower.compareTo(other.lower);
        if (c != 0) return c;
        c = Boolean.compare(!lowerClosed, !other.lowerClosed);
        if (c != 0) return c;
        c = upper.compareTo(other.upper);
        if (c != 0) return c;
        return Boolean.compare(upperClosed, other.upperClosed);
    }

    @Override
    public String toString() {
        if (isPoint()) {
            return format(lower);
        }
        return (lowerClosed ? "[" : "(") + format(lower) + ", " + format(upper) + (upperClosed ? "]" : ")");
    }

    private static String format(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }
}
