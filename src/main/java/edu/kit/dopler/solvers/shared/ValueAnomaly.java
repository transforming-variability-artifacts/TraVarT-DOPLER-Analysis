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

import edu.kit.dopler.model.decisions.IDecision;

/**
 * Represents an anomaly associated with a specific decision.
 * <p>
 * <b>Number values:</b> values of number decisions are always {@link NumberSegment}s (a single value or an interval),
 * normalised to the precision shared by the ILP, CP and SMT encodings. This keeps reports of different encodings
 * comparable with plain record equality.
 *
 * @param decision The decision associated with this anomaly.
 * @param value    The anomalous value (EnumerationLiteral, Boolean, String, {@link NumberSegment}, etc.).
 */
public record ValueAnomaly(IDecision<?> decision, Object value) implements Comparable<ValueAnomaly> {

    /**
     * Creates an anomaly for a value or interval of a number decision.
     *
     * @param decision The number decision.
     * @param segment  The anomalous value or interval.
     * @return The anomaly.
     */
    public static ValueAnomaly ofNumber(IDecision<?> decision, NumberSegment segment) {
        return new ValueAnomaly(decision, segment);
    }

    @Override
    public int compareTo(ValueAnomaly other) {
        int decisionCompare =
                this.decision().getDisplayId().compareTo(other.decision().getDisplayId());
        if (decisionCompare != 0) {
            return decisionCompare;
        }
        if (this.value instanceof NumberSegment a && other.value instanceof NumberSegment b) {
            return a.compareTo(b);
        }
        return String.valueOf(this.value()).compareTo(String.valueOf(other.value()));
    }

    @Override
    public String toString() {
        return decision.getDisplayId() + " -> " + value;
    }
}
