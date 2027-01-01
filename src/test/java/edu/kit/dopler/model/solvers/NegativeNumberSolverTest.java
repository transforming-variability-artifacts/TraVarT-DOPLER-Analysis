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
package edu.kit.dopler.model.solvers;

import static edu.kit.dopler.common.DoplerUtils.readDOPLERModelFromFile;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.ortools.Loader;
import edu.kit.dopler.solvers.ilp.utils.ILPSolverUtils;
import edu.kit.dopler.solvers.smt.NativeLibLoader;
import edu.kit.dopler.solvers.smt.utils.SMTSolver;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.sosy_lab.java_smt.SolverContextFactory;

/**
 * Negative values of a number decision without a range. The ILP solver CBC returns wrong solutions for them. CP is not
 * tested, because it only allows the values 0 to 100 when there is no range.
 */
class NegativeNumberSolverTest {

    private static final String MODEL = """
            ID;Question;Type;Range;Cardinality;Constraint/Rule;Visible/relevant if
            A;A?;Boolean;false | true;;if (A) {N = %1$s;} if (!A) {N = %1$s;};true
            B;B?;Boolean;false | true;;if (!(%2$s)) {B = true;} if (!(%2$s)) {B = false;};true
            N;N?;Double;;;;true
            """;

    @TempDir
    Path tmp;

    @BeforeAll
    static void setup() {
        Loader.loadNativeLibraries();
        NativeLibLoader.load(SolverContextFactory.Solvers.Z3, SolverContextFactory.Solvers.CVC5);
    }

    /** N has the value, and the condition must be true. */
    @ParameterizedTest(name = "N = {0}, {1}: {2}")
    @CsvSource({
        "-26, N > -26.5, true",
        "-26, N < -26.5, false",
        "-26, N <= -26.5, false",
        "-26, N == -26.5, false",
        "-26, N == -26, true",
        "-26, N >= -25.5, false",
        "-26, N > -25, false",
        "-26, N < 0, true",
        "-0.5, N <= -1, false",
        "-0.5, N >= -1, true",
        "-500, N < -499, true",
        "-500, N > -499, false",
        "5, N < -5, false",
        "5, N > -5, true"
    })
    void condition(String value, String condition, boolean isPossible) throws IOException {
        Path csv = tmp.resolve("negative.csv");
        Files.writeString(csv, MODEL.formatted(value, condition));
        assertEquals(isPossible, SMTSolver.isSatisfiable(readDOPLERModelFromFile(csv)), "SMT");
        assertEquals(isPossible, ILPSolverUtils.isSatisfiable(readDOPLERModelFromFile(csv)), "ILP");
    }
}
