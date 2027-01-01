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
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.ortools.Loader;
import edu.kit.dopler.model.Dopler;
import edu.kit.dopler.solvers.ilp.utils.ILPAnomalityChecker;
import edu.kit.dopler.solvers.ilp.utils.ILPSolverUtils;
import edu.kit.dopler.solvers.shared.AnomalyReport;
import edu.kit.dopler.solvers.smt.NativeLibLoader;
import edu.kit.dopler.solvers.smt.utils.SMTAnomalityChecker;
import edu.kit.dopler.solvers.smt.utils.SMTSolver;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.sosy_lab.java_smt.SolverContextFactory;

/** The value of a number decision must be in one of its ranges. All encodings must agree. */
class NumberRangeSolverTest {

    private static final String HEADER = "ID;Question;Type;Range;Cardinality;Constraint/Rule;Visible/relevant if\n";

    @TempDir
    Path tmp;

    @BeforeAll
    static void setup() {
        Loader.loadNativeLibraries();
        NativeLibLoader.load(SolverContextFactory.Solvers.Z3, SolverContextFactory.Solvers.CVC5);
    }

    @ParameterizedTest(name = "{1} in {0}: {2}")
    @CsvSource({
        "0 - 2 | 5 - 8, 0, true",
        "0 - 2 | 5 - 8, 2, true",
        "0 - 2 | 5 - 8, 3.5, false",
        "0 - 2 | 5 - 8, 5, true",
        "0 - 2 | 5 - 8, 8.1, false",
        "0 - 5 | 2 - 8, 1, true",
        "0 - 5 | 2 - 8, 7, true",
        "5 - 8 | 0 - 2, 3, false",
        "0 - 2 | 150 - 200, 100, false",
        "0 - 2 | 150 - 200, 160, true",
        "1 | 3, 2, false",
        "1 | 3, 3, true",
        "1 | 3 | 5, 5, true",
        "1 | 3 | 5, 4, false",
        "0 - 2 | 5, 5, true",
        "0 - 2 | 5, 4, false",
        "5, 5, true",
        "5, 4, false",
        "150, 150, true",
        "-5 - -2, -5, true",
        "-5 - -2, -3.5, true",
        "-5 - -2, -2, true",
        "-5 - -2, -1.5, false",
        "-5 - -2, -5.5, false",
        "-5 - -2, 3, false",
        "-5 - 2, 0, true",
        "-5 - 2, 2.5, false",
        "-300 - -200 | -3 | 1 - 4, -250, true",
        "-300 - -200 | -3 | 1 - 4, -100, false",
        "-300 - -200 | -3 | 1 - 4, -3, true",
        "-300 - -200 | -3 | 1 - 4, 2, true",
        "-3, -3, true",
        "-3, 3, false"
    })
    void value(String range, String value, boolean isPossible) throws IOException {
        String action = "{N = " + value + ";}";
        String model = "A;A?;Boolean;false | true;;if (A) " + action + " if (!A) " + action + ";true\n" + "N;N?;Double;"
                + range + ";;;true\n";
        assertEquals(isPossible, SMTSolver.isSatisfiable(read(model)), "SMT");
        assertEquals(isPossible, read(model).toCpModel().checkSat(), "CP");
        assertEquals(isPossible, ILPSolverUtils.isSatisfiable(read(model)), "ILP");
    }

    /** A decision that is not taken has the value 0, also when 0 is not in a range. */
    @Test
    void notTaken() throws IOException {
        String model = "A;A?;Boolean;false | true;;;true\n"
                + "B;B?;Boolean;false | true;;if (true) {A = false;};true\n"
                + "N;N?;Double;5 - 8 | 10;;;A\n";
        assertTrue(SMTSolver.isSatisfiable(read(model)), "SMT");
        assertTrue(read(model).toCpModel().checkSat(), "CP");
        assertTrue(ILPSolverUtils.isSatisfiable(read(model)), "ILP");
    }

    /** The values between two ranges are not possible anyway, so they are no dead values. */
    @ParameterizedTest
    @ValueSource(
            strings = {"0 - 2 | 5 - 8", "1 | 3 | 5", "0 - 5 | 2 - 8", "5", "-5 - -2", "-5 - -2 | 1 - 3", "-3 | -1"})
    void gapsAreNotDead(String range) throws IOException {
        assertDeadValues(List.of(), "N;N?;Double;" + range + ";;;true\n");
    }

    @ParameterizedTest
    @CsvSource({"0 - 2 | 5 - 8, '(6, 8]'", "0 - 2 | 5 | 7, 7", "-5 - -2 | 5 - 8, '(6, 8]'"})
    void deadValuesInOneRange(String range, String dead) throws IOException {
        assertDeadValues(
                List.of(dead),
                "A;A?;Boolean;false | true;;if (N > 6) {A = true;} if (N > 6) {A = false;};true\n" + "N;N?;Double;"
                        + range + ";;;true\n");
    }

    @Test
    void negativeDeadValues() throws IOException {
        assertDeadValues(
                List.of("[-10, -6)"),
                "A;A?;Boolean;false | true;;if (N < -6) {A = true;} if (N < -6) {A = false;};true\n"
                        + "N;N?;Double;-10 - -5 | -2 - 3;;;true\n");
    }

    private void assertDeadValues(List<String> expected, String model) throws IOException {
        assertEquals(expected, deadValuesOf(SMTAnomalityChecker.detectAnomalies(read(model))), "SMT");
        assertEquals(expected, deadValuesOf(read(model).toCpModel().detectAnomalies()), "CP");
        assertEquals(expected, deadValuesOf(ILPAnomalityChecker.detectAnomalies(read(model))), "ILP");
    }

    private static List<String> deadValuesOf(AnomalyReport report) {
        return NumberRangeAnomalyTest.deadValuesOf(report, "N").stream()
                .map(Object::toString)
                .toList();
    }

    private Dopler read(String model) throws IOException {
        Path csv = tmp.resolve("ranges.csv");
        Files.writeString(csv, HEADER + model);
        return readDOPLERModelFromFile(csv);
    }
}
