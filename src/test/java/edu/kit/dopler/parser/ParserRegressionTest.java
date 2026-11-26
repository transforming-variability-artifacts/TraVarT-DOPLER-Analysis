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
package edu.kit.dopler.parser;

import static edu.kit.dopler.common.DoplerUtils.readDOPLERModelFromFile;
import static org.junit.Assert.*;

import edu.kit.dopler.exceptions.DoplerParseException;
import edu.kit.dopler.io.DoplerModelWriter;
import edu.kit.dopler.model.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** Regression tests for the parser fixes ported from main (commit 1c76d98). */
public class ParserRegressionTest {

    private static final String HEADER = "ID;Question;Type;Range;Cardinality;Constraint/Rule;Visible/relevant if\n";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    // M1: expressions inside an action must not become the rule condition
    @Test
    public void actionDoesNotReplaceRuleCondition() throws IOException {
        Dopler d = parse(HEADER
                + "A;Which A?;Enumeration;a | b | c;1:3;;true\n"
                + "B;Which B?;Enumeration;e | f;1:1;;true\n"
                + "C;Which C?;Enumeration;g | h;1:1;if (!(A.b && !D) || !D) {B = B.f;};true\n"
                + "D;D?;Boolean;true | false;;;true\n");
        edu.kit.dopler.model.Rule rule = onlyRule(d, "C");
        assertEquals("(!((getValue(A) = b) && !getValue(D)) || !getValue(D))", rule.getCondition().toString());
        assertEquals("[B = f]", rule.getActions().toString());
    }

    // M2: an ID that is a lexer keyword is a decision of its own and can be referenced
    @Test
    public void keywordAsDecisionId() throws IOException {
        Dopler d = parse(HEADER
                + "BindingTime;Which BindingTime?;Enumeration;CompileTime | Runtime;1:2;;Cardinality\n"
                + "Cardinality;Cardinality?;Boolean;true | false;;if (Cardinality) {Type = true;};true\n"
                + "Type;Type?;Boolean;true | false;;;isTaken(Cardinality)\n");
        assertEquals(3, d.getDecisions().size());
        assertEquals("getValue(Cardinality)", decision(d, "BindingTime").getVisibilityCondition().toString());
        assertEquals("[Type = true]", onlyRule(d, "Cardinality").getActions().toString());
        assertTrue(decision(d, "Type").getVisibilityCondition() instanceof IsTaken);
    }

    // M3: D = D.L and D == L in a condition mean getValue(D) = L
    @Test
    public void enumerationComparisonInCondition() throws IOException {
        Dopler d = parse(HEADER
                + "O;O?;Enumeration;Sensor | AI;1:2;\"if (O = O.AI) {C = true;}if (O == Sensor) {C = false;}\";true\n"
                + "M;M?;Boolean;true | false;;\"if (M) {S = S.'Water storage';}\";true\n"
                + "C;C?;Boolean;true | false;;;true\n"
                + "S;S?;Enumeration;Dust storage | Water storage;1:1;;true\n");
        List<String> conditions = decision(d, "O").getRules().stream()
                .map(r -> r.getCondition().toString())
                .toList();
        assertEquals(List.of("(getValue(O) = AI)", "(getValue(O) = Sensor)"), conditions);
        assertEquals("[S = Waterstorage]", onlyRule(d, "M").getActions().toString());
    }

    // M5: Number is accepted as a type; a missing type is an error
    @Test
    public void numberTypeAndMissingType() throws IOException {
        Dopler d = parse(HEADER + "N;N?;Number;;;;true\n");
        assertEquals(Decision.DecisionType.NUMBER, decision(d, "N").getDecisionType());
        assertParseError(HEADER + "N;N?;;;;;true\n", "has no type");
    }

    // D.L refers to the literal of D, also when another enumeration has a literal L
    @Test
    public void literalIsResolvedInItsOwnEnumeration() throws IOException {
        Dopler d = parse(HEADER + "X;X?;Enumeration;a | b;1:1;;true\n" + "Y;Y?;Enumeration;a | b;1:1;;X.a\n");
        Equals visibility = (Equals) decision(d, "Y").getVisibilityCondition();
        EnumeratorLiteralExpression literal = (EnumeratorLiteralExpression) visibility.getRightExpression();
        EnumerationDecision x = (EnumerationDecision) decision(d, "X");
        assertTrue(x.getEnumeration().getEnumerationLiterals().stream()
                .anyMatch(l -> l == literal.getEnumerationLiteral()));
    }

    // M9: literals and rules keep their file order
    @Test
    public void orderIsDeterministic() throws IOException {
        String model = HEADER
                + "E;E?;Enumeration;z | y | x | w | v;1:5;\"if (true) {F = true;}if (false) {F = false;}"
                + "if (E.z) {E = y;}\";true\n"
                + "F;F?;Boolean;true | false;;;true\n";
        EnumerationDecision e = (EnumerationDecision) decision(parse(model), "E");
        assertEquals(
                List.of("z", "y", "x", "w", "v"),
                e.getEnumeration().getEnumerationLiterals().stream()
                        .map(EnumerationLiteral::getValue)
                        .toList());
        assertEquals(
                List.of("true", "false", "(getValue(E) = z)"),
                e.getRules().stream().map(r -> r.getCondition().toString()).toList());
    }

    @Test
    public void invalidReferencesAreErrors() {
        assertParseError(HEADER + "A;A?;Boolean;true | false;;if (B) {A = true;};true\n", "unknown decision 'B'");
        assertParseError(
                HEADER + "A;A?;Boolean;true | false;;if (A) {E = q;};true\nE;E?;Enumeration;x | y;1:1;;true\n",
                "'q' is not a literal of 'E'");
        assertParseError(
                HEADER + "A;A?;Boolean;true | false;;;E.q\nE;E?;Enumeration;x | y;1:1;;true\n",
                "'q' is not a literal of 'E'");
        assertParseError(
                HEADER + "A;A?;Boolean;true | false;;if (A) {E = true;};true\nE;E?;Enumeration;x | y;1:1;;true\n",
                "not Boolean");
        assertParseError(HEADER + "A;A?;Boolean;;;;true\nA;A?;Boolean;;;;true\n", "duplicate decision ID 'A'");
        assertParseError(HEADER + "true;T?;Boolean;;;;true\n", "cannot be used as a decision ID");
        assertParseError(HEADER + "A;A?;Boolean;;;if (A) A = true;;true\n", "syntax error");
    }

    // Writing a parsed model as CSV and JSON and parsing it again yields the same model
    @Test
    public void roundTrip() throws IOException {
        Dopler original = parse(HEADER
                + "A;Which A?;Enumeration;a | b | c;1:3;\"if (A.a) {B = true;}\";true\n"
                + "B;B?;Boolean;true | false;;\"if (B && !isTaken(N)) {A = c;}\";A.b\n"
                + "N;N?;Double;0 - 10;;;!B\n");
        Path csv = tmp.getRoot().toPath().resolve("rt.csv");
        Path json = tmp.getRoot().toPath().resolve("rt.json");
        new DoplerModelWriter().writeCSV(original, csv);
        new DoplerModelWriter().writeJson(original, json);
        assertEquals("CSV round trip", describe(original), describe(readDOPLERModelFromFile(csv)));
        assertEquals("JSON round trip", describe(original), describe(readDOPLERModelFromFile(json)));
    }

    // ------------------------------------------------------------------ helpers

    private Dopler parse(String content) throws IOException {
        Path file = tmp.getRoot().toPath().resolve("model.csv");
        Files.writeString(file, content);
        return readDOPLERModelFromFile(file);
    }

    private void assertParseError(String content, String expected) {
        DoplerParseException e = assertThrows(DoplerParseException.class, () -> parse(content));
        assertTrue(e.getMessage(), e.getMessage().contains(expected));
    }

    private static IDecision<?> decision(Dopler d, String id) {
        return d.getDecisions().stream()
                .filter(x -> x.getDisplayId().equals(id))
                .findFirst()
                .orElseThrow();
    }

    private static edu.kit.dopler.model.Rule onlyRule(Dopler d, String id) {
        assertEquals(1, decision(d, id).getRules().size());
        return decision(d, id).getRules().iterator().next();
    }

    /** Order-independent description of the semantic content of a model. */
    private static String describe(Dopler d) {
        return d.getDecisions().stream()
                .map(x -> x.getDisplayId() + "[" + x.getDecisionType() + "]"
                        + (x instanceof EnumerationDecision e
                                ? e.getEnumeration().getEnumerationLiterals().stream()
                                                .map(EnumerationLiteral::getValue)
                                                .sorted()
                                                .toList()
                                        + " " + e.getMinCardinality() + ":" + e.getMaxCardinality()
                                : "")
                        + " vis=" + x.getVisibilityCondition()
                        + " rules=" + x.getRules().stream()
                                .map(r -> r.getCondition() + " -> "
                                        + r.getActions().stream()
                                                .map(Object::toString)
                                                .sorted()
                                                .toList())
                                .sorted()
                                .toList())
                .sorted()
                .collect(Collectors.joining("\n"));
    }
}
