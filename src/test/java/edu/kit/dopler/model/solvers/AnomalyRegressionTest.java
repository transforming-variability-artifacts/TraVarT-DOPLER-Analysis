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
import edu.kit.dopler.solvers.ilp.utils.ILPAnomalityChecker;
import edu.kit.dopler.solvers.shared.AnomalyReport;
import edu.kit.dopler.solvers.smt.NativeLibLoader;
import edu.kit.dopler.solvers.smt.utils.SMTAnomalityChecker;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.sosy_lab.java_smt.SolverContextFactory;

/**
 * Regression tests for encoding bugs that showed up as spurious dead values on real models.
 */
class AnomalyRegressionTest {

    private static final Path MODELS = Path.of("src/test/resources/sat_models_config_count");

    @BeforeAll
    static void setup() {
        Loader.loadNativeLibraries();
        NativeLibLoader.load(SolverContextFactory.Solvers.Z3, SolverContextFactory.Solvers.CVC5);
    }

    /**
     * ILP: a disAllow must not make its target decision taken (seen on WikiMatrix, Language*=Python).
     * With the bug, A=true forces B to be taken although every value of B is disallowed, so A=true is dead.
     */
    @Test
    void ilpDisallowDoesNotMakeTargetTaken() {
        Dopler dopler = load("disallows_not_taken_test1_c3.csv");

        AnomalyReport ilp = ILPAnomalityChecker.detectAnomalies(dopler);

        assertFalse(ilp.isBaseModelUnsat());
        assertNotDead(ilp, "A", "true");
        assertEquals(SMTAnomalityChecker.detectAnomalies(dopler), ilp);
    }

    /**
     * CSP: an enforced enumeration value must make its decision taken (seen on product_waterfilter,
     * FreshwaterTank=false). With the bug, B=x is set while B stays untaken, so A=true and B=x are dead.
     */
    @Test
    void cpEnumEnforceMakesTargetTaken() {
        Dopler dopler = load("enum_enforce_taken_test1_c2.csv");

        AnomalyReport cp = dopler.toCpModel().detectAnomalies();

        assertFalse(cp.isBaseModelUnsat());
        assertNotDead(cp, "A", "true");
        assertNotDead(cp, "B", "x");
        assertEquals(SMTAnomalityChecker.detectAnomalies(dopler), cp);
    }

    private static Dopler load(String fileName) {
        Path csv = MODELS.resolve(fileName);
        return assertDoesNotThrow(() -> readDOPLERModelFromFile(csv), "DOPLER model creation failed!");
    }

    private static void assertNotDead(AnomalyReport report, String decisionId, String value) {
        boolean dead = report.deadValues().stream()
                .anyMatch(a -> a.decision().getDisplayId().equals(decisionId)
                        && String.valueOf(a.value()).equals(value));
        assertFalse(dead, decisionId + "=" + value + " must not be dead, report: " + report);
    }
}
