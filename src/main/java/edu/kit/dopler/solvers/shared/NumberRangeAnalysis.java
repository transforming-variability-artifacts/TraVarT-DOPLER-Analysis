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

import edu.kit.dopler.model.actions.IAction;
import edu.kit.dopler.model.actions.NumberEnforce;
import edu.kit.dopler.model.basic.NumberRange;
import edu.kit.dopler.model.basic.Rule;
import edu.kit.dopler.model.decisions.IDecision;
import edu.kit.dopler.model.decisions.NumberDecision;
import edu.kit.dopler.model.expressions.BinaryExpression;
import edu.kit.dopler.model.expressions.DecisionValueCallExpression;
import edu.kit.dopler.model.expressions.DoubleLiteralExpression;
import edu.kit.dopler.model.expressions.Equals;
import edu.kit.dopler.model.expressions.GreaterThan;
import edu.kit.dopler.model.expressions.IExpression;
import edu.kit.dopler.model.expressions.LessThan;
import edu.kit.dopler.model.expressions.UnaryExpression;
import edu.kit.dopler.model.values.DoubleValue;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * Shared logic for the dead-value analysis of number decisions with a bounded range.
 * <p>
 * The range of a decision is split at its bounds and at every constant the model compares the decision with or sets
 * it to (breakpoints). Every breakpoint ({@link Point}) and every open interval between two consecutive breakpoints
 * ({@link Open}) is a segment that the encodings check for satisfiability. Dead segments are merged into maximal
 * {@link NumberSegment}s. Each encoding only supplies the check of a single segment.
 */
public final class NumberRangeAnalysis {

    /** The shared precision. Open intervals are checked on {@code [lower + DELTA, upper - DELTA]}. */
    public static final BigDecimal DELTA = NumberSegment.PRECISION;

    private NumberRangeAnalysis() {
        throw new IllegalStateException("Utility class can't be instantiated");
    }

    /** A segment of a range that is checked as a unit. */
    public sealed interface Segment permits Point, Open {}

    /** A single breakpoint value. */
    public record Point(BigDecimal value) implements Segment {}

    /** The open interval between two consecutive breakpoints. */
    public record Open(BigDecimal lower, BigDecimal upper) implements Segment {
        /** @return The lower bound of the closed interval that is checked. */
        public BigDecimal checkLower() {
            return lower.add(DELTA);
        }

        /** @return The upper bound of the closed interval that is checked. */
        public BigDecimal checkUpper() {
            return upper.subtract(DELTA);
        }
    }

    /** Checks whether a segment is dead. May throw solver exceptions. */
    @FunctionalInterface
    public interface SegmentCheck {
        boolean isDead(Segment segment) throws Exception;
    }

    /**
     * The smallest range that contains all ranges of a number decision.
     *
     * @param decision The number decision.
     * @return The range, or empty if every value is possible.
     */
    public static Optional<NumberRange> rangeOf(NumberDecision decision) {
        List<NumberRange> ranges = decision.getRanges();
        if (ranges.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new NumberRange(
                ranges.stream().mapToDouble(NumberRange::lower).min().orElseThrow(),
                ranges.stream().mapToDouble(NumberRange::upper).max().orElseThrow()));
    }

    /** The ranges in ascending order. Ranges that overlap are one range. */
    static List<NumberRange> mergedRangesOf(NumberDecision decision) {
        List<NumberRange> result = new ArrayList<>();
        decision.getRanges().stream()
                .filter(range -> range.lower() <= range.upper())
                .sorted(Comparator.comparingDouble(NumberRange::lower))
                .forEach(range -> {
                    if (!result.isEmpty() && result.getLast().upper() >= range.lower()) {
                        NumberRange last = result.removeLast();
                        result.add(new NumberRange(last.lower(), Math.max(last.upper(), range.upper())));
                    } else {
                        result.add(range);
                    }
                });
        return result;
    }

    /**
     * Collects the breakpoints of a ranged number decision: the range bounds and every constant within the range that
     * the model compares the decision with (in visibility, validity and rule conditions) or sets it to (number
     * enforce actions).
     *
     * @param decisions All decisions of the DOPLER model.
     * @param decision The number decision.
     * @param range    The range of the decision.
     * @return The sorted breakpoints at the shared precision.
     */
    public static SortedSet<BigDecimal> breakpoints(
            Collection<? extends IDecision<?>> decisions, NumberDecision decision, NumberRange range) {
        SortedSet<BigDecimal> constants = new TreeSet<>();
        for (IDecision<?> d : decisions) {
            collect(d.getVisibilityCondition(), decision, constants);
            if (d.getValidityConditions() != null) {
                for (IExpression e : d.getValidityConditions()) {
                    collect(e, decision, constants);
                }
            }
            if (d.getRules() == null) continue;
            for (Rule rule : d.getRules()) {
                collect(rule.getCondition(), decision, constants);
                if (rule.getActions() == null) continue;
                for (IAction action : rule.getActions()) {
                    if (action instanceof NumberEnforce ne
                            && ne.getDecision() == decision
                            && ne.getValue() instanceof DoubleValue dv) {
                        constants.add(NumberSegment.normalise(BigDecimal.valueOf(dv.getValue())));
                    }
                }
            }
        }
        BigDecimal lower = NumberSegment.normalise(BigDecimal.valueOf(range.lower()));
        BigDecimal upper = NumberSegment.normalise(BigDecimal.valueOf(range.upper()));
        SortedSet<BigDecimal> result = new TreeSet<>();
        result.add(lower);
        result.add(upper);
        for (BigDecimal c : constants) {
            if (c.compareTo(lower) >= 0 && c.compareTo(upper) <= 0) {
                result.add(c);
            }
        }
        return result;
    }

    /**
     * Builds the segments {@code Point(b0), Open(b0, b1), Point(b1), ..., Point(bn)}. Open intervals narrower than
     * {@code 2 * DELTA} are left out, since they contain no value at the shared precision.
     *
     * @param breakpoints The sorted breakpoints.
     * @return The segments in ascending order.
     */
    public static List<Segment> segments(SortedSet<BigDecimal> breakpoints) {
        List<Segment> segments = new ArrayList<>();
        BigDecimal previous = null;
        BigDecimal minWidth = DELTA.add(DELTA);
        for (BigDecimal b : breakpoints) {
            if (previous != null && b.subtract(previous).compareTo(minWidth) >= 0) {
                segments.add(new Open(previous, b));
            }
            segments.add(new Point(b));
            previous = b;
        }
        return segments;
    }

    /**
     * Checks every segment once, in order, and merges runs of consecutive dead segments into maximal
     * {@link NumberSegment}s. A run's end is closed if the run ends with a {@link Point} and open otherwise.
     *
     * @param segments The segments in ascending order, see {@link #segments(SortedSet)}.
     * @param check    The encoding-specific check.
     * @return The maximal dead segments in ascending order.
     * @throws IllegalStateException if a check fails.
     */
    public static List<NumberSegment> mergeDead(List<Segment> segments, SegmentCheck check) {
        List<NumberSegment> result = new ArrayList<>();
        Segment runStart = null;
        Segment runEnd = null;
        for (Segment s : segments) {
            boolean dead;
            try {
                dead = check.isDead(s);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Dead-value check was interrupted", e);
            } catch (Exception e) {
                throw new IllegalStateException("Dead-value check failed for segment " + s + ": " + e.getMessage(), e);
            }
            if (dead) {
                if (runStart == null) runStart = s;
                runEnd = s;
            } else if (runStart != null) {
                result.add(toNumberSegment(runStart, runEnd));
                runStart = null;
            }
        }
        if (runStart != null) {
            result.add(toNumberSegment(runStart, runEnd));
        }
        return result;
    }

    /**
     * Runs the whole analysis for one decision: range, breakpoints, segments, checks and merging.
     *
     * @param decisions All decisions of the DOPLER model.
     * @param decision  The number decision.
     * @param check     The encoding-specific check of one segment.
     *
     * @return The maximal dead segments, or an empty list if the decision has no bounded range.
     */
    public static List<NumberSegment> deadSegments(
            Collection<? extends IDecision<?>> decisions, NumberDecision decision, SegmentCheck check) {
        List<NumberSegment> dead = new ArrayList<>();
        for (NumberRange range : mergedRangesOf(decision)) {
            dead.addAll(mergeDead(segments(breakpoints(decisions, decision, range)), check));
        }
        return dead;
    }

    private static NumberSegment toNumberSegment(Segment start, Segment end) {
        BigDecimal lower = start instanceof Point p ? p.value() : ((Open) start).lower();
        BigDecimal upper = end instanceof Point p ? p.value() : ((Open) end).upper();
        return NumberSegment.of(lower, start instanceof Point, upper, end instanceof Point);
    }

    private static void collect(IExpression expression, NumberDecision decision, SortedSet<BigDecimal> out) {
        switch (expression) {
            case null -> {}
            case UnaryExpression u -> collect(u.getOperand(), decision, out);
            case BinaryExpression b -> {
                if (b instanceof Equals || b instanceof LessThan || b instanceof GreaterThan) {
                    BigDecimal c = comparedConstant(b, decision);
                    if (c != null) out.add(c);
                }
                collect(b.getLeftExpression(), decision, out);
                collect(b.getRightExpression(), decision, out);
            }
            default -> {}
        }
    }

    /** @return The constant {@code c} of {@code x op c} or {@code c op x}, or null. */
    private static BigDecimal comparedConstant(BinaryExpression b, NumberDecision decision) {
        IExpression l = b.getLeftExpression();
        IExpression r = b.getRightExpression();
        if (isValueOf(l, decision) && r instanceof DoubleLiteralExpression lit) {
            return NumberSegment.normalise(BigDecimal.valueOf(lit.getLiteral()));
        }
        if (isValueOf(r, decision) && l instanceof DoubleLiteralExpression lit) {
            return NumberSegment.normalise(BigDecimal.valueOf(lit.getLiteral()));
        }
        return null;
    }

    private static boolean isValueOf(IExpression e, NumberDecision decision) {
        return e instanceof DecisionValueCallExpression v && v.getDecision() == decision;
    }
}
