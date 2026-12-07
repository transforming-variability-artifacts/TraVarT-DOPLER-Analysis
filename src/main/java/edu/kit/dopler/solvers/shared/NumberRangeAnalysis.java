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
import edu.kit.dopler.model.expressions.OR;
import edu.kit.dopler.model.expressions.UnaryExpression;
import edu.kit.dopler.model.values.DoubleValue;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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

    /** The closed range {@code [lower, upper]} of a number decision. */
    public record NumberRange(BigDecimal lower, BigDecimal upper) {
        public NumberRange {
            lower = NumberSegment.normalise(lower);
            upper = NumberSegment.normalise(upper);
        }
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
     * Reads the range of a number decision from its validity conditions, as built by the parser:
     * {@code lower <= x} and {@code x <= upper}, each as {@code OR(<strict comparison>, Equals)}. Several bounds are
     * intersected.
     *
     * @param decision The number decision.
     * @return The range, or empty if the decision has no lower or no upper bound.
     */
    public static Optional<NumberRange> rangeOf(NumberDecision decision) {
        BigDecimal lower = null;
        BigDecimal upper = null;
        Set<IExpression> conditions = decision.getValidityConditions();
        if (conditions == null) {
            return Optional.empty();
        }
        for (IExpression condition : conditions) {
            if (!(condition instanceof OR or)) continue;
            Bound strict = strictBound(or.getLeftExpression(), decision);
            BigDecimal eq = equalsConstant(or.getRightExpression(), decision);
            if (strict == null || eq == null || strict.value.compareTo(eq) != 0) continue;
            if (strict.lowerBound) {
                lower = lower == null ? strict.value : lower.max(strict.value);
            } else {
                upper = upper == null ? strict.value : upper.min(strict.value);
            }
        }
        if (lower == null || upper == null) {
            return Optional.empty();
        }
        return Optional.of(new NumberRange(lower, upper));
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
        SortedSet<BigDecimal> result = new TreeSet<>();
        result.add(range.lower());
        result.add(range.upper());
        for (BigDecimal c : constants) {
            if (c.compareTo(range.lower()) >= 0 && c.compareTo(range.upper()) <= 0) {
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
        Optional<NumberRange> range = rangeOf(decision);
        if (range.isEmpty() || range.get().lower().compareTo(range.get().upper()) > 0) {
            return List.of();
        }
        return mergeDead(segments(breakpoints(decisions, decision, range.get())), check);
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

    /** A strict bound {@code x > value} (lower bound) or {@code x < value} (upper bound). */
    private record Bound(BigDecimal value, boolean lowerBound) {}

    private static Bound strictBound(IExpression e, NumberDecision decision) {
        if (!(e instanceof LessThan) && !(e instanceof GreaterThan)) return null;
        BinaryExpression b = (BinaryExpression) e;
        BigDecimal c = comparedConstant(b, decision);
        if (c == null) return null;
        boolean valueLeft = isValueOf(b.getLeftExpression(), decision);
        // x > c and c < x are lower bounds; x < c and c > x are upper bounds.
        boolean lowerBound = (e instanceof GreaterThan) == valueLeft;
        return new Bound(c, lowerBound);
    }

    private static BigDecimal equalsConstant(IExpression e, NumberDecision decision) {
        return e instanceof Equals eq ? comparedConstant(eq, decision) : null;
    }

    private static boolean isValueOf(IExpression e, NumberDecision decision) {
        return e instanceof DecisionValueCallExpression v && v.getDecision() == decision;
    }
}
