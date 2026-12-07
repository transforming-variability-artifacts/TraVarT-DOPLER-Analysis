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
import static org.junit.jupiter.api.Assertions.*;

import com.google.ortools.Loader;
import edu.kit.dopler.model.Dopler;
import edu.kit.dopler.model.decisions.IDecision;
import edu.kit.dopler.model.decisions.NumberDecision;
import edu.kit.dopler.solvers.ilp.utils.ILPAnomalityChecker;
import edu.kit.dopler.solvers.shared.AnomalyReport;
import edu.kit.dopler.solvers.shared.NumberRangeAnalysis;
import edu.kit.dopler.solvers.shared.NumberSegment;
import edu.kit.dopler.solvers.shared.ValueAnomaly;
import edu.kit.dopler.solvers.smt.NativeLibLoader;
import edu.kit.dopler.solvers.smt.utils.SMTAnomalityChecker;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.sosy_lab.java_smt.SolverContextFactory;

/**
 * Dead-value analysis of number decisions with a bounded range. Expected values are written by hand and checked
 * against each encoding separately.
 */
class NumberRangeAnomalyTest {

    private static final Path MODELS = Path.of("src/test/resources/sat_models");

    /** The three encodings under test. */
    enum Encoding {
        SMT(SMTAnomalityChecker::detectAnomalies),
        ILP(ILPAnomalityChecker::detectAnomalies),
        CP(d -> d.toCpModel().detectAnomalies());

        private final Function<Dopler, AnomalyReport> analysis;

        Encoding(Function<Dopler, AnomalyReport> analysis) {
            this.analysis = analysis;
        }

        AnomalyReport analyse(Dopler dopler) {
            return analysis.apply(dopler);
        }
    }

    @BeforeAll
    static void setup() {
        Loader.loadNativeLibraries();
        NativeLibLoader.load(SolverContextFactory.Solvers.Z3, SolverContextFactory.Solvers.CVC5);
    }

    @ParameterizedTest
    @EnumSource(Encoding.class)
    void deadInterval(Encoding encoding) {
        assertDeadValues(encoding, "number_range_dead_interval.csv", "x", List.of(open("50", "100", false, true)));
    }

    @ParameterizedTest
    @EnumSource(Encoding.class)
    void deadPoint(Encoding encoding) {
        assertDeadValues(encoding, "number_range_dead_point.csv", "x", List.of(NumberSegment.point(25)));
    }

    @ParameterizedTest
    @EnumSource(Encoding.class)
    void noDeadValues(Encoding encoding) {
        assertDeadValues(encoding, "number_range_no_dead.csv", "x", List.of());
    }

    @ParameterizedTest
    @EnumSource(Encoding.class)
    void deadDecisionHasNoDeadValues(Encoding encoding) {
        AnomalyReport report = encoding.analyse(load("number_range_dead_decision.csv"));
        assertTrue(
                report.deadDecisions().stream().anyMatch(d -> d.getDisplayId().equals("x")),
                "x must be a dead decision, report: " + report);
        assertEquals(List.of(), deadValuesOf(report, "x"));
    }

    @ParameterizedTest
    @EnumSource(Encoding.class)
    void decimalBoundsAndConstants(Encoding encoding) {
        assertDeadValues(
                encoding,
                "number_range_decimal.csv",
                "x",
                List.of(open("1.1", "2.5", true, false), NumberSegment.point(3.2)));
    }

    @ParameterizedTest
    @EnumSource(Encoding.class)
    void rangeAbove100(Encoding encoding) {
        assertDeadValues(encoding, "number_range_wide.csv", "x", List.of(open("150", "200", false, true)));
    }

    @ParameterizedTest
    @EnumSource(Encoding.class)
    void unboundedNumberHasNoDeadValues(Encoding encoding) {
        assertDeadValues(encoding, "number_unbounded.csv", "x", List.of());
    }

    /** No number decision without a bounded range gets dead values, on any satisfiable test model (FR-006). */
    @ParameterizedTest(name = "File \"{0}\"")
    @MethodSource({
        "edu.kit.dopler.model.solvers.TestResources#getSATFileNames",
        "edu.kit.dopler.model.solvers.TestResources#getSATFileNamesConfigCount",
    })
    void unrangedNumbersNeverGetDeadValues(Path csvFile) {
        Dopler dopler = assertDoesNotThrow(() -> readDOPLERModelFromFile(csvFile), "DOPLER model creation failed!");
        AnomalyReport report = SMTAnomalityChecker.detectAnomalies(dopler);
        for (IDecision<?> d : dopler.getDecisions()) {
            if (d instanceof NumberDecision nd
                    && NumberRangeAnalysis.rangeOf(nd).isEmpty()) {
                assertEquals(List.of(), deadValuesOf(report, d.getDisplayId()), "report: " + report);
            }
        }
    }

    private static NumberSegment open(String lower, String upper, boolean lowerClosed, boolean upperClosed) {
        return NumberSegment.of(new BigDecimal(lower), lowerClosed, new BigDecimal(upper), upperClosed);
    }

    private static void assertDeadValues(Encoding encoding, String file, String decisionId, List<Object> expected) {
        AnomalyReport report = encoding.analyse(load(file));
        assertFalse(report.isBaseModelUnsat(), "model must be satisfiable");
        assertEquals(expected, deadValuesOf(report, decisionId), encoding + " report: " + report);
    }

    static List<Object> deadValuesOf(AnomalyReport report, String decisionId) {
        return report.deadValues().stream()
                .filter(a -> a.decision().getDisplayId().equals(decisionId))
                .map(ValueAnomaly::value)
                .toList();
    }

    private static Dopler load(String fileName) {
        Path csv = MODELS.resolve(fileName);
        return assertDoesNotThrow(() -> readDOPLERModelFromFile(csv), "DOPLER model creation failed!");
    }
}
