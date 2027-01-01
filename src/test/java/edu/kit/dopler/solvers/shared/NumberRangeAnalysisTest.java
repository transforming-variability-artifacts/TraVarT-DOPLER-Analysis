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

import static edu.kit.dopler.common.DoplerUtils.readDOPLERModelFromFile;
import static org.junit.jupiter.api.Assertions.*;

import edu.kit.dopler.model.Dopler;
import edu.kit.dopler.model.basic.NumberRange;
import edu.kit.dopler.model.decisions.NumberDecision;
import edu.kit.dopler.model.expressions.BooleanLiteralExpression;
import edu.kit.dopler.solvers.shared.NumberRangeAnalysis.Open;
import edu.kit.dopler.solvers.shared.NumberRangeAnalysis.Point;
import edu.kit.dopler.solvers.shared.NumberRangeAnalysis.Segment;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class NumberRangeAnalysisTest {

    private static BigDecimal bd(String s) {
        return NumberSegment.normalise(new BigDecimal(s));
    }

    private static SortedSet<BigDecimal> bps(String... values) {
        TreeSet<BigDecimal> set = new TreeSet<>();
        for (String v : values) set.add(bd(v));
        return set;
    }

    private static NumberDecision number(Dopler dopler, String id) {
        return (NumberDecision) dopler.getDecisions().stream()
                .filter(d -> d.getDisplayId().equals(id))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void rangeFromParsedModel() {
        Dopler dopler = assertDoesNotThrow(
                () -> readDOPLERModelFromFile(Path.of("src/test/resources/sat_models/number_decision_test1.csv")));
        assertEquals(
                new NumberRange(0, 3.399),
                NumberRangeAnalysis.rangeOf(number(dopler, "x")).orElseThrow());
    }

    @Test
    void noRangeWithoutValidityConditions() {
        NumberDecision d =
                new NumberDecision("x", "q", "d", new BooleanLiteralExpression(true), new HashSet<>(), new HashSet<>());
        assertTrue(NumberRangeAnalysis.rangeOf(d).isEmpty());
    }

    /** One range from the smallest to the largest limit, and the single ranges in order and without overlaps. */
    @Test
    void severalRanges() {
        NumberDecision d =
                new NumberDecision("x", "q", "d", new BooleanLiteralExpression(true), new HashSet<>(), new HashSet<>());
        d.setRanges(List.of(
                new NumberRange(150, 200), new NumberRange(2, 8), new NumberRange(0, 5), new NumberRange(9, 9)));
        assertEquals(new NumberRange(0, 200), NumberRangeAnalysis.rangeOf(d).orElseThrow());
        assertEquals(
                List.of(new NumberRange(0, 8), new NumberRange(9, 9), new NumberRange(150, 200)),
                NumberRangeAnalysis.mergedRangesOf(d));
    }

    @Test
    void breakpointsFromAllSources() {
        Dopler dopler = assertDoesNotThrow(
                () -> readDOPLERModelFromFile(Path.of("src/test/resources/sat_models/number_range_breakpoints.csv")));
        NumberDecision x = number(dopler, "x");
        NumberRange range = NumberRangeAnalysis.rangeOf(x).orElseThrow();
        // 0 and 100 range bounds, 10 rule condition, 20 visibility condition of another decision,
        // 30 enforced by another decision's rule; 500 lies outside the range and is ignored.
        assertEquals(
                bps("0", "10", "20", "30", "100"), NumberRangeAnalysis.breakpoints(dopler.getDecisions(), x, range));
    }

    @Test
    void segmentsInOrder() {
        List<Segment> segments = NumberRangeAnalysis.segments(bps("0", "25", "100"));
        assertEquals(
                List.of(
                        new Point(bd("0")),
                        new Open(bd("0"), bd("25")),
                        new Point(bd("25")),
                        new Open(bd("25"), bd("100")),
                        new Point(bd("100"))),
                segments);
    }

    @Test
    void narrowIntervalIsLeftOut() {
        assertEquals(
                List.of(new Point(bd("3.398")), new Point(bd("3.3981"))),
                NumberRangeAnalysis.segments(bps("3.398", "3.3981")));
        assertEquals(3, NumberRangeAnalysis.segments(bps("3.398", "3.3982")).size());
    }

    @Test
    void mergeDead() {
        List<Segment> segments = NumberRangeAnalysis.segments(bps("0", "25", "50", "100"));

        assertEquals(
                List.of(NumberSegment.of(bd("50"), false, bd("100"), true)),
                merge(segments, Set.of(new Open(bd("50"), bd("100")), new Point(bd("100")))));
        assertEquals(List.of(NumberSegment.point(25)), merge(segments, Set.of(new Point(bd("25")))));
        assertEquals(
                List.of(NumberSegment.of(bd("0"), true, bd("25"), false)),
                merge(segments, Set.of(new Point(bd("0")), new Open(bd("0"), bd("25")))));
        assertEquals(List.of(), merge(segments, Set.of()));
        assertEquals(List.of(NumberSegment.of(bd("0"), true, bd("100"), true)), merge(segments, Set.copyOf(segments)));
        assertEquals(
                List.of(NumberSegment.point(0), NumberSegment.of(bd("25"), false, bd("50"), false)),
                merge(segments, Set.of(new Point(bd("0")), new Open(bd("25"), bd("50")))));
    }

    @Test
    void narrowIntervalDoesNotBreakRun() {
        List<Segment> segments = NumberRangeAnalysis.segments(bps("3.398", "3.3981"));
        assertEquals(
                List.of(NumberSegment.of(bd("3.398"), true, bd("3.3981"), true)),
                merge(segments, Set.copyOf(segments)));
    }

    private static List<NumberSegment> merge(List<Segment> segments, Set<Segment> dead) {
        Set<Segment> checked = new HashSet<>();
        List<NumberSegment> result = NumberRangeAnalysis.mergeDead(segments, s -> {
            assertTrue(checked.add(s), "segment checked twice: " + s);
            return dead.contains(s);
        });
        assertEquals(
                segments.stream().collect(Collectors.toSet()), checked, "every segment must be checked exactly once");
        return result;
    }
}
