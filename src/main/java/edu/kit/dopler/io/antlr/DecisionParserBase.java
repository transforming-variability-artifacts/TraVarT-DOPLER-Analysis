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

import edu.kit.dopler.exceptions.DoplerParseException;
import edu.kit.dopler.io.antlr.resources.DoplerParserBaseListener;
import edu.kit.dopler.model.Dopler;
import edu.kit.dopler.model.basic.EnumerationLiteral;
import edu.kit.dopler.model.decisions.EnumerationDecision;
import edu.kit.dopler.model.decisions.IDecision;
import java.util.ArrayList;
import java.util.List;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.misc.Interval;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.TerminalNode;

public abstract class DecisionParserBase extends DoplerParserBaseListener {
    protected Dopler dopler;

    public Dopler getDopler() {
        return dopler;
    }

    protected IDecision<?> findDecisionByID(String ID) {
        return dopler.getDecisions().stream()
                .filter(d -> d.getDisplayId().equals(ID))
                .findFirst()
                .orElse(null);
    }

    /** Finds a literal of the given decision's own enumeration, or {@code null}. */
    protected static EnumerationLiteral findLiteral(EnumerationDecision decision, String name) {
        if (decision.getEnumeration() == null) {
            return null;
        }
        return decision.getEnumeration().getEnumerationLiterals().stream()
                .filter(lit -> lit.getValue().equals(name))
                .findFirst()
                .orElse(null);
    }

    /**
     * Normalizes a literal name as written in a range, an enforce or a {@code D.L}
     * reference: surrounding single quotes are removed and whitespace is dropped.
     * Dropping whitespace keeps the names the parser has always produced for
     * ranges (the lexer skips blanks), so {@code 'Water storage'} matches the
     * range literal {@code Water storage}.
     */
    protected static String normalizeLiteral(String raw) {
        String name = raw.trim();
        if (name.length() >= 2 && name.startsWith("'") && name.endsWith("'")) {
            name = name.substring(1, name.length() - 1);
        }
        return name.replaceAll("\\s+", "");
    }

    /** The source text of a context including skipped whitespace, trimmed; "" for empty contexts. */
    static String rawText(ParserRuleContext ctx) {
        if (ctx == null || ctx.start == null || ctx.stop == null) {
            return "";
        }
        int start = ctx.start.getStartIndex();
        int stop = ctx.stop.getStopIndex();
        if (start < 0 || stop < start) {
            return "";
        }
        return ctx.start.getInputStream().getText(Interval.of(start, stop)).trim();
    }

    protected DoplerParseException error(ParserRuleContext ctx, String message, Object... args) {
        String location = dopler.getName();
        if (ctx != null && ctx.getStart() != null) {
            location += ":" + ctx.getStart().getLine() + ":" + ctx.getStart().getCharPositionInLine();
        }
        return new DoplerParseException(location + ": " + String.format(message, args));
    }

    protected List<TerminalNode> getAllTerminalNodes(ParseTree tree) {
        List<TerminalNode> terminals = new ArrayList<>();
        collectTerminals(tree, terminals);
        return terminals;
    }

    protected void collectTerminals(ParseTree tree, List<TerminalNode> result) {
        if (tree instanceof TerminalNode) {
            result.add((TerminalNode) tree);
        } else {
            for (int i = 0; i < tree.getChildCount(); i++) {
                collectTerminals(tree.getChild(i), result);
            }
        }
    }
}
