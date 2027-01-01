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
package edu.kit.dopler.model.decisions;

import com.google.ortools.sat.CpModel;
import com.google.ortools.sat.IntVar;
import com.google.ortools.sat.Literal;
import edu.kit.dopler.common.CpUtils;
import edu.kit.dopler.exceptions.EvaluationException;
import edu.kit.dopler.exceptions.ValidityConditionException;
import edu.kit.dopler.model.basic.NumberRange;
import edu.kit.dopler.model.basic.Rule;
import edu.kit.dopler.model.expressions.AND;
import edu.kit.dopler.model.expressions.DecisionValueCallExpression;
import edu.kit.dopler.model.expressions.DoubleLiteralExpression;
import edu.kit.dopler.model.expressions.Equals;
import edu.kit.dopler.model.expressions.GreaterThan;
import edu.kit.dopler.model.expressions.IExpression;
import edu.kit.dopler.model.expressions.LessThan;
import edu.kit.dopler.model.expressions.OR;
import edu.kit.dopler.model.values.AbstractValue;
import edu.kit.dopler.model.values.DoubleValue;
import edu.kit.dopler.model.values.IValue;
import edu.kit.dopler.solvers.shared.NumberRangeAnalysis;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

public final class NumberDecision extends ValueDecision<Double> {

    private final AbstractValue<Double> value;
    private final double standardValue = 0.0;
    private List<NumberRange> ranges = List.of();

    public NumberDecision(
            String displayId,
            String question,
            String description,
            IExpression visibilityCondition,
            Set<Rule> rules,
            Set<IExpression> validityConditions) {
        super(displayId, question, description, visibilityCondition, rules, validityConditions, DecisionType.NUMBER);
        value = new DoubleValue(standardValue);
    }

    /** @return The ranges in the order of the file, or an empty list if every value is possible. */
    public List<NumberRange> getRanges() {
        return ranges;
    }

    /**
     * Sets the ranges, and the validity conditions that belong to them.
     *
     * @param ranges The ranges, or an empty list if every value is possible.
     */
    public void setRanges(List<NumberRange> ranges) {
        super.setValidityConditions(createConditions(ranges));
        this.ranges = List.copyOf(ranges);
    }

    /** Conditions that do not come from ranges. The decision has no ranges afterwards. */
    @Override
    public void setValidityConditions(Set<IExpression> validityConditions) {
        super.setValidityConditions(validityConditions);
        this.ranges = List.of();
    }

    /** All conditions must be true, so several ranges are one condition. */
    private Set<IExpression> createConditions(List<NumberRange> ranges) {
        if (ranges.size() == 1) {
            return new LinkedHashSet<>(createLimits(ranges.getFirst()));
        }
        Set<IExpression> conditions = new LinkedHashSet<>();
        ranges.stream()
                .map(range -> createLimits(range).stream().reduce(AND::new).orElseThrow())
                .reduce(OR::new)
                .ifPresent(conditions::add);
        return conditions;
    }

    private List<IExpression> createLimits(NumberRange range) {
        IExpression lower = new DoubleLiteralExpression(range.lower());
        if (range.isSingleValue()) {
            return List.of(new Equals(lower, new DecisionValueCallExpression(this)));
        }
        IExpression upper = new DoubleLiteralExpression(range.upper());
        return List.of(
                new OR(
                        new LessThan(lower, new DecisionValueCallExpression(this)),
                        new Equals(lower, new DecisionValueCallExpression(this))),
                new OR(
                        new GreaterThan(upper, new DecisionValueCallExpression(this)),
                        new Equals(upper, new DecisionValueCallExpression(this))));
    }

    @Override
    public void mapLogicToConstraintsInCp(
            CpModel model,
            Map<IDecision<?>, List<IntVar>> decisionVars,
            Map<IDecision<?>, Literal> isTakenVars,
            Map<IDecision<?>, List<Literal>> isTakenConditions) {
        this.enforceValidityConditionsInCp(model, decisionVars, isTakenVars); // adds constraints that enforce validity
        // conditions for a decision if necessary
        // (= if it is taken)

        super.mapLogicToConstraintsInCp(model, decisionVars, isTakenVars, isTakenConditions);
    }

    @Override
    public void createCpDecisionVariables(
            CpModel model, Map<IDecision<?>, List<IntVar>> decisionVars, Map<IDecision<?>, Literal> isTakenVars) {
        // Normally, one should use Long min/max values as bounds here, but the solver can't handle that.
        // Without a range, the domain is [0, 1_000_000] (scaled: [0, 100]). With a bounded range (read from the
        // validity conditions), the domain covers the range, so that values above 100 are representable. The standard
        // value of an untaken decision must stay inside the domain.
        long lower = 0;
        long upper = 1_000_000;
        Optional<NumberRange> range = NumberRangeAnalysis.rangeOf(this);
        if (range.isPresent()) {
            lower = Math.min(CpUtils.scaleDoubleToLong(range.get().lower()), 0L);
            upper = Math.max(CpUtils.scaleDoubleToLong(range.get().upper()), 0L);
            long standard = CpUtils.scaleDoubleToLong(this.standardValue);
            lower = Math.min(lower, standard);
            upper = Math.max(upper, standard);
        }
        IntVar intVar = model.newIntVar(lower, upper, this.getDisplayId());

        decisionVars.put(this, List.of(intVar));
    }

    @Override
    public void enforceStandardValueInCp(
            CpModel model, Map<IDecision<?>, List<IntVar>> decisionVars, Map<IDecision<?>, Literal> isTakenVars) {
        model.addEquality(
                        decisionVars.get(this).getFirst(),
                        model.newConstant(CpUtils.scaleDoubleToLong(this.standardValue)))
                .onlyEnforceIf(isTakenVars.get(this).not());
    }

    @Override
    public void enforceValidityConditionsInCp(
            CpModel model, Map<IDecision<?>, List<IntVar>> decisionVars, Map<IDecision<?>, Literal> isTakenVars) {
        // add range constraints (only if the decision is taken)
        for (IExpression expression : this.getValidityConditions()) { // the range is encoded in the validityConditions
            model.addEquality(expression.toCpLiteral(model, decisionVars, isTakenVars), model.trueLiteral())
                    .onlyEnforceIf(isTakenVars.get(this));
        }
    }

    @Override
    public Double getStandardValue() {
        return standardValue;
    }

    @Override
    public IValue<Double> getValue() {
        return value;
    }

    @Override
    public void setValue(IValue<Double> value) throws ValidityConditionException {
        Double v = Objects.requireNonNull(value.getValue());
        this.value.setValue(v);
        try {
            if (checkValidity()) {
                setTaken(true);
            } else {

                this.value.setValue(standardValue);
                throw new ValidityConditionException("Value: " + v + "does not fullfil validity condition");
            }
        } catch (EvaluationException e) {
            throw new ValidityConditionException(e);
        }
    }
}
