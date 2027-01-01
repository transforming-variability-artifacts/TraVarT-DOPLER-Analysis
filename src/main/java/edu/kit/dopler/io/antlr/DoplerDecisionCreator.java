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

import edu.kit.dopler.exceptions.InvalidCardinalityException;
import edu.kit.dopler.io.antlr.resources.DoplerLexer;
import edu.kit.dopler.io.antlr.resources.DoplerParser.*;
import edu.kit.dopler.model.Dopler;
import edu.kit.dopler.model.basic.Enumeration;
import edu.kit.dopler.model.basic.EnumerationLiteral;
import edu.kit.dopler.model.basic.NumberRange;
import edu.kit.dopler.model.decisions.*;
import edu.kit.dopler.model.expressions.*;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.TerminalNode;

/**
 * First pass: creates all decisions with their types, ranges and cardinalities.
 * Rules and visibility conditions are attached by {@link DoplerExpressionParser}.
 */
public class DoplerDecisionCreator extends DecisionParserBase {

    /** Token types that {@code decisionName} in the grammar accepts as a reference. */
    private static final Set<Integer> REFERENCEABLE_TOKENS = Set.of(
            DoplerLexer.IDENTIFIER,
            DoplerLexer.TYPE_KEY,
            DoplerLexer.RANGE_KEY,
            DoplerLexer.CARDINALITY_KEY,
            DoplerLexer.DOPLER_KEY,
            DoplerLexer.NumberDecision,
            DoplerLexer.EnumerationDecision,
            DoplerLexer.BooleanDecision,
            DoplerLexer.StringDecision);

    public DoplerDecisionCreator(String name) {
        dopler = new Dopler();
        dopler.setName(name);
    }

    @Override
    public void exitDocument(DocumentContext ctx) {
        for (DoplerRow row : DoplerRow.collect(ctx, dopler.getName())) {
            createDecision(row);
        }
    }

    private void createDecision(DoplerRow row) {
        checkId(row);
        String id = row.id;
        String question = rawText(row.question);
        String type = row.type == null ? "" : row.type.getText();

        IDecision<?> decision =
                switch (type) {
                    case "Boolean" ->
                        new BooleanDecision(
                                id, question, "", new BooleanLiteralExpression(true), new LinkedHashSet<>());
                    case "Double", "Number" ->
                        new NumberDecision(
                                id,
                                question,
                                "",
                                new BooleanLiteralExpression(true),
                                new LinkedHashSet<>(),
                                new LinkedHashSet<>());
                    case "String" ->
                        new StringDecision(
                                id,
                                question,
                                "",
                                new BooleanLiteralExpression(true),
                                new LinkedHashSet<>(),
                                new LinkedHashSet<>());
                    case "Enumeration" ->
                        new EnumerationDecision(
                                id,
                                question,
                                "",
                                new BooleanLiteralExpression(true),
                                new LinkedHashSet<>(),
                                null,
                                1,
                                1);
                    default ->
                        throw error(
                                row.type != null ? row.type : row.origin,
                                "decision '%s' has %s; expected Boolean, Double, Number, String or Enumeration",
                                id,
                                type.isEmpty() ? "no type" : "unknown type '" + type + "'");
                };

        if (decision instanceof EnumerationDecision enumerationDecision) {
            setEnumeration(row, enumerationDecision);
            setCardinality(row, enumerationDecision);
        } else if (decision instanceof NumberDecision numberDecision) {
            setNumberRange(row, numberDecision);
        }
        dopler.addDecision(decision);
    }

    /**
     * The ID must be unique and must be a single token that can be referenced in
     * expressions. IDs such as {@code true}, {@code if} or {@code allow} cannot.
     */
    private void checkId(DoplerRow row) {
        if (row.id.isEmpty()) {
            throw error(row.origin, "decision without ID");
        }
        List<? extends Token> tokens = new DoplerLexer(CharStreams.fromString(row.id)).getAllTokens();
        if (tokens.size() != 1 || !REFERENCEABLE_TOKENS.contains(tokens.get(0).getType())) {
            throw error(row.idCtx, "'%s' cannot be used as a decision ID (reserved word or not an identifier)", row.id);
        }
        if (findDecisionByID(row.id) != null) {
            throw error(row.idCtx, "duplicate decision ID '%s'", row.id);
        }
    }

    private void setEnumeration(DoplerRow row, EnumerationDecision decision) {
        Set<EnumerationLiteral> literals = new LinkedHashSet<>();
        Set<String> names = new LinkedHashSet<>();
        List<TerminalNode> leafs = row.range == null ? List.of() : getAllTerminalNodes(row.range);
        int first = 0; // index of the first token of the current literal
        for (int i = 0; i <= leafs.size(); i++) {
            if (i == leafs.size() || leafs.get(i).getSymbol().getType() == DoplerLexer.PIPE) {
                String name = first == i
                        ? ""
                        : normalizeLiteral(rawText(
                                leafs.get(first).getSymbol(), leafs.get(i - 1).getSymbol()));
                first = i + 1;
                if (name.isEmpty()) {
                    throw error(
                            row.range != null ? row.range : row.origin,
                            "enumeration '%s' has an empty literal",
                            row.id);
                }
                if (!names.add(name)) {
                    throw error(row.range, "enumeration '%s' has the literal '%s' twice", row.id, name);
                }
                literals.add(new EnumerationLiteral(name));
            }
        }
        Enumeration enumeration = new Enumeration(literals);
        decision.setEnumeration(enumeration);
        dopler.addEnum(enumeration);
    }

    private void setCardinality(DoplerRow row, EnumerationDecision decision) {
        if (row.cardinality == null || row.cardinality.getText().isEmpty()) {
            return; // default 1:1
        }
        CardinalityContext cardinality =
                row.cardinality instanceof CardinalityContext c ? c : ((FieldContext) row.cardinality).cardinality();
        if (cardinality == null) {
            throw error(row.cardinality, "invalid cardinality '%s' of '%s'", row.cardinality.getText(), row.id);
        }
        try {
            decision.setCardinality(
                    Integer.parseInt(cardinality.DoubleLiteralExpression(0).getText()),
                    Integer.parseInt(cardinality.DoubleLiteralExpression(1).getText()));
        } catch (NumberFormatException | InvalidCardinalityException e) {
            throw error(row.cardinality, "invalid cardinality '%s' of '%s': %s", cardinality.getText(), row.id, e);
        }
    }

    private void setNumberRange(DoplerRow row, NumberDecision decision) {
        List<NumberRange> ranges = new ArrayList<>();
        List<TerminalNode> leafs = row.range == null ? List.of() : getAllTerminalNodes(row.range);
        int first = 0; // index of the first token of the current range
        for (int i = 0; i <= leafs.size() && !leafs.isEmpty(); i++) {
            if (i == leafs.size() || isType(leafs.get(i), DoplerLexer.PIPE)) {
                ranges.add(createRange(row, leafs.subList(first, i)));
                first = i + 1;
            }
        }
        decision.setRanges(ranges);
    }

    /** A range is {@code -5 - 5}, or a single value such as {@code -2}. */
    private NumberRange createRange(DoplerRow row, List<TerminalNode> leafs) {
        int lowerEnd = findNumberEnd(leafs, 0);
        if (lowerEnd == leafs.size()) {
            double value = parseNumber(leafs);
            return new NumberRange(value, value);
        }
        if (lowerEnd < 0
                || !isType(leafs.get(lowerEnd), DoplerLexer.MINUS)
                || findNumberEnd(leafs, lowerEnd + 1) != leafs.size()) {
            throw error(row.range, "invalid range '%s' of '%s'", rawText(row.range), row.id);
        }
        return new NumberRange(
                parseNumber(leafs.subList(0, lowerEnd)), parseNumber(leafs.subList(lowerEnd + 1, leafs.size())));
    }

    /** @return The index after the number that begins at the given index, or -1 if there is no number. */
    private int findNumberEnd(List<TerminalNode> leafs, int start) {
        int number = start < leafs.size() && isType(leafs.get(start), DoplerLexer.MINUS) ? start + 1 : start;
        boolean isNumber = number < leafs.size() && isType(leafs.get(number), DoplerLexer.DoubleLiteralExpression);
        return isNumber ? number + 1 : -1;
    }

    private double parseNumber(List<TerminalNode> leafs) {
        double number = Double.parseDouble(leafs.getLast().getText());
        return isType(leafs.getFirst(), DoplerLexer.MINUS) ? -number : number;
    }

    private boolean isType(TerminalNode leaf, int type) {
        return leaf.getSymbol().getType() == type;
    }
}
