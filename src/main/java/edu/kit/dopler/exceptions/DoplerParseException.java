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
package edu.kit.dopler.exceptions;

/**
 * Thrown when a DOPLER model file is syntactically invalid or refers to decisions,
 * literals or types that do not exist. The parser throws instead of silently
 * dropping the offending element, because a dropped rule or decision changes the
 * semantics of the model without any visible sign.
 */
public class DoplerParseException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public DoplerParseException(String message) {
        super(message);
    }

    public DoplerParseException(String message, Throwable cause) {
        super(message, cause);
    }
}
