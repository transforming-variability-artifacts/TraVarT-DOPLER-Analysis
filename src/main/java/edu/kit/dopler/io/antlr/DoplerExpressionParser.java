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
package edu.kit.dopler.io.antlr;

import edu.kit.dopler.io.antlr.resources.DoplerParser.*;
import edu.kit.dopler.model.Dopler;
import edu.kit.dopler.model.actions.*;
import edu.kit.dopler.model.basic.EnumerationLiteral;
import edu.kit.dopler.model.basic.Rule;
import edu.kit.dopler.model.decisions.BooleanDecision;
import edu.kit.dopler.model.decisions.EnumerationDecision;
import edu.kit.dopler.model.decisions.IDecision;
import edu.kit.dopler.model.decisions.NumberDecision;
import edu.kit.dopler.model.decisions.StringDecision;
import edu.kit.dopler.model.expressions.*;
import edu.kit.dopler.model.values.BooleanValue;
import edu.kit.dopler.model.values.DoubleValue;
import edu.kit.dopler.model.values.StringValue;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.tree.ParseTree;

/**
 * Second pass: attaches rules and visibility conditions to the decisions created
 * by {@link DoplerDecisionCreator}.
 *
 * <p>Expressions are built recursively from their own subtree. Earlier versions
 * used one expression stack for the whole walk, so expressions inside actions
 * (e.g. {@code B.f} in {@code B = B.f}) were pushed as well and one of them became
 * the rule condition.
 */
public class DoplerExpressionParser extends DecisionParserBase {

    private record LiteralRef(EnumerationDecision decision, EnumerationLiteral literal) {}

    /** The first action that sets a string decision. */
    private ParserRuleContext stringEnforce;

    private boolean hasStringCondition;

    public DoplerExpressionParser(Dopler dopler) {
        this.dopler = dopler;
    }

    @Override
    public Dopler getDopler() {
        return dopler;
    }

    @Override
    public void exitDocument(DocumentContext ctx) {
        for (DoplerRow row : DoplerRow.collect(ctx, dopler.getName())) {
            IDecision<?> decision = findDecisionByID(row.id);
            IExpression visibility = buildVisibility(row.visibility);
            if (visibility != null) {
                decision.setVisibilityCondition(visibility);
            }
            for (DruleContext rule : collectRules(row.rules)) {
                decision.addRule(buildRule(rule));
            }
        }
        if (stringEnforce != null && hasStringCondition) {
            // String literals in conditions keep their quotes, StringEnforce values do not;
            // the encoders would compare different strings. Reject until this is unified.
            throw error(
                    stringEnforce,
                    "string enforce '%s' is not supported yet in a model that also compares strings",
                    rawText(stringEnforce));
        }
    }

    // ---------------------------------------------------------------- visibility

    private IExpression buildVisibility(ParserRuleContext cell) {
        if (cell == null || cell.getText().isEmpty()) {
            return null;
        }
        if (cell instanceof DecisionVisibilityCallExpressionContext v) {
            return build(v.expression());
        }
        FieldContext field = (FieldContext) cell;
        if (field.decisionVisibilityCallExpression() != null) {
            return build(field.decisionVisibilityCallExpression().expression());
        }
        // A single name, which the grammar parsed as an ID, a type or a header keyword
        IDecision<?> decision = findDecisionByID(field.getText());
        if (decision == null) {
            throw error(field, "cannot read visibility condition '%s'", rawText(field));
        }
        return new DecisionValueCallExpression(decision);
    }

    // --------------------------------------------------------------------- rules

    private List<DruleContext> collectRules(ParserRuleContext cell) {
        List<DruleContext> rules = new ArrayList<>();
        if (cell == null || cell.getText().isEmpty()) {
            return rules;
        }
        collectRules(cell, rules);
        if (rules.isEmpty()) {
            throw error(cell, "cannot read rule '%s'", rawText(cell));
        }
        return rules;
    }

    private void collectRules(ParseTree tree, List<DruleContext> result) {
        if (tree instanceof DruleContext rule && rule.IF() != null) {
            result.add(rule);
            return;
        }
        for (int i = 0; i < tree.getChildCount(); i++) {
            collectRules(tree.getChild(i), result);
        }
    }

    private Rule buildRule(DruleContext ctx) {
        IExpression condition = build(ctx.expression());
        Set<IAction> actions = new LinkedHashSet<>();
        for (ActionContext action : ctx.action()) {
            actions.add(buildAction(action.valueRestrictionAction()));
        }
        return new Rule(condition, actions);
    }

    // ------------------------------------------------------------------- actions

    private IAction buildAction(ValueRestrictionActionContext ctx) {
        if (ctx.allows() != null) {
            AllowsContext allows = ctx.allows();
            if (allows.EnumerationLiteralExpression() == null) {
                throw error(
                        allows,
                        "allow(%s) needs a literal, e.g. allow(D.L)",
                        allows.decisionName().getText());
            }
            LiteralRef ref = resolveLiteralRef(
                    allows, allows.EnumerationLiteralExpression().getText());
            return new Allows(ref.decision(), new StringValue(ref.literal().getValue()));
        }
        if (ctx.disallows() != null) {
            DisallowsContext disallows = ctx.disallows();
            if (disallows.EnumerationLiteralExpression() == null) {
                throw error(
                        disallows,
                        "disAllow(%s) needs a literal, e.g. disAllow(D.L)",
                        disallows.decisionName().getText());
            }
            LiteralRef ref = resolveLiteralRef(
                    disallows, disallows.EnumerationLiteralExpression().getText());
            return new DisAllows(ref.decision(), new StringValue(ref.literal().getValue()));
        }

        EnForceContext enforce = ctx.enForce();
        if (enforce.booleanEnForce() != null) {
            BooleanEnForceContext b = enforce.booleanEnForce();
            if (!(requireDecision(b.decisionName()) instanceof BooleanDecision decision)) {
                throw error(b, "'%s' assigns a Boolean to a decision that is not Boolean", rawText(b));
            }
            return new BooleanEnforce(
                    decision,
                    new BooleanValue(
                            Boolean.parseBoolean(b.BooleanLiteralExpression().getText())));
        }
        if (enforce.doubleEnForce() != null) {
            DoubleEnForceContext d = enforce.doubleEnForce();
            if (!(requireDecision(d.decisionName()) instanceof NumberDecision decision)) {
                throw error(d, "'%s' assigns a number to a decision that is not a number decision", rawText(d));
            }
            return new NumberEnforce(
                    decision,
                    new DoubleValue(
                            Double.parseDouble(d.doubleLiteralExpression().getText())));
        }
        if (enforce.stringEnForce() != null) {
            return buildTextEnforce(enforce.stringEnForce());
        }
        return buildEnumEnforce(enforce.enumEnForce());
    }

    /** {@code T = 'some text'} sets a string decision, and {@code D = 'L'} enforces literal L of an enumeration. */
    private IAction buildTextEnforce(StringEnForceContext ctx) {
        IDecision<?> target = requireDecision(ctx.decisionName());
        String text = ctx.StringLiteralExpression().getText();
        if (target instanceof EnumerationDecision decision) {
            return enumEnforce(ctx, decision, normalizeLiteral(text));
        }
        if (!(target instanceof StringDecision decision)) {
            throw error(ctx, "'%s' assigns a text to a decision that is not a string decision", rawText(ctx));
        }
        if (stringEnforce == null) {
            stringEnforce = ctx;
        }
        return new StringEnforce(decision, new StringValue(text.substring(1, text.length() - 1)));
    }

    /** {@code D = L}, {@code D = D.L} and {@code D = D.'L with spaces'} all enforce literal L of D. */
    private IAction buildEnumEnforce(EnumEnForceContext ctx) {
        IDecision<?> target = requireDecision(ctx.decisionName());
        if (!(target instanceof EnumerationDecision decision)) {
            throw error(ctx, "'%s' assigns a literal to a decision that is not an enumeration", rawText(ctx));
        }
        String value = ctx.rangeItem().isEmpty()
                ? ""
                : rawText(ctx.rangeItem().getFirst().getStart(), ctx.getStop());
        int dot = value.indexOf('.');
        if (dot > 0 && !value.startsWith("'")) {
            String owner = value.substring(0, dot);
            if (!owner.equals(decision.getDisplayId())) {
                throw error(
                        ctx, "'%s' assigns a literal of '%s' to '%s'", rawText(ctx), owner, decision.getDisplayId());
            }
            value = value.substring(dot + 1);
        }
        return enumEnforce(ctx, decision, normalizeLiteral(value));
    }

    private IAction enumEnforce(ParserRuleContext ctx, EnumerationDecision decision, String name) {
        EnumerationLiteral literal = findLiteral(decision, name);
        if (literal == null) {
            throw error(ctx, "'%s' is not a literal of '%s'", name, decision.getDisplayId());
        }
        return new EnumEnforce(decision, new StringValue(literal.getValue()));
    }

    // --------------------------------------------------------------- expressions

    private IExpression build(ExpressionContext ctx) {
        return switch (ctx) {
            case ParenthesizedExpressionContext p -> build(p.expression());
            case UnaryExpressionContext u -> new NOT(build(u.expression()));
            case IsTakenContext t -> new IsTaken(requireDecision(t.decisionName()));
            case DecisionValueCallExpressionContext v ->
                new DecisionValueCallExpression(requireDecision(v.decisionName()));
            case EqualityExpressionContext e -> buildEquality(e);
            case GreaterThanExpressionContext g -> new GreaterThan(build(g.expression(0)), build(g.expression(1)));
            case LessThanExpressionContext l -> new LessThan(build(l.expression(0)), build(l.expression(1)));
            case GreaterEqualsExpressionContext g -> {
                IExpression left = build(g.expression(0));
                IExpression right = build(g.expression(1));
                yield new OR(new GreaterThan(left, right), new Equals(left, right));
            }
            case LessEqualsExpressionContext l -> {
                IExpression left = build(l.expression(0));
                IExpression right = build(l.expression(1));
                yield new OR(new LessThan(left, right), new Equals(left, right));
            }
            case AndExpressionContext a -> new AND(build(a.expression(0)), build(a.expression(1)));
            case OrExpressionContext o -> new OR(build(o.expression(0)), build(o.expression(1)));
            case XorExpressionContext x -> new XOR(build(x.expression(0)), build(x.expression(1)));
            case PrimaryLiteralContext p -> buildLiteral(p.literalExpression());
            default -> throw error(ctx, "unsupported expression '%s'", rawText(ctx));
        };
    }

    private IExpression buildLiteral(LiteralExpressionContext ctx) {
        if (ctx.enumerationLiteralExpression() != null) {
            // D.L stands for "the value of D is L"
            LiteralRef ref = resolveLiteralRef(ctx, ctx.getText());
            return enumEquals(ref.decision(), ref.literal());
        }
        if (ctx.booleanLiteralExpression() != null) {
            return new BooleanLiteralExpression(Boolean.parseBoolean(ctx.getText()));
        }
        if (ctx.stringLiteralExpression() != null) {
            hasStringCondition = true;
            return new StringLiteralExpression(ctx.getText());
        }
        return new DoubleLiteralExpression(Double.parseDouble(ctx.getText()));
    }

    /**
     * Comparisons of an enumeration decision with one of its literals are read as
     * {@code getValue(D) = L}, whichever way they are written: {@code D = D.L},
     * {@code D == L}, {@code getValue(D) = 'L'}. Without this, {@code D = D.L}
     * became {@code getValue(D) = (getValue(D) = L)}.
     */
    private IExpression buildEquality(EqualityExpressionContext ctx) {
        IExpression enumComparison = enumComparison(ctx.expression(0), ctx.expression(1));
        if (enumComparison == null) {
            enumComparison = enumComparison(ctx.expression(1), ctx.expression(0));
        }
        if (enumComparison != null) {
            return enumComparison;
        }
        return new Equals(build(ctx.expression(0)), build(ctx.expression(1)));
    }

    private IExpression enumComparison(ExpressionContext decisionSide, ExpressionContext literalSide) {
        decisionSide = unwrap(decisionSide);
        literalSide = unwrap(literalSide);
        if (!(decisionSide instanceof DecisionValueCallExpressionContext call)
                || !(findDecisionByID(call.decisionName().getText()) instanceof EnumerationDecision decision)) {
            return null;
        }
        if (literalSide instanceof PrimaryLiteralContext p) {
            LiteralExpressionContext literal = p.literalExpression();
            if (literal.enumerationLiteralExpression() != null) {
                LiteralRef ref = resolveLiteralRef(literal, literal.getText());
                if (!ref.decision().equals(decision)) {
                    throw error(
                            literalSide,
                            "'%s' compares '%s' with a literal of '%s'",
                            rawText(literalSide.getParent()),
                            decision.getDisplayId(),
                            ref.decision().getDisplayId());
                }
                return enumEquals(decision, ref.literal());
            }
            if (literal.stringLiteralExpression() != null) {
                EnumerationLiteral lit = findLiteral(decision, normalizeLiteral(literal.getText()));
                return lit == null ? null : enumEquals(decision, lit);
            }
        }
        if (literalSide instanceof DecisionValueCallExpressionContext bare
                && bare.GETVALUE() == null
                && findDecisionByID(bare.decisionName().getText()) == null) {
            EnumerationLiteral lit = findLiteral(decision, normalizeLiteral(bare.getText()));
            return lit == null ? null : enumEquals(decision, lit);
        }
        return null;
    }

    private static ExpressionContext unwrap(ExpressionContext ctx) {
        while (ctx instanceof ParenthesizedExpressionContext p) {
            ctx = p.expression();
        }
        return ctx;
    }

    private static IExpression enumEquals(EnumerationDecision decision, EnumerationLiteral literal) {
        return new Equals(new DecisionValueCallExpression(decision), new EnumeratorLiteralExpression(literal));
    }

    // ---------------------------------------------------------------- resolution

    private IDecision<?> requireDecision(DecisionNameContext ctx) {
        IDecision<?> decision = findDecisionByID(ctx.getText());
        if (decision == null) {
            throw error(ctx, "unknown decision '%s'", ctx.getText());
        }
        return decision;
    }

    /** Resolves {@code D.L} against D's own enumeration (not the first enumeration that has an L). */
    private LiteralRef resolveLiteralRef(ParserRuleContext ctx, String text) {
        int dot = text.indexOf('.');
        String owner = text.substring(0, dot);
        String name = normalizeLiteral(text.substring(dot + 1));
        IDecision<?> decision = findDecisionByID(owner);
        if (!(decision instanceof EnumerationDecision enumerationDecision)) {
            throw error(
                    ctx,
                    decision == null ? "unknown decision '%s' in '%s'" : "'%s' in '%s' is not an enumeration",
                    owner,
                    text);
        }
        EnumerationLiteral literal = findLiteral(enumerationDecision, name);
        if (literal == null) {
            throw error(ctx, "'%s' is not a literal of '%s'", name, owner);
        }
        return new LiteralRef(enumerationDecision, literal);
    }
}
