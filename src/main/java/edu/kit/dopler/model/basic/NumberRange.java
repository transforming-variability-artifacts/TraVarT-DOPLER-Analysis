/*******************************************************************************
 * SPDX-License-Identifier: MPL-2.0
 *
 * Copyright (c) 2024 Karlsruhe Institute of Technology (KIT)
 * KASTEL - Dependability of Software-intensive Systems
 *
 * This Source Code Form is subject to the terms of the Mozilla
 * Public License, v. 2.0. If a copy of the MPL was not distributed
 * with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *******************************************************************************/
package edu.kit.dopler.model.basic;

/**
 * A range of a number decision, e.g. {@code 0 - 5}. Both limits are possible values. A single value is a range with two
 * equal limits.
 *
 * @param lower The smallest possible value.
 * @param upper The largest possible value.
 */
public record NumberRange(double lower, double upper) {

    public boolean isSingleValue() {
        return lower == upper;
    }

    /** @return The range as it is written in a file, e.g. {@code 0.0 - 5.0}, or {@code 2.0} for a single value. */
    @Override
    public String toString() {
        return isSingleValue() ? String.valueOf(lower) : lower + " - " + upper;
    }
}
