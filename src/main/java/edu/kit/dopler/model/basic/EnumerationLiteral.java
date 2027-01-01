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

import java.util.regex.Pattern;

public class EnumerationLiteral {

    private static final String WORD = "(\\p{N}+|\\p{N}*[\\p{L}_*#+][\\p{L}\\p{N}_*#+-]*)";

    /** Names that the parser can read without quotes, see {@code NAME} in the lexer. */
    private static final Pattern NAME = Pattern.compile(WORD + "( +" + WORD + ")*");

    /** Words that have another meaning, and single special characters. */
    private static final Pattern RESERVED = Pattern.compile(
            "(if|true|false|TRUE|FALSE)( .*)?|[aA]llow|[dD]isAllow|[iI]sTaken|[gG]etValue|\\p{N}+|[_*#+]");

    private final String value;

    public EnumerationLiteral(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }

    /**
     * Returns the literal as it is written in rules and conditions. Most names are written as they are, but, e.g.,
     * {@code LHS/RHS} needs quotes.
     *
     * @return name of the literal, with quotes if the parser needs them
     */
    public String getReference() {
        boolean isPlain =
                NAME.matcher(value).matches() && !RESERVED.matcher(value).matches();
        return isPlain || value.contains("'") ? value : "'" + value + "'";
    }

    @Override
    public String toString() {
        return value;
    }
}
